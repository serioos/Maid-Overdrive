package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.HouseholdSavedData;
import com.maidoverdrive.task.TaskMerchant;
import com.maidoverdrive.util.MaidSpeechHelper;
import com.maidoverdrive.util.MerchantBarterCatalog;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * C2S packet executing a selected Merchant barter offer with full server-side validation
 * of item ownership, category lock, barter margin, and daily stock cap.
 */
public class ExecuteMerchantBarterPacket {
    private final int maidEntityId;
    private final ResourceLocation inputItemId;
    private final ResourceLocation outputItemId;

    public ExecuteMerchantBarterPacket(int maidEntityId, ResourceLocation inputItemId, ResourceLocation outputItemId) {
        this.maidEntityId = maidEntityId;
        this.inputItemId = inputItemId;
        this.outputItemId = outputItemId;
    }

    public static void encode(ExecuteMerchantBarterPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.maidEntityId);
        buf.writeResourceLocation(msg.inputItemId);
        buf.writeResourceLocation(msg.outputItemId);
    }

    public static ExecuteMerchantBarterPacket decode(FriendlyByteBuf buf) {
        return new ExecuteMerchantBarterPacket(
                buf.readVarInt(),
                buf.readResourceLocation(),
                buf.readResourceLocation()
        );
    }

    public static void handle(ExecuteMerchantBarterPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player == null || !(player.level() instanceof ServerLevel level)) return;
            Entity ent = level.getEntity(msg.maidEntityId);
            if (!(ent instanceof EntityMaid maid) || !maid.isAlive()) return;
            if (!player.getUUID().equals(maid.getOwnerUUID())) return;
            if (!TaskMerchant.UID.equals(maid.getTask().getUid())) return;
            if (maid.distanceToSqr(player) > 100.0) return;

            Item inputItem = ForgeRegistries.ITEMS.getValue(msg.inputItemId);
            Item outputItem = ForgeRegistries.ITEMS.getValue(msg.outputItemId);
            if (inputItem == null || outputItem == null) return;

            Optional<MerchantBarterCatalog.CatalogItem> catOpt = MerchantBarterCatalog.lookup(inputItem);
            if (catOpt.isEmpty()) return;

            long now = level.getGameTime();
            List<MerchantBarterCatalog.BarterOffer> offers = MerchantBarterCatalog.getOffersFor(maid.getUUID(), now, inputItem);
            MerchantBarterCatalog.BarterOffer matched = null;
            for (MerchantBarterCatalog.BarterOffer o : offers) {
                if (o.outputItemId().equals(msg.outputItemId)) {
                    matched = o;
                    break;
                }
            }
            if (matched == null || matched.remainingStock() <= 0) {
                player.displayClientMessage(Component.translatable("message.maidoverdrive.merchant_out_of_stock"), true);
                return;
            }

            // Count how many of inputItem the player carries
            int available = 0;
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack s = player.getInventory().getItem(i);
                if (!s.isEmpty() && s.getItem() == inputItem && !s.hasTag()) {
                    available += s.getCount();
                }
            }
            if (available < matched.inputCount()) {
                player.displayClientMessage(Component.translatable("message.maidoverdrive.merchant_not_enough_items"), true);
                return;
            }

            // Deduct input items
            int toRemove = matched.inputCount();
            for (int i = 0; i < player.getInventory().getContainerSize() && toRemove > 0; i++) {
                ItemStack s = player.getInventory().getItem(i);
                if (!s.isEmpty() && s.getItem() == inputItem && !s.hasTag()) {
                    int take = Math.min(toRemove, s.getCount());
                    s.shrink(take);
                    toRemove -= take;
                }
            }

            // Grant output items
            ItemStack outStack = new ItemStack(outputItem, matched.outputCount());
            if (!player.getInventory().add(outStack)) {
                player.drop(outStack, false);
            }

            long cycle = MerchantBarterCatalog.getRefreshCycle(now);
            MerchantBarterCatalog.recordTrade(maid.getUUID(), cycle, msg.inputItemId, msg.outputItemId);
            HouseholdSavedData.get(level).incrementTradesCompleted(1);

            maid.swing(InteractionHand.MAIN_HAND);
            level.playSound(null, maid.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.8f, 1.1f);
            MaidSpeechHelper.sayKey(maid, "dialogue.maidoverdrive.merchant.trade_complete");
            MaidSpeechHelper.showEmoji(maid, MaidSpeechHelper.EMOJI_HAPPY);

            // Refresh GUI with updated stock counts
            List<MerchantBarterCatalog.BarterOffer> updatedOffers =
                    MerchantBarterCatalog.getOffersFor(maid.getUUID(), now, inputItem);
            OverdriveNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new OpenMerchantBarterPacket(maid.getId(), maid.getName().getString(),
                            msg.inputItemId, catOpt.get().category().getId(), updatedOffers));
        });
        ctx.get().setPacketHandled(true);
    }
}
