package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidToolHelper;
import com.maidoverdrive.util.TreeDetector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

import java.util.List;

/**
 * Fells a verified natural vanilla or modded tree top-down and optionally replants the matching sapling.
 */
public class MaidLumberjackChopTask extends Behavior<EntityMaid> {
    private static final double REACH_DIST = 3.8;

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
                    && MaidToolHelper.equipBestTool(maid, MaidToolHelper::isAxe)) {

                Block logBlock = baseState.getBlock();
                TaskFilterProfile profile = BlockFilterHelper.getProfile(maid);

                if (profile.isVeinMode()) {
                    List<BlockPos> treeLogs = TreeDetector.collectTreeLogs(level, maid, basePos, logBlock);
                    for (BlockPos logPos : treeLogs) {
                        if (!MaidToolHelper.isUsableTool(maid.getMainHandItem(), MaidToolHelper::isAxe)) {
                            if (!MaidToolHelper.equipBestTool(maid, MaidToolHelper::isAxe)) {
                                break;
                            }
                        }
                        MaidToolHelper.breakBlockWithTool(level, maid, logPos);
                    }
                } else {
                    MaidToolHelper.breakBlockWithTool(level, maid, basePos);
                }

                // Auto-replant matching vanilla or modded sapling if enabled
                if (profile.isAutoReplant() && level.getBlockState(basePos).isAir()
                        && TreeDetector.isValidTreeGround(level, basePos.below(), level.getBlockState(basePos.below()))) {
                    tryReplantSapling(maid, basePos, logBlock);
                }
            }

            maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        });
    }

    private void tryReplantSapling(EntityMaid maid, BlockPos basePos, Block logBlock) {
        IItemHandler inv = maid.getAvailableInv(false);
        int slot = TreeDetector.findMatchingSaplingSlot(inv, logBlock);
        if (slot < 0) {
            return;
        }
        ItemStack single = inv.extractItem(slot, 1, false);
        if (!single.isEmpty()) {
            if (!maid.placeItemBlock(basePos, single)) {
                inv.insertItem(slot, single, false);
            }
        }
    }
}
