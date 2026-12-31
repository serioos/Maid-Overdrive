package com.maidoverdrive.ai.core;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Monitors maids that have an active TARGET_POS and detects both:
 * 1. Movement stalls while walking to a target (less than 0.35 blocks over 50 ticks).
 * 2. Orphaned targets where WALK_TARGET already completed/cleared but the maid still
 *    could not reach or break TARGET_POS (recovers within 20 ticks instead of soft-locking).
 * Attempts a gentle hop at tick 25, then clears the stale target and temporarily blacklists
 * the unreachable block.
 */
public class MaidStuckRecoveryBehavior extends Behavior<EntityMaid> {
    private static final Map<UUID, Map<BlockPos, Long>> TEMP_BLACKLIST = new ConcurrentHashMap<>();
    private static final long BLACKLIST_TICKS = 300L; // 15 seconds

    private Vec3 lastPos = Vec3.ZERO;
    private BlockPos lastTargetPos = null;
    private int stuckTicks = 0;

    public MaidStuckRecoveryBehavior() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED,
                InitEntities.TARGET_POS.get(), MemoryStatus.VALUE_PRESENT
        ), 200);
    }

    public static void removeMaid(UUID maidId) {
        TEMP_BLACKLIST.remove(maidId);
    }

    public static void clearAll() {
        TEMP_BLACKLIST.clear();
    }

    public static boolean isTemporarilyBlacklisted(EntityMaid maid, BlockPos pos, long gameTime) {
        Map<BlockPos, Long> map = TEMP_BLACKLIST.get(maid.getUUID());
        if (map == null || map.isEmpty()) return false;
        Long expiry = map.get(pos);
        if (expiry == null) return false;
        if (gameTime >= expiry) {
            map.remove(pos);
            if (map.isEmpty()) {
                TEMP_BLACKLIST.remove(maid.getUUID(), map);
            }
            return false;
        }
        return true;
    }

    public static void blacklistBriefly(EntityMaid maid, BlockPos pos, long gameTime) {
        if (TEMP_BLACKLIST.size() > 64) {
            TEMP_BLACKLIST.entrySet().removeIf(entry -> {
                entry.getValue().entrySet().removeIf(e -> gameTime >= e.getValue());
                return entry.getValue().isEmpty();
            });
        }
        Map<BlockPos, Long> map = TEMP_BLACKLIST.computeIfAbsent(maid.getUUID(), id -> new ConcurrentHashMap<>());
        if (map.size() > 32) {
            map.entrySet().removeIf(e -> gameTime >= e.getValue());
        }
        map.put(pos.immutable(), gameTime + BLACKLIST_TICKS);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        return MaidOverdriveConfig.ENABLE_STUCK_RECOVERY.get()
                && !maid.isInSittingPose()
                && !maid.isPassenger();
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        BlockPos currentTarget = maid.getBrain().getMemory(InitEntities.TARGET_POS.get())
                .map(t -> t.currentBlockPosition().immutable())
                .orElse(null);
        if (currentTarget == null || !currentTarget.equals(lastTargetPos)) {
            lastPos = maid.position();
            lastTargetPos = currentTarget;
            stuckTicks = 0;
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return maid.getBrain().hasMemoryValue(InitEntities.TARGET_POS.get()) && !maid.isInSittingPose();
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        BlockPos currentTarget = maid.getBrain().getMemory(InitEntities.TARGET_POS.get())
                .map(t -> t.currentBlockPosition().immutable())
                .orElse(null);
        if (currentTarget != null && !currentTarget.equals(lastTargetPos)) {
            lastTargetPos = currentTarget;
            lastPos = maid.position();
            stuckTicks = 0;
        }

        boolean hasWalkTarget = maid.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET);
        if (maid.position().distanceToSqr(lastPos) < 0.12) {
            stuckTicks++;
            if (hasWalkTarget && stuckTicks == 25 && maid.onGround()) {
                maid.getJumpControl().jump();
            }
            int threshold = hasWalkTarget ? 50 : 20;
            if (stuckTicks >= threshold) {
                if (currentTarget != null) {
                    blacklistBriefly(maid, currentTarget, gameTime);
                }
                maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
                maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                maid.getNavigation().stop();
                stuckTicks = 0;
                lastTargetPos = null;
            }
        } else {
            lastPos = maid.position();
            stuckTicks = 0;
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        if (!maid.getBrain().hasMemoryValue(InitEntities.TARGET_POS.get())) {
            stuckTicks = 0;
            lastTargetPos = null;
        }
    }
}
