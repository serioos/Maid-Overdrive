package com.maidoverdrive.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.item.MaidBindingWandItem;
import com.maidoverdrive.network.OpenMerchantBarterPacket;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.task.TaskMerchant;
import com.maidoverdrive.util.MerchantBarterCatalog;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Optional;

/**
 * Opens the Merchant Barter Exchange GUI when the owner right-clicks a Merchant maid
 * while holding any eligible vanilla or modded item (not sneaking, not holding the Binding Wand).
 * Sneak + Right-Click or empty hand still opens the standard TLM maid GUI.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MerchantInteractionEvents {

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide || event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!(event.getTarget() instanceof EntityMaid maid) || !maid.isAlive()) return;
        if (player.isShiftKeyDown()) return;
        if (!player.getUUID().equals(maid.getOwnerUUID())) return;
        if (!TaskMerchant.UID.equals(maid.getTask().getUid())) return;

        ItemStack held = player.getMainHandItem();
        if (held.isEmpty() || held.getItem() instanceof MaidBindingWandItem || held.isEnchanted()) return;

        Optional<MerchantBarterCatalog.CatalogItem> catOpt = MerchantBarterCatalog.lookup(held.getItem());
        if (catOpt.isEmpty()) return;

        ServerLevel level = (ServerLevel) event.getLevel();
        List<MerchantBarterCatalog.BarterOffer> offers =
                MerchantBarterCatalog.getOffersFor(maid.getUUID(), level.getGameTime(), held.getItem());
        if (offers.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.maidoverdrive.merchant_no_offers"), true);
            return;
        }

        ResourceLocation inputId = ForgeRegistries.ITEMS.getKey(held.getItem());
        if (inputId == null) return;

        OverdriveNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new OpenMerchantBarterPacket(maid.getId(), maid.getName().getString(),
                        inputId, catOpt.get().category().getId(), offers));
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private MerchantInteractionEvents() {}
}
