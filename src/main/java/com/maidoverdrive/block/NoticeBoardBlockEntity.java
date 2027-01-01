package com.maidoverdrive.block;

import com.maidoverdrive.MaidOverdriveMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Non-ticking BlockEntity for the Household Notice Board.
 * Serves as a zero-scan coordination registry where nearby Home-Mode maids register supply needs
 * and Steward maids read those needs directly without scanning every entity.
 */
public class NoticeBoardBlockEntity extends BlockEntity {
    public enum NeedType {
        LOW_TOOL,
        NEEDS_TORCHES,
        NEEDS_FOOD,
        NEEDS_AMMO,
        NEEDS_SAPLINGS,
        INVENTORY_FULL
    }

    public record SupplyNeed(UUID maidId, String maidName, BlockPos lastPos, NeedType type, long timestamp) {}

    private static final int MAX_NEEDS = 64;
    private static final long NEED_EXPIRY_TICKS = 1200L; // 60 seconds

    private final Map<UUID, SupplyNeed> registeredNeeds = new ConcurrentHashMap<>();

    public NoticeBoardBlockEntity(BlockPos pos, BlockState state) {
        super(MaidOverdriveMod.NOTICE_BOARD_BE.get(), pos, state);
    }

    public void registerNeed(UUID maidId, String maidName, BlockPos maidPos, NeedType type, long gameTime) {
        if (maidId == null || type == null) return;
        if (registeredNeeds.size() >= MAX_NEEDS && !registeredNeeds.containsKey(maidId)) {
            pruneExpired(gameTime);
            if (registeredNeeds.size() >= MAX_NEEDS) {
                return;
            }
        }
        registeredNeeds.put(maidId, new SupplyNeed(maidId, maidName, maidPos.immutable(), type, gameTime));
    }

    public void clearNeed(UUID maidId) {
        if (maidId != null) {
            registeredNeeds.remove(maidId);
        }
    }

    public Map<UUID, SupplyNeed> getActiveNeeds(long gameTime) {
        pruneExpired(gameTime);
        return Collections.unmodifiableMap(registeredNeeds);
    }

    private void pruneExpired(long gameTime) {
        registeredNeeds.entrySet().removeIf(e -> (gameTime - e.getValue().timestamp()) > NEED_EXPIRY_TICKS);
    }
}
