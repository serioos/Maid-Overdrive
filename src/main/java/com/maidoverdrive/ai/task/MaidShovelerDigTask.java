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
 * Excavates filtered soft blocks (sand, dirt, gravel, clay, soul sand, etc.)
 * safely top-down with line-of-sight verification, without digging under the maid's
 * own feet or adjacent to lava, and pauses when the maid's inventory is full.
 */
public class MaidShovelerDigTask extends Behavior<EntityMaid> {
    public static final double REACH_DIST = 4.5D;

    public MaidShovelerDigTask() {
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

            if (BlockFilterHelper.matchesShovelFilter(maid, state)
                    && MaidToolHelper.equipBestToolForBlock(maid, state, MaidToolHelper::isShovel)) {

                TaskFilterProfile profile = BlockFilterHelper.getProfile(maid);
                if (profile.isVeinMode()) {
                    int maxCluster = MaidOverdriveConfig.MAX_SHOVEL_CLUSTER.get();
                    List<BlockPos> cluster = VeinFinder.findShovelCluster(level, origin, maid.blockPosition(), maxCluster);
                    for (BlockPos blockPos : cluster) {
                        if (!MaidChestHelper.hasEmptySlot(maid)) {
                            break;
                        }
                        if (!BlockFilterHelper.isWithinWorkArea(maid, blockPos)) {
                            continue;
                        }
                        BlockState currentState = level.getBlockState(blockPos);
                        if (!MaidToolHelper.isUsableTool(maid.getMainHandItem(), MaidToolHelper::isShovel)
                                || !MaidToolHelper.canToolHarvest(maid.getMainHandItem(), currentState)) {
                            if (!MaidToolHelper.equipBestToolForBlock(maid, currentState, MaidToolHelper::isShovel)) {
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
