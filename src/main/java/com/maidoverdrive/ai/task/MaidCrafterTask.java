package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.MaidStatusTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/**
 * Auto-Crafter AI:
 * Pulls raw resources from her linked chest, crafts them into one of up to 3 configured
 * crafting recipes, and places the crafted output directly into another chest touching
 * the linked chest (or her linked overflow/output chest).
 */
public class MaidCrafterTask extends Behavior<EntityMaid> {
    private BlockPos inputChestPos = null;
    private BlockPos outputChestPos = null;
    private CraftingRecipe readyRecipe = null;
    private int scanCooldown = 0;

    public MaidCrafterTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 180);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = MaidOverdriveConfig.CRAFTER_SCAN_INTERVAL_TICKS.get();

        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        if (data.getLinkedChest().isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }
        List<String> configured = data.getCrafterRecipes();
        if (configured.isEmpty()) {
            MaidStatusTracker.clearStatus(maid);
            return false;
        }

        BlockPos inPos = data.getLinkedChest().get();
        Optional<IItemHandler> inHandlerOpt = MaidChestHelper.getItemHandler(level, inPos);
        if (inHandlerOpt.isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }

        // Resolve output chest touching the linked chest (or explicit overflow chest if no touching chest)
        BlockPos outPos = MaidChestHelper.findAdjacentOutputChest(level, inPos)
                .or(data::getOverflowChest)
                .orElse(null);
        if (outPos == null || MaidChestHelper.getItemHandler(level, outPos).isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }

        IItemHandler inHandler = inHandlerOpt.get();
        int maxRecipes = MaidOverdriveConfig.CRAFTER_MAX_RECIPES.get();
        int limit = Math.min(configured.size(), maxRecipes);

        for (int i = 0; i < limit; i++) {
            String targetId = configured.get(i);
            List<CraftingRecipe> matchingRecipes = findRecipesForTarget(level, targetId);
            for (CraftingRecipe recipe : matchingRecipes) {
                ItemStack result = recipe.getResultItem(level.registryAccess());
                if (result.isEmpty()) continue;
                if (!canCraftOnce(inHandler, recipe)) continue;
                if (!MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, outPos, result)) {
                    MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
                    continue;
                }
                this.inputChestPos = inPos;
                this.outputChestPos = outPos;
                this.readyRecipe = recipe;
                MaidStatusTracker.clearStatus(maid);
                return true;
            }
        }
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (inputChestPos != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, inputChestPos, 0.65f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return inputChestPos != null && outputChestPos != null && readyRecipe != null;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (inputChestPos == null || outputChestPos == null || readyRecipe == null) return;

        if (inputChestPos.closerToCenterThan(maid.position(), 3.4D)) {
            Optional<IItemHandler> inOpt = MaidChestHelper.getItemHandler(level, inputChestPos);
            if (inOpt.isPresent()) {
                IItemHandler inHandler = inOpt.get();
                int maxCrafts = MaidOverdriveConfig.CRAFTER_CRAFTS_PER_CYCLE.get();
                int crafted = 0;
                for (int c = 0; c < maxCrafts; c++) {
                    ItemStack result = readyRecipe.getResultItem(level.registryAccess()).copy();
                    if (result.isEmpty()) break;
                    if (!canCraftOnce(inHandler, readyRecipe)) break;
                    if (!MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, outputChestPos, result)) {
                        MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
                        break;
                    }
                    List<ItemStack> leftovers = consumeIngredients(inHandler, readyRecipe);
                    if (leftovers == null) break;

                    ItemStack rem = MaidChestHelper.insertWithOverflow(level, maid, outputChestPos, result);
                    if (!rem.isEmpty()) {
                        MaidInventoryHelper.giveToMaid(maid, rem);
                    }
                    // Return container leftovers (e.g. empty buckets from cake) to input chest
                    for (ItemStack left : leftovers) {
                        if (left.isEmpty()) continue;
                        ItemStack lr = ItemHandlerHelper.insertItemStacked(inHandler, left, false);
                        if (!lr.isEmpty()) {
                            MaidInventoryHelper.giveToMaid(maid, lr);
                        }
                    }
                    crafted++;
                }
                if (crafted > 0) {
                    maid.swing(InteractionHand.MAIN_HAND);
                    maid.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.5f, 1.2f);
                    MaidStatusTracker.clearStatus(maid);
                }
            }
            inputChestPos = null;
            outputChestPos = null;
            readyRecipe = null;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            scanCooldown = 8;
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, inputChestPos, 0.65f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        inputChestPos = null;
        outputChestPos = null;
        readyRecipe = null;
    }

    private List<CraftingRecipe> findRecipesForTarget(ServerLevel level, String targetId) {
        if (targetId == null || targetId.isBlank()) return List.of();
        String norm = targetId.trim().toLowerCase(Locale.ROOT);
        List<CraftingRecipe> matches = new ArrayList<>();
        for (CraftingRecipe recipe : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            if (recipe.isSpecial()) continue;
            if (recipe.getId().toString().equalsIgnoreCase(norm)) {
                matches.add(recipe);
                continue;
            }
            ItemStack out = recipe.getResultItem(level.registryAccess());
            if (out.isEmpty()) continue;
            ResourceLocation outKey = ForgeRegistries.ITEMS.getKey(out.getItem());
            if (outKey != null && outKey.toString().equalsIgnoreCase(norm)) {
                matches.add(recipe);
            }
        }
        return matches;
    }

    private boolean canCraftOnce(IItemHandler chest, CraftingRecipe recipe) {
        NonNullList<Ingredient> ingredients = recipe.getIngredients();
        if (ingredients.isEmpty()) return false;

        int slots = chest.getSlots();
        int[] available = new int[slots];
        for (int i = 0; i < slots; i++) {
            available[i] = chest.getStackInSlot(i).getCount();
        }

        for (Ingredient ing : ingredients) {
            if (ing.isEmpty()) continue;
            boolean matched = false;
            for (int i = 0; i < slots; i++) {
                if (available[i] <= 0) continue;
                ItemStack stack = chest.getStackInSlot(i);
                if (ing.test(stack)) {
                    available[i]--;
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return false;
            }
        }
        return true;
    }

    /**
     * Extracts all required ingredients for 1 craft from chest and returns any container
     * crafting remainders (e.g. empty buckets). Returns null if extraction failed.
     */
    private List<ItemStack> consumeIngredients(IItemHandler chest, CraftingRecipe recipe) {
        NonNullList<Ingredient> ingredients = recipe.getIngredients();
        List<ItemStack> consumed = new ArrayList<>();
        List<ItemStack> leftovers = new ArrayList<>();

        for (Ingredient ing : ingredients) {
            if (ing.isEmpty()) continue;
            boolean took = false;
            for (int i = 0; i < chest.getSlots(); i++) {
                ItemStack stack = chest.getStackInSlot(i);
                if (!stack.isEmpty() && ing.test(stack)) {
                    ItemStack extracted = chest.extractItem(i, 1, false);
                    if (!extracted.isEmpty()) {
                        consumed.add(extracted);
                        if (extracted.hasCraftingRemainingItem()) {
                            leftovers.add(extracted.getCraftingRemainingItem());
                        }
                        took = true;
                        break;
                    }
                }
            }
            if (!took) {
                // Roll back consumed items if something changed concurrently
                for (ItemStack c : consumed) {
                    ItemHandlerHelper.insertItemStacked(chest, c, false);
                }
                return null;
            }
        }
        return leftovers;
    }
}
