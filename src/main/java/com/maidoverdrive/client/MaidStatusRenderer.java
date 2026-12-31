package com.maidoverdrive.client;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.util.MaidStatusTracker;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * Renders a tiny floating status bubble above a maid's head whenever she pauses due to a full
 * inventory, low-durability tool, full chest, or missing supplies.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MaidStatusRenderer {

    @SubscribeEvent
    public static void onRenderLivingPost(RenderLivingEvent.Post<?, ?> event) {
        if (!MaidOverdriveConfig.ENABLE_STATUS_BUBBLES.get()) {
            return;
        }
        if (!(event.getEntity() instanceof EntityMaid maid)) {
            return;
        }
        MaidStatus status = MaidStatusTracker.getClientStatus(maid.getId());
        if (status == MaidStatus.NONE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || maid.distanceToSqr(mc.player) > 32.0D * 32.0D) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int packedLight = event.getPackedLight();
        Font font = mc.font;

        Component label = status.getShortLabel();
        float yOffset = maid.getBbHeight() + 0.65F;

        poseStack.pushPose();
        try {
            poseStack.translate(0.0D, yOffset, 0.0D);
            poseStack.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            poseStack.scale(-0.022F, -0.022F, 0.022F);

            Matrix4f matrix = poseStack.last().pose();
            float textX = -font.width(label) / 2.0F;
            int bgColor = 0xAA181A22;

            font.drawInBatch(label, textX, 0.0F, status.getColor(), false,
                    matrix, buffer, Font.DisplayMode.SEE_THROUGH, bgColor, packedLight);
            font.drawInBatch(label, textX, 0.0F, status.getColor(), false,
                    matrix, buffer, Font.DisplayMode.NORMAL, 0, packedLight);
        } finally {
            poseStack.popPose();
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        MaidStatusTracker.clearClientCache();
    }

    private MaidStatusRenderer() {}
}
