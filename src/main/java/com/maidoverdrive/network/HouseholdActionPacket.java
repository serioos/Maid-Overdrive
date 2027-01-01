package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.util.BlockFilterHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** C2S: a button pressed in the household menu. */
public class HouseholdActionPacket {
    public enum Action { FIND, TOGGLE_DEPOSIT, TOGGLE_ATTACK }

    private final int maidEntityId;
    private final Action action;

    public HouseholdActionPacket(int maidEntityId, Action action) {
        this.maidEntityId = maidEntityId;
        this.action = action;
    }

    public static void encode(HouseholdActionPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.maidEntityId);
        buf.writeEnum(msg.action);
    }

    public static HouseholdActionPacket decode(FriendlyByteBuf buf) {
        return new HouseholdActionPacket(buf.readVarInt(), buf.readEnum(Action.class));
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
            maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, msg.action == Action.TOGGLE_DEPOSIT
                    ? data.withAutoDeposit(!data.isAutoDeposit())
                    : data.withAutoAttack(!data.isAutoAttack()));
            HouseholdReportPacket.send(sender, true);
        });
        ctx.setPacketHandled(true);
    }
}
