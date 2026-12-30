package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Sent from the client Task Config GUI to update a maid's BlockFilterData on the server.
 */
public class SyncBlockFilterPacket {
    private final int maidEntityId;
    private final boolean whitelist;
    private final boolean veinMode;
    private final boolean autoReplant;
    private final List<String> entries;
    private final Optional<BlockPos> linkedChest;

    public SyncBlockFilterPacket(int maidEntityId, BlockFilterData data) {
        this(maidEntityId, data.isWhitelist(), data.isVeinMode(), data.isAutoReplant(),
                data.getEntries(), data.getLinkedChest());
    }

    public SyncBlockFilterPacket(int maidEntityId, boolean whitelist, boolean veinMode,
                                 boolean autoReplant, List<String> entries, Optional<BlockPos> linkedChest) {
        this.maidEntityId = maidEntityId;
        this.whitelist = whitelist;
        this.veinMode = veinMode;
        this.autoReplant = autoReplant;
        this.entries = entries;
        this.linkedChest = linkedChest;
    }

    public static void encode(SyncBlockFilterPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.maidEntityId);
        buf.writeBoolean(msg.whitelist);
        buf.writeBoolean(msg.veinMode);
        buf.writeBoolean(msg.autoReplant);
        buf.writeVarInt(msg.entries.size());
        for (String s : msg.entries) {
            buf.writeUtf(s, 128);
        }
        buf.writeOptional(msg.linkedChest, FriendlyByteBuf::writeBlockPos);
    }

    public static SyncBlockFilterPacket decode(FriendlyByteBuf buf) {
        int id = buf.readInt();
        boolean whitelist = buf.readBoolean();
        boolean veinMode = buf.readBoolean();
        boolean autoReplant = buf.readBoolean();
        int size = Math.min(buf.readVarInt(), 128);
        List<String> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            entries.add(buf.readUtf(128));
        }
        Optional<BlockPos> chest = buf.readOptional(FriendlyByteBuf::readBlockPos);
        return new SyncBlockFilterPacket(id, whitelist, veinMode, autoReplant, entries, chest);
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
                BlockFilterData updated = new BlockFilterData(
                        msg.whitelist, msg.veinMode, msg.autoReplant, msg.entries, msg.linkedChest);
                maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, updated);
            }
        });
        ctx.setPacketHandled(true);
    }
}
