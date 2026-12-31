package com.maidoverdrive.gui;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.client.gui.entity.maid.task.MaidTaskConfigGui;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.RancherConfig;
import com.maidoverdrive.data.BlockFilterData.SorterOutputEntry;
import com.maidoverdrive.data.BlockFilterData.StripMinerConfig;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.network.SyncBlockFilterPacket;
import com.maidoverdrive.task.*;
import com.maidoverdrive.util.BlockFilterHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.*;

/**
 * Interactive Task Config GUI integrated directly into Touhou Little Maid's native Maid Screen.
 * Supports visual Block Picker, Copy/Paste Maid Config, Multi-Chest Overflow,
 * Home Mode Work Radius, and dedicated configuration panels for Strip-Miner, Rancher, Sorter,
 * Crafter, Trader, Lighter, Chef, Bonemealer, and Composter.
 */
public class BlockFilterConfigGui extends MaidTaskConfigGui<BlockFilterConfigContainer> {
    private static final int ROWS_PER_PAGE = 3;
    private static final String[] DIR_LABELS = {"N", "E", "S", "W"};

    private static BlockFilterData copiedConfigClipboard = null;

    public static void clearClipboard() {
        copiedConfigClipboard = null;
    }

    private BlockFilterData localData;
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

    private boolean isGatheringFilterTask() {
        IMaidTask t = this.maid.getTask();
        return t instanceof TaskLumberjack || t instanceof TaskMiner || t instanceof TaskShoveler;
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

    private Component getRadiusValueComponent() {
        int r = localData.getWorkRadius();
        if (r <= 0) {
            return Component.translatable("gui.maidoverdrive.filter.radius.auto");
        }
        return Component.translatable("gui.maidoverdrive.filter.radius.value", r);
    }

    private void addRadiusButtons(int startX, int radiusY, int height) {
        Tooltip radiusTooltip = Tooltip.create(Component.translatable("gui.maidoverdrive.filter.radius.tooltip"));

        this.addRenderableWidget(Button.builder(Component.literal("-"), btn -> {
            int next = BlockFilterHelper.stepWorkRadius(localData.getWorkRadius(), -1);
            if (next != localData.getWorkRadius()) {
                applyClientData(localData.withWorkRadius(next));
                syncAndRebuild();
            }
        }).tooltip(radiusTooltip).bounds(startX + 80, radiusY, 16, height).build());

        this.addRenderableWidget(Button.builder(Component.literal("+"), btn -> {
            int next = BlockFilterHelper.stepWorkRadius(localData.getWorkRadius(), 1);
            if (next != localData.getWorkRadius()) {
                applyClientData(localData.withWorkRadius(next));
                syncAndRebuild();
            }
        }).tooltip(radiusTooltip).bounds(startX + 145, radiusY, 16, height).build());
    }

    private void addCopyPasteButtons(int x, int y, int btnW, int height) {
        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.config.copy"),
                btn -> {
                    copiedConfigClipboard = localData;
                    this.rebuildWidgets();
                })
                .tooltip(Tooltip.create(Component.translatable("gui.maidoverdrive.config.copy.tooltip")))
                .bounds(x, y, btnW, height).build());

        Button pasteBtn = Button.builder(
                Component.translatable("gui.maidoverdrive.config.paste"),
                btn -> {
                    if (copiedConfigClipboard != null) {
                        boolean includeChests = MaidOverdriveConfig.COPY_CONFIG_INCLUDES_CHEST.get();
                        applyClientData(localData.copyFrom(copiedConfigClipboard, includeChests));
                        page = 0;
                        syncAndRebuild();
                    }
                })
                .tooltip(Tooltip.create(Component.translatable("gui.maidoverdrive.config.paste.tooltip")))
                .bounds(x + btnW + 2, y, btnW, height).build();
        pasteBtn.active = copiedConfigClipboard != null;
        this.addRenderableWidget(pasteBtn);
    }

    @Override
    protected void initAdditionWidgets() {
        super.initAdditionWidgets();
        this.localData = BlockFilterHelper.getFilterData(this.maid);

        int startX = this.leftPos + 86;
        int startY = this.topPos + 28;
        IMaidTask task = this.maid.getTask();

        if (isGatheringFilterTask()) {
            initGatheringWidgets(startX, startY);
        } else if (task instanceof TaskStripMiner) {
            initStripMinerWidgets(startX, startY);
        } else if (task instanceof TaskRancher) {
            initRancherWidgets(startX, startY);
        } else if (task instanceof TaskSorter) {
            initSorterWidgets(startX, startY);
        } else if (task instanceof TaskCrafter) {
            initCrafterWidgets(startX, startY);
        } else if (task instanceof TaskTrader) {
            initTraderWidgets(startX, startY);
        } else {
            initSimpleTaskWidgets(startX, startY);
        }
    }

    private void initGatheringWidgets(int startX, int startY) {
        TaskFilterProfile profile = currentProfile();
        boolean isLumberjack = this.maid.getTask() instanceof TaskLumberjack;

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

        // Row 3: Visual Block Picker button + Copy/Paste Config buttons
        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.filter.pick_blocks"),
                btn -> Minecraft.getInstance().setScreen(new BlockPickerScreen(
                        this,
                        this.maid,
                        this.localData,
                        updated -> {
                            applyClientData(updated);
                            OverdriveNetwork.CHANNEL.sendToServer(
                                    new SyncBlockFilterPacket(this.maid.getId(), updated));
                        }
                ))).bounds(startX, startY + 37, 87, 16).build());

        addCopyPasteButtons(startX + 89, startY + 37, 35, 16);

        // Row 4..6: Paginated active block entries (3 rows) with delete buttons
        List<String> entries = profile.getActiveEntries();
        int maxPage = Math.max(0, (entries.size() - 1) / ROWS_PER_PAGE);
        if (page > maxPage) page = maxPage;

        int listY = startY + 57;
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

        addRadiusButtons(startX, startY + 101, 14);

        int footerY = startY + 118;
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

    private void initStripMinerWidgets(int startX, int startY) {
        StripMinerConfig sm = localData.getStripMinerConfig();

        this.addRenderableWidget(Button.builder(
                Component.translatable(sm.quarryMode()
                        ? "gui.maidoverdrive.strip_miner.mode.quarry"
                        : "gui.maidoverdrive.strip_miner.mode.tunnel"),
                btn -> {
                    applyClientData(localData.withStripMinerConfig(sm.withQuarryMode(!sm.quarryMode())));
                    syncAndRebuild();
                }).bounds(startX, startY, 96, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.strip_miner.dir",
                        DIR_LABELS[Math.floorMod(sm.tunnelDirection(), 4)]),
                btn -> {
                    applyClientData(localData.withStripMinerConfig(sm.withTunnelDirection(sm.tunnelDirection() + 1)));
                    syncAndRebuild();
                }).bounds(startX + 99, startY, 62, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable(sm.bridgeHazards()
                        ? "gui.maidoverdrive.strip_miner.bridge.on"
                        : "gui.maidoverdrive.strip_miner.bridge.off"),
                btn -> {
                    applyClientData(localData.withStripMinerConfig(sm.withBridgeHazards(!sm.bridgeHazards())));
                    syncAndRebuild();
                }).bounds(startX, startY + 20, 80, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable(localData.isAutoDeposit()
                        ? "gui.maidoverdrive.filter.deposit.on"
                        : "gui.maidoverdrive.filter.deposit.off"),
                btn -> {
                    applyClientData(localData.withAutoDeposit(!localData.isAutoDeposit()));
                    syncAndRebuild();
                }).bounds(startX + 83, startY + 20, 78, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable(localData.isUseAdjacentOverflow()
                        ? "gui.maidoverdrive.overflow.on"
                        : "gui.maidoverdrive.overflow.off"),
                btn -> {
                    applyClientData(localData.withUseAdjacentOverflow(!localData.isUseAdjacentOverflow()));
                    syncAndRebuild();
                }).bounds(startX, startY + 40, 80, 16).build());

        Button clearQuarryBtn = Button.builder(
                Component.translatable("gui.maidoverdrive.strip_miner.clear_area"),
                btn -> {
                    applyClientData(localData.withStripMinerConfig(
                            sm.withCorners(Optional.empty(), Optional.empty()).withQuarryMode(false)));
                    syncAndRebuild();
                }).bounds(startX + 83, startY + 40, 78, 16).build();
        clearQuarryBtn.active = sm.hasMarkedArea();
        this.addRenderableWidget(clearQuarryBtn);

        addRadiusButtons(startX, startY + 80, 16);

        addCopyPasteButtons(startX, startY + 112, 46, 16);
        if (localData.getLinkedChest().isPresent()) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.filter.clear_chest"),
                    btn -> {
                        applyClientData(localData.withLinkedChest(Optional.empty()));
                        syncAndRebuild();
                    }).bounds(startX + 116, startY + 112, 45, 16).build());
        }
    }

    private void initRancherWidgets(int startX, int startY) {
        RancherConfig rc = localData.getRancherConfig();

        this.addRenderableWidget(Button.builder(Component.literal("-"), btn -> {
            applyClientData(localData.withRancherConfig(rc.withMobCap(rc.mobCap() - 2)));
            syncAndRebuild();
        }).bounds(startX + 80, startY, 16, 16).build());

        this.addRenderableWidget(Button.builder(Component.literal("+"), btn -> {
            applyClientData(localData.withRancherConfig(rc.withMobCap(rc.mobCap() + 2)));
            syncAndRebuild();
        }).bounds(startX + 145, startY, 16, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable(rc.butcherMode()
                        ? "gui.maidoverdrive.rancher.butcher.on"
                        : "gui.maidoverdrive.rancher.butcher.off"),
                btn -> {
                    applyClientData(localData.withRancherConfig(rc.withButcherMode(!rc.butcherMode())));
                    syncAndRebuild();
                }).bounds(startX, startY + 20, 78, 16).build());

        this.addRenderableWidget(Button.builder(Component.literal("-"), btn -> {
            applyClientData(localData.withRancherConfig(rc.withKeepCount(rc.keepCount() - 1)));
            syncAndRebuild();
        }).bounds(startX + 80, startY + 20, 16, 16).build());

        this.addRenderableWidget(Button.builder(Component.literal("+"), btn -> {
            applyClientData(localData.withRancherConfig(rc.withKeepCount(rc.keepCount() + 1)));
            syncAndRebuild();
        }).bounds(startX + 145, startY + 20, 16, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable(rc.shearSheep()
                        ? "gui.maidoverdrive.rancher.shear.on"
                        : "gui.maidoverdrive.rancher.shear.off"),
                btn -> {
                    applyClientData(localData.withRancherConfig(rc.withShearSheep(!rc.shearSheep())));
                    syncAndRebuild();
                }).bounds(startX, startY + 40, 78, 16).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable(rc.milkCows()
                        ? "gui.maidoverdrive.rancher.milk.on"
                        : "gui.maidoverdrive.rancher.milk.off"),
                btn -> {
                    applyClientData(localData.withRancherConfig(rc.withMilkCows(!rc.milkCows())));
                    syncAndRebuild();
                }).bounds(startX + 83, startY + 40, 78, 16).build());

        addRadiusButtons(startX, startY + 64, 16);

        addCopyPasteButtons(startX, startY + 112, 46, 16);
        if (localData.getLinkedChest().isPresent()) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.filter.clear_chest"),
                    btn -> {
                        applyClientData(localData.withLinkedChest(Optional.empty()));
                        syncAndRebuild();
                    }).bounds(startX + 116, startY + 112, 45, 16).build());
        }
    }

    private void initSorterWidgets(int startX, int startY) {
        List<SorterOutputEntry> outputs = localData.getSorterOutputs();
        int maxPage = Math.max(0, (outputs.size() - 1) / ROWS_PER_PAGE);
        if (page > maxPage) page = maxPage;

        int listY = startY + 24;
        int startIndex = page * ROWS_PER_PAGE;
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = startIndex + i;
            if (idx >= outputs.size()) break;
            SorterOutputEntry entry = outputs.get(idx);
            final BlockPos entryPos = entry.pos();

            this.addRenderableWidget(Button.builder(
                    Component.translatable(entry.filter().isBlank()
                            ? "gui.maidoverdrive.sorter.auto"
                            : "gui.maidoverdrive.sorter.filtered"),
                    btn -> {
                        List<String> current = entry.filter().isBlank()
                                ? List.of()
                                : Arrays.stream(entry.filter().split(","))
                                        .map(String::trim).filter(s -> !s.isEmpty()).toList();
                        Minecraft.getInstance().setScreen(new ItemPickerScreen(
                                this,
                                ItemPickerScreen.PickerMode.SORTER_FILTER,
                                current,
                                8,
                                selected -> {
                                    List<SorterOutputEntry> next = new ArrayList<>(localData.getSorterOutputs());
                                    for (int j = 0; j < next.size(); j++) {
                                        if (next.get(j).pos().equals(entryPos)) {
                                            next.set(j, next.get(j).withFilter(String.join(",", selected)));
                                            applyClientData(localData.withSorterOutputs(next));
                                            OverdriveNetwork.CHANNEL.sendToServer(
                                                    new SyncBlockFilterPacket(this.maid.getId(), localData));
                                            break;
                                        }
                                    }
                                }
                        ));
                    }).bounds(startX + 100, listY + i * 16, 43, 14).build());

            this.addRenderableWidget(Button.builder(Component.literal("X"), btn -> {
                List<SorterOutputEntry> next = new ArrayList<>(localData.getSorterOutputs());
                if (next.removeIf(e -> e.pos().equals(entryPos))) {
                    applyClientData(localData.withSorterOutputs(next));
                    syncAndRebuild();
                }
            }).bounds(startX + 145, listY + i * 16, 16, 14).build());
        }

        if (outputs.size() > ROWS_PER_PAGE) {
            this.addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
                if (page > 0) {
                    page--;
                    rebuildWidgets();
                }
            }).bounds(startX, startY + 76, 18, 14).build());

            this.addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
                if ((page + 1) * ROWS_PER_PAGE < outputs.size()) {
                    page++;
                    rebuildWidgets();
                }
            }).bounds(startX + 22, startY + 76, 18, 14).build());
        }

        addRadiusButtons(startX, startY + 94, 14);
        addCopyPasteButtons(startX, startY + 112, 46, 16);
    }

    private void initCrafterWidgets(int startX, int startY) {
        int maxRecipes = MaidOverdriveConfig.CRAFTER_MAX_RECIPES.get();
        List<String> recipes = localData.getCrafterRecipes();

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.crafter.pick", recipes.size(), maxRecipes),
                btn -> Minecraft.getInstance().setScreen(new ItemPickerScreen(
                        this,
                        ItemPickerScreen.PickerMode.CRAFTER_RECIPES,
                        recipes,
                        maxRecipes,
                        selected -> {
                            applyClientData(localData.withCrafterRecipes(selected));
                            OverdriveNetwork.CHANNEL.sendToServer(
                                    new SyncBlockFilterPacket(this.maid.getId(), localData));
                        }
                ))).bounds(startX, startY, 161, 16).build());

        int maxPage = Math.max(0, (recipes.size() - 1) / ROWS_PER_PAGE);
        if (page > maxPage) page = maxPage;

        int listY = startY + 22;
        int startIndex = page * ROWS_PER_PAGE;
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            final int idx = startIndex + i;
            if (idx >= recipes.size()) break;
            this.addRenderableWidget(Button.builder(Component.literal("X"), btn -> {
                List<String> next = new ArrayList<>(localData.getCrafterRecipes());
                if (idx < next.size()) {
                    next.remove(idx);
                    applyClientData(localData.withCrafterRecipes(next));
                    syncAndRebuild();
                }
            }).bounds(startX + 145, listY + i * 16, 16, 14).build());
        }

        if (recipes.size() > ROWS_PER_PAGE) {
            this.addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
                if (page > 0) {
                    page--;
                    rebuildWidgets();
                }
            }).bounds(startX, startY + 72, 18, 14).build());

            this.addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
                if ((page + 1) * ROWS_PER_PAGE < recipes.size()) {
                    page++;
                    rebuildWidgets();
                }
            }).bounds(startX + 22, startY + 72, 18, 14).build());
        }

        addRadiusButtons(startX, startY + 90, 14);
        addCopyPasteButtons(startX, startY + 112, 46, 16);
    }

    private void initTraderWidgets(int startX, int startY) {
        List<String> targets = localData.getTraderTargets();

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.trader.pick", targets.size()),
                btn -> Minecraft.getInstance().setScreen(new ItemPickerScreen(
                        this,
                        ItemPickerScreen.PickerMode.TRADER_ITEMS,
                        targets,
                        BlockFilterData.MAX_TRADER_TARGETS,
                        selected -> {
                            applyClientData(localData.withTraderTargets(selected));
                            OverdriveNetwork.CHANNEL.sendToServer(
                                    new SyncBlockFilterPacket(this.maid.getId(), localData));
                        }
                ))).bounds(startX, startY, 161, 16).build());

        int maxPage = Math.max(0, (targets.size() - 1) / ROWS_PER_PAGE);
        if (page > maxPage) page = maxPage;

        int listY = startY + 22;
        int startIndex = page * ROWS_PER_PAGE;
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = startIndex + i;
            if (idx >= targets.size()) break;
            final String entry = targets.get(idx);
            this.addRenderableWidget(Button.builder(Component.literal("X"), btn -> {
                List<String> next = new ArrayList<>(localData.getTraderTargets());
                next.remove(entry);
                applyClientData(localData.withTraderTargets(next));
                syncAndRebuild();
            }).bounds(startX + 145, listY + i * 16, 16, 14).build());
        }

        if (targets.size() > ROWS_PER_PAGE) {
            this.addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
                if (page > 0) {
                    page--;
                    rebuildWidgets();
                }
            }).bounds(startX, startY + 72, 18, 14).build());

            this.addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
                if ((page + 1) * ROWS_PER_PAGE < targets.size()) {
                    page++;
                    rebuildWidgets();
                }
            }).bounds(startX + 22, startY + 72, 18, 14).build());
        }

        addRadiusButtons(startX, startY + 90, 14);
        addCopyPasteButtons(startX, startY + 112, 46, 16);
    }

    private void initSimpleTaskWidgets(int startX, int startY) {
        addRadiusButtons(startX, startY + 4, 16);

        this.addRenderableWidget(Button.builder(
                Component.translatable(localData.isUseAdjacentOverflow()
                        ? "gui.maidoverdrive.overflow.on"
                        : "gui.maidoverdrive.overflow.off"),
                btn -> {
                    applyClientData(localData.withUseAdjacentOverflow(!localData.isUseAdjacentOverflow()));
                    syncAndRebuild();
                }).bounds(startX, startY + 26, 95, 16).build());

        if (localData.getLinkedChest().isPresent()) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.filter.clear_chest"),
                    btn -> {
                        applyClientData(localData.withLinkedChest(Optional.empty()));
                        syncAndRebuild();
                    }).bounds(startX + 116, startY + 50, 45, 16).build());
        }

        if (localData.getOverflowChest().isPresent()) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.filter.clear_chest"),
                    btn -> {
                        applyClientData(localData.withOverflowChest(Optional.empty()));
                        syncAndRebuild();
                    }).bounds(startX + 116, startY + 70, 45, 16).build());
        }

        addCopyPasteButtons(startX, startY + 108, 52, 16);
    }

    @Override
    protected void renderAddition(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        super.renderAddition(graphics, mouseX, mouseY, partialTicks);
        int startX = this.leftPos + 86;
        int startY = this.topPos + 28;
        IMaidTask task = this.maid.getTask();

        if (isGatheringFilterTask()) {
            renderGatheringText(graphics, startX, startY);
        } else if (task instanceof TaskStripMiner) {
            renderStripMinerText(graphics, startX, startY);
        } else if (task instanceof TaskRancher) {
            renderRancherText(graphics, startX, startY);
        } else if (task instanceof TaskSorter) {
            renderSorterText(graphics, startX, startY);
        } else if (task instanceof TaskCrafter) {
            renderCrafterText(graphics, startX, startY);
        } else if (task instanceof TaskTrader) {
            renderTraderText(graphics, startX, startY);
        } else {
            renderSimpleTaskText(graphics, startX, startY);
        }
    }

    private void renderGatheringText(GuiGraphics graphics, int startX, int startY) {
        int listY = startY + 57;
        List<String> entries = currentProfile().getActiveEntries();
        int startIndex = page * ROWS_PER_PAGE;
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = startIndex + i;
            if (idx >= entries.size()) break;
            String label = truncate(entries.get(idx), 24);
            graphics.drawString(this.font, label, startX + 2, listY + i * 14 + 2, 0x333333, false);
        }

        int radiusY = startY + 101;
        graphics.drawString(this.font, Component.translatable("gui.maidoverdrive.filter.radius.label"),
                startX + 2, radiusY + 3, 0x333333, false);
        graphics.drawCenteredString(this.font, getRadiusValueComponent(),
                startX + 120, radiusY + 3, 0x225588);

        int chestY = startY + 120;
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
        int maxW = (localData.getLinkedChest().isPresent() ? (startX + 114) : (startX + 160)) - textX;
        drawEllipsized(graphics, chestText, textX, chestY, Math.max(24, maxW), chestColor);
    }

    private void renderStripMinerText(GuiGraphics graphics, int startX, int startY) {
        StripMinerConfig sm = localData.getStripMinerConfig();
        Component areaText = sm.hasMarkedArea()
                ? Component.translatable("gui.maidoverdrive.strip_miner.area.set")
                : Component.translatable("gui.maidoverdrive.strip_miner.area.none");
        graphics.drawString(this.font, areaText, startX + 2, startY + 62, 0x225588, false);

        graphics.drawString(this.font, Component.translatable("gui.maidoverdrive.filter.radius.label"),
                startX + 2, startY + 84, 0x333333, false);
        graphics.drawCenteredString(this.font, getRadiusValueComponent(),
                startX + 120, startY + 84, 0x225588);
    }

    private void renderRancherText(GuiGraphics graphics, int startX, int startY) {
        RancherConfig rc = localData.getRancherConfig();
        graphics.drawString(this.font, Component.translatable("gui.maidoverdrive.rancher.cap.label"),
                startX + 2, startY + 4, 0x333333, false);
        graphics.drawCenteredString(this.font, Component.literal(String.valueOf(rc.mobCap())),
                startX + 120, startY + 4, 0x225588);

        graphics.drawCenteredString(this.font,
                Component.translatable("gui.maidoverdrive.rancher.keep.value", rc.keepCount()),
                startX + 120, startY + 24, 0x225588);

        graphics.drawString(this.font, Component.translatable("gui.maidoverdrive.filter.radius.label"),
                startX + 2, startY + 68, 0x333333, false);
        graphics.drawCenteredString(this.font, getRadiusValueComponent(),
                startX + 120, startY + 68, 0x225588);

        Component chestText = localData.getLinkedChest()
                .map(pos -> Component.translatable("gui.maidoverdrive.filter.chest", pos.getX(), pos.getY(), pos.getZ()))
                .orElseGet(() -> Component.translatable("gui.maidoverdrive.filter.chest.none"));
        drawEllipsized(graphics, chestText, startX + 2, startY + 90, 156, 0x225588);
    }

    private void renderSorterText(GuiGraphics graphics, int startX, int startY) {
        Component inText = localData.getLinkedChest()
                .map(p -> Component.translatable("gui.maidoverdrive.sorter.input", p.getX(), p.getY(), p.getZ()))
                .orElseGet(() -> Component.translatable("gui.maidoverdrive.sorter.input.none"));
        drawEllipsized(graphics, inText, startX + 2, startY + 2, 156, 0x225588);
        graphics.drawString(this.font,
                Component.translatable("gui.maidoverdrive.sorter.outputs_count", localData.getSorterOutputs().size()),
                startX + 2, startY + 13, 0x444444, false);

        List<SorterOutputEntry> outputs = localData.getSorterOutputs();
        int listY = startY + 24;
        int startIndex = page * ROWS_PER_PAGE;
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = startIndex + i;
            if (idx >= outputs.size()) break;
            SorterOutputEntry e = outputs.get(idx);
            String label = e.pos().getX() + "," + e.pos().getY() + "," + e.pos().getZ();
            drawEllipsized(graphics, Component.literal(label), startX + 2, listY + i * 16 + 3, 96, 0x333333);
        }

        graphics.drawString(this.font, Component.translatable("gui.maidoverdrive.filter.radius.label"),
                startX + 2, startY + 97, 0x333333, false);
        graphics.drawCenteredString(this.font, getRadiusValueComponent(),
                startX + 120, startY + 97, 0x225588);
    }

    private void renderCrafterText(GuiGraphics graphics, int startX, int startY) {
        List<String> recipes = localData.getCrafterRecipes();
        int listY = startY + 22;
        int startIndex = page * ROWS_PER_PAGE;
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = startIndex + i;
            if (idx >= recipes.size()) break;
            graphics.drawString(this.font, truncate(recipes.get(idx), 23),
                    startX + 2, listY + i * 16 + 3, 0x333333, false);
        }

        Component chestText = localData.getLinkedChest()
                .map(p -> Component.translatable("gui.maidoverdrive.crafter.chest", p.getX(), p.getY(), p.getZ()))
                .orElseGet(() -> Component.translatable("gui.maidoverdrive.crafter.chest.none"));
        int chestX = recipes.size() > ROWS_PER_PAGE ? startX + 44 : startX + 2;
        int chestMaxW = (startX + 160) - chestX;
        drawEllipsized(graphics, chestText, chestX, startY + 75, Math.max(40, chestMaxW), 0x225588);

        graphics.drawString(this.font, Component.translatable("gui.maidoverdrive.filter.radius.label"),
                startX + 2, startY + 93, 0x333333, false);
        graphics.drawCenteredString(this.font, getRadiusValueComponent(),
                startX + 120, startY + 93, 0x225588);
    }

    private void renderTraderText(GuiGraphics graphics, int startX, int startY) {
        List<String> targets = localData.getTraderTargets();
        int listY = startY + 22;
        int startIndex = page * ROWS_PER_PAGE;
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = startIndex + i;
            if (idx >= targets.size()) break;
            graphics.drawString(this.font, truncate(targets.get(idx), 23),
                    startX + 2, listY + i * 16 + 3, 0x333333, false);
        }
        graphics.drawString(this.font, Component.translatable("gui.maidoverdrive.filter.radius.label"),
                startX + 2, startY + 93, 0x333333, false);
        graphics.drawCenteredString(this.font, getRadiusValueComponent(),
                startX + 120, startY + 93, 0x225588);
    }

    private void renderSimpleTaskText(GuiGraphics graphics, int startX, int startY) {
        int radiusY = startY + 4;
        graphics.drawString(this.font, Component.translatable("gui.maidoverdrive.filter.radius.label"),
                startX + 2, radiusY + 4, 0x333333, false);
        graphics.drawCenteredString(this.font, getRadiusValueComponent(),
                startX + 120, radiusY + 4, 0x225588);

        Component chestText = localData.getLinkedChest()
                .map(pos -> Component.translatable("gui.maidoverdrive.filter.chest", pos.getX(), pos.getY(), pos.getZ()))
                .orElseGet(() -> Component.translatable("gui.maidoverdrive.filter.chest.none"));
        int chestMaxW = localData.getLinkedChest().isPresent() ? 112 : 156;
        drawEllipsized(graphics, chestText, startX + 2, startY + 54, chestMaxW, 0x225588);

        Component ovText = localData.getOverflowChest()
                .map(pos -> Component.translatable("gui.maidoverdrive.overflow.chest", pos.getX(), pos.getY(), pos.getZ()))
                .orElseGet(() -> Component.translatable("gui.maidoverdrive.overflow.chest.none"));
        int ovMaxW = localData.getOverflowChest().isPresent() ? 112 : 156;
        drawEllipsized(graphics, ovText, startX + 2, startY + 74, ovMaxW, 0x886611);
    }

    private void drawEllipsized(GuiGraphics graphics, Component text, int x, int y, int maxWidth, int color) {
        String raw = text.getString();
        if (this.font.width(raw) <= maxWidth) {
            graphics.drawString(this.font, raw, x, y, color, false);
        } else {
            int ellipsisW = this.font.width("...");
            String clipped = this.font.plainSubstrByWidth(raw, Math.max(0, maxWidth - ellipsisW)) + "...";
            graphics.drawString(this.font, clipped, x, y, color, false);
        }
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) return "";
        return s.length() > maxLen ? s.substring(0, maxLen - 3) + "..." : s;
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
