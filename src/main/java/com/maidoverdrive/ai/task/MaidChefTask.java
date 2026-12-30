package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.Optional;

/**
 * Campfire, Smoker, Furnace & Blast Furnace Chef AI:
 * 1. Finds the maid's linked (or nearest) storage chest.
 * 2. Scans nearby cooking stations (lit Campfires, Smokers, Furnaces, Blast Furnaces).
 * 3. Walks to stations that need tending:
 *    - Extracts finished cooked outputs and deposits them back into the chest.
 *    - Refuels Smokers/Furnaces from the chest when fuel is low.
 *    - Pulls matching raw cookable items from the chest and loads empty slots.
 */
public class MaidChefTask extends Behavior<EntityMaid> {
    private BlockPos targetStation = null;
    private BlockPos sourceChest = null;
    private int scanCooldown = 0;

    public MaidChefTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 160);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = 12;

        int radius = Math.max(8, (int) maid.getRestrictRadius());
        Optional<BlockPos> chestOpt = MaidChestHelper.findLinkedOrNearestChest(level, maid, radius);
        if (chestOpt.isEmpty()) {
            return false;
        }
        BlockPos chestPos = chestOpt.get();
        Optional<IItemHandler> chestHandlerOpt = MaidChestHelper.getItemHandler(level, chestPos);
        if (chestHandlerOpt.isEmpty()) {
            return false;
        }
        IItemHandler chestHandler = chestHandlerOpt.get();

        // Also return any cooked items currently sitting in the maid's inventory back to the chest
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        BlockPos bestStation = null;
        double bestDist = Double.MAX_VALUE;

        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -3, -radius),
                center.offset(radius, 3, radius))) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null) continue;
            if (stationNeedsAttention(level, pos, be, chestHandler)) {
                double d = pos.distSqr(maid.blockPosition());
                if (d < bestDist) {
                    bestDist = d;
                    bestStation = pos.immutable();
                }
            }
        }

        if (bestStation != null) {
            this.sourceChest = chestPos;
            this.targetStation = bestStation;
            return true;
        }
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetStation != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetStation, 0.65f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return targetStation != null && sourceChest != null;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetStation == null || sourceChest == null) return;

        if (targetStation.closerToCenterThan(maid.position(), 3.2)) {
            MaidChestHelper.getItemHandler(level, sourceChest).ifPresent(chest -> {
                BlockEntity be = level.getBlockEntity(targetStation);
                if (be instanceof CampfireBlockEntity campfire) {
                    tendCampfire(level, maid, targetStation, campfire, chest);
                } else if (be instanceof AbstractFurnaceBlockEntity furnace) {
                    tendFurnace(level, maid, furnace, chest);
                }
            });
            targetStation = null;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetStation, 0.65f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        targetStation = null;
    }

    private boolean stationNeedsAttention(ServerLevel level, BlockPos pos, BlockEntity be, IItemHandler chest) {
        if (be instanceof CampfireBlockEntity campfire) {
            BlockState state = level.getBlockState(pos);
            if (!state.hasProperty(CampfireBlock.LIT) || !state.getValue(CampfireBlock.LIT)) {
                return false;
            }
            boolean hasFreeSlot = false;
            for (ItemStack slot : campfire.getItems()) {
                if (slot.isEmpty()) {
                    hasFreeSlot = true;
                    break;
                }
            }
            return hasFreeSlot && hasMatchingCookable(level, chest, RecipeType.CAMPFIRE_COOKING);
        }

        if (be instanceof AbstractFurnaceBlockEntity furnace) {
            // 1. Output ready to collect?
            if (!furnace.getItem(2).isEmpty()) {
                return true;
            }
            // 2. Needs fuel?
            RecipeType<? extends AbstractCookingRecipe> recipeType = getRecipeTypeForFurnace(furnace);
            ItemStack fuelSlot = furnace.getItem(1);
            if (fuelSlot.isEmpty() && hasFuelInChest(chest, recipeType)) {
                return true;
            }
            // 3. Input slot empty and raw item available?
            ItemStack inputSlot = furnace.getItem(0);
            if (inputSlot.isEmpty() && hasMatchingCookable(level, chest, recipeType)) {
                return true;
            }
        }
        return false;
    }

    private void tendCampfire(ServerLevel level, EntityMaid maid, BlockPos pos,
                              CampfireBlockEntity campfire, IItemHandler chest) {
        boolean acted = false;
        for (int s = 0; s < campfire.getItems().size(); s++) {
            if (!campfire.getItems().get(s).isEmpty()) continue;

            ItemStack raw = MaidChestHelper.extractMatching(chest,
                    stack -> getCookTime(level, stack, RecipeType.CAMPFIRE_COOKING) > 0, 1);
            if (raw.isEmpty()) break;

            int cookTime = getCookTime(level, raw, RecipeType.CAMPFIRE_COOKING);
            if (campfire.placeFood(maid, raw, cookTime)) {
                acted = true;
            } else {
                ItemHandlerHelper.insertItemStacked(chest, raw, false);
            }
        }
        if (acted) {
            maid.swing(InteractionHand.MAIN_HAND);
            maid.playSound(SoundEvents.CAMPFIRE_CRACKLE, 0.7f, 1.0f);
        }
    }

    private void tendFurnace(ServerLevel level, EntityMaid maid,
                             AbstractFurnaceBlockEntity furnace, IItemHandler chest) {
        boolean acted = false;
        RecipeType<? extends AbstractCookingRecipe> recipeType = getRecipeTypeForFurnace(furnace);

        // 1. Collect cooked output -> return to chest
        ItemStack output = furnace.getItem(2);
        if (!output.isEmpty()) {
            ItemStack remainder = ItemHandlerHelper.insertItemStacked(chest, output.copy(), false);
            furnace.setItem(2, remainder);
            if (remainder.getCount() < output.getCount()) {
                acted = true;
            }
        }

        // 2. Refuel if empty
        ItemStack fuel = furnace.getItem(1);
        if (fuel.isEmpty()) {
            ItemStack extractedFuel = MaidChestHelper.extractMatching(chest,
                    stack -> ForgeHooks.getBurnTime(stack, recipeType) > 0, 16);
            if (!extractedFuel.isEmpty()) {
                furnace.setItem(1, extractedFuel);
                acted = true;
            }
        }

        // 3. Load raw cookables if input slot is empty
        ItemStack input = furnace.getItem(0);
        if (input.isEmpty()) {
            ItemStack raw = MaidChestHelper.extractMatching(chest,
                    stack -> getCookTime(level, stack, recipeType) > 0, 16);
            if (!raw.isEmpty()) {
                furnace.setItem(0, raw);
                acted = true;
            }
        }

        if (acted) {
            furnace.setChanged();
            maid.swing(InteractionHand.MAIN_HAND);
            maid.playSound(SoundEvents.FURNACE_FIRE_CRACKLE, 0.6f, 1.0f);
        }
    }

    private RecipeType<? extends AbstractCookingRecipe> getRecipeTypeForFurnace(AbstractFurnaceBlockEntity furnace) {
        if (furnace instanceof SmokerBlockEntity) {
            return RecipeType.SMOKING;
        }
        if (furnace instanceof BlastFurnaceBlockEntity) {
            return RecipeType.BLASTING;
        }
        return RecipeType.SMELTING;
    }

    private boolean hasFuelInChest(IItemHandler chest, RecipeType<? extends AbstractCookingRecipe> recipeType) {
        for (int i = 0; i < chest.getSlots(); i++) {
            ItemStack s = chest.getStackInSlot(i);
            if (!s.isEmpty() && ForgeHooks.getBurnTime(s, recipeType) > 0) {
                return true;
            }
        }
        return false;
    }

    private boolean hasMatchingCookable(ServerLevel level, IItemHandler chest,
                                        RecipeType<? extends AbstractCookingRecipe> recipeType) {
        for (int i = 0; i < chest.getSlots(); i++) {
            ItemStack s = chest.getStackInSlot(i);
            if (!s.isEmpty() && getCookTime(level, s, recipeType) > 0) {
                return true;
            }
        }
        return false;
    }

    private int getCookTime(ServerLevel level, ItemStack stack,
                            RecipeType<? extends AbstractCookingRecipe> recipeType) {
        SimpleContainer container = new SimpleContainer(stack);
        return level.getRecipeManager()
                .getRecipeFor(recipeType, container, level)
                .map(AbstractCookingRecipe::getCookingTime)
                .orElse(0);
    }
}
