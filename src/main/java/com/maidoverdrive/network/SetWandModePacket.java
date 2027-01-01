package com.maidoverdrive.network;

import com.maidoverdrive.item.MaidBindingWandItem;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * C2S packet sent when a player picks a mode from the Wand Radial Menu.
 */
public class SetWandModePacket {
    private final String bindTarget;

    public SetWandModePacket(String bindTarget) {
        this.bindTarget = bindTarget != null ? bindTarget : MaidBindingWandItem.TARGET_PRIMARY;
    }

    public static void encode(SetWandModePacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.bindTarget, 32);
    }

    public static SetWandModePacket decode(FriendlyByteBuf buf) {
        return new SetWandModePacket(buf.readUtf(32));
    }

    public static void handle(SetWandModePacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null) return;
            ItemStack stack = player.getItemInHand(InteractionHand.MAIN_HAND);
            if (!(stack.getItem() instanceof MaidBindingWandItem)) {
                stack = player.getItemInHand(InteractionHand.OFF_HAND);
            }
            if (!(stack.getItem() instanceof MaidBindingWandItem)) {
                return;
            }
            String valid = MaidBindingWandItem.sanitizeBindTarget(msg.bindTarget);
            MaidBindingWandItem.setBindTarget(stack, valid);
            player.displayClientMessage(
                    Component.translatable("message.maidoverdrive.wand.target." + valid)
                            .withStyle(ChatFormatting.LIGHT_PURPLE),
                    true);
        });
        ctx.setPacketHandled(true);
    }
}
