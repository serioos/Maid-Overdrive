package com.maidoverdrive.ai.core;

import com.github.tartaricacid.touhoulittlemaid.block.BlockPicnicMat;
import com.github.tartaricacid.touhoulittlemaid.entity.item.EntitySit;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.github.tartaricacid.touhoulittlemaid.tileentity.TileEntityPicnicMat;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.util.MaidChatter;
import com.maidoverdrive.util.MaidTrait;
import com.maidoverdrive.util.MasterMishaps;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Now and then, maids with nothing pressing stop for tea and gossip about their master.
 * With a picnic mat nearby they sit on it together; otherwise two of them chat standing up.
 */
public class MaidTeaBreakBehavior extends Behavior<EntityMaid> {
    private static final int STANDING_LENGTH = 400;
    private static final int MAT_LENGTH = 700;
    /** Time allowed to walk to the mat before sitting down anyway. */
    private static final int GATHER_TICKS = 160;
    private static final int LINE_GAP = 80;

    /** What one tea party shares. */
    private static final class Party {
        private final List<EntityMaid> members = new ArrayList<>();
        private BlockPos mat;
        private long start;
        private long until;
        private boolean caught;
    }

    private static final Map<EntityMaid, Party> PARTIES = new WeakHashMap<>();
    private static final Map<EntityMaid, Long> NEXT_BREAK = new WeakHashMap<>();

    public MaidTeaBreakBehavior() {
        super(ImmutableMap.of(), MAT_LENGTH + 20);
    }

    /** Used to stop the picnic seat standing a maid up in the middle of her break. */
    public static boolean isAtTea(EntityMaid maid) {
        Party party = PARTIES.get(maid);
        return party != null && maid.level().getGameTime() < party.until;
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        long now = level.getGameTime();
        Party invitation = PARTIES.get(maid);
        if (invitation != null && now < invitation.until) {
            return true;
        }
        PARTIES.remove(maid);
        int minutes = MaidOverdriveConfig.TEA_BREAK_MINUTES.get();
        // Stagger the checks so maids do not all look around on the same tick
        if (minutes <= 0 || (now + maid.getId()) % 100L != 0L || !isFree(level, maid, now)) {
            return false;
        }
        List<EntityMaid> friends = level.getEntitiesOfClass(EntityMaid.class, maid.getBoundingBox().inflate(10.0D),
                other -> other != maid && maid.getOwnerUUID() != null
                        && maid.getOwnerUUID().equals(other.getOwnerUUID()) && isFree(level, other, now));
        if (friends.isEmpty()) {
            return false;
        }
        Party party = new Party();
        party.mat = findMat(level, maid.blockPosition());
        int guests = party.mat == null ? 1 : Math.max(1, freeSeats(level, party.mat) - 1);
        party.members.add(maid);
        party.members.addAll(friends.subList(0, Math.min(guests, friends.size())));
        party.start = now;
        party.until = now + (party.mat == null ? STANDING_LENGTH : MAT_LENGTH);
        for (EntityMaid member : party.members) {
            PARTIES.put(member, party);
            NEXT_BREAK.put(member, now + pause(member, minutes));
        }
        return true;
    }

    /** Tea lovers are ready for another cup in half the time. */
    private static long pause(EntityMaid maid, int minutes) {
        long ticks = minutes * 1200L;
        return MaidTrait.of(maid) == MaidTrait.TEA_LOVER ? ticks / 2L : ticks;
    }

    private static boolean isFree(ServerLevel level, EntityMaid maid, long now) {
        return maid.isAlive() && maid.isHomeModeEnable()
                && (level.isDay() || MaidTrait.of(maid) == MaidTrait.NIGHT_OWL)
                && !maid.isPassenger() && !maid.isMaidInSittingPose()
                && !PARTIES.containsKey(maid)
                && now >= NEXT_BREAK.getOrDefault(maid, 0L)
                && !MaidAutoAttackBehavior.isEngagedInCombat(maid)
                && !maid.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)
                && !maid.getBrain().hasMemoryValue(InitEntities.TARGET_POS.get());
    }

    /** The centre of the nearest picnic mat with room for at least two. */
    private static BlockPos findMat(ServerLevel level, BlockPos from) {
        BlockPos best = null;
        for (BlockPos pos : BlockPos.betweenClosed(from.offset(-10, -2, -10), from.offset(10, 2, 10))) {
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof TileEntityPicnicMat mat
                    && pos.equals(mat.getCenterPos()) && freeSeats(level, pos) >= 2
                    && (best == null || pos.distSqr(from) < best.distSqr(from))) {
                best = pos.immutable();
            }
        }
        return best;
    }

    private static int freeSeats(ServerLevel level, BlockPos center) {
        if (!(level.getBlockEntity(center) instanceof TileEntityPicnicMat mat)) {
            return 0;
        }
        int free = 0;
        for (UUID id : mat.getSitIds()) {
            Entity seat = id.equals(Util.NIL_UUID) ? null : level.getEntity(id);
            if (seat == null || !seat.isAlive()) {
                free++;
            }
        }
        return free;
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        Party party = PARTIES.get(maid);
        return party != null && gameTime < party.until && maid.hurtTime == 0
                && !MaidAutoAttackBehavior.isEngagedInCombat(maid);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        Party party = PARTIES.get(maid);
        if (party == null) {
            return;
        }
        // Set work aside for the moment
        maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
        long elapsed = gameTime - party.start;
        if (!gather(level, maid, party, elapsed)) {
            return;
        }
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        maid.getNavigation().stop();

        int turn = (int) (elapsed / LINE_GAP);
        int speaker = turn % party.members.size();
        EntityMaid talking = party.members.get(speaker);
        if (talking != maid) {
            maid.getLookControl().setLookAt(talking);
        }
        if ((elapsed + maid.getId()) % 60L == 0L) {
            maid.swing(InteractionHand.OFF_HAND);
            maid.playSound(SoundEvents.GENERIC_DRINK, 0.4f, 1.3f);
            level.sendParticles(ParticleTypes.CLOUD, maid.getX(), maid.getY() + 1.1D, maid.getZ(),
                    2, 0.1D, 0.1D, 0.1D, 0.005D);
        }
        if (!party.caught && ownerListening(maid)) {
            party.caught = true;
            MaidChatter.say(maid, "caught" + (1 + maid.getRandom().nextInt(8)));
        } else if (turn >= 2 && elapsed % LINE_GAP == 0L && talking == maid) {
            gossip(maid, turn);
        }
    }

    /** True once this maid is in her place; until then she is walking over. */
    private static boolean gather(ServerLevel level, EntityMaid maid, Party party, long elapsed) {
        if (party.mat == null) {
            EntityMaid friend = party.members.get(party.members.get(0) == maid ? party.members.size() - 1 : 0);
            maid.getLookControl().setLookAt(friend);
            if (friend == maid || maid.distanceToSqr(friend) <= 4.0D) {
                return true;
            }
            BehaviorUtils.setWalkAndLookTargetMemories(maid, friend, 0.5f, 1);
            return false;
        }
        if (maid.getVehicle() instanceof EntitySit) {
            return true;
        }
        if (!party.mat.closerToCenterThan(maid.position(), 3.0D) && elapsed < GATHER_TICKS) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, party.mat, 0.5f, 2);
            return false;
        }
        BlockState state = level.getBlockState(party.mat);
        if (state.getBlock() instanceof BlockPicnicMat block) {
            block.startMaidSit(maid, state, level, party.mat);
        }
        return maid.isPassenger();
    }

    private static boolean ownerListening(EntityMaid maid) {
        LivingEntity owner = maid.getOwner();
        return owner != null && owner.level() == maid.level() && maid.distanceToSqr(owner) <= 25.0D;
    }

    /** What she says depends on how fond of her master she is. */
    private static void gossip(EntityMaid maid, int turn) {
        if (turn % 3 == 1) {
            MaidChatter.say(maid, "react" + (1 + maid.getRandom().nextInt(12)));
            return;
        }
        int fondness = maid.getFavorabilityManager().getLevel();
        // Every other story is about how the master last met their end, if they ever have
        String mishap = maid.getRandom().nextBoolean() ? MasterMishaps.remark(maid) : null;
        MaidChatter.say(maid, mishap != null ? mishap
                : "gossip" + fondness + "_" + (1 + maid.getRandom().nextInt(14)));
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        PARTIES.remove(maid);
        if (maid.getVehicle() instanceof EntitySit) {
            maid.stopRiding();
        }
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }
}
