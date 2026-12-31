package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.Nullable;

/**
 * Centralized direct-to-inventory item transfer utility so items produced by maid actions
 * go directly into her inventory (or linked chest) instead of spawning as ground ItemEntities.
 */
public final class MaidInventoryHelper {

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
            remaining = ItemHandlerHelper.insertItemStacked(maid.getAvailableInv(true), remaining, false);
        }
        return remaining;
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

    private MaidInventoryHelper() {}
}
