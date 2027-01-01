package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;

/** Per-maid, per-job work tally, saved on the maid, with cosmetic ranks. */
public final class MaidJobLog {
    private static final String ROOT = "MaidOverdriveWork";
    private static final String DAY = "MaidOverdriveDay";
    private static final String TODAY = "MaidOverdriveToday";
    private static final int[] THRESHOLDS = {0, 50, 250, 1000, 4000};
    private static final String[] RANKS = {"trainee", "helper", "skilled", "expert", "head"};

    public static void record(EntityMaid maid, int amount) {
        String job = maid.getTask().getUid().toString();
        CompoundTag data = maid.getPersistentData();
        CompoundTag work = data.getCompound(ROOT);
        int before = work.getInt(job);
        int after = before + amount;
        work.putInt(job, after);
        data.put(ROOT, work);
        int today = today(maid) + amount;
        data.putLong(DAY, maid.level().getDayTime() / 24000L);
        data.putInt(TODAY, today);
        MaidChatter.working(maid);
        if (rankIndex(after) > rankIndex(before)) {
            celebrate(maid, rank(after));
        }
    }

    /** Work done during the current Minecraft day, across all jobs. */
    public static int today(EntityMaid maid) {
        CompoundTag data = maid.getPersistentData();
        return data.getLong(DAY) == maid.level().getDayTime() / 24000L ? data.getInt(TODAY) : 0;
    }

    public static int total(EntityMaid maid) {
        return maid.getPersistentData().getCompound(ROOT).getInt(maid.getTask().getUid().toString());
    }

    public static Component rank(int total) {
        return Component.translatable("rank.maidoverdrive." + RANKS[rankIndex(total)]);
    }

    private static int rankIndex(int total) {
        int index = 0;
        while (index + 1 < THRESHOLDS.length && total >= THRESHOLDS[index + 1]) {
            index++;
        }
        return index;
    }

    private static void celebrate(EntityMaid maid, Component rank) {
        if (!(maid.level() instanceof ServerLevel level)) {
            return;
        }
        level.sendParticles(ParticleTypes.HEART, maid.getX(), maid.getY() + 1.8D, maid.getZ(),
                8, 0.4D, 0.3D, 0.4D, 0.0D);
        maid.playSound(SoundEvents.PLAYER_LEVELUP, 0.6F, 1.4F);
        LivingEntity owner = maid.getOwner();
        if (owner instanceof ServerPlayer player) {
            player.displayClientMessage(Component.translatable("message.maidoverdrive.rank_up",
                    maid.getDisplayName(), rank, maid.getTask().getName())
                    .withStyle(ChatFormatting.LIGHT_PURPLE), false);
        }
    }

    private MaidJobLog() {}
}
