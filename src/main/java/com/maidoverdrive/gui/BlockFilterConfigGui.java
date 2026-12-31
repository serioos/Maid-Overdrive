package com.maidoverdrive.gui;

import com.github.tartaricacid.touhoulittlemaid.client.gui.entity.maid.task.MaidTaskConfigGui;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.network.SyncBlockFilterPacket;
import com.maidoverdrive.task.TaskLumberjack;
import com.maidoverdrive.task.TaskMiner;
import com.maidoverdrive.task.TaskShoveler;
import com.maidoverdrive.util.BlockFilterHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Interactive Task Config GUI integrated directly into Touhou Little Maid's native Maid Screen.
 * Keeps block lists completely separate per task and between Whitelist/Blacklist modes,
 * with a per-maid Chest Auto-Deposit toggle, mode-aware Presets, and a dedicated
 * Replant Saplings toggle on Lumberjack.
 */
public class BlockFilterConfigGui extends MaidTaskConfigGui<BlockFilterConfigContainer> {
    private static final int ROWS_PER_PAGE = 4;

    private BlockFilterData localData;
    private EditBox inputBox;
    private int page = 0;

    public BlockFilterConfigGui(BlockFilterConfigContainer container, Inventory inv, Component title) {
        super(container, inv, title);
        this.localData = BlockFilterHelper.getFilterData(this.maid);
    }

    private String taskId() {
        return BlockFilterHelper.getTaskId(this.maid);
    }

    private TaskFilterProfile currentProfile() {
        return this.localData.getProfile(taskId());
    }

    private void applyClientData(BlockFilterData updated) {
        this.localData = updated;
        if (OverdriveTaskDataKeys.BLOCK_FILTER != null) {
            this.maid.setData(OverdriveTaskDataKeys.BLOCK_FILTER, updated);
        }
    }

    private Component getPresetTooltip(boolean isWhitelist) {
        if (this.maid.getTask() instanceof TaskMiner) {
            return Component.translatable(isWhitelist
                    ? "gui.maidoverdrive.filter.preset.tooltip.miner.whitelist"
                    : "gui.maidoverdrive.filter.preset.tooltip.miner.blacklist");
        }
        if (this.maid.getTask() instanceof TaskLumberjack) {
            return Component.translatable(isWhitelist
                    ? "gui.maidoverdrive.filter.preset.tooltip.lumberjack.whitelist"
                    : "gui.maidoverdrive.filter.preset.tooltip.lumberjack.blacklist");
        }
        if (this.maid.getTask() instanceof TaskShoveler) {
            return Component.translatable(isWhitelist
                    ? "gui.maidoverdrive.filter.preset.tooltip.shoveler.whitelist"
                    : "gui.maidoverdrive.filter.preset.tooltip.shoveler.blacklist");
        }
        return Component.translatable("gui.maidoverdrive.filter.preset");
    }

    @Override
    protected void initAdditionWidgets() {
        super.initAdditionWidgets();
        this.localData = BlockFilterHelper.getFilterData(this.maid);
        TaskFilterProfile profile = currentProfile();
        boolean isLumberjack = this.maid.getTask() instanceof TaskLumberjack;

        int startX = this.leftPos + 86;
        int startY = this.topPos + 28;

        // Row 1: Whitelist/Blacklist + Vein/Tree (+ Plant toggle on Lumberjack)
        if (isLumberjack) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable(profile.isWhitelist()
                            ? "gui.maidoverdrive.filter.mode.whitelist.short"
                            : "gui.maidoverdrive.filter.mode.blacklist.short"),
                    btn -> {
                        TaskFilterProfile p = currentProfile();
                        applyClientData(localData.withProfile(taskId(), p.withWhitelist(!p.isWhitelist())));
                        page = 0;
                        syncAndRebuild();
                    }).bounds(startX, startY, 50, 16).build());

            this.addRenderableWidget(Button.builder(
                    Component.translatable(profile.isVeinMode()
                            ? "gui.maidoverdrive.filter.tree.on"
                            : "gui.maidoverdrive.filter.tree.off"),
                    btn -> {
                        TaskFilterProfile p = currentProfile();
                        applyClientData(localData.withProfile(taskId(), p.withVeinMode(!p.isVeinMode())));
                        syncAndRebuild();
                    }).bounds(startX + 52, startY, 52, 16).build());

            this.addRenderableWidget(Button.builder(
                    Component.translatable(profile.isAutoReplant()
                            ? "gui.maidoverdrive.filter.replant.short.on"
                            : "gui.maidoverdrive.filter.replant.short.off"),
                    btn -> {
                        TaskFilterProfile p = currentProfile();
                        applyClientData(localData.withProfile(taskId(), p.withAutoReplant(!p.isAutoReplant())));
                        syncAndRebuild();
                    })
                    .tooltip(Tooltip.create(Component.translatable("gui.maidoverdrive.filter.replant.tooltip")))
                    .bounds(startX + 106, startY, 55, 16).build());
        } else {
            this.addRenderableWidget(Button.builder(
                    Component.translatable(profile.isWhitelist()
                            ? "gui.maidoverdrive.filter.mode.whitelist"
                            : "gui.maidoverdrive.filter.mode.blacklist"),
                    btn -> {
                        TaskFilterProfile p = currentProfile();
                        applyClientData(localData.withProfile(taskId(), p.withWhitelist(!p.isWhitelist())));
                        page = 0;
                        syncAndRebuild();
                    }).bounds(startX, startY, 80, 16).build());

            this.addRenderableWidget(Button.builder(
                    Component.translatable(profile.isVeinMode()
                            ? "gui.maidoverdrive.filter.vein.on"
                            : "gui.maidoverdrive.filter.vein.off"),
                    btn -> {
                        TaskFilterProfile p = currentProfile();
                        applyClientData(localData.withProfile(taskId(), p.withVeinMode(!p.isVeinMode())));
                        syncAndRebuild();
                    }).bounds(startX + 83, startY, 78, 16).build());
        }

        // Row 2: Auto-Deposit toggle + Preset + Clear (shared across all gathering tasks)
        Tooltip presetTooltip = Tooltip.create(getPresetTooltip(profile.isWhitelist()));
        this.addRenderableWidget(Button.builder(
                Component.translatable(localData.isAutoDeposit()
                        ? "gui.maidoverdrive.filter.deposit.on"
                        : "gui.maidoverdrive.filter.deposit.off"),
                btn -> {
                    applyClientData(localData.withAutoDeposit(!localData.isAutoDeposit()));
                    syncAndRebuild();
                })
                .tooltip(Tooltip.create(Component.translatable("gui.maidoverdrive.filter.deposit.tooltip")))
                .bounds(startX, startY + 18, 70, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.filter.preset"),
                btn -> {
                    applyTaskPreset();
                    syncAndRebuild();
                })
                .tooltip(presetTooltip)
                .bounds(startX + 72, startY + 18, 44, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.filter.clear"),
                btn -> {
                    TaskFilterProfile p = currentProfile();
                    applyClientData(localData.withProfile(taskId(), p.withActiveEntries(List.of())));
                    page = 0;
                    syncAndRebuild();
                }).bounds(startX + 118, startY + 18, 43, 16).build());

        // Row 3: Manual Input EditBox + Add button + Visual Pick button
        this.inputBox = new EditBox(this.font, startX, startY + 38, 92, 16, Component.literal("Block ID or #tag"));
        this.inputBox.setMaxLength(96);
        this.inputBox.setHint(Component.literal("minecraft:iron_ore"));
        this.addRenderableWidget(this.inputBox);

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.filter.add"),
                btn -> addFromInput()).bounds(startX + 94, startY + 38, 32, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.filter.pick"),
                btn -> Minecraft.getInstance().setScreen(new BlockPickerScreen(
                        this,
                        this.maid,
                        this.localData,
                        updated -> {
                            applyClientData(updated);
                            OverdriveNetwork.CHANNEL.sendToServer(
                                    new SyncBlockFilterPacket(this.maid.getId(), updated));
                        }
                ))).bounds(startX + 128, startY + 38, 33, 16).build());

        // Row 4..7: Paginated active block entries with delete buttons
        List<String> entries = profile.getActiveEntries();
        int maxPage = Math.max(0, (entries.size() - 1) / ROWS_PER_PAGE);
        if (page > maxPage) page = maxPage;

        int listY = startY + 58;
        int startIndex = page * ROWS_PER_PAGE;
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = startIndex + i;
            if (idx >= entries.size()) break;
            final String entry = entries.get(idx);
            this.addRenderableWidget(Button.builder(Component.literal("X"), btn -> {
                TaskFilterProfile p = currentProfile();
                List<String> next = new ArrayList<>(p.getActiveEntries());
                next.remove(entry);
                applyClientData(localData.withProfile(taskId(), p.withActiveEntries(next)));
                syncAndRebuild();
            }).bounds(startX + 145, listY + i * 14, 16, 12).build());
        }

        // Pagination + Unlink Chest row
        int footerY = listY + ROWS_PER_PAGE * 14 + 4;
        if (entries.size() > ROWS_PER_PAGE) {
            this.addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
                if (page > 0) {
                    page--;
                    rebuildWidgets();
                }
            }).bounds(startX, footerY, 18, 14).build());

            this.addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
                if ((page + 1) * ROWS_PER_PAGE < entries.size()) {
                    page++;
                    rebuildWidgets();
                }
            }).bounds(startX + 22, footerY, 18, 14).build());
        }

        if (localData.getLinkedChest().isPresent()) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.filter.clear_chest"),
                    btn -> {
                        applyClientData(localData.withLinkedChest(Optional.empty()));
                        syncAndRebuild();
                    }).bounds(startX + 116, footerY, 45, 14).build());
        }
    }

    @Override
    protected void renderAddition(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        super.renderAddition(graphics, mouseX, mouseY, partialTicks);
        int startX = this.leftPos + 86;
        int listY = this.topPos + 28 + 58;

        List<String> entries = currentProfile().getActiveEntries();
        int startIndex = page * ROWS_PER_PAGE;
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = startIndex + i;
            if (idx >= entries.size()) break;
            String label = entries.get(idx);
            if (label.length() > 24) {
                label = label.substring(0, 21) + "...";
            }
            graphics.drawString(this.font, label, startX + 2, listY + i * 14 + 2, 0x333333, false);
        }

        int chestY = listY + ROWS_PER_PAGE * 14 + 6;
        Component chestText;
        int chestColor;
        if (!localData.isAutoDeposit()) {
            chestText = Component.translatable("gui.maidoverdrive.filter.chest.disabled");
            chestColor = 0x884444;
        } else {
            chestText = localData.getLinkedChest()
                    .map(pos -> Component.translatable("gui.maidoverdrive.filter.chest", pos.getX(), pos.getY(), pos.getZ()))
                    .orElseGet(() -> Component.translatable("gui.maidoverdrive.filter.chest.none"));
            chestColor = 0x225588;
        }
        int textX = entries.size() > ROWS_PER_PAGE ? startX + 44 : startX + 2;
        graphics.drawString(this.font, chestText, textX, chestY, chestColor, false);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.inputBox != null && this.inputBox.isFocused()) {
            if (keyCode == 257 || keyCode == 335) {
                addFromInput();
                return true;
            }
            if (this.inputBox.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
            if (keyCode != 256) {
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void addFromInput() {
        if (this.inputBox == null) return;
        String text = this.inputBox.getValue().trim().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) return;
        if (!text.contains(":") && !text.startsWith("#")) {
            text = "minecraft:" + text;
        }
        TaskFilterProfile profile = currentProfile();
        List<String> next = new ArrayList<>(profile.getActiveEntries());
        if (!next.contains(text)) {
            next.add(text);
            applyClientData(localData.withProfile(taskId(), profile.withActiveEntries(next)));
            this.inputBox.setValue("");
            syncAndRebuild();
        }
    }

    private void applyTaskPreset() {
        TaskFilterProfile profile = currentProfile();
        List<String> preset = BlockFilterHelper.getPresetForTask(this.maid.getTask(), profile.isWhitelist());
        applyClientData(localData.withProfile(taskId(), profile.withActiveEntries(preset)));
        page = 0;
    }

    private void syncAndRebuild() {
        OverdriveNetwork.CHANNEL.sendToServer(new SyncBlockFilterPacket(this.maid.getId(), localData));
        this.rebuildWidgets();
    }
}
