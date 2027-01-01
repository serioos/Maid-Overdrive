package com.maidoverdrive.ai.task;

import com.maidoverdrive.util.MaidPermissions;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.core.MaidSmartDepositBehavior;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.StripMinerConfig;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.MaidStatusTracker;
import com.maidoverdrive.util.MaidToolHelper;
import com.maidoverdrive.util.VeinFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraftforge.items.IItemHandler;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Quarry Strip-Miner AI:
 * - Quarry Mode (two corners linked via Binding Wand): systematically excavates the marked 3D area top-down.
 * - 3x3 Tunnel Mode: mines a clean, straight 3x3 strip-mine tunnel in her configured direction,
 *   optionally bridging over lava/cave floor gaps and plugging adjacent lava/water pockets.
 * Respects loaded chunk boundaries, fluid hazards, torch protection, deposit pauses, and 3x3 tunnel bounds.
 */
public class MaidStripMinerTask extends Behavior<EntityMaid> {
    private static final Map<UUID, BlockPos> TUNNEL_ORIGINS = new ConcurrentHashMap<>();
    private static final Direction[] CARDINAL_DIRS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private BlockPos targetBlock = null;
    private BlockPos standTarget = null;
    private BlockPos currentSliceCenter = null;
    private boolean isBridgePlacement = false;
    private int scanCooldown = 0;
    private int emptyScanStreak = 0;
    private int lastQuarryY = Integer.MAX_VALUE;
    private int lastTunnelD = 1;

    public MaidStripMinerTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 200);
    }

    public static void resetTunnelOrigin(UUID maidId) {
        TUNNEL_ORIGINS.remove(maidId);
    }

    public static void removeMaidOrigin(UUID maidId) {
        TUNNEL_ORIGINS.remove(maidId);
    }

    public static void clearAllOrigins() {
        TUNNEL_ORIGINS.clear();
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        if (MaidSmartDepositBehavior.shouldPauseForDeposit(maid)) {
            return false;
        }
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = 6;

        if (!MaidChestHelper.hasEmptySlot(maid)) {
            MaidStatusTracker.setStatus(maid, MaidStatus.INVENTORY_FULL);
            scanCooldown = 20;
            return false;
        }

        if (!MaidToolHelper.hasUsablePickaxe(maid)) {
            boolean low = MaidToolHelper.hasLowDurabilityToolInHand(maid, MaidToolHelper::isPickaxe);
            MaidStatusTracker.setStatus(maid, low ? MaidStatus.TOOL_LOW : MaidStatus.NO_TOOL);
            scanCooldown = 20;
            return false;
        }

        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        StripMinerConfig cfg = data.getStripMinerConfig();

        if (cfg.quarryMode() && cfg.hasMarkedArea()) {
            BlockPos next = findNextQuarryBlock(level, maid, cfg.corner1().get(), cfg.corner2().get());
            if (next != null) {
                this.targetBlock = next;
                this.standTarget = findQuarryStandPos(level, maid, next);
                this.currentSliceCenter = null;
                this.isBridgePlacement = false;
                this.emptyScanStreak = 0;
                MaidStatusTracker.clearStatus(maid);
                return true;
            }
            MaidStatusTracker.clearStatus(maid);
            this.emptyScanStreak = Math.min(3, this.emptyScanStreak + 1);
            scanCooldown = this.emptyScanStreak == 1 ? 30 : (this.emptyScanStreak == 2 ? 60 : 100);
            return false;
        }

        boolean found = findNextTunnelAction(level, maid, data, cfg);
        if (found) {
            this.emptyScanStreak = 0;
        } else {
            this.emptyScanStreak = Math.min(3, this.emptyScanStreak + 1);
            scanCooldown = this.emptyScanStreak == 1 ? 30 : (this.emptyScanStreak == 2 ? 60 : 100);
        }
        return found;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (standTarget != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, standTarget, 0.7f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return targetBlock != null
                && !MaidSmartDepositBehavior.shouldPauseForDeposit(maid)
                && MaidChestHelper.hasEmptySlot(maid)
                && MaidToolHelper.hasUsablePickaxe(maid);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetBlock == null) return;

        if (targetBlock.closerToCenterThan(maid.getEyePosition(), 4.8D)
                && (isBridgePlacement || AbstractGatheringMoveTask.hasDirectLineOfSight(level, maid, targetBlock))) {
            if (isBridgePlacement) {
                boolean placed = tryPlaceFillerBlock(level, maid, targetBlock);
                if (!placed) {
                    MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetBlock, gameTime);
                }
            } else {
                BlockFilterData data = BlockFilterHelper.getFilterData(maid);
                StripMinerConfig cfg = data.getStripMinerConfig();
                int maxPerCycle = MaidOverdriveConfig.STRIP_MINER_BLOCKS_PER_CYCLE.get();
                BlockPos linkedChest = data.getLinkedChest().orElse(null);
                int broken;

                if (cfg.quarryMode() && cfg.hasMarkedArea()) {
                    broken = mineQuarryBatch(level, maid, cfg.corner1().get(), cfg.corner2().get(),
                            targetBlock, maxPerCycle, linkedChest);
                } else {
                    broken = mineSingleOrSlice(level, maid, cfg, targetBlock, maxPerCycle, linkedChest);
                }
                if (broken == 0 && level.isLoaded(targetBlock) && !level.getBlockState(targetBlock).isAir()) {
                    MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetBlock, gameTime);
                }
            }
            targetBlock = null;
            standTarget = null;
            currentSliceCenter = null;
            isBridgePlacement = false;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            scanCooldown = 3;
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, standTarget != null ? standTarget : targetBlock, 0.7f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        // Do not unconditionally blacklist targetBlock on normal interruptions (deposit, combat, timeout)
        targetBlock = null;
        standTarget = null;
        currentSliceCenter = null;
        isBridgePlacement = false;
    }

    private boolean isMineableStripBlock(ServerLevel level, EntityMaid maid, BlockPos pos,
                                         BlockPos.MutableBlockPos fluidScratch) {
        if (!level.isLoaded(pos) || !maid.canDestroyBlock(pos)) return false;
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0) return false;
        if (!state.getFluidState().isEmpty()) return false;
        if (state.hasBlockEntity()) return false;
        // Protect all torch variants (regular, soul, redstone, wall/standing)
        Block b = state.getBlock();
        if (b instanceof TorchBlock || b instanceof WallTorchBlock) return false;
        // Avoid breaching directly into lava or water pockets
        if (VeinFinder.isAdjacentToHazardFluid(level, pos, fluidScratch)) return false;
        return true;
    }

    private boolean equipToolFor(EntityMaid maid, BlockState state) {
        if (state.is(BlockTags.MINEABLE_WITH_SHOVEL) && MaidToolHelper.hasUsableShovel(maid)) {
            return MaidToolHelper.equipBestToolForBlock(maid, state, MaidToolHelper::isShovel);
        }
        return MaidToolHelper.equipBestToolForBlock(maid, state, MaidToolHelper::isPickaxe);
    }

    private BlockPos findNextQuarryBlock(ServerLevel level, EntityMaid maid, BlockPos c1, BlockPos c2) {
        int minX = Math.min(c1.getX(), c2.getX());
        int maxX = Math.max(c1.getX(), c2.getX());
        int minY = Math.min(c1.getY(), c2.getY());
        int maxY = Math.max(c1.getY(), c2.getY());
        int minZ = Math.min(c1.getZ(), c2.getZ());
        int maxZ = Math.max(c1.getZ(), c2.getZ());
        long gameTime = level.getGameTime();
        BlockPos maidPos = maid.blockPosition();
        BlockPos underMaid = maidPos.below();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos fluidScratch = new BlockPos.MutableBlockPos();

        int startY = Math.min(maxY, Math.max(minY, lastQuarryY));
        for (int pass = 0; pass < 2; pass++) {
            int yFrom = (pass == 0) ? startY : maxY;
            int yTo = (pass == 0) ? minY : startY + 1;
            for (int y = yFrom; y >= yTo; y--) {
                BlockPos bestOnLayer = null;
                double bestDist = Double.MAX_VALUE;
                for (int x = minX; x <= maxX; x++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        cursor.set(x, y, z);
                        if (cursor.equals(underMaid)) continue;
                        if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, cursor, gameTime)) continue;
                        if (!isMineableStripBlock(level, maid, cursor, fluidScratch)) continue;
                        double d = cursor.distSqr(maidPos);
                        if (d < bestDist) {
                            bestDist = d;
                            bestOnLayer = cursor.immutable();
                        }
                    }
                }
                if (bestOnLayer != null) {
                    lastQuarryY = y;
                    return bestOnLayer;
                }
            }
        }
        lastQuarryY = maxY;
        return null;
    }

    private int mineQuarryBatch(ServerLevel level, EntityMaid maid, BlockPos c1, BlockPos c2,
                                BlockPos firstPos, int maxBlocks, BlockPos linkedChest) {
        int minX = Math.min(c1.getX(), c2.getX());
        int maxX = Math.max(c1.getX(), c2.getX());
        int minZ = Math.min(c1.getZ(), c2.getZ());
        int maxZ = Math.max(c1.getZ(), c2.getZ());
        int layerY = firstPos.getY();
        int broken = 0;
        BlockPos.MutableBlockPos fluidScratch = new BlockPos.MutableBlockPos();

        if (isMineableStripBlock(level, maid, firstPos, fluidScratch)
                && breakOneBlock(level, maid, firstPos, linkedChest)) {
            broken++;
        }
        if (broken >= maxBlocks) return broken;

        BlockPos underMaid = maid.blockPosition().below();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2 && broken < maxBlocks; dx++) {
            for (int dz = -2; dz <= 2 && broken < maxBlocks; dz++) {
                if (dx == 0 && dz == 0) continue;
                int x = firstPos.getX() + dx;
                int z = firstPos.getZ() + dz;
                if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
                cursor.set(x, layerY, z);
                if (cursor.equals(underMaid)) continue;
                if (!cursor.closerToCenterThan(maid.getEyePosition(), 4.8D)) continue;
                if (!AbstractGatheringMoveTask.hasDirectLineOfSight(level, maid, cursor)) continue;
                if (!MaidChestHelper.hasEmptySlot(maid)) return broken;
                if (isMineableStripBlock(level, maid, cursor, fluidScratch)
                        && breakOneBlock(level, maid, cursor.immutable(), linkedChest)) {
                    broken++;
                }
            }
        }
        return broken;
    }

    private BlockPos findQuarryStandPos(ServerLevel level, EntityMaid maid, BlockPos target) {
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (dx == 0 && dz == 0 && dy == 0) continue;
                    BlockPos cand = target.offset(dx, dy, dz);
                    if (!level.isLoaded(cand)) continue;
                    if (!level.getBlockState(cand).getCollisionShape(level, cand).isEmpty()) continue;
                    if (!level.getBlockState(cand.above()).getCollisionShape(level, cand.above()).isEmpty()) continue;
                    if (level.getBlockState(cand.below()).getCollisionShape(level, cand.below()).isEmpty()) continue;
                    double d = cand.distSqr(maid.blockPosition());
                    if (d < bestDistSq) {
                        bestDistSq = d;
                        best = cand;
                    }
                }
            }
        }
        return best != null ? best : target;
    }

    private boolean findNextTunnelAction(ServerLevel level, EntityMaid maid, BlockFilterData data, StripMinerConfig cfg) {
        BlockPos origin = cfg.tunnelOrigin().orElseGet(() -> {
            BlockPos computed = TUNNEL_ORIGINS.computeIfAbsent(maid.getUUID(), id ->
                    maid.hasRestriction() ? maid.getRestrictCenter().immutable() : maid.blockPosition().immutable());
            if (OverdriveTaskDataKeys.BLOCK_FILTER != null) {
                maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER,
                        data.withStripMinerConfig(cfg.withTunnelOrigin(Optional.of(computed))));
            }
            return computed;
        });
        TUNNEL_ORIGINS.put(maid.getUUID(), origin);

        Direction forward = CARDINAL_DIRS[Math.floorMod(cfg.tunnelDirection(), 4)];
        Direction right = forward.getClockWise();
        int maxLength = MaidOverdriveConfig.STRIP_MINER_MAX_LENGTH.get();
        long gameTime = level.getGameTime();
        boolean bridgeHazards = cfg.bridgeHazards();
        boolean plugFluids = MaidOverdriveConfig.STRIP_MINER_PLUG_FLUIDS.get();
        boolean hasFiller = hasFillerBlock(maid);

        BlockPos.MutableBlockPos sliceCursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos cellCursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos fluidScratch = new BlockPos.MutableBlockPos();
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();
        int fx = forward.getStepX();
        int fz = forward.getStepZ();
        int rx = right.getStepX();
        int rz = right.getStepZ();

        int startD = Math.max(1, Math.min(lastTunnelD, maxLength));
        for (int pass = 0; pass < 2; pass++) {
            int dFrom = (pass == 0) ? startD : 1;
            int dTo = (pass == 0) ? maxLength : startD - 1;
            for (int d = dFrom; d <= dTo; d++) {
                int sx = ox + fx * d;
                int sz = oz + fz * d;
                sliceCursor.set(sx, oy, sz);
                if (!level.isLoaded(sliceCursor)) {
                    break;
                }
                BlockPos prevFloorCenter = new BlockPos(ox + fx * Math.max(0, d - 1), oy, oz + fz * Math.max(0, d - 1));

                // 1. Check floor bridge under this slice (dy = -1, side in {-1, 0, 1})
                if (bridgeHazards && hasFiller) {
                    for (int side = -1; side <= 1; side++) {
                        cellCursor.set(sx + rx * side, oy - 1, sz + rz * side);
                        if (!level.isLoaded(cellCursor)) continue;
                        BlockState floorState = level.getBlockState(cellCursor);
                        if ((floorState.isAir() || !floorState.getFluidState().isEmpty())
                                && !MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, cellCursor, gameTime)) {
                            this.targetBlock = cellCursor.immutable();
                            this.standTarget = prevFloorCenter;
                            this.currentSliceCenter = sliceCursor.immutable();
                            this.isBridgePlacement = true;
                            this.lastTunnelD = d;
                            MaidStatusTracker.clearStatus(maid);
                            return true;
                        }
                    }
                }

                // 2. Plug lava/water directly exposed inside this slice or on its immediate outer shell
                if (bridgeHazards && plugFluids && hasFiller) {
                    for (int side = -2; side <= 2; side++) {
                        for (int dy = 0; dy <= 3; dy++) {
                            if (Math.abs(side) == 2 && dy == 3) continue;
                            cellCursor.set(sx + rx * side, oy + dy, sz + rz * side);
                            if (!level.isLoaded(cellCursor)) continue;
                            FluidState fs = level.getFluidState(cellCursor);
                            if (!fs.isEmpty()
                                    && !MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, cellCursor, gameTime)) {
                                this.targetBlock = cellCursor.immutable();
                                this.standTarget = prevFloorCenter;
                                this.currentSliceCenter = sliceCursor.immutable();
                                this.isBridgePlacement = true;
                                this.lastTunnelD = d;
                                MaidStatusTracker.clearStatus(maid);
                                return true;
                            }
                        }
                    }
                }

                // 3. Mine blocks inside the 3x3 cross-section (dy = 2, 1, 0 top-down, side = 0, -1, 1)
                int[] dyOrder = {2, 1, 0};
                int[] sideOrder = {0, -1, 1};
                for (int dy : dyOrder) {
                    for (int side : sideOrder) {
                        cellCursor.set(sx + rx * side, oy + dy, sz + rz * side);
                        if (!level.isLoaded(cellCursor)) continue;
                        if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, cellCursor, gameTime)) continue;
                        if (isMineableStripBlock(level, maid, cellCursor, fluidScratch)) {
                            this.targetBlock = cellCursor.immutable();
                            this.standTarget = prevFloorCenter;
                            this.currentSliceCenter = sliceCursor.immutable();
                            this.isBridgePlacement = false;
                            this.lastTunnelD = d;
                            MaidStatusTracker.clearStatus(maid);
                            return true;
                        }
                    }
                }
            }
        }
        lastTunnelD = 1;
        MaidStatusTracker.clearStatus(maid);
        scanCooldown = 30;
        return false;
    }

    private int mineSingleOrSlice(ServerLevel level, EntityMaid maid, StripMinerConfig cfg,
                                  BlockPos firstPos, int maxBlocks, BlockPos linkedChest) {
        int broken = 0;
        BlockPos underMaid = maid.blockPosition().below();
        BlockPos.MutableBlockPos fluidScratch = new BlockPos.MutableBlockPos();

        if (!firstPos.equals(underMaid)
                && isMineableStripBlock(level, maid, firstPos, fluidScratch)
                && breakOneBlock(level, maid, firstPos, linkedChest)) {
            broken++;
        }
        if (broken >= maxBlocks || currentSliceCenter == null) return broken;

        // Strictly bound adjacent slice mining to the 3x3 tunnel cross-section around currentSliceCenter
        Direction forward = CARDINAL_DIRS[Math.floorMod(cfg.tunnelDirection(), 4)];
        Direction right = forward.getClockWise();
        int[] dyOrder = {2, 1, 0};
        int[] sideOrder = {0, -1, 1};
        for (int dy : dyOrder) {
            for (int side : sideOrder) {
                if (broken >= maxBlocks || !MaidChestHelper.hasEmptySlot(maid)) return broken;
                BlockPos adj = currentSliceCenter.relative(right, side).above(dy);
                if (adj.equals(firstPos) || adj.equals(underMaid)) continue;
                if (!adj.closerToCenterThan(maid.getEyePosition(), 4.8D)) continue;
                if (!AbstractGatheringMoveTask.hasDirectLineOfSight(level, maid, adj)) continue;
                if (isMineableStripBlock(level, maid, adj, fluidScratch)
                        && breakOneBlock(level, maid, adj, linkedChest)) {
                    broken++;
                }
            }
        }
        return broken;
    }

    private boolean breakOneBlock(ServerLevel level, EntityMaid maid, BlockPos pos, BlockPos linkedChest) {
        BlockState state = level.getBlockState(pos);
        if (!equipToolFor(maid, state)) {
            return false;
        }
        return MaidToolHelper.breakBlockWithTool(level, maid, pos, linkedChest);
    }

    private boolean hasFillerBlock(EntityMaid maid) {
        IItemHandler inv = maid.getAvailableInv(true);
        for (int i = 0; i < inv.getSlots(); i++) {
            if (isFillerStack(inv.getStackInSlot(i))) {
                return true;
            }
        }
        return false;
    }

    private boolean isFillerStack(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem bi)) {
            return false;
        }
        Block b = bi.getBlock();
        return b == Blocks.COBBLESTONE
                || b == Blocks.COBBLED_DEEPSLATE
                || b == Blocks.STONE
                || b == Blocks.DEEPSLATE
                || b == Blocks.DIRT
                || b == Blocks.NETHERRACK
                || b == Blocks.ANDESITE
                || b == Blocks.DIORITE
                || b == Blocks.GRANITE
                || b == Blocks.TUFF
                || b == Blocks.BLACKSTONE;
    }

    private boolean tryPlaceFillerBlock(ServerLevel level, EntityMaid maid, BlockPos pos) {
        if (!level.isLoaded(pos) || !maid.canDestroyBlock(pos)) {
            return false;
        }
        BlockState existing = level.getBlockState(pos);
        if (!existing.isAir() && existing.getFluidState().isEmpty()) {
            return false;
        }
        IItemHandler inv = maid.getAvailableInv(true);
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (isFillerStack(s) && s.getItem() instanceof BlockItem bi) {
                BlockState placeState = bi.getBlock().defaultBlockState();
                // Ensure placing the filler block won't suffocate the maid or any entity
                if (!level.isUnobstructed(placeState, pos, CollisionContext.empty())) {
                    return false;
                }
                ItemStack one = inv.extractItem(i, 1, false);
                if (one.isEmpty()) continue;
                if (MaidPermissions.placeBlock(level, maid, pos, placeState)) {
                    level.playSound(null, pos, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 0.7f, 1.0f);
                    maid.swing(InteractionHand.MAIN_HAND);
                    return true;
                } else {
                    MaidInventoryHelper.giveToMaidOrDrop(maid, one);
                    return false;
                }
            }
        }
        return false;
    }
}
