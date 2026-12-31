package com.maidoverdrive.gui;

import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.network.SyncChestFilterPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * Client-only helper to open the block & item filter picker screen for a world chest
 * without loading client classes on a dedicated server.
 */
public final class ClientChestFilterHelper {
    public static final int MAX_CHEST_FILTER_ITEMS = 2048;

    public static void openChestFilterScreen(BlockPos chestPos, List<String> currentItems) {
        openChestFilterScreen(chestPos, currentItems, List.of());
    }

    public static void openChestFilterScreen(BlockPos chestPos, List<String> currentItems, List<String> chestContents) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) {
            return;
        }
        mc.setScreen(new ItemPickerScreen(
                null,
                ItemPickerScreen.PickerMode.CHEST_FILTER,
                currentItems,
                chestContents,
                MAX_CHEST_FILTER_ITEMS,
                selected -> OverdriveNetwork.CHANNEL.sendToServer(new SyncChestFilterPacket(chestPos, selected))
        ));
    }

    private ClientChestFilterHelper() {}
}
