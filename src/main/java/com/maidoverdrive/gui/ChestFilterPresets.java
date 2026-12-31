package com.maidoverdrive.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/**
 * Dynamic, mod-aware preset filter categories for the Chest Filter menu's vertical colorful
 * index tabs. Automatically scans all registered vanilla and modded items/blocks using Forge
 * and vanilla tags, live recipe inspection (smoking/campfire/smelting), furnace burn times,
 * item/block class hierarchies, and word-token registry path heuristics, with strict cross-category
 * guards so gear, spawn eggs, food, and blocks stay in their intended categories.
 */
public final class ChestFilterPresets {

    public record PresetTab(
            String id,
            String nameKey,
            int color,
            ItemStack icon,
            List<String> itemIds
    ) {}

    private static final Map<String, TagKey<Item>> FORGE_TAG_CACHE = new HashMap<>();
    private static final Map<String, TagKey<Item>> MC_TAG_CACHE = new HashMap<>();

    // Forge item tags (vanilla + modded)
    private static final TagKey<Item> TAG_FORGE_PLATES = forgeTag("plates");
    private static final TagKey<Item> TAG_FORGE_GEARS = forgeTag("gears");
    private static final TagKey<Item> TAG_FORGE_WIRES = forgeTag("wires");
    private static final TagKey<Item> TAG_FORGE_ALLOYS = forgeTag("alloys");
    private static final TagKey<Item> TAG_FORGE_SHEETS = forgeTag("sheets");
    private static final TagKey<Item> TAG_FORGE_RAW_MATERIALS = forgeTag("raw_materials");
    private static final TagKey<Item> TAG_FORGE_LOGS = forgeTag("logs");
    private static final TagKey<Item> TAG_FORGE_PLANKS = forgeTag("planks");
    private static final TagKey<Item> TAG_FORGE_DIRT = forgeTag("dirt");
    private static final TagKey<Item> TAG_FORGE_SAPLINGS = forgeTag("saplings");
    private static final TagKey<Item> TAG_FORGE_WORKBENCHES = forgeTag("workbenches");
    private static final TagKey<Item> TAG_FORGE_RAW_FISHES = forgeTag("raw_fishes");
    private static final TagKey<Item> TAG_FORGE_RAW_MEATS = forgeTag("raw_meats");
    private static final TagKey<Item> TAG_FORGE_MILK = forgeTag("milk");
    private static final TagKey<Item> TAG_FORGE_DOUGH = forgeTag("dough");
    private static final TagKey<Item> TAG_FORGE_FLOUR = forgeTag("flour");
    private static final TagKey<Item> TAG_FORGE_SALT = forgeTag("salt");
    private static final TagKey<Item> TAG_FORGE_VEGETABLES = forgeTag("vegetables");
    private static final TagKey<Item> TAG_FORGE_FRUITS = forgeTag("fruits");
    private static final TagKey<Item> TAG_FORGE_GRAIN = forgeTag("grain");
    private static final TagKey<Item> TAG_FORGE_BERRIES = forgeTag("berries");
    private static final TagKey<Item> TAG_FORGE_FOODS = forgeTag("foods");
    private static final TagKey<Item> TAG_FORGE_COAL_COKE = forgeTag("coal_coke");
    private static final TagKey<Item> TAG_FORGE_FUELS = forgeTag("fuels");
    private static final TagKey<Item> TAG_FORGE_STAINED_GLASS = forgeTag("stained_glass");

    private static final Set<String> RAW_ORE_METAL_TOKENS = Set.of(
            "iron", "gold", "copper", "tin", "silver", "lead", "zinc", "nickel", "osmium",
            "uranium", "aluminum", "aluminium", "platinum", "cobalt", "tungsten", "titanium",
            "mithril", "mythril", "orichalcum", "adamantite", "chromium", "iridium", "bismuth",
            "antimony", "steel", "bronze", "brass", "electrum", "invar", "constantan",
            "signalum", "lumium", "enderium", "netherite", "allthemodium", "vibranium", "unobtainium",
            "ore", "metal"
    );

    private static final Set<String> NON_RESOURCE_STORAGE_BLOCKS = Set.of(
            "hay_block", "dried_kelp_block", "bone_block", "slime_block", "honey_block",
            "coal_block", "charcoal_block", "bamboo_block", "melon", "nether_wart_block",
            "warped_wart_block", "moss_block", "snow_block"
    );

    private static final Set<String> RAW_COOKING_INGREDIENT_PATHS = Set.of(
            "egg", "sugar", "wheat", "cocoa_beans", "milk_bucket", "honeycomb", "honey_bottle",
            "brown_mushroom", "red_mushroom", "pumpkin", "melon_slice", "apple", "carrot",
            "potato", "beetroot", "kelp", "sweet_berries", "glow_berries", "chorus_fruit",
            "beef", "porkchop", "mutton", "chicken", "rabbit", "cod", "salmon", "tropical_fish",
            "pufferfish", "bowl", "dough", "flour", "salt", "butter", "cheese", "yeast",
            "raw_bacon", "raw_sausage", "minced_beef", "chicken_cuts", "mutton_chops", "cod_slice",
            "salmon_slice", "tomato", "onion", "cabbage", "rice", "corn", "garlic", "pepper"
    );

    private static final Set<String> HOSTILE_DROP_IDS = Set.of(
            "minecraft:rotten_flesh", "minecraft:bone", "minecraft:string", "minecraft:spider_eye",
            "minecraft:fermented_spider_eye", "minecraft:gunpowder", "minecraft:ender_pearl",
            "minecraft:blaze_rod", "minecraft:blaze_powder", "minecraft:ghast_tear",
            "minecraft:magma_cream", "minecraft:slime_ball", "minecraft:phantom_membrane",
            "minecraft:shulker_shell", "minecraft:wither_skeleton_skull", "minecraft:nether_star",
            "minecraft:prismarine_shard", "minecraft:prismarine_crystals",
            "minecraft:arrow", "minecraft:spectral_arrow",
            "minecraft:sculk_catalyst", "minecraft:echo_shard", "minecraft:totem_of_undying",
            "minecraft:wither_rose", "minecraft:dragon_breath",
            "minecraft:skeleton_skull", "minecraft:zombie_head", "minecraft:creeper_head",
            "minecraft:piglin_head", "minecraft:dragon_head", "minecraft:nautilus_shell"
    );

    private static final Set<String> BREWING_INGREDIENT_IDS = Set.of(
            "minecraft:nether_wart", "minecraft:blaze_powder", "minecraft:redstone",
            "minecraft:glowstone_dust", "minecraft:gunpowder", "minecraft:dragon_breath",
            "minecraft:fermented_spider_eye", "minecraft:spider_eye", "minecraft:sugar",
            "minecraft:glistering_melon_slice", "minecraft:golden_carrot", "minecraft:pufferfish",
            "minecraft:magma_cream", "minecraft:ghast_tear", "minecraft:rabbit_foot",
            "minecraft:phantom_membrane", "minecraft:glass_bottle",
            "minecraft:brewing_stand", "minecraft:cauldron"
    );

    private static final Set<String> PRECIOUS_RESOURCE_IDS = Set.of(
            "minecraft:netherite_scrap", "minecraft:amethyst_shard", "minecraft:amethyst_block",
            "minecraft:quartz", "minecraft:quartz_block", "minecraft:prismarine_shard",
            "minecraft:prismarine_crystals", "minecraft:echo_shard", "minecraft:heart_of_the_sea",
            "minecraft:nether_star", "minecraft:lapis_lazuli", "minecraft:lapis_block",
            "minecraft:redstone", "minecraft:redstone_block", "minecraft:glowstone_dust",
            "minecraft:glowstone", "minecraft:flint", "minecraft:clay_ball", "minecraft:brick",
            "minecraft:nether_brick", "minecraft:copper_ingot", "minecraft:iron_ingot",
            "minecraft:gold_ingot", "minecraft:netherite_ingot", "minecraft:diamond",
            "minecraft:emerald", "minecraft:coal", "minecraft:charcoal",
            "minecraft:iron_block", "minecraft:gold_block", "minecraft:diamond_block",
            "minecraft:emerald_block", "minecraft:netherite_block", "minecraft:copper_block"
    );

    private static final Set<String> NON_ROCK_STONE_BLOCKS = Set.of(
            "grindstone", "lodestone", "stonecutter", "glowstone", "redstone_block",
            "redstone_lamp", "redstone_ore", "deepslate_redstone_ore"
    );

    private static volatile List<PresetTab> cachedPresets = null;

    public static void clearCache() {
        cachedPresets = null;
    }

    public static List<PresetTab> getPresets() {
        List<PresetTab> cached = cachedPresets;
        if (cached != null) {
            return cached;
        }
        List<PresetTab> built = buildPresets();
        cachedPresets = built;
        return built;
    }

    private static TagKey<Item> forgeTag(String path) {
        return FORGE_TAG_CACHE.computeIfAbsent(path,
                k -> TagKey.create(Registries.ITEM, new ResourceLocation("forge", k)));
    }

    private static TagKey<Item> mcTag(String path) {
        return MC_TAG_CACHE.computeIfAbsent(path,
                k -> TagKey.create(Registries.ITEM, new ResourceLocation("minecraft", k)));
    }

    private static Set<String> splitTokens(String path) {
        String[] parts = path.split("_");
        if (parts.length == 1) {
            return Set.of(parts[0]);
        }
        Set<String> set = new HashSet<>(parts.length * 2);
        Collections.addAll(set, parts);
        return set;
    }

    private static boolean hasAnyToken(Set<String> tokens, String... candidates) {
        for (String c : candidates) {
            if (tokens.contains(c)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAnyToken(Set<String> tokens, Set<String> candidates) {
        for (String token : tokens) {
            if (candidates.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static List<PresetTab> buildPresets() {
        // Inspect live client recipes for cookable raw foods and cooked foods (vanilla + modded)
        Set<Item> cookableRawItems = new HashSet<>();
        Set<Item> cookedOutputItems = new HashSet<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            RecipeManager rm = mc.level.getRecipeManager();
            collectCookingRecipes(rm.getAllRecipesFor(RecipeType.SMOKING), mc, cookableRawItems, cookedOutputItems);
            collectCookingRecipes(rm.getAllRecipesFor(RecipeType.CAMPFIRE_COOKING), mc, cookableRawItems, cookedOutputItems);
            collectCookingRecipes(rm.getAllRecipesFor(RecipeType.SMELTING), mc, cookableRawItems, cookedOutputItems);
        }

        // Accumulate each category's matched item IDs
        Map<String, List<String>> buckets = new LinkedHashMap<>();
        String[] keys = {
                "resources", "ores", "fuel", "logs", "planks", "rocks",
                "dirt_sand", "blocks", "furniture", "redstone", "raw_food", "food",
                "produce", "drops", "flora", "saplings", "eggs",
                "gear", "potions", "books_magic", "dyes_colors", "nether_end"
        };
        for (String k : keys) {
            buckets.put(k, new ArrayList<>());
        }

        for (Map.Entry<ResourceKey<Item>, Item> entry : ForgeRegistries.ITEMS.getEntries()) {
            Item item = entry.getValue();
            if (item == Items.AIR) {
                continue;
            }
            ResourceLocation rl = entry.getKey().location();
            String id = rl.toString();
            String path = rl.getPath().toLowerCase(Locale.ROOT);
            Set<String> tokens = splitTokens(path);
            ItemStack stack = new ItemStack(item);
            Block block = (item instanceof BlockItem bi) ? bi.getBlock() : null;

            // Evaluate exclusive primary item classes up front so gear, spawn eggs, potions,
            // and books never bleed into unrelated categories (like Flora, Furniture, or Ores).
            boolean spawnEgg = isSpawnEgg(item, path);
            boolean gear = !spawnEgg && isGearOrTool(item, stack, block, path, tokens);
            boolean potion = !spawnEgg && !gear && isPotionItem(item);
            boolean ore = !spawnEgg && !gear && !potion && isOre(item, stack, block, path, tokens, cookableRawItems);
            boolean log = !spawnEgg && !gear && isLog(stack, block, path);
            boolean plank = !spawnEgg && !gear && isPlank(stack, path);
            boolean sapling = !spawnEgg && !gear && isSapling(stack, block, path);
            boolean flora = !spawnEgg && !gear && !sapling && isFlora(stack, block, path);
            boolean furniture = !spawnEgg && !gear && !potion && isFurniture(item, stack, block, path, tokens);
            boolean buildingBlock = !spawnEgg && !gear && !ore && !log && !sapling && !flora && !furniture
                    && isBuildingBlock(stack, block, path);
            boolean rock = !spawnEgg && !gear && !ore && !buildingBlock && !furniture
                    && isRock(stack, block, path);
            boolean dirtSand = !spawnEgg && !gear && !ore && !buildingBlock
                    && isDirtOrSand(stack, block, path);
            boolean redstone = !spawnEgg && !gear && !ore && isRedstone(item, stack, block, path, tokens);
            boolean dyeColor = !spawnEgg && !gear && !potion && isDyeOrColor(item, stack, block, path);
            boolean rawFood = !spawnEgg && !gear && !potion && !ore
                    && isRawFood(item, stack, block, path, tokens, cookableRawItems);
            boolean cookedFood = !spawnEgg && !gear && !potion && !ore
                    && isCookedFood(item, stack, path, tokens, cookableRawItems, cookedOutputItems);
            boolean produce = !spawnEgg && !gear && !potion && !furniture && !buildingBlock
                    && isProduce(item, stack, block, path);
            boolean resource = !spawnEgg && !gear && !potion && !ore
                    && isResource(item, stack, block, id, path, tokens);
            boolean fuel = !spawnEgg && !gear && !potion && !ore && !log && !plank && !sapling
                    && !flora && !buildingBlock && !furniture && !dyeColor && !rawFood && !cookedFood
                    && isFuel(item, stack, block, path, tokens);
            boolean drop = !spawnEgg && !gear && !potion && isHostileDrop(stack, block, id, path, tokens);
            boolean potionOrBrewing = !spawnEgg && !gear && (potion || isBrewingItem(id, path, tokens));
            boolean bookMagic = !spawnEgg && !gear && !potion && isBookOrMagic(item, stack, id, path);
            boolean netherEnd = !spawnEgg && !gear && !potion && isNetherOrEnd(id, path, tokens);

            if (resource) buckets.get("resources").add(id);
            if (ore) buckets.get("ores").add(id);
            if (fuel) buckets.get("fuel").add(id);
            if (log) buckets.get("logs").add(id);
            if (plank) buckets.get("planks").add(id);
            if (rock) buckets.get("rocks").add(id);
            if (dirtSand) buckets.get("dirt_sand").add(id);
            if (buildingBlock) buckets.get("blocks").add(id);
            if (furniture) buckets.get("furniture").add(id);
            if (redstone) buckets.get("redstone").add(id);
            if (rawFood) buckets.get("raw_food").add(id);
            if (cookedFood) buckets.get("food").add(id);
            if (produce) buckets.get("produce").add(id);
            if (drop) buckets.get("drops").add(id);
            if (flora) buckets.get("flora").add(id);
            if (sapling) buckets.get("saplings").add(id);
            if (spawnEgg) buckets.get("eggs").add(id);
            if (gear) buckets.get("gear").add(id);
            if (potionOrBrewing) buckets.get("potions").add(id);
            if (bookMagic) buckets.get("books_magic").add(id);
            if (dyeColor) buckets.get("dyes_colors").add(id);
            if (netherEnd) buckets.get("nether_end").add(id);
        }

        for (List<String> list : buckets.values()) {
            list.sort(String::compareTo);
        }

        List<PresetTab> tabs = List.of(
                tab("resources",   0xFFD4AF37, Items.DIAMOND,            buckets.get("resources")),
                tab("ores",        0xFF7B8FA1, Items.RAW_IRON,           buckets.get("ores")),
                tab("fuel",        0xFFE85D2A, Items.COAL,               buckets.get("fuel")),
                tab("logs",        0xFF8B5A2B, Items.OAK_LOG,            buckets.get("logs")),
                tab("planks",      0xFFD2A679, Items.OAK_PLANKS,         buckets.get("planks")),
                tab("rocks",       0xFF7A7F87, Items.COBBLESTONE,        buckets.get("rocks")),
                tab("dirt_sand",   0xFF9C7A4C, Items.GRASS_BLOCK,        buckets.get("dirt_sand")),
                tab("blocks",      0xFFB85D43, Items.BRICKS,             buckets.get("blocks")),
                tab("furniture",   0xFFA86F3E, Items.CRAFTING_TABLE,     buckets.get("furniture")),
                tab("redstone",    0xFFD92B2B, Items.REDSTONE,           buckets.get("redstone")),
                tab("raw_food",    0xFFE68A73, Items.BEEF,               buckets.get("raw_food")),
                tab("food",        0xFFE8A338, Items.COOKED_BEEF,        buckets.get("food")),
                tab("produce",     0xFF5CB85C, Items.WHEAT,              buckets.get("produce")),
                tab("drops",       0xFF8A4F9E, Items.ROTTEN_FLESH,       buckets.get("drops")),
                tab("flora",       0xFFE85BA5, Items.POPPY,              buckets.get("flora")),
                tab("saplings",    0xFF3E8E41, Items.OAK_SAPLING,        buckets.get("saplings")),
                tab("eggs",        0xFF32B8B0, Items.CREEPER_SPAWN_EGG,  buckets.get("eggs")),
                tab("gear",        0xFF4A90E2, Items.DIAMOND_PICKAXE,    buckets.get("gear")),
                tab("potions",     0xFFC850C0, Items.POTION,             buckets.get("potions")),
                tab("books_magic", 0xFF9B59B6, Items.ENCHANTED_BOOK,     buckets.get("books_magic")),
                tab("dyes_colors", 0xFFFF6F61, Items.RED_DYE,            buckets.get("dyes_colors")),
                tab("nether_end",  0xFF6B2D5C, Items.ENDER_PEARL,        buckets.get("nether_end"))
        );
        return List.copyOf(tabs);
    }

    private static PresetTab tab(String id, int color, Item iconItem, List<String> items) {
        return new PresetTab(
                id,
                "gui.maidoverdrive.preset." + id,
                color,
                new ItemStack(iconItem),
                List.copyOf(items)
        );
    }

    private static <T extends AbstractCookingRecipe> void collectCookingRecipes(
            List<T> recipes, Minecraft mc, Set<Item> rawInputs, Set<Item> cookedOutputs) {
        if (mc.level == null) return;
        for (T recipe : recipes) {
            ItemStack out = recipe.getResultItem(mc.level.registryAccess());
            if (out.isEmpty() || !out.getItem().isEdible()) {
                continue;
            }
            cookedOutputs.add(out.getItem());
            for (Ingredient ing : recipe.getIngredients()) {
                for (ItemStack inStack : ing.getItems()) {
                    if (!inStack.isEmpty()) {
                        rawInputs.add(inStack.getItem());
                    }
                }
            }
        }
    }

    // ==================== Category Matchers (Vanilla + Modded) ====================

    private static boolean isSpawnEgg(Item item, String path) {
        return item instanceof SpawnEggItem || path.endsWith("_spawn_egg");
    }

    private static boolean isPotionItem(Item item) {
        return item instanceof PotionItem || item instanceof TippedArrowItem;
    }

    private static boolean isGearOrTool(Item item, ItemStack stack, Block block, String path, Set<String> tokens) {
        if (item instanceof ArmorItem
                || item instanceof TieredItem
                || item instanceof BowItem
                || item instanceof CrossbowItem
                || item instanceof ShieldItem
                || item instanceof TridentItem
                || item instanceof ShearsItem
                || item instanceof FishingRodItem
                || item instanceof FlintAndSteelItem
                || item instanceof ElytraItem
                || item instanceof HorseArmorItem
                || item instanceof SpyglassItem
                || item instanceof BrushItem) {
            return true;
        }
        // Wearable non-block equipment (e.g., modded crowns, hats, accessories implementing Equipable)
        if (block == null && item instanceof Equipable) {
            return true;
        }
        if (block == null && (stack.is(forgeTag("tools"))
                || stack.is(forgeTag("armors"))
                || stack.is(forgeTag("shears"))
                || stack.is(mcTag("swords"))
                || stack.is(mcTag("axes"))
                || stack.is(mcTag("pickaxes"))
                || stack.is(mcTag("shovels"))
                || stack.is(mcTag("hoes")))) {
            return true;
        }
        if (block != null) {
            return false;
        }
        return path.endsWith("_sword") || path.endsWith("_pickaxe") || path.endsWith("_axe")
                || path.endsWith("_shovel") || path.endsWith("_hoe")
                || path.endsWith("_helmet") || path.endsWith("_chestplate")
                || path.endsWith("_leggings") || path.endsWith("_boots")
                || path.endsWith("_armor") || path.endsWith("_cuirass") || path.endsWith("_greaves")
                || path.endsWith("_pauldrons") || path.endsWith("_gauntlet") || path.endsWith("_gauntlets")
                || path.endsWith("_bow") || path.endsWith("_crossbow") || path.endsWith("_shield")
                || path.endsWith("_spear") || path.endsWith("_dagger") || path.endsWith("_katana")
                || path.endsWith("_halberd") || path.endsWith("_scythe") || path.endsWith("_greatsword")
                || path.endsWith("_mace") || path.endsWith("_warhammer") || path.endsWith("_rapier")
                || path.endsWith("_crown") || path.endsWith("_hat") || path.endsWith("_mask")
                || tokens.contains("chestplate") || tokens.contains("leggings");
    }

    private static boolean isResource(Item item, ItemStack stack, Block block, String id, String path, Set<String> tokens) {
        if (PRECIOUS_RESOURCE_IDS.contains(id)) return true;
        if (stack.is(forgeTag("ingots"))
                || stack.is(forgeTag("gems"))
                || stack.is(forgeTag("nuggets"))
                || stack.is(forgeTag("dusts"))
                || stack.is(forgeTag("nether_stars"))
                || stack.is(TAG_FORGE_PLATES)
                || stack.is(TAG_FORGE_GEARS)
                || stack.is(TAG_FORGE_WIRES)
                || stack.is(TAG_FORGE_ALLOYS)
                || stack.is(TAG_FORGE_SHEETS)) {
            return !tokens.contains("raw");
        }
        if (stack.is(forgeTag("storage_blocks"))) {
            return !tokens.contains("raw") && !NON_RESOURCE_STORAGE_BLOCKS.contains(path);
        }
        if (block != null) {
            return path.equals("ancient_debris");
        }
        return path.endsWith("_ingot")
                || path.endsWith("_nugget")
                || path.endsWith("_gem")
                || path.endsWith("_crystal")
                || path.endsWith("_shard")
                || path.endsWith("_dust")
                || path.endsWith("_plate")
                || path.endsWith("_sheet")
                || path.endsWith("_gear")
                || path.endsWith("_wire")
                || path.endsWith("_alloy");
    }

    private static boolean isOre(Item item, ItemStack stack, Block block, String path, Set<String> tokens,
                                 Set<Item> cookableRawItems) {
        if (item.isEdible() || cookableRawItems.contains(item)) {
            return false;
        }
        if (stack.is(forgeTag("ores")) || stack.is(TAG_FORGE_RAW_MATERIALS)) {
            return true;
        }
        if (stack.is(forgeTag("storage_blocks")) && tokens.contains("raw")) {
            return true;
        }
        if (path.endsWith("_ore") || tokens.contains("ore") || path.equals("ancient_debris")
                || path.startsWith("crushed_raw_")) {
            return true;
        }
        // Only treat raw_<name> as raw ore if it is a known metal/mineral or raw storage block
        if (path.startsWith("raw_") && (block != null || hasAnyToken(tokens, RAW_ORE_METAL_TOKENS))) {
            return true;
        }
        return false;
    }

    private static boolean isFuel(Item item, ItemStack stack, Block block, String path, Set<String> tokens) {
        if (stack.is(mcTag("coals")) || stack.is(TAG_FORGE_COAL_COKE) || stack.is(TAG_FORGE_FUELS)
                || stack.is(forgeTag("storage_blocks/coal")) || stack.is(forgeTag("storage_blocks/charcoal"))) {
            return true;
        }
        if (item == Items.COAL_BLOCK || item == Items.LAVA_BUCKET || item == Items.BLAZE_ROD
                || item == Items.DRIED_KELP_BLOCK) {
            return true;
        }
        if (hasAnyToken(tokens, "coal", "charcoal", "coke", "fuel", "peat", "briquette")) {
            return true;
        }
        // Detect modded dedicated fuels via Forge burn time while excluding boats & wooden misc items
        if (item instanceof BoatItem) {
            return false;
        }
        int burnTime = ForgeHooks.getBurnTime(stack, RecipeType.SMELTING);
        return burnTime >= 400;
    }

    private static boolean isLog(ItemStack stack, Block block, String path) {
        if (block == null) {
            return false;
        }
        if (stack.is(mcTag("logs")) || stack.is(TAG_FORGE_LOGS)) {
            return true;
        }
        if (block instanceof StairBlock || block instanceof SlabBlock || block instanceof FenceBlock
                || block instanceof FenceGateBlock || block instanceof DoorBlock || block instanceof TrapDoorBlock
                || block instanceof ButtonBlock || block instanceof BasePressurePlateBlock
                || block instanceof SaplingBlock || block instanceof LeavesBlock) {
            return false;
        }
        return path.endsWith("_log") || path.endsWith("_stem")
                || path.endsWith("_wood") || path.endsWith("_hyphae") || path.endsWith("_trunk");
    }

    private static boolean isPlank(ItemStack stack, String path) {
        if (path.equals("debug_stick")) {
            return false;
        }
        return stack.is(mcTag("planks"))
                || stack.is(TAG_FORGE_PLANKS)
                || stack.is(forgeTag("rods/wooden"))
                || path.endsWith("_planks")
                || path.equals("stick")
                || path.endsWith("_stick");
    }

    private static boolean isRock(ItemStack stack, Block block, String path) {
        if (block == null || NON_ROCK_STONE_BLOCKS.contains(path)) {
            return false;
        }
        if (block instanceof StairBlock || block instanceof SlabBlock || block instanceof WallBlock
                || block instanceof FenceBlock || block instanceof FenceGateBlock || block instanceof DoorBlock
                || block instanceof TrapDoorBlock || block instanceof ButtonBlock
                || block instanceof BasePressurePlateBlock) {
            return false;
        }
        if (path.endsWith("_bricks") || path.endsWith("_tiles") || path.endsWith("_pillar")
                || path.startsWith("polished_") || path.startsWith("chiseled_")
                || path.startsWith("cut_") || path.startsWith("cracked_")) {
            return false;
        }
        if (stack.is(forgeTag("stone"))
                || stack.is(forgeTag("cobblestone"))
                || stack.is(forgeTag("netherrack"))
                || stack.is(forgeTag("end_stones"))
                || stack.is(forgeTag("obsidian"))
                || stack.is(forgeTag("sandstone"))
                || stack.is(mcTag("stone_crafting_materials"))) {
            return true;
        }
        return path.equals("stone") || path.equals("cobblestone") || path.equals("mossy_cobblestone")
                || path.equals("deepslate") || path.equals("cobbled_deepslate")
                || path.equals("granite") || path.equals("diorite") || path.equals("andesite")
                || path.equals("tuff") || path.equals("calcite") || path.equals("dripstone_block")
                || path.equals("pointed_dripstone") || path.equals("basalt") || path.equals("smooth_basalt")
                || path.equals("blackstone") || path.equals("gilded_blackstone") || path.equals("netherrack")
                || path.equals("end_stone") || path.equals("magma_block") || path.equals("obsidian")
                || path.equals("crying_obsidian") || path.equals("terracotta")
                || path.endsWith("_stone") || path.endsWith("_cobblestone") || path.endsWith("_deepslate")
                || path.endsWith("_granite") || path.endsWith("_diorite") || path.endsWith("_andesite")
                || path.endsWith("_basalt") || path.endsWith("_blackstone") || path.endsWith("_sandstone")
                || path.endsWith("_limestone") || path.endsWith("_marble") || path.endsWith("_slate")
                || path.endsWith("_shale") || path.endsWith("_tuff") || path.endsWith("_netherrack")
                || path.endsWith("_gneiss") || path.endsWith("_gabbro") || path.endsWith("_rhyolite")
                || path.endsWith("_schist") || path.endsWith("_jasper") || path.endsWith("_travertine");
    }

    private static boolean isDirtOrSand(ItemStack stack, Block block, String path) {
        if (block == null || path.endsWith("sandstone")) {
            return false;
        }
        if (stack.is(mcTag("dirt"))
                || stack.is(mcTag("sand"))
                || stack.is(forgeTag("sand"))
                || stack.is(forgeTag("gravel"))
                || stack.is(TAG_FORGE_DIRT)) {
            return true;
        }
        return path.equals("dirt") || path.equals("coarse_dirt") || path.equals("rooted_dirt")
                || path.equals("grass_block") || path.equals("podzol") || path.equals("mycelium")
                || path.equals("dirt_path") || path.equals("farmland") || path.equals("mud")
                || path.equals("packed_mud") || path.equals("muddy_mangrove_roots")
                || path.equals("clay") || path.equals("gravel") || path.equals("suspicious_gravel")
                || path.equals("sand") || path.equals("red_sand") || path.equals("suspicious_sand")
                || path.equals("soul_sand") || path.equals("soul_soil")
                || path.equals("snow") || path.equals("snow_block") || path.equals("moss_block")
                || path.endsWith("_dirt") || path.endsWith("_sand") || path.endsWith("_soil")
                || path.endsWith("_gravel") || path.endsWith("_mud") || path.endsWith("_silt")
                || path.endsWith("_loam") || path.endsWith("_turf") || path.endsWith("_grass_block");
    }

    private static boolean isBuildingBlock(ItemStack stack, Block block, String path) {
        if (block == null) return false;
        if (stack.is(mcTag("stairs"))
                || stack.is(mcTag("slabs"))
                || stack.is(mcTag("walls"))
                || stack.is(mcTag("fences"))
                || stack.is(mcTag("fence_gates")) || stack.is(forgeTag("fence_gates"))
                || stack.is(mcTag("doors"))
                || stack.is(mcTag("trapdoors"))
                || stack.is(mcTag("stone_bricks"))
                || stack.is(forgeTag("glass"))
                || stack.is(forgeTag("glass_panes"))) {
            return true;
        }
        if (block instanceof StairBlock
                || block instanceof SlabBlock
                || block instanceof WallBlock
                || block instanceof FenceBlock
                || block instanceof FenceGateBlock
                || block instanceof DoorBlock
                || block instanceof TrapDoorBlock
                || block instanceof IronBarsBlock
                || block instanceof ChainBlock
                || block instanceof AbstractGlassBlock
                || block instanceof StainedGlassPaneBlock) {
            return true;
        }
        return path.endsWith("_bricks") || path.endsWith("_brick")
                || path.endsWith("_tiles") || path.endsWith("_pillar")
                || path.endsWith("_stairs") || path.endsWith("_slab")
                || path.endsWith("_wall") || path.endsWith("_fence")
                || path.endsWith("_fence_gate") || path.endsWith("_door")
                || path.endsWith("_trapdoor") || path.endsWith("_concrete")
                || path.endsWith("_concrete_powder") || path.endsWith("_glazed_terracotta")
                || path.startsWith("polished_") || path.startsWith("chiseled_")
                || path.startsWith("cut_") || path.startsWith("smooth_")
                || path.startsWith("cracked_") || path.startsWith("mossy_");
    }

    private static boolean isFurniture(Item item, ItemStack stack, Block block, String path, Set<String> tokens) {
        if (item instanceof BedItem || item instanceof SignItem || item instanceof HangingSignItem
                || item instanceof BannerItem || item instanceof ArmorStandItem
                || item instanceof ItemFrameItem || item instanceof HangingEntityItem) {
            return true;
        }
        if (block == null) {
            return false;
        }
        if (stack.is(forgeTag("chests"))
                || stack.is(forgeTag("barrels"))
                || stack.is(forgeTag("bookshelves"))
                || stack.is(TAG_FORGE_WORKBENCHES)
                || stack.is(mcTag("beds"))
                || stack.is(mcTag("signs"))
                || stack.is(mcTag("hanging_signs"))
                || stack.is(mcTag("banners"))
                || stack.is(mcTag("candles"))) {
            return true;
        }
        if (block instanceof CraftingTableBlock
                || block instanceof AbstractFurnaceBlock
                || block instanceof AnvilBlock
                || block instanceof ChestBlock
                || block instanceof EnderChestBlock
                || block instanceof BarrelBlock
                || block instanceof ShulkerBoxBlock
                || block instanceof CampfireBlock
                || block instanceof LanternBlock
                || block instanceof TorchBlock
                || block instanceof LadderBlock
                || block instanceof ScaffoldingBlock
                || block instanceof BrewingStandBlock
                || block instanceof EnchantmentTableBlock
                || block instanceof GrindstoneBlock
                || block instanceof StonecutterBlock
                || block instanceof CartographyTableBlock
                || block instanceof FletchingTableBlock
                || block instanceof LoomBlock
                || block instanceof SmithingTableBlock
                || block instanceof LecternBlock
                || block instanceof ComposterBlock
                || block instanceof AbstractCauldronBlock
                || block instanceof BellBlock
                || block instanceof BeaconBlock
                || block instanceof ConduitBlock
                || block instanceof JukeboxBlock
                || block instanceof NoteBlock
                || block instanceof FlowerPotBlock
                || block instanceof BedBlock
                || block instanceof BannerBlock
                || block instanceof CandleBlock) {
            return true;
        }
        return hasAnyToken(tokens,
                "table", "workbench", "chair", "stool", "bench", "cabinet", "drawer", "drawers",
                "shelf", "bookshelf", "crate", "barrel", "chest", "furnace", "anvil",
                "lantern", "lamp", "sofa", "couch", "desk", "counter", "torch", "bed")
                || path.equals("end_rod");
    }

    private static boolean isRedstone(Item item, ItemStack stack, Block block, String path, Set<String> tokens) {
        if (stack.is(forgeTag("dusts/redstone"))
                || stack.is(mcTag("rails"))
                || stack.is(mcTag("buttons"))) {
            return true;
        }
        if (item instanceof MinecartItem) {
            return true;
        }
        if (block != null) {
            if (block instanceof BaseRailBlock
                    || block instanceof ButtonBlock
                    || block instanceof BasePressurePlateBlock
                    || block instanceof DiodeBlock
                    || block instanceof PistonBaseBlock
                    || block instanceof DispenserBlock
                    || block instanceof HopperBlock
                    || block instanceof ObserverBlock
                    || block instanceof DaylightDetectorBlock
                    || block instanceof TargetBlock
                    || block instanceof SculkSensorBlock
                    || block instanceof RedstoneLampBlock
                    || block instanceof RedstoneTorchBlock
                    || block instanceof LeverBlock
                    || block instanceof TripWireHookBlock
                    || block instanceof TntBlock
                    || block instanceof NoteBlock) {
                return true;
            }
        }
        return hasAnyToken(tokens,
                "redstone", "piston", "hopper", "observer", "comparator", "repeater",
                "dispenser", "dropper", "tripwire")
                || (block != null && tokens.contains("sensor"))
                || path.endsWith("_pressure_plate")
                || path.equals("lever") || path.equals("target") || path.equals("tnt")
                || path.equals("slime_block") || path.equals("honey_block")
                || path.equals("daylight_detector") || path.equals("lightning_rod");
    }

    private static boolean isRawFood(Item item, ItemStack stack, Block block, String path, Set<String> tokens,
                                     Set<Item> cookableRawItems) {
        if (cookableRawItems.contains(item)) {
            return true;
        }
        if (stack.is(TAG_FORGE_RAW_FISHES)
                || stack.is(TAG_FORGE_RAW_MEATS)
                || stack.is(forgeTag("eggs"))
                || stack.is(TAG_FORGE_MILK)
                || stack.is(TAG_FORGE_DOUGH)
                || stack.is(TAG_FORGE_FLOUR)
                || stack.is(TAG_FORGE_SALT)
                || item instanceof MilkBucketItem) {
            return true;
        }
        if (RAW_COOKING_INGREDIENT_PATHS.contains(path)) {
            return true;
        }
        if (item.isEdible() && (tokens.contains("raw") || tokens.contains("uncooked"))) {
            return true;
        }
        return false;
    }

    private static boolean isCookedFood(Item item, ItemStack stack, String path, Set<String> tokens,
                                        Set<Item> cookableRawItems, Set<Item> cookedOutputItems) {
        if (cookedOutputItems.contains(item)) {
            return true;
        }
        if (!item.isEdible() && !stack.is(TAG_FORGE_FOODS) && item != Items.CAKE) {
            return false;
        }
        // Exclude raw cookable inputs & poisonous/mob drops from ready-to-eat cooked food
        if (cookableRawItems.contains(item) || tokens.contains("raw") || tokens.contains("uncooked")
                || item == Items.ROTTEN_FLESH || item == Items.SPIDER_EYE
                || item == Items.POISONOUS_POTATO || item == Items.PUFFERFISH) {
            return false;
        }
        return true;
    }

    private static boolean isProduce(Item item, ItemStack stack, Block block, String path) {
        if (stack.is(forgeTag("seeds"))
                || stack.is(forgeTag("crops"))
                || stack.is(TAG_FORGE_VEGETABLES)
                || stack.is(TAG_FORGE_FRUITS)
                || stack.is(TAG_FORGE_GRAIN)
                || stack.is(TAG_FORGE_BERRIES)
                || stack.is(forgeTag("mushrooms"))) {
            return true;
        }
        return path.endsWith("_seeds") || path.endsWith("_seed")
                || path.equals("wheat") || path.equals("hay_block") || path.equals("carrot")
                || path.equals("potato") || path.equals("poisonous_potato") || path.equals("beetroot")
                || path.equals("melon") || path.equals("melon_slice") || path.equals("pumpkin")
                || path.equals("carved_pumpkin") || path.equals("sugar_cane") || path.equals("bamboo")
                || path.equals("cactus") || path.equals("nether_wart") || path.equals("cocoa_beans")
                || path.equals("sweet_berries") || path.equals("glow_berries") || path.equals("apple")
                || path.equals("chorus_fruit") || path.equals("honeycomb") || path.equals("bone_meal")
                || path.equals("egg") || path.equals("kelp") || path.equals("brown_mushroom")
                || path.equals("red_mushroom") || path.equals("pitcher_pod");
    }

    private static boolean isHostileDrop(ItemStack stack, Block block, String id, String path, Set<String> tokens) {
        if (HOSTILE_DROP_IDS.contains(id)) {
            return true;
        }
        if (block instanceof AbstractSkullBlock) {
            return true;
        }
        if (block != null) {
            return false;
        }
        if (stack.is(forgeTag("bones"))
                || stack.is(forgeTag("string"))
                || stack.is(forgeTag("gunpowder"))
                || stack.is(forgeTag("ender_pearls"))
                || stack.is(forgeTag("slimeballs"))
                || stack.is(forgeTag("rods/blaze"))) {
            return true;
        }
        return path.contains("rotten_flesh") || path.contains("slime_ball") || path.contains("slimeball")
                || path.contains("ender_pearl") || path.contains("ghast_tear")
                || path.contains("phantom_membrane") || path.contains("shulker_shell")
                || path.contains("spider_eye") || path.endsWith("_skull")
                || hasAnyToken(tokens, "ectoplasm", "chitin", "fang", "claw");
    }

    private static boolean isFlora(ItemStack stack, Block block, String path) {
        // Flora is strictly plant/foliage blocks — never armor, tools, or non-block items
        if (block == null) {
            return false;
        }
        if (block instanceof SaplingBlock || block instanceof CropBlock || block instanceof StemBlock) {
            return false;
        }
        if (stack.is(mcTag("flowers"))
                || stack.is(mcTag("small_flowers"))
                || stack.is(mcTag("tall_flowers"))
                || stack.is(mcTag("leaves"))) {
            return true;
        }
        if (block instanceof FlowerBlock
                || block instanceof TallGrassBlock
                || block instanceof DoublePlantBlock
                || block instanceof VineBlock
                || block instanceof LeavesBlock
                || block instanceof CoralBlock
                || block instanceof BaseCoralPlantTypeBlock
                || block instanceof MushroomBlock
                || block instanceof FungusBlock
                || block instanceof RootsBlock
                || block instanceof NetherSproutsBlock
                || block instanceof SeagrassBlock
                || block instanceof KelpBlock
                || block instanceof WaterlilyBlock
                || block instanceof AzaleaBlock
                || block instanceof MossBlock
                || block instanceof BigDripleafBlock
                || block instanceof SmallDripleafBlock
                || block instanceof SporeBlossomBlock
                || block instanceof GlowLichenBlock
                || block instanceof HangingRootsBlock
                || block instanceof BushBlock) {
            return true;
        }
        return path.endsWith("_flower") || path.endsWith("_leaves") || path.endsWith("_vine")
                || path.endsWith("_vines") || path.endsWith("_fern") || path.endsWith("_coral")
                || path.endsWith("_coral_fan") || path.endsWith("_petals")
                || path.equals("grass") || path.equals("tall_grass") || path.equals("fern")
                || path.equals("large_fern") || path.equals("dead_bush") || path.equals("lily_pad");
    }

    private static boolean isSapling(ItemStack stack, Block block, String path) {
        if (block instanceof SaplingBlock) {
            return true;
        }
        if (block == null) {
            return false;
        }
        if (stack.is(mcTag("saplings")) || stack.is(TAG_FORGE_SAPLINGS)) {
            return true;
        }
        return path.endsWith("_sapling") || path.endsWith("_propagule");
    }

    private static boolean isBrewingItem(String id, String path, Set<String> tokens) {
        if (BREWING_INGREDIENT_IDS.contains(id)) {
            return true;
        }
        return hasAnyToken(tokens, "potion", "elixir", "brew");
    }

    private static boolean isBookOrMagic(Item item, ItemStack stack, String id, String path) {
        if (item instanceof EnchantedBookItem
                || item instanceof BookItem
                || item instanceof WritableBookItem
                || item instanceof WrittenBookItem
                || item instanceof KnowledgeBookItem
                || item instanceof ExperienceBottleItem
                || item instanceof RecordItem
                || item instanceof SmithingTemplateItem
                || item instanceof BannerPatternItem
                || item instanceof DiscFragmentItem
                || item instanceof InstrumentItem) {
            return true;
        }
        if (stack.is(mcTag("music_discs"))
                || stack.is(mcTag("trim_templates"))
                || stack.is(mcTag("decorated_pot_sherds"))) {
            return true;
        }
        return id.equals("minecraft:lapis_lazuli") || id.equals("minecraft:ender_eye")
                || id.equals("minecraft:end_crystal") || id.equals("minecraft:totem_of_undying")
                || id.equals("minecraft:enchanting_table") || id.equals("minecraft:name_tag")
                || id.equals("minecraft:paper")
                || path.endsWith("_book") || path.endsWith("_tome") || path.endsWith("_scroll")
                || path.endsWith("_rune") || path.endsWith("_sherd");
    }

    private static boolean isDyeOrColor(Item item, ItemStack stack, Block block, String path) {
        if (item instanceof DyeItem
                || stack.is(forgeTag("dyes"))
                || stack.is(mcTag("wool"))
                || stack.is(mcTag("wool_carpets"))
                || stack.is(mcTag("candles"))
                || stack.is(mcTag("banners"))
                || stack.is(mcTag("terracotta"))
                || stack.is(TAG_FORGE_STAINED_GLASS)) {
            return true;
        }
        if (block instanceof CarpetBlock || block instanceof StainedGlassBlock || block instanceof StainedGlassPaneBlock) {
            return true;
        }
        return path.endsWith("_dye") || path.endsWith("_wool") || path.endsWith("_carpet")
                || path.endsWith("_stained_glass") || path.endsWith("_stained_glass_pane")
                || path.endsWith("_concrete") || path.endsWith("_concrete_powder")
                || path.endsWith("_terracotta");
    }

    private static boolean isNetherOrEnd(String id, String path, Set<String> tokens) {
        return hasAnyToken(tokens,
                "nether", "netherrack", "netherite", "crimson", "warped", "soul",
                "basalt", "blackstone", "glowstone", "shroomlight", "quartz",
                "blaze", "ghast", "magma", "wither", "purpur", "chorus",
                "shulker", "ender", "dragon")
                || path.equals("ancient_debris") || path.equals("end_stone")
                || path.startsWith("end_stone_") || path.equals("end_rod")
                || path.equals("end_crystal") || path.equals("crying_obsidian")
                || path.equals("respawn_anchor") || path.equals("lodestone");
    }

    private ChestFilterPresets() {}
}
