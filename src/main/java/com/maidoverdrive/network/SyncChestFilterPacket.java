package com.maidoverdrive.network;

import com.maidoverdrive.data.ChestFilterSavedData;
import com.maidoverdrive.item.MaidBindingWandItem;
import com.maidoverdrive.util.MaidChestHelper;
import io.netty.handler.codec.DecoderException;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * C2S packet sent when the player finishes editing a chest's item filter in the visual picker.
 * Validates distance, loaded chunk, container validity, and item ID format before saving.
 */
public class SyncChestFilterPacket {
    public static final int MAX_ITEMS = 2048;
    private static final double MAX_EDIT_DISTANCE_SQ = 16.0D * 16.0D;

    private final BlockPos chestPos;
    private final List<String> filterItems;

    public SyncChestFilterPacket(BlockPos chestPos, List<String> filterItems) {
        this.chestPos = chestPos.immutable();
        this.filterItems = filterItems != null ? List.copyOf(filterItems) : List.of();
    }

    public static void encode(SyncChestFilterPacket msg, FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.chestPos);
        int count = Math.min(msg.filterItems.size(), MAX_ITEMS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            buf.writeUtf(msg.filterItems.get(i), 128);
        }
    }

    public static SyncChestFilterPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_ITEMS) {
            throw new DecoderException("Chest filter item count " + size + " exceeds limit " + MAX_ITEMS);
        }
        List<String> items = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            items.add(buf.readUtf(128));
        }
        return new SyncChestFilterPacket(pos, items);
    }

    public static void handle(SyncChestFilterPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender == null || !(sender.level() instanceof ServerLevel serverLevel)) {
                return;
            }
            boolean holdingWand = sender.getMainHandItem().getItem() instanceof MaidBindingWandItem
                    || sender.getOffhandItem().getItem() instanceof MaidBindingWandItem;
            if (!holdingWand) {
                return;
            }
            if (!serverLevel.isLoaded(msg.chestPos)) {
                return;
            }
            if (sender.getEyePosition().distanceToSqr(Vec3.atCenterOf(msg.chestPos)) > MAX_EDIT_DISTANCE_SQ) {
                return;
            }
            if (!MaidChestHelper.canPlayerAccessContainer(sender, serverLevel, msg.chestPos)) {
                return;
            }

            Set<String> sanitized = new LinkedHashSet<>();
            for (String raw : msg.filterItems) {
                if (raw == null) continue;
                String id = raw.trim().toLowerCase(Locale.ROOT);
                if (id.isEmpty()) continue;
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl != null && ForgeRegistries.ITEMS.containsKey(rl)) {
                    sanitized.add(rl.toString());
                }
            }

            List<String> finalList = new ArrayList<>(sanitized);
            ChestFilterSavedData.get(serverLevel).setFilter(serverLevel, msg.chestPos, finalList);

            if (finalList.isEmpty()) {
                sender.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.chest_filter_cleared",
                                msg.chestPos.getX(), msg.chestPos.getY(), msg.chestPos.getZ())
                                .withStyle(ChatFormatting.GOLD),
                        true);
            } else {
                sender.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.chest_filter_saved",
                                msg.chestPos.getX(), msg.chestPos.getY(), msg.chestPos.getZ(), finalList.size())
                                .withStyle(ChatFormatting.GREEN),
                        true);
            }
        });
        ctx.setPacketHandled(true);
    }
}
