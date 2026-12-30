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
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Vein-mines filtered ores/blocks safely (avoiding lava, respecting Fortune/Silk Touch & durability).
 */
public class MaidMinerBreakTask extends Behavior<EntityMaid> {
    private static final double REACH_DIST = 3.8;

    public MaidMinerBreakTask() {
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

            if (BlockFilterHelper.matchesMinerFilter(maid, state)
                    && MaidToolHelper.equipBestTool(maid, s -> s.getItem() instanceof PickaxeItem)) {

                BlockFilterData filterData = BlockFilterHelper.getFilterData(maid);
                if (filterData.isVeinMode()) {
                    int maxBlocks = MaidOverdriveConfig.MAX_VEIN_BLOCKS.get();
                    List<BlockPos> vein = VeinFinder.findVein(level, origin, maxBlocks, true);
                    for (BlockPos blockPos : vein) {
                        if (!MaidToolHelper.isUsableTool(maid.getMainHandItem(), s -> s.getItem() instanceof PickaxeItem)) {
                            if (!MaidToolHelper.equipBestTool(maid, s -> s.getItem() instanceof PickaxeItem)) {
                                break;
                            }
                        }
                        MaidToolHelper.breakBlockWithTool(level, maid, blockPos);
                    }
                } else if (!VeinFinder.isAdjacentToLava(level, origin)) {
                    MaidToolHelper.breakBlockWithTool(level, maid, origin);
                }
            }

            maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        });
    }
}
