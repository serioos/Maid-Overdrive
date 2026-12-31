package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.util.BlockFilterHelper;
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
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.Optional;

/**
 * Campfire, Smoker, Furnace & Blast Furnace Chef AI:
 * 1. Finds the maid's linked (or nearest) storage chest via chunk BlockEntity maps.
 * 2. Scans nearby cooking stations within her Home Mode work radius via chunk BlockEntity maps.
 * 3. Walks to stations that need tending:
 *    - Extracts finished cooked outputs (only when chest has room) and empty fuel buckets.
 *    - Refuels Smokers/Furnaces from the chest only when cooking or cookables exist.
 *    - Pulls matching raw cookable items from the chest and loads empty slots.
 * 4. Unloads all surplus food in her inventory (including cooked campfire food transferred directly
 *    to her) into the chest, always keeping 1 stack of food for herself.
 */
public class MaidChefTask extends Behavior<EntityMaid> {
    private final SimpleContainer recipeProbe = new SimpleContainer(1);
    private BlockPos targetStation = null;
    private BlockPos sourceChest = null;
    private boolean unloadingFood = false;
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

        int radius = Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid));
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

        // If backpack is full and she has surplus food to unload, empty into chest first
        boolean canUnloadFood = hasUnloadableFood(level, maid, chestHandler);
        if (canUnloadFood && !MaidChestHelper.hasEmptySlot(maid)) {
            this.sourceChest = chestPos;
            this.targetStation = chestPos;
            this.unloadingFood = true;
            return true;
        }

        // Pre-scan chest once per cycle instead of re-checking all recipes for every furnace
        ChestSummary summary = summarizeChest(level, chestHandler);

        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        BlockPos maidPos = maid.blockPosition();
        BlockPos bestStation = null;
        double bestDist = Double.MAX_VALUE;

        int minChunkX = (center.getX() - radius) >> 4;
        int maxChunkX = (center.getX() + radius) >> 4;
        int minChunkZ = (center.getZ() - radius) >> 4;
        int maxChunkZ = (center.getZ() + radius) >> 4;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be.isRemoved()) continue;
                    if (!(be instanceof CampfireBlockEntity) && !(be instanceof AbstractFurnaceBlockEntity)) {
                        continue;
                    }
                    BlockPos pos = be.getBlockPos();
                    if (Math.abs(pos.getX() - center.getX()) > radius
                            || Math.abs(pos.getZ() - center.getZ()) > radius
                            || Math.abs(pos.getY() - center.getY()) > 4) {
                        continue;
                    }
                    if (stationNeedsAttention(level, pos, be, chestHandler, summary)) {
                        double d = pos.distSqr(maidPos);
                        if (d < bestDist) {
                            bestDist = d;
                            bestStation = pos.immutable();
                        }
                    }
                }
            }
        }

        if (bestStation != null) {
            this.sourceChest = chestPos;
            this.targetStation = bestStation;
            this.unloadingFood = false;
            return true;
        }

        // No station needs immediate attention; unload surplus food into the chest (keeping 1 stack for herself)
        if (canUnloadFood) {
            this.sourceChest = chestPos;
            this.targetStation = chestPos;
            this.unloadingFood = true;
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
                if (unloadingFood) {
                    int moved = unloadSurplusFood(level, maid, chest);
                    if (moved > 0) {
                        maid.swing(InteractionHand.MAIN_HAND);
                        maid.playSound(SoundEvents.CHEST_CLOSE, 0.5f, 1.1f);
                    }
                } else {
                    BlockEntity be = level.getBlockEntity(targetStation);
                    if (be instanceof CampfireBlockEntity campfire) {
                        tendCampfire(level, maid, campfire, chest);
                    } else if (be instanceof AbstractFurnaceBlockEntity furnace) {
                        tendFurnace(level, maid, furnace, chest);
                    }
                }
            });
            targetStation = null;
            unloadingFood = false;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetStation, 0.65f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        targetStation = null;
        sourceChest = null;
        unloadingFood = false;
    }

    /**
     * Picks the single reserve food slot to keep for the maid herself:
     * prefers the largest ready-to-eat (non-raw) edible stack; falls back to the largest
     * edible stack if she only carries raw food. Returns -1 if she carries no food.
     */
    private int findReservedFoodSlot(ServerLevel level, IItemHandler maidInv) {
        int bestCookedSlot = -1;
        int bestCookedCount = -1;
        int bestAnySlot = -1;
        int bestAnyCount = -1;

        for (int i = 0; i < maidInv.getSlots(); i++) {
            ItemStack stack = maidInv.getStackInSlot(i);
            if (stack.isEmpty() || !stack.getItem().isEdible()) {
                continue;
            }
            int count = stack.getCount();
            boolean isRaw = getCookTime(level, stack, RecipeType.CAMPFIRE_COOKING) > 0
                    || getCookTime(level, stack, RecipeType.SMOKING) > 0;
            if (!isRaw && count > bestCookedCount) {
                bestCookedCount = count;
                bestCookedSlot = i;
            }
            if (count > bestAnyCount) {
                bestAnyCount = count;
                bestAnySlot = i;
            }
        }
        return bestCookedSlot >= 0 ? bestCookedSlot : bestAnySlot;
    }

    private boolean hasUnloadableFood(ServerLevel level, EntityMaid maid, IItemHandler chest) {
        IItemHandler maidInv = maid.getAvailableBackpackInv();
        int reserveSlot = findReservedFoodSlot(level, maidInv);
        if (reserveSlot < 0) {
            return false;
        }
        for (int i = 0; i < maidInv.getSlots(); i++) {
            if (i == reserveSlot) continue;
            ItemStack stack = maidInv.getStackInSlot(i);
            if (stack.isEmpty() || !stack.getItem().isEdible()) {
                continue;
            }
            if (canInsertAtLeastOne(chest, stack)) {
                return true;
            }
        }
        return false;
    }

    private int unloadSurplusFood(ServerLevel level, EntityMaid maid, IItemHandler chest) {
        IItemHandler maidInv = maid.getAvailableBackpackInv();
        int reserveSlot = findReservedFoodSlot(level, maidInv);
        int movedStacks = 0;
        for (int i = 0; i < maidInv.getSlots(); i++) {
            if (i == reserveSlot) continue;
            ItemStack stack = maidInv.getStackInSlot(i);
            if (stack.isEmpty() || !stack.getItem().isEdible()) {
                continue;
            }
            ItemStack simulated = maidInv.extractItem(i, stack.getCount(), true);
            if (simulated.isEmpty()) continue;

            ItemStack remainder = ItemHandlerHelper.insertItemStacked(chest, simulated, false);
            int inserted = simulated.getCount() - remainder.getCount();
            if (inserted > 0) {
                maidInv.extractItem(i, inserted, false);
                movedStacks++;
            }
        }
        return movedStacks;
    }

    private record ChestSummary(boolean hasCampfireFood, boolean hasSmelting, boolean hasSmoking,
                                boolean hasBlasting, boolean hasSmeltFuel, boolean hasSmokeFuel,
                                boolean hasBlastFuel) {
        boolean hasCookableFor(RecipeType<? extends AbstractCookingRecipe> type) {
            if (type == RecipeType.SMOKING) return hasSmoking;
            if (type == RecipeType.BLASTING) return hasBlasting;
            if (type == RecipeType.CAMPFIRE_COOKING) return hasCampfireFood;
            return hasSmelting;
        }

        boolean hasFuelFor(RecipeType<? extends AbstractCookingRecipe> type) {
            if (type == RecipeType.SMOKING) return hasSmokeFuel;
            if (type == RecipeType.BLASTING) return hasBlastFuel;
            return hasSmeltFuel;
        }
    }

    private ChestSummary summarizeChest(ServerLevel level, IItemHandler chest) {
        boolean campfire = false, smelt = false, smoke = false, blast = false;
        boolean smeltFuel = false, smokeFuel = false, blastFuel = false;
        for (int i = 0; i < chest.getSlots(); i++) {
            ItemStack s = chest.getStackInSlot(i);
            if (s.isEmpty()) continue;
            if (!smeltFuel && ForgeHooks.getBurnTime(s, RecipeType.SMELTING) > 0) smeltFuel = true;
            if (!smokeFuel && ForgeHooks.getBurnTime(s, RecipeType.SMOKING) > 0) smokeFuel = true;
            if (!blastFuel && ForgeHooks.getBurnTime(s, RecipeType.BLASTING) > 0) blastFuel = true;
            if (!campfire && getCookTime(level, s, RecipeType.CAMPFIRE_COOKING) > 0) campfire = true;
            if (!smelt && getCookTime(level, s, RecipeType.SMELTING) > 0) smelt = true;
            if (!smoke && getCookTime(level, s, RecipeType.SMOKING) > 0) smoke = true;
            if (!blast && getCookTime(level, s, RecipeType.BLASTING) > 0) blast = true;
            if (campfire && smelt && smoke && blast && smeltFuel && smokeFuel && blastFuel) {
                break;
            }
        }
        return new ChestSummary(campfire, smelt, smoke, blast, smeltFuel, smokeFuel, blastFuel);
    }

    private boolean canInsertAtLeastOne(IItemHandler chest, ItemStack stack) {
        ItemStack remainder = ItemHandlerHelper.insertItemStacked(chest, stack.copy(), true);
        return remainder.getCount() < stack.getCount();
    }

    private boolean stationNeedsAttention(ServerLevel level, BlockPos pos, BlockEntity be,
                                          IItemHandler chest, ChestSummary summary) {
        if (be instanceof CampfireBlockEntity campfire) {
            if (!summary.hasCampfireFood()) {
                return false;
            }
            BlockState state = level.getBlockState(pos);
            if (!state.hasProperty(CampfireBlock.LIT) || !state.getValue(CampfireBlock.LIT)) {
                return false;
            }
            for (ItemStack slot : campfire.getItems()) {
                if (slot.isEmpty()) {
                    return true;
                }
            }
            return false;
        }

        if (be instanceof AbstractFurnaceBlockEntity furnace) {
            // 1. Output ready to collect and chest has room?
            ItemStack output = furnace.getItem(2);
            if (!output.isEmpty() && canInsertAtLeastOne(chest, output)) {
                return true;
            }
            RecipeType<? extends AbstractCookingRecipe> recipeType = getRecipeTypeForFurnace(furnace);
            ItemStack fuelSlot = furnace.getItem(1);
            ItemStack inputSlot = furnace.getItem(0);

            // 2. Spent non-fuel container (e.g. empty bucket from lava bucket) stuck in fuel slot?
            if (!fuelSlot.isEmpty() && ForgeHooks.getBurnTime(fuelSlot, recipeType) <= 0
                    && canInsertAtLeastOne(chest, fuelSlot)) {
                return true;
            }
            // 3. Input slot empty and raw item available?
            boolean hasCookable = summary.hasCookableFor(recipeType);
            if (inputSlot.isEmpty() && hasCookable) {
                return true;
            }
            // 4. Needs fuel (only when something is cooking or available to cook)?
            if (fuelSlot.isEmpty() && summary.hasFuelFor(recipeType) && (!inputSlot.isEmpty() || hasCookable)) {
                return true;
            }
        }
        return false;
    }

    private void tendCampfire(ServerLevel level, EntityMaid maid,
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
            if (remainder.getCount() < output.getCount()) {
                furnace.setItem(2, remainder);
                acted = true;
            }
        }

        // 2. Remove spent non-fuel item (such as empty bucket from lava) from fuel slot
        ItemStack fuel = furnace.getItem(1);
        if (!fuel.isEmpty() && ForgeHooks.getBurnTime(fuel, recipeType) <= 0) {
            ItemStack remainder = ItemHandlerHelper.insertItemStacked(chest, fuel.copy(), false);
            if (remainder.getCount() < fuel.getCount()) {
                furnace.setItem(1, remainder);
                fuel = remainder;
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
                input = raw;
                acted = true;
            }
        }

        // 4. Refuel if empty and furnace has input to cook
        if (fuel.isEmpty() && !input.isEmpty()) {
            ItemStack extractedFuel = MaidChestHelper.extractMatching(chest,
                    stack -> ForgeHooks.getBurnTime(stack, recipeType) > 0, 16);
            if (!extractedFuel.isEmpty()) {
                furnace.setItem(1, extractedFuel);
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

    private int getCookTime(ServerLevel level, ItemStack stack,
                            RecipeType<? extends AbstractCookingRecipe> recipeType) {
        recipeProbe.setItem(0, stack);
        int time = level.getRecipeManager()
                .getRecipeFor(recipeType, recipeProbe, level)
                .map(AbstractCookingRecipe::getCookingTime)
                .orElse(0);
        recipeProbe.setItem(0, ItemStack.EMPTY);
        return time;
    }
}
