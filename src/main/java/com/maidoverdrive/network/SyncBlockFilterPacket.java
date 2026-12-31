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
 */
public class SyncBlockFilterPacket {
    private final int maidEntityId;
    private final Map<String, TaskFilterProfile> profiles;
    private final Optional<BlockPos> linkedChest;

    public SyncBlockFilterPacket(int maidEntityId, BlockFilterData data) {
        this(maidEntityId, data.getProfiles(), data.getLinkedChest());
    }

    public SyncBlockFilterPacket(int maidEntityId, Map<String, TaskFilterProfile> profiles,
                                 Optional<BlockPos> linkedChest) {
        this.maidEntityId = maidEntityId;
        this.profiles = profiles;
        this.linkedChest = linkedChest;
    }

    public static void encode(SyncBlockFilterPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.maidEntityId);
        buf.writeVarInt(msg.profiles.size());
        for (Map.Entry<String, TaskFilterProfile> e : msg.profiles.entrySet()) {
            buf.writeUtf(e.getKey(), 128);
            TaskFilterProfile p = e.getValue();
            buf.writeBoolean(p.isWhitelist());
            buf.writeBoolean(p.isVeinMode());
            buf.writeBoolean(p.isAutoReplant());
            writeStringList(buf, p.getWhitelistEntries());
            writeStringList(buf, p.getBlacklistEntries());
        }
        buf.writeOptional(msg.linkedChest, FriendlyByteBuf::writeBlockPos);
    }

    private static void writeStringList(FriendlyByteBuf buf, List<String> list) {
        buf.writeVarInt(list.size());
        for (String s : list) {
            buf.writeUtf(s, 128);
        }
    }

    private static List<String> readStringList(FriendlyByteBuf buf) {
        int size = Math.min(buf.readVarInt(), 512);
        List<String> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            list.add(buf.readUtf(128));
        }
        return list;
    }

    public static SyncBlockFilterPacket decode(FriendlyByteBuf buf) {
        int id = buf.readInt();
        int mapSize = Math.min(buf.readVarInt(), 32);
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
        return new SyncBlockFilterPacket(id, profiles, chest);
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
                BlockFilterData updated = new BlockFilterData(msg.profiles, msg.linkedChest);
                maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, updated);
            }
        });
        ctx.setPacketHandled(true);
    }
}
