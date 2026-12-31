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
 * carrying that container's current filter list and its current inventory item IDs to open
 * the visual block/item picker menu.
 */
public class OpenChestFilterPacket {
    public static final int MAX_ITEMS = 2048;

    private final BlockPos chestPos;
    private final List<String> filterItems;
    private final List<String> chestContents;

    public OpenChestFilterPacket(BlockPos chestPos, List<String> filterItems) {
        this(chestPos, filterItems, List.of());
    }

    public OpenChestFilterPacket(BlockPos chestPos, List<String> filterItems, List<String> chestContents) {
        this.chestPos = chestPos.immutable();
        this.filterItems = filterItems != null ? List.copyOf(filterItems) : List.of();
        this.chestContents = chestContents != null ? List.copyOf(chestContents) : List.of();
    }

    public static void encode(OpenChestFilterPacket msg, FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.chestPos);
        writeStringList(buf, msg.filterItems);
        writeStringList(buf, msg.chestContents);
    }

    private static void writeStringList(FriendlyByteBuf buf, List<String> list) {
        int count = Math.min(list.size(), MAX_ITEMS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            buf.writeUtf(list.get(i), 128);
        }
    }

    private static List<String> readStringList(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_ITEMS) {
            throw new DecoderException("Chest filter item count " + size + " exceeds limit " + MAX_ITEMS);
        }
        List<String> items = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            items.add(buf.readUtf(128));
        }
        return items;
    }

    public static OpenChestFilterPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        List<String> filterItems = readStringList(buf);
        List<String> chestContents = readStringList(buf);
        return new OpenChestFilterPacket(pos, filterItems, chestContents);
    }

    public static void handle(OpenChestFilterPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientChestFilterHelper.openChestFilterScreen(msg.chestPos, msg.filterItems, msg.chestContents)));
        ctx.setPacketHandled(true);
    }
}
