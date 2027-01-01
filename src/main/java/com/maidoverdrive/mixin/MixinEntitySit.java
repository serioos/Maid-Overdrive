package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.item.EntitySit;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.ai.social.MaidSocialGossipBehavior;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Prevents Touhou Little Maid's EntitySit#tickMaid from immediately dismounting maids
 * who are participating in an active Maid Overdrive Picnic Mat tea party during WORK schedule.
 */
@Mixin(value = EntitySit.class, remap = false)
public abstract class MixinEntitySit {

    @Redirect(
            method = "tickMaid",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;stopRiding()V",
                    remap = true
            )
    )
    private void maidoverdrive$keepSeatedDuringTeaParty(EntityMaid maid) {
        if (MaidSocialGossipBehavior.isInActiveTeaParty(maid)) {
            return;
        }
        maid.stopRiding();
    }
}
