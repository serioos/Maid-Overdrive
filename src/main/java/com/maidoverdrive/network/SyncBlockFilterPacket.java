package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;

import java.util.*;
import java.util.function.Supplier;

/**
 * Sent from the client Task Config GUI / Block Picker to update a maid's BlockFilterData on the server.
 * Symmetric encode/decode limits guarantee large Select All lists never corrupt the packet buffer.
 */
public class SyncBlockFilterPacket {
    private static final int MAX_PROFILES = 32;
    private static final int MAX_ENTRIES_PER_LIST = 4096;

    private final int maidEntityId;
    private final Map<String, TaskFilterProfile> profiles;
    private final Optional<BlockPos> linkedChest;
    private final boolean autoDeposit;
    private final int workRadius;

    public SyncBlockFilterPacket(int maidEntityId, BlockFilterData data) {
        this(maidEntityId, data.getProfiles(), data.getLinkedChest(), data.isAutoDeposit(), data.getWorkRadius());
    }

    public SyncBlockFilterPacket(int maidEntityId, Map<String, TaskFilterProfile> profiles,
                                 Optional<BlockPos> linkedChest, boolean autoDeposit, int workRadius) {
        this.maidEntityId = maidEntityId;
        this.profiles = profiles;
        this.linkedChest = linkedChest;
        this.autoDeposit = autoDeposit;
        this.workRadius = Math.max(0, Math.min(workRadius, BlockFilterData.MAX_WORK_RADIUS));
    }

    public static void encode(SyncBlockFilterPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.maidEntityId);
        int mapCount = Math.min(msg.profiles.size(), MAX_PROFILES);
        buf.writeVarInt(mapCount);
        int written = 0;
        for (Map.Entry<String, TaskFilterProfile> e : msg.profiles.entrySet()) {
            if (written++ >= mapCount) break;
            buf.writeUtf(e.getKey(), 128);
            TaskFilterProfile p = e.getValue();
            buf.writeBoolean(p.isWhitelist());
            buf.writeBoolean(p.isVeinMode());
            buf.writeBoolean(p.isAutoReplant());
            writeStringList(buf, p.getWhitelistEntries());
            writeStringList(buf, p.getBlacklistEntries());
        }
        buf.writeOptional(msg.linkedChest, FriendlyByteBuf::writeBlockPos);
        buf.writeBoolean(msg.autoDeposit);
        buf.writeVarInt(msg.workRadius);
    }

    private static void writeStringList(FriendlyByteBuf buf, List<String> list) {
        int count = Math.min(list.size(), MAX_ENTRIES_PER_LIST);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            buf.writeUtf(list.get(i), 128);
        }
    }

    private static List<String> readStringList(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        int safeSize = Math.max(0, Math.min(size, MAX_ENTRIES_PER_LIST));
        List<String> list = new ArrayList<>(safeSize);
        for (int i = 0; i < safeSize; i++) {
            list.add(buf.readUtf(128));
        }
        return list;
    }

    public static SyncBlockFilterPacket decode(FriendlyByteBuf buf) {
        int id = buf.readInt();
        int mapSize = Math.max(0, Math.min(buf.readVarInt(), MAX_PROFILES));
        Map<String, TaskFilterProfile> profiles = new LinkedHashMap<>(mapSize);
        for (int i = 0; i < mapSize; i++) {
            String key = buf.readUtf(128);
            boolean wl = buf.readBoolean();
            boolean vein = buf.readBoolean();
            boolean replant = buf.readBoolean();
            List<String> wlEntries = readStringList(buf);
            List<String> blEntries = readStringList(buf);
            profiles.put(key, new TaskFilterProfile(wl, vein, replant, wlEntries, blEntries));
        }
        Optional<BlockPos> chest = buf.readOptional(FriendlyByteBuf::readBlockPos);
        boolean autoDeposit = buf.readBoolean();
        int workRadius = Math.max(0, Math.min(buf.readVarInt(), BlockFilterData.MAX_WORK_RADIUS));
        return new SyncBlockFilterPacket(id, profiles, chest, autoDeposit, workRadius);
    }

    public static void handle(SyncBlockFilterPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender == null || OverdriveTaskDataKeys.BLOCK_FILTER == null) {
                return;
            }
            Entity entity = sender.level().getEntity(msg.maidEntityId);
            if (entity instanceof EntityMaid maid && maid.isOwnedBy(sender)) {
                BlockFilterData updated = new BlockFilterData(msg.profiles, msg.linkedChest, msg.autoDeposit, msg.workRadius);
                maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, updated);
                if (maid.isHomeModeEnable() && maid.hasRestriction()) {
                    int targetRadius = updated.getWorkRadius() > 0 ? updated.getWorkRadius() : 16;
                    maid.restrictTo(maid.getRestrictCenter(), targetRadius);
                }
            }
        });
        ctx.setPacketHandled(true);
    }
}
