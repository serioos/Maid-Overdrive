package com.maidoverdrive.util;

import net.minecraft.nbt.CompoundTag;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.Nullable;

/**
 * Centralized direct-to-inventory item transfer utility so items produced by maid actions
 * go directly into her inventory (or linked chest) instead of spawning as ground ItemEntities,
 * with safe world-drop fallbacks so items are never silently voided.
 */
public final class MaidInventoryHelper {

    /** Named, enchanted or filled items that no job may use up. */
    public static boolean isPrecious(ItemStack stack) {
        if (stack.hasCustomHoverName() || stack.isEnchanted()) {
            return true;
        }
        CompoundTag tag = stack.getTag();
        return tag != null && (tag.contains("StoredEnchantments")
                || tag.contains("BlockEntityTag") || tag.contains("Items"));
    }


    /**
     * Inserts stack directly into the maid's backpack first, then her general inventory.
     * Returns any leftover stack that could not fit.
     */
    public static ItemStack giveToMaid(EntityMaid maid, ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack remaining = stack.copy();
        IItemHandler backpack = maid.getAvailableBackpackInv();
        remaining = ItemHandlerHelper.insertItemStacked(backpack, remaining, false);
        if (!remaining.isEmpty()) {
            IItemHandler allInv = maid.getAvailableInv(true);
            if (allInv != backpack) {
                remaining = ItemHandlerHelper.insertItemStacked(allInv, remaining, false);
            }
        }
        return remaining;
    }

    /**
     * Inserts stack into the maid's inventory, dropping any uninserted remainder at her location
     * so items are never silently voided.
     */
    public static void giveToMaidOrDrop(EntityMaid maid, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        ItemStack remaining = giveToMaid(maid, stack);
        if (!remaining.isEmpty()) {
            maid.spawnAtLocation(remaining);
        }
    }

    /**
     * Inserts stack into the maid's inventory first, spilling any overflow into her linked
     * (or overflow/adjacent) chest if provided, avoiding ground drops whenever possible.
     */
    public static ItemStack giveToMaidOrChest(ServerLevel level, EntityMaid maid, ItemStack stack,
                                              @Nullable BlockPos primaryChest) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack remaining = giveToMaid(maid, stack);
        if (!remaining.isEmpty() && primaryChest != null) {
            remaining = MaidChestHelper.insertWithOverflow(level, maid, primaryChest, remaining);
        }
        return remaining;
    }

    /**
     * Inserts stack into the maid's inventory, then her linked/overflow chest, and drops any
     * remaining stack in-world if both are completely full.
     */
    public static void giveToMaidOrChestOrDrop(ServerLevel level, EntityMaid maid, ItemStack stack,
                                               @Nullable BlockPos primaryChest) {
        ItemStack remaining = giveToMaidOrChest(level, maid, stack, primaryChest);
        if (!remaining.isEmpty()) {
            maid.spawnAtLocation(remaining);
        }
    }

    private MaidInventoryHelper() {}
}
