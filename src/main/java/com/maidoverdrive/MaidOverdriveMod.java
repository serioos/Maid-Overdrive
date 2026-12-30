package com.maidoverdrive;

import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.gui.BlockFilterConfigContainer;
import com.maidoverdrive.gui.ClientSetup;
import com.maidoverdrive.item.MaidBindingWandItem;
import com.maidoverdrive.network.OverdriveNetwork;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(MaidOverdriveMod.MOD_ID)
public class MaidOverdriveMod {
    public static final String MOD_ID = "maidoverdrive";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MOD_ID);

    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, MOD_ID);

    public static final RegistryObject<Item> BINDING_WAND = ITEMS.register("binding_wand",
            () -> new MaidBindingWandItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<MenuType<BlockFilterConfigContainer>> BLOCK_FILTER_MENU =
            MENUS.register("block_filter_config",
                    () -> IForgeMenuType.create((windowId, inv, data) ->
                            new BlockFilterConfigContainer(windowId, inv, data.readInt())));

    public MaidOverdriveMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ITEMS.register(modBus);
        MENUS.register(modBus);

        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, MaidOverdriveConfig.SPEC);

        modBus.addListener(this::commonSetup);
        modBus.addListener(this::addCreative);

        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> modBus.addListener(ClientSetup::onClientSetup));
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(OverdriveNetwork::register);
        LOGGER.info("Maid Overdrive initialized: AI optimization and expanded tasks ready.");
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(BINDING_WAND);
        }
    }
}
