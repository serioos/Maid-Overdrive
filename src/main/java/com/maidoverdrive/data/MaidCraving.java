package com.maidoverdrive.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Optional hidden craving active on a maid (discovered purely via speech bubbles).
 */
public record MaidCraving(String targetId, boolean isTag, long createdTick, long expiresTick) {
    public static final Codec<MaidCraving> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("target").forGetter(MaidCraving::targetId),
            Codec.BOOL.optionalFieldOf("is_tag", false).forGetter(MaidCraving::isTag),
            Codec.LONG.optionalFieldOf("created", 0L).forGetter(MaidCraving::createdTick),
            Codec.LONG.optionalFieldOf("expires", 0L).forGetter(MaidCraving::expiresTick)
    ).apply(instance, MaidCraving::new));

    public boolean isExpired(long currentGameTime) {
        return expiresTick > 0 && currentGameTime > expiresTick;
    }

    public boolean isQuickDelivery(long currentGameTime) {
        long duration = Math.max(200L, expiresTick - createdTick);
        return (currentGameTime - createdTick) <= (duration / 3L);
    }

    public boolean matches(ItemStack stack) {
        if (stack == null || stack.isEmpty() || targetId == null || targetId.isBlank()) {
            return false;
        }
        ResourceLocation rl = ResourceLocation.tryParse(targetId);
        if (rl == null) {
            return false;
        }
        if (isTag) {
            TagKey<Item> tagKey = TagKey.create(Registries.ITEM, rl);
            return stack.is(tagKey);
        }
        ResourceLocation itemKey = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return rl.equals(itemKey);
    }
}
