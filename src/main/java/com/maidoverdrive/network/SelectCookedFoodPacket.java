package com.maidoverdrive.network;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.util.DynamicFoodCatalog;
import com.maidoverdrive.util.MaidSpeechHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.function.Supplier;

public class SelectCookedFoodPacket {
    private final int maidEntityId;
    private final String foodItemId;

    public SelectCookedFoodPacket(int maidEntityId, String foodItemId) {
        this.maidEntityId = maidEntityId;
        this.foodItemId = foodItemId != null ? foodItemId : "";
    }

    public static void encode(SelectCookedFoodPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.maidEntityId);
        buf.writeUtf(msg.foodItemId, 128);
    }

    public static SelectCookedFoodPacket decode(FriendlyByteBuf buf) {
        return new SelectCookedFoodPacket(buf.readInt(), buf.readUtf(128));
    }

    public static void handle(SelectCookedFoodPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null || !(player.level() instanceof ServerLevel level)) return;
            Entity entity = level.getEntity(msg.maidEntityId);
            if (!(entity instanceof EntityMaid maid) || !maid.isAlive() || !maid.isOwnedBy(player)) return;
            if (!DynamicFoodCatalog.isAllowedFood(msg.foodItemId)) return;

            ResourceLocation rl = ResourceLocation.tryParse(msg.foodItemId);
            Item item = rl != null ? ForgeRegistries.ITEMS.getValue(rl) : null;
            if (item == null) return;
            FoodProperties props = item.getFoodProperties(new ItemStack(item), null);
            int nutrition = props != null ? props.getNutrition() : 4;
            // Preparation timer scaled to food nutrition (5–25 seconds)
            long prepTicks = Math.max(100L, nutrition * 50L);
            long readyTick = level.getGameTime() + prepTicks;

            MaidSocialData social = MaidSocialData.get(maid);
            MaidSocialData.save(maid, social.withPendingFood(msg.foodItemId, readyTick));
            MaidSpeechHelper.sayKey(maid, "dialogue.maidoverdrive.cook.preparing", new ItemStack(item).getHoverName());
        });
        ctx.setPacketHandled(true);
    }
}
