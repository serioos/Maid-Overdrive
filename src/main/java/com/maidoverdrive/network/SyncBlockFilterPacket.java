package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.RancherConfig;
import com.maidoverdrive.data.BlockFilterData.SorterOutputEntry;
import com.maidoverdrive.data.BlockFilterData.StripMinerConfig;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;

import java.util.*;
import java.util.function.Supplier;

/**
 * Sent from the client Task Config GUI / Block Picker to update a maid's BlockFilterData on the server.
 * Symmetric encode/decode limits guarantee large Select All lists never corrupt the packet buffer.
 */
public class SyncBlockFilterPacket {
    private static final int MAX_PROFILES = 32;
    private static final int MAX_ENTRIES_PER_LIST = 4096;

    private final int maidEntityId;
    private final BlockFilterData data;

    public SyncBlockFilterPacket(int maidEntityId, BlockFilterData data) {
        this.maidEntityId = maidEntityId;
        this.data = data;
    }

    public static void encode(SyncBlockFilterPacket msg, FriendlyByteBuf buf) {
        BlockFilterData d = msg.data;
        buf.writeInt(msg.maidEntityId);

        Map<String, TaskFilterProfile> profiles = d.getProfiles();
        int mapCount = Math.min(profiles.size(), MAX_PROFILES);
        buf.writeVarInt(mapCount);
        int written = 0;
        for (Map.Entry<String, TaskFilterProfile> e : profiles.entrySet()) {
            if (written++ >= mapCount) break;
            buf.writeUtf(e.getKey(), 128);
            TaskFilterProfile p = e.getValue();
            buf.writeBoolean(p.isWhitelist());
            buf.writeBoolean(p.isVeinMode());
            buf.writeBoolean(p.isAutoReplant());
            writeStringList(buf, p.getWhitelistEntries(), MAX_ENTRIES_PER_LIST);
            writeStringList(buf, p.getBlacklistEntries(), MAX_ENTRIES_PER_LIST);
        }

        buf.writeOptional(d.getLinkedChest(), FriendlyByteBuf::writeBlockPos);
        buf.writeBoolean(d.isAutoDeposit());
        buf.writeVarInt(d.getWorkRadius());

        // Overflow settings
        buf.writeOptional(d.getOverflowChest(), FriendlyByteBuf::writeBlockPos);
        buf.writeBoolean(d.isUseAdjacentOverflow());

        // Strip-Miner settings
        StripMinerConfig sm = d.getStripMinerConfig();
        buf.writeOptional(sm.corner1(), FriendlyByteBuf::writeBlockPos);
        buf.writeOptional(sm.corner2(), FriendlyByteBuf::writeBlockPos);
        buf.writeVarInt(sm.tunnelDirection());
        buf.writeBoolean(sm.bridgeHazards());
        buf.writeBoolean(sm.quarryMode());

        // Rancher settings
        RancherConfig rc = d.getRancherConfig();
        buf.writeVarInt(rc.mobCap());
        buf.writeVarInt(rc.keepCount());
        buf.writeBoolean(rc.butcherMode());
        buf.writeBoolean(rc.shearSheep());
        buf.writeBoolean(rc.milkCows());

        // Sorter outputs
        List<SorterOutputEntry> outputs = d.getSorterOutputs();
        int outCount = Math.min(outputs.size(), BlockFilterData.MAX_SORTER_OUTPUTS);
        buf.writeVarInt(outCount);
        for (int i = 0; i < outCount; i++) {
            SorterOutputEntry entry = outputs.get(i);
            buf.writeBlockPos(entry.pos());
            buf.writeUtf(entry.filter(), 256);
        }

        // Crafter recipes & Trader targets
        writeStringList(buf, d.getCrafterRecipes(), BlockFilterData.MAX_CRAFTER_RECIPES);
        writeStringList(buf, d.getTraderTargets(), BlockFilterData.MAX_TRADER_TARGETS);
    }

    private static void writeStringList(FriendlyByteBuf buf, List<String> list, int limit) {
        int count = Math.min(list.size(), limit);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            buf.writeUtf(list.get(i), 128);
        }
    }

    private static List<String> readStringList(FriendlyByteBuf buf, int limit) {
        int size = buf.readVarInt();
        int safeSize = Math.max(0, Math.min(size, limit));
        List<String> list = new ArrayList<>(safeSize);
        for (int i = 0; i < safeSize; i++) {
            list.add(buf.readUtf(128));
        }
        return list;
    }

    public static SyncBlockFilterPacket decode(FriendlyByteBuf buf) {
        int id = buf.readInt();
        int mapSize = Math.max(0, Math.min(buf.readVarInt(), MAX_PROFILES));
        Map<String, TaskFilterProfile> profiles = new LinkedHashMap<>(mapSize);
        for (int i = 0; i < mapSize; i++) {
            String key = buf.readUtf(128);
            boolean wl = buf.readBoolean();
            boolean vein = buf.readBoolean();
            boolean replant = buf.readBoolean();
            List<String> wlEntries = readStringList(buf, MAX_ENTRIES_PER_LIST);
            List<String> blEntries = readStringList(buf, MAX_ENTRIES_PER_LIST);
            profiles.put(key, new TaskFilterProfile(wl, vein, replant, wlEntries, blEntries));
        }

        Optional<BlockPos> chest = buf.readOptional(FriendlyByteBuf::readBlockPos);
        boolean autoDeposit = buf.readBoolean();
        int workRadius = Math.max(0, Math.min(buf.readVarInt(), BlockFilterData.MAX_WORK_RADIUS));

        Optional<BlockPos> overflowChest = buf.readOptional(FriendlyByteBuf::readBlockPos);
        boolean useAdjacentOverflow = buf.readBoolean();

        Optional<BlockPos> c1 = buf.readOptional(FriendlyByteBuf::readBlockPos);
        Optional<BlockPos> c2 = buf.readOptional(FriendlyByteBuf::readBlockPos);
        int tunnelDir = Math.floorMod(buf.readVarInt(), 4);
        boolean bridgeHazards = buf.readBoolean();
        boolean quarryMode = buf.readBoolean();
        StripMinerConfig sm = new StripMinerConfig(c1, c2, tunnelDir, bridgeHazards, quarryMode);

        int mobCap = Math.max(4, Math.min(64, buf.readVarInt()));
        int keepCount = Math.max(2, Math.min(Math.min(32, mobCap), buf.readVarInt()));
        boolean butcherMode = buf.readBoolean();
        boolean shearSheep = buf.readBoolean();
        boolean milkCows = buf.readBoolean();
        RancherConfig rc = new RancherConfig(mobCap, keepCount, butcherMode, shearSheep, milkCows);

        int outSize = Math.max(0, Math.min(buf.readVarInt(), BlockFilterData.MAX_SORTER_OUTPUTS));
        List<SorterOutputEntry> outputs = new ArrayList<>(outSize);
        for (int i = 0; i < outSize; i++) {
            BlockPos pos = buf.readBlockPos();
            String filter = buf.readUtf(256);
            outputs.add(new SorterOutputEntry(pos, filter));
        }

        List<String> crafterRecipes = readStringList(buf, BlockFilterData.MAX_CRAFTER_RECIPES);
        List<String> traderTargets = readStringList(buf, BlockFilterData.MAX_TRADER_TARGETS);

        BlockFilterData data = new BlockFilterData(
                profiles, chest, autoDeposit, workRadius,
                overflowChest, useAdjacentOverflow,
                sm, rc, outputs, crafterRecipes, traderTargets
        );
        return new SyncBlockFilterPacket(id, data);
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
                maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, msg.data);
                if (maid.isHomeModeEnable() && maid.hasRestriction()) {
                    int targetRadius = msg.data.getWorkRadius() > 0 ? msg.data.getWorkRadius() : 16;
                    maid.restrictTo(maid.getRestrictCenter(), targetRadius);
                }
            }
        });
        ctx.setPacketHandled(true);
    }
}
