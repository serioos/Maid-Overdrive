package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.Optional;

/**
 * Feeds surplus compostable items (seeds, leaves, saplings, excess crops) from the maid's
 * linked chest or inventory into nearby Composters and harvests Bone Meal back into the chest.
 */
public class MaidComposterTask extends Behavior<EntityMaid> {
    private BlockPos targetComposter = null;
    private int scanCooldown = 0;

    public MaidComposterTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 120);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = 14;

        int radius = Math.max(8, (int) maid.getRestrictRadius());
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        boolean hasOrganic = hasCompostableItem(level, maid, radius);

        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -3, -radius),
                center.offset(radius, 3, radius))) {
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof ComposterBlock)) continue;
            int fill = state.getValue(ComposterBlock.LEVEL);
            if (fill == 8 || (fill < 7 && hasOrganic)) {
                double d = pos.distSqr(maid.blockPosition());
                if (d < bestDist) {
                    bestDist = d;
                    best = pos.immutable();
                }
            }
        }
        if (best != null) {
            targetComposter = best;
            return true;
        }
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetComposter != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetComposter, 0.65f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return targetComposter != null;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetComposter == null) return;
        if (targetComposter.closerToCenterThan(maid.position(), 3.2)) {
            BlockState state = level.getBlockState(targetComposter);
            if (state.getBlock() instanceof ComposterBlock) {
                int fill = state.getValue(ComposterBlock.LEVEL);
                int radius = Math.max(8, (int) maid.getRestrictRadius());
                Optional<IItemHandler> chestOpt = MaidChestHelper.findLinkedOrNearestChest(level, maid, radius)
                        .flatMap(p -> MaidChestHelper.getItemHandler(level, p));

                if (fill == 8) {
                    // Harvest Bone Meal
                    level.setBlock(targetComposter, state.setValue(ComposterBlock.LEVEL, 0), 3);
                    ItemStack boneMeal = new ItemStack(Items.BONE_MEAL);
                    if (chestOpt.isPresent()) {
                        ItemStack rem = ItemHandlerHelper.insertItemStacked(chestOpt.get(), boneMeal, false);
                        if (!rem.isEmpty()) {
                            ItemHandlerHelper.insertItemStacked(maid.getAvailableBackpackInv(), rem, false);
                        }
                    } else {
                        ItemHandlerHelper.insertItemStacked(maid.getAvailableBackpackInv(), boneMeal, false);
                    }
                    maid.swing(InteractionHand.MAIN_HAND);
                    maid.playSound(SoundEvents.COMPOSTER_EMPTY, 0.8f, 1.0f);
                } else if (fill < 7) {
                    // Feed compostables until level 7 or out of items
                    while (fill < 7) {
                        ItemStack organic = takeCompostable(maid, chestOpt);
                        if (organic.isEmpty()) break;
                        float chance = ComposterBlock.COMPOSTABLES.getFloat(organic.getItem());
                        if (level.random.nextFloat() < chance) {
                            fill = Math.min(7, fill + 1);
                            level.setBlock(targetComposter, state.setValue(ComposterBlock.LEVEL, fill), 3);
                            state = level.getBlockState(targetComposter);
                        }
                        maid.swing(InteractionHand.MAIN_HAND);
                        maid.playSound(SoundEvents.COMPOSTER_FILL, 0.6f, 1.0f);
                    }
                }
            }
            targetComposter = null;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetComposter, 0.65f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        targetComposter = null;
    }

    private boolean hasCompostableItem(ServerLevel level, EntityMaid maid, int radius) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (!s.isEmpty() && isSafeCompostable(s)) return true;
        }
        return MaidChestHelper.findLinkedOrNearestChest(level, maid, radius)
                .flatMap(p -> MaidChestHelper.getItemHandler(level, p))
                .map(chest -> {
                    for (int i = 0; i < chest.getSlots(); i++) {
                        ItemStack s = chest.getStackInSlot(i);
                        if (!s.isEmpty() && isSafeCompostable(s)) return true;
                    }
                    return false;
                }).orElse(false);
    }

    private ItemStack takeCompostable(EntityMaid maid, Optional<IItemHandler> chestOpt) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        ItemStack fromMaid = MaidChestHelper.extractMatching(inv, this::isSafeCompostable, 1);
        if (!fromMaid.isEmpty()) return fromMaid;
        return chestOpt.map(c -> MaidChestHelper.extractMatching(c, this::isSafeCompostable, 1))
                .orElse(ItemStack.EMPTY);
    }

    private boolean isSafeCompostable(ItemStack stack) {
        return ComposterBlock.COMPOSTABLES.containsKey(stack.getItem())
                && !stack.is(Items.GOLDEN_APPLE)
                && !stack.is(Items.GOLDEN_CARROT)
                && !stack.is(Items.ENCHANTED_GOLDEN_APPLE);
    }
}
