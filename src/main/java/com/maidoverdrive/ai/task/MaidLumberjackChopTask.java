package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidToolHelper;
import com.maidoverdrive.util.TreeDetector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

import java.util.List;

/**
 * Fells a verified natural tree top-down and optionally replants the matching sapling.
 */
public class MaidLumberjackChopTask extends Behavior<EntityMaid> {
    private static final double REACH_DIST = 3.6;

    public MaidLumberjackChopTask() {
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
            BlockPos basePos = tracker.currentBlockPosition();
            BlockState baseState = level.getBlockState(basePos);

            if (BlockFilterHelper.matchesLogFilter(maid, baseState)
                    && MaidToolHelper.equipBestTool(maid, s -> s.getItem() instanceof AxeItem)) {

                Block logBlock = baseState.getBlock();
                BlockFilterData filterData = BlockFilterHelper.getFilterData(maid);

                if (filterData.isVeinMode()) {
                    List<BlockPos> treeLogs = TreeDetector.collectTreeLogs(level, basePos, logBlock);
                    for (BlockPos logPos : treeLogs) {
                        if (!MaidToolHelper.isUsableTool(maid.getMainHandItem(), s -> s.getItem() instanceof AxeItem)) {
                            if (!MaidToolHelper.equipBestTool(maid, s -> s.getItem() instanceof AxeItem)) {
                                break;
                            }
                        }
                        MaidToolHelper.breakBlockWithTool(level, maid, logPos);
                    }
                } else {
                    MaidToolHelper.breakBlockWithTool(level, maid, basePos);
                }

                // Auto-replant matching sapling if enabled
                if (filterData.isAutoReplant() && level.getBlockState(basePos).isAir()
                        && TreeDetector.isValidTreeSoil(level.getBlockState(basePos.below()))) {
                    tryReplantSapling(level, maid, basePos, logBlock);
                }
            }

            maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        });
    }

    private void tryReplantSapling(ServerLevel level, EntityMaid maid, BlockPos basePos, Block logBlock) {
        Item saplingItem = TreeDetector.getMatchingSapling(logBlock);
        if (saplingItem == Items.AIR) {
            return;
        }
        IItemHandler inv = maid.getAvailableInv(false);
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (!stack.isEmpty() && stack.getItem() == saplingItem) {
                ItemStack single = inv.extractItem(i, 1, false);
                if (!single.isEmpty()) {
                    if (!maid.placeItemBlock(basePos, single)) {
                        inv.insertItem(i, single, false);
                    }
                }
                return;
            }
        }
    }
}
