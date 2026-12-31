package com.maidoverdrive.network;

import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.util.MaidStatusTracker;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * S2C packet syncing a maid's active idle/pause status for floating status bubbles.
 */
public class SyncMaidStatusPacket {
    private final int maidEntityId;
    private final MaidStatus status;

    public SyncMaidStatusPacket(int maidEntityId, MaidStatus status) {
        this.maidEntityId = maidEntityId;
        this.status = status != null ? status : MaidStatus.NONE;
    }

    public static void encode(SyncMaidStatusPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.maidEntityId);
        buf.writeVarInt(msg.status.ordinal());
    }

    public static SyncMaidStatusPacket decode(FriendlyByteBuf buf) {
        int id = buf.readInt();
        MaidStatus status = MaidStatus.fromOrdinal(buf.readVarInt());
        return new SyncMaidStatusPacket(id, status);
    }

    public static void handle(SyncMaidStatusPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> MaidStatusTracker.setClientStatus(msg.maidEntityId, msg.status));
        ctx.setPacketHandled(true);
    }
}
