package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidCheckRateTask;
import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidMoveToBlockTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.util.MaidAiPerformanceTracker;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adaptive scan cadence + Smart Sleep:
 * - When a maid finds a valid work block, immediately wake her and tighten her next check
 *   so she chains jobs smoothly without pausing.
 * - When no work exists, record an empty scan and progressively scale backoff (2x -> 4x -> 8x)
 *   plus gentle LOD throttling when no player is nearby.
 */
@Mixin(value = MaidMoveToBlockTask.class, remap = false)
public abstract class MixinMaidMoveToBlockTask extends MaidCheckRateTask {

    protected MixinMaidMoveToBlockTask() {
        super(java.util.Collections.emptyMap());
    }

    @Inject(method = "searchForDestination", at = @At("TAIL"))
    private void maidoverdrive$adaptiveSmartSleep(ServerLevel worldIn, EntityMaid maid, CallbackInfo ci) {
        if (!MaidOverdriveConfig.ENABLE_AI_OPTIMIZATION.get()) {
            return;
        }
        if (maid.getBrain().hasMemoryValue(InitEntities.TARGET_POS.get())) {
            MaidAiPerformanceTracker.recordActiveWork(maid);
            int exactTicks = Math.max(1, MaidOverdriveConfig.AI_ACTIVE_RECHECK_TICKS.get());
            ((MaidCheckRateTaskAccessor) this).maidoverdrive$setNextCheckTickCountRaw(exactTicks);
        } else {
            int baseDelay = Math.max(10, MaidOverdriveConfig.AI_ACTIVE_RECHECK_TICKS.get() * 3);
            int sleepDelay = MaidAiPerformanceTracker.recordEmptyScanAndComputeDelay(worldIn, maid, baseDelay);
            ((MaidCheckRateTaskAccessor) this).maidoverdrive$setNextCheckTickCountRaw(sleepDelay);
        }
    }
}
