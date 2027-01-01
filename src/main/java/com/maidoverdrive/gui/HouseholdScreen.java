package com.maidoverdrive.gui;

import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.network.HouseholdActionPacket;
import com.maidoverdrive.network.HouseholdReportPacket;
import com.maidoverdrive.network.OverdriveNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.List;

/** The household menu: one row per maid. */
public class HouseholdScreen extends Screen {
    private static final int WIDTH = 310;
    private static final int ROW = 30;
    private static final int PER_PAGE = 5;
    private static final int TEXT_WIDTH = 150;

    private List<HouseholdReportPacket.Entry> entries;
    private int page;

    public HouseholdScreen(List<HouseholdReportPacket.Entry> entries) {
        super(Component.translatable("gui.maidoverdrive.household.title"));
        this.entries = entries;
    }

    public void update(List<HouseholdReportPacket.Entry> newEntries) {
        this.entries = newEntries;
        rebuildWidgets();
    }

    private int pages() {
        return Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
    }

    private int top() {
        return Math.max(8, (height - (PER_PAGE * ROW + 58)) / 2);
    }

    @Override
    protected void init() {
        page = Math.min(page, pages() - 1);
        int left = (width - WIDTH) / 2;
        int y = top() + 24;
        int end = Math.min(entries.size(), (page + 1) * PER_PAGE);
        for (int i = page * PER_PAGE; i < end; i++) {
            HouseholdReportPacket.Entry e = entries.get(i);
            addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.household.find"), b -> {
                send(e, HouseholdActionPacket.Action.FIND);
                onClose();
            }).bounds(left + 156, y + 2, 40, 20).build());
            addToggle(e, HouseholdActionPacket.Action.TOGGLE_DEPOSIT, "deposit", e.autoDeposit(), left + 198, y + 2);
            addToggle(e, HouseholdActionPacket.Action.TOGGLE_ATTACK, "attack", e.autoAttack(), left + 256, y + 2);
            y += ROW;
        }
        int bottom = top() + 28 + PER_PAGE * ROW;
        Button prev = addRenderableWidget(Button.builder(Component.literal("<"), b -> {
            page--;
            rebuildWidgets();
        }).bounds(left, bottom, 20, 20).build());
        prev.active = page > 0;
        Button next = addRenderableWidget(Button.builder(Component.literal(">"), b -> {
            page++;
            rebuildWidgets();
        }).bounds(left + WIDTH - 20, bottom, 20, 20).build());
        next.active = page < pages() - 1;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 40, bottom, 80, 20).build());
    }

    private void addToggle(HouseholdReportPacket.Entry e, HouseholdActionPacket.Action action,
                           String key, boolean on, int x, int y) {
        Component label = Component.translatable("gui.maidoverdrive.household." + key)
                .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY);
        addRenderableWidget(Button.builder(label, b -> send(e, action)).bounds(x, y, 54, 20).build());
    }

    private void send(HouseholdReportPacket.Entry e, HouseholdActionPacket.Action action) {
        OverdriveNetwork.CHANNEL.sendToServer(new HouseholdActionPacket(e.entityId(), action));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        int left = (width - WIDTH) / 2;
        graphics.drawCenteredString(font, title, width / 2, top() + 6, 0xFFFFFF);
        if (entries.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable("message.maidoverdrive.report.none"),
                    width / 2, top() + 60, 0xFFFF55);
        }
        int y = top() + 24;
        int end = Math.min(entries.size(), (page + 1) * PER_PAGE);
        for (int i = page * PER_PAGE; i < end; i++) {
            HouseholdReportPacket.Entry e = entries.get(i);
            Component first = Component.translatable("gui.maidoverdrive.household.row", e.name(), e.job());
            Component state = e.status() == MaidStatus.NONE
                    ? Component.translatable("message.maidoverdrive.report.ok").withStyle(ChatFormatting.GREEN)
                    : e.status().getShortLabel().copy().withStyle(e.status().getChatFormatting());
            Component second = Component.translatable("gui.maidoverdrive.household.detail", e.distance(), state);
            graphics.drawString(font, font.split(first, TEXT_WIDTH).get(0), left, y + 2, 0xFFFFFF);
            graphics.drawString(font, font.split(second, TEXT_WIDTH).get(0), left, y + 14, 0xAAAAAA);
            if (mouseX >= left && mouseX < left + TEXT_WIDTH && mouseY >= y && mouseY < y + ROW) {
                graphics.renderComponentTooltip(font, List.of(first,
                        Component.translatable("gui.maidoverdrive.household.rank", e.rank(), e.total()),
                        second), mouseX, mouseY);
            }
            y += ROW;
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
