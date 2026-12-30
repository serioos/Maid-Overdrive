package com.maidoverdrive.util;

import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/**
 * Verifies whether a log block belongs to a natural tree (never a player-built house!)
 * and collects all connected logs in top-down felling order.
 */
public final class TreeDetector {
    private static final int MAX_CANOPY_SCAN = 192;

    /**
     * Quick check used during block scanning: verifies the log is on natural ground or
     * connected to a trunk that reaches natural (non-persistent) leaves / nether wart canopy,
     * and is NOT surrounded by player-built house blocks (planks, slabs, stairs, doors, glass, etc.).
     */
    public static boolean isNaturalTreeBase(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.is(BlockTags.LOGS)) {
            return false;
        }
        // Only target the lowest reachable log of a trunk so she fells cleanly from the base
        BlockState below = level.getBlockState(pos.below());
        if (below.is(BlockTags.LOGS)) {
            return false;
        }
        if (!isValidTreeSoil(below)) {
            return false;
        }
        return collectTreeLogs(level, pos, state.getBlock()).size() >= 1;
    }

    /**
     * Performs a bounded BFS upward & outward from startPos to collect connected logs of the same
     * tree type. Returns an empty list if the structure fails natural-tree verification (e.g. a house).
     * Returned list is sorted highest-Y first so trees fell naturally from top to bottom.
     */
    public static List<BlockPos> collectTreeLogs(ServerLevel level, BlockPos startPos, Block logBlock) {
        int maxLogs = MaidOverdriveConfig.MAX_TREE_LOGS.get();
        Set<BlockPos> visitedLogs = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        queue.add(startPos);
        visitedLogs.add(startPos);

        int naturalLeavesFound = 0;
        int structureBlocksAdjacent = 0;

        while (!queue.isEmpty() && visitedLogs.size() < maxLogs) {
            BlockPos current = queue.poll();

            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos next = current.offset(dx, dy, dz);
                        if (visitedLogs.contains(next)) continue;

                        BlockState nextState = level.getBlockState(next);
                        if (nextState.getBlock() == logBlock) {
                            visitedLogs.add(next);
                            queue.add(next);
                        } else if (isNaturalCanopy(nextState)) {
                            naturalLeavesFound++;
                        } else if (isPlayerStructureBlock(nextState)) {
                            structureBlocksAdjacent++;
                            if (structureBlocksAdjacent >= 3) {
                                // Abort: this log is framed by player building blocks (likely a house/wall)
                                return Collections.emptyList();
                            }
                        }
                    }
                }
            }
        }

        // Verify canopy: check a small halo around the top-most logs if direct adjacency missed leaves
        if (naturalLeavesFound < 2) {
            int topY = visitedLogs.stream().mapToInt(p -> p.getY()).max().orElse(startPos.getY());
            int checked = 0;
            for (BlockPos logPos : visitedLogs) {
                if (logPos.getY() >= topY - 2 && checked < MAX_CANOPY_SCAN) {
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dy = 0; dy <= 2; dy++) {
                            for (int dz = -2; dz <= 2; dz++) {
                                checked++;
                                BlockState s = level.getBlockState(logPos.offset(dx, dy, dz));
                                if (isNaturalCanopy(s)) {
                                    naturalLeavesFound++;
                                }
                            }
                        }
                    }
                }
            }
        }

        if (naturalLeavesFound < 2) {
            return Collections.emptyList();
        }

        List<BlockPos> result = new ArrayList<>(visitedLogs);
        result.sort(Comparator.comparingInt((BlockPos p) -> p.getY()).reversed());
        return result;
    }

    private static boolean isNaturalCanopy(BlockState state) {
        if (state.is(BlockTags.LEAVES)) {
            if (state.hasProperty(LeavesBlock.PERSISTENT)) {
                return !state.getValue(LeavesBlock.PERSISTENT);
            }
            return true;
        }
        // Support Crimson & Warped huge fungi
        return state.is(Blocks.NETHER_WART_BLOCK)
                || state.is(Blocks.WARPED_WART_BLOCK)
                || state.is(Blocks.SHROOMLIGHT)
                || state.is(Blocks.MANGROVE_ROOTS);
    }

    private static boolean isPlayerStructureBlock(BlockState state) {
        return state.is(BlockTags.PLANKS)
                || state.is(BlockTags.WOODEN_SLABS)
                || state.is(BlockTags.WOODEN_STAIRS)
                || state.is(BlockTags.WOODEN_DOORS)
                || state.is(BlockTags.WOODEN_TRAPDOORS)
                || state.is(BlockTags.FENCES)
                || state.is(BlockTags.WALLS)
                || state.is(Blocks.GLASS)
                || state.is(Blocks.GLASS_PANE)
                || state.is(Blocks.TORCH)
                || state.is(Blocks.WALL_TORCH)
                || state.is(Blocks.CHEST)
                || state.is(Blocks.CRAFTING_TABLE)
                || state.is(Blocks.FURNACE);
    }

    public static boolean isValidTreeSoil(BlockState state) {
        return state.is(BlockTags.DIRT)
                || state.is(Blocks.MOSS_BLOCK)
                || state.is(Blocks.MUD)
                || state.is(Blocks.MUDDY_MANGROVE_ROOTS)
                || state.is(Blocks.CRIMSON_NYLIUM)
                || state.is(Blocks.WARPED_NYLIUM)
                || state.is(Blocks.NETHERRACK);
    }

    /**
     * Maps vanilla log blocks to their matching sapling/fungus for auto-replanting.
     */
    public static Item getMatchingSapling(Block logBlock) {
        if (logBlock == Blocks.OAK_LOG) return Items.OAK_SAPLING;
        if (logBlock == Blocks.SPRUCE_LOG) return Items.SPRUCE_SAPLING;
        if (logBlock == Blocks.BIRCH_LOG) return Items.BIRCH_SAPLING;
        if (logBlock == Blocks.JUNGLE_LOG) return Items.JUNGLE_SAPLING;
        if (logBlock == Blocks.ACACIA_LOG) return Items.ACACIA_SAPLING;
        if (logBlock == Blocks.DARK_OAK_LOG) return Items.DARK_OAK_SAPLING;
        if (logBlock == Blocks.MANGROVE_LOG) return Items.MANGROVE_PROPAGULE;
        if (logBlock == Blocks.CHERRY_LOG) return Items.CHERRY_SAPLING;
        if (logBlock == Blocks.CRIMSON_STEM) return Items.CRIMSON_FUNGUS;
        if (logBlock == Blocks.WARPED_STEM) return Items.WARPED_FUNGUS;
        return Items.AIR;
    }

    private TreeDetector() {}
}
