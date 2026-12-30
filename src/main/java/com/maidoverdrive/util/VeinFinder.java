package com.maidoverdrive.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

import java.util.*;

/**
 * Bounded 26-neighbor BFS for vein mining and safe shovel excavation clusters.
 */
public final class VeinFinder {

    /**
     * Collects up to maxBlocks connected blocks matching the same block type (or matching predicate),
     * skipping any block directly bordering lava so the maid never burns herself or drops loot into lava.
     */
    public static List<BlockPos> findVein(ServerLevel level, BlockPos origin, int maxBlocks, boolean avoidLava) {
        Block targetBlock = level.getBlockState(origin).getBlock();
        Set<BlockPos> visited = new HashSet<>();
        List<BlockPos> result = new ArrayList<>();
        Queue<BlockPos> queue = new ArrayDeque<>();

        if (avoidLava && isAdjacentToLava(level, origin)) {
            return Collections.emptyList();
        }

        visited.add(origin);
        queue.add(origin);

        while (!queue.isEmpty() && result.size() < maxBlocks) {
            BlockPos current = queue.poll();
            result.add(current);

            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos next = current.offset(dx, dy, dz);
                        if (visited.contains(next)) continue;
                        visited.add(next);

                        BlockState state = level.getBlockState(next);
                        if (state.getBlock() == targetBlock) {
                            if (!avoidLava || !isAdjacentToLava(level, next)) {
                                queue.add(next);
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
        Block targetBlock = level.getBlockState(origin).getBlock();
        BlockPos underMaid = maidPos.below();

        Set<BlockPos> visited = new HashSet<>();
        List<BlockPos> result = new ArrayList<>();
        Queue<BlockPos> queue = new ArrayDeque<>();

        if (origin.equals(underMaid) || isAdjacentToLava(level, origin)) {
            return Collections.emptyList();
        }

        visited.add(origin);
        queue.add(origin);

        while (!queue.isEmpty() && result.size() < maxBlocks) {
            BlockPos current = queue.poll();
            result.add(current);

            for (Direction dir : Direction.values()) {
                BlockPos next = current.relative(dir);
                if (visited.contains(next) || next.equals(underMaid)) continue;
                visited.add(next);

                BlockState state = level.getBlockState(next);
                if (state.getBlock() == targetBlock && !isAdjacentToLava(level, next)) {
                    queue.add(next);
                }
            }
        }
        // Dig top-down so falling sand/gravel doesn't bury the maid
        result.sort(Comparator.comparingInt((BlockPos p) -> p.getY()).reversed());
        return result;
    }

    public static boolean isAdjacentToLava(ServerLevel level, BlockPos pos) {
        for (Direction dir : Direction.values()) {
            var fluid = level.getFluidState(pos.relative(dir));
            if (fluid.is(Fluids.LAVA) || fluid.is(Fluids.FLOWING_LAVA)) {
                return true;
            }
        }
        return false;
    }

    private VeinFinder() {}
}
