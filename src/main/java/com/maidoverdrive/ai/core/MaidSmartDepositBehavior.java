package com.maidoverdrive.ai.core;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.task.*;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidStatusTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * When a gathering maid's inventory is full or exceeds the configured fullness threshold
 * (and her per-maid Auto-Deposit toggle is enabled), pauses gathering, walks to her linked
 * (or nearest) chest, and deposits gathered resources automatically (spilling into overflow
 * and adjacent chests when enabled) before resuming work.
 */
public class MaidSmartDepositBehavior extends Behavior<EntityMaid> {
    private BlockPos targetChest = null;
    private int checkCooldown = 0;
    private int chestFullBackoff = 0;
    private Vec3 lastPos = Vec3.ZERO;
    private int stallTicks = 0;

    public MaidSmartDepositBehavior() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 300);
    }

    /**
     * Returns true when auto-deposit is enabled and the maid's backpack should be emptied
     * before starting/continuing non-TARGET_POS gathering tasks like Strip-Miner.
     */
    public static boolean shouldPauseForDeposit(EntityMaid maid) {
        if (!MaidOverdriveConfig.ENABLE_AUTO_DEPOSIT.get()
                || !BlockFilterHelper.getFilterData(maid).isAutoDeposit()) {
            return false;
        }
        if (!MaidChestHelper.hasDepositableItems(maid)) {
            return false;
        }
        if (!MaidChestHelper.hasEmptySlot(maid)) {
            return true;
        }
        return MaidChestHelper.getInventoryFullness(maid) >= MaidOverdriveConfig.AUTO_DEPOSIT_THRESHOLD.get();
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (!MaidOverdriveConfig.ENABLE_AUTO_DEPOSIT.get()
                || MaidAutoAttackBehavior.isEngagedInCombat(maid)) {
            return false;
        }
        if (!BlockFilterHelper.getFilterData(maid).isAutoDeposit()) {
            if (!MaidChestHelper.hasEmptySlot(maid)) {
                MaidStatusTracker.setStatus(maid, MaidStatus.INVENTORY_FULL);
            }
            return false;
        }
        IMaidTask task = maid.getTask();
        if (!(task instanceof TaskLumberjack
                || task instanceof TaskMiner
                || task instanceof TaskShoveler
                || task instanceof TaskStripMiner
                || task instanceof TaskRancher)) {
            return false;
        }
        if (chestFullBackoff > 0) {
            chestFullBackoff--;
            return false;
        }
        boolean inventoryFull = !MaidChestHelper.hasEmptySlot(maid);
        if (!inventoryFull) {
            if (MaidStatusTracker.getServerStatus(maid) == MaidStatus.INVENTORY_FULL
                    || MaidStatusTracker.getServerStatus(maid) == MaidStatus.CHEST_FULL) {
                MaidStatusTracker.clearStatus(maid);
            }
            if (checkCooldown > 0) {
                checkCooldown--;
                return false;
            }
            checkCooldown = 40;
            if (MaidChestHelper.getInventoryFullness(maid) < MaidOverdriveConfig.AUTO_DEPOSIT_THRESHOLD.get()) {
                return false;
            }
        }
        if (!MaidChestHelper.hasDepositableItems(maid)) {
            if (inventoryFull) {
                MaidStatusTracker.setStatus(maid, MaidStatus.INVENTORY_FULL);
            }
            return false;
        }
        int searchRadius = Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid));
        Optional<BlockPos> chest = MaidChestHelper.findLinkedOrNearestChest(level, maid, searchRadius);
        if (chest.isEmpty()) {
            if (inventoryFull) {
                MaidStatusTracker.setStatus(maid, MaidStatus.INVENTORY_FULL);
                chestFullBackoff = 60;
            }
            return false;
        }
        targetChest = chest.get();
        return true;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        lastPos = maid.position();
        stallTicks = 0;
        if (targetChest != null) {
            maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetChest, 0.7f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        if (MaidAutoAttackBehavior.isEngagedInCombat(maid)) {
            return false;
        }
        return targetChest != null
                && BlockFilterHelper.getFilterData(maid).isAutoDeposit()
                && MaidChestHelper.hasDepositableItems(maid)
                && (!MaidChestHelper.hasEmptySlot(maid)
                        || MaidChestHelper.getInventoryFullness(maid) >= MaidOverdriveConfig.AUTO_DEPOSIT_THRESHOLD.get() * 0.5);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetChest == null) return;
        if (targetChest.closerToCenterThan(maid.position(), 3.2)) {
            // Re-verify chest still exists before assuming CHEST_FULL
            if (MaidChestHelper.getItemHandler(level, targetChest).isEmpty()) {
                targetChest = null;
                maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                checkCooldown = 10;
                return;
            }
            int moved = MaidChestHelper.depositGatheredItemsWithOverflow(level, maid, targetChest);
            if (moved > 0) {
                maid.swing(InteractionHand.MAIN_HAND);
                maid.playSound(SoundEvents.CHEST_CLOSE, 0.5f, 1.1f);
                MaidStatusTracker.clearStatus(maid);
            } else {
                MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
                chestFullBackoff = 100;
            }
            targetChest = null;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        } else {
            if (maid.position().distanceToSqr(lastPos) < 0.09) {
                stallTicks++;
                if (stallTicks == 25 && maid.onGround()) {
                    maid.getJumpControl().jump();
                } else if (stallTicks >= 60) {
                    // Unreachable chest: back off cleanly instead of stalling
                    targetChest = null;
                    chestFullBackoff = 60;
                    maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                    maid.getNavigation().stop();
                    return;
                }
            } else {
                lastPos = maid.position();
                stallTicks = 0;
            }
            if (maid.getNavigation().isDone()) {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, targetChest, 0.7f, 2);
            }
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        targetChest = null;
        stallTicks = 0;
    }
}
