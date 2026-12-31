package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidMoveToBlockTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.MaidPathFindingBFS;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.maidoverdrive.ai.core.MaidSmartDepositBehavior;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.mixin.MaidCheckRateTaskAccessor;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Shared base for gathering move tasks (Miner, Shoveler, Lumberjack).
 *
 * Ensures maids respect their configured Home Mode work radius, pause gathering when their
 * inventory is full, never trigger synchronous chunk loads across unloaded boundaries, and
 * only target blocks that are exposed, reachable, and in unobstructed line of sight.
 */
public abstract class AbstractGatheringMoveTask extends MaidMoveToBlockTask {
    protected final float moveSpeed;
    protected final double reachDistance;
    @Nullable
    private BlockPos lastWorkPos;
    @Nullable
    private ResourceKey<Level> lastWorkDim;

    protected AbstractGatheringMoveTask(float movementSpeed, double reachDistance) {
        super(movementSpeed, 8);
        this.moveSpeed = movementSpeed;
        this.reachDistance = reachDistance;
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel worldIn, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        return super.checkExtraStartConditions(worldIn, maid)
                && MaidChestHelper.hasEmptySlot(maid)
                && !MaidSmartDepositBehavior.shouldPauseForDeposit(maid);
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
        if (this.lastWorkDim != null && !this.lastWorkDim.equals(worldIn.dimension())) {
            this.lastWorkPos = null;
        }
        this.lastWorkDim = worldIn.dimension();

        MaidPathFindingBFS pathFinding = null;
        BlockFilterData filterData = BlockFilterHelper.getFilterData(maid);
        beforeSearch(worldIn, maid);
        try {
            BlockPos origin = getSearchOrigin(maid);
            int horizontalRange = BlockFilterHelper.getEffectiveWorkRadius(maid, filterData);
            int verticalRange = MaidOverdriveConfig.SEARCH_VERTICAL_RANGE.get();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            BlockPos.MutableBlockPos standCursor = new BlockPos.MutableBlockPos();

            for (int y = 0; y <= verticalRange; y = y > 0 ? -y : 1 - y) {
                for (int r = 0; r <= horizontalRange; r++) {
                    for (int x = 0; x <= r; x = x > 0 ? -x : 1 - x) {
                        for (int z = x < r && x > -r ? r : 0; z <= r; z = z > 0 ? -z : 1 - z) {
                            cursor.setWithOffset(origin, x, y, z);
                            if (!worldIn.isLoaded(cursor)) {
                                continue;
                            }
                            if (!BlockFilterHelper.isWithinWorkArea(maid, cursor, filterData)) {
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
                            if (pathFinding == null) {
                                pathFinding = this.getOrCreateArrivalMap(worldIn, maid);
                            }
                            BlockPos standPos = findReachableStandPos(worldIn, maid, pathFinding, cursor, standCursor);
                            if (standPos != null) {
                                BlockPos targetImmutable = cursor.immutable();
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
                                ((MaidCheckRateTaskAccessor) this).maidoverdrive$setNextCheckTickCountRaw(nextDelay);
                                return;
                            }
                        }
                    }
                }
            }
            this.lastWorkPos = null;
            // Apply raw idle backoff (bypassing MixinMaidCheckRateTask scaling) so idle maids don't spam scans
            ((MaidCheckRateTaskAccessor) this).maidoverdrive$setNextCheckTickCountRaw(30);
        } finally {
            afterSearch();
            if (pathFinding != null) {
                this.clearCurrentArrivalMap(pathFinding);
            }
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
            if (!level.isLoaded(scratch)) {
                continue;
            }
            if (!level.getBlockState(scratch).isCollisionShapeFullBlock(level, scratch)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Public line-of-sight check from the maid's current eye position to targetPos,
     * used by break/dig tasks to prevent breaking blocks straight through solid walls.
     */
    public static boolean hasDirectLineOfSight(ServerLevel level, EntityMaid maid, BlockPos targetPos) {
        if (!level.isLoaded(targetPos)) {
            return false;
        }
        return hasLineOfSightFromEye(level, maid, maid.getEyePosition(), targetPos, new BlockPos.MutableBlockPos());
    }

    private boolean hasLineOfSight(ServerLevel level, EntityMaid maid, int sx, int sy, int sz,
                                   BlockPos targetPos, BlockPos.MutableBlockPos scratch) {
        Vec3 eyePos = new Vec3(sx + 0.5D, sy + maid.getEyeHeight(), sz + 0.5D);
        return hasLineOfSightFromEye(level, maid, eyePos, targetPos, scratch);
    }

    private static boolean hasLineOfSightFromEye(ServerLevel level, EntityMaid maid, Vec3 eyePos,
                                                 BlockPos targetPos, BlockPos.MutableBlockPos scratch) {
        // 1. Direct ray to block center
        Vec3 center = Vec3.atCenterOf(targetPos);
        if (canHitTarget(level, maid, eyePos, center, targetPos)) {
            return true;
        }

        // 2. Ray to any exposed face facing toward the maid (handles edges/ledges/ceilings cleanly)
        for (Direction dir : Direction.values()) {
            double dot = (eyePos.x - center.x) * dir.getStepX()
                    + (eyePos.y - center.y) * dir.getStepY()
                    + (eyePos.z - center.z) * dir.getStepZ();
            if (dot <= 0.0D) {
                continue;
            }
            scratch.setWithOffset(targetPos, dir);
            if (!level.isLoaded(scratch) || level.getBlockState(scratch).isCollisionShapeFullBlock(level, scratch)) {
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

    private static boolean canHitTarget(ServerLevel level, EntityMaid maid, Vec3 from, Vec3 to, BlockPos targetPos) {
        BlockHitResult hit = level.clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, maid));
        if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(targetPos)) {
            return true;
        }
        if (hit.getType() == HitResult.Type.MISS
                && level.getBlockState(targetPos).getCollisionShape(level, targetPos).isEmpty()) {
            return true;
        }
        return false;
    }

    private boolean isValidStandTile(ServerLevel level, int x, int y, int z, BlockPos.MutableBlockPos scratch) {
        scratch.set(x, y, z);
        if (!level.isLoaded(scratch) || !level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty()) {
            return false;
        }
        scratch.set(x, y + 1, z);
        if (!level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty()) {
            return false;
        }
        scratch.set(x, y - 1, z);
        return !level.getBlockState(scratch).getCollisionShape(level, scratch).isEmpty();
    }

    @Nullable
    protected BlockPos findReachableStandPos(ServerLevel level, EntityMaid maid,
                                             MaidPathFindingBFS pathFinding,
                                             BlockPos targetPos,
                                             BlockPos.MutableBlockPos scratch) {
        double maxStandReach = Math.max(2.5D, this.reachDistance - 1.0D);
        double maxReachSq = maxStandReach * maxStandReach;
        double eyeHeight = maid.getEyeHeight();
        BlockPos maidPos = maid.blockPosition();
        int mx = maidPos.getX();
        int my = maidPos.getY();
        int mz = maidPos.getZ();
        int tx = targetPos.getX();
        int ty = targetPos.getY();
        int tz = targetPos.getZ();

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
                    if (dx == 0 && dy == 1 && dz == 0) {
                        continue;
                    }
                    double reachSq = dxSq + dyEyeSq + (double) dz * (double) dz;
                    if (reachSq > maxReachSq) {
                        continue;
                    }
                    int sx = tx + dx;
                    int sz = tz + dz;

                    // Fast integer distance check BEFORE pathfinding, raycasting, or BlockPos allocation
                    double dmx = sx - mx;
                    double dmy = sy - my;
                    double dmz = sz - mz;
                    double maidDistSq = dmx * dmx + dmy * dmy + dmz * dmz;
                    if (maidDistSq >= bestDistSq) {
                        continue;
                    }

                    boolean isCurrentPos = (sx == mx && sy == my && sz == mz);
                    if (!isCurrentPos) {
                        if (!isValidStandTile(level, sx, sy, sz, scratch)) {
                            continue;
                        }
                        scratch.set(sx, sy, sz);
                        if (!pathFinding.canPathReach(scratch)) {
                            continue;
                        }
                    }
                    if (!hasLineOfSight(level, maid, sx, sy, sz, targetPos, scratch)) {
                        continue;
                    }

                    bestDistSq = maidDistSq;
                    best = new BlockPos(sx, sy, sz);
                    if (maidDistSq <= 1.0D) {
                        return best;
                    }
                }
            }
        }
        return best;
    }
}
