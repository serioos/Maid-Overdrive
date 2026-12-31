package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidMoveToBlockTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.GrassBlock;
import net.minecraft.world.level.block.NyliumBlock;
import net.minecraft.world.level.block.TallGrassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

/**
 * Finds nearby unripe crops, saplings, sweet berry bushes, and bamboo to fertilize with Bone Meal.
 */
public class MaidGardenerMoveTask extends MaidMoveToBlockTask {
    public MaidGardenerMoveTask(float movementSpeed) {
        super(movementSpeed, 4);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel worldIn, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        // Rate-limit first via super.checkExtraStartConditions before checking inventory/chests
        return super.checkExtraStartConditions(worldIn, maid) && hasBonemeal(worldIn, maid);
    }

    @Override
    protected int getHorizontalSearchRange(EntityMaid maid) {
        return BlockFilterHelper.getEffectiveWorkRadius(maid);
    }

    @Override
    protected void start(ServerLevel worldIn, EntityMaid maid, long gameTimeIn) {
        this.searchForDestination(worldIn, maid);
    }

    @Override
    protected boolean shouldMoveTo(ServerLevel level, EntityMaid maid, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, pos, level.getGameTime())) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof GrassBlock
                || state.getBlock() instanceof TallGrassBlock
                || state.getBlock() instanceof NyliumBlock) {
            return false;
        }
        if (state.getBlock() instanceof BonemealableBlock bonemealable) {
            return bonemealable.isValidBonemealTarget(level, pos, state, false);
        }
        return false;
    }

    public static boolean hasBonemeal(ServerLevel level, EntityMaid maid) {
        IItemHandler inv = maid.getAvailableInv(true);
        for (int i = 0; i < inv.getSlots(); i++) {
            if (inv.getStackInSlot(i).is(Items.BONE_MEAL)) {
                return true;
            }
        }
        return MaidChestHelper.findLinkedOrNearestChest(level, maid, Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid)))
                .flatMap(pos -> MaidChestHelper.getItemHandler(level, pos))
                .map(chest -> {
                    for (int i = 0; i < chest.getSlots(); i++) {
                        if (chest.getStackInSlot(i).is(Items.BONE_MEAL)) {
                            return true;
                        }
                    }
                    return false;
                }).orElse(false);
    }
}
