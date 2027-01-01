package com.maidoverdrive.network;

import com.maidoverdrive.gui.ClientScreenOpener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class OpenFoodPickerPacket {
    private final int maidEntityId;
    private final String maidName;

    public OpenFoodPickerPacket(int maidEntityId, String maidName) {
        this.maidEntityId = maidEntityId;
        this.maidName = maidName != null ? maidName : "Maid";
    }

    public static void encode(OpenFoodPickerPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.maidEntityId);
        buf.writeUtf(msg.maidName, 64);
    }

    public static OpenFoodPickerPacket decode(FriendlyByteBuf buf) {
        return new OpenFoodPickerPacket(buf.readInt(), buf.readUtf(64));
    }

    public static void handle(OpenFoodPickerPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientScreenOpener.openFoodPicker(msg.maidEntityId, msg.maidName)));
        ctx.setPacketHandled(true);
    }
}
