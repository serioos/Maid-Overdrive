package com.maidoverdrive.ai.core;

import com.github.tartaricacid.touhoulittlemaid.api.task.IAttackTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidToolHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Core AI behavior for the per-maid "Auto-Attack" toggle in the Maid Config tab.
 * When enabled on a non-combat maid, she detects approaching hostiles, saves her current
 * work tool, automatically equips her best available weapon, engages and eliminates the
 * threats, then restores her original tool and resumes her assigned task once clear.
 */
public class MaidAutoAttackBehavior extends Behavior<EntityMaid> {
    private static final Set<UUID> ENGAGED_MAIDS = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, ItemStack> SAVED_MAINHAND = new ConcurrentHashMap<>();

    private static final int SCAN_INTERVAL_TICKS = 6;
    private static final int ATTACK_INTERVAL_TICKS = 12;
    private static final int CLEAR_GRACE_TICKS = 15;
    private static final float CHASE_SPEED = 0.72F;

    @Nullable
    private LivingEntity currentTarget = null;
    private int scanCooldown = 0;
    private int attackCooldown = 0;
    private int repathCooldown = 0;
    private int clearGraceTicks = 0;

    public MaidAutoAttackBehavior() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED,
                MemoryModuleType.LOOK_TARGET, MemoryStatus.REGISTERED,
                MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED
        ), 600);
    }

    public static boolean isEngagedInCombat(EntityMaid maid) {
        return maid != null && ENGAGED_MAIDS.contains(maid.getUUID());
    }

    public static void removeMaid(UUID maidId) {
        ENGAGED_MAIDS.remove(maidId);
        SAVED_MAINHAND.remove(maidId);
    }

    public static void clearAll() {
        ENGAGED_MAIDS.clear();
        SAVED_MAINHAND.clear();
    }

    private static boolean canRunAutoAttack(EntityMaid maid) {
        if (maid == null || !maid.isAlive()) {
            return false;
        }
        if (maid.isMaidInSittingPose() || maid.isSleeping() || maid.isPassenger()) {
            return false;
        }
        if (maid.getTask() instanceof IAttackTask) {
            return false;
        }
        return BlockFilterHelper.getFilterData(maid).isAutoAttack();
    }

    private static void finishCombatAndRestoreTool(EntityMaid maid) {
        UUID id = maid.getUUID();
        ENGAGED_MAIDS.remove(id);
        ItemStack saved = SAVED_MAINHAND.remove(id);
        if (saved != null && !saved.isEmpty()) {
            MaidToolHelper.restoreHeldItem(maid, saved);
        }
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (!canRunAutoAttack(maid)) {
            if (ENGAGED_MAIDS.contains(maid.getUUID()) || SAVED_MAINHAND.containsKey(maid.getUUID())) {
                finishCombatAndRestoreTool(maid);
            }
            return false;
        }

        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = SCAN_INTERVAL_TICKS;

        LivingEntity found = findNearestHostile(level, maid);
        if (found != null) {
            this.currentTarget = found;
            return true;
        }

        // No hostiles nearby: make sure any previously stowed work tool is restored
        if (ENGAGED_MAIDS.contains(maid.getUUID()) || SAVED_MAINHAND.containsKey(maid.getUUID())) {
            finishCombatAndRestoreTool(maid);
        }
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        UUID id = maid.getUUID();
        ENGAGED_MAIDS.add(id);
        SAVED_MAINHAND.computeIfAbsent(id, k -> maid.getMainHandItem().copy());

        MaidToolHelper.equipBestCombatWeapon(maid, currentTarget);
        maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
        clearGraceTicks = 0;
        repathCooldown = 0;

        if (currentTarget != null) {
            maid.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET, currentTarget);
            maid.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new EntityTracker(currentTarget, true));
            BehaviorUtils.setWalkAndLookTargetMemories(maid, currentTarget, CHASE_SPEED, 1);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        if (!canRunAutoAttack(maid)) {
            return false;
        }
        if (currentTarget != null && isValidHostile(maid, currentTarget)) {
            return true;
        }
        return clearGraceTicks < CLEAR_GRACE_TICKS;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (attackCooldown > 0) {
            attackCooldown--;
        }
        if (repathCooldown > 0) {
            repathCooldown--;
        }

        if (currentTarget == null || !isValidHostile(maid, currentTarget)) {
            LivingEntity next = findNearestHostile(level, maid);
            if (next != null) {
                currentTarget = next;
                clearGraceTicks = 0;
                repathCooldown = 0;
                MaidToolHelper.equipBestCombatWeapon(maid, currentTarget);
                maid.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET, currentTarget);
            } else {
                currentTarget = null;
                clearGraceTicks++;
                maid.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
                return;
            }
        }

        clearGraceTicks = 0;
        maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
        maid.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new EntityTracker(currentTarget, true));
        maid.getLookControl().setLookAt(currentTarget, 30.0F, 30.0F);

        double distSq = maid.distanceToSqr(currentTarget);
        double reach = Math.max(2.6D, (double) maid.getBbWidth() + (double) currentTarget.getBbWidth() + 1.25D);
        double reachSq = reach * reach;

        if (distSq <= reachSq) {
            maid.getNavigation().stop();
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            if (attackCooldown <= 0) {
                if (!MaidToolHelper.isCombatWeapon(maid.getMainHandItem())) {
                    MaidToolHelper.equipBestCombatWeapon(maid, currentTarget);
                }
                maid.swing(InteractionHand.MAIN_HAND);
                maid.doHurtTarget(currentTarget);
                attackCooldown = ATTACK_INTERVAL_TICKS;
            }
        } else if (repathCooldown <= 0 || maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, currentTarget, CHASE_SPEED, 1);
            repathCooldown = 6;
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        currentTarget = null;
        clearGraceTicks = 0;
        attackCooldown = 0;
        repathCooldown = 0;
        maid.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        maid.getBrain().eraseMemory(MemoryModuleType.LOOK_TARGET);
        maid.getNavigation().stop();

        // If combat ended due to max duration while hostiles still remain, keep weapon equipped for immediate re-entry
        if (canRunAutoAttack(maid) && findNearestHostile(level, maid) != null) {
            scanCooldown = 0;
            return;
        }

        finishCombatAndRestoreTool(maid);
    }

    @Nullable
    private LivingEntity findNearestHostile(ServerLevel level, EntityMaid maid) {
        double range = MaidOverdriveConfig.AUTO_ATTACK_RANGE.get();
        AABB searchBox = maid.getBoundingBox().inflate(range, 6.0D, range);
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, searchBox,
                e -> isValidHostile(maid, e));
        if (candidates.isEmpty()) {
            return null;
        }

        LivingEntity owner = maid.getOwner();
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (LivingEntity candidate : candidates) {
            double distSq = maid.distanceToSqr(candidate);
            if (distSq > range * range) {
                continue;
            }
            // Require line of sight unless the hostile is very close (e.g. around a corner or meleeing her)
            if (distSq > 36.0D && !maid.hasLineOfSight(candidate)) {
                continue;
            }
            double score = distSq;
            // Prioritize hostiles actively targeting the maid or her owner
            if (candidate instanceof net.minecraft.world.entity.Mob mob) {
                LivingEntity mobTarget = mob.getTarget();
                if (mobTarget == maid || (owner != null && mobTarget == owner)) {
                    score *= 0.35D;
                }
            }
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    private boolean isValidHostile(EntityMaid maid, LivingEntity entity) {
        if (entity == null || entity == maid || !entity.isAlive() || entity.isRemoved()) {
            return false;
        }
        if (entity.isSpectator() || entity.isInvulnerable()) {
            return false;
        }
        if (entity instanceof Player || entity instanceof EntityMaid) {
            return false;
        }
        if (entity instanceof TamableAnimal tamable && tamable.isTame()) {
            return false;
        }
        if (!(entity instanceof Enemy)) {
            return false;
        }
        // Do not provoke neutral Enemy mobs (e.g. Endermen, Zombified Piglins) unless they are already aggroed
        if (entity instanceof NeutralMob neutral) {
            LivingEntity owner = maid.getOwner();
            LivingEntity neutralTarget = neutral.getTarget();
            boolean targetingUs = neutralTarget == maid || (owner != null && neutralTarget == owner);
            if (!neutral.isAngry() && !targetingUs) {
                return false;
            }
        }
        if (!maid.canAttack(entity)) {
            return false;
        }
        double maxRange = MaidOverdriveConfig.AUTO_ATTACK_RANGE.get() + 2.0D;
        return maid.distanceToSqr(entity) <= maxRange * maxRange;
    }
}
