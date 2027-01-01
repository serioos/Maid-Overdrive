package com.maidoverdrive.extension;

import com.github.tartaricacid.touhoulittlemaid.api.entity.ai.IExtraMaidBrain;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.ai.core.MaidAutoAttackBehavior;
import com.maidoverdrive.ai.core.MaidSmartDepositBehavior;
import com.maidoverdrive.ai.core.MaidSmartToolSwapBehavior;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.mojang.datafixers.util.Pair;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;

import com.google.common.collect.Lists;
import java.util.List;

/**
 * Injects Maid Overdrive's core AI enhancements into every maid's Brain:
 * - Stuck recovery (un-stalls maids caught on ledges or unreachable blocks)
 * - Smart auto-tool swapping & low-durability protection
 * - Smart auto-deposit when inventory fills up during gathering tasks
 */
public class OverdriveMaidBrain implements IExtraMaidBrain {

    @Override
    public List<Pair<Integer, BehaviorControl<? super EntityMaid>>> getCoreBehaviors() {
        return Lists.newArrayList(
                Pair.of(1, new MaidAutoAttackBehavior()),
                Pair.of(2, new MaidStuckRecoveryBehavior())
        );
    }

    @Override
    public List<Pair<Integer, BehaviorControl<? super EntityMaid>>> getWorkBehaviors() {
        return Lists.newArrayList(
                Pair.of(3, new MaidSmartToolSwapBehavior()),
                Pair.of(3, new com.maidoverdrive.ai.core.MaidTeaBreakBehavior()),
                Pair.of(4, new MaidSmartDepositBehavior())
        );
    }
}
