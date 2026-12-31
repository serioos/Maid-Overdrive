package com.maidoverdrive.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.ai.core.MaidAutoAttackBehavior;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.ai.task.MaidChefTask;
import com.maidoverdrive.ai.task.MaidCrafterTask;
import com.maidoverdrive.ai.task.MaidLumberjackPlantTask;
import com.maidoverdrive.ai.task.MaidRancherTask;
import com.maidoverdrive.ai.task.MaidStripMinerTask;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.network.SyncMaidStatusPacket;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.MaidStatusTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Iterator;
import java.util.UUID;

/**
 * Handles direct mob drop capture for maid kills as well as server lifecycle cleanup
 * for static per-maid caches, status syncing to newly tracking players, and recipe cache invalidation.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MaidDropCaptureEvents {

    @SubscribeEvent(priority = EventPriority.NORMAL)
    public static void onLivingDrops(LivingDropsEvent event) {
        if (event.isCanceled() || !MaidOverdriveConfig.ENABLE_DIRECT_DROP_CAPTURE.get()) {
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
        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        boolean allowChest = MaidOverdriveConfig.ENABLE_AUTO_DEPOSIT.get() && data.isAutoDeposit();
        BlockPos linkedChest = allowChest ? data.getLinkedChest().orElse(null) : null;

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

    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (event.getEntity() instanceof EntityMaid maid) {
            cleanupMaidTransientState(maid.getUUID());
        } else if (event.getEntity() instanceof Cow cow) {
            MaidRancherTask.removeCowCooldown(cow.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        if (event.getEntity() instanceof EntityMaid maid) {
            cleanupMaidTransientState(maid.getUUID());
            MaidStripMinerTask.removeMaidOrigin(maid.getUUID());
        } else if (event.getEntity() instanceof Cow cow) {
            MaidRancherTask.removeCowCooldown(cow.getUUID());
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (event.getTarget() instanceof EntityMaid maid) {
            MaidStatus status = MaidStatusTracker.getServerStatus(maid);
            if (status != MaidStatus.NONE) {
                OverdriveNetwork.CHANNEL.send(
                        PacketDistributor.PLAYER.with(() -> player),
                        new SyncMaidStatusPacket(maid.getId(), status)
                );
            }
        }
    }

    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        MaidChefTask.clearRecipeCache();
        MaidCrafterTask.clearRecipeCache();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        MaidStatusTracker.clearServerCaches();
        MaidStuckRecoveryBehavior.clearAll();
        MaidAutoAttackBehavior.clearAll();
        MaidStripMinerTask.clearAllOrigins();
        MaidLumberjackPlantTask.clearAllPendingSpots();
        MaidRancherTask.clearAllCooldowns();
        MaidChefTask.clearRecipeCache();
        MaidCrafterTask.clearRecipeCache();
    }

    private static void cleanupMaidTransientState(UUID maidId) {
        MaidStatusTracker.removeMaid(maidId);
        MaidStuckRecoveryBehavior.removeMaid(maidId);
        MaidAutoAttackBehavior.removeMaid(maidId);
        MaidLumberjackPlantTask.removeMaidPendingSpots(maidId);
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
