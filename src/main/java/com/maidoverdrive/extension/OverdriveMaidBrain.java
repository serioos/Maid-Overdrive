package com.maidoverdrive.extension;

import com.github.tartaricacid.touhoulittlemaid.api.entity.ai.IExtraMaidBrain;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.Lists;
import com.maidoverdrive.ai.core.MaidAutoAttackBehavior;
import com.maidoverdrive.ai.core.MaidRelayBehavior;
import com.maidoverdrive.ai.core.MaidSmartDepositBehavior;
import com.maidoverdrive.ai.core.MaidSmartToolSwapBehavior;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.ai.social.MaidGiftAndCookBehavior;
import com.maidoverdrive.ai.social.MaidSocialGossipBehavior;
import com.maidoverdrive.ai.social.MaidTantrumBehavior;
import com.maidoverdrive.ai.social.MaidWeatherMoodBehavior;
import com.maidoverdrive.compat.obsessed.MaidObsessedCompatBehavior;
import com.maidoverdrive.compat.obsessed.ObsessedCompatBridge;
import com.mojang.datafixers.util.Pair;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraftforge.fml.ModList;

import java.util.List;

/**
 * Injects Maid Overdrive's core AI enhancements, cooperative Relay handoffs,
 * Update 2.0 living household social behaviors, and optional soft-compat behaviors
 * into every maid's Brain via IExtraMaidBrain.
 */
public class OverdriveMaidBrain implements IExtraMaidBrain {

    @Override
    public List<Pair<Integer, BehaviorControl<? super EntityMaid>>> getCoreBehaviors() {
        return Lists.newArrayList(
                Pair.of(1, new MaidAutoAttackBehavior()),
                Pair.of(2, new MaidStuckRecoveryBehavior()),
                Pair.of(3, new MaidTantrumBehavior())
        );
    }

    @Override
    public List<Pair<Integer, BehaviorControl<? super EntityMaid>>> getIdleBehaviors() {
        List<Pair<Integer, BehaviorControl<? super EntityMaid>>> list = Lists.newArrayList(
                Pair.of(6, new MaidSocialGossipBehavior()),
                Pair.of(7, new MaidGiftAndCookBehavior()),
                Pair.of(8, new MaidWeatherMoodBehavior())
        );
        if (ModList.get().isLoaded(ObsessedCompatBridge.MOD_ID)) {
            list.add(Pair.of(9, new MaidObsessedCompatBehavior()));
        }
        return list;
    }

    @Override
    public List<Pair<Integer, BehaviorControl<? super EntityMaid>>> getWorkBehaviors() {
        List<Pair<Integer, BehaviorControl<? super EntityMaid>>> list = Lists.newArrayList(
                Pair.of(3, new MaidSmartToolSwapBehavior()),
                Pair.of(4, new MaidSmartDepositBehavior()),
                Pair.of(6, new MaidRelayBehavior()),
                Pair.of(12, new MaidWeatherMoodBehavior()),
                Pair.of(13, new MaidGiftAndCookBehavior()),
                Pair.of(14, new MaidSocialGossipBehavior())
        );
        if (ModList.get().isLoaded(ObsessedCompatBridge.MOD_ID)) {
            list.add(Pair.of(15, new MaidObsessedCompatBehavior()));
        }
        return list;
    }
}
