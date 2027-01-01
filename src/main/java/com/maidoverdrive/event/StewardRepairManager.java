package com.maidoverdrive.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.task.TaskSteward;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Event-driven explosion damage recorder for Steward maids.
 * Hooks ExplosionEvent.Detonate to capture destroyed structural blocks inside nearby
 * Steward Home radii into a strictly bounded repair queue (zero per-tick scanning).
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class StewardRepairManager {

    public record RepairEntry(BlockPos pos, BlockState state, long recordedTick) {}

    private static final Map<ResourceKey<Level>, Deque<RepairEntry>> QUEUES = new ConcurrentHashMap<>();

    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        List<BlockPos> affected = event.getAffectedBlocks();
        if (affected.isEmpty()) return;

        BlockPos origin = BlockPos.containing(event.getExplosion().getPosition());
        AABB search = new AABB(origin).inflate(48.0);
        List<EntityMaid> stewards = level.getEntitiesOfClass(EntityMaid.class, search,
                m -> m.isAlive() && TaskSteward.UID.equals(m.getTask().getUid()));
        if (stewards.isEmpty()) return;

        int maxQueue = MaidOverdriveConfig.STEWARD_MAX_REPAIR_QUEUE.get();
        Deque<RepairEntry> queue = QUEUES.computeIfAbsent(level.dimension(), k -> new ArrayDeque<>());
        long now = level.getGameTime();

        synchronized (queue) {
            for (BlockPos pos : affected) {
                if (queue.size() >= maxQueue) break;
                BlockState state = level.getBlockState(pos);
                if (!isRepairableStructureBlock(state)) continue;

                // Only record blocks inside at least one Steward's Home radius
                boolean covered = false;
                for (EntityMaid steward : stewards) {
                    BlockPos center = steward.hasRestriction() ? steward.getRestrictCenter() : steward.blockPosition();
                    double rad = steward.hasRestriction() ? Math.max(12.0, steward.getRestrictRadius()) : 20.0;
                    if (center.distSqr(pos) <= rad * rad) {
                        covered = true;
                        break;
                    }
                }
                if (covered) {
                    queue.addLast(new RepairEntry(pos.immutable(), state, now));
                }
            }
        }
    }

    private static boolean isRepairableStructureBlock(BlockState state) {
        if (state.isAir() || state.liquid() || !state.getFluidState().isEmpty()) return false;
        if (state.getBlock() instanceof EntityBlock) return false;
        if (state.getBlock().asItem() == Items.AIR) return false;
        // Skip raw natural terrain / explosives so Stewards rebuild structures cleanly
        return !state.is(Blocks.TNT)
                && !state.is(Blocks.BEDROCK)
                && !state.is(Blocks.FIRE)
                && !state.is(Blocks.SOUL_FIRE)
                // Leave natural terrain as a crater; rebuild structures only
                && !state.is(BlockTags.DIRT)
                && !state.is(BlockTags.SAND)
                && !state.is(BlockTags.LEAVES)
                && !state.is(Blocks.GRAVEL)
                && !state.is(Blocks.TALL_GRASS)
                && !state.is(Blocks.GRASS);
    }

    public static Optional<RepairEntry> findNextRepair(ServerLevel level, BlockPos center, int radius) {
        Deque<RepairEntry> queue = QUEUES.get(level.dimension());
        if (queue == null || queue.isEmpty()) return Optional.empty();
        long now = level.getGameTime();
        double maxDistSq = (double) radius * (double) radius;

        synchronized (queue) {
            Iterator<RepairEntry> it = queue.iterator();
            while (it.hasNext()) {
                RepairEntry entry = it.next();
                // Expire entries older than 20 minutes (24000 ticks)
                if (now - entry.recordedTick() > 24000L) {
                    it.remove();
                    continue;
                }
                if (!level.isLoaded(entry.pos())) continue;
                BlockState current = level.getBlockState(entry.pos());
                if (current.is(entry.state().getBlock())) {
                    // Already repaired
                    it.remove();
                    continue;
                }
                if (center.distSqr(entry.pos()) <= maxDistSq) {
                    return Optional.of(entry);
                }
            }
        }
        return Optional.empty();
    }

    public static void markRepaired(ServerLevel level, BlockPos pos) {
        Deque<RepairEntry> queue = QUEUES.get(level.dimension());
        if (queue == null) return;
        synchronized (queue) {
            queue.removeIf(e -> e.pos().equals(pos));
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        QUEUES.clear();
    }

    private StewardRepairManager() {}
}
