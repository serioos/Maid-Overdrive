package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.item.EntitySit;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.ai.core.MaidTeaBreakBehavior;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A picnic seat stands working maids up; leave those on a tea break where they are. */
@Mixin(value = EntitySit.class, remap = false)
public abstract class MixinEntitySit {

    @Inject(method = "tickMaid", at = @At("HEAD"), cancellable = true)
    private void maidoverdrive$stayForTea(EntityMaid maid, CallbackInfo ci) {
        if (!MaidTeaBreakBehavior.isAtTea(maid)) {
            return;
        }
        Entity seat = (Entity) (Object) this;
        maid.setYRot(seat.getYRot());
        maid.setYHeadRot(seat.getYRot());
        // The same small favorability gain the seat normally gives
        if (seat.tickCount % 20 == 0) {
            maid.getFavorabilityManager().apply(((EntitySit) seat).getJoyType());
        }
        ci.cancel();
    }
}
