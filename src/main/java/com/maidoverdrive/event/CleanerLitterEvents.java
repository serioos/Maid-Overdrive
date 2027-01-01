package com.maidoverdrive.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.task.TaskCleaner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Watches for the master littering at home (event-driven, no polling) and hands a {@link Tantrum}
 * to the nearest Cleaner. Stages: 1 = horrified scolding, 2 = one solid smack, 3 = broom rampage.
 * Acted out by {@code MaidTantrumBehavior}.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CleanerLitterEvents {
    /** Drops closer together than this count as one offence. */
    private static final long SAME_OFFENCE_TICKS = 40L;
    private static final long FORGET_AFTER_TICKS = 1800L;

    public static final class Tantrum {
        public final UUID playerId;
        public final Set<UUID> litter = new HashSet<>();
        public int stage;
        public long createdAt;
        public boolean started;
        /** Set when a new offence arrives while she is already mid-tantrum. */
        public boolean escalated;
        /** Set when the master picked everything back up. */
        public boolean redeemed;

        private Tantrum(UUID playerId, long now) {
            this.playerId = playerId;
            this.createdAt = now;
        }
    }

    private static final class Record {
        int offences;
        long lastOffence = -FORGET_AFTER_TICKS;
    }

    private static final Map<UUID, Record> RECORDS = new ConcurrentHashMap<>();
    private static final Map<UUID, Tantrum> TANTRUMS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> ABORT_UNTIL = new ConcurrentHashMap<>();

    @SubscribeEvent
    public static void onItemToss(ItemTossEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        if (!(player.level() instanceof ServerLevel level)) return;
        if (!MaidOverdriveConfig.ENABLE_SOCIAL_SYSTEMS.get()
                || !MaidOverdriveConfig.ENABLE_PLAYFUL_SCOLDING.get()) {
            return;
        }
        long now = level.getGameTime();
        if (isAborted(player.getUUID(), now) || hasHostiles(level, player)) return;

        AABB search = player.getBoundingBox().inflate(24.0);
        List<EntityMaid> cleaners = level.getEntitiesOfClass(EntityMaid.class, search,
                m -> m.isAlive()
                        && !m.isMaidInSittingPose()
                        && !m.isSleeping()
                        && player.getUUID().equals(m.getOwnerUUID())
                        && TaskCleaner.UID.equals(m.getTask().getUid())
                        && (!m.hasRestriction() || m.getRestrictCenter().distSqr(player.blockPosition())
                        <= (m.getRestrictRadius() * m.getRestrictRadius())));
        if (cleaners.isEmpty()) return;
        // Stick with a Cleaner who is already fuming, otherwise the closest one
        EntityMaid cleaner = cleaners.stream().filter(m -> hasTantrum(m.getUUID())).findFirst()
                .orElseGet(() -> cleaners.stream()
                        .min(Comparator.comparingDouble(m -> m.distanceToSqr(player))).orElseThrow());

        Record record = RECORDS.computeIfAbsent(player.getUUID(), k -> new Record());
        if (now < record.lastOffence || now - record.lastOffence > FORGET_AFTER_TICKS) {
            record.offences = 0;
            record.lastOffence = -FORGET_AFTER_TICKS;
        }
        boolean newOffence = now - record.lastOffence >= SAME_OFFENCE_TICKS;
        if (newOffence) {
            record.offences++;
            record.lastOffence = now;
        }

        Tantrum tantrum = TANTRUMS.get(cleaner.getUUID());
        if (tantrum == null || (!tantrum.started && now - tantrum.createdAt > 200L)) {
            tantrum = new Tantrum(player.getUUID(), now);
            TANTRUMS.put(cleaner.getUUID(), tantrum);
        }
        tantrum.litter.add(event.getEntity().getUUID());
        tantrum.redeemed = false;
        int stage = Math.max(1, Math.min(3, record.offences));
        if (stage > tantrum.stage) {
            tantrum.escalated = tantrum.started;
            tantrum.stage = stage;
        }
    }

    @SubscribeEvent
    public static void onPickup(PlayerEvent.ItemPickupEvent event) {
        if (TANTRUMS.isEmpty()) return;
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;
        UUID picked = event.getOriginalEntity().getUUID();
        for (Tantrum t : TANTRUMS.values()) {
            if (!t.playerId.equals(event.getEntity().getUUID()) || !t.litter.remove(picked)) continue;
            // Stacks that merged on the floor leave dead ids behind; forget those too
            t.litter.removeIf(id -> level.getEntity(id) == null);
            if (t.litter.isEmpty()) t.redeemed = true;
        }
    }

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getAmount() > 0.0f) {
            // Real damage: playtime is over, immediately
            ABORT_UNTIL.put(player.getUUID(), player.level().getGameTime() + 200L);
        }
    }

    public static Tantrum getTantrum(UUID maidId) {
        return TANTRUMS.get(maidId);
    }

    public static boolean hasTantrum(UUID maidId) {
        return TANTRUMS.containsKey(maidId);
    }

    public static void endTantrum(UUID maidId) {
        Tantrum t = TANTRUMS.remove(maidId);
        // A finished rampage wipes the slate, so the next offence starts with a scolding again
        if (t != null && t.stage >= 3) RECORDS.remove(t.playerId);
    }

    public static boolean isAborted(UUID playerId, long now) {
        Long until = ABORT_UNTIL.get(playerId);
        return until != null && now < until && until - now <= 200L;
    }

    public static boolean hasHostiles(ServerLevel level, LivingEntity around) {
        return !level.getEntitiesOfClass(Monster.class,
                around.getBoundingBox().inflate(12.0, 6.0, 12.0), Monster::isAlive).isEmpty();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        RECORDS.clear();
        TANTRUMS.clear();
        ABORT_UNTIL.clear();
    }

    private CleanerLitterEvents() {}
}
