package com.maidoverdrive.gui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;
import java.util.function.Consumer;

/**
 * Reusable visual icon-grid item/recipe/block picker screen used by:
 * - Crafter: pick up to N (default 3) craftable recipe outputs.
 * - Trader: pick desired items to buy from villagers.
 * - Sorter: pick item filter(s) for a manually linked output chest.
 * - Chest Filter: pick blocks & items for a world chest via Binding Wand left-click,
 *   including a "From Chest" button and colorful vertical preset index tabs on the left.
 * Caches option lists client-side and batch-syncs once on close.
 */
public class ItemPickerScreen extends Screen {
    private static final int PANEL_W = 256;
    private static final int PANEL_H = 216;
    private static final int COLS = 10;
    private static final int ROWS = 6;
    private static final int PER_PAGE = COLS * ROWS;
    private static final int CELL_SIZE = 22;

    // Vertical index tab geometry (2 columns x 11 rows along the left edge of the Chest Filter panel)
    private static final int TAB_SIZE = 18;
    private static final int TAB_STEP = 19;
    private static final int TABS_PER_COL = 11;

    public enum PickerMode {
        CRAFTER_RECIPES,
        TRADER_ITEMS,
        SORTER_FILTER,
        CHEST_FILTER
    }

    private record ItemOption(String id, String displayName, String sortKey, String searchText, String modSearch, ItemStack icon, boolean priority) {}

    private static final Map<PickerMode, List<ItemOption>> OPTION_CACHE = new EnumMap<>(PickerMode.class);

    private static final Set<String> COMMON_TRADER_ITEMS = Set.of(
            "minecraft:emerald", "minecraft:enchanted_book", "minecraft:golden_carrot",
            "minecraft:ender_pearl", "minecraft:glowstone", "minecraft:glass",
            "minecraft:bookshelf", "minecraft:name_tag", "minecraft:redstone",
            "minecraft:lapis_lazuli", "minecraft:experience_bottle", "minecraft:lantern",
            "minecraft:diamond_pickaxe", "minecraft:diamond_axe", "minecraft:diamond_shovel",
            "minecraft:diamond_sword", "minecraft:diamond_chestplate", "minecraft:diamond_helmet",
            "minecraft:diamond_leggings", "minecraft:diamond_boots", "minecraft:quartz_block",
            "minecraft:brick", "minecraft:cooked_cod", "minecraft:bread", "minecraft:apple"
    );

    private final Screen parent;
    private final PickerMode mode;
    private final int maxSelections;
    private final Consumer<List<String>> onUpdate;
    private final List<String> chestContents;

    private final Set<String> selectedIds;
    private final List<ItemOption> allOptions;
    private final List<ChestFilterPresets.PresetTab> presetTabs;
    private List<ItemOption> filtered = new ArrayList<>();

    private EditBox searchBox;
    private Button prevBtn;
    private Button nextBtn;
    private Button selectedOnlyBtn;
    private Button selectAllBtn;
    private Button fromChestBtn;

    private ChestFilterPresets.PresetTab previewPreset = null;
    private Set<String> previewPresetSet = null;
    private boolean selectedOnly = false;
    private boolean dirty = false;
    private int page = 0;
    private int panelX;
    private int panelY;
    private int gridX;
    private int gridY;

    public ItemPickerScreen(Screen parent, PickerMode mode, List<String> initialSelected,
                            int maxSelections, Consumer<List<String>> onUpdate) {
        this(parent, mode, initialSelected, List.of(), maxSelections, onUpdate);
    }

    public ItemPickerScreen(Screen parent, PickerMode mode, List<String> initialSelected,
                            List<String> chestContents, int maxSelections, Consumer<List<String>> onUpdate) {
        super(Component.translatable("gui.maidoverdrive.item_picker.title"));
        this.parent = parent;
        this.mode = mode;
        this.maxSelections = Math.max(1, maxSelections);
        this.onUpdate = onUpdate;
        this.chestContents = chestContents != null ? List.copyOf(chestContents) : List.of();
        this.selectedIds = new LinkedHashSet<>(initialSelected);
        this.allOptions = getOrBuildEligibleItems(mode);
        this.presetTabs = (mode == PickerMode.CHEST_FILTER) ? ChestFilterPresets.getPresets() : List.of();
    }

    public static void clearCache() {
        OPTION_CACHE.clear();
        ChestFilterPresets.clearCache();
    }

    private static List<ItemOption> getOrBuildEligibleItems(PickerMode mode) {
        // Share full item/block list cache between SORTER_FILTER and CHEST_FILTER
        PickerMode cacheKey = (mode == PickerMode.CHEST_FILTER) ? PickerMode.SORTER_FILTER : mode;
        List<ItemOption> cached = OPTION_CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        List<ItemOption> built = collectEligibleItems(cacheKey);
        if (!built.isEmpty()) {
            OPTION_CACHE.put(cacheKey, built);
        }
        return built;
    }

    private static String buildModSearchText(String namespace, Map<String, String> modNameCache) {
        return modNameCache.computeIfAbsent(namespace, ns -> {
            String nsLower = ns.toLowerCase(Locale.ROOT);
            String displayName = ModList.get().getModContainerById(ns)
                    .map(c -> c.getModInfo().getDisplayName())
                    .orElse(ns);
            String displayLower = displayName.toLowerCase(Locale.ROOT);
            String compact = displayLower.replaceAll("[^a-z0-9]", "");
            String nsCompact = nsLower.replaceAll("[^a-z0-9]", "");
            return nsLower + " " + nsCompact + " " + displayLower + " " + compact;
        });
    }

    private static List<ItemOption> collectEligibleItems(PickerMode mode) {
        List<ItemOption> options = new ArrayList<>();
        Map<String, String> modNameCache = new HashMap<>();

        if (mode == PickerMode.CRAFTER_RECIPES) {
            Minecraft mc = Minecraft.getInstance();
            Set<String> seen = new HashSet<>();
            if (mc.level != null) {
                for (CraftingRecipe recipe : mc.level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
                    if (recipe.isSpecial()) continue;
                    ItemStack out = recipe.getResultItem(mc.level.registryAccess());
                    if (out.isEmpty()) continue;
                    ResourceLocation key = ForgeRegistries.ITEMS.getKey(out.getItem());
                    if (key == null) continue;
                    String idStr = key.toString();
                    if (!seen.add(idStr)) continue;
                    String name = out.getHoverName().getString();
                    String sortKey = name.toLowerCase(Locale.ROOT);
                    String search = sortKey + " " + idStr.toLowerCase(Locale.ROOT);
                    options.add(new ItemOption(idStr, name, sortKey, search, buildModSearchText(key.getNamespace(), modNameCache), out.copyWithCount(1), false));
                }
            }
            options.sort(Comparator.comparing(ItemOption::sortKey));
            return List.copyOf(options);
        }

        Set<Map.Entry<ResourceKey<Item>, Item>> entries = ForgeRegistries.ITEMS.getEntries();
        options = new ArrayList<>(entries.size());
        for (Map.Entry<ResourceKey<Item>, Item> entry : entries) {
            Item item = entry.getValue();
            if (item == Items.AIR) continue;
            String idStr = entry.getKey().location().toString();
            ItemStack icon = new ItemStack(item);
            String name = icon.getHoverName().getString();
            String sortKey = name.toLowerCase(Locale.ROOT);
            String search = sortKey + " " + idStr.toLowerCase(Locale.ROOT);
            boolean priority = (mode == PickerMode.TRADER_ITEMS) && COMMON_TRADER_ITEMS.contains(idStr);
            options.add(new ItemOption(idStr, name, sortKey, search, buildModSearchText(entry.getKey().location().getNamespace(), modNameCache), icon, priority));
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
        // Shift slightly right in CHEST_FILTER mode if the screen is narrow so the left index tabs always fit cleanly
        int centeredX = (this.width - PANEL_W) / 2;
        if (mode == PickerMode.CHEST_FILTER && centeredX < 44) {
            this.panelX = Math.min(this.width - PANEL_W - 4, 44);
        } else {
            this.panelX = centeredX;
        }
        this.panelY = (this.height - PANEL_H) / 2;
        this.gridX = this.panelX + (PANEL_W - COLS * CELL_SIZE) / 2;
        this.gridY = this.panelY + 46;

        String prevQuery = this.searchBox != null ? this.searchBox.getValue() : "";
        if (mode == PickerMode.CHEST_FILTER) {
            this.searchBox = new EditBox(this.font, this.panelX + 10, this.panelY + 22, 102, 18,
                    Component.translatable("gui.maidoverdrive.item_picker.search_hint"));
        } else {
            this.searchBox = new EditBox(this.font, this.panelX + 12, this.panelY + 22, 152, 18,
                    Component.translatable("gui.maidoverdrive.item_picker.search_hint"));
        }
        this.searchBox.setMaxLength(64);
        this.searchBox.setHint(Component.translatable("gui.maidoverdrive.item_picker.search_hint"));
        this.searchBox.setValue(prevQuery);
        this.searchBox.setResponder(q -> {
            this.page = 0;
            refreshFiltered();
        });
        this.addRenderableWidget(this.searchBox);
        this.setInitialFocus(this.searchBox);

        if (mode == PickerMode.CHEST_FILTER) {
            Component fromChestTip = chestContents.isEmpty()
                    ? Component.translatable("gui.maidoverdrive.picker.from_chest.empty")
                    : Component.translatable("gui.maidoverdrive.picker.from_chest.tooltip", chestContents.size());
            this.fromChestBtn = this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.picker.from_chest"),
                    btn -> applyChestContents())
                    .tooltip(Tooltip.create(fromChestTip))
                    .bounds(this.panelX + 114, this.panelY + 22, 64, 18).build());
            this.fromChestBtn.active = !chestContents.isEmpty();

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
                    }).bounds(this.panelX + 180, this.panelY + 22, 66, 18).build());
        } else {
            this.fromChestBtn = null;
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
        }

        int footerY = this.panelY + PANEL_H - 26;
        if (mode == PickerMode.CHEST_FILTER) {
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
            }).bounds(this.panelX + 70, footerY, 20, 18).build());

            this.selectAllBtn = this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.picker.select_all"),
                    btn -> toggleSelectAll())
                    .bounds(this.panelX + 92, footerY, 70, 18).build());

            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.filter.clear"),
                    btn -> {
                        if (!selectedIds.isEmpty()) {
                            selectedIds.clear();
                            dirty = true;
                            refreshFiltered();
                        }
                    }).bounds(this.panelX + 164, footerY, 34, 18).build());

            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.picker.done"),
                    btn -> this.onClose())
                    .bounds(this.panelX + 200, footerY, 44, 18).build());
        } else {
            this.selectAllBtn = null;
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

            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.filter.clear"),
                    btn -> {
                        if (!selectedIds.isEmpty()) {
                            selectedIds.clear();
                            dirty = true;
                            refreshFiltered();
                        }
                    }).bounds(this.panelX + 114, footerY, 64, 18).build());

            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.maidoverdrive.picker.done"),
                    btn -> this.onClose())
                    .bounds(this.panelX + PANEL_W - 64, footerY, 52, 18).build());
        }

        refreshFiltered();
    }

    private void applyChestContents() {
        if (chestContents.isEmpty()) {
            return;
        }
        selectedIds.clear();
        for (String id : chestContents) {
            if (selectedIds.size() >= maxSelections) break;
            selectedIds.add(id);
        }
        dirty = true;
        Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        refreshFiltered();
    }

    private int countSelectedInPreset(ChestFilterPresets.PresetTab tab) {
        int count = 0;
        for (String id : tab.itemIds()) {
            if (selectedIds.contains(id)) {
                count++;
            }
        }
        return count;
    }

    private void handlePresetTabClick(ChestFilterPresets.PresetTab tab, int mouseButton) {
        if (tab.itemIds().isEmpty()) {
            return;
        }
        if (Screen.hasShiftDown() && mouseButton == 0) {
            // Shift+Left-Click toggles previewing this category inside the item grid
            if (previewPreset == tab) {
                previewPreset = null;
                previewPresetSet = null;
            } else {
                previewPreset = tab;
                previewPresetSet = new HashSet<>(tab.itemIds());
            }
            page = 0;
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.15F));
            refreshFiltered();
            return;
        }

        if (mouseButton == 1) {
            // Right-Click: replace filter with ONLY this preset
            selectedIds.clear();
            for (String id : tab.itemIds()) {
                if (selectedIds.size() >= maxSelections) break;
                selectedIds.add(id);
            }
            dirty = true;
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 0.9F));
            refreshFiltered();
            return;
        }

        if (mouseButton == 0) {
            // Left-Click: toggle all items of this preset in the filter
            int selectedCount = countSelectedInPreset(tab);
            if (selectedCount >= tab.itemIds().size()) {
                selectedIds.removeAll(tab.itemIds());
            } else {
                for (String id : tab.itemIds()) {
                    if (selectedIds.size() >= maxSelections) break;
                    selectedIds.add(id);
                }
            }
            dirty = true;
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            refreshFiltered();
        }
    }

    private int getTabX(int index) {
        int col = index / TABS_PER_COL; // 0 = inner column next to panel, 1 = outer column
        return this.panelX - (col + 1) * (TAB_SIZE + 2);
    }

    private int getTabY(int index) {
        int row = index % TABS_PER_COL;
        return this.panelY + 4 + row * TAB_STEP;
    }

    private boolean areAllFilteredSelected() {
        if (filtered.isEmpty()) return false;
        for (ItemOption opt : filtered) {
            if (!selectedIds.contains(opt.id())) {
                return false;
            }
        }
        return true;
    }

    private void toggleSelectAll() {
        if (filtered.isEmpty()) return;
        if (areAllFilteredSelected()) {
            for (ItemOption opt : filtered) {
                selectedIds.remove(opt.id());
            }
        } else {
            for (ItemOption opt : filtered) {
                if (selectedIds.size() >= maxSelections) break;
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

    private static boolean matchesQuery(ItemOption opt, String[] terms) {
        for (String term : terms) {
            if (term.isEmpty()) continue;
            if (term.startsWith("@")) {
                String modTerm = term.substring(1);
                if (modTerm.isEmpty()) continue;
                if (!opt.modSearch().contains(modTerm)) {
                    return false;
                }
            } else if (!opt.searchText().contains(term)) {
                return false;
            }
        }
        return true;
    }

    private void refreshFiltered() {
        String query = this.searchBox != null ? this.searchBox.getValue().trim().toLowerCase(Locale.ROOT) : "";
        String[] terms = query.isEmpty() ? new String[0] : query.split("\\s+");
        List<ItemOption> next = new ArrayList<>();
        for (ItemOption opt : allOptions) {
            if (selectedOnly && !selectedIds.contains(opt.id())) continue;
            if (previewPresetSet != null && !previewPresetSet.contains(opt.id())) continue;
            if (terms.length == 0 || matchesQuery(opt, terms)) {
                next.add(opt);
            }
        }
        this.filtered = next;
        int maxPage = Math.max(0, (filtered.size() - 1) / PER_PAGE);
        if (page > maxPage) page = maxPage;
        updateButtons();
    }

    private void updateButtons() {
        if (prevBtn != null) prevBtn.active = page > 0;
        if (nextBtn != null) nextBtn.active = (page + 1) * PER_PAGE < filtered.size();
        if (selectAllBtn != null) {
            selectAllBtn.active = !filtered.isEmpty();
            selectAllBtn.setMessage(Component.translatable(areAllFilteredSelected()
                    ? "gui.maidoverdrive.picker.unselect_all"
                    : "gui.maidoverdrive.picker.select_all"));
        }
    }

    private static int darkenColor(int argb, float factor) {
        int a = (argb >>> 24) & 0xFF;
        int r = Math.max(0, Math.min(255, Math.round(((argb >>> 16) & 0xFF) * factor)));
        int g = Math.max(0, Math.min(255, Math.round(((argb >>> 8) & 0xFF) * factor)));
        int b = Math.max(0, Math.min(255, Math.round((argb & 0xFF) * factor)));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int lightenColor(int argb, float amount) {
        int a = (argb >>> 24) & 0xFF;
        int r = Math.min(255, Math.round(((argb >>> 16) & 0xFF) + (255 - ((argb >>> 16) & 0xFF)) * amount));
        int g = Math.min(255, Math.round(((argb >>> 8) & 0xFF) + (255 - ((argb >>> 8) & 0xFF)) * amount));
        int b = Math.min(255, Math.round((argb & 0xFF) + (255 - (argb & 0xFF)) * amount));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);

        // Render colorful vertical preset index tabs on the left edge of the Chest Filter panel
        ChestFilterPresets.PresetTab hoveredTab = null;
        if (mode == PickerMode.CHEST_FILTER && !presetTabs.isEmpty()) {
            for (int i = 0; i < presetTabs.size(); i++) {
                ChestFilterPresets.PresetTab tab = presetTabs.get(i);
                int tx = getTabX(i);
                int ty = getTabY(i);
                boolean isHovered = mouseX >= tx && mouseX < tx + TAB_SIZE
                        && mouseY >= ty && mouseY < ty + TAB_SIZE;
                boolean isPreviewing = (previewPreset == tab);
                int selCount = countSelectedInPreset(tab);
                boolean allSelected = !tab.itemIds().isEmpty() && selCount >= tab.itemIds().size();
                boolean partialSelected = selCount > 0 && !allSelected;

                int drawX = (isHovered || isPreviewing) ? (tx - 2) : tx;
                int drawW = (isHovered || isPreviewing) ? (TAB_SIZE + 2) : TAB_SIZE;

                int baseColor = tab.color();
                int fillColor = isHovered ? lightenColor(baseColor, 0.22f) : darkenColor(baseColor, 0.78f);
                int topHighlight = lightenColor(baseColor, 0.35f);
                int borderColor = isPreviewing
                        ? 0xFF38BDF8
                        : (allSelected ? 0xFF4ADE80 : (isHovered ? 0xFFFFFFFF : darkenColor(baseColor, 0.45f)));

                // Bookmark tab body + top accent stripe + outline
                graphics.fill(drawX, ty, drawX + drawW, ty + TAB_SIZE, fillColor);
                graphics.fill(drawX, ty, drawX + 3, ty + TAB_SIZE, baseColor);
                graphics.fill(drawX + 1, ty + 1, drawX + drawW, ty + 2, topHighlight);
                graphics.renderOutline(drawX, ty, drawW, TAB_SIZE, borderColor);

                // Item icon centered on tab
                graphics.renderItem(tab.icon(), drawX + 1, ty + 1);

                // Active/partial indicator dot in top-right corner of tab
                if (allSelected) {
                    graphics.fill(drawX + drawW - 4, ty + 2, drawX + drawW - 1, ty + 5, 0xFF4ADE80);
                } else if (partialSelected) {
                    graphics.fill(drawX + drawW - 4, ty + 2, drawX + drawW - 1, ty + 5, 0xFFFACC15);
                }

                if (isHovered) {
                    hoveredTab = tab;
                }
            }
        }

        graphics.fill(panelX, panelY, panelX + PANEL_W, panelY + PANEL_H, 0xEE1E2028);
        graphics.renderOutline(panelX, panelY, PANEL_W, PANEL_H, 0xFF5A6275);

        boolean atLimit = selectedIds.size() >= maxSelections;
        Component titleText;
        int titleColor;
        if (mode == PickerMode.CHEST_FILTER) {
            if (previewPreset != null) {
                titleText = Component.translatable("gui.maidoverdrive.item_picker.title.chest_filter_preview",
                        Component.translatable(previewPreset.nameKey()), selectedIds.size());
                titleColor = 0xFF7DD3FC;
            } else {
                titleText = Component.translatable("gui.maidoverdrive.item_picker.title.chest_filter", selectedIds.size());
                titleColor = 0xFFFFFFFF;
            }
        } else {
            String titleKey = switch (mode) {
                case CRAFTER_RECIPES -> "gui.maidoverdrive.item_picker.title.crafter";
                case TRADER_ITEMS -> "gui.maidoverdrive.item_picker.title.trader";
                default -> "gui.maidoverdrive.item_picker.title.sorter";
            };
            titleText = Component.translatable(titleKey, selectedIds.size(), maxSelections);
            titleColor = atLimit ? 0xFFFFCC66 : 0xFFFFFFFF;
        }
        graphics.drawString(this.font, titleText, panelX + 12, panelY + 8, titleColor, true);

        int totalPages = Math.max(1, (filtered.size() + PER_PAGE - 1) / PER_PAGE);
        String pageLabel = (page + 1) + "/" + totalPages;
        int labelW = this.font.width(pageLabel);
        int pageCenterX = (mode == PickerMode.CHEST_FILTER) ? (panelX + 51) : (panelX + 54);
        graphics.drawString(this.font, pageLabel, pageCenterX - labelW / 2, panelY + PANEL_H - 21, 0xFFCCCCCC, false);

        super.render(graphics, mouseX, mouseY, partialTick);

        ItemOption hovered = null;
        int startIdx = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE; i++) {
            int idx = startIdx + i;
            if (idx >= filtered.size()) break;

            ItemOption opt = filtered.get(idx);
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
            if (isHovered) hovered = opt;
        }

        if (hoveredTab != null) {
            int total = hoveredTab.itemIds().size();
            int sel = countSelectedInPreset(hoveredTab);
            ChatFormatting countColor = (total > 0 && sel >= total)
                    ? ChatFormatting.GREEN
                    : (sel > 0 ? ChatFormatting.YELLOW : ChatFormatting.GRAY);
            List<Component> tip = List.of(
                    Component.translatable(hoveredTab.nameKey())
                            .withStyle(Style.EMPTY.withColor(hoveredTab.color() & 0xFFFFFF).withBold(true)),
                    Component.translatable("gui.maidoverdrive.preset.tooltip.count", sel, total)
                            .withStyle(countColor),
                    Component.translatable("gui.maidoverdrive.preset.tooltip.left")
                            .withStyle(ChatFormatting.GRAY),
                    Component.translatable("gui.maidoverdrive.preset.tooltip.right")
                            .withStyle(ChatFormatting.GRAY),
                    Component.translatable("gui.maidoverdrive.preset.tooltip.shift")
                            .withStyle(ChatFormatting.AQUA)
            );
            graphics.renderComponentTooltip(this.font, tip, mouseX, mouseY);
        } else if (hovered != null) {
            boolean isSelected = selectedIds.contains(hovered.id());
            Component statusLine;
            if (isSelected) {
                statusLine = Component.translatable("gui.maidoverdrive.picker.tooltip.selected")
                        .withStyle(ChatFormatting.GREEN);
            } else if (atLimit) {
                statusLine = Component.translatable("gui.maidoverdrive.picker.tooltip.limit_reached")
                        .withStyle(ChatFormatting.RED);
            } else {
                statusLine = Component.translatable("gui.maidoverdrive.picker.tooltip.unselected")
                        .withStyle(ChatFormatting.YELLOW);
            }
            List<Component> tip = List.of(
                    Component.literal(hovered.displayName()).withStyle(ChatFormatting.WHITE),
                    Component.literal(hovered.id()).withStyle(ChatFormatting.GRAY),
                    statusLine
            );
            graphics.renderComponentTooltip(this.font, tip, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (mode == PickerMode.CHEST_FILTER && (button == 0 || button == 1) && !presetTabs.isEmpty()) {
            for (int i = 0; i < presetTabs.size(); i++) {
                int tx = getTabX(i);
                int ty = getTabY(i);
                if (mouseX >= tx && mouseX < tx + TAB_SIZE
                        && mouseY >= ty && mouseY < ty + TAB_SIZE) {
                    handlePresetTabClick(presetTabs.get(i), button);
                    return true;
                }
            }
        }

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
                    toggleItem(filtered.get(idx).id());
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

    private void toggleItem(String id) {
        if (selectedIds.contains(id)) {
            selectedIds.remove(id);
            dirty = true;
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        } else if (selectedIds.size() >= maxSelections) {
            // Do not silently evict an existing selection; notify audibly instead
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.VILLAGER_NO, 1.0F, 0.5F));
            return;
        } else {
            selectedIds.add(id);
            dirty = true;
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
        if (selectedOnly) {
            refreshFiltered();
        } else {
            updateButtons();
        }
    }

    private void commitSelection() {
        onUpdate.accept(new ArrayList<>(selectedIds));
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
