package com.maidoverdrive.gui;

import com.github.tartaricacid.touhoulittlemaid.client.gui.entity.maid.task.MaidTaskConfigGui;
import com.maidoverdrive.data.BlockFilterData;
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
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Interactive Task Config GUI integrated directly into Touhou Little Maid's native Maid Screen.
 * Supports manual Block ID/#tag entry, a visual Block Picker window, presets, toggles, and chest unlinking.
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

    @Override
    protected void initAdditionWidgets() {
        super.initAdditionWidgets();
        this.localData = BlockFilterHelper.getFilterData(this.maid);

        int startX = this.leftPos + 86;
        int startY = this.topPos + 28;

        // Row 1: Whitelist/Blacklist + Vein/Tree toggle
        this.addRenderableWidget(Button.builder(
                Component.translatable(localData.isWhitelist()
                        ? "gui.maidoverdrive.filter.mode.whitelist"
                        : "gui.maidoverdrive.filter.mode.blacklist"),
                btn -> {
                    localData = localData.withWhitelist(!localData.isWhitelist());
                    syncAndRebuild();
                }).bounds(startX, startY, 80, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable(localData.isVeinMode()
                        ? "gui.maidoverdrive.filter.vein.on"
                        : "gui.maidoverdrive.filter.vein.off"),
                btn -> {
                    localData = localData.withVeinMode(!localData.isVeinMode());
                    syncAndRebuild();
                }).bounds(startX + 83, startY, 78, 16).build());

        // Row 2: Replant toggle + Preset + Clear
        this.addRenderableWidget(Button.builder(
                Component.translatable(localData.isAutoReplant()
                        ? "gui.maidoverdrive.filter.replant.on"
                        : "gui.maidoverdrive.filter.replant.off"),
                btn -> {
                    localData = localData.withAutoReplant(!localData.isAutoReplant());
                    syncAndRebuild();
                }).bounds(startX, startY + 18, 66, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.filter.preset"),
                btn -> {
                    applyTaskPreset();
                    syncAndRebuild();
                }).bounds(startX + 68, startY + 18, 46, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.filter.clear"),
                btn -> {
                    localData = localData.withEntries(List.of());
                    page = 0;
                    syncAndRebuild();
                }).bounds(startX + 116, startY + 18, 45, 16).build());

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
                            this.localData = updated;
                            OverdriveNetwork.CHANNEL.sendToServer(
                                    new SyncBlockFilterPacket(this.maid.getId(), updated));
                        }
                ))).bounds(startX + 128, startY + 38, 33, 16).build());

        // Row 4..7: Paginated block entries with delete buttons
        List<String> entries = localData.getEntries();
        int maxPage = Math.max(0, (entries.size() - 1) / ROWS_PER_PAGE);
        if (page > maxPage) page = maxPage;

        int listY = startY + 58;
        int startIndex = page * ROWS_PER_PAGE;
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = startIndex + i;
            if (idx >= entries.size()) break;
            final String entry = entries.get(idx);
            this.addRenderableWidget(Button.builder(Component.literal("X"), btn -> {
                List<String> next = new ArrayList<>(localData.getEntries());
                next.remove(entry);
                localData = localData.withEntries(next);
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
                        localData = localData.withLinkedChest(Optional.empty());
                        syncAndRebuild();
                    }).bounds(startX + 116, footerY, 45, 14).build());
        }
    }

    @Override
    protected void renderAddition(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        super.renderAddition(graphics, mouseX, mouseY, partialTicks);
        int startX = this.leftPos + 86;
        int listY = this.topPos + 28 + 58;

        List<String> entries = localData.getEntries();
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
        Component chestText = localData.getLinkedChest()
                .map(pos -> Component.translatable("gui.maidoverdrive.filter.chest", pos.getX(), pos.getY(), pos.getZ()))
                .orElseGet(() -> Component.translatable("gui.maidoverdrive.filter.chest.none"));
        int textX = entries.size() > ROWS_PER_PAGE ? startX + 44 : startX + 2;
        graphics.drawString(this.font, chestText, textX, chestY, 0x225588, false);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.inputBox != null && this.inputBox.isFocused()) {
            if (keyCode == 257 || keyCode == 335) { // Enter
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
        String text = this.inputBox.getValue().trim().toLowerCase();
        if (text.isEmpty()) return;
        if (!text.contains(":") && !text.startsWith("#")) {
            text = "minecraft:" + text;
        }
        List<String> next = new ArrayList<>(localData.getEntries());
        if (!next.contains(text)) {
            next.add(text);
            localData = localData.withEntries(next);
            this.inputBox.setValue("");
            syncAndRebuild();
        }
    }

    private void applyTaskPreset() {
        if (this.maid.getTask() instanceof TaskLumberjack) {
            localData = localData.withEntries(BlockFilterHelper.PRESET_LUMBERJACK);
        } else if (this.maid.getTask() instanceof TaskMiner) {
            localData = localData.withEntries(BlockFilterHelper.PRESET_MINER_VALUABLE);
        } else if (this.maid.getTask() instanceof TaskShoveler) {
            localData = localData.withEntries(BlockFilterHelper.PRESET_SHOVELER);
        } else {
            localData = localData.withEntries(BlockFilterHelper.PRESET_MINER_ORES);
        }
        page = 0;
    }

    private void syncAndRebuild() {
        OverdriveNetwork.CHANNEL.sendToServer(new SyncBlockFilterPacket(this.maid.getId(), localData));
        this.rebuildWidgets();
    }
}
