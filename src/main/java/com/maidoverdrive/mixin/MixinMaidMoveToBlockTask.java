package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidCheckRateTask;
import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidMoveToBlockTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adaptive scan cadence: when a maid successfully finds a valid work block,
 * immediately tighten her next check tick count so she chains jobs smoothly
 * without pausing, while keeping gentle backoff when no work exists.
 */
@Mixin(value = MaidMoveToBlockTask.class, remap = false)
public abstract class MixinMaidMoveToBlockTask extends MaidCheckRateTask {

    protected MixinMaidMoveToBlockTask() {
        super(java.util.Collections.emptyMap());
    }

    @Inject(method = "searchForDestination", at = @At("TAIL"))
    private void maidoverdrive$tightenCooldownWhenActive(ServerLevel worldIn, EntityMaid maid, CallbackInfo ci) {
        if (!MaidOverdriveConfig.ENABLE_AI_OPTIMIZATION.get()
                || (MaidOverdriveConfig.AI_OPTIMIZE_OVERDRIVE_ONLY.get()
                && !this.getClass().getName().startsWith("com.maidoverdrive."))) {
            return;
        }
        if (maid.getBrain().hasMemoryValue(InitEntities.TARGET_POS.get())) {
            int exactTicks = Math.max(1, MaidOverdriveConfig.AI_ACTIVE_RECHECK_TICKS.get());
            ((MaidCheckRateTaskAccessor) this).maidoverdrive$setNextCheckTickCountRaw(exactTicks);
        }
    }
}
