package com.maidoverdrive.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Bounded 26-neighbor BFS for vein mining and safe shovel excavation clusters.
 * Uses MutableBlockPos for neighbor probing and isLoaded() guards to prevent chunk loads.
 */
public final class VeinFinder {

    public static List<BlockPos> findVein(ServerLevel level, BlockPos origin, int maxBlocks, boolean avoidLava) {
        return findVein(level, origin, null, maxBlocks, avoidLava);
    }

    /**
     * Collects up to maxBlocks connected blocks matching the same block type,
     * skipping any block directly bordering lava and never mining out the block
     * directly beneath the maid's feet.
     */
    public static List<BlockPos> findVein(ServerLevel level, BlockPos origin, @Nullable BlockPos maidPos,
                                          int maxBlocks, boolean avoidLava) {
        BlockPos start = origin.immutable();
        if (!level.isLoaded(start)) {
            return Collections.emptyList();
        }
        Block targetBlock = level.getBlockState(start).getBlock();
        BlockPos underMaid = maidPos != null ? maidPos.below() : null;
        BlockPos.MutableBlockPos lavaCursor = new BlockPos.MutableBlockPos();

        if ((underMaid != null && start.equals(underMaid))
                || (avoidLava && isAdjacentToLava(level, start, lavaCursor))) {
            return Collections.emptyList();
        }

        Set<BlockPos> visited = new HashSet<>(Math.min(maxBlocks * 2, 64));
        List<BlockPos> result = new ArrayList<>(Math.min(maxBlocks, 32));
        Queue<BlockPos> queue = new ArrayDeque<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        visited.add(start);
        queue.add(start);

        while (!queue.isEmpty() && result.size() < maxBlocks) {
            BlockPos current = queue.poll();
            result.add(current);

            int cx = current.getX();
            int cy = current.getY();
            int cz = current.getZ();

            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        cursor.set(cx + dx, cy + dy, cz + dz);
                        if (visited.contains(cursor) || !level.isLoaded(cursor)) continue;
                        if (underMaid != null && cursor.equals(underMaid)) continue;

                        BlockState state = level.getBlockState(cursor);
                        if (state.getBlock() == targetBlock) {
                            BlockPos immutableNext = cursor.immutable();
                            visited.add(immutableNext);
                            if (!avoidLava || !isAdjacentToLava(level, immutableNext, lavaCursor)) {
                                queue.add(immutableNext);
                            }
                        }
                    }
                }
            }
        }
        return result;
    }

    /**
     * Collects a small safe cluster of soft blocks for the Excavator/Shoveler task,
     * never digging directly beneath the maid's own standing position.
     */
    public static List<BlockPos> findShovelCluster(ServerLevel level, BlockPos origin,
                                                   BlockPos maidPos, int maxBlocks) {
        BlockPos start = origin.immutable();
        if (!level.isLoaded(start)) {
            return Collections.emptyList();
        }
        Block targetBlock = level.getBlockState(start).getBlock();
        BlockPos underMaid = maidPos.below();
        BlockPos.MutableBlockPos lavaCursor = new BlockPos.MutableBlockPos();

        if (start.equals(underMaid) || isAdjacentToLava(level, start, lavaCursor)) {
            return Collections.emptyList();
        }

        Set<BlockPos> visited = new HashSet<>(Math.min(maxBlocks * 2, 32));
        List<BlockPos> result = new ArrayList<>(Math.min(maxBlocks, 16));
        Queue<BlockPos> queue = new ArrayDeque<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        visited.add(start);
        queue.add(start);

        while (!queue.isEmpty() && result.size() < maxBlocks) {
            BlockPos current = queue.poll();
            result.add(current);

            for (Direction dir : Direction.values()) {
                cursor.setWithOffset(current, dir);
                if (visited.contains(cursor) || cursor.equals(underMaid) || !level.isLoaded(cursor)) continue;

                BlockState state = level.getBlockState(cursor);
                if (state.getBlock() == targetBlock) {
                    BlockPos immutableNext = cursor.immutable();
                    visited.add(immutableNext);
                    if (!isAdjacentToLava(level, immutableNext, lavaCursor)) {
                        queue.add(immutableNext);
                    }
                }
            }
        }
        // Dig top-down so falling sand/gravel doesn't bury the maid
        result.sort(Comparator.comparingInt((BlockPos p) -> p.getY()).reversed());
        return result;
    }

    public static boolean isAdjacentToLava(ServerLevel level, BlockPos pos) {
        return isAdjacentToLava(level, pos, new BlockPos.MutableBlockPos());
    }

    public static boolean isAdjacentToLava(ServerLevel level, BlockPos pos, BlockPos.MutableBlockPos cursor) {
        for (Direction dir : Direction.values()) {
            cursor.setWithOffset(pos, dir);
            if (!level.isLoaded(cursor)) continue;
            FluidState fluid = level.getFluidState(cursor);
            if (fluid.is(Fluids.LAVA) || fluid.is(Fluids.FLOWING_LAVA)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isAdjacentToHazardFluid(ServerLevel level, BlockPos pos, BlockPos.MutableBlockPos cursor) {
        for (Direction dir : Direction.values()) {
            cursor.setWithOffset(pos, dir);
            if (!level.isLoaded(cursor)) continue;
            FluidState fluid = level.getFluidState(cursor);
            if (!fluid.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private VeinFinder() {}
}
