package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.RancherConfig;
import com.maidoverdrive.data.BlockFilterData.SorterOutputEntry;
import com.maidoverdrive.data.BlockFilterData.StripMinerConfig;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.gui.BlockFilterConfigContainer;
import com.maidoverdrive.util.BlockFilterHelper;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;
import java.util.function.Supplier;

/**
 * Sent from the client Task Config GUI / Block Picker to update a maid's BlockFilterData on the server.
 * Enforces strict decode bounds, ownership + distance/menu checks, coordinate sanity, and server config limits.
 */
public class SyncBlockFilterPacket {
    private static final int MAX_PROFILES = 32;
    private static final int MAX_ENTRIES_PER_LIST = 2048;
    private static final int MAX_TOTAL_ENTRIES = 4096;
    private static final double MAX_SYNC_DISTANCE_SQ = 16.0D * 16.0D;
    private static final double MAX_BIND_COORD_DISTANCE_SQ = 512.0D * 512.0D;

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
        int remainingBudget = MAX_TOTAL_ENTRIES;
        for (Map.Entry<String, TaskFilterProfile> e : profiles.entrySet()) {
            if (written++ >= mapCount) break;
            buf.writeUtf(e.getKey(), 128);
            TaskFilterProfile p = e.getValue();
            buf.writeBoolean(p.isWhitelist());
            buf.writeBoolean(p.isVeinMode());
            buf.writeBoolean(p.isAutoReplant());
            int wlLimit = Math.min(MAX_ENTRIES_PER_LIST, remainingBudget);
            int wlWritten = writeStringList(buf, p.getWhitelistEntries(), wlLimit);
            remainingBudget = Math.max(0, remainingBudget - wlWritten);
            int blLimit = Math.min(MAX_ENTRIES_PER_LIST, remainingBudget);
            int blWritten = writeStringList(buf, p.getBlacklistEntries(), blLimit);
            remainingBudget = Math.max(0, remainingBudget - blWritten);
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
        buf.writeOptional(sm.tunnelOrigin(), FriendlyByteBuf::writeBlockPos);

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
        buf.writeBoolean(d.isAutoAttack());
    }

    private static int writeStringList(FriendlyByteBuf buf, List<String> list, int limit) {
        int count = Math.min(list.size(), Math.max(0, limit));
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            buf.writeUtf(list.get(i), 128);
        }
        return count;
    }

    private static List<String> readStringList(FriendlyByteBuf buf, int limit, int[] remainingTotal) {
        int size = buf.readVarInt();
        if (size < 0 || size > limit) {
            throw new DecoderException("List size " + size + " exceeds limit " + limit);
        }
        if (remainingTotal != null) {
            if (size > remainingTotal[0]) {
                throw new DecoderException("Total filter entry count exceeds packet budget " + MAX_TOTAL_ENTRIES);
            }
            remainingTotal[0] -= size;
        }
        List<String> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            list.add(buf.readUtf(128));
        }
        return list;
    }

    public static SyncBlockFilterPacket decode(FriendlyByteBuf buf) {
        int id = buf.readInt();
        int mapSize = buf.readVarInt();
        if (mapSize < 0 || mapSize > MAX_PROFILES) {
            throw new DecoderException("Profile map size " + mapSize + " exceeds limit " + MAX_PROFILES);
        }
        int[] remainingTotal = new int[]{MAX_TOTAL_ENTRIES};
        Map<String, TaskFilterProfile> profiles = new LinkedHashMap<>(mapSize);
        for (int i = 0; i < mapSize; i++) {
            String key = buf.readUtf(128);
            boolean wl = buf.readBoolean();
            boolean vein = buf.readBoolean();
            boolean replant = buf.readBoolean();
            List<String> wlEntries = readStringList(buf, MAX_ENTRIES_PER_LIST, remainingTotal);
            List<String> blEntries = readStringList(buf, MAX_ENTRIES_PER_LIST, remainingTotal);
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
        Optional<BlockPos> tunnelOrigin = buf.readOptional(FriendlyByteBuf::readBlockPos);
        StripMinerConfig sm = new StripMinerConfig(c1, c2, tunnelDir, bridgeHazards, quarryMode, tunnelOrigin);

        int mobCap = Math.max(4, Math.min(64, buf.readVarInt()));
        int keepCount = Math.max(2, Math.min(Math.min(32, mobCap), buf.readVarInt()));
        boolean butcherMode = buf.readBoolean();
        boolean shearSheep = buf.readBoolean();
        boolean milkCows = buf.readBoolean();
        RancherConfig rc = new RancherConfig(mobCap, keepCount, butcherMode, shearSheep, milkCows);

        int outSize = buf.readVarInt();
        if (outSize < 0 || outSize > BlockFilterData.MAX_SORTER_OUTPUTS) {
            throw new DecoderException("Sorter output count " + outSize + " exceeds limit " + BlockFilterData.MAX_SORTER_OUTPUTS);
        }
        List<SorterOutputEntry> outputs = new ArrayList<>(outSize);
        for (int i = 0; i < outSize; i++) {
            BlockPos pos = buf.readBlockPos();
            String filter = buf.readUtf(256);
            outputs.add(new SorterOutputEntry(pos, filter));
        }

        List<String> crafterRecipes = readStringList(buf, BlockFilterData.MAX_CRAFTER_RECIPES, null);
        List<String> traderTargets = readStringList(buf, BlockFilterData.MAX_TRADER_TARGETS, null);
        boolean autoAttack = buf.readBoolean();

        BlockFilterData data = new BlockFilterData(
                profiles, chest, autoDeposit, workRadius,
                overflowChest, useAdjacentOverflow,
                sm, rc, outputs, crafterRecipes, traderTargets, autoAttack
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
            if (!(entity instanceof EntityMaid maid) || !maid.isOwnedBy(sender)) {
                return;
            }
            boolean hasOpenMenu = sender.containerMenu instanceof BlockFilterConfigContainer c
                    && c.getMaid() == maid;
            if (!hasOpenMenu && sender.distanceToSqr(maid) > MAX_SYNC_DISTANCE_SQ) {
                return;
            }

            BlockFilterData sanitized = sanitizeForServer(maid, msg.data);
            maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, sanitized);
            BlockFilterHelper.syncHomeRadius(maid);
        });
        ctx.setPacketHandled(true);
    }

    private static BlockFilterData sanitizeForServer(EntityMaid maid, BlockFilterData raw) {
        Level level = maid.level();
        BlockPos maidPos = maid.blockPosition();

        // Keep only valid ResourceLocation profile keys and registered filter entries
        Map<String, TaskFilterProfile> validProfiles = new LinkedHashMap<>();
        for (Map.Entry<String, TaskFilterProfile> e : raw.getProfiles().entrySet()) {
            if (ResourceLocation.tryParse(e.getKey()) != null) {
                TaskFilterProfile p = e.getValue();
                List<String> wl = sanitizeFilterEntries(p.getWhitelistEntries());
                List<String> bl = sanitizeFilterEntries(p.getBlacklistEntries());
                validProfiles.put(e.getKey(), new TaskFilterProfile(p.isWhitelist(), p.isVeinMode(), p.isAutoReplant(), wl, bl));
            }
        }

        Optional<BlockPos> chest = validatePos(level, maidPos, raw.getLinkedChest());
        Optional<BlockPos> overflow = validatePos(level, maidPos, raw.getOverflowChest());

        StripMinerConfig rawSm = raw.getStripMinerConfig();
        Optional<BlockPos> c1 = validatePos(level, maidPos, rawSm.corner1());
        Optional<BlockPos> c2 = validatePos(level, maidPos, rawSm.corner2());
        Optional<BlockPos> origin = validatePos(level, maidPos, rawSm.tunnelOrigin());
        StripMinerConfig sm = new StripMinerConfig(c1, c2, rawSm.tunnelDirection(), rawSm.bridgeHazards(),
                rawSm.quarryMode() && c1.isPresent() && c2.isPresent(), origin);

        int maxSorterOutputs = Math.max(1, MaidOverdriveConfig.SORTER_MAX_OUTPUT_CHESTS.get());
        List<SorterOutputEntry> validOutputs = new ArrayList<>();
        for (SorterOutputEntry entry : raw.getSorterOutputs()) {
            if (validOutputs.size() >= maxSorterOutputs) break;
            if (isValidPos(level, maidPos, entry.pos())) {
                validOutputs.add(entry);
            }
        }

        int maxCrafterRecipes = Math.max(1, MaidOverdriveConfig.CRAFTER_MAX_RECIPES.get());
        List<String> validRecipes = new ArrayList<>();
        for (String r : raw.getCrafterRecipes()) {
            if (validRecipes.size() >= maxCrafterRecipes) break;
            if (r == null) continue;
            ResourceLocation rl = ResourceLocation.tryParse(r.trim());
            if (rl != null && (ForgeRegistries.ITEMS.containsKey(rl) || level.getRecipeManager().byKey(rl).isPresent())) {
                validRecipes.add(rl.toString());
            }
        }

        List<String> validTraderTargets = new ArrayList<>();
        for (String t : raw.getTraderTargets()) {
            if (validTraderTargets.size() >= BlockFilterData.MAX_TRADER_TARGETS) break;
            if (t == null) continue;
            ResourceLocation rl = ResourceLocation.tryParse(t.trim());
            if (rl != null && ForgeRegistries.ITEMS.containsKey(rl)) {
                validTraderTargets.add(rl.toString());
            }
        }

        return new BlockFilterData(
                validProfiles,
                chest,
                raw.isAutoDeposit(),
                raw.getWorkRadius(),
                overflow,
                raw.isUseAdjacentOverflow(),
                sm,
                raw.getRancherConfig(),
                validOutputs,
                validRecipes,
                validTraderTargets,
                raw.isAutoAttack()
        );
    }

    private static Optional<BlockPos> validatePos(Level level, BlockPos maidPos, Optional<BlockPos> posOpt) {
        return posOpt.filter(p -> isValidPos(level, maidPos, p));
    }

    private static List<String> sanitizeFilterEntries(List<String> entries) {
        List<String> valid = new ArrayList<>(entries.size());
        for (String raw : entries) {
            if (raw == null) continue;
            String s = raw.trim().toLowerCase(Locale.ROOT);
            if (s.isEmpty()) continue;
            if (s.startsWith("#")) {
                if (ResourceLocation.tryParse(s.substring(1)) != null) {
                    valid.add(s);
                }
            } else if (s.startsWith("@")) {
                if (s.length() > 1 && ResourceLocation.isValidNamespace(s.substring(1))) {
                    valid.add(s);
                }
            } else {
                ResourceLocation rl = ResourceLocation.tryParse(s);
                if (rl != null && (ForgeRegistries.BLOCKS.containsKey(rl) || ForgeRegistries.ITEMS.containsKey(rl))) {
                    valid.add(rl.toString());
                }
            }
        }
        return valid;
    }

    private static boolean isValidPos(Level level, BlockPos maidPos, BlockPos pos) {
        if (pos == null) return false;
        if (pos.getY() < level.getMinBuildHeight() || pos.getY() > level.getMaxBuildHeight()) {
            return false;
        }
        return pos.distSqr(maidPos) <= MAX_BIND_COORD_DISTANCE_SQ;
    }
}
