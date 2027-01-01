package com.maidoverdrive.client;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.block.NoticeBoardBlockEntity;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.SorterOutputEntry;
import com.maidoverdrive.data.BlockFilterData.StripMinerConfig;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.gui.WandRadialMenuScreen;
import com.maidoverdrive.item.MaidBindingWandItem;
import com.maidoverdrive.util.BlockFilterHelper;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.List;
import java.util.OptionalDouble;

@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class WandHighlightRenderer {
    private static final int RING_SEGMENTS = 36;
    private static final float[] RING_COS = new float[RING_SEGMENTS + 1];
    private static final float[] RING_SIN = new float[RING_SEGMENTS + 1];

    static {
        for (int i = 0; i <= RING_SEGMENTS; i++) {
            double angle = (2.0 * Math.PI * i) / RING_SEGMENTS;
            RING_COS[i] = (float) Math.cos(angle);
            RING_SIN[i] = (float) Math.sin(angle);
        }
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        if (!MaidOverdriveConfig.ENABLE_WAND_HIGHLIGHTING.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }
        ItemStack wandStack = player.getMainHandItem().getItem() instanceof MaidBindingWandItem
                ? player.getMainHandItem()
                : (player.getOffhandItem().getItem() instanceof MaidBindingWandItem ? player.getOffhandItem() : ItemStack.EMPTY);
        if (wandStack.isEmpty()) {
            return;
        }

        String previewMode = WandRadialMenuScreen.getHoveredPreviewTarget();
        if (previewMode == null) {
            previewMode = MaidBindingWandItem.getBindTargetStatic(wandStack);
        }

        int range = MaidOverdriveConfig.WAND_HIGHLIGHT_RANGE.get();
        AABB searchBox = player.getBoundingBox().inflate(range);
        List<EntityMaid> maids = mc.level.getEntitiesOfClass(EntityMaid.class, searchBox,
                m -> m.isAlive() && m.isOwnedBy(player));

        Vec3 camPos = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        poseStack.pushPose();
        try {
            poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
            VertexConsumer lines = bufferSource.getBuffer(OverlayRenderTypes.LINES_THROUGH_WALLS);

            float primaryAlpha = MaidBindingWandItem.TARGET_PRIMARY.equals(previewMode) ? 1.0f : 0.7f;
            float overflowAlpha = MaidBindingWandItem.TARGET_OVERFLOW.equals(previewMode) ? 1.0f : 0.7f;
            float quarryAlpha = MaidBindingWandItem.TARGET_QUARRY.equals(previewMode) ? 1.0f : 0.65f;

            for (EntityMaid maid : maids) {
                BlockFilterData data = BlockFilterHelper.getFilterData(maid);
                MaidSocialData social = MaidSocialData.get(maid);

                if (maid.isHomeModeEnable() && maid.hasRestriction()) {
                    BlockPos center = maid.getRestrictCenter();
                    int radius = BlockFilterHelper.getEffectiveWorkRadius(maid);
                    renderRadiusRing(poseStack, lines, center, radius, 0.25f, 0.75f, 1.0f, 0.65f);
                } else if (social.getFollowRadius() > 0) {
                    renderRadiusRing(poseStack, lines, player.blockPosition(), social.getFollowRadius(),
                            1.0f, 0.75f, 0.35f, 0.45f);
                }

                if (data.getLinkedChest().isPresent()) {
                    BlockPos p = data.getLinkedChest().get();
                    LevelRenderer.renderLineBox(poseStack, lines,
                            p.getX() - 0.02, p.getY() - 0.02, p.getZ() - 0.02,
                            p.getX() + 1.02, p.getY() + 1.02, p.getZ() + 1.02,
                            0.0f, 0.95f, 1.0f, primaryAlpha);
                }

                if (data.getOverflowChest().isPresent()) {
                    BlockPos p = data.getOverflowChest().get();
                    LevelRenderer.renderLineBox(poseStack, lines,
                            p.getX() - 0.02, p.getY() - 0.02, p.getZ() - 0.02,
                            p.getX() + 1.02, p.getY() + 1.02, p.getZ() + 1.02,
                            1.0f, 0.78f, 0.15f, overflowAlpha);
                }

                for (SorterOutputEntry entry : data.getSorterOutputs()) {
                    BlockPos p = entry.pos();
                    LevelRenderer.renderLineBox(poseStack, lines,
                            p.getX() - 0.02, p.getY() - 0.02, p.getZ() - 0.02,
                            p.getX() + 1.02, p.getY() + 1.02, p.getZ() + 1.02,
                            0.2f, 0.95f, 0.45f, overflowAlpha);
                }

                StripMinerConfig sm = data.getStripMinerConfig();
                if (sm.hasMarkedArea()) {
                    BlockPos c1 = sm.corner1().get();
                    BlockPos c2 = sm.corner2().get();
                    double minX = Math.min(c1.getX(), c2.getX());
                    double minY = Math.min(c1.getY(), c2.getY());
                    double minZ = Math.min(c1.getZ(), c2.getZ());
                    double maxX = Math.max(c1.getX(), c2.getX()) + 1.0;
                    double maxY = Math.max(c1.getY(), c2.getY()) + 1.0;
                    double maxZ = Math.max(c1.getZ(), c2.getZ()) + 1.0;
                    LevelRenderer.renderLineBox(poseStack, lines,
                            minX, minY, minZ, maxX, maxY, maxZ,
                            0.45f, 1.0f, 0.25f, quarryAlpha);
                }
            }

            // Nearby Household Notice Boards via chunk BE maps
            BlockPos pPos = player.blockPosition();
            int chunkRad = Math.min(4, (range >> 4) + 1);
            int pcx = pPos.getX() >> 4;
            int pcz = pPos.getZ() >> 4;
            for (int cx = pcx - chunkRad; cx <= pcx + chunkRad; cx++) {
                for (int cz = pcz - chunkRad; cz <= pcz + chunkRad; cz++) {
                    LevelChunk chunk = mc.level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    for (BlockEntity be : chunk.getBlockEntities().values()) {
                        if (be instanceof NoticeBoardBlockEntity) {
                            BlockPos bp = be.getBlockPos();
                            if (bp.closerThan(pPos, range)) {
                                LevelRenderer.renderLineBox(poseStack, lines,
                                        bp.getX() - 0.02, bp.getY() - 0.02, bp.getZ() - 0.02,
                                        bp.getX() + 1.02, bp.getY() + 1.02, bp.getZ() + 1.02,
                                        0.95f, 0.45f, 1.0f, 0.85f);
                            }
                        }
                    }
                }
            }

            bufferSource.endBatch(OverlayRenderTypes.LINES_THROUGH_WALLS);
        } finally {
            poseStack.popPose();
        }
    }

    private static void renderRadiusRing(PoseStack poseStack, VertexConsumer consumer,
                                         BlockPos center, int radius,
                                         float r, float g, float b, float a) {
        float cx = center.getX() + 0.5f;
        float cy = center.getY() + 0.15f;
        float cyUpper = cy + 2.0f;
        float cz = center.getZ() + 0.5f;
        Matrix4f pose = poseStack.last().pose();
        Matrix3f normal = poseStack.last().normal();

        for (int i = 0; i < RING_SEGMENTS; i++) {
            float x1 = cx + RING_COS[i] * radius;
            float z1 = cz + RING_SIN[i] * radius;
            float x2 = cx + RING_COS[i + 1] * radius;
            float z2 = cz + RING_SIN[i + 1] * radius;

            consumer.vertex(pose, x1, cy, z1).color(r, g, b, a).normal(normal, 0, 1, 0).endVertex();
            consumer.vertex(pose, x2, cy, z2).color(r, g, b, a).normal(normal, 0, 1, 0).endVertex();

            consumer.vertex(pose, x1, cyUpper, z1).color(r, g, b, a * 0.45f).normal(normal, 0, 1, 0).endVertex();
            consumer.vertex(pose, x2, cyUpper, z2).color(r, g, b, a * 0.45f).normal(normal, 0, 1, 0).endVertex();
        }
    }

    private static final class OverlayRenderTypes extends RenderType {
        private OverlayRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode,
                                   int bufferSize, boolean affectsCrumbling, boolean sortOnUpload,
                                   Runnable setupState, Runnable clearState) {
            super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setupState, clearState);
        }

        static final RenderType LINES_THROUGH_WALLS = RenderType.create(
                "maidoverdrive_lines_through_walls",
                DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES,
                256,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(RenderStateShard.RENDERTYPE_LINES_SHADER)
                        .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(2.0D)))
                        .setLayeringState(RenderStateShard.VIEW_OFFSET_Z_LAYERING)
                        .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                        .setOutputState(RenderStateShard.MAIN_TARGET)
                        .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                        .setCullState(RenderStateShard.NO_CULL)
                        .setDepthTestState(RenderStateShard.NO_DEPTH_TEST)
                        .createCompositeState(false)
        );
    }

    private WandHighlightRenderer() {}
}
