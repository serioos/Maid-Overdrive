package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.block.NoticeBoardBlockEntity;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.network.SyncMaidStatusPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.network.PacketDistributor;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks per-maid runtime status indicators, syncs them to tracking clients (respecting LOD),
 * emits personality-flavored TLM speech alerts, and registers supply needs on nearby Notice Boards
 * for zero-scan Steward coordination.
 */
public final class MaidStatusTracker {
    private static final int MAX_CACHE_ENTRIES = 1024;
    private static final Map<UUID, MaidStatus> SERVER_STATUS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_HINT_TIME = new ConcurrentHashMap<>();
    private static final Map<Integer, MaidStatus> CLIENT_STATUS = new ConcurrentHashMap<>();

    public static void setStatus(EntityMaid maid, MaidStatus status) {
        if (maid == null || maid.level().isClientSide) {
            return;
        }
        if (SERVER_STATUS.size() > MAX_CACHE_ENTRIES) {
            evictQuarter(SERVER_STATUS);
        }
        if (LAST_HINT_TIME.size() > MAX_CACHE_ENTRIES) {
            evictQuarter(LAST_HINT_TIME);
        }
        MaidStatus prev = SERVER_STATUS.getOrDefault(maid.getUUID(), MaidStatus.NONE);
        if (prev != status) {
            if (status == MaidStatus.NONE) {
                SERVER_STATUS.remove(maid.getUUID());
            } else {
                SERVER_STATUS.put(maid.getUUID(), status);
            }
            // Only send client status bubble sync packet when a player is within cosmetic LOD
            if (!(maid.level() instanceof ServerLevel sl) || MaidAiPerformanceTracker.isWithinCosmeticLod(sl, maid)) {
                OverdriveNetwork.CHANNEL.send(
                        PacketDistributor.TRACKING_ENTITY.with(() -> maid),
                        new SyncMaidStatusPacket(maid.getId(), status)
                );
            }
            // Zero-scan Steward Notice Board registration
            if (maid.level() instanceof ServerLevel sl) {
                syncNeedToNearbyNoticeBoard(sl, maid, status);
            }
        }

        if (status != MaidStatus.NONE && MaidOverdriveConfig.ENABLE_STATUS_ACTIONBAR_HINTS.get()) {
            long now = maid.level().getGameTime();
            long cooldownTicks = MaidOverdriveConfig.STATUS_HINT_COOLDOWN_SECONDS.get() * 20L;
            long last = LAST_HINT_TIME.getOrDefault(maid.getUUID(), -cooldownTicks);
            if (now - last >= cooldownTicks) {
                LivingEntity owner = maid.getOwner();
                if (owner instanceof ServerPlayer player
                        && player.level() == maid.level()
                        && player.distanceToSqr(maid) <= 48.0D * 48.0D) {
                    LAST_HINT_TIME.put(maid.getUUID(), now);
                    player.displayClientMessage(status.getHintMessage(maid.getDisplayName()), true);
                    if (MaidOverdriveConfig.ENABLE_SOCIAL_SYSTEMS.get()) {
                        MaidSpeechHelper.sayPersonalityStatusAlert(maid, status);
                    }
                }
            }
        }
    }

    private static void syncNeedToNearbyNoticeBoard(ServerLevel level, EntityMaid maid, MaidStatus status) {
        NoticeBoardBlockEntity.NeedType need = mapStatusToNeed(status);
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        int radius = Math.max(16, BlockFilterHelper.getEffectiveWorkRadius(maid));
        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof NoticeBoardBlockEntity board && board.getBlockPos().closerThan(center, radius)) {
                        if (need == null) {
                            board.clearNeed(maid.getUUID());
                        } else {
                            board.registerNeed(maid.getUUID(), maid.getDisplayName().getString(),
                                    maid.blockPosition(), need, level.getGameTime());
                        }
                        return;
                    }
                }
            }
        }
    }

    private static NoticeBoardBlockEntity.NeedType mapStatusToNeed(MaidStatus status) {
        if (status == null) return null;
        return switch (status) {
            case TOOL_LOW, NO_TOOL -> NoticeBoardBlockEntity.NeedType.LOW_TOOL;
            case NO_SUPPLIES -> NoticeBoardBlockEntity.NeedType.NEEDS_TORCHES;
            case INVENTORY_FULL -> NoticeBoardBlockEntity.NeedType.INVENTORY_FULL;
            default -> null;
        };
    }

    public static void clearStatus(EntityMaid maid) {
        setStatus(maid, MaidStatus.NONE);
    }

    public static MaidStatus getServerStatus(EntityMaid maid) {
        return SERVER_STATUS.getOrDefault(maid.getUUID(), MaidStatus.NONE);
    }

    public static void removeMaid(UUID maidId) {
        SERVER_STATUS.remove(maidId);
        LAST_HINT_TIME.remove(maidId);
    }

    public static void clearServerCaches() {
        SERVER_STATUS.clear();
        LAST_HINT_TIME.clear();
    }

    public static void setClientStatus(int entityId, MaidStatus status) {
        if (CLIENT_STATUS.size() > MAX_CACHE_ENTRIES) {
            evictQuarter(CLIENT_STATUS);
        }
        if (status == null || status == MaidStatus.NONE) {
            CLIENT_STATUS.remove(entityId);
        } else {
            CLIENT_STATUS.put(entityId, status);
        }
    }

    public static MaidStatus getClientStatus(int entityId) {
        return CLIENT_STATUS.getOrDefault(entityId, MaidStatus.NONE);
    }

    public static void clearClientCache() {
        CLIENT_STATUS.clear();
    }

    private static <K, V> void evictQuarter(Map<K, V> map) {
        int toRemove = Math.max(1, map.size() / 4);
        Iterator<K> it = map.keySet().iterator();
        while (it.hasNext() && toRemove-- > 0) {
            it.next();
            it.remove();
        }
    }

    private MaidStatusTracker() {}
}
