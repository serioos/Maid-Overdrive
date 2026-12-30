package com.maidoverdrive.task;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.gui.BlockFilterConfigContainer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.Nullable;

/**
 * Base class for Maid Overdrive tasks that expose the interactive Block Filter & Chest Link Config GUI.
 */
public abstract class AbstractFilterableTask implements IMaidTask {

    @Nullable
    @Override
    public MenuProvider getTaskConfigGuiProvider(EntityMaid maid) {
        final int entityId = maid.getId();
        return new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.translatable("gui.maidoverdrive.filter.title");
            }

            @Override
            public AbstractContainerMenu createMenu(int index, Inventory playerInventory, Player player) {
                return new BlockFilterConfigContainer(index, playerInventory, entityId);
            }
        };
    }
}
