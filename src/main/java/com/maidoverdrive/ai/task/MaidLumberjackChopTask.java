package com.maidoverdrive.ai.task;

import com.maidoverdrive.util.MaidPermissions;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.MaidToolHelper;
import com.maidoverdrive.util.TreeDetector;
import net.minecraft.core.BlockPos;
import net.minecraftforge.common.ForgeHooks;
import net.minecraft.world.level.GameType;
import net.minecraft.server.level.ServerPlayer;
import com.maidoverdrive.util.FelledCompat;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * Fells a verified natural vanilla or modded tree top-down (pausing when inventory is full)
 * and reliably replants matching saplings (including 2x2 trunks like Dark Oak / Mega Spruce / Mega Jungle)
 * at the tree base via direct canSurvive + setBlock. Any felled base spot that couldn't be replanted
 * immediately due to missing saplings is handed off to MaidLumberjackPlantTask.
 */
public class MaidLumberjackChopTask extends Behavior<EntityMaid> {
    public static final double REACH_DIST = 4.5D;
    private static final int MAX_SAPLINGS_PER_TREE = 4;

    private enum ReplantResult {
        PLANTED,
        NO_SAPLING,
        CANNOT_SURVIVE
    }

    public MaidLumberjackChopTask() {
        super(ImmutableMap.of(
                InitEntities.TARGET_POS.get(), MemoryStatus.VALUE_PRESENT
        ));
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        return maid.getBrain().getMemory(InitEntities.TARGET_POS.get())
                .map(tracker -> {
                    BlockPos pos = tracker.currentBlockPosition();
                    return pos.closerToCenterThan(maid.getEyePosition(), REACH_DIST)
                            && AbstractGatheringMoveTask.hasDirectLineOfSight(level, maid, pos);
                })
                .orElse(false);
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        maid.getBrain().getMemory(InitEntities.TARGET_POS.get()).ifPresent(tracker -> {
            // Pause cleanly if backpack is already full (don't blacklist the tree)
            if (!MaidChestHelper.hasEmptySlot(maid)) {
                maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
                maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                return;
            }

            BlockPos targetPos = tracker.currentBlockPosition().immutable();
            if (!level.isLoaded(targetPos)) {
                maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
                maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                return;
            }

            BlockState baseState = level.getBlockState(targetPos);
            List<BlockPos> felledPositions = new ArrayList<>();

            if (BlockFilterHelper.matchesLogFilter(maid, baseState)
                    && MaidToolHelper.equipBestToolForBlock(maid, baseState, MaidToolHelper::isAxe)) {

                Block logBlock = baseState.getBlock();
                TaskFilterProfile profile = BlockFilterHelper.getProfile(maid);
                BlockPos linkedChest = BlockFilterHelper.getFilterData(maid).getLinkedChest().orElse(null);

                if (profile.isVeinMode()) {
                    List<BlockPos> treeLogs = TreeDetector.collectTreeLogs(level, maid, targetPos, logBlock);
                    // With Felled: cut the base, let the rest topple, and chop it up where it lands
                    if (tryFellWithPhysics(level, maid, treeLogs, linkedChest, felledPositions)) {
                        treeLogs = List.of();
                    }
                    for (BlockPos logPos : treeLogs) {
                        if (!MaidChestHelper.hasEmptySlot(maid)) {
                            break;
                        }
                        if (!level.isLoaded(logPos) || !BlockFilterHelper.isWithinWorkArea(maid, logPos)) {
                            continue;
                        }
                        BlockState currentState = level.getBlockState(logPos);
                        if (!MaidToolHelper.isUsableTool(maid.getMainHandItem(), MaidToolHelper::isAxe)
                                || !MaidToolHelper.canToolHarvest(maid.getMainHandItem(), currentState)) {
                            if (!MaidToolHelper.equipBestToolForBlock(maid, currentState, MaidToolHelper::isAxe)) {
                                break;
                            }
                        }
                        if (MaidToolHelper.breakBlockWithTool(level, maid, logPos, linkedChest)) {
                            felledPositions.add(logPos);
                        }
                    }
                } else {
                    if (MaidToolHelper.breakBlockWithTool(level, maid, targetPos, linkedChest)) {
                        felledPositions.add(targetPos);
                    }
                }

                // Auto-replant sapling(s) at the tree's base ground-level felled positions (supports 1x1 and 2x2 trees)
                if (profile.isAutoReplant() && !felledPositions.isEmpty()) {
                    int lowestGroundY = Integer.MAX_VALUE;
                    List<BlockPos> groundCandidates = new ArrayList<>();
                    // felledPositions is sorted top-down, so iterate from bottom-up
                    for (int i = felledPositions.size() - 1; i >= 0; i--) {
                        BlockPos candidate = felledPositions.get(i);
                        if (!level.isLoaded(candidate) || !level.getBlockState(candidate).isAir()) {
                            continue;
                        }
                        // Avoid planting directly under an unchopped trunk in single-block mode
                        if (BlockFilterHelper.isLogLikeBlock(level.getBlockState(candidate.above()))) {
                            continue;
                        }
                        if (TreeDetector.isValidTreeGround(level, candidate.below(), level.getBlockState(candidate.below()))) {
                            if (candidate.getY() < lowestGroundY) {
                                lowestGroundY = candidate.getY();
                            }
                            groundCandidates.add(candidate);
                        }
                    }

                    List<BlockPos> baseCandidates = new ArrayList<>();
                    for (BlockPos candidate : groundCandidates) {
                        if (candidate.getY() <= lowestGroundY + 1) {
                            baseCandidates.add(candidate);
                        }
                    }
                    // For 2x2 multi-trunk trees, require matching saplings so we don't mix species
                    boolean allowAnyFallback = baseCandidates.size() < 2;

                    int planted = 0;
                    for (BlockPos candidate : baseCandidates) {
                        ReplantResult result = tryReplantSapling(level, maid, candidate, logBlock, allowAnyFallback);
                        if (result == ReplantResult.PLANTED) {
                            planted++;
                            if (planted >= MAX_SAPLINGS_PER_TREE) {
                                break;
                            }
                        } else if (result == ReplantResult.NO_SAPLING) {
                            // Only queue for MaidLumberjackPlantTask when saplings are missing (not on soil mismatch)
                            MaidLumberjackPlantTask.rememberReplantSpot(maid, candidate);
                        }
                    }
                }
            }

            if (felledPositions.isEmpty() && level.isLoaded(targetPos) && !level.getBlockState(targetPos).isAir()) {
                MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetPos, gameTime);
            }

            maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        });
    }

    /**
     * Cuts the tree's lowest logs and hands the rest to Felled. Returns false if Felled is not in play,
     * any part of the tree is protected, or nothing fell, so the caller carries on chopping normally.
     */
    private boolean tryFellWithPhysics(ServerLevel level, EntityMaid maid, List<BlockPos> treeLogs,
                                       BlockPos linkedChest, List<BlockPos> felledPositions) {
        if (treeLogs.size() < 2 || !FelledCompat.canFell()) {
            return false;
        }
        int baseY = treeLogs.stream().mapToInt(BlockPos::getY).min().getAsInt();
        List<BlockPos> base = treeLogs.stream().filter(p -> p.getY() == baseY).toList();
        ServerPlayer actor = MaidPermissions.resolveBreakActor(level, maid);
        for (BlockPos pos : treeLogs) {
            // Falling takes the upper logs without break events, so ask about each of them first
            if (pos.getY() != baseY && (!level.mayInteract(actor, pos)
                    || ForgeHooks.onBlockBreakEvent(level, GameType.SURVIVAL, actor, pos) == -1)) {
                return false;
            }
        }
        List<BlockPos> cut = new ArrayList<>();
        for (BlockPos pos : base) {
            if (MaidToolHelper.breakBlockWithTool(level, maid, pos, linkedChest)) {
                cut.add(pos);
                felledPositions.add(pos);
            }
        }
        return cut.size() == base.size() && FelledCompat.fell(level, maid, cut);
    }

    private ReplantResult tryReplantSapling(ServerLevel level, EntityMaid maid, BlockPos plantPos,
                                            Block logBlock, boolean allowAnyFallback) {
        IItemHandler inv = maid.getAvailableInv(true);
        int slot = TreeDetector.findMatchingSaplingSlot(inv, logBlock, allowAnyFallback);
        if (slot < 0) {
            return ReplantResult.NO_SAPLING;
        }
        ItemStack peek = inv.getStackInSlot(slot);
        if (!(peek.getItem() instanceof BlockItem blockItem)) {
            return ReplantResult.CANNOT_SURVIVE;
        }
        BlockState saplingState = blockItem.getBlock().defaultBlockState();
        if (!saplingState.canSurvive(level, plantPos)) {
            return ReplantResult.CANNOT_SURVIVE;
        }
        ItemStack extracted = inv.extractItem(slot, 1, false);
        if (extracted.isEmpty()) {
            return ReplantResult.NO_SAPLING;
        }
        if (MaidPermissions.placeBlock(level, maid, plantPos, saplingState)) {
            level.playSound(null, plantPos, saplingState.getSoundType().getPlaceSound(),
                    SoundSource.BLOCKS, 0.8f, 1.0f);
            maid.swing(InteractionHand.MAIN_HAND);
            return ReplantResult.PLANTED;
        } else {
            MaidInventoryHelper.giveToMaidOrDrop(maid, extracted);
            return ReplantResult.CANNOT_SURVIVE;
        }
    }
}
