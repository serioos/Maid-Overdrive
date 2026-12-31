package com.maidoverdrive.network;

import com.maidoverdrive.gui.ClientChestFilterHelper;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * S2C packet sent when a player left-clicks a storage container with the Maid Binding Wand,
 * carrying that container's current filter list to open the visual block/item picker menu.
 */
public class OpenChestFilterPacket {
    public static final int MAX_ITEMS = 2048;

    private final BlockPos chestPos;
    private final List<String> filterItems;

    public OpenChestFilterPacket(BlockPos chestPos, List<String> filterItems) {
        this.chestPos = chestPos.immutable();
        this.filterItems = filterItems != null ? List.copyOf(filterItems) : List.of();
    }

    public static void encode(OpenChestFilterPacket msg, FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.chestPos);
        int count = Math.min(msg.filterItems.size(), MAX_ITEMS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            buf.writeUtf(msg.filterItems.get(i), 128);
        }
    }

    public static OpenChestFilterPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_ITEMS) {
            throw new DecoderException("Chest filter item count " + size + " exceeds limit " + MAX_ITEMS);
        }
        List<String> items = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            items.add(buf.readUtf(128));
        }
        return new OpenChestFilterPacket(pos, items);
    }

    public static void handle(OpenChestFilterPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientChestFilterHelper.openChestFilterScreen(msg.chestPos, msg.filterItems)));
        ctx.setPacketHandled(true);
    }
}
