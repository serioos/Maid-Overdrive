package com.maidoverdrive.ai.core;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.task.TaskLumberjack;
import com.maidoverdrive.task.TaskMiner;
import com.maidoverdrive.task.TaskShoveler;
import com.maidoverdrive.task.TaskStripMiner;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidStatusTracker;
import com.maidoverdrive.util.MaidToolHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.function.Predicate;

/**
 * Automatically swaps the best usable tool into the maid's mainhand for her active gathering task,
 * upgrades to better tools in her backpack periodically, retires tools before they shatter
 * (configurable durability threshold), and walks to her linked chest to restock a fresh replacement
 * tool when she has no usable tool left in inventory.
 */
public class MaidSmartToolSwapBehavior extends Behavior<EntityMaid> {
    private int cooldown = 0;
    private int upgradeCheckCooldown = 0;
    private int chestBackoff = 0;
    private int stallTicks = 0;
    private Vec3 lastPos = null;
    private BlockPos restockChestPos = null;

    public MaidSmartToolSwapBehavior() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 240);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (!MaidOverdriveConfig.ENABLE_AUTO_TOOL_SWAP.get()
                || MaidAutoAttackBehavior.isEngagedInCombat(maid)) {
            return false;
        }
        if (cooldown > 0) {
            cooldown--;
            return false;
        }
        Predicate<ItemStack> matcher = getRequiredToolMatcher(maid.getTask());
        if (matcher == null) {
            MaidStatus current = MaidStatusTracker.getServerStatus(maid);
            if (current == MaidStatus.TOOL_LOW || current == MaidStatus.NO_TOOL) {
                MaidStatusTracker.clearStatus(maid);
            }
            return false;
        }

        if (MaidToolHelper.isUsableTool(maid.getMainHandItem(), matcher)) {
            MaidStatus current = MaidStatusTracker.getServerStatus(maid);
            if (current == MaidStatus.TOOL_LOW || current == MaidStatus.NO_TOOL) {
                MaidStatusTracker.clearStatus(maid);
            }
            // Periodically upgrade to a higher-tier/better-enchanted tool from the maid's backpack
            if (upgradeCheckCooldown > 0) {
                upgradeCheckCooldown--;
                return false;
            }
            upgradeCheckCooldown = 40;
            if (MaidToolHelper.hasBetterToolInBackpack(maid, matcher, false)) {
                this.restockChestPos = null;
                return true;
            }
            return false;
        }

        // Case 1: Usable replacement is already in the maid's own inventory -> swap immediately
        if (MaidToolHelper.hasUsableTool(maid, matcher)) {
            this.restockChestPos = null;
            return true;
        }

        // Case 2: No usable tool in inventory -> check linked/nearby chest for a fresh replacement
        if (chestBackoff > 0) {
            chestBackoff--;
        } else if (MaidOverdriveConfig.ENABLE_TOOL_RESTOCK_FROM_CHEST.get()) {
            int searchRadius = Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid));
            Optional<BlockPos> chestOpt = MaidChestHelper.findLinkedOrNearestChest(level, maid, searchRadius);
            if (chestOpt.isPresent()
                    && MaidToolHelper.chestHasUsableTool(level, maid, chestOpt.get(), matcher)) {
                this.restockChestPos = chestOpt.get();
                return true;
            }
        }

        // Case 3: No usable tool anywhere -> show status bubble (TOOL_LOW if worn tool is held, else NO_TOOL)
        boolean lowHeld = MaidToolHelper.hasLowDurabilityToolInHand(maid, matcher);
        MaidStatusTracker.setStatus(maid, lowHeld ? MaidStatus.TOOL_LOW : MaidStatus.NO_TOOL);
        cooldown = 30;
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        Predicate<ItemStack> matcher = getRequiredToolMatcher(maid.getTask());
        if (matcher == null) {
            restockChestPos = null;
            return;
        }
        if (restockChestPos == null) {
            MaidToolHelper.equipBestTool(maid, matcher);
            MaidStatusTracker.clearStatus(maid);
            cooldown = 20;
        } else {
            this.lastPos = maid.position();
            this.stallTicks = 0;
            maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
            BehaviorUtils.setWalkAndLookTargetMemories(maid, restockChestPos, 0.7f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        if (MaidAutoAttackBehavior.isEngagedInCombat(maid)) {
            return false;
        }
        Predicate<ItemStack> matcher = getRequiredToolMatcher(maid.getTask());
        return restockChestPos != null
                && matcher != null
                && !MaidToolHelper.isUsableTool(maid.getMainHandItem(), matcher);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (restockChestPos == null) return;
        Predicate<ItemStack> matcher = getRequiredToolMatcher(maid.getTask());
        if (matcher == null) {
            restockChestPos = null;
            return;
        }

        if (restockChestPos.closerToCenterThan(maid.position(), 3.2D)) {
            boolean swapped = MaidToolHelper.restockToolFromChest(level, maid, restockChestPos, matcher, false);
            if (swapped) {
                maid.swing(InteractionHand.MAIN_HAND);
                maid.playSound(SoundEvents.CHEST_CLOSE, 0.5f, 1.1f);
                MaidStatusTracker.clearStatus(maid);
            } else {
                boolean lowHeld = MaidToolHelper.hasLowDurabilityToolInHand(maid, matcher);
                MaidStatusTracker.setStatus(maid, lowHeld ? MaidStatus.TOOL_LOW : MaidStatus.NO_TOOL);
            }
            restockChestPos = null;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            cooldown = 20;
        } else {
            Vec3 current = maid.position();
            if (lastPos != null && current.distanceToSqr(lastPos) < 0.04D) {
                stallTicks++;
                if (stallTicks >= 60) {
                    boolean lowHeld = MaidToolHelper.hasLowDurabilityToolInHand(maid, matcher);
                    MaidStatusTracker.setStatus(maid, lowHeld ? MaidStatus.TOOL_LOW : MaidStatus.NO_TOOL);
                    restockChestPos = null;
                    maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                    chestBackoff = 120;
                    cooldown = 40;
                    return;
                }
            } else {
                lastPos = current;
                stallTicks = 0;
            }
            if (maid.getNavigation().isDone()) {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, restockChestPos, 0.7f, 2);
            }
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        restockChestPos = null;
        lastPos = null;
        stallTicks = 0;
    }

    private Predicate<ItemStack> getRequiredToolMatcher(IMaidTask task) {
        if (task instanceof TaskLumberjack) {
            return MaidToolHelper::isAxe;
        }
        if (task instanceof TaskMiner || task instanceof TaskStripMiner) {
            return MaidToolHelper::isPickaxe;
        }
        if (task instanceof TaskShoveler) {
            return MaidToolHelper::isShovel;
        }
        return null;
    }
}
