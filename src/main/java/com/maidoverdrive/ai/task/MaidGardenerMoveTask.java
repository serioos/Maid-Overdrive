package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidMoveToBlockTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

import java.util.Optional;

/**
 * Finds nearby unripe crops, saplings, sweet berry bushes, and bamboo to fertilize with Bone Meal,
 * respecting Home Mode work areas, filter profiles, and walking to the chest to restock Bone Meal.
 */
public class MaidGardenerMoveTask extends MaidMoveToBlockTask {
    private final float moveSpeed;

    public MaidGardenerMoveTask(float movementSpeed) {
        super(movementSpeed, 4);
        this.moveSpeed = movementSpeed;
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel worldIn, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        return super.checkExtraStartConditions(worldIn, maid) && hasBonemeal(worldIn, maid);
    }

    @Override
    protected int getHorizontalSearchRange(EntityMaid maid) {
        return BlockFilterHelper.getEffectiveWorkRadius(maid);
    }

    @Override
    protected void start(ServerLevel worldIn, EntityMaid maid, long gameTimeIn) {
        if (!hasBonemealInInventory(maid)) {
            int radius = Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid));
            Optional<BlockPos> chestOpt = MaidChestHelper.findLinkedOrNearestChest(worldIn, maid, radius);
            if (chestOpt.isPresent()
                    && MaidChestHelper.containsMatchingWithOverflow(worldIn, maid, chestOpt.get(),
                            s -> s.is(Items.BONE_MEAL))) {
                BlockPos chestPos = chestOpt.get().immutable();
                maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(chestPos, this.moveSpeed, 2));
                maid.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new BlockPosTracker(chestPos));
                maid.getBrain().setMemory(InitEntities.TARGET_POS.get(), new BlockPosTracker(chestPos));
                return;
            }
        }
        this.searchForDestination(worldIn, maid);
    }

    @Override
    protected boolean shouldMoveTo(ServerLevel level, EntityMaid maid, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        if (!BlockFilterHelper.isWithinWorkArea(maid, pos)) {
            return false;
        }
        if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, pos, level.getGameTime())) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BonemealableBlock bonemealable)) {
            return false;
        }
        if (!bonemealable.isValidBonemealTarget(level, pos, state, false)) {
            return false;
        }
        TaskFilterProfile profile = BlockFilterHelper.getProfile(maid);
        if (!profile.getActiveEntries().isEmpty()) {
            return BlockFilterHelper.matchesProfile(state, profile);
        }
        // Default: fertilize productive crops, saplings, stems, berries, bamboo, cocoa, and fungi — not grass/moss/decor
        Block block = state.getBlock();
        return block instanceof CropBlock
                || block instanceof SaplingBlock
                || block instanceof StemBlock
                || block instanceof SweetBerryBushBlock
                || block instanceof BambooSaplingBlock
                || block instanceof BambooStalkBlock
                || block instanceof CocoaBlock
                || block instanceof FungusBlock
                || block instanceof PitcherCropBlock
                || block instanceof MangrovePropaguleBlock;
    }

    public static boolean hasBonemealInInventory(EntityMaid maid) {
        IItemHandler inv = maid.getAvailableInv(true);
        for (int i = 0; i < inv.getSlots(); i++) {
            if (inv.getStackInSlot(i).is(Items.BONE_MEAL)) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasBonemeal(ServerLevel level, EntityMaid maid) {
        if (hasBonemealInInventory(maid)) {
            return true;
        }
        return MaidChestHelper.findLinkedOrNearestChest(level, maid, Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid)))
                .map(pos -> MaidChestHelper.containsMatchingWithOverflow(level, maid, pos, s -> s.is(Items.BONE_MEAL)))
                .orElse(false);
    }
}
