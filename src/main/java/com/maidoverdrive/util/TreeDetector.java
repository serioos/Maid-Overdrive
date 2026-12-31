package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/**
 * Verifies whether a log block belongs to a natural vanilla or modded tree
 * (never a player-built house!), collects all connected logs top-down,
 * and matches both vanilla and modded saplings for auto-replanting.
 */
public final class TreeDetector {
    private static final int MAX_CANOPY_CHECKS = 400;

    /**
     * Checks if pos is the lowest reachable log of a natural vanilla or modded tree.
     */
    public static boolean isNaturalTreeBase(ServerLevel level, EntityMaid maid, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!BlockFilterHelper.matchesLogFilter(maid, state)) {
            return false;
        }
        // Only target the base log of a trunk so she fells cleanly from the ground up
        BlockState below = level.getBlockState(pos.below());
        if (isMatchingTreeLog(maid, below, state.getBlock())) {
            return false;
        }
        if (!isValidTreeGround(level, pos.below(), below)) {
            return false;
        }
        return !collectTreeLogs(level, maid, pos, state.getBlock()).isEmpty();
    }

    /**
     * Collects connected tree logs (vanilla & modded, including multi-block/diagonal trunks & branches)
     * in top-down order. Returns empty if player building blocks frame the trunk or no natural canopy exists.
     */
    public static List<BlockPos> collectTreeLogs(ServerLevel level, EntityMaid maid, BlockPos startPos, Block startBlock) {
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
                        if (isMatchingTreeLog(maid, nextState, startBlock)) {
                            visitedLogs.add(next);
                            queue.add(next);
                        } else if (isNaturalCanopy(nextState)) {
                            naturalLeavesFound++;
                        } else if (isPlayerStructureBlock(nextState)) {
                            structureBlocksAdjacent++;
                            if (structureBlocksAdjacent >= 3) {
                                return Collections.emptyList();
                            }
                        }
                    }
                }
            }
        }

        // Expanded canopy halo around top logs so tall/wide modded trees (redwoods, palms, BOP, etc.) are detected
        if (naturalLeavesFound < 2) {
            int topY = visitedLogs.stream().mapToInt(p -> p.getY()).max().orElse(startPos.getY());
            int checked = 0;
            outer:
            for (BlockPos logPos : visitedLogs) {
                if (logPos.getY() >= topY - 3) {
                    for (int dx = -3; dx <= 3; dx++) {
                        for (int dy = 0; dy <= 3; dy++) {
                            for (int dz = -3; dz <= 3; dz++) {
                                if (++checked > MAX_CANOPY_CHECKS) break outer;
                                BlockState s = level.getBlockState(logPos.offset(dx, dy, dz));
                                if (isNaturalCanopy(s)) {
                                    naturalLeavesFound++;
                                    if (naturalLeavesFound >= 2) break outer;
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

    private static boolean isMatchingTreeLog(EntityMaid maid, BlockState state, Block originBlock) {
        if (state.getBlock() == originBlock) {
            return true;
        }
        return BlockFilterHelper.isLogLikeBlock(state) && BlockFilterHelper.matchesLogFilter(maid, state);
    }

    private static boolean isNaturalCanopy(BlockState state) {
        if (state.isAir()) return false;
        // Any block tagged #minecraft:leaves or extending LeavesBlock (respecting PERSISTENT = false)
        if (state.is(BlockTags.LEAVES) || state.getBlock() instanceof LeavesBlock) {
            if (state.hasProperty(LeavesBlock.PERSISTENT)) {
                return !state.getValue(LeavesBlock.PERSISTENT);
            }
            return true;
        }
        // Vanilla nether fungi & mangrove
        if (state.is(Blocks.NETHER_WART_BLOCK)
                || state.is(Blocks.WARPED_WART_BLOCK)
                || state.is(Blocks.SHROOMLIGHT)
                || state.is(Blocks.MANGROVE_ROOTS)) {
            return true;
        }
        // Modded foliage/fronds/leaves that may not use the vanilla LeavesBlock class or tag
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (key != null) {
            String path = key.getPath();
            if (path.contains("leaves") || path.contains("foliage") || path.contains("frond")
                    || path.contains("wart_block") || path.contains("canopy")) {
                if (state.hasProperty(LeavesBlock.PERSISTENT)) {
                    return !state.getValue(LeavesBlock.PERSISTENT);
                }
                return true;
            }
        }
        return false;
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

    public static boolean isValidTreeGround(ServerLevel level, BlockPos groundPos, BlockState state) {
        if (state.isAir() || isPlayerStructureBlock(state)) {
            return false;
        }
        if (state.is(BlockTags.DIRT)
                || state.is(BlockTags.SAND)
                || state.is(Blocks.MOSS_BLOCK)
                || state.is(Blocks.MUD)
                || state.is(Blocks.MUDDY_MANGROVE_ROOTS)
                || state.is(Blocks.CRIMSON_NYLIUM)
                || state.is(Blocks.WARPED_NYLIUM)
                || state.is(Blocks.NETHERRACK)) {
            return true;
        }
        // Allow modded natural soils/grasses/roots (solid non-building blocks)
        return state.isSolidRender(level, groundPos)
                && !state.is(BlockTags.STONE_BRICKS)
                && !state.is(Blocks.COBBLESTONE)
                && !state.is(Blocks.BRICKS);
    }

    /**
     * Finds the best matching sapling slot in the maid's inventory for a felled vanilla OR modded log.
     */
    public static int findMatchingSaplingSlot(IItemHandler inv, Block logBlock) {
        // 1. Exact vanilla match
        Item vanillaSapling = getVanillaSapling(logBlock);
        if (vanillaSapling != Items.AIR) {
            for (int i = 0; i < inv.getSlots(); i++) {
                if (inv.getStackInSlot(i).is(vanillaSapling)) {
                    return i;
                }
            }
        }

        // 2. Smart modded match by namespace + wood prefix (e.g. "biomesoplenty:jacaranda_log" -> "jacaranda")
        ResourceLocation logKey = ForgeRegistries.BLOCKS.getKey(logBlock);
        if (logKey != null) {
            String ns = logKey.getNamespace();
            String prefix = extractWoodPrefix(logKey.getPath());
            int fallbackSaplingSlot = -1;

            for (int i = 0; i < inv.getSlots(); i++) {
                ItemStack stack = inv.getStackInSlot(i);
                if (stack.isEmpty()) continue;
                ResourceLocation itemKey = ForgeRegistries.ITEMS.getKey(stack.getItem());
                if (itemKey == null) continue;
                String itemPath = itemKey.getPath();

                boolean isSaplingItem = stack.is(ItemTags.SAPLINGS)
                        || itemPath.contains("sapling")
                        || itemPath.contains("propagule")
                        || itemPath.contains("fungus");
                if (!isSaplingItem) continue;

                if (!prefix.isEmpty() && itemKey.getNamespace().equals(ns) && itemPath.contains(prefix)) {
                    return i;
                }
                if (!prefix.isEmpty() && itemPath.contains(prefix)) {
                    fallbackSaplingSlot = i;
                }
            }
            if (fallbackSaplingSlot >= 0) {
                return fallbackSaplingSlot;
            }
        }

        return -1;
    }

    private static String extractWoodPrefix(String path) {
        String p = path;
        if (p.startsWith("stripped_")) p = p.substring("stripped_".length());
        for (String suffix : new String[]{"_log", "_stem", "_wood", "_trunk"}) {
            if (p.endsWith(suffix)) {
                return p.substring(0, p.length() - suffix.length());
            }
        }
        return p;
    }

    private static Item getVanillaSapling(Block logBlock) {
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
