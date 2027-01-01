package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.SchedulePos;
import com.maidoverdrive.util.BlockFilterHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps a maid's own home radius after TLM applies its work, idle or sleep range. */
@Mixin(value = SchedulePos.class, remap = false)
public abstract class MixinSchedulePos {

    @Inject(method = "restrictTo", at = @At("RETURN"))
    private void maidoverdrive$homeRadius(EntityMaid maid, CallbackInfo ci) {
        int custom = BlockFilterHelper.getFilterData(maid).getWorkRadius();
        if (custom > 0 && maid.isHomeModeEnable() && maid.hasRestriction()) {
            maid.restrictTo(maid.getRestrictCenter(), custom);
        }
    }
}
