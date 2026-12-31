package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import javax.annotation.Nullable;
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

    public record ResolvedChest(BlockPos pos, IItemHandler handler) {}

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

    /**
     * Checks whether a player is allowed to open/modify a container (respecting vanilla lockKey).
     */
    public static boolean canPlayerAccessContainer(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (player == null || level == null || pos == null || !level.isLoaded(pos)) {
            return false;
        }
        if (!level.mayInteract(player, pos)) {
            return false;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (!isStorageContainer(be)) {
            return false;
        }
        if (be instanceof BaseContainerBlockEntity locked && !locked.canOpen(player)) {
            return false;
        }
        return true;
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
        int verticalRange = MaidOverdriveConfig.SEARCH_VERTICAL_RANGE.get();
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
                    BlockPos pos = be.getBlockPos();
                    if (Math.abs(pos.getX() - center.getX()) > radius
                            || Math.abs(pos.getZ() - center.getZ()) > radius
                            || Math.abs(pos.getY() - center.getY()) > verticalRange) {
                        continue;
                    }
                    double d = pos.distSqr(maidPos);
                    if (d >= bestDist) {
                        continue;
                    }
                    if (!isStorageContainer(be)) continue;
                    bestDist = d;
                    best = pos.immutable();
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
    public static Optional<BlockPos> getDoubleChestPartner(Level level, BlockPos pos) {
        if (pos == null || !level.isLoaded(pos)) {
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

        List<BlockPos> origins = new ArrayList<>(2);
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
     * Resolves the ordered list of deposit chests (pos + IItemHandler) once to avoid duplicate capability lookups.
     */
    public static List<ResolvedChest> getDepositChests(ServerLevel level, EntityMaid maid, BlockPos primaryPos) {
        return getDepositChests(level, maid, primaryPos, null);
    }

    public static List<ResolvedChest> getDepositChests(ServerLevel level, EntityMaid maid, BlockPos primaryPos,
                                                       @Nullable BlockPos excludePos) {
        List<ResolvedChest> result = new ArrayList<>(4);
        Set<BlockPos> seen = new HashSet<>();
        if (primaryPos != null && level.isLoaded(primaryPos)) {
            Optional<IItemHandler> h = getItemHandler(level, primaryPos);
            if (h.isPresent()) {
                BlockPos imm = primaryPos.immutable();
                result.add(new ResolvedChest(imm, h.get()));
                seen.add(imm);
                getDoubleChestPartner(level, imm).ifPresent(p -> seen.add(p.immutable()));
            }
        }
        if (excludePos != null && !seen.contains(excludePos)) {
            BlockPos exImm = excludePos.immutable();
            seen.add(exImm);
            getDoubleChestPartner(level, exImm).ifPresent(p -> seen.add(p.immutable()));
        }

        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        boolean overflowGlobal = MaidOverdriveConfig.ENABLE_MULTI_CHEST_OVERFLOW.get();
        if (overflowGlobal && data.getOverflowChest().isPresent()) {
            BlockPos ov = data.getOverflowChest().get();
            if (!seen.contains(ov) && level.isLoaded(ov)) {
                Optional<IItemHandler> h = getItemHandler(level, ov);
                if (h.isPresent()) {
                    BlockPos imm = ov.immutable();
                    result.add(new ResolvedChest(imm, h.get()));
                    seen.add(imm);
                    getDoubleChestPartner(level, imm).ifPresent(p -> seen.add(p.immutable()));
                }
            }
        }
        if (overflowGlobal && data.isUseAdjacentOverflow() && primaryPos != null) {
            for (BlockPos adj : findAdjacentChests(level, primaryPos)) {
                if (!seen.contains(adj)) {
                    Optional<IItemHandler> h = getItemHandler(level, adj);
                    if (h.isPresent()) {
                        result.add(new ResolvedChest(adj, h.get()));
                        seen.add(adj);
                    }
                }
            }
        }
        return result;
    }

    /**
     * Resolves the ordered list of deposit chest positions for a maid.
     */
    public static List<BlockPos> getDepositChestPositions(ServerLevel level, EntityMaid maid, BlockPos primaryPos) {
        List<ResolvedChest> resolved = getDepositChests(level, maid, primaryPos);
        List<BlockPos> positions = new ArrayList<>(resolved.size());
        for (ResolvedChest rc : resolved) {
            positions.add(rc.pos());
        }
        return positions;
    }

    /**
     * Inserts an ItemStack into primaryChest, spilling into the maid's overflow chest and
     * adjacent chests when multi-chest overflow is enabled. Returns any remaining uninserted stack.
     */
    public static ItemStack insertWithOverflow(ServerLevel level, EntityMaid maid, BlockPos primaryChest, ItemStack stack) {
        return insertWithOverflow(level, maid, primaryChest, stack, null);
    }

    public static ItemStack insertWithOverflow(ServerLevel level, EntityMaid maid, BlockPos primaryChest,
                                               ItemStack stack, @Nullable BlockPos excludePos) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack remaining = stack.copy();
        for (ResolvedChest rc : getDepositChests(level, maid, primaryChest, excludePos)) {
            remaining = ItemHandlerHelper.insertItemStacked(rc.handler(), remaining, false);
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
        return canInsertAtLeastOneWithOverflow(level, maid, primaryChest, stack, null);
    }

    public static boolean canInsertAtLeastOneWithOverflow(ServerLevel level, EntityMaid maid, BlockPos primaryChest,
                                                          ItemStack stack, @Nullable BlockPos excludePos) {
        if (stack.isEmpty()) return false;
        for (ResolvedChest rc : getDepositChests(level, maid, primaryChest, excludePos)) {
            ItemStack remainder = ItemHandlerHelper.insertItemStacked(rc.handler(), stack.copy(), true);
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
        boolean[] reservedBoneMeal = {false};
        for (int i = 0; i < maidInv.getSlots(); i++) {
            if (isSlotDepositable(maidInv.getStackInSlot(i), reservedSaplings, reservedBoneMeal)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Deposits non-essential gathered items from the maid's backpack into the target chest,
     * preserving tools, weapons, armor, food, torches, and 1 reserve stack per sapling type / bonemeal.
     */
    public static int depositGatheredItems(EntityMaid maid, IItemHandler chest) {
        return depositGatheredItemsInternal(maid, chest, null);
    }

    private static int depositGatheredItemsInternal(EntityMaid maid, IItemHandler chest, @Nullable boolean[] anyRemainingOut) {
        IItemHandler maidInv = maid.getAvailableBackpackInv();
        Set<Item> reservedSaplings = new HashSet<>();
        boolean[] reservedBoneMeal = {false};
        int movedStacks = 0;
        boolean anyRemaining = false;
        for (int i = 0; i < maidInv.getSlots(); i++) {
            ItemStack stack = maidInv.getStackInSlot(i);
            if (!isSlotDepositable(stack, reservedSaplings, reservedBoneMeal)) {
                continue;
            }
            ItemStack extracted = maidInv.extractItem(i, stack.getCount(), true);
            if (extracted.isEmpty()) continue;

            ItemStack remainder = ItemHandlerHelper.insertItemStacked(chest, extracted, false);
            int inserted = extracted.getCount() - remainder.getCount();
            if (inserted > 0) {
                maidInv.extractItem(i, inserted, false);
                movedStacks++;
            }
            if (!remainder.isEmpty()) {
                anyRemaining = true;
            }
        }
        if (anyRemainingOut != null) {
            anyRemainingOut[0] = anyRemaining;
        }
        return movedStacks;
    }

    private static boolean isSlotDepositable(ItemStack stack, Set<Item> reservedSaplings, boolean[] reservedBoneMeal) {
        if (stack.isEmpty() || shouldAlwaysKeepInMaid(stack)) {
            return false;
        }
        if (stack.is(ItemTags.SAPLINGS)) {
            if (reservedSaplings.add(stack.getItem())) {
                return false;
            }
        } else if (stack.getItem() == Items.BONE_MEAL) {
            if (!reservedBoneMeal[0]) {
                reservedBoneMeal[0] = true;
                return false;
            }
        }
        return true;
    }

    /**
     * Deposits gathered items into primaryChest, automatically spilling into overflow/adjacent chests
     * if primaryChest fills up.
     */
    public static int depositGatheredItemsWithOverflow(ServerLevel level, EntityMaid maid, BlockPos primaryChest) {
        int totalMoved = 0;
        boolean[] anyRemaining = {false};
        for (ResolvedChest rc : getDepositChests(level, maid, primaryChest)) {
            anyRemaining[0] = false;
            totalMoved += depositGatheredItemsInternal(maid, rc.handler(), anyRemaining);
            if (!anyRemaining[0]) {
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
        for (ResolvedChest rc : getDepositChests(level, maid, primaryChest)) {
            ItemStack found = extractMatching(rc.handler(), predicate, maxCount);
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
        for (ResolvedChest rc : getDepositChests(level, maid, primaryChest)) {
            IItemHandler h = rc.handler();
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
