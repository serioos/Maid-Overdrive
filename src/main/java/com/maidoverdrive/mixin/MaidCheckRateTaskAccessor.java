package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidCheckRateTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Direct accessor for MaidCheckRateTask.nextCheckTickCount so adaptive recheck
 * logic can set the exact configured tick delay without being multiplied a second
 * time by MixinMaidCheckRateTask.
 */
@Mixin(value = MaidCheckRateTask.class, remap = false)
public interface MaidCheckRateTaskAccessor {
    @Accessor(value = "nextCheckTickCount", remap = false)
    void maidoverdrive$setNextCheckTickCountRaw(int value);
}
