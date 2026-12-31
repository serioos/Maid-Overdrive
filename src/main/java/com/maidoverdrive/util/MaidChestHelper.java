package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.*;
import java.util.function.Predicate;

/**
 * Helper for finding a maid's linked (or nearest) container via chunk BlockEntity maps,
 * resolving multi-chest overflow / adjacent output chests, checking inventory space,
 * and safely depositing/extracting items.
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
        if (pos == null || !level.isLoaded(pos)) {
            return Optional.empty();
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || be.isRemoved()) {
            return Optional.empty();
        }
        return be.getCapability(ForgeCapabilities.ITEM_HANDLER).resolve();
    }

    /**
     * If pos is half of a vanilla double chest, returns the other half's BlockPos so we don't
     * treat the partner half as a separate adjacent chest.
     */
    public static Optional<BlockPos> getDoubleChestPartner(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return Optional.empty();
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)) {
            ChestType type = state.getValue(ChestBlock.TYPE);
            if (type != ChestType.SINGLE) {
                Direction connected = ChestBlock.getConnectedDirection(state);
                return Optional.of(pos.relative(connected));
            }
        }
        return Optional.empty();
    }

    /**
     * Finds distinct storage containers directly touching primaryPos (all 6 neighbors, plus
     * neighbors of the double-chest partner half if primaryPos is a double chest), excluding
     * primaryPos itself and its double-chest partner.
     */
    public static List<BlockPos> findAdjacentChests(ServerLevel level, BlockPos primaryPos) {
        List<BlockPos> result = new ArrayList<>();
        if (primaryPos == null || !level.isLoaded(primaryPos)) {
            return result;
        }
        Set<BlockPos> excluded = new HashSet<>();
        excluded.add(primaryPos.immutable());
        Optional<BlockPos> partner = getDoubleChestPartner(level, primaryPos);
        partner.ifPresent(p -> excluded.add(p.immutable()));

        List<BlockPos> origins = new ArrayList<>();
        origins.add(primaryPos);
        partner.ifPresent(origins::add);

        Set<BlockPos> seen = new HashSet<>(excluded);
        for (BlockPos origin : origins) {
            for (Direction dir : Direction.values()) {
                BlockPos neighbor = origin.relative(dir);
                if (seen.contains(neighbor) || !level.isLoaded(neighbor)) {
                    continue;
                }
                BlockEntity be = level.getBlockEntity(neighbor);
                if (isStorageContainer(be)) {
                    BlockPos imm = neighbor.immutable();
                    result.add(imm);
                    seen.add(imm);
                    // Avoid adding both halves of an adjacent double chest twice
                    getDoubleChestPartner(level, imm).ifPresent(p -> seen.add(p.immutable()));
                }
            }
        }
        return result;
    }

    /**
     * Finds the first adjacent storage chest touching primaryPos (used by Crafter, Trader,
     * and Chef separate output chest).
     */
    public static Optional<BlockPos> findAdjacentOutputChest(ServerLevel level, BlockPos primaryPos) {
        List<BlockPos> adj = findAdjacentChests(level, primaryPos);
        return adj.isEmpty() ? Optional.empty() : Optional.of(adj.get(0));
    }

    /**
     * Resolves the ordered list of deposit chest positions for a maid:
     * 1. Primary chest
     * 2. Linked secondary overflow chest (if configured)
     * 3. Adjacent chests touching primary chest (if multi-chest overflow is enabled)
     */
    public static List<BlockPos> getDepositChestPositions(ServerLevel level, EntityMaid maid, BlockPos primaryPos) {
        List<BlockPos> positions = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        if (primaryPos != null && level.isLoaded(primaryPos) && getItemHandler(level, primaryPos).isPresent()) {
            positions.add(primaryPos.immutable());
            seen.add(primaryPos.immutable());
            getDoubleChestPartner(level, primaryPos).ifPresent(p -> seen.add(p.immutable()));
        }

        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        boolean overflowGlobal = MaidOverdriveConfig.ENABLE_MULTI_CHEST_OVERFLOW.get();
        if (overflowGlobal && data.getOverflowChest().isPresent()) {
            BlockPos ov = data.getOverflowChest().get();
            if (!seen.contains(ov) && level.isLoaded(ov) && getItemHandler(level, ov).isPresent()) {
                positions.add(ov.immutable());
                seen.add(ov.immutable());
                getDoubleChestPartner(level, ov).ifPresent(p -> seen.add(p.immutable()));
            }
        }
        if (overflowGlobal && data.isUseAdjacentOverflow() && primaryPos != null) {
            for (BlockPos adj : findAdjacentChests(level, primaryPos)) {
                if (!seen.contains(adj)) {
                    positions.add(adj);
                    seen.add(adj);
                }
            }
        }
        return positions;
    }

    /**
     * Inserts an ItemStack into primaryChest, spilling into the maid's overflow chest and
     * adjacent chests when multi-chest overflow is enabled. Returns any remaining uninserted stack.
     */
    public static ItemStack insertWithOverflow(ServerLevel level, EntityMaid maid, BlockPos primaryChest, ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack remaining = stack.copy();
        for (BlockPos pos : getDepositChestPositions(level, maid, primaryChest)) {
            Optional<IItemHandler> handlerOpt = getItemHandler(level, pos);
            if (handlerOpt.isEmpty()) continue;
            remaining = ItemHandlerHelper.insertItemStacked(handlerOpt.get(), remaining, false);
            if (remaining.isEmpty()) {
                return ItemStack.EMPTY;
            }
        }
        return remaining;
    }

    /**
     * Checks whether at least one item from stack can fit into primaryChest or any of its overflow chests.
     */
    public static boolean canInsertAtLeastOneWithOverflow(ServerLevel level, EntityMaid maid, BlockPos primaryChest, ItemStack stack) {
        if (stack.isEmpty()) return false;
        for (BlockPos pos : getDepositChestPositions(level, maid, primaryChest)) {
            Optional<IItemHandler> handlerOpt = getItemHandler(level, pos);
            if (handlerOpt.isEmpty()) continue;
            ItemStack remainder = ItemHandlerHelper.insertItemStacked(handlerOpt.get(), stack.copy(), true);
            if (remainder.getCount() < stack.getCount()) {
                return true;
            }
        }
        return false;
    }

    public static boolean canInsertAtLeastOne(IItemHandler chest, ItemStack stack) {
        if (stack.isEmpty()) return false;
        ItemStack remainder = ItemHandlerHelper.insertItemStacked(chest, stack.copy(), true);
        return remainder.getCount() < stack.getCount();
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

    /**
     * Deposits gathered items into primaryChest, automatically spilling into overflow/adjacent chests
     * if primaryChest fills up.
     */
    public static int depositGatheredItemsWithOverflow(ServerLevel level, EntityMaid maid, BlockPos primaryChest) {
        int totalMoved = 0;
        for (BlockPos chestPos : getDepositChestPositions(level, maid, primaryChest)) {
            Optional<IItemHandler> handlerOpt = getItemHandler(level, chestPos);
            if (handlerOpt.isEmpty()) continue;
            totalMoved += depositGatheredItems(maid, handlerOpt.get());
            if (!hasDepositableItems(maid)) {
                break;
            }
        }
        return totalMoved;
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

    /**
     * Extracts up to maxCount items matching predicate from primaryChest or any overflow/adjacent chest.
     */
    public static ItemStack extractMatchingWithOverflow(ServerLevel level, EntityMaid maid, BlockPos primaryChest,
                                                        Predicate<ItemStack> predicate, int maxCount) {
        for (BlockPos chestPos : getDepositChestPositions(level, maid, primaryChest)) {
            Optional<IItemHandler> handlerOpt = getItemHandler(level, chestPos);
            if (handlerOpt.isEmpty()) continue;
            ItemStack found = extractMatching(handlerOpt.get(), predicate, maxCount);
            if (!found.isEmpty()) {
                return found;
            }
        }
        return ItemStack.EMPTY;
    }

    /**
     * Checks if primaryChest (or any overflow/adjacent chest) contains at least one item matching predicate.
     */
    public static boolean containsMatchingWithOverflow(ServerLevel level, EntityMaid maid, BlockPos primaryChest,
                                                       Predicate<ItemStack> predicate) {
        for (BlockPos chestPos : getDepositChestPositions(level, maid, primaryChest)) {
            Optional<IItemHandler> handlerOpt = getItemHandler(level, chestPos);
            if (handlerOpt.isEmpty()) continue;
            IItemHandler h = handlerOpt.get();
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (!s.isEmpty() && predicate.test(s)) {
                    return true;
                }
            }
        }
        return false;
    }

    private MaidChestHelper() {}
}
