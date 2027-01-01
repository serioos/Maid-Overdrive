package com.maidoverdrive;

import com.maidoverdrive.block.DinnerBellBlock;
import com.maidoverdrive.block.DustPileBlock;
import com.maidoverdrive.block.IncineratorBlock;
import com.maidoverdrive.block.IncineratorBlockEntity;
import com.maidoverdrive.block.NoticeBoardBlock;
import com.maidoverdrive.block.NoticeBoardBlockEntity;
import com.maidoverdrive.block.TrashcanBlock;
import com.maidoverdrive.block.TrashcanBlockEntity;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.gui.BlockFilterConfigContainer;
import com.maidoverdrive.item.HouseholdChronicleItem;
import com.maidoverdrive.item.MaidBindingWandItem;
import com.maidoverdrive.item.MaidPropItem;
import com.maidoverdrive.network.OverdriveNetwork;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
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

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, MOD_ID);

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, MOD_ID);

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MOD_ID);

    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, MOD_ID);

    // Blocks
    public static final RegistryObject<Block> NOTICE_BOARD = BLOCKS.register("notice_board",
            () -> new NoticeBoardBlock(BlockBehaviour.Properties.of()
                    .strength(2.0f).sound(SoundType.WOOD).noOcclusion()));

    public static final RegistryObject<Block> DINNER_BELL = BLOCKS.register("dinner_bell",
            () -> new DinnerBellBlock(BlockBehaviour.Properties.of()
                    .strength(3.0f).sound(SoundType.METAL).noOcclusion()));

    public static final RegistryObject<Block> TRASHCAN = BLOCKS.register("trashcan",
            () -> new TrashcanBlock(BlockBehaviour.Properties.of()
                    .strength(2.5f).sound(SoundType.METAL).noOcclusion()));

    public static final RegistryObject<Block> INCINERATOR = BLOCKS.register("incinerator",
            () -> new IncineratorBlock(BlockBehaviour.Properties.of()
                    .strength(3.5f).sound(SoundType.STONE).lightLevel(s -> 7)));

    public static final RegistryObject<Block> DUST_PILE = BLOCKS.register("dust_pile",
            () -> new DustPileBlock(BlockBehaviour.Properties.of()
                    .noCollission().instabreak().randomTicks().sound(SoundType.WOOL).noOcclusion()));

    // Block Entities (all non-ticking!)
    public static final RegistryObject<BlockEntityType<NoticeBoardBlockEntity>> NOTICE_BOARD_BE =
            BLOCK_ENTITIES.register("notice_board",
                    () -> BlockEntityType.Builder.of(NoticeBoardBlockEntity::new, NOTICE_BOARD.get()).build(null));

    public static final RegistryObject<BlockEntityType<TrashcanBlockEntity>> TRASHCAN_BE =
            BLOCK_ENTITIES.register("trashcan",
                    () -> BlockEntityType.Builder.of(TrashcanBlockEntity::new, TRASHCAN.get()).build(null));

    public static final RegistryObject<BlockEntityType<IncineratorBlockEntity>> INCINERATOR_BE =
            BLOCK_ENTITIES.register("incinerator",
                    () -> BlockEntityType.Builder.of(IncineratorBlockEntity::new, INCINERATOR.get()).build(null));

    // Items
    public static final RegistryObject<Item> BINDING_WAND = ITEMS.register("binding_wand",
            () -> new MaidBindingWandItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<Item> NOTICE_BOARD_ITEM = ITEMS.register("notice_board",
            () -> new BlockItem(NOTICE_BOARD.get(), new Item.Properties()));

    public static final RegistryObject<Item> DINNER_BELL_ITEM = ITEMS.register("dinner_bell",
            () -> new BlockItem(DINNER_BELL.get(), new Item.Properties()));

    public static final RegistryObject<Item> TRASHCAN_ITEM = ITEMS.register("trashcan",
            () -> new BlockItem(TRASHCAN.get(), new Item.Properties()));

    public static final RegistryObject<Item> INCINERATOR_ITEM = ITEMS.register("incinerator",
            () -> new BlockItem(INCINERATOR.get(), new Item.Properties()));

    public static final RegistryObject<Item> HOUSEHOLD_CHRONICLE = ITEMS.register("household_chronicle",
            () -> new HouseholdChronicleItem(new Item.Properties().stacksTo(1)));

    // Cleaning props
    public static final RegistryObject<Item> MAID_BROOM = ITEMS.register("maid_broom",
            () -> new MaidPropItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<Item> SCRUB_RAG = ITEMS.register("scrub_rag",
            () -> new MaidPropItem(new Item.Properties().stacksTo(1)));

    // Menus
    public static final RegistryObject<MenuType<BlockFilterConfigContainer>> BLOCK_FILTER_MENU =
            MENUS.register("block_filter_config",
                    () -> IForgeMenuType.create((windowId, inv, data) ->
                            new BlockFilterConfigContainer(windowId, inv, data.readInt())));

    public MaidOverdriveMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ITEMS.register(modBus);
        MENUS.register(modBus);

        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, MaidOverdriveConfig.SPEC);

        modBus.addListener(this::commonSetup);
        modBus.addListener(this::addCreative);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(OverdriveNetwork::register);
        LOGGER.info("Maid Overdrive 2.0 initialized: Performance-First AI & Living Household ready.");
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(BINDING_WAND);
            event.accept(HOUSEHOLD_CHRONICLE);
            event.accept(MAID_BROOM);
            event.accept(SCRUB_RAG);
        }
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(NOTICE_BOARD_ITEM);
            event.accept(DINNER_BELL_ITEM);
            event.accept(TRASHCAN_ITEM);
            event.accept(INCINERATOR_ITEM);
        }
    }
}
