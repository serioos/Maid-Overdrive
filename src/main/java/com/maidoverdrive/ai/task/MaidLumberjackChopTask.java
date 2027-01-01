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
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Fells a verified natural vanilla or modded tree top-down (pausing when inventory is full)
 * and reliably replants matching saplings (including 2x2 trunks like Dark Oak / Mega Spruce / Mega Jungle)
 * at the tree base via direct canSurvive + setBlock. Any felled base spot that couldn't be replanted
 * immediately due to missing saplings is handed off to MaidLumberjackPlantTask.
 */
public class MaidLumberjackChopTask extends Behavior<EntityMaid> {
    public static final double REACH_DIST = 4.5D;
    private static final int MAX_SAPLINGS_PER_TREE = 4;
    private static final int MAX_BRANCH_REACH = 16;
    private static final long RESUME_TICKS = 6000L;

    /** A tree left half done (full backpack or no axe): what is still standing and what is already down. */
    private record Unfinished(Block logBlock, List<BlockPos> remaining, List<BlockPos> felled, long expires) {}

    private static final Map<EntityMaid, Unfinished> UNFINISHED = new WeakHashMap<>();

    /** The logs a maid still has to come back for; empty once they are gone or after five minutes. */
    static List<BlockPos> unfinishedLogs(ServerLevel level, EntityMaid maid) {
        Unfinished tree = UNFINISHED.get(maid);
        if (tree == null) {
            return List.of();
        }
        if (level.getGameTime() > tree.expires() || tree.remaining().stream()
                .noneMatch(p -> level.getBlockState(p).is(tree.logBlock()))) {
            UNFINISHED.remove(maid);
            return List.of();
        }
        return tree.remaining();
    }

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
                    List<BlockPos> treeLogs;
                    if (unfinishedLogs(level, maid).contains(targetPos)) {
                        Unfinished tree = UNFINISHED.remove(maid);
                        treeLogs = tree.remaining();
                        felledPositions.addAll(tree.felled());
                    } else {
                        treeLogs = TreeDetector.collectTreeLogs(level, maid, targetPos, logBlock);
                    }
                    for (BlockPos logPos : treeLogs) {
                        // Take the whole tree, even where it reaches past the work area. The horizontal cap stops a run through a dense forest.
                        if (!level.isLoaded(logPos)
                                || Math.abs(logPos.getX() - targetPos.getX()) > MAX_BRANCH_REACH
                                || Math.abs(logPos.getZ() - targetPos.getZ()) > MAX_BRANCH_REACH) {
                            continue;
                        }
                        BlockState currentState = level.getBlockState(logPos);
                        if (currentState.isAir()) {
                            continue;
                        }
                        if (!MaidChestHelper.hasEmptySlot(maid)) {
                            rememberUnfinished(level, maid, logBlock, treeLogs, logPos, felledPositions);
                            break;
                        }
                        if (!MaidToolHelper.isUsableTool(maid.getMainHandItem(), MaidToolHelper::isAxe)
                                || !MaidToolHelper.canToolHarvest(maid.getMainHandItem(), currentState)) {
                            if (!MaidToolHelper.equipBestToolForBlock(maid, currentState, MaidToolHelper::isAxe)) {
                                rememberUnfinished(level, maid, logBlock, treeLogs, logPos, felledPositions);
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

    private static void rememberUnfinished(ServerLevel level, EntityMaid maid, Block logBlock,
                                           List<BlockPos> treeLogs, BlockPos next, List<BlockPos> felled) {
        List<BlockPos> remaining = new ArrayList<>(treeLogs.subList(treeLogs.indexOf(next), treeLogs.size()));
        UNFINISHED.put(maid, new Unfinished(logBlock, remaining, new ArrayList<>(felled),
                level.getGameTime() + RESUME_TICKS));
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
