package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidMoveToBlockTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.MaidPathFindingBFS;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import org.jetbrains.annotations.Nullable;

/**
 * Shared base for gathering move tasks (Miner, Shoveler, Lumberjack).
 *
 * Fixes three major issues in vanilla TLM's MaidMoveToBlockTask when targeting solid blocks
 * like ores in cave walls/ceilings, ledges, or tree trunks:
 * 1. Expands MaidPathFindingBFS vertical range to match MaidOverdriveConfig.SEARCH_VERTICAL_RANGE.
 * 2. Finds a real walkable stand position within eye-height mining reach (handling wall ores,
 *    ceiling ores up to 3 blocks high, floor ores, and ledges) instead of rejecting any block
 *    without a walkable node on the exact same Y level.
 * 3. Sets WALK_TARGET to the walkable stand position while setting TARGET_POS and LOOK_TARGET
 *    to the actual target block, preventing the pathfinder from stalling against solid walls.
 */
public abstract class AbstractGatheringMoveTask extends MaidMoveToBlockTask {
    protected final float moveSpeed;
    protected final double reachDistance;
    @Nullable
    private BlockPos lastWorkPos;

    protected AbstractGatheringMoveTask(float movementSpeed, double reachDistance) {
        super(movementSpeed, MaidOverdriveConfig.SEARCH_VERTICAL_RANGE.get());
        this.moveSpeed = movementSpeed;
        this.reachDistance = reachDistance;
    }

    @Override
    protected MaidPathFindingBFS getOrCreateArrivalMap(ServerLevel worldIn, EntityMaid maid) {
        int verticalBfs = Math.max(7, MaidOverdriveConfig.SEARCH_VERTICAL_RANGE.get() + 2);
        return new MaidPathFindingBFS(
                maid.getNavigation().getNodeEvaluator(),
                worldIn,
                maid,
                maid.searchRadius(),
                verticalBfs
        );
    }

    /**
     * Hook invoked once before a full area scan begins (e.g. to cache the maid's filter profile).
     */
    protected void beforeSearch(ServerLevel worldIn, EntityMaid maid) {
    }

    /**
     * Hook invoked after a scan completes (e.g. to clear temporary per-scan caches).
     */
    protected void afterSearch() {
    }

    @Override
    protected void start(ServerLevel worldIn, EntityMaid maid, long gameTimeIn) {
        this.searchForReachableBlock(worldIn, maid);
    }

    protected void searchForReachableBlock(ServerLevel worldIn, EntityMaid maid) {
        MaidPathFindingBFS pathFinding = this.getOrCreateArrivalMap(worldIn, maid);
        beforeSearch(worldIn, maid);
        try {
            BlockPos origin = getSearchOrigin(maid);
            int horizontalRange = this.getHorizontalSearchRange(maid);
            int verticalRange = MaidOverdriveConfig.SEARCH_VERTICAL_RANGE.get();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            BlockPos.MutableBlockPos standCursor = new BlockPos.MutableBlockPos();

            for (int y = 0; y <= verticalRange; y = y > 0 ? -y : 1 - y) {
                for (int r = 0; r <= horizontalRange; r++) {
                    for (int x = 0; x <= r; x = x > 0 ? -x : 1 - x) {
                        for (int z = x < r && x > -r ? r : 0; z <= r; z = z > 0 ? -z : 1 - z) {
                            cursor.setWithOffset(origin, x, y, z);
                            if (!maid.isWithinRestriction(cursor)) {
                                continue;
                            }
                            if (!isWithinOwnerFollowRange(maid, cursor)) {
                                continue;
                            }
                            if (!this.shouldMoveTo(worldIn, maid, cursor)) {
                                continue;
                            }
                            BlockPos standPos = findReachableStandPos(worldIn, maid, pathFinding, cursor, standCursor);
                            if (standPos != null) {
                                BlockPos targetImmutable = cursor.immutable();
                                maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                                        new WalkTarget(standPos, this.moveSpeed, 1));
                                maid.getBrain().setMemory(MemoryModuleType.LOOK_TARGET,
                                        new BlockPosTracker(targetImmutable));
                                maid.getBrain().setMemory(InitEntities.TARGET_POS.get(),
                                        new BlockPosTracker(targetImmutable));
                                this.lastWorkPos = targetImmutable;
                                int nextDelay = MaidOverdriveConfig.ENABLE_AI_OPTIMIZATION.get()
                                        ? MaidOverdriveConfig.AI_ACTIVE_RECHECK_TICKS.get()
                                        : 5;
                                this.setNextCheckTickCount(nextDelay);
                                return;
                            }
                        }
                    }
                }
            }
            this.lastWorkPos = null;
        } finally {
            afterSearch();
            this.clearCurrentArrivalMap(pathFinding);
        }
    }

    private BlockPos getSearchOrigin(EntityMaid maid) {
        if (this.lastWorkPos != null && maid.isWithinRestriction(this.lastWorkPos)) {
            return this.lastWorkPos;
        }
        if (maid.hasRestriction()) {
            return maid.getRestrictCenter();
        }
        return maid.blockPosition();
    }

    private boolean isWithinOwnerFollowRange(EntityMaid maid, BlockPos pos) {
        if (maid.isHomeModeEnable()) {
            return true;
        }
        LivingEntity owner = maid.getOwner();
        return owner == null || pos.closerToCenterThan(owner.position(), 8.0D);
    }

    /**
     * Finds the closest walkable stand position from which the maid's eyes are within
     * reachDistance of targetPos. Checks vertical offsets dy = 0, -1, -2, -3, +1 around
     * targetPos so ores in cave walls, ceilings, floors, and ledges are all reliably reached.
     */
    @Nullable
    protected BlockPos findReachableStandPos(ServerLevel level, EntityMaid maid,
                                             MaidPathFindingBFS pathFinding,
                                             BlockPos targetPos,
                                             BlockPos.MutableBlockPos scratch) {
        double maxReachSq = (this.reachDistance - 0.25D) * (this.reachDistance - 0.25D);
        double eyeHeight = maid.getEyeHeight();
        int tx = targetPos.getX();
        int ty = targetPos.getY();
        int tz = targetPos.getZ();

        // Check vertical offsets (0, -1, -2, -3, +1) so we pick the closest natural floor tile
        // beside or beneath the target block.
        int[] dyOrder = {0, -1, -2, -3, 1};
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (int dy : dyOrder) {
            int sy = ty + dy;
            double dyEye = (ty + 0.5D) - (sy + eyeHeight);
            double dyEyeSq = dyEye * dyEye;
            if (dyEyeSq > maxReachSq) {
                continue;
            }
            for (int dx = -2; dx <= 2; dx++) {
                double dxSq = (double) dx * (double) dx;
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    double reachSq = dxSq + dyEyeSq + (double) dz * (double) dz;
                    if (reachSq > maxReachSq) {
                        continue;
                    }
                    int sx = tx + dx;
                    int sz = tz + dz;
                    scratch.set(sx, sy, sz);
                    if (!pathFinding.canPathReach(scratch)) {
                        continue;
                    }
                    // MaidPathFindingBFS.canPathReach(p) returns true if p OR p.above() is walkable.
                    // Ensure the actual WALK_TARGET we return is a passable foot position.
                    BlockPos candidateWalkPos;
                    if (level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty()) {
                        candidateWalkPos = scratch.immutable();
                    } else {
                        double dyAbove = (ty + 0.5D) - (sy + 1 + eyeHeight);
                        double aboveReachSq = dxSq + dyAbove * dyAbove + (double) dz * (double) dz;
                        scratch.set(sx, sy + 1, sz);
                        if (aboveReachSq <= maxReachSq
                                && level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty()) {
                            candidateWalkPos = scratch.immutable();
                        } else {
                            continue;
                        }
                    }

                    double maidDistSq = candidateWalkPos.distSqr(maid.blockPosition());
                    if (maidDistSq < bestDistSq) {
                        bestDistSq = maidDistSq;
                        best = candidateWalkPos;
                        if (maidDistSq <= 1.0D) {
                            return best;
                        }
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }
}
