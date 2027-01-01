package com.maidoverdrive.gui;

import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.item.MaidBindingWandItem;
import com.maidoverdrive.network.MaidManagementActionPacket;
import com.maidoverdrive.network.MaidManagementActionPacket.Action;
import com.maidoverdrive.network.OpenMaidManagementPacket;
import com.maidoverdrive.network.OpenMaidManagementPacket.MaidSnapshot;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.network.SetWandModePacket;
import com.maidoverdrive.util.BlockFilterHelper;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Remote Household Command Center (96-block radius) opened by Right-Clicking empty air
 * with the Maid Binding Wand or Right-Clicking a Household Notice Board.
 */
@OnlyIn(Dist.CLIENT)
public class MaidManagementScreen extends Screen {
    private enum Tab { MAIDS, ACTIVITY, CHRONICLE }
    private enum SortMode { NAME, DISTANCE, FAVORABILITY, TASK, STATUS }

    private final OpenMaidManagementPacket data;
    private Tab activeTab;
    private SortMode sortMode = SortMode.NAME;
    private int selectedMaidId;
    private int listScroll = 0;
    private int feedScroll = 0;

    private EditBox searchBox;
    private EditBox renameBox;
    private List<MaidSnapshot> filteredMaids = new ArrayList<>();

    private int guiLeft;
    private int guiTop;
    private static final int GUI_W = 410;
    private static final int GUI_H = 246;
    private static final int LIST_W = 152;
    private static final int ROW_H = 24;
    private static final int VISIBLE_ROWS = 6;

    public MaidManagementScreen(OpenMaidManagementPacket data, int prevSelectedId) {
        super(Component.translatable("gui.maidoverdrive.manage.title"));
        this.data = data;
        this.activeTab = data.isOpenActivityTab() ? Tab.ACTIVITY : Tab.MAIDS;
        this.selectedMaidId = prevSelectedId;
    }

    public int getSelectedMaidId() {
        return selectedMaidId;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        this.guiLeft = (this.width - GUI_W) / 2;
        this.guiTop = (this.height - GUI_H) / 2;
        rebuildWidgetsForTab();
    }

    private void rebuildWidgetsForTab() {
        this.clearWidgets();

        // Top tab buttons
        addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.manage.tab.maids", data.getMaids().size()),
                b -> { activeTab = Tab.MAIDS; rebuildWidgetsForTab(); })
                .bounds(guiLeft + 6, guiTop + 6, 86, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.manage.tab.activity"),
                b -> { activeTab = Tab.ACTIVITY; feedScroll = 0; rebuildWidgetsForTab(); })
                .bounds(guiLeft + 96, guiTop + 6, 86, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.manage.tab.chronicle"),
                b -> { activeTab = Tab.CHRONICLE; feedScroll = 0; rebuildWidgetsForTab(); })
                .bounds(guiLeft + 186, guiTop + 6, 86, 18).build());

        // Top-right batch actions
        addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.manage.batch.pause"),
                b -> sendAction(-1, Action.BATCH_PAUSE_ALL, 0, ""))
                .bounds(guiLeft + 278, guiTop + 6, 40, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.manage.batch.resume"),
                b -> sendAction(-1, Action.BATCH_RESUME_ALL, 0, ""))
                .bounds(guiLeft + 320, guiTop + 6, 42, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.manage.batch.summon_idle"),
                b -> sendAction(-1, Action.BATCH_SUMMON_IDLE, 0, ""))
                .bounds(guiLeft + 364, guiTop + 6, 40, 18).build());

        if (activeTab != Tab.MAIDS) {
            return;
        }

        // Left panel: Search + Sort
        this.searchBox = new EditBox(this.font, guiLeft + 8, guiTop + 30, 92, 16, Component.literal("Search"));
        this.searchBox.setResponder(s -> { listScroll = 0; refreshFilteredMaids(); });
        addRenderableWidget(this.searchBox);

        addRenderableWidget(Button.builder(Component.literal("Sort:" + sortMode.name().substring(0, 3)),
                b -> {
                    SortMode[] vals = SortMode.values();
                    sortMode = vals[(sortMode.ordinal() + 1) % vals.length];
                    b.setMessage(Component.literal("Sort:" + sortMode.name().substring(0, 3)));
                    refreshFilteredMaids();
                })
                .bounds(guiLeft + 104, guiTop + 29, 52, 18).build());

        refreshFilteredMaids();

        MaidSnapshot sel = getSelectedSnapshot();
        if (sel == null && !filteredMaids.isEmpty()) {
            sel = filteredMaids.get(0);
            selectedMaidId = sel.entityId();
        }
        if (sel == null) {
            return;
        }

        int rx = guiLeft + LIST_W + 14;
        int ry = guiTop + 30;
        final MaidSnapshot target = sel;

        // Rename box + Save
        this.renameBox = new EditBox(this.font, rx, ry, 140, 16, Component.literal("Name"));
        this.renameBox.setMaxLength(48);
        this.renameBox.setValue(target.name());
        addRenderableWidget(this.renameBox);

        addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.manage.rename"),
                b -> sendAction(target.entityId(), Action.RENAME, 0, renameBox.getValue()))
                .bounds(rx + 144, ry - 1, 46, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.manage.locate"),
                b -> sendAction(target.entityId(), Action.LOCATE, 0, ""))
                .bounds(rx + 193, ry - 1, 46, 18).build());

        // Row 2: Task cycle + Remote Config + Summon
        int r2 = ry + 48;
        addRenderableWidget(Button.builder(Component.literal("< Task"),
                b -> sendAction(target.entityId(), Action.CYCLE_TASK, -1, ""))
                .bounds(rx, r2, 46, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Task >"),
                b -> sendAction(target.entityId(), Action.CYCLE_TASK, 1, ""))
                .bounds(rx + 48, r2, 46, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.manage.config"),
                b -> sendAction(target.entityId(), Action.OPEN_REMOTE_CONFIG, 0, ""))
                .bounds(rx + 98, r2, 70, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.maidoverdrive.manage.summon"),
                b -> sendAction(target.entityId(), Action.SUMMON, 0, ""))
                .bounds(rx + 172, r2, 66, 18).build());

        // Row 3: Toggles (Home/Follow, Pause/Sit, Auto-Attack, Relay, Personality)
        int r3 = r2 + 22;
        addRenderableWidget(Button.builder(Component.literal(target.homeMode() ? "Mode: Home" : "Mode: Follow"),
                b -> sendAction(target.entityId(), Action.TOGGLE_HOME_MODE, 0, ""))
                .bounds(rx, r3, 76, 18).build());
        addRenderableWidget(Button.builder(Component.literal(target.sitting() ? "State: Paused" : "State: Active"),
                b -> sendAction(target.entityId(), Action.TOGGLE_SIT, 0, ""))
                .bounds(rx + 79, r3, 78, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Trait >"),
                b -> sendAction(target.entityId(), Action.CYCLE_PERSONALITY, 1, ""))
                .bounds(rx + 160, r3, 78, 18).build());

        int r4 = r3 + 22;
        addRenderableWidget(Button.builder(Component.literal("Auto-Atk: " + (target.autoAttack() ? "ON" : "OFF")),
                b -> sendAction(target.entityId(), Action.TOGGLE_AUTO_ATTACK, 0, ""))
                .bounds(rx, r4, 116, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Relay: " + (target.relayEnabled() ? "ON" : "OFF")),
                b -> sendAction(target.entityId(), Action.TOGGLE_RELAY, 0, ""))
                .bounds(rx + 120, r4, 118, 18).build());

        // Row 5: Independent Home & Follow Radii
        int r5 = r4 + 24;
        addRenderableWidget(Button.builder(Component.literal("-"),
                b -> sendAction(target.entityId(), Action.SET_WORK_RADIUS,
                        BlockFilterHelper.stepWorkRadius(target.workRadius(), -1), ""))
                .bounds(rx + 72, r5, 18, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+"),
                b -> sendAction(target.entityId(), Action.SET_WORK_RADIUS,
                        BlockFilterHelper.stepWorkRadius(target.workRadius(), 1), ""))
                .bounds(rx + 92, r5, 18, 18).build());

        addRenderableWidget(Button.builder(Component.literal("-"),
                b -> sendAction(target.entityId(), Action.SET_FOLLOW_RADIUS,
                        Math.max(0, target.followRadius() - 4), ""))
                .bounds(rx + 196, r5, 18, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+"),
                b -> sendAction(target.entityId(), Action.SET_FOLLOW_RADIUS,
                        Math.min(MaidSocialData.MAX_FOLLOW_RADIUS, target.followRadius() + 4), ""))
                .bounds(rx + 216, r5, 18, 18).build());

        // Row 6: Linked & Overflow Chests actions
        int r6 = r5 + 42;
        addRenderableWidget(Button.builder(Component.literal("Clear Primary"),
                b -> sendAction(target.entityId(), Action.CLEAR_PRIMARY_CHEST, 0, ""))
                .bounds(rx, r6, 76, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Clear Overflow"),
                b -> sendAction(target.entityId(), Action.CLEAR_OVERFLOW_CHEST, 0, ""))
                .bounds(rx + 79, r6, 82, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Rebind Wand"),
                b -> {
                    OverdriveNetwork.CHANNEL.sendToServer(new SetWandModePacket(MaidBindingWandItem.TARGET_PRIMARY));
                    onClose();
                })
                .bounds(rx + 164, r6, 74, 18).build());
    }

    private void refreshFilteredMaids() {
        String q = searchBox != null ? searchBox.getValue().trim().toLowerCase(Locale.ROOT) : "";
        filteredMaids = new ArrayList<>();
        for (MaidSnapshot m : data.getMaids()) {
            if (q.isEmpty() || m.name().toLowerCase(Locale.ROOT).contains(q)
                    || m.taskId().toLowerCase(Locale.ROOT).contains(q)) {
                filteredMaids.add(m);
            }
        }
        Comparator<MaidSnapshot> cmp = switch (sortMode) {
            case DISTANCE -> Comparator.comparingDouble(MaidSnapshot::distance);
            case FAVORABILITY -> Comparator.comparingInt(MaidSnapshot::favorabilityPoints).reversed();
            case TASK -> Comparator.comparing(MaidSnapshot::taskId);
            case STATUS -> Comparator.comparing(MaidSnapshot::statusId).reversed();
            default -> Comparator.comparing(MaidSnapshot::name, String.CASE_INSENSITIVE_ORDER);
        };
        filteredMaids.sort(cmp);
    }

    private MaidSnapshot getSelectedSnapshot() {
        for (MaidSnapshot m : filteredMaids) {
            if (m.entityId() == selectedMaidId) return m;
        }
        return null;
    }

    private void sendAction(int maidId, Action action, int intVal, String strVal) {
        OverdriveNetwork.CHANNEL.sendToServer(new MaidManagementActionPacket(maidId, action, intVal, strVal));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        g.fill(guiLeft, guiTop, guiLeft + GUI_W, guiTop + GUI_H, 0xEE141822);
        g.renderOutline(guiLeft, guiTop, GUI_W, GUI_H, 0xFF556688);

        if (activeTab == Tab.MAIDS) {
            renderMaidsTab(g, mouseX, mouseY);
        } else if (activeTab == Tab.ACTIVITY) {
            renderLinesTab(g, Component.translatable("gui.maidoverdrive.manage.activity_header"), data.getActivityLines());
        } else {
            renderChronicleTab(g);
        }

        super.render(g, mouseX, mouseY, partialTick);
    }

    private void renderMaidsTab(GuiGraphics g, int mouseX, int mouseY) {
        // Left list panel
        int lx = guiLeft + 8;
        int ly = guiTop + 52;
        g.fill(lx, ly, lx + LIST_W, ly + VISIBLE_ROWS * ROW_H + 4, 0xCC0D1018);
        g.renderOutline(lx, ly, LIST_W, VISIBLE_ROWS * ROW_H + 4, 0xFF334055);

        if (filteredMaids.isEmpty()) {
            g.drawCenteredString(this.font, Component.translatable("gui.maidoverdrive.manage.no_maids"),
                    lx + LIST_W / 2, ly + 60, 0x888888);
        } else {
            int maxScroll = Math.max(0, filteredMaids.size() - VISIBLE_ROWS);
            listScroll = Math.max(0, Math.min(listScroll, maxScroll));
            for (int i = 0; i < VISIBLE_ROWS && (i + listScroll) < filteredMaids.size(); i++) {
                MaidSnapshot m = filteredMaids.get(i + listScroll);
                int rowY = ly + 2 + i * ROW_H;
                boolean sel = m.entityId() == selectedMaidId;
                int bg = sel ? 0xDD283B5E : (i % 2 == 0 ? 0x88151A24 : 0x88191F2B);
                g.fill(lx + 2, rowY, lx + LIST_W - 2, rowY + ROW_H - 2, bg);
                if (sel) {
                    g.renderOutline(lx + 2, rowY, LIST_W - 4, ROW_H - 2, 0xFF55CCFF);
                }
                String shortName = m.name().length() > 14 ? m.name().substring(0, 14) + ".." : m.name();
                g.drawString(this.font, shortName, lx + 5, rowY + 3, 0xFFFFFF);
                String aiBadge = switch (m.aiStateId()) {
                    case "overdrive" -> "OVR";
                    case "smart_sleep" -> "Zzz";
                    default -> "ACT";
                };
                int aiColor = switch (m.aiStateId()) {
                    case "overdrive" -> 0x55FF88;
                    case "smart_sleep" -> 0xAAAAAA;
                    default -> 0x55CCFF;
                };
                g.drawString(this.font, aiBadge, lx + LIST_W - 26, rowY + 3, aiColor);
                String shortTask = shortTaskName(m.taskId());
                g.drawString(this.font, shortTask + " (" + (int) m.distance() + "m)", lx + 5, rowY + 13, 0x99AABB);
            }
        }

        // Right detail panel
        MaidSnapshot sel = getSelectedSnapshot();
        if (sel != null) {
            int rx = guiLeft + LIST_W + 14;
            int ry = guiTop + 52;
            g.drawString(this.font, "HP: " + String.format(Locale.ROOT, "%.1f/%.1f", sel.health(), sel.maxHealth())
                    + "  |  Fav Lv." + sel.favorabilityLevel() + " (" + sel.favorabilityPoints() + ")", rx, ry, 0xFFD0E8FF);
            g.drawString(this.font, "Trait: " + sel.personalityId().toUpperCase(Locale.ROOT)
                    + "  |  AI: " + sel.aiStateId().toUpperCase(Locale.ROOT)
                    + "  |  Task: " + shortTaskName(sel.taskId()), rx, ry + 12, 0xFFAAFFCC);

            String statusStr = "NONE".equals(sel.statusId()) ? "Status: OK" : "Alert: " + sel.statusId();
            g.drawString(this.font, statusStr, rx, ry + 24, "NONE".equals(sel.statusId()) ? 0x88FF88 : 0xFFAA44);

            // Radii labels aligned with row 5
            int r5 = guiTop + 30 + 48 + 22 + 22 + 24;
            String homeLabel = "Home: " + (sel.workRadius() == 0 ? "Def" : sel.workRadius() + "m");
            String followLabel = "Follow: " + (sel.followRadius() == 0 ? "Def" : sel.followRadius() + "m");
            g.drawString(this.font, homeLabel, rx, r5 + 5, 0x88DDFF);
            g.drawString(this.font, followLabel, rx + 118, r5 + 5, 0xFFCC88);

            // Chest info above row 6
            int cy = r5 + 22;
            String pChest = sel.linkedChest().map(MaidManagementScreen::fmtPos).orElse("None");
            String oChest = sel.overflowChest().map(MaidManagementScreen::fmtPos).orElse("None");
            g.drawString(this.font, "Primary Chest: " + pChest, rx, cy, 0x55FFFF);
            g.drawString(this.font, "Overflow: " + oChest + "  |  Sorter Out: " + sel.sorterOutputCount(), rx, cy + 10, 0xFFCC55);
        }
    }

    private void renderLinesTab(GuiGraphics g, Component header, List<String> lines) {
        int x = guiLeft + 10;
        int y = guiTop + 32;
        g.drawString(this.font, header, x, y, 0x55DDFF);
        g.fill(x, y + 12, guiLeft + GUI_W - 10, guiTop + GUI_H - 10, 0xCC0D1018);
        if (lines.isEmpty()) {
            g.drawCenteredString(this.font, Component.translatable("gui.maidoverdrive.manage.empty_feed"),
                    guiLeft + GUI_W / 2, y + 80, 0x888888);
            return;
        }
        int visible = 16;
        feedScroll = Math.max(0, Math.min(feedScroll, Math.max(0, lines.size() - visible)));
        for (int i = 0; i < visible && (i + feedScroll) < lines.size(); i++) {
            String line = lines.get(i + feedScroll);
            if (line.length() > 64) line = line.substring(0, 63) + "...";
            g.drawString(this.font, line, x + 6, y + 16 + i * 11, 0xDDEEFF);
        }
    }

    private void renderChronicleTab(GuiGraphics g) {
        long[] s = data.getStats();
        String statsBar = String.format("Logs:%d  Ores:%d  Repaired:%d  Sorted:%d  Trash:%d  Trades:%d",
                s[0], s[1], s[2], s[3], s[4], s[5]);
        g.drawString(this.font, statsBar, guiLeft + 10, guiTop + 32, 0xFFDD88);
        renderLinesTab(g, Component.literal(""), data.getChronicleLines());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (activeTab == Tab.MAIDS && button == 0) {
            int lx = guiLeft + 8;
            int ly = guiTop + 52;
            if (mouseX >= lx && mouseX <= lx + LIST_W && mouseY >= ly && mouseY <= ly + VISIBLE_ROWS * ROW_H) {
                int idx = (int) ((mouseY - ly - 2) / ROW_H) + listScroll;
                if (idx >= 0 && idx < filteredMaids.size()) {
                    selectedMaidId = filteredMaids.get(idx).entityId();
                    rebuildWidgetsForTab();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (activeTab == Tab.MAIDS) {
            listScroll = Math.max(0, Math.min(listScroll - (int) Math.signum(delta),
                    Math.max(0, filteredMaids.size() - VISIBLE_ROWS)));
            return true;
        } else {
            feedScroll = Math.max(0, feedScroll - (int) Math.signum(delta));
            return true;
        }
    }

    private static String shortTaskName(String uid) {
        if (uid == null) return "idle";
        int colon = uid.indexOf(':');
        return colon >= 0 ? uid.substring(colon + 1) : uid;
    }

    private static String fmtPos(BlockPos p) {
        return p.getX() + "," + p.getY() + "," + p.getZ();
    }
}
