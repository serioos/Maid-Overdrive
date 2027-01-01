package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.*;
import com.maidoverdrive.gui.ClientScreenOpener;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidAiPerformanceTracker;
import com.maidoverdrive.util.MaidStatusTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * S2C packet carrying snapshots of all player-owned maids within 96 blocks plus
 * Household Activity Feed and Chronicle entries to populate the Wand Maid Management Menu.
 */
public class OpenMaidManagementPacket {
    public static final double QUERY_RADIUS = 96.0D;

    public record MaidSnapshot(
            int entityId,
            String name,
            String taskId,
            float health,
            float maxHealth,
            int favorabilityLevel,
            int favorabilityPoints,
            String personalityId,
            String aiStateId,
            String statusId,
            double distance,
            boolean homeMode,
            boolean sitting,
            int workRadius,
            int followRadius,
            boolean autoAttack,
            boolean relayEnabled,
            Optional<BlockPos> linkedChest,
            Optional<BlockPos> overflowChest,
            int sorterOutputCount,
            BlockPos pos
    ) {}

    private final boolean openActivityTab;
    private final List<MaidSnapshot> maids;
    private final List<String> activityLines;
    private final List<String> chronicleLines;
    private final long[] stats; // logs, ores, repaired, sorted, trash, trades

    public OpenMaidManagementPacket(boolean openActivityTab,
                                    List<MaidSnapshot> maids,
                                    List<String> activityLines,
                                    List<String> chronicleLines,
                                    long[] stats) {
        this.openActivityTab = openActivityTab;
        this.maids = maids;
        this.activityLines = activityLines;
        this.chronicleLines = chronicleLines;
        this.stats = stats;
    }

    public boolean isOpenActivityTab() { return openActivityTab; }
    public List<MaidSnapshot> getMaids() { return maids; }
    public List<String> getActivityLines() { return activityLines; }
    public List<String> getChronicleLines() { return chronicleLines; }
    public long[] getStats() { return stats; }

    public static void sendToPlayer(ServerPlayer player, ServerLevel level, boolean openActivityTab) {
        AABB box = player.getBoundingBox().inflate(QUERY_RADIUS);
        List<EntityMaid> found = level.getEntitiesOfClass(EntityMaid.class, box,
                m -> m.isAlive() && m.isOwnedBy(player));

        List<MaidSnapshot> snapshots = new ArrayList<>(found.size());
        for (EntityMaid maid : found) {
            BlockFilterData filterData = BlockFilterHelper.getFilterData(maid);
            MaidSocialData socialData = MaidSocialData.get(maid);
            MaidPersonality personality = MaidSocialData.getPersonality(maid);
            MaidAiPerformanceTracker.AiState aiState = MaidAiPerformanceTracker.getAiState(maid);
            MaidStatus status = MaidStatusTracker.getServerStatus(maid);

            snapshots.add(new MaidSnapshot(
                    maid.getId(),
                    maid.getDisplayName().getString(),
                    maid.getTask().getUid().toString(),
                    maid.getHealth(),
                    maid.getMaxHealth(),
                    maid.getFavorabilityManager().getLevel(),
                    maid.getFavorability(),
                    personality.getId(),
                    aiState.getId(),
                    status.name(),
                    Math.sqrt(maid.distanceToSqr(player)),
                    maid.isHomeModeEnable(),
                    maid.isMaidInSittingPose(),
                    filterData.getWorkRadius(),
                    socialData.getFollowRadius(),
                    filterData.isAutoAttack(),
                    socialData.isRelayEnabled(),
                    filterData.getLinkedChest(),
                    filterData.getOverflowChest(),
                    filterData.getSorterOutputs().size(),
                    maid.blockPosition()
            ));
        }

        HouseholdSavedData hData = HouseholdSavedData.get(level);
        List<String> activity = new ArrayList<>();
        List<HouseholdSavedData.ActivityEntry> actList = hData.getActivityFeed();
        for (int i = actList.size() - 1; i >= 0; i--) {
            HouseholdSavedData.ActivityEntry e = actList.get(i);
            activity.add(e.maidName() + ": " + e.message());
        }

        List<String> chronicle = new ArrayList<>();
        List<HouseholdSavedData.ChronicleEntry> chList = hData.getChronicle();
        for (int i = chList.size() - 1; i >= 0; i--) {
            HouseholdSavedData.ChronicleEntry e = chList.get(i);
            chronicle.add("[" + e.category().toUpperCase() + "] " + e.text());
        }

        long[] stats = new long[]{
                hData.getLogsFelled(),
                hData.getOresMined(),
                hData.getBlocksRepaired(),
                hData.getItemsSorted(),
                hData.getTrashCleaned(),
                hData.getTradesCompleted()
        };

        OverdriveNetwork.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new OpenMaidManagementPacket(openActivityTab, snapshots, activity, chronicle, stats)
        );
    }

    public static void encode(OpenMaidManagementPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.openActivityTab);
        buf.writeVarInt(msg.maids.size());
        for (MaidSnapshot m : msg.maids) {
            buf.writeInt(m.entityId());
            buf.writeUtf(m.name(), 64);
            buf.writeUtf(m.taskId(), 128);
            buf.writeFloat(m.health());
            buf.writeFloat(m.maxHealth());
            buf.writeVarInt(m.favorabilityLevel());
            buf.writeVarInt(m.favorabilityPoints());
            buf.writeUtf(m.personalityId(), 32);
            buf.writeUtf(m.aiStateId(), 32);
            buf.writeUtf(m.statusId(), 32);
            buf.writeDouble(m.distance());
            buf.writeBoolean(m.homeMode());
            buf.writeBoolean(m.sitting());
            buf.writeVarInt(m.workRadius());
            buf.writeVarInt(m.followRadius());
            buf.writeBoolean(m.autoAttack());
            buf.writeBoolean(m.relayEnabled());
            buf.writeOptional(m.linkedChest(), FriendlyByteBuf::writeBlockPos);
            buf.writeOptional(m.overflowChest(), FriendlyByteBuf::writeBlockPos);
            buf.writeVarInt(m.sorterOutputCount());
            buf.writeBlockPos(m.pos());
        }
        buf.writeVarInt(msg.activityLines.size());
        for (String line : msg.activityLines) {
            buf.writeUtf(line, 256);
        }
        buf.writeVarInt(msg.chronicleLines.size());
        for (String line : msg.chronicleLines) {
            buf.writeUtf(line, 256);
        }
        for (int i = 0; i < 6; i++) {
            buf.writeVarLong(i < msg.stats.length ? msg.stats[i] : 0L);
        }
    }

    public static OpenMaidManagementPacket decode(FriendlyByteBuf buf) {
        boolean openActivity = buf.readBoolean();
        int count = Math.min(buf.readVarInt(), 256);
        List<MaidSnapshot> maids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            maids.add(new MaidSnapshot(
                    buf.readInt(),
                    buf.readUtf(64),
                    buf.readUtf(128),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readUtf(32),
                    buf.readUtf(32),
                    buf.readUtf(32),
                    buf.readDouble(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readOptional(FriendlyByteBuf::readBlockPos),
                    buf.readOptional(FriendlyByteBuf::readBlockPos),
                    buf.readVarInt(),
                    buf.readBlockPos()
            ));
        }
        int actCount = Math.min(buf.readVarInt(), 64);
        List<String> activity = new ArrayList<>(actCount);
        for (int i = 0; i < actCount; i++) {
            activity.add(buf.readUtf(256));
        }
        int chCount = Math.min(buf.readVarInt(), 64);
        List<String> chronicle = new ArrayList<>(chCount);
        for (int i = 0; i < chCount; i++) {
            chronicle.add(buf.readUtf(256));
        }
        long[] stats = new long[6];
        for (int i = 0; i < 6; i++) {
            stats[i] = buf.readVarLong();
        }
        return new OpenMaidManagementPacket(openActivity, maids, activity, chronicle, stats);
    }

    public static void handle(OpenMaidManagementPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientScreenOpener.openMaidManagement(msg)));
        ctx.setPacketHandled(true);
    }
}
