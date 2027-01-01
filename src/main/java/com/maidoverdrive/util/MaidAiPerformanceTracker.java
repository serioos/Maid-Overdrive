package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks per-maid Adaptive Smart Sleep state and Distance LOD throttling:
 * - Counts consecutive empty work scans; after 3 empty scans, progressively scales check
 *   interval (2x -> 4x -> 8x, capped by config).
 * - Immediately wakes maids when nearby blocks change, a player interacts with them, or they switch tasks.
 * - Lazily caches player proximity (at most once per 40 ticks per maid) to pause purely cosmetic/social
 *   AI when no player is within LOD_COSMETIC_DISTANCE.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MaidAiPerformanceTracker {
    private static final int MAX_ENTRIES = 2048;

    public enum AiState {
        OVERDRIVE("overdrive", 0x55FF88),
        ACTIVE("active", 0x55CCFF),
        SMART_SLEEP("smart_sleep", 0xAAAAAA);

        private final String id;
        private final int color;

        AiState(String id, int color) {
            this.id = id;
            this.color = color;
        }

        public String getId() { return id; }
        public int getColor() { return color; }
    }

    private static final class MaidPerfState {
        int emptyScans = 0;
        String lastTaskId = "";
        long lastLodCheckTick = -100L;
        boolean withinCosmeticLod = true;
        long lastActiveTick = 0L;
    }

    private static final Map<UUID, MaidPerfState> STATES = new ConcurrentHashMap<>();

    private static MaidPerfState getState(EntityMaid maid) {
        if (STATES.size() > MAX_ENTRIES) {
            int remove = Math.max(1, STATES.size() / 4);
            Iterator<UUID> it = STATES.keySet().iterator();
            while (it.hasNext() && remove-- > 0) {
                it.next();
                it.remove();
            }
        }
        MaidPerfState st = STATES.computeIfAbsent(maid.getUUID(), k -> new MaidPerfState());
        String currentTask = maid.getTask().getUid().toString();
        if (!currentTask.equals(st.lastTaskId)) {
            st.lastTaskId = currentTask;
            st.emptyScans = 0;
        }
        return st;
    }

    public static void recordActiveWork(EntityMaid maid) {
        if (maid == null || maid.level().isClientSide) return;
        MaidPerfState st = getState(maid);
        st.emptyScans = 0;
        st.lastActiveTick = maid.level().getGameTime();
    }

    public static int recordEmptyScanAndComputeDelay(ServerLevel level, EntityMaid maid, int baseDelay) {
        if (maid == null) return baseDelay;
        MaidPerfState st = getState(maid);
        st.emptyScans = Math.min(st.emptyScans + 1, 20);

        if (!MaidOverdriveConfig.ENABLE_SMART_SLEEP.get()) {
            return baseDelay;
        }
        int multiplier = 1;
        if (st.emptyScans >= 3) {
            int shift = Math.min(3, st.emptyScans - 2); // 3->2x, 4->4x, 5+->8x
            multiplier = Math.min(1 << shift, MaidOverdriveConfig.SMART_SLEEP_MAX_BACKOFF_MULTIPLIER.get());
        }
        if (!isWithinCosmeticLod(level, maid)) {
            multiplier = Math.min(multiplier * 2, MaidOverdriveConfig.SMART_SLEEP_MAX_BACKOFF_MULTIPLIER.get());
        }
        int cap = MaidOverdriveConfig.SMART_SLEEP_MAX_TICKS.get();
        return Math.min(cap, Math.max(baseDelay, baseDelay * multiplier));
    }

    public static void wakeUp(EntityMaid maid) {
        if (maid == null || maid.level().isClientSide) return;
        MaidPerfState st = STATES.get(maid.getUUID());
        if (st != null) {
            st.emptyScans = 0;
        }
    }

    public static void wakeNearbyMaids(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || STATES.isEmpty()) return;
        AABB box = new AABB(pos).inflate(16.0D);
        List<EntityMaid> maids = level.getEntitiesOfClass(EntityMaid.class, box, EntityMaid::isAlive);
        for (EntityMaid maid : maids) {
            wakeUp(maid);
        }
    }

    /**
     * Cached player-proximity check for pausing purely cosmetic/social AI when no player is nearby.
     */
    public static boolean isWithinCosmeticLod(ServerLevel level, EntityMaid maid) {
        if (level == null || maid == null) return false;
        MaidPerfState st = getState(maid);
        long now = level.getGameTime();
        if (now - st.lastLodCheckTick < 40L) {
            return st.withinCosmeticLod;
        }
        st.lastLodCheckTick = now;
        double maxDist = MaidOverdriveConfig.LOD_COSMETIC_DISTANCE.get();
        double maxDistSq = maxDist * maxDist;
        boolean found = false;
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator() && player.distanceToSqr(maid) <= maxDistSq) {
                found = true;
                break;
            }
        }
        st.withinCosmeticLod = found;
        return found;
    }

    public static AiState getAiState(EntityMaid maid) {
        if (maid == null) return AiState.ACTIVE;
        MaidPerfState st = STATES.get(maid.getUUID());
        if (st == null) {
            return MaidOverdriveConfig.ENABLE_AI_OPTIMIZATION.get() ? AiState.OVERDRIVE : AiState.ACTIVE;
        }
        if (MaidOverdriveConfig.ENABLE_SMART_SLEEP.get() && st.emptyScans >= 3) {
            return AiState.SMART_SLEEP;
        }
        long now = maid.level().getGameTime();
        if (MaidOverdriveConfig.ENABLE_AI_OPTIMIZATION.get() && (now - st.lastActiveTick) < 200L) {
            return AiState.OVERDRIVE;
        }
        return AiState.ACTIVE;
    }

    @SubscribeEvent
    public static void onPlayerInteractEntity(PlayerInteractEvent.EntityInteract event) {
        if (!event.getLevel().isClientSide && event.getTarget() instanceof EntityMaid maid) {
            wakeUp(maid);
        }
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel sl) {
            wakeNearbyMaids(sl, event.getPos());
        }
    }

    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel sl) {
            wakeNearbyMaids(sl, event.getPos());
        }
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof EntityMaid maid) {
            STATES.remove(maid.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        STATES.clear();
    }

    private MaidAiPerformanceTracker() {}
}
