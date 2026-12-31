package com.maidoverdrive.gui;

import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.util.MaidStatusTracker;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RecipesUpdatedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {

    @SubscribeEvent
    public static void onClientSetup(final FMLClientSetupEvent event) {
        event.enqueueWork(() ->
                MenuScreens.register(MaidOverdriveMod.BLOCK_FILTER_MENU.get(), BlockFilterConfigGui::new));
    }

    @Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class ClientForgeEvents {
        @SubscribeEvent
        public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            MaidStatusTracker.clearClientCache();
            BlockPickerScreen.clearCache();
            ItemPickerScreen.clearCache();
            BlockFilterConfigGui.clearClipboard();
        }

        @SubscribeEvent
        public static void onRecipesUpdated(RecipesUpdatedEvent event) {
            ItemPickerScreen.clearCache();
        }

        private ClientForgeEvents() {}
    }

    private ClientSetup() {}
}
