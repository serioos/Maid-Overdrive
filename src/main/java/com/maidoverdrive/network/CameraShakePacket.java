package com.maidoverdrive.network;

import com.maidoverdrive.client.CameraShakeHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** S2C: tilt and kick the camera after a (harmless) maid whack. */
public class CameraShakePacket {
    private final float strength;
    private final int ticks;

    public CameraShakePacket(float strength, int ticks) {
        this.strength = strength;
        this.ticks = ticks;
    }

    public static void encode(CameraShakePacket msg, FriendlyByteBuf buf) {
        buf.writeFloat(msg.strength);
        buf.writeVarInt(msg.ticks);
    }

    public static CameraShakePacket decode(FriendlyByteBuf buf) {
        return new CameraShakePacket(buf.readFloat(), buf.readVarInt());
    }

    public static void handle(CameraShakePacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CameraShakeHandler.start(msg.strength, msg.ticks)));
        ctx.setPacketHandled(true);
    }
}
