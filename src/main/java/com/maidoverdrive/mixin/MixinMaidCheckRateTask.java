package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidCheckRateTask;
import com.maidoverdrive.config.MaidOverdriveConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Overwrites TLM's MaidCheckRateTask cooldown scheduling so all maid tasks
 * (both vanilla TLM and addon tasks) respond dramatically faster.
 */
@Mixin(value = MaidCheckRateTask.class, remap = false)
public abstract class MixinMaidCheckRateTask {

    private boolean maidoverdrive$shouldScaleTask() {
        if (!MaidOverdriveConfig.ENABLE_AI_OPTIMIZATION.get()) {
            return false;
        }
        if (MaidOverdriveConfig.AI_OPTIMIZE_OVERDRIVE_ONLY.get()) {
            return this.getClass().getName().startsWith("com.maidoverdrive.");
        }
        return true;
    }

    @ModifyVariable(method = "setNextCheckTickCount", at = @At("HEAD"), argsOnly = true)
    private int maidoverdrive$optimizeCheckDelay(int nextCheckTickCount) {
        if (!maidoverdrive$shouldScaleTask() || nextCheckTickCount <= 2) {
            return nextCheckTickCount;
        }
        double mult = MaidOverdriveConfig.AI_CHECK_RATE_MULTIPLIER.get();
        return Math.max(2, (int) Math.round(nextCheckTickCount * mult));
    }

    @ModifyVariable(method = "setMaxCheckRate", at = @At("HEAD"), argsOnly = true)
    private int maidoverdrive$optimizeMaxRate(int maxCheckRate) {
        if (!maidoverdrive$shouldScaleTask() || maxCheckRate <= 4) {
            return maxCheckRate;
        }
        double mult = MaidOverdriveConfig.AI_CHECK_RATE_MULTIPLIER.get();
        return Math.max(4, (int) Math.round(maxCheckRate * mult));
    }
}
