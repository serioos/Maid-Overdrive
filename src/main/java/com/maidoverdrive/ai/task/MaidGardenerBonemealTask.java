package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

/**
 * Applies Bone Meal to a target crop/sapling from the maid's inventory, or restocks Bone Meal
 * physically when the target position is a storage container.
 */
public class MaidGardenerBonemealTask extends Behavior<EntityMaid> {
    public MaidGardenerBonemealTask() {
        super(ImmutableMap.of(
                InitEntities.TARGET_POS.get(), MemoryStatus.VALUE_PRESENT
        ));
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        return maid.getBrain().getMemory(InitEntities.TARGET_POS.get())
                .map(t -> t.currentBlockPosition().closerToCenterThan(maid.getEyePosition(), 3.6D))
                .orElse(false);
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        maid.getBrain().getMemory(InitEntities.TARGET_POS.get()).ifPresent(tracker -> {
            BlockPos pos = tracker.currentBlockPosition();
            if (level.isLoaded(pos)) {
                if (MaidChestHelper.isStorageContainer(level.getBlockEntity(pos))) {
                    // Physical restock at chest
                    ItemStack pulled = MaidChestHelper.extractMatchingWithOverflow(
                            level, maid, pos, s -> s.is(Items.BONE_MEAL), 16);
                    if (!pulled.isEmpty()) {
                        ItemStack rem = MaidInventoryHelper.giveToMaid(maid, pulled);
                        if (!rem.isEmpty()) {
                            rem = MaidChestHelper.insertWithOverflow(level, maid, pos, rem);
                        }
                        if (!rem.isEmpty()) {
                            MaidInventoryHelper.giveToMaidOrDrop(maid, rem);
                        }
                        maid.swing(InteractionHand.MAIN_HAND);
                        maid.playSound(SoundEvents.CHEST_CLOSE, 0.5f, 1.1f);
                    }
                } else {
                    BlockState state = level.getBlockState(pos);
                    if (state.getBlock() instanceof BonemealableBlock bonemealable
                            && bonemealable.isValidBonemealTarget(level, pos, state, false)) {
                        ItemStack bonemeal = takeOneBonemealFromInventory(maid);
                        if (!bonemeal.isEmpty()) {
                            if (BoneMealItem.growCrop(bonemeal, level, pos)) {
                                level.levelEvent(1505, pos, 0);
                                maid.swing(InteractionHand.MAIN_HAND);
                            } else {
                                MaidStuckRecoveryBehavior.blacklistBriefly(maid, pos, gameTime);
                            }
                            if (!bonemeal.isEmpty()) {
                                MaidInventoryHelper.giveToMaidOrDrop(maid, bonemeal);
                            }
                        }
                    }
                }
            }
            maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        });
    }

    private ItemStack takeOneBonemealFromInventory(EntityMaid maid) {
        IItemHandler inv = maid.getAvailableInv(true);
        for (int i = 0; i < inv.getSlots(); i++) {
            if (inv.getStackInSlot(i).is(Items.BONE_MEAL)) {
                return inv.extractItem(i, 1, false);
            }
        }
        return ItemStack.EMPTY;
    }
}
