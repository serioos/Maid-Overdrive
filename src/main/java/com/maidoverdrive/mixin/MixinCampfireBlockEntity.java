package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.task.TaskChef;
import com.maidoverdrive.util.BlockFilterHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.items.ItemHandlerHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

import java.util.Comparator;
import java.util.List;

/**
 * Transfers finished campfire food directly into a nearby Chef maid's inventory
 * instead of popping it off as a ground item entity (falling back to normal drops
 * if direct drop capture is disabled, no Chef maid covers this campfire in her work area,
 * or her inventory is full). Uses @ModifyArgs instead of @Redirect for multi-mod compatibility.
 */
@Mixin(CampfireBlockEntity.class)
public abstract class MixinCampfireBlockEntity {

    @ModifyArgs(
            method = "cookTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/Containers;dropItemStack(Lnet/minecraft/world/level/Level;DDDLnet/minecraft/world/item/ItemStack;)V"
            )
    )
    private static void maidoverdrive$deliverCookedFoodToChefMaid(Args args) {
        if (!MaidOverdriveConfig.ENABLE_DIRECT_DROP_CAPTURE.get()) {
            return;
        }
        Level level = args.get(0);
        double x = args.get(1);
        double y = args.get(2);
        double z = args.get(3);
        ItemStack cooked = args.get(4);
        if (level == null || level.isClientSide || cooked == null || cooked.isEmpty()) {
            return;
        }

        BlockPos campfirePos = BlockPos.containing(x, y, z);
        double maxR = BlockFilterData.MAX_WORK_RADIUS;
        AABB searchBox = new AABB(x - maxR, y - 8.0D, z - maxR, x + maxR + 1.0D, y + 9.0D, z + maxR + 1.0D);
        List<EntityMaid> chefs = level.getEntitiesOfClass(EntityMaid.class, searchBox,
                maid -> maid.isAlive()
                        && !maid.isInSittingPose()
                        && maid.getTask() instanceof TaskChef
                        && BlockFilterHelper.isWithinWorkArea(maid, campfirePos));
        if (chefs.isEmpty()) {
            return;
        }

        chefs.sort(Comparator.comparingDouble(m -> m.distanceToSqr(x, y, z)));
        ItemStack remaining = cooked.copy();
        for (EntityMaid chef : chefs) {
            remaining = ItemHandlerHelper.insertItemStacked(chef.getAvailableBackpackInv(), remaining, false);
            if (remaining.isEmpty()) {
                args.set(4, ItemStack.EMPTY);
                return;
            }
        }
        if (remaining.getCount() < cooked.getCount()) {
            args.set(4, remaining);
        }
    }
}
