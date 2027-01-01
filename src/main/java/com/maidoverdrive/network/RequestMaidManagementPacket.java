package com.maidoverdrive.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * C2S one-shot request to query owned maids within 96 blocks and open the Wand Maid Management Menu.
 */
public class RequestMaidManagementPacket {
    private final boolean openActivityTab;

    public RequestMaidManagementPacket(boolean openActivityTab) {
        this.openActivityTab = openActivityTab;
    }

    public static void encode(RequestMaidManagementPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.openActivityTab);
    }

    public static RequestMaidManagementPacket decode(FriendlyByteBuf buf) {
        return new RequestMaidManagementPacket(buf.readBoolean());
    }

    public static void handle(RequestMaidManagementPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player != null && player.level() instanceof ServerLevel serverLevel) {
                OpenMaidManagementPacket.sendToPlayer(player, serverLevel, msg.openActivityTab);
            }
        });
        ctx.setPacketHandled(true);
    }
}
