package com.maidoverdrive.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Guided chest linking: choose a maid in the menu, then click the chest. */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ChestLinkEvents {
    private static final long TIMEOUT_TICKS = 600L;

    private record Pending(UUID maid, boolean overflow, long expires) {}

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    public static void begin(ServerPlayer player, EntityMaid maid, boolean overflow) {
        PENDING.put(player.getUUID(), new Pending(maid.getUUID(), overflow,
                player.level().getGameTime() + TIMEOUT_TICKS));
        player.displayClientMessage(Component.translatable(overflow
                        ? "message.maidoverdrive.link.pick_overflow" : "message.maidoverdrive.link.pick",
                maid.getDisplayName()).withStyle(ChatFormatting.AQUA), false);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getEntity() instanceof ServerPlayer player)
                || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        Pending pending = PENDING.remove(player.getUUID());
        if (pending == null || level.getGameTime() > pending.expires()
                || OverdriveTaskDataKeys.BLOCK_FILTER == null) {
            return;
        }
        BlockPos pos = event.getPos().immutable();
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || !MaidChestHelper.isStorageContainer(be)) {
            tell(player, "message.maidoverdrive.link.cancelled", ChatFormatting.YELLOW);
            return;
        }
        // From here the click was meant for linking, so the chest should not open
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        Entity entity = level.getEntity(pending.maid());
        if (!(entity instanceof EntityMaid maid) || !maid.isAlive() || !maid.isOwnedBy(player)
                || !MaidChestHelper.canPlayerAccessContainer(player, level, pos)) {
            tell(player, "message.maidoverdrive.link.failed", ChatFormatting.RED);
            return;
        }
        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, pending.overflow()
                ? data.withOverflowChest(Optional.of(pos))
                : data.withLinkedChest(Optional.of(pos)));
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5D, pos.getY() + 1.1D,
                pos.getZ() + 0.5D, 12, 0.35D, 0.2D, 0.35D, 0.0D);
        player.displayClientMessage(Component.translatable("message.maidoverdrive.link.done",
                maid.getDisplayName()).withStyle(ChatFormatting.GREEN), true);
    }

    private static void tell(ServerPlayer player, String key, ChatFormatting color) {
        player.displayClientMessage(Component.translatable(key).withStyle(color), true);
    }

    private ChestLinkEvents() {}
}
