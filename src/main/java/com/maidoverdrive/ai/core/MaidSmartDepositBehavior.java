package com.maidoverdrive.ai.core;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.task.TaskLumberjack;
import com.maidoverdrive.task.TaskMiner;
import com.maidoverdrive.task.TaskShoveler;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;

import java.util.Optional;

/**
 * When a gathering maid's inventory exceeds the configured fullness threshold,
 * walks to her linked (or nearest) chest and deposits gathered resources automatically.
 */
public class MaidSmartDepositBehavior extends Behavior<EntityMaid> {
    private BlockPos targetChest = null;
    private int checkCooldown = 0;

    public MaidSmartDepositBehavior() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 160);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (!MaidOverdriveConfig.ENABLE_AUTO_DEPOSIT.get()) {
            return false;
        }
        IMaidTask task = maid.getTask();
        if (!(task instanceof TaskLumberjack || task instanceof TaskMiner || task instanceof TaskShoveler)) {
            return false;
        }
        if (checkCooldown > 0) {
            checkCooldown--;
            return false;
        }
        checkCooldown = 40;
        if (MaidChestHelper.getInventoryFullness(maid) < MaidOverdriveConfig.AUTO_DEPOSIT_THRESHOLD.get()) {
            return false;
        }
        if (!MaidChestHelper.hasDepositableItems(maid)) {
            return false;
        }
        int searchRadius = Math.max(8, (int) maid.getRestrictRadius());
        Optional<BlockPos> chest = MaidChestHelper.findLinkedOrNearestChest(level, maid, searchRadius);
        if (chest.isEmpty()) {
            return false;
        }
        targetChest = chest.get();
        return true;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetChest != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetChest, 0.7f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return targetChest != null
                && MaidChestHelper.hasDepositableItems(maid)
                && MaidChestHelper.getInventoryFullness(maid) >= MaidOverdriveConfig.AUTO_DEPOSIT_THRESHOLD.get() * 0.5;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetChest == null) return;
        if (targetChest.closerToCenterThan(maid.position(), 3.2)) {
            int moved = MaidChestHelper.getItemHandler(level, targetChest)
                    .map(handler -> MaidChestHelper.depositGatheredItems(maid, handler))
                    .orElse(0);
            if (moved > 0) {
                maid.swing(InteractionHand.MAIN_HAND);
                maid.playSound(SoundEvents.CHEST_CLOSE, 0.5f, 1.1f);
            } else {
                // Chest is likely full; back off for 10 seconds so the maid resumes working instead of looping
                checkCooldown = 200;
            }
            targetChest = null;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetChest, 0.7f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        targetChest = null;
    }
}
