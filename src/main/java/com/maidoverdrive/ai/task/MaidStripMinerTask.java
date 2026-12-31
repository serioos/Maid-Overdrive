package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.StripMinerConfig;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidStatusTracker;
import com.maidoverdrive.util.MaidToolHelper;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.items.IItemHandler;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Quarry Strip-Miner AI:
 * - Quarry Mode (two corners linked via Binding Wand): systematically excavates the marked 3D area top-down.
 * - 3x3 Tunnel Mode: mines a clean, straight 3x3 strip-mine tunnel in her configured direction,
 *   optionally bridging over lava/cave floor gaps and plugging adjacent lava/water pockets.
 * All broken blocks drop directly into the maid's inventory (never ground entities).
 */
public class MaidStripMinerTask extends Behavior<EntityMaid> {
    private static final Map<UUID, BlockPos> TUNNEL_ORIGINS = new ConcurrentHashMap<>();
    private static final Direction[] CARDINAL_DIRS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private BlockPos targetBlock = null;
    private BlockPos standTarget = null;
    private boolean isBridgePlacement = false;
    private int scanCooldown = 0;

    public MaidStripMinerTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 200);
    }

    public static void resetTunnelOrigin(UUID maidId) {
        TUNNEL_ORIGINS.remove(maidId);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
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
                this.standTarget = next;
                this.isBridgePlacement = false;
                MaidStatusTracker.clearStatus(maid);
                return true;
            }
            MaidStatusTracker.clearStatus(maid);
            scanCooldown = 30;
            return false;
        }

        // 3x3 Strip-Mine Tunnel Mode
        return findNextTunnelAction(level, maid, cfg);
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (standTarget != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, standTarget, 0.7f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return targetBlock != null && MaidChestHelper.hasEmptySlot(maid) && MaidToolHelper.hasUsablePickaxe(maid);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetBlock == null) return;

        if (targetBlock.closerToCenterThan(maid.getEyePosition(), 4.8D)) {
            if (isBridgePlacement) {
                boolean placed = tryPlaceFillerBlock(level, maid, targetBlock);
                if (!placed) {
                    MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetBlock, gameTime);
                }
            } else {
                BlockFilterData data = BlockFilterHelper.getFilterData(maid);
                StripMinerConfig cfg = data.getStripMinerConfig();
                int maxPerCycle = MaidOverdriveConfig.STRIP_MINER_BLOCKS_PER_CYCLE.get();
                int broken = 0;

                if (cfg.quarryMode() && cfg.hasMarkedArea()) {
                    broken = mineQuarryBatch(level, maid, cfg.corner1().get(), cfg.corner2().get(), targetBlock, maxPerCycle);
                } else {
                    broken = mineSingleOrSlice(level, maid, cfg, targetBlock, maxPerCycle);
                }
                if (broken == 0 && !level.getBlockState(targetBlock).isAir()) {
                    MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetBlock, gameTime);
                }
            }
            targetBlock = null;
            standTarget = null;
            isBridgePlacement = false;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            scanCooldown = 3;
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, standTarget != null ? standTarget : targetBlock, 0.7f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetBlock != null) {
            MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetBlock, gameTime);
        }
        targetBlock = null;
        standTarget = null;
        isBridgePlacement = false;
    }

    private boolean isMineableStripBlock(ServerLevel level, EntityMaid maid, BlockPos pos) {
        if (!maid.canDestroyBlock(pos)) return false;
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0) return false;
        if (!state.getFluidState().isEmpty()) return false;
        if (state.hasBlockEntity()) return false;
        // Never break torches we placed
        if (state.is(Blocks.TORCH) || state.is(Blocks.WALL_TORCH) || state.is(Blocks.SOUL_TORCH)) return false;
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
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        // Top-down layer by layer so the maid safely descends with the quarry
        for (int y = maxY; y >= minY; y--) {
            BlockPos bestOnLayer = null;
            double bestDist = Double.MAX_VALUE;
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    cursor.set(x, y, z);
                    if (cursor.equals(maidPos.below())) continue;
                    if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, cursor, gameTime)) continue;
                    if (!isMineableStripBlock(level, maid, cursor)) continue;
                    double d = cursor.distSqr(maidPos);
                    if (d < bestDist) {
                        bestDist = d;
                        bestOnLayer = cursor.immutable();
                    }
                }
            }
            if (bestOnLayer != null) {
                return bestOnLayer;
            }
        }
        return null;
    }

    private int mineQuarryBatch(ServerLevel level, EntityMaid maid, BlockPos c1, BlockPos c2,
                                BlockPos firstPos, int maxBlocks) {
        int minX = Math.min(c1.getX(), c2.getX());
        int maxX = Math.max(c1.getX(), c2.getX());
        int minZ = Math.min(c1.getZ(), c2.getZ());
        int maxZ = Math.max(c1.getZ(), c2.getZ());
        int layerY = firstPos.getY();
        int broken = 0;

        if (breakOneBlock(level, maid, firstPos)) {
            broken++;
        }
        if (broken >= maxBlocks) return broken;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2 && broken < maxBlocks; dx++) {
            for (int dz = -2; dz <= 2 && broken < maxBlocks; dz++) {
                if (dx == 0 && dz == 0) continue;
                int x = firstPos.getX() + dx;
                int z = firstPos.getZ() + dz;
                if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
                cursor.set(x, layerY, z);
                if (cursor.equals(maid.blockPosition().below())) continue;
                if (!cursor.closerToCenterThan(maid.getEyePosition(), 4.8D)) continue;
                if (!MaidChestHelper.hasEmptySlot(maid)) return broken;
                if (isMineableStripBlock(level, maid, cursor) && breakOneBlock(level, maid, cursor.immutable())) {
                    broken++;
                }
            }
        }
        return broken;
    }

    private boolean findNextTunnelAction(ServerLevel level, EntityMaid maid, StripMinerConfig cfg) {
        if (TUNNEL_ORIGINS.size() > 128) {
            TUNNEL_ORIGINS.clear();
        }
        BlockPos origin = TUNNEL_ORIGINS.computeIfAbsent(maid.getUUID(), id ->
                maid.hasRestriction() ? maid.getRestrictCenter().immutable() : maid.blockPosition().immutable());

        Direction forward = CARDINAL_DIRS[Math.floorMod(cfg.tunnelDirection(), 4)];
        Direction right = forward.getClockWise();
        int maxLength = MaidOverdriveConfig.STRIP_MINER_MAX_LENGTH.get();
        long gameTime = level.getGameTime();
        boolean bridgeHazards = cfg.bridgeHazards();
        boolean plugFluids = MaidOverdriveConfig.STRIP_MINER_PLUG_FLUIDS.get();
        boolean hasFiller = hasFillerBlock(maid);

        for (int d = 1; d <= maxLength; d++) {
            BlockPos sliceCenter = origin.relative(forward, d);
            BlockPos prevFloorCenter = origin.relative(forward, Math.max(0, d - 1));

            // 1. Check floor bridge under this slice (dy = -1, side in {-1, 0, 1})
            if (bridgeHazards && hasFiller) {
                for (int side = -1; side <= 1; side++) {
                    BlockPos floorPos = sliceCenter.relative(right, side).below();
                    BlockState floorState = level.getBlockState(floorPos);
                    if ((floorState.isAir() || !floorState.getFluidState().isEmpty())
                            && !MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, floorPos, gameTime)) {
                        this.targetBlock = floorPos.immutable();
                        this.standTarget = prevFloorCenter;
                        this.isBridgePlacement = true;
                        MaidStatusTracker.clearStatus(maid);
                        return true;
                    }
                }
            }

            // 2. Plug lava/water directly exposed on walls or ceiling of this slice
            if (bridgeHazards && plugFluids && hasFiller) {
                for (int side = -1; side <= 1; side++) {
                    for (int dy = 0; dy <= 2; dy++) {
                        BlockPos cell = sliceCenter.relative(right, side).above(dy);
                        FluidState fs = level.getFluidState(cell);
                        if (!fs.isEmpty() && !MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, cell, gameTime)) {
                            this.targetBlock = cell.immutable();
                            this.standTarget = prevFloorCenter;
                            this.isBridgePlacement = true;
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
                    BlockPos cell = sliceCenter.relative(right, side).above(dy);
                    if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, cell, gameTime)) continue;
                    if (isMineableStripBlock(level, maid, cell)) {
                        this.targetBlock = cell.immutable();
                        this.standTarget = prevFloorCenter;
                        this.isBridgePlacement = false;
                        MaidStatusTracker.clearStatus(maid);
                        return true;
                    }
                }
            }
        }
        MaidStatusTracker.clearStatus(maid);
        scanCooldown = 30;
        return false;
    }

    private int mineSingleOrSlice(ServerLevel level, EntityMaid maid, StripMinerConfig cfg,
                                  BlockPos firstPos, int maxBlocks) {
        int broken = 0;
        if (breakOneBlock(level, maid, firstPos)) {
            broken++;
        }
        if (broken >= maxBlocks) return broken;

        // Also mine immediately adjacent blocks in the same 3x3 vertical slice
        Direction forward = CARDINAL_DIRS[Math.floorMod(cfg.tunnelDirection(), 4)];
        Direction right = forward.getClockWise();
        int[] offsets = {-1, 0, 1};
        for (int dy : offsets) {
            for (int side : offsets) {
                if (dy == 0 && side == 0) continue;
                if (broken >= maxBlocks || !MaidChestHelper.hasEmptySlot(maid)) return broken;
                BlockPos adj = firstPos.relative(right, side).above(dy);
                if (!adj.closerToCenterThan(maid.getEyePosition(), 4.8D)) continue;
                if (isMineableStripBlock(level, maid, adj) && breakOneBlock(level, maid, adj)) {
                    broken++;
                }
            }
        }
        return broken;
    }

    private boolean breakOneBlock(ServerLevel level, EntityMaid maid, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!equipToolFor(maid, state)) {
            return false;
        }
        return MaidToolHelper.breakBlockWithTool(level, maid, pos);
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
        BlockState existing = level.getBlockState(pos);
        if (!existing.isAir() && existing.getFluidState().isEmpty()) {
            return false;
        }
        IItemHandler inv = maid.getAvailableInv(true);
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (isFillerStack(s) && s.getItem() instanceof BlockItem bi) {
                ItemStack one = inv.extractItem(i, 1, false);
                if (one.isEmpty()) continue;
                BlockState placeState = bi.getBlock().defaultBlockState();
                if (level.setBlock(pos, placeState, Block.UPDATE_ALL)) {
                    level.playSound(null, pos, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 0.7f, 1.0f);
                    maid.swing(InteractionHand.MAIN_HAND);
                    return true;
                } else {
                    inv.insertItem(i, one, false);
                    return false;
                }
            }
        }
        return false;
    }
}
