package com.maidoverdrive.util;

import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/**
 * Dynamically scans ForgeRegistries.ITEMS once on startup/reload for edible foods
 * within balanced survival rarity/nutrition guardrails, automatically supporting
 * modded foods (Farmer's Delight, etc.) without manual item lists.
 */
public final class DynamicFoodCatalog {
    public record FoodOption(String itemId, Item item, int nutrition, float saturation) {}

    private static volatile List<FoodOption> cachedFoods = null;

    public static List<FoodOption> getCatalog() {
        List<FoodOption> local = cachedFoods;
        if (local != null) {
            return local;
        }
        int maxNutrition = 10;
        try {
            maxNutrition = MaidOverdriveConfig.MAX_COOKED_FOOD_NUTRITION.get();
        } catch (IllegalStateException ignored) {}

        List<FoodOption> built = new ArrayList<>();
        for (Map.Entry<net.minecraft.resources.ResourceKey<Item>, Item> entry : ForgeRegistries.ITEMS.getEntries()) {
            Item item = entry.getValue();
            if (item == null || item == Items.AIR || !item.isEdible()) {
                continue;
            }
            ItemStack sample = new ItemStack(item);
            if (sample.getRarity() != Rarity.COMMON) {
                continue;
            }
            FoodProperties props = item.getFoodProperties(sample, null);
            if (props == null) {
                continue;
            }
            int nut = props.getNutrition();
            if (nut <= 0 || nut > maxNutrition) {
                continue;
            }
            // Skip clearly harmful/raw/unappetizing vanilla items
            if (item == Items.ROTTEN_FLESH || item == Items.SPIDER_EYE
                    || item == Items.POISONOUS_POTATO || item == Items.PUFFERFISH
                    || item == Items.CHORUS_FRUIT || item == Items.SUSPICIOUS_STEW) {
                continue;
            }
            ResourceLocation rl = entry.getKey().location();
            built.add(new FoodOption(rl.toString(), item, nut, props.getSaturationModifier()));
        }
        built.sort(Comparator.comparing(FoodOption::itemId));
        cachedFoods = Collections.unmodifiableList(built);
        return cachedFoods;
    }

    public static boolean isAllowedFood(String itemId) {
        if (itemId == null || itemId.isBlank()) return false;
        for (FoodOption opt : getCatalog()) {
            if (opt.itemId().equals(itemId)) {
                return true;
            }
        }
        return false;
    }

    public static void clearCache() {
        cachedFoods = null;
    }

    private DynamicFoodCatalog() {}
}
