package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.MaidStatusTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Campfire, Smoker, Furnace & Blast Furnace Chef AI:
 * Pulls raw food & fuel from her primary linked (Input) chest, tends nearby cooking stations,
 * and deposits cooked outputs & surplus food into her separate Output chest (her linked
 * overflow/output chest, or an adjacent chest touching the input chest, falling back to input chest)
 * with multi-chest overflow support.
 */
public class MaidChefTask extends Behavior<EntityMaid> {
    private static final Map<RecipeType<?>, Map<Item, Integer>> COOK_TIME_CACHE = new ConcurrentHashMap<>();

    private final SimpleContainer recipeProbe = new SimpleContainer(1);
    private BlockPos targetStation = null;
    private BlockPos inputChest = null;
    private BlockPos outputChest = null;
    private boolean unloadingFood = false;
    private int scanCooldown = 0;

    public MaidChefTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 160);
    }

    public static void clearRecipeCache() {
        COOK_TIME_CACHE.clear();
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
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }
        BlockPos inPos = chestOpt.get();
        Optional<IItemHandler> inHandlerOpt = MaidChestHelper.getItemHandler(level, inPos);
        if (inHandlerOpt.isEmpty()) {
            return false;
        }
        IItemHandler inHandler = inHandlerOpt.get();

        // Separate Output Chest: explicit linked overflow/output chest -> adjacent chest -> input chest
        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        BlockPos outPos = data.getOverflowChest()
                .filter(p -> MaidChestHelper.getItemHandler(level, p).isPresent())
                .or(() -> MaidChestHelper.findAdjacentOutputChest(level, inPos))
                .orElse(inPos);

        // If backpack is full and she has surplus food to unload, empty into output chest first
        boolean canUnloadFood = hasUnloadableFood(level, maid, outPos);
        if (canUnloadFood && !MaidChestHelper.hasEmptySlot(maid)) {
            this.inputChest = inPos;
            this.outputChest = outPos;
            this.targetStation = outPos;
            this.unloadingFood = true;
            MaidStatusTracker.clearStatus(maid);
            return true;
        }

        ChestSummary summary = summarizeChest(level, inHandler);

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
                    if (stationNeedsAttention(level, maid, pos, be, outPos, summary)) {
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
            this.inputChest = inPos;
            this.outputChest = outPos;
            this.targetStation = bestStation;
            this.unloadingFood = false;
            MaidStatusTracker.clearStatus(maid);
            return true;
        }

        if (canUnloadFood) {
            this.inputChest = inPos;
            this.outputChest = outPos;
            this.targetStation = outPos;
            this.unloadingFood = true;
            MaidStatusTracker.clearStatus(maid);
            return true;
        }
        MaidStatusTracker.clearStatus(maid);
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
        return targetStation != null && inputChest != null && outputChest != null && level.isLoaded(targetStation);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetStation == null || inputChest == null || outputChest == null) return;

        if (targetStation.closerToCenterThan(maid.position(), 3.2)) {
            if (unloadingFood) {
                int moved = unloadSurplusFood(level, maid, outputChest);
                if (moved > 0) {
                    maid.swing(InteractionHand.MAIN_HAND);
                    maid.playSound(SoundEvents.CHEST_CLOSE, 0.5f, 1.1f);
                    MaidStatusTracker.clearStatus(maid);
                } else {
                    MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
                }
            } else {
                MaidChestHelper.getItemHandler(level, inputChest).ifPresent(inHandler -> {
                    BlockEntity be = level.getBlockEntity(targetStation);
                    if (be instanceof CampfireBlockEntity campfire) {
                        tendCampfire(level, maid, campfire, inHandler);
                    } else if (be instanceof AbstractFurnaceBlockEntity furnace) {
                        tendFurnace(level, maid, furnace, inHandler, outputChest);
                    }
                });
            }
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
        inputChest = null;
        outputChest = null;
        unloadingFood = false;
    }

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

    private boolean hasUnloadableFood(ServerLevel level, EntityMaid maid, BlockPos outChestPos) {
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
            BlockPos excludeIn = outChestPos.equals(inputChest) ? null : inputChest;
            if (MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, outChestPos, stack, excludeIn)) {
                return true;
            }
        }
        return false;
    }

    private int unloadSurplusFood(ServerLevel level, EntityMaid maid, BlockPos outChestPos) {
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

            BlockPos excludeIn = outChestPos.equals(inputChest) ? null : inputChest;
            ItemStack remainder = MaidChestHelper.insertWithOverflow(level, maid, outChestPos, simulated, excludeIn);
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

    private boolean stationNeedsAttention(ServerLevel level, EntityMaid maid, BlockPos pos, BlockEntity be,
                                          BlockPos outChestPos, ChestSummary summary) {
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
            BlockPos excludeIn = outChestPos.equals(inputChest) ? null : inputChest;
            ItemStack output = furnace.getItem(2);
            if (!output.isEmpty() && MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, outChestPos, output, excludeIn)) {
                return true;
            }
            RecipeType<? extends AbstractCookingRecipe> recipeType = getRecipeTypeForFurnace(furnace);
            ItemStack fuelSlot = furnace.getItem(1);
            ItemStack inputSlot = furnace.getItem(0);

            if (!fuelSlot.isEmpty() && ForgeHooks.getBurnTime(fuelSlot, recipeType) <= 0
                    && MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, outChestPos, fuelSlot, excludeIn)) {
                return true;
            }
            boolean hasCookable = summary.hasCookableFor(recipeType);
            if (inputSlot.isEmpty() && hasCookable) {
                return true;
            }
            if (fuelSlot.isEmpty() && summary.hasFuelFor(recipeType) && (!inputSlot.isEmpty() || hasCookable)) {
                return true;
            }
        }
        return false;
    }

    private void tendCampfire(ServerLevel level, EntityMaid maid,
                              CampfireBlockEntity campfire, IItemHandler inChest) {
        boolean acted = false;
        for (int s = 0; s < campfire.getItems().size(); s++) {
            if (!campfire.getItems().get(s).isEmpty()) continue;

            ItemStack raw = MaidChestHelper.extractMatching(inChest,
                    stack -> getCookTime(level, stack, RecipeType.CAMPFIRE_COOKING) > 0, 1);
            if (raw.isEmpty()) break;

            int cookTime = getCookTime(level, raw, RecipeType.CAMPFIRE_COOKING);
            if (campfire.placeFood(maid, raw, cookTime)) {
                acted = true;
            } else {
                ItemStack rem = ItemHandlerHelper.insertItemStacked(inChest, raw, false);
                if (!rem.isEmpty()) {
                    MaidInventoryHelper.giveToMaidOrDrop(maid, rem);
                }
            }
        }
        if (acted) {
            maid.swing(InteractionHand.MAIN_HAND);
            maid.playSound(SoundEvents.CAMPFIRE_CRACKLE, 0.7f, 1.0f);
        }
    }

    private void tendFurnace(ServerLevel level, EntityMaid maid,
                             AbstractFurnaceBlockEntity furnace, IItemHandler inChest, BlockPos outChestPos) {
        boolean acted = false;
        boolean outputBlocked = false;
        RecipeType<? extends AbstractCookingRecipe> recipeType = getRecipeTypeForFurnace(furnace);

        BlockPos excludeIn = outChestPos.equals(inputChest) ? null : inputChest;

        // 1. Collect cooked output -> deposit into separate output chest (with overflow)
        ItemStack output = furnace.getItem(2);
        if (!output.isEmpty()) {
            ItemStack remainder = MaidChestHelper.insertWithOverflow(level, maid, outChestPos, output.copy(), excludeIn);
            if (remainder.getCount() < output.getCount()) {
                furnace.setItem(2, remainder);
                furnace.getRecipesToAwardAndPopExperience(level, Vec3.atCenterOf(furnace.getBlockPos()));
                acted = true;
            } else {
                outputBlocked = true;
            }
        }

        // 2. Remove spent non-fuel item (e.g. empty bucket) -> output chest
        ItemStack fuel = furnace.getItem(1);
        if (!fuel.isEmpty() && ForgeHooks.getBurnTime(fuel, recipeType) <= 0) {
            ItemStack remainder = MaidChestHelper.insertWithOverflow(level, maid, outChestPos, fuel.copy(), excludeIn);
            if (remainder.getCount() < fuel.getCount()) {
                furnace.setItem(1, remainder);
                fuel = remainder;
                acted = true;
            } else {
                outputBlocked = true;
            }
        }

        // 3. Load raw cookables from input chest
        ItemStack input = furnace.getItem(0);
        if (input.isEmpty()) {
            ItemStack raw = MaidChestHelper.extractMatching(inChest,
                    stack -> getCookTime(level, stack, recipeType) > 0, 16);
            if (!raw.isEmpty()) {
                furnace.setItem(0, raw);
                input = raw;
                acted = true;
            }
        }

        // 4. Refuel from input chest
        if (fuel.isEmpty() && !input.isEmpty()) {
            ItemStack extractedFuel = MaidChestHelper.extractMatching(inChest,
                    stack -> !MaidInventoryHelper.isPrecious(stack)
                            && ForgeHooks.getBurnTime(stack, recipeType) > 0, 16);
            if (!extractedFuel.isEmpty()) {
                furnace.setItem(1, extractedFuel);
                acted = true;
            }
        }

        if (acted) {
            furnace.setChanged();
            maid.swing(InteractionHand.MAIN_HAND);
            maid.playSound(SoundEvents.FURNACE_FIRE_CRACKLE, 0.6f, 1.0f);
            MaidStatusTracker.clearStatus(maid);
        } else if (outputBlocked) {
            MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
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
        if (stack.isEmpty()) {
            return 0;
        }
        if (!stack.hasTag()) {
            Map<Item, Integer> byItem = COOK_TIME_CACHE.computeIfAbsent(recipeType, t -> new ConcurrentHashMap<>());
            Integer cached = byItem.get(stack.getItem());
            if (cached != null) {
                return cached;
            }
            int computed = lookupCookTime(level, stack, recipeType);
            byItem.put(stack.getItem(), computed);
            return computed;
        }
        return lookupCookTime(level, stack, recipeType);
    }

    private int lookupCookTime(ServerLevel level, ItemStack stack,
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
