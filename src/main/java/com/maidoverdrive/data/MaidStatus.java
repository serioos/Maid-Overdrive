package com.maidoverdrive.data;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Runtime pause/idle status indicators shown as floating status bubbles above maids
 * and optionally as throttled actionbar hints to their owner.
 */
public enum MaidStatus {
    NONE("none", 0xFFFFFF, ChatFormatting.WHITE),
    INVENTORY_FULL("inventory_full", 0xFFAA00, ChatFormatting.GOLD),
    TOOL_LOW("tool_low", 0xFF5555, ChatFormatting.RED),
    CHEST_FULL("chest_full", 0xFF8833, ChatFormatting.GOLD),
    NO_TOOL("no_tool", 0xFF5555, ChatFormatting.RED),
    NO_SUPPLIES("no_supplies", 0x55FFFF, ChatFormatting.AQUA),
    NO_CHEST("no_chest", 0xFFFF55, ChatFormatting.YELLOW);

    private final String key;
    private final int color;
    private final ChatFormatting chatFormatting;

    MaidStatus(String key, int color, ChatFormatting chatFormatting) {
        this.key = key;
        this.color = color;
        this.chatFormatting = chatFormatting;
    }

    public String getKey() {
        return key;
    }

    public int getColor() {
        return color;
    }

    public ChatFormatting getChatFormatting() {
        return chatFormatting;
    }

    public Component getShortLabel() {
        return Component.translatable("status.maidoverdrive." + key);
    }

    public Component getHintMessage(Component maidName) {
        return Component.translatable("status.maidoverdrive." + key + ".hint", maidName)
                .withStyle(chatFormatting);
    }

    public ItemStack getIcon() {
        return switch (this) {
            case INVENTORY_FULL -> new ItemStack(Items.CHEST);
            case TOOL_LOW, NO_TOOL -> new ItemStack(Items.IRON_PICKAXE);
            case CHEST_FULL -> new ItemStack(Items.BARRIER);
            case NO_SUPPLIES -> new ItemStack(Items.TORCH);
            case NO_CHEST -> new ItemStack(Items.ENDER_CHEST);
            case NONE -> ItemStack.EMPTY;
        };
    }

    public static MaidStatus fromOrdinal(int ordinal) {
        MaidStatus[] values = values();
        if (ordinal < 0 || ordinal >= values.length) {
            return NONE;
        }
        return values[ordinal];
    }
}
