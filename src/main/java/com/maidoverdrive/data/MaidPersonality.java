package com.maidoverdrive.data;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.UUID;

/**
 * Persistent personality trait assigned deterministically from each maid's UUID on first load
 * (optionally editable in the Management Menu). Modifies gossip pools, idle break frequency,
 * gift weight, weather reactions, status flavor text, and cross-mod compatibility behavior.
 */
public enum MaidPersonality {
    MISCHIEVOUS("mischievous", 0xFFAA44, ChatFormatting.GOLD, 1.5f, 1.0f, 1.0f, false),
    GENTLE("gentle", 0xFF99CC, ChatFormatting.LIGHT_PURPLE, 0.8f, 1.6f, 1.0f, true),
    DILIGENT("diligent", 0x66CCFF, ChatFormatting.AQUA, 0.6f, 0.9f, 0.6f, false),
    SOCIAL("social", 0x77EE77, ChatFormatting.GREEN, 1.6f, 1.2f, 1.4f, true),
    PROTECTIVE("protective", 0x5588FF, ChatFormatting.BLUE, 0.9f, 1.0f, 0.9f, false),
    TSUNDERE("tsundere", 0xFF6688, ChatFormatting.RED, 1.3f, 1.3f, 1.0f, false),
    YANDERE("yandere", 0xCC2255, ChatFormatting.DARK_RED, 1.1f, 1.4f, 0.8f, false);

    private final String id;
    private final int color;
    private final ChatFormatting chatColor;
    private final float gossipWeight;
    private final float giftWeight;
    private final float teaBreakFactor;
    private final boolean seeksStormShelter;

    MaidPersonality(String id, int color, ChatFormatting chatColor,
                    float gossipWeight, float giftWeight, float teaBreakFactor, boolean seeksStormShelter) {
        this.id = id;
        this.color = color;
        this.chatColor = chatColor;
        this.gossipWeight = gossipWeight;
        this.giftWeight = giftWeight;
        this.teaBreakFactor = teaBreakFactor;
        this.seeksStormShelter = seeksStormShelter;
    }

    public String getId() {
        return id;
    }

    public int getColor() {
        return color;
    }

    public ChatFormatting getChatColor() {
        return chatColor;
    }

    public float getGossipWeight() {
        return gossipWeight;
    }

    public float getGiftWeight() {
        return giftWeight;
    }

    public float getTeaBreakFactor() {
        return teaBreakFactor;
    }

    public boolean seeksStormShelter() {
        return seeksStormShelter;
    }

    public Component getDisplayName() {
        return Component.translatable("personality.maidoverdrive." + id).withStyle(chatColor);
    }

    public String getLangKey() {
        return "personality.maidoverdrive." + id;
    }

    public static MaidPersonality fromUuid(UUID uuid) {
        if (uuid == null) {
            return GENTLE;
        }
        MaidPersonality[] values = values();
        int idx = Math.floorMod((int) (uuid.getLeastSignificantBits() ^ uuid.getMostSignificantBits()), values.length);
        return values[idx];
    }

    public static MaidPersonality fromId(String raw, UUID fallbackUuid) {
        if (raw != null && !raw.isBlank()) {
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (MaidPersonality p : values()) {
                if (p.id.equals(normalized)) {
                    return p;
                }
            }
        }
        return fromUuid(fallbackUuid);
    }

    public MaidPersonality next() {
        MaidPersonality[] values = values();
        return values[(this.ordinal() + 1) % values.length];
    }
}
