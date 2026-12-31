package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.inventory.container.config.MaidConfigContainer;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.util.BlockFilterHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * C2S packet sent when the player toggles the per-maid Auto-Attack setting
 * in Touhou Little Maid's Maid Config tab.
 */
public class ToggleAutoAttackPacket {
    private static final double MAX_SYNC_DISTANCE_SQ = 16.0D * 16.0D;

    private final int maidEntityId;
    private final boolean enabled;

    public ToggleAutoAttackPacket(int maidEntityId, boolean enabled) {
        this.maidEntityId = maidEntityId;
        this.enabled = enabled;
    }

    public static void encode(ToggleAutoAttackPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.maidEntityId);
        buf.writeBoolean(msg.enabled);
    }

    public static ToggleAutoAttackPacket decode(FriendlyByteBuf buf) {
        int id = buf.readInt();
        boolean enabled = buf.readBoolean();
        return new ToggleAutoAttackPacket(id, enabled);
    }

    public static void handle(ToggleAutoAttackPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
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
            boolean hasOpenConfig = sender.containerMenu instanceof MaidConfigContainer c
                    && c.getMaid() == maid;
            if (!hasOpenConfig && sender.distanceToSqr(maid) > MAX_SYNC_DISTANCE_SQ) {
                return;
            }
            BlockFilterData current = BlockFilterHelper.getFilterData(maid);
            maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, current.withAutoAttack(msg.enabled));
        });
        ctx.setPacketHandled(true);
    }
}
