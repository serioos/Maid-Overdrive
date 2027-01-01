package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.item.MaidPropItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;

/**
 * Temporarily puts a cleaning prop in a maid's main hand. Whatever she was holding is written to
 * her persistent NBT first, so it survives chunk unloads and restarts, and is given back when the
 * routine ends, when she reloads, or just before she dies.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MaidPropHelper {
    private static final String STASH = "MaidOverdriveStashedHand";

    public static void equip(EntityMaid maid, Item prop) {
        if (maid.getMainHandItem().getItem() == prop && maid.getPersistentData().contains(STASH)) return;
        restore(maid);

        // Use a real one from her backpack if she carries it
        ItemStack held = ItemStack.EMPTY;
        ItemStackHandler inv = maid.getMaidInv();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (s.getItem() == prop && !MaidPropItem.isConjured(s)) {
                held = inv.extractItem(i, 1, false);
                break;
            }
        }
        ItemStack original = maid.getMainHandItem();
        if (held.isEmpty() && original.getItem() == prop) return; // already holding a real one
        if (held.isEmpty()) {
            held = new ItemStack(prop);
            held.getOrCreateTag().putBoolean(MaidPropItem.CONJURED_TAG, true);
        }
        maid.getPersistentData().put(STASH, original.save(new CompoundTag()));
        maid.setItemInHand(InteractionHand.MAIN_HAND, held);
    }

    public static void restore(EntityMaid maid) {
        CompoundTag data = maid.getPersistentData();
        if (!data.contains(STASH)) return;
        ItemStack original = ItemStack.of(data.getCompound(STASH));
        data.remove(STASH);

        ItemStack current = maid.getMainHandItem();
        if (current.getItem() instanceof MaidPropItem) {
            maid.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            if (!MaidPropItem.isConjured(current)) stow(maid, current);
        }
        // Sweep up a conjured prop that something else moved into her backpack
        ItemStackHandler inv = maid.getMaidInv();
        for (int i = 0; i < inv.getSlots(); i++) {
            if (MaidPropItem.isConjured(inv.getStackInSlot(i))) inv.setStackInSlot(i, ItemStack.EMPTY);
        }
        if (original.isEmpty()) return;
        if (maid.getMainHandItem().isEmpty()) {
            maid.setItemInHand(InteractionHand.MAIN_HAND, original);
        } else {
            stow(maid, original);
        }
    }

    private static void stow(EntityMaid maid, ItemStack stack) {
        ItemStack rest = ItemHandlerHelper.insertItemStacked(maid.getMaidInv(), stack, false);
        if (!rest.isEmpty()) maid.spawnAtLocation(rest);
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof EntityMaid maid) {
            restore(maid);
        } else if (event.getEntity() instanceof ItemEntity item && MaidPropItem.isConjured(item.getItem())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof EntityMaid maid && !maid.level().isClientSide) {
            restore(maid);
        }
    }

    private MaidPropHelper() {}
}
