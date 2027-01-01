package com.maidoverdrive.ai.core;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.util.MaidChatter;
import com.maidoverdrive.util.MaidTrait;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;

import java.util.Map;
import java.util.WeakHashMap;

/** Now and then, two maids with nothing pressing stop to share a cup of tea. */
public class MaidTeaBreakBehavior extends Behavior<EntityMaid> {
    private static final int LENGTH = 300;

    /** A seat at a tea break: who with, until when, and whether this maid speaks first. */
    private record Seat(EntityMaid friend, long until, boolean host) {}

    private static final Map<EntityMaid, Seat> SEATS = new WeakHashMap<>();
    private static final Map<EntityMaid, Long> NEXT_BREAK = new WeakHashMap<>();

    public MaidTeaBreakBehavior() {
        super(ImmutableMap.of(), LENGTH + 20);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        long now = level.getGameTime();
        Seat invitation = SEATS.get(maid);
        if (invitation != null && now < invitation.until()) {
            return true;
        }
        SEATS.remove(maid);
        int minutes = MaidOverdriveConfig.TEA_BREAK_MINUTES.get();
        // Stagger the checks so maids do not all look around on the same tick
        if (minutes <= 0 || (now + maid.getId()) % 100L != 0L || !isFree(level, maid, now)) {
            return false;
        }
        EntityMaid friend = level.getEntitiesOfClass(EntityMaid.class, maid.getBoundingBox().inflate(10.0D),
                        other -> other != maid && maid.getOwnerUUID() != null
                                && maid.getOwnerUUID().equals(other.getOwnerUUID()) && isFree(level, other, now))
                .stream().findFirst().orElse(null);
        if (friend == null) {
            return false;
        }
        long until = now + LENGTH;
        SEATS.put(maid, new Seat(friend, until, true));
        SEATS.put(friend, new Seat(maid, until, false));
        NEXT_BREAK.put(maid, now + pause(maid, minutes));
        NEXT_BREAK.put(friend, now + pause(friend, minutes));
        return true;
    }

    /** Tea lovers are ready for another cup in half the time. */
    private static long pause(EntityMaid maid, int minutes) {
        long ticks = minutes * 1200L;
        return MaidTrait.of(maid) == MaidTrait.TEA_LOVER ? ticks / 2L : ticks;
    }

    private static boolean isFree(ServerLevel level, EntityMaid maid, long now) {
        return maid.isAlive() && maid.isHomeModeEnable()
                && (level.isDay() || MaidTrait.of(maid) == MaidTrait.NIGHT_OWL) && !SEATS.containsKey(maid)
                && now >= NEXT_BREAK.getOrDefault(maid, 0L)
                && !MaidAutoAttackBehavior.isEngagedInCombat(maid)
                && !maid.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)
                && !maid.getBrain().hasMemoryValue(InitEntities.TARGET_POS.get());
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        Seat seat = SEATS.get(maid);
        return seat != null && gameTime < seat.until() && seat.friend().isAlive()
                && maid.hurtTime == 0 && !MaidAutoAttackBehavior.isEngagedInCombat(maid);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        Seat seat = SEATS.get(maid);
        if (seat == null) {
            return;
        }
        // Set work aside for the moment
        maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
        EntityMaid friend = seat.friend();
        maid.getLookControl().setLookAt(friend);
        if (maid.distanceToSqr(friend) > 4.0D) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, friend, 0.5f, 1);
            return;
        }
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        maid.getNavigation().stop();
        long left = seat.until() - gameTime;
        if (left % 60L == 0L) {
            maid.swing(InteractionHand.OFF_HAND);
            maid.playSound(SoundEvents.GENERIC_DRINK, 0.4f, 1.3f);
            level.sendParticles(ParticleTypes.CLOUD, maid.getX(), maid.getY() + 1.1D, maid.getZ(),
                    2, 0.1D, 0.1D, 0.1D, 0.005D);
        }
        if (left == (seat.host() ? 200L : 140L)) {
            MaidChatter.say(maid, seat.host() ? "tea1" : "tea2");
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        SEATS.remove(maid);
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }
}
