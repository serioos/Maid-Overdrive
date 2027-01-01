package com.maidoverdrive.gui;

import com.maidoverdrive.item.MaidBindingWandItem;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.network.SetWandModePacket;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Zero-TPS-cost client radial wheel for switching Maid Binding Wand modes.
 * Triggered by Shift + Right Click in empty air.
 */
@OnlyIn(Dist.CLIENT)
public class WandRadialMenuScreen extends Screen {
    private static volatile String hoveredPreviewTarget = null;

    public record RadialSlice(String targetId, Component title, Component desc, ItemStack icon, int color) {}

    private static final RadialSlice[] SLICES = new RadialSlice[]{
            new RadialSlice(MaidBindingWandItem.TARGET_PRIMARY,
                    Component.translatable("gui.maidoverdrive.radial.primary"),
                    Component.translatable("gui.maidoverdrive.radial.primary.desc"),
                    new ItemStack(Items.CHEST), 0xFF00E5FF),
            new RadialSlice(MaidBindingWandItem.TARGET_OVERFLOW,
                    Component.translatable("gui.maidoverdrive.radial.overflow"),
                    Component.translatable("gui.maidoverdrive.radial.overflow.desc"),
                    new ItemStack(Items.ENDER_CHEST), 0xFFFFC825),
            new RadialSlice(MaidBindingWandItem.TARGET_QUARRY,
                    Component.translatable("gui.maidoverdrive.radial.quarry"),
                    Component.translatable("gui.maidoverdrive.radial.quarry.desc"),
                    new ItemStack(Items.IRON_PICKAXE), 0xFF73FF40),
            new RadialSlice(MaidBindingWandItem.TARGET_CHEST_FILTER,
                    Component.translatable("gui.maidoverdrive.radial.chest_filter"),
                    Component.translatable("gui.maidoverdrive.radial.chest_filter.desc"),
                    new ItemStack(Items.HOPPER), 0xFFE066FF)
    };

    private static final int DEAD_ZONE_RADIUS = 24;
    private static final int OUTER_RADIUS = 92;

    private final String currentTarget;
    private int hoveredIndex = -1;

    public WandRadialMenuScreen(String currentTarget) {
        super(Component.translatable("gui.maidoverdrive.radial.title"));
        this.currentTarget = currentTarget != null ? currentTarget : MaidBindingWandItem.TARGET_PRIMARY;
    }

    public static String getHoveredPreviewTarget() {
        return hoveredPreviewTarget;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int computeHoveredIndex(double mouseX, double mouseY) {
        double cx = this.width / 2.0;
        double cy = this.height / 2.0;
        double dx = mouseX - cx;
        double dy = mouseY - cy;
        double dist = Math.hypot(dx, dy);
        if (dist < DEAD_ZONE_RADIUS || dist > OUTER_RADIUS + 40) {
            return -1;
        }
        // Top = 0, Right = 1, Bottom = 2, Left = 3
        double angle = Math.atan2(dy, dx) + Math.PI / 2.0 + Math.PI / 4.0;
        if (angle < 0) angle += Math.PI * 2.0;
        int idx = (int) Math.floor(angle / (Math.PI / 2.0)) % SLICES.length;
        return idx;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int cx = this.width / 2;
        int cy = this.height / 2;
        this.hoveredIndex = computeHoveredIndex(mouseX, mouseY);
        hoveredPreviewTarget = hoveredIndex >= 0 ? SLICES[hoveredIndex].targetId() : null;

        // Subtle dark backdrop
        g.fill(cx - 115, cy - 115, cx + 115, cy + 115, 0x77101218);

        // Draw 4 cardinal radial cards arranged in a clean wheel
        int[][] offsets = {
                {0, -64},  // Top: Primary
                {68, 0},   // Right: Overflow
                {0, 64},   // Bottom: Quarry
                {-68, 0}   // Left: Chest Filter
        };

        for (int i = 0; i < SLICES.length; i++) {
            RadialSlice slice = SLICES[i];
            int bx = cx + offsets[i][0];
            int by = cy + offsets[i][1];
            int hw = 44;
            int hh = 24;
            boolean active = slice.targetId().equals(currentTarget);
            boolean hovered = (i == hoveredIndex);

            int bg = hovered ? 0xDD2A3044 : (active ? 0xCC1E2638 : 0xAA141720);
            int border = hovered ? slice.color() : (active ? (slice.color() & 0x00FFFFFF) | 0xAA000000 : 0x88444B5E);

            g.fill(bx - hw, by - hh, bx + hw, by + hh, bg);
            g.renderOutline(bx - hw, by - hh, hw * 2, hh * 2, border);

            g.renderItem(slice.icon(), bx - 8, by - 18);
            g.drawCenteredString(this.font, slice.title(), bx, by + 4, hovered ? slice.color() : 0xFFFFFF);
        }

        // Center dead-zone info hub
        g.fill(cx - 26, cy - 20, cx + 26, cy + 20, 0xDD12141C);
        g.renderOutline(cx - 26, cy - 20, 52, 40, 0xAA8899BB);
        if (hoveredIndex >= 0) {
            RadialSlice s = SLICES[hoveredIndex];
            g.drawCenteredString(this.font, s.title(), cx, cy - 10, s.color());
            g.drawCenteredString(this.font, s.desc(), cx, cy + 96, 0xE0E0E0);
        } else {
            g.drawCenteredString(this.font, Component.translatable("gui.maidoverdrive.radial.cancel"), cx, cy - 4, 0xAAAAAA);
        }

        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 1) {
            onClose();
            return true;
        }
        if (button == 0) {
            int idx = computeHoveredIndex(mouseX, mouseY);
            if (idx >= 0) {
                OverdriveNetwork.CHANNEL.sendToServer(new SetWandModePacket(SLICES[idx].targetId()));
            }
            onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void onClose() {
        hoveredPreviewTarget = null;
        super.onClose();
    }
}
