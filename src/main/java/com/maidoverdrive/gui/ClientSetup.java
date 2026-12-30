package com.maidoverdrive.gui;

import com.maidoverdrive.MaidOverdriveMod;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

public final class ClientSetup {
    public static void onClientSetup(final FMLClientSetupEvent event) {
        event.enqueueWork(() ->
                MenuScreens.register(MaidOverdriveMod.BLOCK_FILTER_MENU.get(), BlockFilterConfigGui::new));
    }

    private ClientSetup() {}
}
