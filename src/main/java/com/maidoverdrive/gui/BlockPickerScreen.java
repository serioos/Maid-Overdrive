package com.maidoverdrive.gui;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.task.TaskLumberjack;
import com.maidoverdrive.task.TaskMiner;
import com.maidoverdrive.task.TaskShoveler;
import com.maidoverdrive.util.BlockFilterHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;
import java.util.function.Consumer;

/**
 * Visual icon-grid block picker screen with live search, Select All / Unselect All,
 * and click-to-toggle selection scoped strictly to the maid's active task and active
 * Whitelist/Blacklist mode. Batches changes and syncs once on close.
 */
public class BlockPickerScreen extends Screen {
    private static final int PANEL_W = 256;
    private static final int PANEL_H = 216;
    private static final int COLS = 10;
    private static final int ROWS = 6;
    private static final int PER_PAGE = COLS * ROWS;
    private static final int CELL_SIZE = 22;

    private static final Map<String, List<BlockOption>> OPTION_CACHE = new HashMap<>();

    private record BlockOption(String id, String displayName, String sortKey, String searchText, ItemStack icon, boolean priority) {}

    private final Screen parent;
    private final String taskId;
    private final boolean isWhitelistMode;
    private final Consumer<BlockFilterData> onUpdate;

    private BlockFilterData currentData;
    private final Set<String> selectedIds;
    private final List<BlockOption> allEligible;
    private List<BlockOption> filtered = new ArrayList<>();

    private EditBox searchBox;
    private Button prevBtn;
    private Button nextBtn;
    private Button selectedOnlyBtn;
    private Button selectAllBtn;

    private boolean selectedOnly = false;
    private boolean dirty = false;
    private int page = 0;
    private int panelX;
    private int panelY;
    private int gridX;
    private int gridY;

    public BlockPickerScreen(Screen parent, EntityMaid maid, BlockFilterData initialData,
                             Consumer<BlockFilterData> onUpdate) {
        super(Component.translatable("gui.maidoverdrive.picker.title",
                initialData.getProfile(BlockFilterHelper.getTaskId(maid)).getActiveEntries().size()));
        this.parent = parent;
        this.taskId = BlockFilterHelper.getTaskId(maid);
        this.currentData = initialData;
        this.onUpdate = onUpdate;
        TaskFilterProfile profile = initialData.getProfile(this.taskId);
        this.isWhitelistMode = profile.isWhitelist();
        this.selectedIds = new LinkedHashSet<>(profile.getActiveEntries());
        this.allEligible = getOrBuildEligibleBlocks(maid.getTask(), this.isWhitelistMode);
    }

    public static void clearCache() {
        OPTION_CACHE.clear();
    }

    private static List<BlockOption> getOrBuildEligibleBlocks(IMaidTask task, boolean isWhitelist) {
        String key = (task != null ? task.getUid().toString() : "default") + ":" + isWhitelist;
        return OPTION_CACHE.computeIfAbsent(key, k -> collectEligibleBlocks(task, isWhitelist));
    }

    private static List<BlockOption> collectEligibleBlocks(IMaidTask task, boolean isWhitelist) {
        List<BlockOption> options = new ArrayList<>();
        Set<String> blacklistPriority = null;
        if (!isWhitelist) {
            if (task instanceof TaskMiner) {
                blacklistPriority = new HashSet<>(BlockFilterHelper.PRESET_MINER_BLACKLIST);
            } else if (task instanceof TaskShoveler) {
                blacklistPriority = new HashSet<>(BlockFilterHelper.PRESET_SHOVELER_BLACKLIST);
            } else if (task instanceof TaskLumberjack) {
                blacklistPriority = new HashSet<>(BlockFilterHelper.PRESET_LUMBERJACK_BLACKLIST);
            }
        }

        for (Map.Entry<ResourceKey<Block>, Block> entry : ForgeRegistries.BLOCKS.getEntries()) {
            Block block = entry.getValue();
            Item item = block.asItem();
            if (item == Items.AIR) {
                continue;
            }
            BlockState state = block.defaultBlockState();
            if (state.isAir() || block.defaultDestroyTime() < 0) {
                continue;
            }

            ResourceLocation rl = entry.getKey().location();
            String idStr = rl.toString();
            boolean eligible = false;
            boolean priority = false;

            if (task instanceof TaskLumberjack) {
                eligible = BlockFilterHelper.isLogLikeBlock(state);
                priority = isWhitelist
                        ? (state.is(BlockTags.LOGS) && !rl.getPath().startsWith("stripped_") && !rl.getPath().endsWith("_wood"))
                        : (blacklistPriority != null && blacklistPriority.contains(idStr));
            } else if (task instanceof TaskMiner) {
                boolean isOre = BlockFilterHelper.isOreLikeBlock(state);
                eligible = isOre || state.is(BlockTags.MINEABLE_WITH_PICKAXE);
                priority = isWhitelist
                        ? isOre
                        : (blacklistPriority != null && blacklistPriority.contains(idStr));
            } else if (task instanceof TaskShoveler) {
                eligible = state.is(BlockTags.MINEABLE_WITH_SHOVEL);
                priority = isWhitelist
                        ? (state.is(BlockTags.SAND)
                                || state.is(Tags.Blocks.GRAVEL)
                                || state.is(BlockTags.DIRT)
                                || block == Blocks.CLAY
                                || block == Blocks.SOUL_SAND
                                || block == Blocks.SOUL_SOIL)
                        : (blacklistPriority != null && blacklistPriority.contains(idStr));
            } else {
                eligible = true;
            }

            if (eligible) {
                ItemStack icon = new ItemStack(item);
                String name = icon.getHoverName().getString();
                String sortKey = name.toLowerCase(Locale.ROOT);
                String search = sortKey + " " + idStr.toLowerCase(Locale.ROOT);
                options.add(new BlockOption(idStr, name, sortKey, search, icon, priority));
            }
        }

        options.sort((a, b) -> {
            if (a.priority() != b.priority()) {
                return a.priority() ? -1 : 1;
            }
            return a.sortKey().compareTo(b.sortKey());
        });
        return List.copyOf(options);
    }

    @Override
    protected void init() {
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = (this.height - PANEL_H) / 2;
        this.gridX = this.panelX + (PANEL_W - COLS * CELL_SIZE) / 2;
        this.gridY = this.panelY + 46;

        String prevQuery = this.searchBox != null ? this.searchBox.getValue() : "";
        this.searchBox = new EditBox(this.font, this.panelX + 12, this.panelY + 22, 152, 18,
                Component.translatable("gui.maidoverdrive.picker.search_hint"));
        this.searchBox.setMaxLength(64);
        this.searchBox.setHint(Component.translatable("gui.maidoverdrive.picker.search_hint"));
        this.searchBox.setValue(prevQuery);
        this.searchBox.setResponder(q -> {
            this.page = 0;
            refreshFiltered();
        });
        this.addRenderableWidget(this.searchBox);
        this.setInitialFocus(this.searchBox);

        this.selectedOnlyBtn = this.addRenderableWidget(Button.builder(
                Component.translatable(selectedOnly
                        ? "gui.maidoverdrive.picker.selected_only.on"
                        : "gui.maidoverdrive.picker.selected_only.off"),
                btn -> {
                    selectedOnly = !selectedOnly;
                    page = 0;
                    btn.setMessage(Component.translatable(selectedOnly
                            ? "gui.maidoverdrive.picker.selected_only.on"
                            : "gui.maidoverdrive.picker.selected_only.off"));
                    refreshFiltered();
                }).bounds(this.panelX + 168, this.panelY + 22, 76, 18).build());

        int footerY = this.panelY + PANEL_H - 26;
        this.prevBtn = this.addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
            if (page > 0) {
                page--;
                updateButtons();
            }
        }).bounds(this.panelX + 12, footerY, 20, 18).build());

        this.nextBtn = this.addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
            if ((page + 1) * PER_PAGE < filtered.size()) {
                page++;
                updateButtons();
            }
        }).bounds(this.panelX + 76, footerY, 20, 18).build());

        this.selectAllBtn = this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.picker.select_all"),
                btn -> toggleSelectAll())
                .bounds(this.panelX + 104, footerY, 80, 18).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.maidoverdrive.picker.done"),
                btn -> this.onClose())
                .bounds(this.panelX + PANEL_W - 64, footerY, 52, 18).build());

        refreshFiltered();
    }

    private boolean areAllFilteredSelected() {
        if (filtered.isEmpty()) return false;
        for (BlockOption opt : filtered) {
            if (!selectedIds.contains(opt.id())) {
                return false;
            }
        }
        return true;
    }

    private void toggleSelectAll() {
        if (filtered.isEmpty()) return;
        if (areAllFilteredSelected()) {
            for (BlockOption opt : filtered) {
                selectedIds.remove(opt.id());
            }
        } else {
            for (BlockOption opt : filtered) {
                selectedIds.add(opt.id());
            }
        }
        dirty = true;
        if (selectedOnly) {
            refreshFiltered();
        } else {
            updateButtons();
        }
    }

    private void refreshFiltered() {
        String query = this.searchBox != null ? this.searchBox.getValue().trim().toLowerCase(Locale.ROOT) : "";
        List<BlockOption> next = new ArrayList<>();
        for (BlockOption opt : allEligible) {
            if (selectedOnly && !selectedIds.contains(opt.id())) {
                continue;
            }
            if (query.isEmpty() || opt.searchText().contains(query)) {
                next.add(opt);
            }
        }
        this.filtered = next;
        int maxPage = Math.max(0, (filtered.size() - 1) / PER_PAGE);
        if (page > maxPage) {
            page = maxPage;
        }
        updateButtons();
    }

    private void updateButtons() {
        if (prevBtn != null) {
            prevBtn.active = page > 0;
        }
        if (nextBtn != null) {
            nextBtn.active = (page + 1) * PER_PAGE < filtered.size();
        }
        if (selectAllBtn != null) {
            selectAllBtn.active = !filtered.isEmpty();
            selectAllBtn.setMessage(Component.translatable(areAllFilteredSelected()
                    ? "gui.maidoverdrive.picker.unselect_all"
                    : "gui.maidoverdrive.picker.select_all"));
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);

        graphics.fill(panelX, panelY, panelX + PANEL_W, panelY + PANEL_H, 0xEE1E2028);
        graphics.renderOutline(panelX, panelY, PANEL_W, PANEL_H, 0xFF5A6275);

        Component titleText = Component.translatable(
                isWhitelistMode ? "gui.maidoverdrive.picker.title.whitelist" : "gui.maidoverdrive.picker.title.blacklist",
                selectedIds.size());
        graphics.drawString(this.font, titleText, panelX + 12, panelY + 8, 0xFFFFFFFF, true);

        int totalPages = Math.max(1, (filtered.size() + PER_PAGE - 1) / PER_PAGE);
        String pageLabel = (page + 1) + "/" + totalPages;
        int labelW = this.font.width(pageLabel);
        graphics.drawString(this.font, pageLabel, panelX + 54 - labelW / 2, panelY + PANEL_H - 21, 0xFFCCCCCC, false);

        super.render(graphics, mouseX, mouseY, partialTick);

        BlockOption hovered = null;
        int startIdx = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE; i++) {
            int idx = startIdx + i;
            if (idx >= filtered.size()) break;

            BlockOption opt = filtered.get(idx);
            int col = i % COLS;
            int row = i / COLS;
            int cx = gridX + col * CELL_SIZE;
            int cy = gridY + row * CELL_SIZE;

            boolean isSelected = selectedIds.contains(opt.id());
            boolean isHovered = mouseX >= cx && mouseX < cx + CELL_SIZE - 2
                    && mouseY >= cy && mouseY < cy + CELL_SIZE - 2;

            int bg = isSelected ? 0xAA226B3A : (isHovered ? 0xAA3A4258 : 0xAA2A2D38);
            int border = isSelected ? 0xFF4ADE80 : (isHovered ? 0xFFFFFFFF : 0xFF3E4454);
            graphics.fill(cx, cy, cx + CELL_SIZE - 2, cy + CELL_SIZE - 2, bg);
            graphics.renderOutline(cx, cy, CELL_SIZE - 2, CELL_SIZE - 2, border);

            graphics.renderItem(opt.icon(), cx + 2, cy + 2);

            if (isHovered) {
                hovered = opt;
            }
        }

        if (hovered != null) {
            boolean isSelected = selectedIds.contains(hovered.id());
            List<Component> tip = List.of(
                    Component.literal(hovered.displayName()).withStyle(ChatFormatting.WHITE),
                    Component.literal(hovered.id()).withStyle(ChatFormatting.GRAY),
                    Component.translatable(isSelected
                            ? "gui.maidoverdrive.picker.tooltip.selected"
                            : "gui.maidoverdrive.picker.tooltip.unselected")
                            .withStyle(isSelected ? ChatFormatting.GREEN : ChatFormatting.YELLOW)
            );
            graphics.renderComponentTooltip(this.font, tip, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int startIdx = page * PER_PAGE;
            for (int i = 0; i < PER_PAGE; i++) {
                int idx = startIdx + i;
                if (idx >= filtered.size()) break;

                int col = i % COLS;
                int row = i / COLS;
                int cx = gridX + col * CELL_SIZE;
                int cy = gridY + row * CELL_SIZE;

                if (mouseX >= cx && mouseX < cx + CELL_SIZE - 2
                        && mouseY >= cy && mouseY < cy + CELL_SIZE - 2) {
                    toggleBlock(filtered.get(idx).id());
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (delta < 0 && (page + 1) * PER_PAGE < filtered.size()) {
            page++;
            updateButtons();
            return true;
        } else if (delta > 0 && page > 0) {
            page--;
            updateButtons();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private void toggleBlock(String blockId) {
        if (selectedIds.contains(blockId)) {
            selectedIds.remove(blockId);
        } else {
            selectedIds.add(blockId);
        }
        dirty = true;
        Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        if (selectedOnly) {
            refreshFiltered();
        } else {
            updateButtons();
        }
    }

    private void commitSelection() {
        TaskFilterProfile currentProfile = currentData.getProfile(this.taskId);
        TaskFilterProfile updatedProfile = currentProfile.withActiveEntries(new ArrayList<>(selectedIds));
        currentData = currentData.withProfile(this.taskId, updatedProfile);
        onUpdate.accept(currentData);
        dirty = false;
    }

    @Override
    public void onClose() {
        if (dirty) {
            commitSelection();
        }
        Minecraft.getInstance().setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
