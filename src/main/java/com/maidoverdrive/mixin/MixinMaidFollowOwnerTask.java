package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidFollowOwnerTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.util.MaidSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Per-maid follow distance. TLM starts following at (restrict radius - 2). */
@Mixin(value = MaidFollowOwnerTask.class, remap = false)
public abstract class MixinMaidFollowOwnerTask {

    // m_21535_ is the runtime name of getRestrictRadius; require = 0 so a mismatch cannot crash the game
    @Redirect(method = "start", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;m_21535_()F"))
    private float maidoverdrive$followRadius(EntityMaid maid) {
        int custom = MaidSettings.followRadius(maid);
        return custom > 0 ? custom + 2 : maid.getRestrictRadius();
    }
}
