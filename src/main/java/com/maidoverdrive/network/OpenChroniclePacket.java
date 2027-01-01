package com.maidoverdrive.network;

import com.maidoverdrive.gui.ClientScreenOpener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public class OpenChroniclePacket {
    private final List<String> lines;
    private final long[] stats;

    public OpenChroniclePacket(List<String> lines, long[] stats) {
        this.lines = lines;
        this.stats = stats;
    }

    public static void encode(OpenChroniclePacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.lines.size());
        for (String s : msg.lines) {
            buf.writeUtf(s, 256);
        }
        for (int i = 0; i < 6; i++) {
            buf.writeVarLong(i < msg.stats.length ? msg.stats[i] : 0L);
        }
    }

    public static OpenChroniclePacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 64);
        List<String> lines = new ArrayList<>(n);
        for (int i = 0; i < n; i++) lines.add(buf.readUtf(256));
        long[] stats = new long[6];
        for (int i = 0; i < 6; i++) stats[i] = buf.readVarLong();
        return new OpenChroniclePacket(lines, stats);
    }

    public static void handle(OpenChroniclePacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientScreenOpener.openChronicle(msg.lines, msg.stats)));
        ctx.setPacketHandled(true);
    }
}
