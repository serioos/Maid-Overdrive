package com.maidoverdrive.util;

import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cached tag/rarity/category barter valuation catalog supporting arbitrary vanilla and modded items.
 * Enforces category-locked trades, configurable barter margin, and per-maid daily stock caps
 * to prevent infinite value loops.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MerchantBarterCatalog {

    public enum BarterCategory {
        STONE("stone"),
        LOGS("logs"),
        PLANKS("planks"),
        CROPS("crops"),
        METALS_GEMS("metals_gems"),
        FOOD("food"),
        WOOL_DYES("wool_dyes");

        private final String id;

        BarterCategory(String id) {
            this.id = id;
        }

        public String getId() {
            return id;
        }
    }

    public record CatalogItem(Item item, ResourceLocation id, BarterCategory category, double value) {}

    public record BarterOffer(ResourceLocation outputItemId, int inputCount, int outputCount,
                              int remainingStock, int maxStock) {}

    private static volatile boolean built = false;
    private static final Map<BarterCategory, List<CatalogItem>> BY_CATEGORY = new EnumMap<>(BarterCategory.class);
    private static final Map<Item, CatalogItem> BY_ITEM = new HashMap<>();

    // Key: maidUUID + ":" + cycle + ":" + inputId + "->" + outputId -> trades used
    private static final Map<String, Integer> USED_TRADES = new ConcurrentHashMap<>();

    private static synchronized void ensureBuilt() {
        if (built) return;
        BY_CATEGORY.clear();
        BY_ITEM.clear();
        for (BarterCategory cat : BarterCategory.values()) {
            BY_CATEGORY.put(cat, new ArrayList<>());
        }

        for (Item item : ForgeRegistries.ITEMS.getValues()) {
            if (item == null || item == Items.AIR) continue;
            ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
            if (id == null) continue;

            ItemStack stack = new ItemStack(item);
            // Never allow creative/unobtainable or epic boss drops in general barter
            if (stack.getRarity() == Rarity.EPIC) continue;
            if (item == Items.NETHER_STAR || item == Items.DRAGON_EGG || item == Items.BEACON
                    || item == Items.BEDROCK || item == Items.COMMAND_BLOCK || item == Items.BARRIER
                    || item == Items.TOTEM_OF_UNDYING || item == Items.ENCHANTED_GOLDEN_APPLE) {
                continue;
            }

            BarterCategory cat = classify(item, stack);
            if (cat == null) continue;

            double value = computeValue(item, stack, cat);
            CatalogItem entry = new CatalogItem(item, id, cat, value);
            BY_CATEGORY.get(cat).add(entry);
            BY_ITEM.put(item, entry);
        }

        // Deterministic sort for reproducible offers across restarts
        for (List<CatalogItem> list : BY_CATEGORY.values()) {
            list.sort(Comparator.comparing(e -> e.id().toString()));
        }
        built = true;
    }

    private static BarterCategory classify(Item item, ItemStack stack) {
        if (stack.is(ItemTags.LOGS)) return BarterCategory.LOGS;
        if (stack.is(ItemTags.PLANKS)) return BarterCategory.PLANKS;
        if (stack.is(Tags.Items.STONE) || stack.is(Tags.Items.COBBLESTONE) || stack.is(ItemTags.STONE_BRICKS)) {
            return BarterCategory.STONE;
        }
        if (stack.is(Tags.Items.INGOTS) || stack.is(Tags.Items.GEMS) || stack.is(Tags.Items.RAW_MATERIALS)) {
            return BarterCategory.METALS_GEMS;
        }
        if (stack.is(Tags.Items.CROPS) || stack.is(Tags.Items.SEEDS)) {
            return BarterCategory.CROPS;
        }
        if (stack.is(ItemTags.WOOL) || stack.is(Tags.Items.DYES)) {
            return BarterCategory.WOOL_DYES;
        }
        if (item.isEdible()) {
            FoodProperties fp = item.getFoodProperties();
            if (fp != null && fp.getNutrition() > 0 && fp.getNutrition() <= 12) {
                return BarterCategory.FOOD;
            }
        }
        return null;
    }

    private static double computeValue(Item item, ItemStack stack, BarterCategory cat) {
        double base = switch (cat) {
            case STONE -> 1.0;
            case PLANKS -> 1.0;
            case LOGS -> 4.0;
            case CROPS -> 2.0;
            case WOOL_DYES -> 3.0;
            case FOOD -> {
                FoodProperties fp = item.getFoodProperties();
                yield fp != null ? Math.max(2.0, fp.getNutrition() * 1.5) : 3.0;
            }
            case METALS_GEMS -> {
                if (item == Items.NETHERITE_INGOT || item == Items.NETHERITE_SCRAP) yield 64.0;
                if (item == Items.DIAMOND || item == Items.EMERALD) yield 24.0;
                if (item == Items.GOLD_INGOT || item == Items.RAW_GOLD) yield 10.0;
                if (item == Items.IRON_INGOT || item == Items.RAW_IRON) yield 6.0;
                if (item == Items.COPPER_INGOT || item == Items.RAW_COPPER) yield 3.0;
                yield stack.is(Tags.Items.GEMS) ? 16.0 : 8.0;
            }
        };
        if (stack.getRarity() == Rarity.UNCOMMON) base *= 1.5;
        if (stack.getRarity() == Rarity.RARE) base *= 2.5;
        return base;
    }

    public static Optional<CatalogItem> lookup(Item item) {
        ensureBuilt();
        return Optional.ofNullable(BY_ITEM.get(item));
    }

    public static long getRefreshCycle(long gameTime) {
        int interval = Math.max(1200, MaidOverdriveConfig.MERCHANT_REFRESH_INTERVAL_TICKS.get());
        return gameTime / interval;
    }

    /**
     * Generates 3-5 deterministic, category-locked barter offers for the offered item,
     * applying the configured barter margin so no infinite value loop is possible.
     */
    public static List<BarterOffer> getOffersFor(UUID maidId, long gameTime, Item inputItem) {
        ensureBuilt();
        CatalogItem input = BY_ITEM.get(inputItem);
        if (input == null) return Collections.emptyList();

        List<CatalogItem> pool = BY_CATEGORY.get(input.category());
        if (pool == null || pool.size() <= 1) return Collections.emptyList();

        // Filter candidates within a reasonable value ratio (0.25x to 4.0x) and != inputItem
        List<CatalogItem> candidates = new ArrayList<>();
        for (CatalogItem ci : pool) {
            if (ci.item() == inputItem) continue;
            double ratio = ci.value() / input.value();
            if (ratio >= 0.25 && ratio <= 4.0) {
                candidates.add(ci);
            }
        }
        if (candidates.isEmpty()) return Collections.emptyList();

        long cycle = getRefreshCycle(gameTime);
        long seed = maidId.getMostSignificantBits() ^ (cycle * 31L) ^ input.id().toString().hashCode();
        Random rng = new Random(seed);
        Collections.shuffle(candidates, rng);

        int maxOffers = Math.min(5, candidates.size());
        double margin = MaidOverdriveConfig.MERCHANT_BARTER_MARGIN.get();
        int maxStock = MaidOverdriveConfig.MERCHANT_MAX_DAILY_TRADES_PER_OFFER.get();

        List<BarterOffer> offers = new ArrayList<>(maxOffers);
        for (int i = 0; i < maxOffers; i++) {
            CatalogItem out = candidates.get(i);
            // Effective value after barter tax/margin:
            // inputCount * input.value * (1 - margin) >= outputCount * out.value
            int inputCount;
            int outputCount;
            if (out.value() <= input.value() * (1.0 - margin)) {
                inputCount = 1;
                outputCount = Math.max(1, (int) Math.floor((input.value() * (1.0 - margin)) / out.value()));
            } else {
                outputCount = 1;
                inputCount = Math.max(1, (int) Math.ceil(out.value() / (input.value() * (1.0 - margin))));
                // Guarantee inputCount >= 2 when same-value items are bartered so margin is strictly enforced
                if (inputCount == 1 && out.value() >= input.value() * 0.99) {
                    inputCount = 2;
                }
            }
            if (inputCount > 64 || outputCount > 64) continue;

            int used = getUsedTrades(maidId, cycle, input.id(), out.id());
            int remaining = Math.max(0, maxStock - used);
            offers.add(new BarterOffer(out.id(), inputCount, outputCount, remaining, maxStock));
        }
        return offers;
    }

    public static int getUsedTrades(UUID maidId, long cycle, ResourceLocation inId, ResourceLocation outId) {
        return USED_TRADES.getOrDefault(stockKey(maidId, cycle, inId, outId), 0);
    }

    public static void recordTrade(UUID maidId, long cycle, ResourceLocation inId, ResourceLocation outId) {
        if (USED_TRADES.size() > 4096) {
            USED_TRADES.clear();
        }
        USED_TRADES.merge(stockKey(maidId, cycle, inId, outId), 1, Integer::sum);
    }

    private static String stockKey(UUID maidId, long cycle, ResourceLocation inId, ResourceLocation outId) {
        return maidId + ":" + cycle + ":" + inId + "->" + outId;
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        built = false;
        BY_CATEGORY.clear();
        BY_ITEM.clear();
        USED_TRADES.clear();
    }

    private MerchantBarterCatalog() {}
}
