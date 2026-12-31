package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Locale;

/**
 * Evaluates whether a BlockState passes the maid's active task's TaskFilterProfile.
 * Whitelist and Blacklist lists are kept completely independent per task.
 * Uses pre-compiled O(1) block/tag sets from TaskFilterProfile for fast world scans.
 */
public final class BlockFilterHelper {
    public static final List<String> PRESET_LUMBERJACK = List.of("#minecraft:logs");
    public static final List<String> PRESET_MINER_ORES = List.of("#forge:ores");
    public static final List<String> PRESET_MINER_VALUABLE = List.of(
            "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore",
            "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore",
            "minecraft:gold_ore", "minecraft:deepslate_gold_ore",
            "minecraft:iron_ore", "minecraft:deepslate_iron_ore",
            "minecraft:ancient_debris", "minecraft:nether_quartz_ore"
    );
    public static final List<String> PRESET_SHOVELER = List.of(
            "#minecraft:sand", "minecraft:gravel", "minecraft:clay",
            "minecraft:dirt", "minecraft:soul_sand", "minecraft:soul_soil"
    );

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
        if (block == Blocks.STONE || block == Blocks.DIRT || block == Blocks.GRASS_BLOCK
                || block == Blocks.DEEPSLATE || block == Blocks.WATER || block == Blocks.LAVA) {
            return false;
        }
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(block);
        if (key == null) return false;
        String path = key.getPath();
        return path.endsWith("_log") || path.endsWith("_stem") || path.endsWith("_trunk") || path.endsWith("_wood");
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
        if (block == Blocks.ANCIENT_DEBRIS) {
            return true;
        }
        if (block == Blocks.STONE || block == Blocks.DEEPSLATE || block == Blocks.DIRT
                || block == Blocks.GRASS_BLOCK || block == Blocks.COBBLESTONE || block == Blocks.TUFF
                || block == Blocks.GRANITE || block == Blocks.DIORITE || block == Blocks.ANDESITE
                || block == Blocks.GRAVEL || block == Blocks.SAND || block == Blocks.NETHERRACK
                || block == Blocks.WATER || block == Blocks.LAVA) {
            return false;
        }
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(block);
        if (key == null) return false;
        String path = key.getPath();
        return path.endsWith("_ore") || path.contains("_ore_") || path.equals("ancient_debris");
    }

    public static boolean matchesMinerFilter(EntityMaid maid, BlockState state) {
        return matchesMinerFilter(getProfile(maid), state);
    }

    public static boolean matchesMinerFilter(TaskFilterProfile profile, BlockState state) {
        if (state.isAir() || state.getBlock().defaultDestroyTime() < 0) {
            return false;
        }
        List<String> entries = profile.getActiveEntries();
        if (entries.isEmpty()) {
            return isOreLikeBlock(state);
        }
        boolean listed = profile.getCompiledActiveFilter().matches(state);
        return profile.isWhitelist() ? listed
                : ((state.is(BlockTags.MINEABLE_WITH_PICKAXE) || isOreLikeBlock(state)) && !listed);
    }

    public static boolean matchesShovelFilter(EntityMaid maid, BlockState state) {
        return matchesShovelFilter(getProfile(maid), state);
    }

    public static boolean matchesShovelFilter(TaskFilterProfile profile, BlockState state) {
        if (state.isAir() || !state.is(BlockTags.MINEABLE_WITH_SHOVEL)) {
            return false;
        }
        List<String> entries = profile.getActiveEntries();
        if (entries.isEmpty()) {
            return state.is(BlockTags.SAND)
                    || state.is(Tags.Blocks.GRAVEL)
                    || state.is(BlockTags.DIRT)
                    || state.getBlock() == Blocks.CLAY;
        }
        boolean listed = profile.getCompiledActiveFilter().matches(state);
        return profile.isWhitelist() ? listed : !listed;
    }

    public static boolean matchesAnyEntry(BlockState state, List<String> entries) {
        ResourceLocation blockKey = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        String blockId = blockKey != null ? blockKey.toString() : "";

        for (String raw : entries) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String entry = raw.trim().toLowerCase(Locale.ROOT);
            if (entry.startsWith("#")) {
                ResourceLocation tagLoc = ResourceLocation.tryParse(entry.substring(1));
                if (tagLoc != null) {
                    TagKey<Block> tagKey = TagKey.create(Registries.BLOCK, tagLoc);
                    if (state.is(tagKey)) {
                        return true;
                    }
                }
            } else {
                if (entry.equals(blockId)) {
                    return true;
                }
            }
        }
        return false;
    }

    private BlockFilterHelper() {}
}
