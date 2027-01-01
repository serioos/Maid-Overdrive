package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidFollowOwnerTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.MaidSocialData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Applies each maid's custom Follow Mode wandering radius (independent of Home Mode radius)
 * inside TLM's MaidFollowOwnerTask.
 */
@Mixin(value = MaidFollowOwnerTask.class, remap = false)
public abstract class MixinMaidFollowOwnerTask {

    @Redirect(
            method = "start(Lnet/minecraft/server/level/ServerLevel;Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;J)V",
            at = @At(value = "INVOKE", target = "Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;getRestrictRadius()F", remap = true),
            require = 0
    )
    private float maidoverdrive$applyCustomFollowRadius(EntityMaid maid) {
        int customFollow = MaidSocialData.get(maid).getFollowRadius();
        if (customFollow > 0) {
            return (float) customFollow;
        }
        return maid.getRestrictRadius();
    }
}
