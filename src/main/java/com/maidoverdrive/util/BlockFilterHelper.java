package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;

/**
 * Evaluates whether a BlockState passes a maid's BlockFilterData.
 * Supports both exact block IDs ("minecraft:oak_log") and block tags ("#forge:ores", "#minecraft:logs").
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

    public static BlockFilterData getFilterData(EntityMaid maid) {
        if (OverdriveTaskDataKeys.BLOCK_FILTER == null) {
            return BlockFilterData.createDefault();
        }
        return maid.getOrCreateData(OverdriveTaskDataKeys.BLOCK_FILTER, BlockFilterData.createDefault());
    }

    public static boolean matchesLogFilter(EntityMaid maid, BlockState state) {
        BlockFilterData data = getFilterData(maid);
        if (data.getEntries().isEmpty()) {
            return state.is(BlockTags.LOGS);
        }
        boolean listed = matchesAnyEntry(state, data.getEntries());
        return data.isWhitelist() ? listed : (state.is(BlockTags.LOGS) && !listed);
    }

    public static boolean matchesMinerFilter(EntityMaid maid, BlockState state) {
        if (state.isAir() || state.getBlock().defaultDestroyTime() < 0) {
            return false;
        }
        BlockFilterData data = getFilterData(maid);
        if (data.getEntries().isEmpty()) {
            return state.is(Tags.Blocks.ORES);
        }
        boolean listed = matchesAnyEntry(state, data.getEntries());
        return data.isWhitelist() ? listed : (state.is(BlockTags.MINEABLE_WITH_PICKAXE) && !listed);
    }

    public static boolean matchesShovelFilter(EntityMaid maid, BlockState state) {
        if (state.isAir() || !state.is(BlockTags.MINEABLE_WITH_SHOVEL)) {
            return false;
        }
        BlockFilterData data = getFilterData(maid);
        if (data.getEntries().isEmpty()) {
            return state.is(BlockTags.SAND)
                    || state.is(Tags.Blocks.GRAVEL)
                    || state.is(BlockTags.DIRT)
                    || state.getBlock() == net.minecraft.world.level.block.Blocks.CLAY;
        }
        boolean listed = matchesAnyEntry(state, data.getEntries());
        return data.isWhitelist() ? listed : !listed;
    }

    public static boolean matchesAnyEntry(BlockState state, List<String> entries) {
        ResourceLocation blockKey = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        String blockId = blockKey != null ? blockKey.toString() : "";

        for (String raw : entries) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String entry = raw.trim().toLowerCase();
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
