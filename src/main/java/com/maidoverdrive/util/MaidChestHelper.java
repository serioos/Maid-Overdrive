package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.Optional;
import java.util.function.Predicate;

/**
 * Helper for finding a maid's linked (or nearest) container and safely depositing/extracting items.
 */
public final class MaidChestHelper {

    public static Optional<BlockPos> findLinkedOrNearestChest(ServerLevel level, EntityMaid maid, int radius) {
        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        if (data.getLinkedChest().isPresent()) {
            BlockPos linked = data.getLinkedChest().get();
            if (getItemHandler(level, linked).isPresent()) {
                return Optional.of(linked);
            }
        }
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -3, -radius),
                center.offset(radius, 3, radius))) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null) continue;
            // Skip furnaces/smokers/campfires/hoppers so we pick real storage containers
            if (be instanceof net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity
                    || be instanceof net.minecraft.world.level.block.entity.CampfireBlockEntity
                    || be instanceof net.minecraft.world.level.block.entity.BrewingStandBlockEntity) {
                continue;
            }
            if (be.getCapability(ForgeCapabilities.ITEM_HANDLER).isPresent()) {
                double d = pos.distSqr(maid.blockPosition());
                if (d < bestDist) {
                    bestDist = d;
                    best = pos.immutable();
                }
            }
        }
        return Optional.ofNullable(best);
    }

    public static Optional<IItemHandler> getItemHandler(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) {
            return Optional.empty();
        }
        return be.getCapability(ForgeCapabilities.ITEM_HANDLER).resolve();
    }

    /**
     * Computes fraction [0.0 .. 1.0] of occupied slots in the maid's backpack/inventory.
     */
    public static double getInventoryFullness(EntityMaid maid) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        int total = inv.getSlots();
        if (total <= 0) return 0.0;
        int filled = 0;
        for (int i = 0; i < total; i++) {
            if (!inv.getStackInSlot(i).isEmpty()) {
                filled++;
            }
        }
        return (double) filled / (double) total;
    }

    /**
     * Deposits non-essential gathered items from the maid's backpack into the target chest,
     * preserving tools, weapons, armor, food, torches, and a reserve stack of saplings/bonemeal.
     */
    public static int depositGatheredItems(EntityMaid maid, IItemHandler chest) {
        IItemHandler maidInv = maid.getAvailableBackpackInv();
        int movedStacks = 0;
        for (int i = 0; i < maidInv.getSlots(); i++) {
            ItemStack stack = maidInv.getStackInSlot(i);
            if (stack.isEmpty() || shouldKeepInMaid(stack)) {
                continue;
            }
            ItemStack extracted = maidInv.extractItem(i, stack.getCount(), true);
            if (extracted.isEmpty()) continue;

            ItemStack remainder = ItemHandlerHelper.insertItemStacked(chest, extracted, false);
            int inserted = extracted.getCount() - remainder.getCount();
            if (inserted > 0) {
                maidInv.extractItem(i, inserted, false);
                movedStacks++;
            }
        }
        return movedStacks;
    }

    private static boolean shouldKeepInMaid(ItemStack stack) {
        Item item = stack.getItem();
        return item instanceof DiggerItem
                || item instanceof SwordItem
                || item instanceof BowItem
                || item instanceof CrossbowItem
                || item instanceof ArmorItem
                || item instanceof ShieldItem
                || item instanceof ShearsItem
                || item.isEdible()
                || stack.is(ItemTags.SAPLINGS)
                || item == Items.BONE_MEAL
                || item == Items.TORCH;
    }

    /**
     * Extracts up to maxCount items matching predicate from a container.
     */
    public static ItemStack extractMatching(IItemHandler container, Predicate<ItemStack> predicate, int maxCount) {
        for (int i = 0; i < container.getSlots(); i++) {
            ItemStack stack = container.getStackInSlot(i);
            if (!stack.isEmpty() && predicate.test(stack)) {
                ItemStack extracted = container.extractItem(i, Math.min(maxCount, stack.getCount()), false);
                if (!extracted.isEmpty()) {
                    return extracted;
                }
            }
        }
        return ItemStack.EMPTY;
    }

    private MaidChestHelper() {}
}
