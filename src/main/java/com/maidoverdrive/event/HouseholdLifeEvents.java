package com.maidoverdrive.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.util.MaidChatter;
import com.maidoverdrive.util.MaidJobLog;
import com.maidoverdrive.util.MasterMishaps;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/** The evening work report, and small presents from maids who are fond of their master. */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HouseholdLifeEvents {
    private static final String REPORT_DAY = "MaidOverdriveReportDay";
    private static final String GIFT_DAY = "MaidOverdriveGiftDay";
    private static final long DUSK = 12000L;

    // LOWEST, so a death that a totem or another mod cancels is not remembered
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            MasterMishaps.record(player, event.getSource());
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || player.tickCount % 100 != 0 || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        // Stored one higher than the day number, so that a missing value never matches day 0
        long today = level.getDayTime() / 24000L + 1L;
        if (MaidOverdriveConfig.EVENING_REPORT.get() && level.getDayTime() % 24000L >= DUSK) {
            report(player, level, today);
        }
        if (MaidOverdriveConfig.KEEPSAKES.get()) {
            keepsake(player, level, today);
        }
    }

    private static List<EntityMaid> maidsNear(ServerPlayer player, ServerLevel level, double range) {
        return level.getEntitiesOfClass(EntityMaid.class, player.getBoundingBox().inflate(range),
                maid -> maid.isAlive() && maid.isOwnedBy(player));
    }

    private static void report(ServerPlayer player, ServerLevel level, long today) {
        CompoundTag data = player.getPersistentData();
        if (data.getLong(REPORT_DAY) == today) {
            return;
        }
        List<EntityMaid> workers = maidsNear(player, level, 96.0D);
        workers.removeIf(maid -> MaidJobLog.today(maid) <= 0);
        if (workers.isEmpty()) {
            return;
        }
        data.putLong(REPORT_DAY, today);
        player.sendSystemMessage(Component.translatable("message.maidoverdrive.evening.title")
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        for (EntityMaid maid : workers) {
            player.sendSystemMessage(Component.translatable("message.maidoverdrive.evening.line",
                    maid.getDisplayName(), maid.getTask().getName(), MaidJobLog.today(maid)));
        }
    }

    /** At most one present per maid per day, from fondness level 2 upwards, when her master is close. */
    private static void keepsake(ServerPlayer player, ServerLevel level, long today) {
        for (EntityMaid maid : maidsNear(player, level, 4.0D)) {
            int fondness = maid.getFavorabilityManager().getLevel();
            if (fondness < 2 || maid.getPersistentData().getLong(GIFT_DAY) == today
                    || maid.isSleeping() || maid.getRandom().nextInt(12) != 0) {
                continue;
            }
            maid.getPersistentData().putLong(GIFT_DAY, today);
            Item[] gifts = fondness >= 3
                    ? new Item[]{Items.CAKE, Items.PUMPKIN_PIE, Items.COOKIE, Items.PINK_TULIP, Items.AMETHYST_SHARD}
                    : new Item[]{Items.POPPY, Items.DANDELION, Items.CORNFLOWER, Items.COOKIE, Items.FLINT};
            ItemStack gift = new ItemStack(gifts[maid.getRandom().nextInt(gifts.length)]);
            MaidChatter.say(maid, "keepsake" + (1 + maid.getRandom().nextInt(3)));
            level.sendParticles(ParticleTypes.HEART, maid.getX(), maid.getY() + 1.8D, maid.getZ(),
                    5, 0.3D, 0.2D, 0.3D, 0.0D);
            player.displayClientMessage(Component.translatable("message.maidoverdrive.keepsake",
                    maid.getDisplayName(), gift.getHoverName()).withStyle(ChatFormatting.LIGHT_PURPLE), false);
            if (!player.getInventory().add(gift)) {
                player.drop(gift, false);
            }
            return;
        }
    }

    private HouseholdLifeEvents() {}
}
