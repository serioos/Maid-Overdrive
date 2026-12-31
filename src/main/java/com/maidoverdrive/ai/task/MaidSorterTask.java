package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.SorterOutputEntry;
import com.maidoverdrive.data.ChestFilterSavedData;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.task.TaskSorter;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidStatusTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/**
 * Sorting / Logistics Porter AI:
 * Pulls items from her linked Input Chest and automatically sorts them into:
 * 1. Any storage container within her work radius configured with a Binding Wand Left-Click item filter.
 * 2. Any manually linked Output Chests with explicit item/mod/tag rules or auto-match contents.
 */
public class MaidSorterTask extends Behavior<EntityMaid> {
    private enum Phase {
        FETCH_INPUT, DELIVER_OUTPUT
    }

    private record ParsedFilter(
            Set<String> modIds,
            Set<String> itemIds,
            List<TagKey<Item>> tags
    ) {
        static final ParsedFilter EMPTY = new ParsedFilter(Set.of(), Set.of(), List.of());

        static ParsedFilter parse(String filterStr) {
            if (filterStr == null || filterStr.isBlank()) return EMPTY;
            Set<String> mods = new HashSet<>();
            Set<String> items = new HashSet<>();
            List<TagKey<Item>> tags = new ArrayList<>();
            for (String raw : filterStr.split(",")) {
                String token = raw.trim().toLowerCase(Locale.ROOT);
                if (token.isEmpty()) continue;
                if (token.startsWith("@") && token.length() > 1) {
                    mods.add(token.substring(1));
                } else if (token.startsWith("#")) {
                    ResourceLocation tagLoc = ResourceLocation.tryParse(token.substring(1));
                    if (tagLoc != null) {
                        tags.add(TagKey.create(Registries.ITEM, tagLoc));
                    }
                } else {
                    items.add(token.contains(":") ? token : "minecraft:" + token);
                }
            }
            return new ParsedFilter(mods, items, tags);
        }

        boolean isEmpty() {
            return modIds.isEmpty() && itemIds.isEmpty() && tags.isEmpty();
        }

        boolean matches(ItemStack stack) {
            if (stack.isEmpty() || isEmpty()) return false;
            ResourceLocation itemKey = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (itemKey != null) {
                if (modIds.contains(itemKey.getNamespace().toLowerCase(Locale.ROOT))) return true;
                if (itemIds.contains(itemKey.toString().toLowerCase(Locale.ROOT))) return true;
            }
            for (TagKey<Item> tag : tags) {
                if (stack.is(tag)) return true;
            }
            return false;
        }
    }

    private record ResolvedOutput(
            BlockPos pos,
            ParsedFilter explicitFilter,
            Set<String> chestFilterItems,
            List<ItemStack> existingSamples
    ) {}

    private Phase phase = null;
    private BlockPos inputChestPos = null;
    private BlockPos outputChestPos = null;
    private final List<ItemStack> carrying = new ArrayList<>();
    private int scanCooldown = 0;

    public MaidSorterTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 240);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = MaidOverdriveConfig.SORTER_SCAN_INTERVAL_TICKS.get();

        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        if (data.getLinkedChest().isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }

        BlockPos inPos = data.getLinkedChest().get();
        Optional<IItemHandler> inHandlerOpt = MaidChestHelper.getItemHandler(level, inPos);
        if (inHandlerOpt.isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }

        // Cycle prevention: exclude chests that are another nearby Sorter maid's primary input chest
        Set<BlockPos> otherSorterInputs = new HashSet<>();
        int workRadius = BlockFilterHelper.getEffectiveWorkRadius(maid, data);
        AABB peerBox = new AABB(inPos).inflate(Math.max(16, workRadius), 12.0D, Math.max(16, workRadius));
        for (EntityMaid peer : level.getEntitiesOfClass(EntityMaid.class, peerBox,
                m -> m != maid && m.isAlive() && m.getTask() instanceof TaskSorter)) {
            BlockFilterHelper.getFilterData(peer).getLinkedChest().ifPresent(p -> {
                if (level.isLoaded(p)) {
                    otherSorterInputs.add(ChestFilterSavedData.canonicalPos(level, p));
                }
            });
        }

        List<ResolvedOutput> explicitOutputs = new ArrayList<>();
        List<ResolvedOutput> autoMatchOutputs = new ArrayList<>();
        Map<BlockPos, Integer> explicitIndexByCanonical = new HashMap<>();
        Set<BlockPos> seenRadiusCanonical = new HashSet<>();

        // 1. Automatically discover wand-filtered chests within the maid's work radius
        ChestFilterSavedData chestFilters = ChestFilterSavedData.get(level);
        if (chestFilters.hasAnyFilters()) {
            BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : inPos;
            int radiusSq = workRadius * workRadius;
            int verticalRange = Math.max(8, MaidOverdriveConfig.SEARCH_VERTICAL_RANGE.get());

            // Lazily prune explosion/piston-destroyed containers from SavedData
            for (BlockPos filteredPos : chestFilters.getAllFilteredPositions()) {
                if (level.isLoaded(filteredPos)) {
                    chestFilters.pruneIfInvalid(level, filteredPos);
                }
            }

            int minChunkX = (center.getX() - workRadius) >> 4;
            int maxChunkX = (center.getX() + workRadius) >> 4;
            int minChunkZ = (center.getZ() - workRadius) >> 4;
            int maxChunkZ = (center.getZ() + workRadius) >> 4;

            List<ResolvedOutput> radiusOutputs = new ArrayList<>();
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    for (BlockEntity be : chunk.getBlockEntities().values()) {
                        BlockPos pos = be.getBlockPos();
                        int dx = pos.getX() - center.getX();
                        int dz = pos.getZ() - center.getZ();
                        if ((dx * dx + dz * dz) > radiusSq
                                || Math.abs(pos.getY() - center.getY()) > verticalRange) {
                            continue;
                        }
                        if (!MaidChestHelper.isStorageContainer(be)) continue;
                        BlockPos canonical = ChestFilterSavedData.canonicalPos(level, pos);
                        if (isSameChestOrDoublePartner(level, inPos, canonical)
                                || otherSorterInputs.contains(canonical)) {
                            continue;
                        }
                        if (!seenRadiusCanonical.add(canonical)) {
                            continue;
                        }
                        List<String> filterList = chestFilters.getFilter(level, canonical);
                        if (filterList.isEmpty()) {
                            continue;
                        }
                        if (MaidChestHelper.getItemHandler(level, canonical).isEmpty()) {
                            continue;
                        }
                        radiusOutputs.add(new ResolvedOutput(canonical, ParsedFilter.EMPTY, new HashSet<>(filterList), List.of()));
                    }
                }
            }
            radiusOutputs.sort(Comparator.comparingDouble(o -> o.pos().distSqr(inPos)));
            for (ResolvedOutput ro : radiusOutputs) {
                explicitIndexByCanonical.put(ro.pos(), explicitOutputs.size());
                explicitOutputs.add(ro);
            }
        }

        // 2. Also support manually linked Sorter output chests (explicit rules or auto-match)
        List<SorterOutputEntry> outputs = data.getSorterOutputs();
        for (SorterOutputEntry entry : outputs) {
            if (isSameChestOrDoublePartner(level, inPos, entry.pos())) {
                continue;
            }
            BlockPos canonical = ChestFilterSavedData.canonicalPos(level, entry.pos());
            if (otherSorterInputs.contains(canonical)) {
                continue;
            }
            Optional<IItemHandler> handlerOpt = MaidChestHelper.getItemHandler(level, entry.pos());
            if (handlerOpt.isEmpty()) {
                continue;
            }
            if (!entry.filter().isBlank()) {
                ParsedFilter parsed = ParsedFilter.parse(entry.filter());
                Integer existingIdx = explicitIndexByCanonical.get(canonical);
                if (existingIdx != null) {
                    ResolvedOutput prev = explicitOutputs.get(existingIdx);
                    explicitOutputs.set(existingIdx, new ResolvedOutput(prev.pos(), parsed, prev.chestFilterItems(), prev.existingSamples()));
                } else {
                    explicitIndexByCanonical.put(canonical, explicitOutputs.size());
                    explicitOutputs.add(new ResolvedOutput(entry.pos(), parsed, Set.of(), List.of()));
                }
            } else {
                if (seenRadiusCanonical.contains(canonical)) {
                    continue;
                }
                IItemHandler h = handlerOpt.get();
                List<ItemStack> samples = new ArrayList<>();
                for (int s = 0; s < h.getSlots(); s++) {
                    ItemStack existing = h.getStackInSlot(s);
                    if (!existing.isEmpty()) {
                        samples.add(existing);
                    }
                }
                if (!samples.isEmpty()) {
                    autoMatchOutputs.add(new ResolvedOutput(entry.pos(), ParsedFilter.EMPTY, Set.of(), samples));
                }
            }
        }

        if (explicitOutputs.isEmpty() && autoMatchOutputs.isEmpty()) {
            MaidStatusTracker.clearStatus(maid);
            return false;
        }

        // Find the first output chest that matches at least one item currently in inputChest and has room
        IItemHandler inHandler = inHandlerOpt.get();
        for (int i = 0; i < inHandler.getSlots(); i++) {
            ItemStack stack = inHandler.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            ResolvedOutput matched = findMatchingOutputChest(level, stack, explicitOutputs, autoMatchOutputs);
            if (matched != null) {
                this.inputChestPos = inPos;
                this.outputChestPos = matched.pos();
                this.phase = Phase.FETCH_INPUT;
                this.carrying.clear();
                MaidStatusTracker.clearStatus(maid);
                return true;
            }
        }
        MaidStatusTracker.clearStatus(maid);
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (inputChestPos != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, inputChestPos, 0.7f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return phase != null && inputChestPos != null && outputChestPos != null
                && level.isLoaded(inputChestPos) && level.isLoaded(outputChestPos);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (phase == Phase.FETCH_INPUT) {
            if (inputChestPos.closerToCenterThan(maid.position(), 3.2D)) {
                pullMatchingStacks(level, maid);
                if (carrying.isEmpty()) {
                    finish(maid);
                } else {
                    phase = Phase.DELIVER_OUTPUT;
                    maid.swing(InteractionHand.MAIN_HAND);
                    maid.playSound(SoundEvents.CHEST_OPEN, 0.4f, 1.1f);
                    BehaviorUtils.setWalkAndLookTargetMemories(maid, outputChestPos, 0.7f, 2);
                }
            } else if (maid.getNavigation().isDone()) {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, inputChestPos, 0.7f, 2);
            }
        } else if (phase == Phase.DELIVER_OUTPUT) {
            if (outputChestPos.closerToCenterThan(maid.position(), 3.2D)) {
                deliverCarriedStacks(level, maid);
                finish(maid);
            } else if (maid.getNavigation().isDone()) {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, outputChestPos, 0.7f, 2);
            }
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        // Never lose carried items if interrupted mid-trip: return them to input chest or maid inventory
        returnRemainingToInput(level, maid);
        phase = null;
        inputChestPos = null;
        outputChestPos = null;
        carrying.clear();
    }

    private void finish(EntityMaid maid) {
        phase = null;
        inputChestPos = null;
        outputChestPos = null;
        carrying.clear();
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        scanCooldown = 6;
    }

    private void pullMatchingStacks(ServerLevel level, EntityMaid maid) {
        Optional<IItemHandler> inOpt = MaidChestHelper.getItemHandler(level, inputChestPos);
        Optional<IItemHandler> outOpt = MaidChestHelper.getItemHandler(level, outputChestPos);
        if (inOpt.isEmpty() || outOpt.isEmpty()) return;
        if (isSameChestOrDoublePartner(level, inputChestPos, outputChestPos)) return;

        IItemHandler inHandler = inOpt.get();
        IItemHandler outHandler = outOpt.get();

        // Refresh live filter state for outputChestPos (wand chest filter and/or manual SorterOutputEntry)
        List<String> liveChestFilter = ChestFilterSavedData.get(level).getFilter(level, outputChestPos);
        Set<String> chestFilterSet = liveChestFilter.isEmpty() ? Set.of() : new HashSet<>(liveChestFilter);

        SorterOutputEntry manualEntry = null;
        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        for (SorterOutputEntry e : data.getSorterOutputs()) {
            if (isSameChestOrDoublePartner(level, e.pos(), outputChestPos)) {
                manualEntry = e;
                break;
            }
        }

        if (chestFilterSet.isEmpty() && manualEntry == null) {
            return;
        }

        ParsedFilter parsedManual = (manualEntry != null && !manualEntry.filter().isBlank())
                ? ParsedFilter.parse(manualEntry.filter())
                : ParsedFilter.EMPTY;

        int outSlots = outHandler.getSlots();
        ItemStack[] simulatedOut = new ItemStack[outSlots];
        int[] slotLimits = new int[outSlots];
        for (int s = 0; s < outSlots; s++) {
            simulatedOut[s] = outHandler.getStackInSlot(s).copy();
            slotLimits[s] = outHandler.getSlotLimit(s);
        }

        int maxStacks = MaidOverdriveConfig.SORTER_STACKS_PER_TRIP.get();
        for (int i = 0; i < inHandler.getSlots() && carrying.size() < maxStacks; i++) {
            ItemStack stack = inHandler.getStackInSlot(i);
            if (stack.isEmpty()) continue;

            boolean matches = false;
            if (!chestFilterSet.isEmpty() && matchesChestFilter(stack, chestFilterSet)) {
                matches = true;
            }
            if (!matches && manualEntry != null) {
                if (!parsedManual.isEmpty()) {
                    matches = parsedManual.matches(stack);
                } else {
                    matches = matchesExistingChestContents(level, stack, manualEntry.pos());
                }
            }
            if (!matches) continue;

            int canFit = simulateFitInSnapshot(outHandler, simulatedOut, slotLimits, stack, false);
            if (canFit <= 0) continue;

            ItemStack extracted = inHandler.extractItem(i, Math.min(stack.getCount(), canFit), false);
            if (!extracted.isEmpty()) {
                simulateFitInSnapshot(outHandler, simulatedOut, slotLimits, extracted, true);
                carrying.add(extracted);
            }
        }
    }

    private static int simulateFitInSnapshot(IItemHandler realOut, ItemStack[] snapshot, int[] slotLimits,
                                             ItemStack stack, boolean commit) {
        int remaining = stack.getCount();
        int maxStackSize = stack.getMaxStackSize();

        // Pass 1: stack onto existing matching slots
        for (int s = 0; s < snapshot.length && remaining > 0; s++) {
            ItemStack cur = snapshot[s];
            if (cur.isEmpty() || !ItemStack.isSameItemSameTags(cur, stack)) continue;
            if (!realOut.isItemValid(s, stack)) continue;
            int limit = Math.min(slotLimits[s], maxStackSize);
            int space = limit - cur.getCount();
            if (space <= 0) continue;
            int take = Math.min(remaining, space);
            if (commit) {
                cur.grow(take);
            }
            remaining -= take;
        }

        // Pass 2: fill empty slots
        for (int s = 0; s < snapshot.length && remaining > 0; s++) {
            if (!snapshot[s].isEmpty()) continue;
            if (!realOut.isItemValid(s, stack)) continue;
            int limit = Math.min(slotLimits[s], maxStackSize);
            if (limit <= 0) continue;
            int take = Math.min(remaining, limit);
            if (commit) {
                snapshot[s] = stack.copyWithCount(take);
            }
            remaining -= take;
        }
        return stack.getCount() - remaining;
    }

    private void deliverCarriedStacks(ServerLevel level, EntityMaid maid) {
        Optional<IItemHandler> outOpt = MaidChestHelper.getItemHandler(level, outputChestPos);
        if (outOpt.isEmpty()) {
            returnRemainingToInput(level, maid);
            return;
        }
        IItemHandler outHandler = outOpt.get();
        boolean deliveredAny = false;
        Iterator<ItemStack> it = carrying.iterator();
        while (it.hasNext()) {
            ItemStack stack = it.next();
            if (stack.isEmpty()) {
                it.remove();
                continue;
            }
            ItemStack rem = ItemHandlerHelper.insertItemStacked(outHandler, stack.copy(), false);
            if (rem.getCount() < stack.getCount()) {
                deliveredAny = true;
            }
            if (rem.isEmpty()) {
                it.remove();
            } else {
                // Replace with remainder so returnRemainingToInput puts it back cleanly
                stack.setCount(rem.getCount());
            }
        }
        if (deliveredAny) {
            maid.swing(InteractionHand.MAIN_HAND);
            maid.playSound(SoundEvents.CHEST_CLOSE, 0.5f, 1.1f);
        }
        if (!carrying.isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
            returnRemainingToInput(level, maid);
        }
    }

    private void returnRemainingToInput(ServerLevel level, EntityMaid maid) {
        if (carrying.isEmpty()) return;
        Optional<IItemHandler> inOpt = inputChestPos != null
                ? MaidChestHelper.getItemHandler(level, inputChestPos)
                : Optional.empty();
        for (ItemStack stack : carrying) {
            if (stack.isEmpty()) continue;
            ItemStack rem = stack.copy();
            if (inOpt.isPresent()) {
                rem = ItemHandlerHelper.insertItemStacked(inOpt.get(), rem, false);
            }
            if (!rem.isEmpty()) {
                rem = ItemHandlerHelper.insertItemStacked(maid.getAvailableBackpackInv(), rem, false);
            }
            if (!rem.isEmpty()) {
                maid.spawnAtLocation(rem);
            }
        }
        carrying.clear();
    }

    private static boolean isSameChestOrDoublePartner(ServerLevel level, BlockPos a, BlockPos b) {
        if (a.equals(b)) return true;
        if (!level.isLoaded(a)) return false;
        BlockState state = level.getBlockState(a);
        if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)) {
            ChestType type = state.getValue(ChestBlock.TYPE);
            if (type != ChestType.SINGLE) {
                BlockPos partner = a.relative(ChestBlock.getConnectedDirection(state));
                return partner.equals(b);
            }
        }
        return false;
    }

    private ResolvedOutput findMatchingOutputChest(ServerLevel level, ItemStack stack,
                                                   List<ResolvedOutput> explicitOutputs,
                                                   List<ResolvedOutput> autoMatchOutputs) {
        // Pass 1: Wand-configured chest filters in radius & explicit manual filter rules take priority
        for (ResolvedOutput out : explicitOutputs) {
            boolean matches = (!out.chestFilterItems().isEmpty() && matchesChestFilter(stack, out.chestFilterItems()))
                    || (!out.explicitFilter().isEmpty() && out.explicitFilter().matches(stack));
            if (matches) {
                Optional<IItemHandler> outHandler = MaidChestHelper.getItemHandler(level, out.pos());
                if (outHandler.isPresent() && MaidChestHelper.canInsertAtLeastOne(outHandler.get(), stack)) {
                    return out;
                }
            }
        }
        // Pass 2: Manually-linked Auto-Match chests (empty filter) matching items already inside that chest
        for (ResolvedOutput out : autoMatchOutputs) {
            for (ItemStack sample : out.existingSamples()) {
                if (ItemStack.isSameItemSameTags(sample, stack)) {
                    Optional<IItemHandler> outHandler = MaidChestHelper.getItemHandler(level, out.pos());
                    if (outHandler.isPresent() && MaidChestHelper.canInsertAtLeastOne(outHandler.get(), stack)) {
                        return out;
                    }
                    break;
                }
            }
        }
        return null;
    }

    public static boolean matchesChestFilter(ItemStack stack, Set<String> allowedIds) {
        if (stack.isEmpty() || allowedIds == null || allowedIds.isEmpty()) {
            return false;
        }
        ResourceLocation itemKey = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return itemKey != null && allowedIds.contains(itemKey.toString().toLowerCase(Locale.ROOT));
    }

    public static boolean matchesOutputEntry(ServerLevel level, ItemStack stack, SorterOutputEntry entry) {
        if (!entry.filter().isBlank()) {
            return matchesExplicitFilter(stack, entry.filter());
        }
        return matchesExistingChestContents(level, stack, entry.pos());
    }

    public static boolean matchesExplicitFilter(ItemStack stack, String filterStr) {
        if (stack.isEmpty() || filterStr == null || filterStr.isBlank()) {
            return false;
        }
        ResourceLocation itemKey = ForgeRegistries.ITEMS.getKey(stack.getItem());
        String[] tokens = filterStr.split(",");
        for (String raw : tokens) {
            String token = raw.trim().toLowerCase(Locale.ROOT);
            if (token.isEmpty()) continue;
            if (token.startsWith("@")) {
                String modId = token.substring(1);
                if (itemKey != null && itemKey.getNamespace().equalsIgnoreCase(modId)) {
                    return true;
                }
            } else if (token.startsWith("#")) {
                ResourceLocation tagLoc = ResourceLocation.tryParse(token.substring(1));
                if (tagLoc != null && stack.is(TagKey.create(Registries.ITEM, tagLoc))) {
                    return true;
                }
            } else {
                String normalized = token.contains(":") ? token : "minecraft:" + token;
                if (itemKey != null && itemKey.toString().equalsIgnoreCase(normalized)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesExistingChestContents(ServerLevel level, ItemStack stack, BlockPos chestPos) {
        Optional<IItemHandler> handlerOpt = MaidChestHelper.getItemHandler(level, chestPos);
        if (handlerOpt.isEmpty()) return false;
        IItemHandler h = handlerOpt.get();
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack existing = h.getStackInSlot(i);
            if (!existing.isEmpty() && ItemStack.isSameItemSameTags(existing, stack)) {
                return true;
            }
        }
        return false;
    }
}
