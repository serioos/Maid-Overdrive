package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidToolHelper;
import com.maidoverdrive.util.VeinFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Excavates filtered soft blocks (sand, dirt, gravel, clay, soul sand, etc.)
 * safely top-down without digging under the maid's own feet.
 */
public class MaidShovelerDigTask extends Behavior<EntityMaid> {
    private static final double REACH_DIST = 3.8;

    public MaidShovelerDigTask() {
        super(ImmutableMap.of(
                InitEntities.TARGET_POS.get(), MemoryStatus.VALUE_PRESENT
        ));
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        return maid.getBrain().getMemory(InitEntities.TARGET_POS.get())
                .map(tracker -> tracker.currentBlockPosition().closerToCenterThan(maid.position(), REACH_DIST))
                .orElse(false);
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        maid.getBrain().getMemory(InitEntities.TARGET_POS.get()).ifPresent(tracker -> {
            BlockPos origin = tracker.currentBlockPosition();
            BlockState state = level.getBlockState(origin);

            if (BlockFilterHelper.matchesShovelFilter(maid, state)
                    && MaidToolHelper.equipBestTool(maid, s -> s.getItem() instanceof ShovelItem)) {

                BlockFilterData filterData = BlockFilterHelper.getFilterData(maid);
                if (filterData.isVeinMode()) {
                    int maxCluster = MaidOverdriveConfig.MAX_SHOVEL_CLUSTER.get();
                    List<BlockPos> cluster = VeinFinder.findShovelCluster(level, origin, maid.blockPosition(), maxCluster);
                    for (BlockPos blockPos : cluster) {
                        if (!MaidToolHelper.isUsableTool(maid.getMainHandItem(), s -> s.getItem() instanceof ShovelItem)) {
                            if (!MaidToolHelper.equipBestTool(maid, s -> s.getItem() instanceof ShovelItem)) {
                                break;
                            }
                        }
                        MaidToolHelper.breakBlockWithTool(level, maid, blockPos);
                    }
                } else if (!origin.equals(maid.blockPosition().below())) {
                    MaidToolHelper.breakBlockWithTool(level, maid, origin);
                }
            }

            maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        });
    }
}
