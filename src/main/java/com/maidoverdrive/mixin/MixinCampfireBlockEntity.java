package com.maidoverdrive.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.task.TaskChef;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.items.ItemHandlerHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Comparator;
import java.util.List;

/**
 * Transfers finished campfire food directly into a nearby Chef maid's inventory
 * instead of popping it off as a ground item entity (falling back to normal drops
 * if no Chef maid is nearby or if her inventory is full).
 */
@Mixin(CampfireBlockEntity.class)
public abstract class MixinCampfireBlockEntity {

    @Redirect(
            method = "cookTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/Containers;dropItemStack(Lnet/minecraft/world/level/Level;DDDLnet/minecraft/world/item/ItemStack;)V"
            )
    )
    private static void maidoverdrive$deliverCookedFoodToChefMaid(Level level, double x, double y, double z, ItemStack cooked) {
        if (!level.isClientSide && !cooked.isEmpty()) {
            AABB searchBox = new AABB(x - 24.0D, y - 8.0D, z - 24.0D, x + 25.0D, y + 9.0D, z + 25.0D);
            List<EntityMaid> chefs = level.getEntitiesOfClass(EntityMaid.class, searchBox,
                    maid -> maid.isAlive()
                            && !maid.isInSittingPose()
                            && maid.getTask() instanceof TaskChef);
            if (!chefs.isEmpty()) {
                chefs.sort(Comparator.comparingDouble(m -> m.distanceToSqr(x + 0.5D, y + 0.5D, z + 0.5D)));
                ItemStack remaining = cooked.copy();
                for (EntityMaid chef : chefs) {
                    remaining = ItemHandlerHelper.insertItemStacked(chef.getAvailableBackpackInv(), remaining, false);
                    if (remaining.isEmpty()) {
                        return;
                    }
                }
                if (remaining.getCount() < cooked.getCount()) {
                    Containers.dropItemStack(level, x, y, z, remaining);
                    return;
                }
            }
        }
        Containers.dropItemStack(level, x, y, z, cooked);
    }
}
