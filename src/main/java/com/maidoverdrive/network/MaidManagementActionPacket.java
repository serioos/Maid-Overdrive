package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.MaidPersonality;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.gui.BlockFilterConfigContainer;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidAiPerformanceTracker;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkHooks;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * C2S packet executing remote management actions from the Wand Maid Management Menu:
 * rename, task switch, home/follow radii, auto-attack, relay toggle, personality cycle,
 * locate (Glowing 10s), safe summon, clear chests, open remote config GUI, and batch actions.
 */
public class MaidManagementActionPacket {
    public enum Action {
        TOGGLE_HOME_MODE,
        TOGGLE_SIT,
        TOGGLE_AUTO_ATTACK,
        TOGGLE_RELAY,
        SET_WORK_RADIUS,
        SET_FOLLOW_RADIUS,
        CYCLE_TASK,
        CYCLE_PERSONALITY,
        RENAME,
        LOCATE,
        SUMMON,
        CLEAR_PRIMARY_CHEST,
        CLEAR_OVERFLOW_CHEST,
        OPEN_REMOTE_CONFIG,
        BATCH_PAUSE_ALL,
        BATCH_RESUME_ALL,
        BATCH_SUMMON_IDLE
    }

    private final int maidEntityId;
    private final Action action;
    private final int intValue;
    private final String strValue;

    public MaidManagementActionPacket(int maidEntityId, Action action, int intValue, String strValue) {
        this.maidEntityId = maidEntityId;
        this.action = action;
        this.intValue = intValue;
        this.strValue = strValue != null ? strValue : "";
    }

    public static void encode(MaidManagementActionPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.maidEntityId);
        buf.writeEnum(msg.action);
        buf.writeVarInt(msg.intValue);
        buf.writeUtf(msg.strValue, 64);
    }

    public static MaidManagementActionPacket decode(FriendlyByteBuf buf) {
        return new MaidManagementActionPacket(
                buf.readInt(),
                buf.readEnum(Action.class),
                buf.readVarInt(),
                buf.readUtf(64)
        );
    }

    public static void handle(MaidManagementActionPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null || !(player.level() instanceof ServerLevel level)) return;

            if (msg.action == Action.BATCH_PAUSE_ALL || msg.action == Action.BATCH_RESUME_ALL || msg.action == Action.BATCH_SUMMON_IDLE) {
                handleBatch(player, level, msg.action);
                OpenMaidManagementPacket.sendToPlayer(player, level, false);
                return;
            }

            Entity entity = level.getEntity(msg.maidEntityId);
            if (!(entity instanceof EntityMaid maid) || !maid.isAlive() || !maid.isOwnedBy(player)) {
                return;
            }
            if (maid.distanceToSqr(player) > (OpenMaidManagementPacket.QUERY_RADIUS + 8.0D) * (OpenMaidManagementPacket.QUERY_RADIUS + 8.0D)) {
                return;
            }

            MaidAiPerformanceTracker.wakeUp(maid);
            BlockFilterData filterData = BlockFilterHelper.getFilterData(maid);
            MaidSocialData socialData = MaidSocialData.get(maid);

            switch (msg.action) {
                case TOGGLE_HOME_MODE -> {
                    maid.setHomeModeEnable(!maid.isHomeModeEnable());
                    BlockFilterHelper.syncHomeRadius(maid);
                }
                case TOGGLE_SIT -> maid.setInSittingPose(!maid.isMaidInSittingPose());
                case TOGGLE_AUTO_ATTACK -> {
                    if (OverdriveTaskDataKeys.BLOCK_FILTER != null) {
                        maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER,
                                filterData.withAutoAttack(!filterData.isAutoAttack()));
                    }
                }
                case TOGGLE_RELAY -> MaidSocialData.save(maid, socialData.withRelayEnabled(!socialData.isRelayEnabled()));
                case SET_WORK_RADIUS -> {
                    if (OverdriveTaskDataKeys.BLOCK_FILTER != null) {
                        int clamped = Math.max(0, Math.min(BlockFilterData.MAX_WORK_RADIUS, msg.intValue));
                        maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, filterData.withWorkRadius(clamped));
                        BlockFilterHelper.syncHomeRadius(maid);
                    }
                }
                case SET_FOLLOW_RADIUS -> {
                    int clamped = Math.max(0, Math.min(MaidSocialData.MAX_FOLLOW_RADIUS, msg.intValue));
                    MaidSocialData.save(maid, socialData.withFollowRadius(clamped));
                }
                case CYCLE_TASK -> {
                    List<IMaidTask> tasks = TaskManager.getNotHiddenTaskList(maid);
                    if (!tasks.isEmpty()) {
                        ResourceLocation curId = maid.getTask().getUid();
                        int curIdx = 0;
                        for (int i = 0; i < tasks.size(); i++) {
                            if (tasks.get(i).getUid().equals(curId)) {
                                curIdx = i;
                                break;
                            }
                        }
                        int nextIdx = Math.floorMod(curIdx + (msg.intValue == 0 ? 1 : msg.intValue), tasks.size());
                        maid.setTask(tasks.get(nextIdx));
                    }
                }
                case CYCLE_PERSONALITY -> {
                    MaidPersonality next = MaidSocialData.getPersonality(maid).next();
                    MaidSocialData.save(maid, socialData.withPersonality(next));
                }
                case RENAME -> {
                    String trimmed = msg.strValue.trim();
                    if (trimmed.isEmpty()) {
                        maid.setCustomName(null);
                    } else {
                        maid.setCustomName(Component.literal(trimmed));
                    }
                }
                case LOCATE -> {
                    maid.addEffect(new MobEffectInstance(MobEffects.GLOWING, 200, 0, false, false));
                    BlockPos p = maid.blockPosition();
                    player.displayClientMessage(
                            Component.translatable("message.maidoverdrive.manage.located",
                                    maid.getDisplayName(), p.getX(), p.getY(), p.getZ())
                                    .withStyle(ChatFormatting.AQUA),
                            true);
                }
                case SUMMON -> {
                    if (summonSafelyNear(level, maid, player)) {
                        player.displayClientMessage(
                                Component.translatable("message.maidoverdrive.manage.summoned", maid.getDisplayName())
                                        .withStyle(ChatFormatting.GREEN),
                                true);
                    } else {
                        player.displayClientMessage(
                                Component.translatable("message.maidoverdrive.manage.summon_failed", maid.getDisplayName())
                                        .withStyle(ChatFormatting.RED),
                                true);
                    }
                }
                case CLEAR_PRIMARY_CHEST -> {
                    if (OverdriveTaskDataKeys.BLOCK_FILTER != null) {
                        maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, filterData.withLinkedChest(Optional.empty()));
                    }
                }
                case CLEAR_OVERFLOW_CHEST -> {
                    if (OverdriveTaskDataKeys.BLOCK_FILTER != null) {
                        maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, filterData.withOverflowChest(Optional.empty()));
                    }
                }
                case OPEN_REMOTE_CONFIG -> {
                    final int entityId = maid.getId();
                    NetworkHooks.openScreen(player, new MenuProvider() {
                        @Override
                        public Component getDisplayName() {
                            return Component.translatable("gui.maidoverdrive.filter.title");
                        }

                        @Override
                        public AbstractContainerMenu createMenu(int index, Inventory inv, Player p) {
                            return new BlockFilterConfigContainer(index, inv, entityId);
                        }
                    }, buf -> buf.writeInt(entityId));
                    return; // Do not reopen management screen
                }
                default -> {}
            }

            OpenMaidManagementPacket.sendToPlayer(player, level, false);
        });
        ctx.setPacketHandled(true);
    }

    private static void handleBatch(ServerPlayer player, ServerLevel level, Action action) {
        AABB box = player.getBoundingBox().inflate(OpenMaidManagementPacket.QUERY_RADIUS);
        List<EntityMaid> maids = level.getEntitiesOfClass(EntityMaid.class, box,
                m -> m.isAlive() && m.isOwnedBy(player));
        int count = 0;
        for (EntityMaid maid : maids) {
            if (action == Action.BATCH_PAUSE_ALL) {
                maid.setInSittingPose(true);
                count++;
            } else if (action == Action.BATCH_RESUME_ALL) {
                maid.setInSittingPose(false);
                MaidAiPerformanceTracker.wakeUp(maid);
                count++;
            } else if (action == Action.BATCH_SUMMON_IDLE) {
                if (maid.getTask().getUid().equals(TaskManager.getIdleTask().getUid())
                        || MaidAiPerformanceTracker.getAiState(maid) == MaidAiPerformanceTracker.AiState.SMART_SLEEP) {
                    if (summonSafelyNear(level, maid, player)) {
                        count++;
                    }
                }
            }
        }
        player.displayClientMessage(
                Component.translatable("message.maidoverdrive.manage.batch_done", count)
                        .withStyle(ChatFormatting.AQUA),
                true);
    }

    /**
     * Finds a verified safe, breathable 2-block-tall spot near player (solid floor, non-solid feet/head, no lava/fire).
     */
    public static boolean summonSafelyNear(ServerLevel level, EntityMaid maid, ServerPlayer player) {
        BlockPos origin = player.blockPosition();
        for (int r = 1; r <= 4; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    for (int dy = -2; dy <= 2; dy++) {
                        BlockPos candidate = origin.offset(dx, dy, dz);
                        if (isSafeTeleportSpot(level, candidate)) {
                            maid.setInSittingPose(false);
                            maid.getNavigation().stop();
                            maid.teleportTo(candidate.getX() + 0.5, candidate.getY(), candidate.getZ() + 0.5);
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static boolean isSafeTeleportSpot(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        BlockState floor = level.getBlockState(pos.below());
        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(pos.above());
        if (!floor.blocksMotion()) return false;
        if (feet.blocksMotion() || head.blocksMotion()) return false;
        if (feet.getFluidState().is(Fluids.LAVA) || feet.getFluidState().is(Fluids.FLOWING_LAVA)) return false;
        if (floor.getFluidState().is(Fluids.LAVA) || floor.getFluidState().is(Fluids.FLOWING_LAVA)) return false;
        return true;
    }
}
