package com.maidoverdrive.gui;

import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.network.HouseholdActionPacket;
import com.maidoverdrive.network.HouseholdReportPacket;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidSettings;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** The household menu: one row per maid. */
public class HouseholdScreen extends Screen {
    private static final int WIDTH = 310;
    private static final int ROW = 48;
    private static final int TEXT_WIDTH = 108;

    private List<HouseholdReportPacket.Entry> entries;
    private int page;
    private int perPage = 3;

    public HouseholdScreen(List<HouseholdReportPacket.Entry> entries) {
        super(Component.translatable("gui.maidoverdrive.household.title"));
        this.entries = entries;
    }

    public void update(List<HouseholdReportPacket.Entry> newEntries) {
        this.entries = newEntries;
        rebuildWidgets();
    }

    private int pages() {
        return Math.max(1, (entries.size() + perPage - 1) / perPage);
    }

    private int top() {
        return Math.max(8, (height - (perPage * ROW + 58)) / 2);
    }

    @Override
    protected void init() {
        perPage = Math.max(1, Math.min(4, (height - 62) / ROW));
        page = Math.min(page, pages() - 1);
        int left = (width - WIDTH) / 2;
        int y = top() + 24;
        int end = Math.min(entries.size(), (page + 1) * perPage);
        for (int i = page * perPage; i < end; i++) {
            HouseholdReportPacket.Entry e = entries.get(i);
            addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.household.chest"), b -> {
                send(e, hasShiftDown() ? HouseholdActionPacket.Action.LINK_OVERFLOW
                        : HouseholdActionPacket.Action.LINK_CHEST);
                onClose();
            }).bounds(left + 112, y + 2, 42, 20)
                    .tooltip(Tooltip.create(Component.translatable("gui.maidoverdrive.household.chest_help")))
                    .build());
            addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.household.find"), b -> {
                send(e, HouseholdActionPacket.Action.FIND);
                onClose();
            }).bounds(left + 156, y + 2, 40, 20).build());
            addToggle(e, HouseholdActionPacket.Action.TOGGLE_DEPOSIT, "deposit", e.autoDeposit(), left + 198, y + 2);
            addToggle(e, HouseholdActionPacket.Action.TOGGLE_ATTACK, "attack", e.autoAttack(), left + 256, y + 2);
            addToggle(e, HouseholdActionPacket.Action.TOGGLE_CHAT, "chat", e.chatty(), left + 262, y + 24);
            addStepper(e, HouseholdActionPacket.Action.SET_HOME, "home", e.homeRadius(), left, y + 24);
            // A crafter staying home has no use for a follow distance, so that spot sets her stock target
            if (e.stockSlot()) {
                addStepper(e, HouseholdActionPacket.Action.SET_STOCK, "stock", e.stock(), left + 128, y + 24);
            } else {
                addStepper(e, HouseholdActionPacket.Action.SET_FOLLOW, "follow", e.followRadius(), left + 128, y + 24);
            }
            y += ROW;
        }
        int bottom = top() + 28 + perPage * ROW;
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
        int w = action == HouseholdActionPacket.Action.TOGGLE_CHAT ? 48 : 54;
        addRenderableWidget(Button.builder(label, b -> send(e, action)).bounds(x, y, w, 20).build());
    }

    /** A "- Home: 16 +" control. Zero is shown as Auto. */
    private void addStepper(HouseholdReportPacket.Entry e, HouseholdActionPacket.Action action,
                            String key, int value, int x, int y) {
        Object shown = value > 0 ? value : Component.translatable("gui.maidoverdrive.household."
                + (action == HouseholdActionPacket.Action.SET_STOCK ? "no_limit" : "auto"));
        Button label = addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.household." + key, shown), b -> { })
                .bounds(x + 17, y, 86, 20).build());
        label.active = false;
        for (int direction : new int[]{-1, 1}) {
            addRenderableWidget(Button.builder(Component.literal(direction < 0 ? "-" : "+"), b ->
                    OverdriveNetwork.CHANNEL.sendToServer(new HouseholdActionPacket(
                            e.entityId(), action, step(action, value, direction))))
                    .bounds(direction < 0 ? x : x + 104, y, 16, 20).build());
        }
    }

    private static int step(HouseholdActionPacket.Action action, int value, int direction) {
        if (action == HouseholdActionPacket.Action.SET_HOME) {
            return BlockFilterHelper.stepWorkRadius(value, direction);
        }
        int[] steps = action == HouseholdActionPacket.Action.SET_STOCK
                ? MaidSettings.STOCK_STEPS : MaidSettings.FOLLOW_STEPS;
        int index = 0;
        while (index < steps.length - 1 && steps[index] < value) {
            index++;
        }
        return steps[Math.max(0, Math.min(steps.length - 1, index + direction))];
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
        int end = Math.min(entries.size(), (page + 1) * perPage);
        for (int i = page * perPage; i < end; i++) {
            HouseholdReportPacket.Entry e = entries.get(i);
            Component first = Component.translatable("gui.maidoverdrive.household.row", e.name(), e.job());
            Component state = e.status() == MaidStatus.NONE
                    ? Component.translatable("message.maidoverdrive.report.ok").withStyle(ChatFormatting.GREEN)
                    : e.status().getShortLabel().copy().withStyle(e.status().getChatFormatting());
            Component second = Component.translatable("gui.maidoverdrive.household.detail", e.distance(), state);
            graphics.drawString(font, font.split(first, TEXT_WIDTH).get(0), left, y + 2, 0xFFFFFF);
            graphics.drawString(font, font.split(second, TEXT_WIDTH).get(0), left, y + 14, 0xAAAAAA);
            if (mouseX >= left && mouseX < left + TEXT_WIDTH && mouseY >= y && mouseY < y + 23) {
                List<Component> lines = new ArrayList<>(List.of(first,
                        Component.translatable("gui.maidoverdrive.household.rank", e.rank(), e.total()),
                        Component.translatable("gui.maidoverdrive.household.trait", e.trait()),
                        Component.translatable("gui.maidoverdrive.household.today", e.today()),
                        Component.translatable("gui.maidoverdrive.household.chest_name", e.chest()),
                        Component.translatable("gui.maidoverdrive.household.overflow_name", e.overflow()),
                        second));
                if (!e.missing().getString().isEmpty()) {
                    lines.add(Component.translatable("gui.maidoverdrive.household.missing", e.missing())
                            .withStyle(ChatFormatting.AQUA));
                }
                graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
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
