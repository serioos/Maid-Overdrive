package com.maidoverdrive.gui;

import com.maidoverdrive.network.ExecuteMerchantBarterPacket;
import com.maidoverdrive.network.OpenMerchantBarterPacket;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.util.MerchantBarterCatalog;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Client-side Merchant Barter Exchange GUI displaying comparable category-locked offers,
 * exchange ratios, and remaining daily stock caps.
 */
@OnlyIn(Dist.CLIENT)
public class MerchantBarterScreen extends Screen {
    private static final int PANEL_W = 280;
    private static final int PANEL_H = 210;

    private final OpenMerchantBarterPacket data;
    private ItemStack inputDisplay = ItemStack.EMPTY;

    public MerchantBarterScreen(OpenMerchantBarterPacket data) {
        super(Component.translatable("gui.maidoverdrive.merchant.title", data.maidName));
        this.data = data;
    }

    @Override
    protected void init() {
        super.init();
        Item inItem = ForgeRegistries.ITEMS.getValue(data.inputItemId);
        inputDisplay = inItem != null ? new ItemStack(inItem) : ItemStack.EMPTY;

        int left = (this.width - PANEL_W) / 2;
        int top = (this.height - PANEL_H) / 2;

        int rowY = top + 48;
        for (int i = 0; i < data.offers.size() && i < 5; i++) {
            MerchantBarterCatalog.BarterOffer offer = data.offers.get(i);
            Button btn = Button.builder(
                    Component.translatable("gui.maidoverdrive.merchant.barter_btn"),
                    b -> OverdriveNetwork.CHANNEL.sendToServer(
                            new ExecuteMerchantBarterPacket(data.maidEntityId, data.inputItemId, offer.outputItemId()))
            ).bounds(left + PANEL_W - 66, rowY + 3, 56, 20).build();
            btn.active = offer.remainingStock() > 0;
            this.addRenderableWidget(btn);
            rowY += 28;
        }

        this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> this.onClose())
                .bounds(left + PANEL_W / 2 - 40, top + PANEL_H - 24, 80, 18).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        int left = (this.width - PANEL_W) / 2;
        int top = (this.height - PANEL_H) / 2;

        g.fill(left, top, left + PANEL_W, top + PANEL_H, 0xEE1A1B26);
        g.renderOutline(left, top, PANEL_W, PANEL_H, 0xFFD4AF37);

        g.drawCenteredString(this.font, this.title, left + PANEL_W / 2, top + 8, 0xFFD4AF37);
        String catLabel = Component.translatable("gui.maidoverdrive.merchant.category." + data.categoryId).getString();
        g.drawCenteredString(this.font,
                Component.translatable("gui.maidoverdrive.merchant.offering", inputDisplay.getHoverName(), catLabel),
                left + PANEL_W / 2, top + 24, 0xCCCCCC);

        int rowY = top + 48;
        for (int i = 0; i < data.offers.size() && i < 5; i++) {
            MerchantBarterCatalog.BarterOffer offer = data.offers.get(i);
            g.fill(left + 10, rowY, left + PANEL_W - 10, rowY + 25, 0x662B2E42);

            Item outItem = ForgeRegistries.ITEMS.getValue(offer.outputItemId());
            ItemStack outStack = outItem != null ? new ItemStack(outItem, offer.outputCount()) : ItemStack.EMPTY;

            // Input icon + count
            g.renderItem(inputDisplay, left + 14, rowY + 4);
            g.drawString(this.font, offer.inputCount() + "x ->", left + 34, rowY + 9, 0xFFFFFF);

            // Output icon + count + name
            g.renderItem(outStack, left + 66, rowY + 4);
            String outLabel = offer.outputCount() + "x " + outStack.getHoverName().getString();
            if (outLabel.length() > 16) outLabel = outLabel.substring(0, 15) + "..";
            g.drawString(this.font, outLabel, left + 86, rowY + 4, 0xA8FFAA);

            // Stock indicator
            int stockColor = offer.remainingStock() > 0 ? 0xAAAAAA : 0xFF6666;
            g.drawString(this.font,
                    Component.translatable("gui.maidoverdrive.merchant.stock", offer.remainingStock(), offer.maxStock()),
                    left + 86, rowY + 15, stockColor);

            rowY += 28;
        }

        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
