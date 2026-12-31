package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidToolHelper;
import com.maidoverdrive.util.TreeDetector;
import net.minecraft.core.BlockPos;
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
 * immediately is handed off to MaidLumberjackPlantTask.
 */
public class MaidLumberjackChopTask extends Behavior<EntityMaid> {
    public static final double REACH_DIST = 4.5D;
    private static final int MAX_SAPLINGS_PER_TREE = 4;

    public MaidLumberjackChopTask() {
        super(ImmutableMap.of(
                InitEntities.TARGET_POS.get(), MemoryStatus.VALUE_PRESENT
        ));
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        return maid.getBrain().getMemory(InitEntities.TARGET_POS.get())
                .map(tracker -> tracker.currentBlockPosition().closerToCenterThan(maid.getEyePosition(), REACH_DIST))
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
            BlockState baseState = level.getBlockState(targetPos);
            List<BlockPos> felledPositions = new ArrayList<>();

            if (BlockFilterHelper.matchesLogFilter(maid, baseState)
                    && MaidToolHelper.equipBestToolForBlock(maid, baseState, MaidToolHelper::isAxe)) {

                Block logBlock = baseState.getBlock();
                TaskFilterProfile profile = BlockFilterHelper.getProfile(maid);

                if (profile.isVeinMode()) {
                    List<BlockPos> treeLogs = TreeDetector.collectTreeLogs(level, maid, targetPos, logBlock);
                    for (BlockPos logPos : treeLogs) {
                        if (!MaidChestHelper.hasEmptySlot(maid)) {
                            break;
                        }
                        BlockState currentState = level.getBlockState(logPos);
                        if (!MaidToolHelper.isUsableTool(maid.getMainHandItem(), MaidToolHelper::isAxe)
                                || !MaidToolHelper.canToolHarvest(maid.getMainHandItem(), currentState)) {
                            if (!MaidToolHelper.equipBestToolForBlock(maid, currentState, MaidToolHelper::isAxe)) {
                                break;
                            }
                        }
                        if (MaidToolHelper.breakBlockWithTool(level, maid, logPos)) {
                            felledPositions.add(logPos);
                        }
                    }
                } else {
                    if (MaidToolHelper.breakBlockWithTool(level, maid, targetPos)) {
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
                        if (!level.getBlockState(candidate).isAir()) {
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
                    int planted = 0;
                    for (BlockPos candidate : groundCandidates) {
                        if (candidate.getY() > lowestGroundY + 1) {
                            continue;
                        }
                        if (tryReplantSapling(level, maid, candidate, logBlock)) {
                            planted++;
                            if (planted >= MAX_SAPLINGS_PER_TREE) {
                                break;
                            }
                        } else {
                            // Remember this spot so MaidLumberjackPlantTask can plant it once she gets saplings
                            MaidLumberjackPlantTask.rememberReplantSpot(maid, candidate);
                        }
                    }
                }
            }

            if (felledPositions.isEmpty() && !level.getBlockState(targetPos).isAir()) {
                MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetPos, gameTime);
            }

            maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        });
    }

    private boolean tryReplantSapling(ServerLevel level, EntityMaid maid, BlockPos plantPos, Block logBlock) {
        IItemHandler inv = maid.getAvailableInv(true);
        int slot = TreeDetector.findMatchingSaplingSlot(inv, logBlock);
        if (slot < 0) {
            return false;
        }
        ItemStack peek = inv.getStackInSlot(slot);
        if (!(peek.getItem() instanceof BlockItem blockItem)) {
            return false;
        }
        BlockState saplingState = blockItem.getBlock().defaultBlockState();
        if (!saplingState.canSurvive(level, plantPos)) {
            return false;
        }
        ItemStack extracted = inv.extractItem(slot, 1, false);
        if (extracted.isEmpty()) {
            return false;
        }
        if (level.setBlock(plantPos, saplingState, Block.UPDATE_ALL)) {
            level.playSound(null, plantPos, saplingState.getSoundType().getPlaceSound(),
                    SoundSource.BLOCKS, 0.8f, 1.0f);
            maid.swing(InteractionHand.MAIN_HAND);
            return true;
        } else {
            inv.insertItem(slot, extracted, false);
            return false;
        }
    }
}
