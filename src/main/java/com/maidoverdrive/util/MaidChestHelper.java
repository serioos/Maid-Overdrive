package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Helper for finding a maid's linked (or nearest) container via chunk BlockEntity maps,
 * checking inventory space, and safely depositing/extracting items.
 */
public final class MaidChestHelper {

    public static boolean isStorageContainer(BlockEntity be) {
        if (be == null || be.isRemoved()) {
            return false;
        }
        if (be instanceof AbstractFurnaceBlockEntity
                || be instanceof CampfireBlockEntity
                || be instanceof BrewingStandBlockEntity) {
            return false;
        }
        return be.getCapability(ForgeCapabilities.ITEM_HANDLER).isPresent();
    }

    public static Optional<BlockPos> findLinkedOrNearestChest(ServerLevel level, EntityMaid maid, int radius) {
        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        if (data.getLinkedChest().isPresent()) {
            BlockPos linked = data.getLinkedChest().get();
            if (level.isLoaded(linked) && getItemHandler(level, linked).isPresent()) {
                return Optional.of(linked);
            }
        }
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        BlockPos maidPos = maid.blockPosition();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;

        int minChunkX = (center.getX() - radius) >> 4;
        int maxChunkX = (center.getX() + radius) >> 4;
        int minChunkZ = (center.getZ() - radius) >> 4;
        int maxChunkZ = (center.getZ() + radius) >> 4;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!isStorageContainer(be)) continue;
                    BlockPos pos = be.getBlockPos();
                    if (Math.abs(pos.getX() - center.getX()) > radius
                            || Math.abs(pos.getZ() - center.getZ()) > radius
                            || Math.abs(pos.getY() - center.getY()) > 4) {
                        continue;
                    }
                    double d = pos.distSqr(maidPos);
                    if (d < bestDist) {
                        bestDist = d;
                        best = pos.immutable();
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    public static Optional<IItemHandler> getItemHandler(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return Optional.empty();
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || be.isRemoved()) {
            return Optional.empty();
        }
        return be.getCapability(ForgeCapabilities.ITEM_HANDLER).resolve();
    }

    /**
     * Returns true if the maid's backpack inventory has at least one empty slot
     * to accept newly gathered items.
     */
    public static boolean hasEmptySlot(EntityMaid maid) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        int total = inv.getSlots();
        for (int i = 0; i < total; i++) {
            if (inv.getStackInSlot(i).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Computes fraction [0.0 .. 1.0] of occupied slots in the maid's backpack/inventory.
     */
    public static double getInventoryFullness(EntityMaid maid) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        int total = inv.getSlots();
        if (total <= 0) return 0.0;
        int filled = 0;
        for (int i = 0; i < total; i++) {
            if (!inv.getStackInSlot(i).isEmpty()) {
                filled++;
            }
        }
        return (double) filled / (double) total;
    }

    /**
     * Returns true if the maid has at least one gathered/depositable item in her backpack
     * (excluding tools, weapons, armor, food, torches, and 1 reserve stack per sapling type / bonemeal).
     */
    public static boolean hasDepositableItems(EntityMaid maid) {
        IItemHandler maidInv = maid.getAvailableBackpackInv();
        Set<Item> reservedSaplings = new HashSet<>();
        boolean reservedBoneMeal = false;
        for (int i = 0; i < maidInv.getSlots(); i++) {
            ItemStack stack = maidInv.getStackInSlot(i);
            if (stack.isEmpty() || shouldAlwaysKeepInMaid(stack)) {
                continue;
            }
            if (stack.is(ItemTags.SAPLINGS)) {
                if (reservedSaplings.add(stack.getItem())) {
                    continue;
                }
            } else if (stack.getItem() == Items.BONE_MEAL) {
                if (!reservedBoneMeal) {
                    reservedBoneMeal = true;
                    continue;
                }
            }
            return true;
        }
        return false;
    }

    /**
     * Deposits non-essential gathered items from the maid's backpack into the target chest,
     * preserving tools, weapons, armor, food, torches, and 1 reserve stack per sapling type / bonemeal.
     */
    public static int depositGatheredItems(EntityMaid maid, IItemHandler chest) {
        IItemHandler maidInv = maid.getAvailableBackpackInv();
        Set<Item> reservedSaplings = new HashSet<>();
        boolean reservedBoneMeal = false;
        int movedStacks = 0;
        for (int i = 0; i < maidInv.getSlots(); i++) {
            ItemStack stack = maidInv.getStackInSlot(i);
            if (stack.isEmpty() || shouldAlwaysKeepInMaid(stack)) {
                continue;
            }
            if (stack.is(ItemTags.SAPLINGS)) {
                if (reservedSaplings.add(stack.getItem())) {
                    continue;
                }
            } else if (stack.getItem() == Items.BONE_MEAL) {
                if (!reservedBoneMeal) {
                    reservedBoneMeal = true;
                    continue;
                }
            }
            ItemStack extracted = maidInv.extractItem(i, stack.getCount(), true);
            if (extracted.isEmpty()) continue;

            ItemStack remainder = ItemHandlerHelper.insertItemStacked(chest, extracted, false);
            int inserted = extracted.getCount() - remainder.getCount();
            if (inserted > 0) {
                maidInv.extractItem(i, inserted, false);
                movedStacks++;
            }
        }
        return movedStacks;
    }

    private static boolean shouldAlwaysKeepInMaid(ItemStack stack) {
        Item item = stack.getItem();
        return item instanceof DiggerItem
                || item instanceof SwordItem
                || item instanceof BowItem
                || item instanceof CrossbowItem
                || item instanceof ArmorItem
                || item instanceof ShieldItem
                || item instanceof ShearsItem
                || item.isEdible()
                || item == Items.TORCH;
    }

    /**
     * Extracts up to maxCount items matching predicate from a container.
     */
    public static ItemStack extractMatching(IItemHandler container, Predicate<ItemStack> predicate, int maxCount) {
        for (int i = 0; i < container.getSlots(); i++) {
            ItemStack stack = container.getStackInSlot(i);
            if (!stack.isEmpty() && predicate.test(stack)) {
                ItemStack extracted = container.extractItem(i, Math.min(maxCount, stack.getCount()), false);
                if (!extracted.isEmpty()) {
                    return extracted;
                }
            }
        }
        return ItemStack.EMPTY;
    }

    private MaidChestHelper() {}
}
