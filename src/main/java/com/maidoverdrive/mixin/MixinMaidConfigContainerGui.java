package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.client.gui.entity.maid.AbstractMaidContainerGui;
import com.github.tartaricacid.touhoulittlemaid.client.gui.entity.maid.config.MaidConfigContainerGui;
import com.github.tartaricacid.touhoulittlemaid.client.gui.widget.button.MaidConfigButton;
import com.github.tartaricacid.touhoulittlemaid.inventory.container.config.MaidConfigContainer;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.network.ToggleAutoAttackPacket;
import com.maidoverdrive.util.BlockFilterHelper;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Adds the individual per-maid "Auto-Attack" toggle into Touhou Little Maid's native
 * Maid Config tab and adjusts vertical button spacing so all config toggles fit cleanly
 * inside the panel without overlapping the player inventory.
 */
@Mixin(value = MaidConfigContainerGui.class, remap = false)
public abstract class MixinMaidConfigContainerGui extends AbstractMaidContainerGui<MaidConfigContainer> {

    protected MixinMaidConfigContainerGui(MaidConfigContainer container, Inventory inv, Component title) {
        super(container, inv, title);
    }

    @Inject(method = "initAdditionWidgets", at = @At("TAIL"))
    private void maidoverdrive$addAutoAttackButton(CallbackInfo ci) {
        if (this.maid == null) {
            return;
        }
        int startX = this.leftPos + 86;
        boolean enabled = BlockFilterHelper.getFilterData(this.maid).isAutoAttack();

        MaidConfigButton autoAttackBtn = new MaidConfigButton(
                startX,
                this.topPos + 156,
                Component.translatable("gui.maidoverdrive.maid_config.auto_attack"),
                Component.translatable("gui.touhou_little_maid.maid_config.value." + enabled),
                btn -> {
                    BlockFilterData current = BlockFilterHelper.getFilterData(this.maid);
                    boolean next = !current.isAutoAttack();
                    if (OverdriveTaskDataKeys.BLOCK_FILTER != null) {
                        this.maid.setData(OverdriveTaskDataKeys.BLOCK_FILTER, current.withAutoAttack(next));
                    }
                    btn.setValue(Component.translatable("gui.touhou_little_maid.maid_config.value." + next));
                    OverdriveNetwork.CHANNEL.sendToServer(new ToggleAutoAttackPacket(this.maid.getId(), next));
                }
        );
        this.addRenderableWidget(autoAttackBtn);

        // Compact vertical spacing cleanly so 9+ MaidConfigButtons fit inside the 108px inner frame (topPos+51..159)
        List<MaidConfigButton> configButtons = new ArrayList<>();
        for (GuiEventListener child : this.children()) {
            if (child instanceof MaidConfigButton configBtn) {
                configButtons.add(configBtn);
            }
        }
        if (configButtons.size() >= 9) {
            int step = configButtons.size() <= 9 ? 12 : Math.max(10, 108 / configButtons.size());
            int y = this.topPos + 51;
            for (MaidConfigButton btn : configButtons) {
                btn.setY(y);
                ((AbstractWidgetAccessor) btn).maidoverdrive$setHeight(step);
                y += step;
            }
        }
    }
}
