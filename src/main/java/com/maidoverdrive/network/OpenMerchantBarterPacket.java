package com.maidoverdrive.network;

import com.maidoverdrive.gui.ClientScreenOpener;
import com.maidoverdrive.util.MerchantBarterCatalog;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * S2C packet opening or refreshing the Merchant Barter GUI for a specific maid and offered item.
 */
public class OpenMerchantBarterPacket {
    public final int maidEntityId;
    public final String maidName;
    public final ResourceLocation inputItemId;
    public final String categoryId;
    public final List<MerchantBarterCatalog.BarterOffer> offers;

    public OpenMerchantBarterPacket(int maidEntityId, String maidName, ResourceLocation inputItemId,
                                    String categoryId, List<MerchantBarterCatalog.BarterOffer> offers) {
        this.maidEntityId = maidEntityId;
        this.maidName = maidName;
        this.inputItemId = inputItemId;
        this.categoryId = categoryId;
        this.offers = offers;
    }

    public static void encode(OpenMerchantBarterPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.maidEntityId);
        buf.writeUtf(msg.maidName, 64);
        buf.writeResourceLocation(msg.inputItemId);
        buf.writeUtf(msg.categoryId, 32);
        buf.writeVarInt(msg.offers.size());
        for (MerchantBarterCatalog.BarterOffer o : msg.offers) {
            buf.writeResourceLocation(o.outputItemId());
            buf.writeVarInt(o.inputCount());
            buf.writeVarInt(o.outputCount());
            buf.writeVarInt(o.remainingStock());
            buf.writeVarInt(o.maxStock());
        }
    }

    public static OpenMerchantBarterPacket decode(FriendlyByteBuf buf) {
        int maidId = buf.readVarInt();
        String name = buf.readUtf(64);
        ResourceLocation inId = buf.readResourceLocation();
        String cat = buf.readUtf(32);
        int count = Math.min(buf.readVarInt(), 10);
        List<MerchantBarterCatalog.BarterOffer> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new MerchantBarterCatalog.BarterOffer(
                    buf.readResourceLocation(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt()
            ));
        }
        return new OpenMerchantBarterPacket(maidId, name, inId, cat, list);
    }

    public static void handle(OpenMerchantBarterPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientScreenOpener.openMerchantBarter(msg)));
        ctx.get().setPacketHandled(true);
    }
}
