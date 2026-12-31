package com.maidoverdrive.event;

import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.data.ChestFilterSavedData;
import com.maidoverdrive.item.MaidBindingWandItem;
import com.maidoverdrive.network.OpenChestFilterPacket;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Handles Left-Clicking a storage container with the Maid Binding Wand to open the visual
 * block & item filter picker menu for automatic Sorter maid sorting, and cleans up / migrates
 * filters when containers are broken.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ChestFilterEvents {

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getItemStack().getItem() instanceof MaidBindingWandItem)) {
            return;
        }
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        if (!MaidChestHelper.isStorageContainer(level.getBlockEntity(pos))) {
            return;
        }

        // Prevent breaking or punching the chest on both client and server
        event.setCanceled(true);
        event.setUseBlock(Event.Result.DENY);

        if (!level.isClientSide && level instanceof ServerLevel serverLevel
                && event.getEntity() instanceof ServerPlayer serverPlayer) {
            if (!MaidChestHelper.canPlayerAccessContainer(serverPlayer, serverLevel, pos)) {
                return;
            }
            BlockPos canonical = ChestFilterSavedData.canonicalPos(serverLevel, pos);
            List<String> currentFilter = ChestFilterSavedData.get(serverLevel).getFilter(serverLevel, canonical);
            List<String> chestContents = collectChestContents(serverLevel, canonical);
            OverdriveNetwork.CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> serverPlayer),
                    new OpenChestFilterPacket(canonical, currentFilter, chestContents)
            );
        }
    }

    private static List<String> collectChestContents(ServerLevel level, BlockPos pos) {
        Set<String> ids = new LinkedHashSet<>();
        Optional<IItemHandler> handlerOpt = MaidChestHelper.getItemHandler(level, pos);
        handlerOpt.ifPresent(handler -> collectFromHandler(handler, ids));

        // Also check double chest partner in case a modded container exposes separate handlers per half
        Optional<BlockPos> partnerOpt = MaidChestHelper.getDoubleChestPartner(level, pos);
        if (partnerOpt.isPresent()) {
            MaidChestHelper.getItemHandler(level, partnerOpt.get())
                    .ifPresent(handler -> collectFromHandler(handler, ids));
        }
        return new ArrayList<>(ids);
    }

    private static void collectFromHandler(IItemHandler handler, Set<String> out) {
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (stack.isEmpty()) {
                continue;
            }
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (key != null) {
                out.add(key.toString());
            }
        }
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            ChestFilterSavedData.get(serverLevel).onBlockBroken(serverLevel, event.getPos());
        }
    }

    private ChestFilterEvents() {}
}
