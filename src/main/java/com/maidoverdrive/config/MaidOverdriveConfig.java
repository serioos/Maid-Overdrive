package com.maidoverdrive.config;

import net.minecraftforge.common.ForgeConfigSpec;

public final class MaidOverdriveConfig {
    public static final ForgeConfigSpec SPEC;

    // AI Optimization & Global Upgrades
    public static final ForgeConfigSpec.BooleanValue ENABLE_AI_OPTIMIZATION;
    public static final ForgeConfigSpec.BooleanValue AI_OPTIMIZE_OVERDRIVE_ONLY;
    public static final ForgeConfigSpec.DoubleValue AI_CHECK_RATE_MULTIPLIER;
    public static final ForgeConfigSpec.IntValue AI_ACTIVE_RECHECK_TICKS;
    public static final ForgeConfigSpec.BooleanValue ENABLE_AUTO_TOOL_SWAP;
    public static final ForgeConfigSpec.BooleanValue ENABLE_TOOL_RESTOCK_FROM_CHEST;
    public static final ForgeConfigSpec.IntValue TOOL_PROTECT_DURABILITY;
    public static final ForgeConfigSpec.BooleanValue ENABLE_AUTO_DEPOSIT;
    public static final ForgeConfigSpec.DoubleValue AUTO_DEPOSIT_THRESHOLD;
    public static final ForgeConfigSpec.BooleanValue ENABLE_MULTI_CHEST_OVERFLOW;
    public static final ForgeConfigSpec.BooleanValue ENABLE_LUMBERJACK_SAPLING_RESTOCK;
    public static final ForgeConfigSpec.BooleanValue ENABLE_DIRECT_DROP_CAPTURE;
    public static final ForgeConfigSpec.BooleanValue ENABLE_STUCK_RECOVERY;
    public static final ForgeConfigSpec.DoubleValue AUTO_ATTACK_RANGE;

    // Performance: Smart Sleep & LOD Throttling (Update 2.0)
    public static final ForgeConfigSpec.BooleanValue ENABLE_SMART_SLEEP;
    public static final ForgeConfigSpec.IntValue SMART_SLEEP_MAX_BACKOFF_MULTIPLIER;
    public static final ForgeConfigSpec.IntValue SMART_SLEEP_MAX_TICKS;
    public static final ForgeConfigSpec.IntValue LOD_COSMETIC_DISTANCE;

    // Social, Personalities & Living Household (Update 2.0)
    public static final ForgeConfigSpec.BooleanValue ENABLE_SOCIAL_SYSTEMS;
    public static final ForgeConfigSpec.IntValue TEA_PARTY_FREQUENCY;
    public static final ForgeConfigSpec.BooleanValue ENABLE_SPONTANEOUS_GOSSIP;
    public static final ForgeConfigSpec.BooleanValue ENABLE_DEATH_ROASTING;
    public static final ForgeConfigSpec.IntValue HIDDEN_CRAVING_FREQUENCY;
    public static final ForgeConfigSpec.BooleanValue ENABLE_PLAYFUL_SCOLDING;
    public static final ForgeConfigSpec.BooleanValue ENABLE_WEATHER_REACTIONS;
    public static final ForgeConfigSpec.DoubleValue SPEECH_READING_PACE;
    public static final ForgeConfigSpec.DoubleValue IMPACT_SHAKE_STRENGTH;
    public static final ForgeConfigSpec.IntValue GIFT_FREQUENCY;
    public static final ForgeConfigSpec.IntValue MAX_COOKED_FOOD_NUTRITION;
    public static final ForgeConfigSpec.IntValue DINNER_BELL_COOLDOWN_SECONDS;
    public static final ForgeConfigSpec.IntValue DINNER_BELL_BUFF_DURATION_SECONDS;

    // Task Limits
    public static final ForgeConfigSpec.IntValue MAX_TREE_LOGS;
    public static final ForgeConfigSpec.IntValue MAX_VEIN_BLOCKS;
    public static final ForgeConfigSpec.IntValue MAX_SHOVEL_CLUSTER;
    public static final ForgeConfigSpec.IntValue SEARCH_VERTICAL_RANGE;

    // Lighter (Torch Placer)
    public static final ForgeConfigSpec.IntValue LIGHTER_MIN_BLOCK_LIGHT;
    public static final ForgeConfigSpec.IntValue LIGHTER_TORCH_SPACING;
    public static final ForgeConfigSpec.IntValue LIGHTER_RESTOCK_COUNT;
    public static final ForgeConfigSpec.BooleanValue LIGHTER_FOLLOW_OWNER;

    // Strip-Miner (Quarry & 3x3 Tunnel)
    public static final ForgeConfigSpec.IntValue STRIP_MINER_MAX_LENGTH;
    public static final ForgeConfigSpec.BooleanValue STRIP_MINER_DEFAULT_BRIDGE;
    public static final ForgeConfigSpec.BooleanValue STRIP_MINER_PLUG_FLUIDS;
    public static final ForgeConfigSpec.IntValue STRIP_MINER_BLOCKS_PER_CYCLE;

    // Rancher (Breeder / Shearer / Milker / Butcher)
    public static final ForgeConfigSpec.IntValue RANCHER_DEFAULT_MOB_CAP;
    public static final ForgeConfigSpec.IntValue RANCHER_DEFAULT_KEEP_COUNT;
    public static final ForgeConfigSpec.BooleanValue RANCHER_DEFAULT_BUTCHER_MODE;
    public static final ForgeConfigSpec.BooleanValue RANCHER_SHEAR_SHEEP;
    public static final ForgeConfigSpec.BooleanValue RANCHER_MILK_COWS;
    public static final ForgeConfigSpec.BooleanValue RANCHER_COLLECT_DROPS;

    // Sorter (Logistics Porter)
    public static final ForgeConfigSpec.IntValue SORTER_MAX_OUTPUT_CHESTS;
    public static final ForgeConfigSpec.IntValue SORTER_STACKS_PER_TRIP;
    public static final ForgeConfigSpec.IntValue SORTER_SCAN_INTERVAL_TICKS;

    // Crafter (Auto-Crafter)
    public static final ForgeConfigSpec.IntValue CRAFTER_MAX_RECIPES;
    public static final ForgeConfigSpec.IntValue CRAFTER_CRAFTS_PER_CYCLE;
    public static final ForgeConfigSpec.IntValue CRAFTER_SCAN_INTERVAL_TICKS;

    // Trader (Villager Trader)
    public static final ForgeConfigSpec.IntValue TRADER_MAX_TRADES_PER_CYCLE;
    public static final ForgeConfigSpec.IntValue TRADER_SCAN_INTERVAL_TICKS;

    // Cleaner (Update 2.0)
    public static final ForgeConfigSpec.IntValue CLEANER_MAX_DUST_PER_MAID;
    public static final ForgeConfigSpec.IntValue CLEANER_DUST_SPAWN_INTERVAL;
    public static final ForgeConfigSpec.BooleanValue INCINERATOR_PROTECT_VALUABLE_ITEMS;
    public static final ForgeConfigSpec.IntValue INCINERATOR_UNDO_SECONDS;

    // Merchant / Barterer (Update 2.0)
    public static final ForgeConfigSpec.DoubleValue MERCHANT_BARTER_MARGIN;
    public static final ForgeConfigSpec.IntValue MERCHANT_REFRESH_INTERVAL_TICKS;
    public static final ForgeConfigSpec.IntValue MERCHANT_MAX_DAILY_TRADES_PER_OFFER;

    // Steward & Relay Logistics (Update 2.0)
    public static final ForgeConfigSpec.IntValue STEWARD_MAX_REPAIR_QUEUE;
    public static final ForgeConfigSpec.BooleanValue ENABLE_MAID_RELAY_HANDOFFS;

    // Optional Cross-Mod Compatibility (Update 2.0)
    public static final ForgeConfigSpec.BooleanValue ENABLE_THE_OBSESSED_COMPAT;
    public static final ForgeConfigSpec.DoubleValue OBSESSED_COMPAT_MOOD_GAIN_CAP;

    // Polish & Immersion
    public static final ForgeConfigSpec.BooleanValue ENABLE_STATUS_BUBBLES;
    public static final ForgeConfigSpec.BooleanValue ENABLE_STATUS_ACTIONBAR_HINTS;
    public static final ForgeConfigSpec.IntValue STATUS_HINT_COOLDOWN_SECONDS;
    public static final ForgeConfigSpec.BooleanValue ENABLE_WAND_HIGHLIGHTING;
    public static final ForgeConfigSpec.IntValue WAND_HIGHLIGHT_RANGE;
    public static final ForgeConfigSpec.BooleanValue COPY_CONFIG_INCLUDES_CHEST;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.push("ai_optimization");
        ENABLE_AI_OPTIMIZATION = b
                .comment("Master toggle for Maid Overdrive AI check-rate and reactivity speedups.")
                .define("enableAiOptimization", true);
        AI_OPTIMIZE_OVERDRIVE_ONLY = b
                .comment("When true, apply AI check-rate multiplier only to Maid Overdrive tasks rather than all vanilla TLM tasks.")
                .define("aiOptimizeOverdriveOnly", false);
        AI_CHECK_RATE_MULTIPLIER = b
                .comment("Multiplier applied to MaidCheckRateTask cooldowns (lower = faster reaction, 1.0 = vanilla TLM).")
                .defineInRange("aiCheckRateMultiplier", 0.35D, 0.1D, 1.0D);
        AI_ACTIVE_RECHECK_TICKS = b
                .comment("Ticks before re-scanning after a maid successfully finds a work target.")
                .defineInRange("aiActiveRecheckTicks", 4, 2, 40);
        ENABLE_AUTO_TOOL_SWAP = b
                .comment("Automatically equip the best matching tool from the maid's inventory/backpack and protect low-durability tools.")
                .define("enableAutoToolSwap", true);
        ENABLE_TOOL_RESTOCK_FROM_CHEST = b
                .comment("When a maid has no usable tool left in inventory, automatically walk to her linked chest and swap in a fresh replacement tool.")
                .define("enableToolRestockFromChest", true);
        TOOL_PROTECT_DURABILITY = b
                .comment("Stop using a tool when remaining durability reaches this value (0 = allow tools to break).")
                .defineInRange("toolProtectDurability", 5, 0, 100);
        ENABLE_AUTO_DEPOSIT = b
                .comment("Automatically deposit gathered items to a linked or nearby chest when maid inventory is nearly full.")
                .define("enableAutoDeposit", true);
        AUTO_DEPOSIT_THRESHOLD = b
                .comment("Inventory fullness fraction (0.5 - 1.0) that triggers automatic chest deposit.")
                .defineInRange("autoDepositThreshold", 0.85D, 0.5D, 1.0D);
        ENABLE_MULTI_CHEST_OVERFLOW = b
                .comment("Allow maids to spill overflow items into a secondary linked overflow chest or adjacent chests touching their primary chest.")
                .define("enableMultiChestOverflow", true);
        ENABLE_LUMBERJACK_SAPLING_RESTOCK = b
                .comment("Allow Lumberjack maids to restock saplings from their linked chest when they run out.")
                .define("enableLumberjackSaplingRestock", true);
        ENABLE_DIRECT_DROP_CAPTURE = b
                .comment("Directly transfer items dropped from maid actions (kills, shearing, mining, etc.) into the maid's inventory instead of spawning ground entities.")
                .define("enableDirectDropCapture", true);
        ENABLE_STUCK_RECOVERY = b
                .comment("Automatically detect and recover maids stuck on ledges or unreachable targets.")
                .define("enableStuckRecovery", true);
        AUTO_ATTACK_RANGE = b
                .comment("Detection radius (blocks) for maids with the Auto-Attack config toggle enabled to engage approaching hostiles.")
                .defineInRange("autoAttackRange", 10.0D, 4.0D, 24.0D);
        b.pop();

        b.push("performance");
        ENABLE_SMART_SLEEP = b
                .comment("Progressively scale idle maid scan intervals (2x -> 4x -> 8x) after consecutive empty scans to save server TPS.")
                .define("enableSmartSleep", true);
        SMART_SLEEP_MAX_BACKOFF_MULTIPLIER = b
                .comment("Maximum backoff multiplier applied to idle maids in Smart Sleep.")
                .defineInRange("smartSleepMaxBackoffMultiplier", 8, 2, 16);
        SMART_SLEEP_MAX_TICKS = b
                .comment("Hard cap in ticks for Smart Sleep scan intervals.")
                .defineInRange("smartSleepMaxTicks", 160, 40, 400);
        LOD_COSMETIC_DISTANCE = b
                .comment("Pause purely cosmetic/social AI (gossip, tea parties, dust spawning, scrubbing, laundry) when no player is within this distance (blocks).")
                .defineInRange("lodCosmeticDistance", 56, 16, 128);
        b.pop();

        b.push("social");
        ENABLE_SOCIAL_SYSTEMS = b
                .comment("Master toggle for Update 2.0 living household social systems (personalities, gossip, tea parties, cravings, gifts, weather reactions).")
                .define("enableSocialSystems", true);
        TEA_PARTY_FREQUENCY = b
                .comment("Cooldown in ticks between spontaneous tea breaks per maid (12000 = 10 minutes).")
                .defineInRange("teaPartyFrequency", 12000, 600, 72000);
        ENABLE_SPONTANEOUS_GOSSIP = b
                .comment("Allow nearby idle maids to spontaneously chat and gossip using TLM speech bubbles.")
                .define("enableSpontaneousGossip", true);
        ENABLE_DEATH_ROASTING = b
                .comment("Allow maids to playfully roast their master's embarrassing deaths during gossip.")
                .define("enableDeathRoasting", true);
        HIDDEN_CRAVING_FREQUENCY = b
                .comment("Average ticks between hidden craving hints dropped during gossip/tea parties.")
                .defineInRange("hiddenCravingFrequency", 4800, 600, 48000);
        ENABLE_PLAYFUL_SCOLDING = b
                .comment("Allow Cleaner maids to scold and playfully chase their master (0 damage) for littering in their Home radius.")
                .define("enablePlayfulScolding", true);
        ENABLE_WEATHER_REACTIONS = b
                .comment("Allow maids to react to storms/rain based on their personality.")
                .define("enableWeatherReactions", true);
        SPEECH_READING_PACE = b
                .comment("Multiplier on how long speech bubbles and pauses last. Raise it if you want more time to read.")
                .defineInRange("speechReadingPace", 1.0, 0.5, 3.0);
        IMPACT_SHAKE_STRENGTH = b
                .comment("Camera tilt when a Cleaner whacks you (0 disables). Also follows vanilla's Damage Tilt slider.")
                .defineInRange("impactShakeStrength", 1.0, 0.0, 2.0);
        GIFT_FREQUENCY = b
                .comment("Average ticks between high-favorability surprise gifts or food cooking offers from maids.")
                .defineInRange("giftFrequency", 9600, 1200, 72000);
        MAX_COOKED_FOOD_NUTRITION = b
                .comment("Maximum nutrition value of food items requestable via 'Let the Maid Cook Something!' menu.")
                .defineInRange("maxCookedFoodNutrition", 10, 2, 20);
        DINNER_BELL_COOLDOWN_SECONDS = b
                .comment("Cooldown in seconds between Dinner Bell morale buffs per maid.")
                .defineInRange("dinnerBellCooldownSeconds", 300, 30, 3600);
        DINNER_BELL_BUFF_DURATION_SECONDS = b
                .comment("Duration in seconds of the Well-Fed / High Morale buff from a Dinner Bell gathering.")
                .defineInRange("dinnerBellBuffDurationSeconds", 180, 30, 900);
        b.pop();

        b.push("task_limits");
        MAX_TREE_LOGS = b
                .comment("Maximum number of logs a Lumberjack maid can fell in one tree.")
                .defineInRange("maxTreeLogs", 128, 8, 512);
        MAX_VEIN_BLOCKS = b
                .comment("Maximum number of connected blocks a Vein Miner maid can break in one vein.")
                .defineInRange("maxVeinBlocks", 32, 1, 128);
        MAX_SHOVEL_CLUSTER = b
                .comment("Maximum number of connected blocks an Excavator maid clears per swing when Vein/Cluster mode is ON.")
                .defineInRange("maxShovelCluster", 8, 1, 64);
        SEARCH_VERTICAL_RANGE = b
                .comment("Vertical search radius (blocks up and down) for Lumberjack, Miner, and Shoveler tasks.")
                .defineInRange("searchVerticalRange", 6, 2, 16);
        b.pop();

        b.push("lighter");
        LIGHTER_MIN_BLOCK_LIGHT = b
                .comment("Place a torch whenever block light drops strictly below this level (default 1 = places at block light 0).")
                .defineInRange("lighterMinBlockLight", 1, 1, 14);
        LIGHTER_TORCH_SPACING = b
                .comment("Minimum horizontal spacing (blocks) between torches placed by a Lighter maid.")
                .defineInRange("lighterTorchSpacing", 6, 2, 16);
        LIGHTER_RESTOCK_COUNT = b
                .comment("Number of torches a Lighter maid pulls from her linked chest when restocking.")
                .defineInRange("lighterRestockCount", 32, 4, 64);
        LIGHTER_FOLLOW_OWNER = b
                .comment("Allow Lighter maids to light dark spots around their owner when not in Home Mode.")
                .define("lighterFollowOwner", true);
        b.pop();

        b.push("strip_miner");
        STRIP_MINER_MAX_LENGTH = b
                .comment("Maximum length (in blocks) of a 3x3 strip-mine tunnel when no quarry corners are linked.")
                .defineInRange("stripMinerMaxLength", 64, 8, 512);
        STRIP_MINER_DEFAULT_BRIDGE = b
                .comment("Default setting for whether Strip-Miner maids bridge over lava/caves under their tunnel floor.")
                .define("stripMinerDefaultBridge", true);
        STRIP_MINER_PLUG_FLUIDS = b
                .comment("Allow Strip-Miner maids to plug lava/water pockets adjacent to the 3x3 tunnel walls.")
                .define("stripMinerPlugFluids", true);
        STRIP_MINER_BLOCKS_PER_CYCLE = b
                .comment("Maximum number of blocks a Strip-Miner maid breaks per work action.")
                .defineInRange("stripMinerBlocksPerCycle", 3, 1, 9);
        b.pop();

        b.push("rancher");
        RANCHER_DEFAULT_MOB_CAP = b
                .comment("Default per-species animal cap within a Rancher maid's Home Radius.")
                .defineInRange("rancherDefaultMobCap", 12, 4, 64);
        RANCHER_DEFAULT_KEEP_COUNT = b
                .comment("Default minimum number of adult animals of each species a Butcher-mode Rancher leaves alive.")
                .defineInRange("rancherDefaultKeepCount", 4, 2, 32);
        RANCHER_DEFAULT_BUTCHER_MODE = b
                .comment("Default toggle for whether Rancher maids butcher excess animals above the mob cap.")
                .define("rancherDefaultButcherMode", false);
        RANCHER_SHEAR_SHEEP = b
                .comment("Allow Rancher maids to shear wool from sheep directly into their inventory.")
                .define("rancherShearSheep", true);
        RANCHER_MILK_COWS = b
                .comment("Allow Rancher maids to milk cows/mooshrooms into buckets from their inventory or linked chest.")
                .define("rancherMilkCows", true);
        RANCHER_COLLECT_DROPS = b
                .comment("Allow Rancher maids to directly collect eggs and feathers within their Home Radius.")
                .define("rancherCollectDrops", true);
        b.pop();

        b.push("sorter");
        SORTER_MAX_OUTPUT_CHESTS = b
                .comment("Maximum number of output chests a single Sorter maid can be linked to.")
                .defineInRange("sorterMaxOutputChests", 16, 1, 32);
        SORTER_STACKS_PER_TRIP = b
                .comment("Maximum number of item stacks a Sorter maid carries per delivery trip.")
                .defineInRange("sorterStacksPerTrip", 6, 1, 27);
        SORTER_SCAN_INTERVAL_TICKS = b
                .comment("Ticks between Sorter maid chest scans.")
                .defineInRange("sorterScanIntervalTicks", 16, 4, 100);
        b.pop();

        b.push("crafter");
        CRAFTER_MAX_RECIPES = b
                .comment("Maximum number of configured crafting recipes per Crafter maid.")
                .defineInRange("crafterMaxRecipes", 3, 1, 6);
        CRAFTER_CRAFTS_PER_CYCLE = b
                .comment("Maximum number of recipe crafts performed per work cycle at the chest.")
                .defineInRange("crafterCraftsPerCycle", 16, 1, 64);
        CRAFTER_SCAN_INTERVAL_TICKS = b
                .comment("Ticks between Crafter maid recipe checks.")
                .defineInRange("crafterScanIntervalTicks", 20, 4, 100);
        b.pop();

        b.push("trader");
        TRADER_MAX_TRADES_PER_CYCLE = b
                .comment("Maximum number of trades a Trader maid performs per visit to a villager.")
                .defineInRange("traderMaxTradesPerCycle", 12, 1, 64);
        TRADER_SCAN_INTERVAL_TICKS = b
                .comment("Ticks between Trader maid villager/chest checks.")
                .defineInRange("traderScanIntervalTicks", 20, 4, 100);
        b.pop();

        b.push("cleaner");
        CLEANER_MAX_DUST_PER_MAID = b
                .comment("Hard cap on cosmetic dust piles per Cleaner maid's home area.")
                .defineInRange("cleanerMaxDustPerMaid", 6, 0, 12);
        CLEANER_DUST_SPAWN_INTERVAL = b
                .comment("Ticks between cosmetic dust spawn checks per Cleaner maid.")
                .defineInRange("cleanerDustSpawnInterval", 600, 100, 6000);
        INCINERATOR_PROTECT_VALUABLE_ITEMS = b
                .comment("Prevent Incinerators from destroying enchanted gear, shulker boxes, or rare/epic items.")
                .define("incineratorProtectValuableItems", true);
        INCINERATOR_UNDO_SECONDS = b
                .comment("Seconds before items queued in an Incinerator are permanently destroyed (allows undo retrieval).")
                .defineInRange("incineratorUndoSeconds", 10, 0, 60);
        b.pop();

        b.push("merchant");
        MERCHANT_BARTER_MARGIN = b
                .comment("Small barter margin/tax (e.g. 0.15 = 15% value fee) to prevent infinite barter value loops.")
                .defineInRange("merchantBarterMargin", 0.15D, 0.05D, 0.50D);
        MERCHANT_REFRESH_INTERVAL_TICKS = b
                .comment("Ticks before a Merchant maid refreshes her barter stock caps (24000 = 1 Minecraft day).")
                .defineInRange("merchantRefreshIntervalTicks", 24000, 1200, 144000);
        MERCHANT_MAX_DAILY_TRADES_PER_OFFER = b
                .comment("Maximum number of times a single barter offer can be used per refresh cycle.")
                .defineInRange("merchantMaxDailyTradesPerOffer", 16, 1, 64);
        b.pop();

        b.push("steward");
        STEWARD_MAX_REPAIR_QUEUE = b
                .comment("Maximum number of explosion-damaged blocks a Steward maid queues for repair at once.")
                .defineInRange("stewardMaxRepairQueue", 128, 16, 512);
        ENABLE_MAID_RELAY_HANDOFFS = b
                .comment("Allow Relay-enabled Stewards/maids to intercept full gathering maids and haul their loot to Sorter input chests.")
                .define("enableMaidRelayHandoffs", true);
        b.pop();

        b.push("compat");
        ENABLE_THE_OBSESSED_COMPAT = b
                .comment("Enable optional soft compatibility with The Obsessed (the_obsessed) when installed.")
                .define("enableTheObsessedCompat", true);
        OBSESSED_COMPAT_MOOD_GAIN_CAP = b
                .comment("Maximum idkmood increase a maid can grant per friendly encounter with The Obsessed.")
                .defineInRange("obsessedCompatMoodGainCap", 2.0D, 0.0D, 10.0D);
        b.pop();

        b.push("polish");
        ENABLE_STATUS_BUBBLES = b
                .comment("Render floating status badges above maids when paused (full inventory, low tool, full chest, etc.).")
                .define("enableStatusBubbles", true);
        ENABLE_STATUS_ACTIONBAR_HINTS = b
                .comment("Show a throttled actionbar hint to the maid's owner when a nearby maid pauses due to an issue.")
                .define("enableStatusActionbarHints", true);
        STATUS_HINT_COOLDOWN_SECONDS = b
                .comment("Minimum seconds between actionbar status hints per maid.")
                .defineInRange("statusHintCooldownSeconds", 30, 5, 300);
        ENABLE_WAND_HIGHLIGHTING = b
                .comment("Render glowing wireframes for Home Mode radius, quarry bounds, and linked chests while holding the Binding Wand.")
                .define("enableWandHighlighting", true);
        WAND_HIGHLIGHT_RANGE = b
                .comment("Max distance (blocks) from player at which owned maids' zones and chests are highlighted when holding the Binding Wand.")
                .defineInRange("wandHighlightRange", 48, 8, 128);
        COPY_CONFIG_INCLUDES_CHEST = b
                .comment("Whether Copy/Paste Maid Config also copies linked chest coordinates.")
                .define("copyConfigIncludesChest", true);
        b.pop();

        SPEC = b.build();
    }

    private MaidOverdriveConfig() {}
}
