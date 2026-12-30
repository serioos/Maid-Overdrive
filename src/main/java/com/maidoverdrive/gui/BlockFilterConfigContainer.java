package com.maidoverdrive.gui;

import com.github.tartaricacid.touhoulittlemaid.inventory.container.task.TaskConfigContainer;
import com.maidoverdrive.MaidOverdriveMod;
import net.minecraft.world.entity.player.Inventory;

public class BlockFilterConfigContainer extends TaskConfigContainer {
    public BlockFilterConfigContainer(int id, Inventory inventory, int entityId) {
        super(MaidOverdriveMod.BLOCK_FILTER_MENU.get(), id, inventory, entityId);
    }
}
