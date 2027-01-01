package com.maidoverdrive.gui;

import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.network.SelectCookedFoodPacket;
import com.maidoverdrive.util.DynamicFoodCatalog;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Let the Maid Cook Something!" dynamic food-picker GUI supporting vanilla and modded foods.
 */
@OnlyIn(Dist.CLIENT)
public class MaidFoodPickerScreen extends Screen {
    private final int maidEntityId;
    private final String maidName;
    private EditBox searchBox;
    private List<DynamicFoodCatalog.FoodOption> filtered = new ArrayList<>();
    private int scrollRow = 0;

    private int guiLeft;
    private int guiTop;
    private static final int GUI_W = 248;
    private static final int GUI_H = 198;
    private static final int COLS = 9;
    private static final int ROWS = 5;
    private static final int CELL = 24;

    public MaidFoodPickerScreen(int maidEntityId, String maidName) {
        super(Component.translatable("gui.maidoverdrive.cook.title", maidName));
        this.maidEntityId = maidEntityId;
        this.maidName = maidName;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    protected void init() {
        super.init();
        this.guiLeft = (this.width - GUI_W) / 2;
        this.guiTop = (this.height - GUI_H) / 2;
        this.searchBox = new EditBox(this.font, guiLeft + 12, guiTop + 26, GUI_W - 24, 16, Component.literal("Search food"));
        this.searchBox.setResponder(s -> { scrollRow = 0; refreshFilter(); });
        addRenderableWidget(this.searchBox);
        refreshFilter();
    }

    private void refreshFilter() {
        String q = searchBox != null ? searchBox.getValue().trim().toLowerCase(Locale.ROOT) : "";
        filtered = new ArrayList<>();
        for (DynamicFoodCatalog.FoodOption opt : DynamicFoodCatalog.getCatalog()) {
            String name = new ItemStack(opt.item()).getHoverName().getString().toLowerCase(Locale.ROOT);
            if (q.isEmpty() || name.contains(q) || opt.itemId().toLowerCase(Locale.ROOT).contains(q)) {
                filtered.add(opt);
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        g.fill(guiLeft, guiTop, guiLeft + GUI_W, guiTop + GUI_H, 0xEE181B26);
        g.renderOutline(guiLeft, guiTop, GUI_W, GUI_H, 0xFFFFAA66);
        g.drawCenteredString(this.font, this.title, guiLeft + GUI_W / 2, guiTop + 10, 0xFFFFDD99);

        int gridX = guiLeft + 16;
        int gridY = guiTop + 50;
        DynamicFoodCatalog.FoodOption hovered = null;

        int totalRows = (filtered.size() + COLS - 1) / COLS;
        scrollRow = Math.max(0, Math.min(scrollRow, Math.max(0, totalRows - ROWS)));

        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int idx = (r + scrollRow) * COLS + c;
                if (idx >= filtered.size()) break;
                DynamicFoodCatalog.FoodOption opt = filtered.get(idx);
                int cx = gridX + c * CELL;
                int cy = gridY + r * CELL;
                boolean isHover = mouseX >= cx && mouseX < cx + 22 && mouseY >= cy && mouseY < cy + 22;
                g.fill(cx, cy, cx + 22, cy + 22, isHover ? 0xDD3A4560 : 0xAA10131C);
                g.renderItem(new ItemStack(opt.item()), cx + 3, cy + 3);
                if (isHover) hovered = opt;
            }
        }

        if (hovered != null) {
            ItemStack st = new ItemStack(hovered.item());
            g.drawCenteredString(this.font, st.getHoverName().getString() + " (+" + hovered.nutrition() + " food)",
                    guiLeft + GUI_W / 2, guiTop + GUI_H - 18, 0xAAFFAA);
        } else {
            g.drawCenteredString(this.font, Component.translatable("gui.maidoverdrive.cook.hint"),
                    guiLeft + GUI_W / 2, guiTop + GUI_H - 18, 0xAAAAAA);
        }

        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int gridX = guiLeft + 16;
            int gridY = guiTop + 50;
            for (int r = 0; r < ROWS; r++) {
                for (int c = 0; c < COLS; c++) {
                    int idx = (r + scrollRow) * COLS + c;
                    if (idx >= filtered.size()) break;
                    int cx = gridX + c * CELL;
                    int cy = gridY + r * CELL;
                    if (mouseX >= cx && mouseX < cx + 22 && mouseY >= cy && mouseY < cy + 22) {
                        OverdriveNetwork.CHANNEL.sendToServer(new SelectCookedFoodPacket(maidEntityId, filtered.get(idx).itemId()));
                        onClose();
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        scrollRow = Math.max(0, scrollRow - (int) Math.signum(delta));
        return true;
    }
}
