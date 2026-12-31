package com.maidoverdrive.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Iterator;

/**
 * Intercepts item drops from entities killed by a Maid (including Rancher butchering and combat)
 * and transfers them directly into the maid's inventory (or linked chest if full) instead of
 * spawning ground ItemEntities.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MaidDropCaptureEvents {

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingDrops(LivingDropsEvent event) {
        if (!MaidOverdriveConfig.ENABLE_DIRECT_DROP_CAPTURE.get()) {
            return;
        }
        if (event.getEntity().level().isClientSide) {
            return;
        }
        EntityMaid maid = resolveKillerMaid(event.getSource());
        if (maid == null || !maid.isAlive()) {
            return;
        }
        ServerLevel level = (ServerLevel) event.getEntity().level();
        BlockPos linkedChest = BlockFilterHelper.getFilterData(maid).getLinkedChest().orElse(null);

        Iterator<ItemEntity> it = event.getDrops().iterator();
        while (it.hasNext()) {
            ItemEntity itemEntity = it.next();
            ItemStack drop = itemEntity.getItem();
            if (drop.isEmpty()) {
                it.remove();
                continue;
            }
            ItemStack remainder = MaidInventoryHelper.giveToMaidOrChest(level, maid, drop, linkedChest);
            if (remainder.isEmpty()) {
                it.remove();
            } else {
                itemEntity.setItem(remainder);
            }
        }
    }

    private static EntityMaid resolveKillerMaid(DamageSource source) {
        if (source == null) {
            return null;
        }
        Entity attacker = source.getEntity();
        if (attacker instanceof EntityMaid maid) {
            return maid;
        }
        Entity direct = source.getDirectEntity();
        if (direct instanceof EntityMaid maid) {
            return maid;
        }
        return null;
    }

    private MaidDropCaptureEvents() {}
}
