package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.ai.task.MaidCrafterTask;
import com.maidoverdrive.task.TaskCrafter;
import com.maidoverdrive.gui.ClientHouseholdHelper;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidJobLog;
import com.maidoverdrive.util.MaidSettings;
import com.maidoverdrive.util.MaidTrait;
import com.maidoverdrive.util.MaidStatusTracker;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Nameable;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** S2C: the owner's loaded maids, shown in the household menu. */
public class HouseholdReportPacket {
    public static final double RANGE = 96.0D;
    private static final int MAX_ENTRIES = 100;

    public record Entry(int entityId, Component name, Component job, Component rank, int total,
                        int distance, MaidStatus status, boolean autoDeposit, boolean autoAttack,
                        int homeRadius, int followRadius, boolean chatty,
                        Component chest, Component overflow, int today,
                        boolean stockSlot, int stock, Component missing, Component trait) {}

    private final List<Entry> entries;
    private final boolean refresh;

    private HouseholdReportPacket(List<Entry> entries, boolean refresh) {
        this.entries = entries;
        this.refresh = refresh;
    }

    public static void send(ServerPlayer player, boolean refresh) {
        List<EntityMaid> maids = player.level().getEntitiesOfClass(EntityMaid.class,
                player.getBoundingBox().inflate(RANGE), m -> m.isAlive() && m.isOwnedBy(player));
        maids.sort(Comparator.comparingDouble((EntityMaid m) -> m.distanceToSqr(player)));
        List<Entry> entries = new ArrayList<>();
        for (EntityMaid maid : maids.subList(0, Math.min(maids.size(), MAX_ENTRIES))) {
            BlockFilterData data = BlockFilterHelper.getFilterData(maid);
            int total = MaidJobLog.total(maid);
            entries.add(new Entry(maid.getId(), maid.getDisplayName(), maid.getTask().getName(),
                    MaidJobLog.rank(total), total, (int) maid.distanceTo(player),
                    MaidStatusTracker.getServerStatus(maid), data.isAutoDeposit(), data.isAutoAttack(),
                    data.getWorkRadius(), MaidSettings.followRadius(maid), MaidSettings.chatty(maid),
                    chestName(player, data.getLinkedChest()), chestName(player, data.getOverflowChest()),
                    MaidJobLog.today(maid),
                    TaskCrafter.UID.equals(maid.getTask().getUid()) && maid.isHomeModeEnable(),
                    MaidSettings.stockTarget(maid), MaidCrafterTask.missingFor(maid),
                    MaidTrait.of(maid).label()));
        }
        OverdriveNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new HouseholdReportPacket(entries, refresh));
    }

    /** A chest's anvil name if it has one, never loading chunks to find out. */
    private static Component chestName(ServerPlayer player, Optional<BlockPos> chest) {
        if (chest.isEmpty()) {
            return Component.translatable("gui.maidoverdrive.household.no_chest");
        }
        if (!player.level().isLoaded(chest.get())) {
            return Component.translatable("gui.maidoverdrive.household.far_chest");
        }
        return player.level().getBlockEntity(chest.get()) instanceof Nameable named
                ? named.getDisplayName()
                : Component.translatable("gui.maidoverdrive.household.missing_chest");
    }

    public static void encode(HouseholdReportPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.refresh);
        buf.writeVarInt(msg.entries.size());
        for (Entry e : msg.entries) {
            buf.writeVarInt(e.entityId());
            buf.writeComponent(e.name());
            buf.writeComponent(e.job());
            buf.writeComponent(e.rank());
            buf.writeVarInt(e.total());
            buf.writeVarInt(e.distance());
            buf.writeEnum(e.status());
            buf.writeBoolean(e.autoDeposit());
            buf.writeBoolean(e.autoAttack());
            buf.writeVarInt(e.homeRadius());
            buf.writeVarInt(e.followRadius());
            buf.writeBoolean(e.chatty());
            buf.writeComponent(e.chest());
            buf.writeComponent(e.overflow());
            buf.writeVarInt(e.today());
            buf.writeBoolean(e.stockSlot());
            buf.writeVarInt(e.stock());
            buf.writeComponent(e.missing());
            buf.writeComponent(e.trait());
        }
    }

    public static HouseholdReportPacket decode(FriendlyByteBuf buf) {
        boolean refresh = buf.readBoolean();
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_ENTRIES) {
            throw new DecoderException("Household report size " + size + " is out of range");
        }
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            entries.add(new Entry(buf.readVarInt(), buf.readComponent(), buf.readComponent(),
                    buf.readComponent(), buf.readVarInt(), buf.readVarInt(),
                    buf.readEnum(MaidStatus.class), buf.readBoolean(), buf.readBoolean(),
                    buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                    buf.readComponent(), buf.readComponent(), buf.readVarInt(),
                    buf.readBoolean(), buf.readVarInt(), buf.readComponent(),
                    buf.readComponent()));
        }
        return new HouseholdReportPacket(entries, refresh);
    }

    public static void handle(HouseholdReportPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientHouseholdHelper.show(msg.entries, msg.refresh)));
        ctx.setPacketHandled(true);
    }
}
