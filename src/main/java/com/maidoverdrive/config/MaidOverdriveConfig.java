package com.maidoverdrive.config;

import net.minecraftforge.common.ForgeConfigSpec;

public final class MaidOverdriveConfig {
    public static final ForgeConfigSpec SPEC;

    // AI Optimization
    public static final ForgeConfigSpec.BooleanValue ENABLE_AI_OPTIMIZATION;
    public static final ForgeConfigSpec.DoubleValue AI_CHECK_RATE_MULTIPLIER;
    public static final ForgeConfigSpec.IntValue AI_ACTIVE_RECHECK_TICKS;
    public static final ForgeConfigSpec.BooleanValue ENABLE_AUTO_TOOL_SWAP;
    public static final ForgeConfigSpec.IntValue TOOL_PROTECT_DURABILITY;
    public static final ForgeConfigSpec.BooleanValue ENABLE_AUTO_DEPOSIT;
    public static final ForgeConfigSpec.DoubleValue AUTO_DEPOSIT_THRESHOLD;
    public static final ForgeConfigSpec.BooleanValue ENABLE_STUCK_RECOVERY;

    // Task Limits
    public static final ForgeConfigSpec.IntValue MAX_TREE_LOGS;
    public static final ForgeConfigSpec.IntValue MAX_VEIN_BLOCKS;
    public static final ForgeConfigSpec.IntValue MAX_SHOVEL_CLUSTER;
    public static final ForgeConfigSpec.IntValue SEARCH_VERTICAL_RANGE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.push("ai_optimization");
        ENABLE_AI_OPTIMIZATION = b
                .comment("Master toggle for Maid Overdrive AI check-rate and reactivity speedups.")
                .define("enableAiOptimization", true);
        AI_CHECK_RATE_MULTIPLIER = b
                .comment("Multiplier applied to MaidCheckRateTask cooldowns (lower = faster reaction, 1.0 = vanilla TLM).")
                .defineInRange("aiCheckRateMultiplier", 0.35D, 0.1D, 1.0D);
        AI_ACTIVE_RECHECK_TICKS = b
                .comment("Ticks before re-scanning after a maid successfully finds a work target.")
                .defineInRange("aiActiveRecheckTicks", 4, 2, 40);
        ENABLE_AUTO_TOOL_SWAP = b
                .comment("Automatically equip the best matching tool from the maid's inventory/backpack and protect low-durability tools.")
                .define("enableAutoToolSwap", true);
        TOOL_PROTECT_DURABILITY = b
                .comment("Stop using a tool when remaining durability reaches this value (0 = allow tools to break).")
                .defineInRange("toolProtectDurability", 5, 0, 100);
        ENABLE_AUTO_DEPOSIT = b
                .comment("Automatically deposit gathered items to a linked or nearby chest when maid inventory is nearly full.")
                .define("enableAutoDeposit", true);
        AUTO_DEPOSIT_THRESHOLD = b
                .comment("Inventory fullness fraction (0.5 - 1.0) that triggers automatic chest deposit.")
                .defineInRange("autoDepositThreshold", 0.85D, 0.5D, 1.0D);
        ENABLE_STUCK_RECOVERY = b
                .comment("Automatically detect and recover maids stuck on ledges or unreachable targets.")
                .define("enableStuckRecovery", true);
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

        SPEC = b.build();
    }

    private MaidOverdriveConfig() {}
}
