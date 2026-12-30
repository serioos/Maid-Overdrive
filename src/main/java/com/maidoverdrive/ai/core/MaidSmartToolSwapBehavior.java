package com.maidoverdrive.ai.core;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.task.TaskLumberjack;
import com.maidoverdrive.task.TaskMiner;
import com.maidoverdrive.task.TaskShoveler;
import com.maidoverdrive.util.MaidToolHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;

import java.util.function.Predicate;

/**
 * Automatically swaps the best usable tool into the maid's mainhand for her active gathering task
 * and retires tools before they shatter (configurable durability threshold).
 */
public class MaidSmartToolSwapBehavior extends Behavior<EntityMaid> {
    private int cooldown = 0;

    public MaidSmartToolSwapBehavior() {
        super(ImmutableMap.of());
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (!MaidOverdriveConfig.ENABLE_AUTO_TOOL_SWAP.get()) {
            return false;
        }
        if (cooldown > 0) {
            cooldown--;
            return false;
        }
        Predicate<ItemStack> matcher = getRequiredToolMatcher(maid.getTask());
        if (matcher == null) {
            return false;
        }
        return !MaidToolHelper.isUsableTool(maid.getMainHandItem(), matcher)
                && MaidToolHelper.hasUsableTool(maid, matcher);
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        Predicate<ItemStack> matcher = getRequiredToolMatcher(maid.getTask());
        if (matcher != null) {
            MaidToolHelper.equipBestTool(maid, matcher);
        }
        cooldown = 20;
    }

    private Predicate<ItemStack> getRequiredToolMatcher(IMaidTask task) {
        if (task instanceof TaskLumberjack) {
            return s -> s.getItem() instanceof AxeItem;
        }
        if (task instanceof TaskMiner) {
            return s -> s.getItem() instanceof PickaxeItem;
        }
        if (task instanceof TaskShoveler) {
            return s -> s.getItem() instanceof ShovelItem;
        }
        return null;
    }
}
