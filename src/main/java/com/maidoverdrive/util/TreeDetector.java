package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Verifies whether a log block belongs to a natural vanilla or modded tree
 * (never a player-built house!), collects all connected logs top-down,
 * and matches both vanilla and modded saplings for auto-replanting.
 */
public final class TreeDetector {
    private static final int MAX_CANOPY_CHECKS = 400;
    private static final String[] WOOD_SUFFIXES = {"_log", "_stem", "_wood", "_trunk"};
    private static final Map<Block, Boolean> CANOPY_NAME_CACHE = new ConcurrentHashMap<>();

    /**
     * Checks if pos belongs to a natural vanilla or modded tree (works even if the
     * tree's bottom log is buried in dirt or on a hillside!).
     */
    public static boolean isNaturalTreeLog(ServerLevel level, EntityMaid maid, BlockPos pos) {
        return isNaturalTreeLog(level, BlockFilterHelper.getProfile(maid), pos, null);
    }

    /**
     * Fast overload accepting a cached TaskFilterProfile and an optional per-scan rejectedLogs
     * set so player-built wooden structures are only BFS-evaluated once per scan.
     */
    public static boolean isNaturalTreeLog(ServerLevel level, TaskFilterProfile profile, BlockPos pos,
                                           @Nullable Set<BlockPos> rejectedLogsOut) {
        if (rejectedLogsOut != null && rejectedLogsOut.contains(pos)) {
            return false;
        }
        BlockPos origin = pos.immutable();
        if (!level.isLoaded(origin)) {
            return false;
        }
        BlockState state = level.getBlockState(origin);
        if (!BlockFilterHelper.matchesLogFilter(profile, state)) {
            return false;
        }
        return !collectTreeLogs(level, profile, origin, state.getBlock(), rejectedLogsOut).isEmpty();
    }

    public static List<BlockPos> collectTreeLogs(ServerLevel level, EntityMaid maid, BlockPos startPos, Block startBlock) {
        return collectTreeLogs(level, BlockFilterHelper.getProfile(maid), startPos, startBlock, null);
    }

    /**
     * Collects connected tree logs (vanilla & modded, searching dy -1..+1 so buried roots,
     * 2x2 trunks, and twisted branches are all felled cleanly) in top-down order.
     * Returns empty if player building blocks frame the trunk or no natural canopy exists.
     */
    public static List<BlockPos> collectTreeLogs(ServerLevel level, TaskFilterProfile profile,
                                                 BlockPos startPos, Block startBlock,
                                                 @Nullable Set<BlockPos> rejectedLogsOut) {
        BlockPos origin = startPos.immutable();
        if (!level.isLoaded(origin)) {
            return Collections.emptyList();
        }
        int maxLogs = MaidOverdriveConfig.MAX_TREE_LOGS.get();
        Set<BlockPos> visitedLogs = new HashSet<>(32);
        Set<BlockPos> seenStructureBlocks = new HashSet<>(8);
        Set<BlockPos> seenLeaves = new HashSet<>(8);
        Queue<BlockPos> queue = new ArrayDeque<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        queue.add(origin);
        visitedLogs.add(origin);

        int topY = origin.getY();

        while (!queue.isEmpty() && visitedLogs.size() < maxLogs) {
            BlockPos current = queue.poll();
            int cx = current.getX();
            int cy = current.getY();
            int cz = current.getZ();
            if (cy > topY) {
                topY = cy;
            }

            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        cursor.set(cx + dx, cy + dy, cz + dz);
                        if (visitedLogs.contains(cursor) || !level.isLoaded(cursor)) continue;

                        BlockState nextState = level.getBlockState(cursor);
                        if (nextState.isAir()) continue;

                        if (isMatchingTreeLog(profile, nextState, startBlock)) {
                            BlockPos immutableNext = cursor.immutable();
                            visitedLogs.add(immutableNext);
                            queue.add(immutableNext);
                        } else if (seenLeaves.size() < 2 && isNaturalCanopy(nextState)) {
                            seenLeaves.add(cursor.immutable());
                        } else if (isPlayerStructureBlock(nextState)) {
                            seenStructureBlocks.add(cursor.immutable());
                            if (seenStructureBlocks.size() >= 3) {
                                if (rejectedLogsOut != null) {
                                    rejectedLogsOut.addAll(visitedLogs);
                                }
                                return Collections.emptyList();
                            }
                        }
                    }
                }
            }
        }

        // Expanded canopy halo around top logs so tall/wide modded trees are always detected
        if (seenLeaves.size() < 2) {
            int checked = 0;
            outer:
            for (BlockPos logPos : visitedLogs) {
                if (logPos.getY() >= topY - 3) {
                    int lx = logPos.getX();
                    int ly = logPos.getY();
                    int lz = logPos.getZ();
                    for (int dx = -3; dx <= 3; dx++) {
                        for (int dy = 0; dy <= 3; dy++) {
                            for (int dz = -3; dz <= 3; dz++) {
                                if (++checked > MAX_CANOPY_CHECKS) break outer;
                                cursor.set(lx + dx, ly + dy, lz + dz);
                                if (seenLeaves.contains(cursor) || !level.isLoaded(cursor)) continue;
                                BlockState s = level.getBlockState(cursor);
                                if (isNaturalCanopy(s)) {
                                    seenLeaves.add(cursor.immutable());
                                    if (seenLeaves.size() >= 2) break outer;
                                }
                            }
                        }
                    }
                }
            }
        }

        if (seenLeaves.size() < 2) {
            if (rejectedLogsOut != null) {
                rejectedLogsOut.addAll(visitedLogs);
            }
            return Collections.emptyList();
        }

        List<BlockPos> result = new ArrayList<>(visitedLogs);
        result.sort(Comparator.comparingInt((BlockPos p) -> p.getY()).reversed());
        return result;
    }

    private static boolean isMatchingTreeLog(TaskFilterProfile profile, BlockState state, Block originBlock) {
        if (state.getBlock() == originBlock) {
            return true;
        }
        return BlockFilterHelper.isLogLikeBlock(state) && BlockFilterHelper.matchesLogFilter(profile, state);
    }

    private static boolean isNaturalCanopy(BlockState state) {
        if (state.isAir()) return false;
        if (state.is(BlockTags.LEAVES) || state.getBlock() instanceof LeavesBlock) {
            if (state.hasProperty(LeavesBlock.PERSISTENT)) {
                return !state.getValue(LeavesBlock.PERSISTENT);
            }
            return true;
        }
        if (state.is(Blocks.NETHER_WART_BLOCK)
                || state.is(Blocks.WARPED_WART_BLOCK)
                || state.is(Blocks.SHROOMLIGHT)
                || state.is(Blocks.MANGROVE_ROOTS)) {
            return true;
        }
        boolean matchedByName = CANOPY_NAME_CACHE.computeIfAbsent(state.getBlock(), block -> {
            ResourceLocation key = ForgeRegistries.BLOCKS.getKey(block);
            if (key == null) return false;
            String path = key.getPath();
            return path.contains("leaves") || path.contains("foliage") || path.contains("frond")
                    || path.contains("wart_block") || path.contains("canopy");
        });
        if (matchedByName) {
            if (state.hasProperty(LeavesBlock.PERSISTENT)) {
                return !state.getValue(LeavesBlock.PERSISTENT);
            }
            return true;
        }
        return false;
    }

    public static boolean isPlayerStructureBlock(BlockState state) {
        return state.is(BlockTags.PLANKS)
                || state.is(BlockTags.WOODEN_SLABS)
                || state.is(BlockTags.WOODEN_STAIRS)
                || state.is(BlockTags.WOODEN_DOORS)
                || state.is(BlockTags.WOODEN_TRAPDOORS)
                || state.is(BlockTags.STONE_BRICKS)
                || state.is(Blocks.COBBLESTONE)
                || state.is(Blocks.BRICKS)
                || state.is(Blocks.GLASS)
                || state.is(Blocks.GLASS_PANE)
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
        return state.isSolidRender(level, groundPos)
                && !state.is(BlockTags.STONE_BRICKS)
                && !state.is(Blocks.COBBLESTONE)
                && !state.is(Blocks.BRICKS);
    }

    /**
     * Finds any sapling / propagule / fungus slot in the maid's inventory.
     */
    public static int findAnySaplingSlot(IItemHandler inv) {
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (isSaplingStack(stack)) {
                return i;
            }
        }
        return -1;
    }

    public static boolean isSaplingStack(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) {
            return false;
        }
        if (stack.is(ItemTags.SAPLINGS)) {
            return true;
        }
        ResourceLocation itemKey = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (itemKey == null) return false;
        String itemPath = itemKey.getPath();
        return itemPath.contains("sapling") || itemPath.contains("propagule") || itemPath.contains("fungus");
    }

    /**
     * Finds the best matching sapling slot in the maid's inventory (exact species first,
     * then same-prefix modded sapling, with optional fallback to any sapling).
     */
    public static int findMatchingSaplingSlot(IItemHandler inv, Block logBlock) {
        return findMatchingSaplingSlot(inv, logBlock, true);
    }

    public static int findMatchingSaplingSlot(IItemHandler inv, Block logBlock, boolean allowAnyFallback) {
        // 1. Exact vanilla match
        Item vanillaSapling = getVanillaSapling(logBlock);
        if (vanillaSapling != Items.AIR) {
            for (int i = 0; i < inv.getSlots(); i++) {
                if (inv.getStackInSlot(i).is(vanillaSapling)) {
                    return i;
                }
            }
        }

        // 2. Smart modded match by namespace + wood prefix, with optional fallback to any sapling
        ResourceLocation logKey = ForgeRegistries.BLOCKS.getKey(logBlock);
        String ns = logKey != null ? logKey.getNamespace() : "";
        String prefix = logKey != null ? extractWoodPrefix(logKey.getPath()) : "";

        int prefixFallback = -1;
        int anySaplingFallback = -1;

        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (!isSaplingStack(stack)) continue;
            ResourceLocation itemKey = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (itemKey == null) continue;
            String itemPath = itemKey.getPath();

            if (!prefix.isEmpty() && itemKey.getNamespace().equals(ns) && itemPath.contains(prefix)) {
                return i;
            }
            if (!prefix.isEmpty() && itemPath.contains(prefix) && prefixFallback < 0) {
                prefixFallback = i;
            }
            if (anySaplingFallback < 0) {
                anySaplingFallback = i;
            }
        }

        if (prefixFallback >= 0) return prefixFallback;
        return allowAnyFallback ? anySaplingFallback : -1;
    }

    private static String extractWoodPrefix(String path) {
        String p = path;
        if (p.startsWith("stripped_")) p = p.substring("stripped_".length());
        for (String suffix : WOOD_SUFFIXES) {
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
