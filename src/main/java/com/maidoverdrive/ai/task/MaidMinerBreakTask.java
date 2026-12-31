package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidToolHelper;
import com.maidoverdrive.util.VeinFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Vein-mines filtered ores/blocks safely (avoiding lava, verifying line of sight,
 * never mining directly beneath the maid's feet, pausing when inventory is full,
 * respecting Fortune/Silk Touch, harvest tiers, & durability).
 */
public class MaidMinerBreakTask extends Behavior<EntityMaid> {
    public static final double REACH_DIST = 4.5D;

    public MaidMinerBreakTask() {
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
            if (!MaidChestHelper.hasEmptySlot(maid)) {
                maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
                maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                return;
            }

            BlockPos origin = tracker.currentBlockPosition().immutable();
            BlockState state = level.getBlockState(origin);
            BlockPos linkedChest = BlockFilterHelper.getFilterData(maid).getLinkedChest().orElse(null);
            boolean brokeAny = false;

            if (BlockFilterHelper.matchesMinerFilter(maid, state)
                    && MaidToolHelper.equipBestToolForBlock(maid, state, MaidToolHelper::isPickaxe)) {

                TaskFilterProfile profile = BlockFilterHelper.getProfile(maid);
                if (profile.isVeinMode()) {
                    int maxBlocks = MaidOverdriveConfig.MAX_VEIN_BLOCKS.get();
                    List<BlockPos> vein = VeinFinder.findVein(level, origin, maid.blockPosition(), maxBlocks, true);
                    for (BlockPos blockPos : vein) {
                        if (!MaidChestHelper.hasEmptySlot(maid)) {
                            break;
                        }
                        if (!BlockFilterHelper.isWithinWorkArea(maid, blockPos)) {
                            continue;
                        }
                        BlockState currentState = level.getBlockState(blockPos);
                        if (!MaidToolHelper.isUsableTool(maid.getMainHandItem(), MaidToolHelper::isPickaxe)
                                || !MaidToolHelper.canToolHarvest(maid.getMainHandItem(), currentState)) {
                            if (!MaidToolHelper.equipBestToolForBlock(maid, currentState, MaidToolHelper::isPickaxe)) {
                                break;
                            }
                        }
                        if (MaidToolHelper.breakBlockWithTool(level, maid, blockPos, linkedChest)) {
                            brokeAny = true;
                        }
                    }
                } else if (!origin.equals(maid.blockPosition().below())
                        && !VeinFinder.isAdjacentToLava(level, origin)) {
                    brokeAny = MaidToolHelper.breakBlockWithTool(level, maid, origin, linkedChest);
                }
            }

            if (!brokeAny && !level.getBlockState(origin).isAir()) {
                MaidStuckRecoveryBehavior.blacklistBriefly(maid, origin, gameTime);
            }

            maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        });
    }
}
