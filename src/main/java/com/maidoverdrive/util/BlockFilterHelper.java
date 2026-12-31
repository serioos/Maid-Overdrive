package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.task.TaskLumberjack;
import com.maidoverdrive.task.TaskMiner;
import com.maidoverdrive.task.TaskShoveler;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Evaluates whether a BlockState passes the maid's active task's TaskFilterProfile,
 * manages cached mode-aware Whitelist/Blacklist presets, and resolves per-maid Home Mode work radius.
 */
public final class BlockFilterHelper {
    public static final int[] WORK_RADIUS_STEPS = {0, 4, 8, 12, 16, 20, 24, 32, 40, 48};

    private static volatile List<String> cachedMinerWhitelistPreset;
    private static volatile List<String> cachedLumberjackWhitelistPreset;
    private static final Map<Block, Boolean> LOG_LIKE_CACHE = new ConcurrentHashMap<>();
    private static final Map<Block, Boolean> ORE_LIKE_CACHE = new ConcurrentHashMap<>();

    // --- Miner Presets ---
    public static final List<String> PRESET_MINER_WHITELIST_VANILLA = List.of(
            "minecraft:coal_ore", "minecraft:deepslate_coal_ore",
            "minecraft:iron_ore", "minecraft:deepslate_iron_ore",
            "minecraft:copper_ore", "minecraft:deepslate_copper_ore",
            "minecraft:gold_ore", "minecraft:deepslate_gold_ore",
            "minecraft:redstone_ore", "minecraft:deepslate_redstone_ore",
            "minecraft:lapis_ore", "minecraft:deepslate_lapis_ore",
            "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore",
            "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore",
            "minecraft:nether_gold_ore", "minecraft:nether_quartz_ore",
            "minecraft:ancient_debris"
    );

    public static final List<String> PRESET_MINER_BLACKLIST = List.of(
            "minecraft:stone",
            "minecraft:cobblestone",
            "minecraft:mossy_cobblestone",
            "minecraft:deepslate",
            "minecraft:cobbled_deepslate",
            "minecraft:andesite",
            "minecraft:diorite",
            "minecraft:granite",
            "minecraft:tuff",
            "minecraft:calcite",
            "minecraft:dripstone_block",
            "minecraft:pointed_dripstone",
            "minecraft:smooth_basalt",
            "minecraft:sandstone",
            "minecraft:red_sandstone",
            "minecraft:terracotta",
            "minecraft:netherrack",
            "minecraft:basalt",
            "minecraft:blackstone",
            "minecraft:magma_block",
            "minecraft:end_stone",
            "minecraft:stone_bricks",
            "minecraft:mossy_stone_bricks",
            "minecraft:cracked_stone_bricks",
            "minecraft:deepslate_bricks",
            "minecraft:deepslate_tiles",
            "minecraft:nether_bricks",
            "minecraft:bricks"
    );

    // --- Lumberjack Presets ---
    public static final List<String> PRESET_LUMBERJACK_WHITELIST_VANILLA = List.of(
            "minecraft:oak_log",
            "minecraft:spruce_log",
            "minecraft:birch_log",
            "minecraft:jungle_log",
            "minecraft:acacia_log",
            "minecraft:dark_oak_log",
            "minecraft:mangrove_log",
            "minecraft:cherry_log",
            "minecraft:crimson_stem",
            "minecraft:warped_stem"
    );

    public static final List<String> PRESET_LUMBERJACK_BLACKLIST = List.of(
            "minecraft:cherry_log",
            "minecraft:mangrove_log",
            "minecraft:stripped_oak_log",
            "minecraft:stripped_spruce_log",
            "minecraft:stripped_birch_log",
            "minecraft:stripped_jungle_log",
            "minecraft:stripped_acacia_log",
            "minecraft:stripped_dark_oak_log",
            "minecraft:stripped_mangrove_log",
            "minecraft:stripped_cherry_log",
            "minecraft:stripped_crimson_stem",
            "minecraft:stripped_warped_stem"
    );

    // --- Excavator (Shoveler) Presets ---
    public static final List<String> PRESET_SHOVELER_WHITELIST = List.of(
            "minecraft:dirt",
            "minecraft:coarse_dirt",
            "minecraft:rooted_dirt",
            "minecraft:grass_block",
            "minecraft:sand",
            "minecraft:red_sand",
            "minecraft:gravel",
            "minecraft:clay",
            "minecraft:mud",
            "minecraft:soul_sand",
            "minecraft:soul_soil",
            "minecraft:snow_block",
            "minecraft:snow"
    );

    public static final List<String> PRESET_SHOVELER_BLACKLIST = List.of(
            "minecraft:grass_block",
            "minecraft:farmland",
            "minecraft:dirt_path",
            "minecraft:mycelium",
            "minecraft:podzol",
            "minecraft:muddy_mangrove_roots",
            "minecraft:suspicious_sand",
            "minecraft:suspicious_gravel",
            "minecraft:snow",
            "minecraft:snow_block"
    );

    // Backwards-compatible aliases
    public static final List<String> PRESET_LUMBERJACK = PRESET_LUMBERJACK_WHITELIST_VANILLA;
    public static final List<String> PRESET_MINER_VALUABLE = PRESET_MINER_WHITELIST_VANILLA;
    public static final List<String> PRESET_SHOVELER = PRESET_SHOVELER_WHITELIST;

    /**
     * Steps through WORK_RADIUS_STEPS by delta (-1 or +1) for GUI adjustment buttons.
     */
    public static int stepWorkRadius(int current, int delta) {
        int idx = 0;
        for (int i = 0; i < WORK_RADIUS_STEPS.length; i++) {
            if (WORK_RADIUS_STEPS[i] <= current) {
                idx = i;
            }
        }
        int nextIdx = Math.max(0, Math.min(WORK_RADIUS_STEPS.length - 1, idx + delta));
        return WORK_RADIUS_STEPS[nextIdx];
    }

    /**
     * Ensures a maid in Home Mode has her vanilla Mob restriction radius synchronized with
     * her custom workRadius setting so TLM's home-return AI never yanks her back early.
     */
    public static void syncHomeRadius(EntityMaid maid) {
        if (!maid.isHomeModeEnable() || !maid.hasRestriction()) {
            return;
        }
        int custom = getFilterData(maid).getWorkRadius();
        int targetRadius = custom > 0 ? custom : Math.max(8, (int) maid.searchRadius());
        if ((int) maid.getRestrictRadius() != targetRadius) {
            maid.restrictTo(maid.getRestrictCenter(), targetRadius);
        }
    }

    /**
     * Returns the effective horizontal work radius for a maid: her custom workRadius if set
     * (in Home Mode), otherwise Touhou Little Maid's default search/restrict radius.
     */
    public static int getEffectiveWorkRadius(EntityMaid maid) {
        return getEffectiveWorkRadius(maid, getFilterData(maid));
    }

    public static int getEffectiveWorkRadius(EntityMaid maid, BlockFilterData data) {
        int custom = data.getWorkRadius();
        if (custom > 0 && maid.isHomeModeEnable()) {
            return custom;
        }
        int tlmRadius = (int) maid.searchRadius();
        return tlmRadius > 0 ? tlmRadius : Math.max(8, (int) maid.getRestrictRadius());
    }

    /**
     * Checks whether pos lies inside the maid's active Home Mode work radius (or vanilla restriction).
     */
    public static boolean isWithinWorkArea(EntityMaid maid, BlockPos pos) {
        return isWithinWorkArea(maid, pos, getFilterData(maid));
    }

    public static boolean isWithinWorkArea(EntityMaid maid, BlockPos pos, BlockFilterData data) {
        int custom = data.getWorkRadius();
        if (custom > 0 && maid.isHomeModeEnable() && maid.hasRestriction()) {
            BlockPos center = maid.getRestrictCenter();
            int dx = pos.getX() - center.getX();
            int dz = pos.getZ() - center.getZ();
            return (dx * dx + dz * dz) <= (custom * custom);
        }
        return maid.isWithinRestriction(pos);
    }

    /**
     * Returns the appropriate block preset for the given task and active filter mode
     * (Whitelist vs. Blacklist). For Miner and Lumberjack Whitelists, dynamically includes
     * registered modded ores/natural logs in addition to all vanilla entries so they appear
     * individually toggleable in the Block Picker.
     */
    public static List<String> getPresetForTask(IMaidTask task, boolean isWhitelist) {
        if (task instanceof TaskMiner) {
            return isWhitelist ? buildMinerWhitelistPreset() : PRESET_MINER_BLACKLIST;
        }
        if (task instanceof TaskLumberjack) {
            return isWhitelist ? buildLumberjackWhitelistPreset() : PRESET_LUMBERJACK_BLACKLIST;
        }
        if (task instanceof TaskShoveler) {
            return isWhitelist ? PRESET_SHOVELER_WHITELIST : PRESET_SHOVELER_BLACKLIST;
        }
        return isWhitelist ? buildMinerWhitelistPreset() : PRESET_MINER_BLACKLIST;
    }

    public static List<String> buildMinerWhitelistPreset() {
        List<String> cached = cachedMinerWhitelistPreset;
        if (cached != null) {
            return new ArrayList<>(cached);
        }
        Set<String> result = new LinkedHashSet<>(PRESET_MINER_WHITELIST_VANILLA);
        List<String> moddedOres = new ArrayList<>();
        for (Map.Entry<ResourceKey<Block>, Block> entry : ForgeRegistries.BLOCKS.getEntries()) {
            Block block = entry.getValue();
            if (block.asItem() == Items.AIR || block.defaultDestroyTime() < 0) {
                continue;
            }
            if (isOreLikeBlock(block.defaultBlockState())) {
                String id = entry.getKey().location().toString();
                if (!result.contains(id)) {
                    moddedOres.add(id);
                }
            }
        }
        moddedOres.sort(String::compareToIgnoreCase);
        result.addAll(moddedOres);
        List<String> built = Collections.unmodifiableList(new ArrayList<>(result));
        cachedMinerWhitelistPreset = built;
        return new ArrayList<>(built);
    }

    public static List<String> buildLumberjackWhitelistPreset() {
        List<String> cached = cachedLumberjackWhitelistPreset;
        if (cached != null) {
            return new ArrayList<>(cached);
        }
        Set<String> result = new LinkedHashSet<>(PRESET_LUMBERJACK_WHITELIST_VANILLA);
        List<String> moddedLogs = new ArrayList<>();
        for (Map.Entry<ResourceKey<Block>, Block> entry : ForgeRegistries.BLOCKS.getEntries()) {
            Block block = entry.getValue();
            if (block.asItem() == Items.AIR || block.defaultDestroyTime() < 0) {
                continue;
            }
            ResourceLocation rl = entry.getKey().location();
            String path = rl.getPath();
            if (path.startsWith("stripped_") || path.endsWith("_wood") || path.endsWith("_hyphae")) {
                continue;
            }
            if (isLogLikeBlock(block.defaultBlockState())) {
                String id = rl.toString();
                if (!result.contains(id)) {
                    moddedLogs.add(id);
                }
            }
        }
        moddedLogs.sort(String::compareToIgnoreCase);
        result.addAll(moddedLogs);
        List<String> built = Collections.unmodifiableList(new ArrayList<>(result));
        cachedLumberjackWhitelistPreset = built;
        return new ArrayList<>(built);
    }

    public static String getTaskId(EntityMaid maid) {
        return maid.getTask().getUid().toString();
    }

    public static BlockFilterData getFilterData(EntityMaid maid) {
        if (OverdriveTaskDataKeys.BLOCK_FILTER == null) {
            return BlockFilterData.createDefault();
        }
        BlockFilterData data = maid.getOrCreateData(OverdriveTaskDataKeys.BLOCK_FILTER, BlockFilterData.createDefault());
        return data != null ? data : BlockFilterData.createDefault();
    }

    public static TaskFilterProfile getProfile(EntityMaid maid) {
        return getFilterData(maid).getProfile(getTaskId(maid));
    }

    public static boolean isLogLikeBlock(BlockState state) {
        if (state.isAir()) {
            return false;
        }
        if (state.is(BlockTags.LOGS)) {
            return true;
        }
        Block block = state.getBlock();
        return LOG_LIKE_CACHE.computeIfAbsent(block, b -> {
            if (b == Blocks.STONE || b == Blocks.DIRT || b == Blocks.GRASS_BLOCK
                    || b == Blocks.DEEPSLATE || b == Blocks.WATER || b == Blocks.LAVA) {
                return false;
            }
            ResourceLocation key = ForgeRegistries.BLOCKS.getKey(b);
            if (key == null) return false;
            String path = key.getPath();
            return path.endsWith("_log") || path.endsWith("_stem") || path.endsWith("_trunk") || path.endsWith("_wood");
        });
    }

    public static boolean matchesLogFilter(EntityMaid maid, BlockState state) {
        return matchesLogFilter(getProfile(maid), state);
    }

    public static boolean matchesLogFilter(TaskFilterProfile profile, BlockState state) {
        if (state.isAir() || state.getBlock().defaultDestroyTime() < 0) {
            return false;
        }
        List<String> entries = profile.getActiveEntries();
        if (entries.isEmpty()) {
            return isLogLikeBlock(state);
        }
        boolean listed = profile.getCompiledActiveFilter().matches(state);
        return profile.isWhitelist() ? listed : (isLogLikeBlock(state) && !listed);
    }

    public static boolean isOreLikeBlock(BlockState state) {
        if (state.isAir()) {
            return false;
        }
        if (state.is(Tags.Blocks.ORES)) {
            return true;
        }
        Block block = state.getBlock();
        return ORE_LIKE_CACHE.computeIfAbsent(block, b -> {
            if (b == Blocks.ANCIENT_DEBRIS) {
                return true;
            }
            if (b == Blocks.STONE || b == Blocks.DEEPSLATE || b == Blocks.DIRT
                    || b == Blocks.GRASS_BLOCK || b == Blocks.COBBLESTONE || b == Blocks.TUFF
                    || b == Blocks.GRANITE || b == Blocks.DIORITE || b == Blocks.ANDESITE
                    || b == Blocks.GRAVEL || b == Blocks.SAND || b == Blocks.NETHERRACK
                    || b == Blocks.WATER || b == Blocks.LAVA) {
                return false;
            }
            ResourceLocation key = ForgeRegistries.BLOCKS.getKey(b);
            if (key == null) return false;
            String path = key.getPath();
            return path.endsWith("_ore") || path.contains("_ore_") || path.equals("ancient_debris");
        });
    }

    public static boolean matchesMinerFilter(EntityMaid maid, BlockState state) {
        return matchesMinerFilter(getProfile(maid), state);
    }

    public static boolean matchesMinerFilter(TaskFilterProfile profile, BlockState state) {
        if (state.isAir() || state.getBlock().defaultDestroyTime() < 0 || state.hasBlockEntity()) {
            return false;
        }
        List<String> entries = profile.getActiveEntries();
        if (entries.isEmpty()) {
            return isOreLikeBlock(state);
        }
        boolean listed = profile.getCompiledActiveFilter().matches(state);
        if (profile.isWhitelist()) {
            return listed;
        }
        return (state.is(BlockTags.MINEABLE_WITH_PICKAXE) || isOreLikeBlock(state)) && !listed;
    }

    public static boolean matchesShovelFilter(EntityMaid maid, BlockState state) {
        return matchesShovelFilter(getProfile(maid), state);
    }

    public static boolean matchesShovelFilter(TaskFilterProfile profile, BlockState state) {
        if (state.isAir() || state.hasBlockEntity() || !state.is(BlockTags.MINEABLE_WITH_SHOVEL)) {
            return false;
        }
        List<String> entries = profile.getActiveEntries();
        if (entries.isEmpty()) {
            return state.is(BlockTags.SAND)
                    || state.is(Tags.Blocks.GRAVEL)
                    || state.is(BlockTags.DIRT)
                    || state.getBlock() == Blocks.CLAY
                    || state.getBlock() == Blocks.SOUL_SAND
                    || state.getBlock() == Blocks.SOUL_SOIL;
        }
        boolean listed = profile.getCompiledActiveFilter().matches(state);
        if (profile.isWhitelist()) {
            return listed;
        }
        return !listed;
    }

    public static boolean matchesProfile(BlockState state, TaskFilterProfile profile) {
        boolean listed = profile.getCompiledActiveFilter().matches(state);
        return profile.isWhitelist() ? listed : !listed;
    }

    private BlockFilterHelper() {}
}
