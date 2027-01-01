package com.maidoverdrive.item;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Brooms and rags maids hold while cleaning. A craftable broom is a normal item. One a maid pulls
 * out of thin air is tagged as conjured and evaporates if a player ever gets hold of it.
 */
public class MaidPropItem extends Item {
    public static final String CONJURED_TAG = "MaidOverdriveConjured";

    public MaidPropItem(Properties properties) {
        super(properties);
    }

    public static boolean isConjured(ItemStack stack) {
        return stack.getItem() instanceof MaidPropItem && stack.hasTag() && stack.getTag().getBoolean(CONJURED_TAG);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!level.isClientSide && entity instanceof Player && isConjured(stack)) {
            stack.setCount(0);
        }
    }
}
