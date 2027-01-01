package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.MaidSettings;
import net.minecraft.network.chat.Component;
import java.util.WeakHashMap;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/**
 * Auto-Crafter AI:
 * Pulls raw or intermediate resources from her linked chest and any adjacent chests touching it
 * (including an adjacent output chest so she can chain multi-step recipes), crafts them into
 * configured crafting recipes, and places the crafted output into her linked overflow/output
 * chest or a chest touching the linked chest.
 */
public class MaidCrafterTask extends Behavior<EntityMaid> {
    private static volatile Map<String, List<CraftingRecipe>> RECIPE_CACHE = null;

    private static final AbstractContainerMenu DUMMY_MENU = new AbstractContainerMenu(null, -1) {
        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(Player player) {
            return false;
        }
    };

    /** The ingredient each crafter is waiting for, shown in the household menu. */
    private static final Map<EntityMaid, Component> MISSING = new WeakHashMap<>();

    public static Component missingFor(EntityMaid maid) {
        return MISSING.getOrDefault(maid, Component.empty());
    }

    private BlockPos inputChestPos = null;
    private BlockPos outputChestPos = null;
    private CraftingRecipe readyRecipe = null;
    private int scanCooldown = 0;

    public MaidCrafterTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 180);
    }

    public static void clearRecipeCache() {
        RECIPE_CACHE = null;
    }

    /**
     * Collects the maid's primary linked chest handler followed by all distinct storage containers
     * directly adjacent to the linked chest (including an adjacent output chest for chained crafting).
     */
    private static List<IItemHandler> getInputHandlers(ServerLevel level, BlockPos inPos) {
        List<IItemHandler> handlers = new ArrayList<>();
        MaidChestHelper.getItemHandler(level, inPos).ifPresent(handlers::add);
        for (BlockPos adj : MaidChestHelper.findAdjacentChests(level, inPos)) {
            MaidChestHelper.getItemHandler(level, adj).ifPresent(handlers::add);
        }
        return handlers;
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        if (MaidSupplyRunTask.isRunning(maid)) {
            return false;
        }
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
        List<IItemHandler> inputHandlers = getInputHandlers(level, inPos);
        if (inputHandlers.isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }

        // Prefer explicit linked overflow/output chest first, then adjacent chest touching input chest
        BlockPos outPos = data.getOverflowChest()
                .filter(p -> MaidChestHelper.getItemHandler(level, p).isPresent())
                .or(() -> MaidChestHelper.findAdjacentOutputChest(level, inPos))
                .orElse(null);
        if (outPos == null || MaidChestHelper.getItemHandler(level, outPos).isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }

        int maxRecipes = MaidOverdriveConfig.CRAFTER_MAX_RECIPES.get();
        int limit = Math.min(configured.size(), maxRecipes);
        boolean sawChestFull = false;
        int stock = MaidSettings.stockTarget(maid);
        Component missing = null;
        MISSING.remove(maid);

        for (int i = 0; i < limit; i++) {
            String targetId = configured.get(i);
            List<CraftingRecipe> matchingRecipes = findRecipesForTarget(level, targetId);
            for (CraftingRecipe recipe : matchingRecipes) {
                ItemStack result = recipe.getResultItem(level.registryAccess());
                if (result.isEmpty()) continue;
                if (isStocked(level, inPos, outPos, result, stock)) continue;
                if (!canCraftOnce(level, inputHandlers, recipe)) {
                    if (stock > 0 && missing == null) {
                        missing = firstMissing(inputHandlers, recipe);
                    }
                    continue;
                }
                if (!MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, outPos, result, inPos)) {
                    sawChestFull = true;
                    continue;
                }
                this.inputChestPos = inPos;
                this.outputChestPos = outPos;
                this.readyRecipe = recipe;
                MaidStatusTracker.clearStatus(maid);
                return true;
            }
        }
        if (sawChestFull) {
            MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
        } else if (missing != null) {
            MISSING.put(maid, missing);
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_SUPPLIES);
        } else if (stock > 0) {
            // Everything is stocked
            MaidStatusTracker.clearStatus(maid);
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
        return inputChestPos != null && outputChestPos != null && readyRecipe != null
                && level.isLoaded(inputChestPos) && level.isLoaded(outputChestPos);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (inputChestPos == null || outputChestPos == null || readyRecipe == null) return;

        if (inputChestPos.closerToCenterThan(maid.position(), 3.4D)) {
            List<IItemHandler> inputHandlers = getInputHandlers(level, inputChestPos);
            if (!inputHandlers.isEmpty()) {
                int maxCrafts = MaidOverdriveConfig.CRAFTER_CRAFTS_PER_CYCLE.get();
                int crafted = 0;
                for (int c = 0; c < maxCrafts; c++) {
                    ItemStack previewResult = readyRecipe.getResultItem(level.registryAccess());
                    if (previewResult.isEmpty()) break;
                    if (!canCraftOnce(level, inputHandlers, readyRecipe)) break;
                    if (isStocked(level, inputChestPos, outputChestPos, previewResult,
                            MaidSettings.stockTarget(maid))) break;
                    if (!MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, outputChestPos, previewResult, inputChestPos)) {
                        MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
                        break;
                    }
                    CraftResult craftResult = consumeAndAssemble(level, maid, inputHandlers, readyRecipe);
                    if (craftResult == null) break;

                    ItemStack rem = MaidChestHelper.insertWithOverflow(level, maid, outputChestPos, craftResult.output(), inputChestPos);
                    if (!rem.isEmpty()) {
                        MaidInventoryHelper.giveToMaidOrDrop(maid, rem);
                    }
                    // Return container leftovers (e.g. empty buckets from cake) across input chests, then output, then maid/drop
                    for (ItemStack left : craftResult.leftovers()) {
                        if (left.isEmpty()) continue;
                        ItemStack lr = left;
                        for (IItemHandler h : inputHandlers) {
                            lr = ItemHandlerHelper.insertItemStacked(h, lr, false);
                            if (lr.isEmpty()) break;
                        }
                        if (!lr.isEmpty()) {
                            lr = MaidChestHelper.insertWithOverflow(level, maid, outputChestPos, lr, inputChestPos);
                        }
                        if (!lr.isEmpty()) {
                            MaidInventoryHelper.giveToMaidOrDrop(maid, lr);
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

    /** Counts the output chest and the chests touching it, leaving out the input chest. */
    private static boolean isStocked(ServerLevel level, BlockPos inPos, BlockPos outPos,
                                     ItemStack result, int target) {
        if (target <= 0) {
            return false;
        }
        List<IItemHandler> shelves = new ArrayList<>();
        MaidChestHelper.getItemHandler(level, outPos).ifPresent(shelves::add);
        for (BlockPos adj : MaidChestHelper.findAdjacentChests(level, outPos)) {
            if (!adj.equals(inPos)) {
                MaidChestHelper.getItemHandler(level, adj).ifPresent(shelves::add);
            }
        }
        int count = 0;
        for (IItemHandler shelf : shelves) {
            for (int slot = 0; slot < shelf.getSlots(); slot++) {
                ItemStack stack = shelf.getStackInSlot(slot);
                if (stack.is(result.getItem())) {
                    count += stack.getCount();
                }
            }
        }
        return count >= target;
    }

    /** Names an ingredient that is absent, or the first one if there is only too little. */
    private static Component firstMissing(List<IItemHandler> chests, CraftingRecipe recipe) {
        Ingredient fallback = null;
        for (Ingredient ingredient : recipe.getIngredients()) {
            if (ingredient.isEmpty() || ingredient.getItems().length == 0) {
                continue;
            }
            if (fallback == null) {
                fallback = ingredient;
            }
            boolean found = false;
            for (IItemHandler chest : chests) {
                for (int slot = 0; slot < chest.getSlots() && !found; slot++) {
                    ItemStack stack = chest.getStackInSlot(slot);
                    found = !stack.isEmpty() && !MaidInventoryHelper.isPrecious(stack) && ingredient.test(stack);
                }
            }
            if (!found) {
                return ingredient.getItems()[0].getHoverName();
            }
        }
        return fallback == null ? null : fallback.getItems()[0].getHoverName();
    }

    private record CraftResult(ItemStack output, List<ItemStack> leftovers) {}

    private record ConsumedItem(IItemHandler source, ItemStack stack) {}

    private record IndexedIngredient(int gridSlot, Ingredient ingredient, int specificity) {}

    private static List<IndexedIngredient> buildOrderedIngredientSlots(CraftingRecipe recipe) {
        NonNullList<Ingredient> ingredients = recipe.getIngredients();
        List<IndexedIngredient> ordered = new ArrayList<>(ingredients.size());
        int shapelessSlot = 0;
        for (int idx = 0; idx < ingredients.size(); idx++) {
            Ingredient ing = ingredients.get(idx);
            if (ing.isEmpty()) continue;
            int gridSlot = (recipe instanceof ShapedRecipe)
                    ? gridSlotForIngredient(recipe, idx)
                    : shapelessSlot++;
            if (gridSlot < 0 || gridSlot >= 9) return List.of();
            int spec = ing.getItems().length;
            ordered.add(new IndexedIngredient(gridSlot, ing, spec <= 0 ? Integer.MAX_VALUE : spec));
        }
        ordered.sort(Comparator.comparingInt(IndexedIngredient::specificity));
        return ordered;
    }

    private List<CraftingRecipe> findRecipesForTarget(ServerLevel level, String targetId) {
        if (targetId == null || targetId.isBlank()) return List.of();
        Map<String, List<CraftingRecipe>> cache = RECIPE_CACHE;
        if (cache == null) {
            cache = buildRecipeCache(level);
            RECIPE_CACHE = cache;
        }
        String norm = targetId.trim().toLowerCase(Locale.ROOT);
        return cache.getOrDefault(norm, List.of());
    }

    private static Map<String, List<CraftingRecipe>> buildRecipeCache(ServerLevel level) {
        Map<String, List<CraftingRecipe>> map = new HashMap<>();
        for (CraftingRecipe recipe : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            if (recipe.isSpecial()) continue;
            String recipeKey = recipe.getId().toString().toLowerCase(Locale.ROOT);
            map.computeIfAbsent(recipeKey, k -> new ArrayList<>()).add(recipe);

            ItemStack out = recipe.getResultItem(level.registryAccess());
            if (!out.isEmpty()) {
                ResourceLocation outKey = ForgeRegistries.ITEMS.getKey(out.getItem());
                if (outKey != null) {
                    String itemKey = outKey.toString().toLowerCase(Locale.ROOT);
                    if (!itemKey.equals(recipeKey)) {
                        map.computeIfAbsent(itemKey, k -> new ArrayList<>()).add(recipe);
                    }
                }
            }
        }
        return map;
    }

    private static int gridSlotForIngredient(CraftingRecipe recipe, int ingredientIndex) {
        if (recipe instanceof ShapedRecipe shaped) {
            int width = shaped.getWidth();
            if (width > 0 && width <= 3) {
                int row = ingredientIndex / width;
                int col = ingredientIndex % width;
                int slot = row * 3 + col;
                return slot < 9 ? slot : -1;
            }
        }
        return ingredientIndex < 9 ? ingredientIndex : -1;
    }

    private boolean canCraftOnce(ServerLevel level, List<IItemHandler> chests, CraftingRecipe recipe) {
        NonNullList<Ingredient> ingredients = recipe.getIngredients();
        if (ingredients.isEmpty() || ingredients.size() > 9 || chests.isEmpty()) return false;
        List<IndexedIngredient> ordered = buildOrderedIngredientSlots(recipe);
        if (ordered.isEmpty()) return false;

        int chestCount = chests.size();
        int[][] available = new int[chestCount][];
        for (int c = 0; c < chestCount; c++) {
            IItemHandler h = chests.get(c);
            int slots = h.getSlots();
            available[c] = new int[slots];
            for (int i = 0; i < slots; i++) {
                ItemStack st = h.getStackInSlot(i);
                available[c][i] = st.isEmpty() ? 0 : h.extractItem(i, st.getCount(), true).getCount();
            }
        }

        TransientCraftingContainer grid = new TransientCraftingContainer(DUMMY_MENU, 3, 3);
        for (IndexedIngredient item : ordered) {
            Ingredient ing = item.ingredient();
            boolean matched = false;
            outer:
            for (int c = 0; c < chestCount; c++) {
                IItemHandler chest = chests.get(c);
                int[] counts = available[c];
                for (int i = 0; i < counts.length; i++) {
                    if (counts[i] <= 0) continue;
                    ItemStack stack = chest.getStackInSlot(i);
                    if (!MaidInventoryHelper.isPrecious(stack) && ing.test(stack)) {
                        counts[i]--;
                        grid.setItem(item.gridSlot(), stack.copyWithCount(1));
                        matched = true;
                        break outer;
                    }
                }
            }
            if (!matched) {
                return false;
            }
        }
        return recipe.matches(grid, level);
    }

    /**
     * Extracts all required ingredients for 1 craft across the linked chest and its adjacent chests,
     * verifies via TransientCraftingContainer, assembles the output, and returns container leftovers
     * via recipe.getRemainingItems(). Rolls back cleanly to each item's original source chest if
     * extraction or recipe matching fails.
     */
    private CraftResult consumeAndAssemble(ServerLevel level, EntityMaid maid,
                                           List<IItemHandler> chests, CraftingRecipe recipe) {
        NonNullList<Ingredient> ingredients = recipe.getIngredients();
        if (ingredients.isEmpty() || ingredients.size() > 9 || chests.isEmpty()) return null;
        List<IndexedIngredient> ordered = buildOrderedIngredientSlots(recipe);
        if (ordered.isEmpty()) return null;

        List<ConsumedItem> consumed = new ArrayList<>();
        TransientCraftingContainer grid = new TransientCraftingContainer(DUMMY_MENU, 3, 3);

        for (IndexedIngredient item : ordered) {
            Ingredient ing = item.ingredient();
            boolean took = false;
            outer:
            for (IItemHandler chest : chests) {
                for (int i = 0; i < chest.getSlots(); i++) {
                    ItemStack stack = chest.getStackInSlot(i);
                    if (!stack.isEmpty() && !MaidInventoryHelper.isPrecious(stack) && ing.test(stack)) {
                        ItemStack extracted = chest.extractItem(i, 1, false);
                        if (!extracted.isEmpty()) {
                            consumed.add(new ConsumedItem(chest, extracted));
                            grid.setItem(item.gridSlot(), extracted.copyWithCount(1));
                            took = true;
                            break outer;
                        }
                    }
                }
            }
            if (!took) {
                rollbackConsumed(maid, consumed);
                return null;
            }
        }

        if (!recipe.matches(grid, level)) {
            rollbackConsumed(maid, consumed);
            return null;
        }

        ItemStack assembled = recipe.assemble(grid, level.registryAccess());
        if (assembled.isEmpty()) {
            rollbackConsumed(maid, consumed);
            return null;
        }

        NonNullList<ItemStack> remaining = recipe.getRemainingItems(grid);
        List<ItemStack> leftovers = new ArrayList<>();
        for (ItemStack rem : remaining) {
            if (!rem.isEmpty()) {
                leftovers.add(rem);
            }
        }
        return new CraftResult(assembled, leftovers);
    }

    private void rollbackConsumed(EntityMaid maid, List<ConsumedItem> consumed) {
        for (ConsumedItem item : consumed) {
            if (item.stack().isEmpty()) continue;
            ItemStack rem = ItemHandlerHelper.insertItemStacked(item.source(), item.stack(), false);
            if (!rem.isEmpty()) {
                MaidInventoryHelper.giveToMaidOrDrop(maid, rem);
            }
        }
    }
}
