package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidMoveToBlockTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.MaidPathFindingBFS;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Shared base for gathering move tasks (Miner, Shoveler, Lumberjack).
 *
 * Ensures maids respect their configured Home Mode work radius, pause gathering when their
 * inventory is full, and only target blocks that are:
 * 1. Exposed (not completely buried inside solid blocks).
 * 2. Reachable from a real walkable floor tile within comfortable reach
 *    (up to 3 blocks above feet and 1 block below feet, never standing directly on top of the target).
 * 3. Actually in unobstructed line of sight from that stand position via ClipContext raycast.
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
    protected boolean checkExtraStartConditions(ServerLevel worldIn, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        return super.checkExtraStartConditions(worldIn, maid) && MaidChestHelper.hasEmptySlot(maid);
    }

    @Override
    protected int getHorizontalSearchRange(EntityMaid maid) {
        return BlockFilterHelper.getEffectiveWorkRadius(maid);
    }

    @Override
    protected MaidPathFindingBFS getOrCreateArrivalMap(ServerLevel worldIn, EntityMaid maid) {
        int verticalBfs = Math.max(7, MaidOverdriveConfig.SEARCH_VERTICAL_RANGE.get() + 2);
        return new MaidPathFindingBFS(
                maid.getNavigation().getNodeEvaluator(),
                worldIn,
                maid,
                (float) BlockFilterHelper.getEffectiveWorkRadius(maid),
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
                            if (!BlockFilterHelper.isWithinWorkArea(maid, cursor)) {
                                continue;
                            }
                            if (!isWithinOwnerFollowRange(maid, cursor)) {
                                continue;
                            }
                            if (!this.shouldMoveTo(worldIn, maid, cursor)) {
                                continue;
                            }
                            if (!hasExposedFace(worldIn, cursor, standCursor)) {
                                continue;
                            }
                            BlockPos standPos = findReachableStandPos(worldIn, maid, pathFinding, cursor, standCursor);
                            if (standPos != null) {
                                BlockPos targetImmutable = cursor.immutable();
                                // closeEnoughDist = 0 so the maid walks all the way to standPos instead of stopping short
                                maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                                        new WalkTarget(standPos, this.moveSpeed, 0));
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
        int workRadius = BlockFilterHelper.getEffectiveWorkRadius(maid);
        if (this.lastWorkPos != null
                && BlockFilterHelper.isWithinWorkArea(maid, this.lastWorkPos)
                && isWithinOwnerFollowRange(maid, this.lastWorkPos)
                && this.lastWorkPos.closerThan(maid.blockPosition(), Math.max(16.0D, (double) workRadius))) {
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
     * Fast pre-filter: returns true only if at least one of the 6 adjacent blocks is not a
     * full solid block, immediately skipping ores completely buried inside walls or floors.
     */
    private boolean hasExposedFace(ServerLevel level, BlockPos targetPos, BlockPos.MutableBlockPos scratch) {
        for (Direction dir : Direction.values()) {
            scratch.setWithOffset(targetPos, dir);
            if (!level.getBlockState(scratch).isCollisionShapeFullBlock(level, scratch)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Verifies that a block can actually be seen (unobstructed by other solid blocks) from
     * the maid's eye position when standing at standPos.
     */
    private boolean hasLineOfSight(ServerLevel level, EntityMaid maid, BlockPos standPos, BlockPos targetPos,
                                   BlockPos.MutableBlockPos scratch) {
        double eyeX = standPos.getX() + 0.5D;
        double eyeY = standPos.getY() + maid.getEyeHeight();
        double eyeZ = standPos.getZ() + 0.5D;
        Vec3 eyePos = new Vec3(eyeX, eyeY, eyeZ);

        // 1. Direct ray to block center
        Vec3 center = Vec3.atCenterOf(targetPos);
        if (canHitTarget(level, maid, eyePos, center, targetPos)) {
            return true;
        }

        // 2. Ray to any exposed face facing toward the maid (handles edges/ledges/ceilings cleanly)
        for (Direction dir : Direction.values()) {
            double dot = (eyeX - center.x) * dir.getStepX()
                    + (eyeY - center.y) * dir.getStepY()
                    + (eyeZ - center.z) * dir.getStepZ();
            if (dot <= 0.0D) {
                continue;
            }
            scratch.setWithOffset(targetPos, dir);
            if (level.getBlockState(scratch).isCollisionShapeFullBlock(level, scratch)) {
                continue;
            }
            Vec3 facePoint = new Vec3(
                    center.x + dir.getStepX() * 0.45D,
                    center.y + dir.getStepY() * 0.45D,
                    center.z + dir.getStepZ() * 0.45D
            );
            if (canHitTarget(level, maid, eyePos, facePoint, targetPos)) {
                return true;
            }
        }
        return false;
    }

    private boolean canHitTarget(ServerLevel level, EntityMaid maid, Vec3 from, Vec3 to, BlockPos targetPos) {
        BlockHitResult hit = level.clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, maid));
        if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(targetPos)) {
            return true;
        }
        // Handle targets with empty collision shapes (e.g. 1-layer snow)
        if (hit.getType() == HitResult.Type.MISS
                && level.getBlockState(targetPos).getCollisionShape(level, targetPos).isEmpty()) {
            return true;
        }
        return false;
    }

    private boolean isValidStandTile(ServerLevel level, int x, int y, int z, BlockPos.MutableBlockPos scratch) {
        // Feet and head must be passable, and the block below must have solid support
        scratch.set(x, y, z);
        if (!level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty()) {
            return false;
        }
        scratch.set(x, y + 1, z);
        if (!level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty()) {
            return false;
        }
        scratch.set(x, y - 1, z);
        return !level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty();
    }

    /**
     * Finds the closest real walkable stand position from which the maid can comfortably reach
     * AND directly see targetPos. Allows vertical offset dy in {0, -1, +1, -2, -3} so maids can
     * reach blocks 1 below feet, at feet/eye level, right above their head (2 above feet), and
     * up to 3 blocks above where they are standing.
     */
    @Nullable
    protected BlockPos findReachableStandPos(ServerLevel level, EntityMaid maid,
                                             MaidPathFindingBFS pathFinding,
                                             BlockPos targetPos,
                                             BlockPos.MutableBlockPos scratch) {
        // Leave a 1.0-block safety margin inside reachDistance so arrival always triggers breaking
        double maxStandReach = Math.max(2.5D, this.reachDistance - 1.0D);
        double maxReachSq = maxStandReach * maxStandReach;
        double eyeHeight = maid.getEyeHeight();
        BlockPos maidPos = maid.blockPosition();
        int tx = targetPos.getX();
        int ty = targetPos.getY();
        int tz = targetPos.getZ();

        // Allow blocks at feet (dy=0), eye/head (dy=-1), 1 below feet (dy=+1),
        // 2 above feet / right above head (dy=-2), and 3 above feet (dy=-3).
        int[] dyOrder = {0, -1, 1, -2, -3};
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
                    // Never choose to stand directly on top of the block we are about to mine/dig
                    if (dx == 0 && dy == 1 && dz == 0) {
                        continue;
                    }
                    double reachSq = dxSq + dyEyeSq + (double) dz * (double) dz;
                    if (reachSq > maxReachSq) {
                        continue;
                    }
                    int sx = tx + dx;
                    int sz = tz + dz;
                    boolean isCurrentPos = (sx == maidPos.getX() && sy == maidPos.getY() && sz == maidPos.getZ());
                    if (!isCurrentPos) {
                        if (!isValidStandTile(level, sx, sy, sz, scratch)) {
                            continue;
                        }
                        scratch.set(sx, sy, sz);
                        if (!pathFinding.canPathReach(scratch)) {
                            continue;
                        }
                    }
                    BlockPos candidateWalkPos = new BlockPos(sx, sy, sz);
                    if (!hasLineOfSight(level, maid, candidateWalkPos, targetPos, scratch)) {
                        continue;
                    }

                    double maidDistSq = candidateWalkPos.distSqr(maidPos);
                    if (maidDistSq < bestDistSq) {
                        bestDistSq = maidDistSq;
                        best = candidateWalkPos;
                        if (maidDistSq <= 1.0D) {
                            return best;
                        }
                    }
                }
            }
        }
        return best;
    }
}
