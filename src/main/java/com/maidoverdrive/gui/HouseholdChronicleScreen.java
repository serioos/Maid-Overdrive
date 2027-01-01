package com.maidoverdrive.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

@OnlyIn(Dist.CLIENT)
public class HouseholdChronicleScreen extends Screen {
    private final List<String> lines;
    private final long[] stats;
    private int scroll = 0;

    private static final int GUI_W = 360;
    private static final int GUI_H = 220;

    public HouseholdChronicleScreen(List<String> lines, long[] stats) {
        super(Component.translatable("item.maidoverdrive.household_chronicle"));
        this.lines = lines;
        this.stats = stats;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        int left = (this.width - GUI_W) / 2;
        int top = (this.height - GUI_H) / 2;
        g.fill(left, top, left + GUI_W, top + GUI_H, 0xF0241D16);
        g.renderOutline(left, top, GUI_W, GUI_H, 0xFFD4A86A);

        g.drawCenteredString(this.font, this.title, left + GUI_W / 2, top + 10, 0xFFFFE5B4);

        String statStr = String.format("Logs: %d | Ores: %d | Repaired: %d | Sorted: %d | Trash: %d | Trades: %d",
                stats[0], stats[1], stats[2], stats[3], stats[4], stats[5]);
        g.drawCenteredString(this.font, statStr, left + GUI_W / 2, top + 24, 0xFFCC99);

        g.fill(left + 10, top + 38, left + GUI_W - 10, top + GUI_H - 12, 0xAA17120D);
        if (lines.isEmpty()) {
            g.drawCenteredString(this.font, Component.translatable("gui.maidoverdrive.chronicle.empty"),
                    left + GUI_W / 2, top + 105, 0x998877);
        } else {
            int visible = 14;
            scroll = Math.max(0, Math.min(scroll, Math.max(0, lines.size() - visible)));
            for (int i = 0; i < visible && (i + scroll) < lines.size(); i++) {
                String line = lines.get(i + scroll);
                if (line.length() > 56) line = line.substring(0, 55) + "...";
                g.drawString(this.font, line, left + 16, top + 44 + i * 11, 0xFFF2E6D8);
            }
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        scroll = Math.max(0, scroll - (int) Math.signum(delta));
        return true;
    }
}
