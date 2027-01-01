package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.event.ChestLinkEvents;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidSettings;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** C2S: a button pressed in the household menu. */
public class HouseholdActionPacket {
    public enum Action { FIND, TOGGLE_DEPOSIT, TOGGLE_ATTACK, TOGGLE_CHAT, SET_HOME, SET_FOLLOW, LINK_CHEST, LINK_OVERFLOW, SET_STOCK }

    private final int maidEntityId;
    private final Action action;
    private final int value;

    public HouseholdActionPacket(int maidEntityId, Action action) {
        this(maidEntityId, action, 0);
    }

    public HouseholdActionPacket(int maidEntityId, Action action, int value) {
        this.maidEntityId = maidEntityId;
        this.action = action;
        this.value = value;
    }

    public static void encode(HouseholdActionPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.maidEntityId);
        buf.writeEnum(msg.action);
        buf.writeVarInt(msg.value);
    }

    public static HouseholdActionPacket decode(FriendlyByteBuf buf) {
        return new HouseholdActionPacket(buf.readVarInt(), buf.readEnum(Action.class), buf.readVarInt());
    }

    public static void handle(HouseholdActionPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender == null || OverdriveTaskDataKeys.BLOCK_FILTER == null) {
                return;
            }
            Entity entity = sender.level().getEntity(msg.maidEntityId);
            double limit = HouseholdReportPacket.RANGE * 2.0D;
            if (!(entity instanceof EntityMaid maid) || !maid.isOwnedBy(sender)
                    || sender.distanceToSqr(maid) > limit * limit) {
                return;
            }
            if (msg.action == Action.FIND) {
                maid.addEffect(new MobEffectInstance(MobEffects.GLOWING, 200, 0, false, false));
                return;
            }
            BlockFilterData data = BlockFilterHelper.getFilterData(maid);
            switch (msg.action) {
                case TOGGLE_DEPOSIT -> maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER,
                        data.withAutoDeposit(!data.isAutoDeposit()));
                case TOGGLE_ATTACK -> maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER,
                        data.withAutoAttack(!data.isAutoAttack()));
                case TOGGLE_CHAT -> MaidSettings.toggleChatty(maid);
                case SET_FOLLOW -> MaidSettings.setFollowRadius(maid, msg.value);
                case SET_HOME -> {
                    BlockFilterData changed = data.withWorkRadius(msg.value);
                    maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, changed);
                    if (maid.isHomeModeEnable() && maid.hasRestriction()) {
                        if (changed.getWorkRadius() > 0) {
                            maid.restrictTo(maid.getRestrictCenter(), changed.getWorkRadius());
                        } else {
                            maid.getSchedulePos().restrictTo(maid);
                        }
                    }
                }
                case LINK_CHEST -> ChestLinkEvents.begin(sender, maid, false);
                case LINK_OVERFLOW -> ChestLinkEvents.begin(sender, maid, true);
                case SET_STOCK -> MaidSettings.setStockTarget(maid, msg.value);
                default -> { }
            }
            HouseholdReportPacket.send(sender, true);
        });
        ctx.setPacketHandled(true);
    }
}
