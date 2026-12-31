package com.maidoverdrive.mixin;

import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Accessor for AbstractWidget.height because Minecraft 1.20.1 Forge does not expose
 * a public setHeight(int) method on AbstractWidget.
 */
@Mixin(AbstractWidget.class)
public interface AbstractWidgetAccessor {
    @Accessor("height")
    void maidoverdrive$setHeight(int height);
}
