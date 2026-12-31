package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.SorterOutputEntry;
import com.maidoverdrive.data.MaidStatus;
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
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/**
 * Sorting / Logistics Porter AI:
 * Pulls items from a linked Input Chest and distributes them to multiple linked Output Chests,
 * matching either explicit item/mod/tag filter rules ("minecraft:diamond", "@create", "#forge:ores")
 * or automatically matching items already present inside each output chest.
 */
public class MaidSorterTask extends Behavior<EntityMaid> {
    private enum Phase {
        FETCH_INPUT, DELIVER_OUTPUT
    }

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
        List<SorterOutputEntry> outputs = data.getSorterOutputs();
        if (outputs.isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }

        BlockPos inPos = data.getLinkedChest().get();
        Optional<IItemHandler> inHandlerOpt = MaidChestHelper.getItemHandler(level, inPos);
        if (inHandlerOpt.isEmpty()) {
            return false;
        }

        // Find the first output chest that matches at least one item currently in inputChest and has room
        IItemHandler inHandler = inHandlerOpt.get();
        for (int i = 0; i < inHandler.getSlots(); i++) {
            ItemStack stack = inHandler.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            BlockPos matchedOutput = findMatchingOutputChest(level, maid, stack, outputs);
            if (matchedOutput != null) {
                this.inputChestPos = inPos;
                this.outputChestPos = matchedOutput;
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
        return phase != null && inputChestPos != null && outputChestPos != null;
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
        if (inOpt.isEmpty()) return;
        IItemHandler inHandler = inOpt.get();

        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        SorterOutputEntry targetEntry = null;
        for (SorterOutputEntry e : data.getSorterOutputs()) {
            if (e.pos().equals(outputChestPos)) {
                targetEntry = e;
                break;
            }
        }
        if (targetEntry == null) return;

        int maxStacks = MaidOverdriveConfig.SORTER_STACKS_PER_TRIP.get();
        for (int i = 0; i < inHandler.getSlots() && carrying.size() < maxStacks; i++) {
            ItemStack stack = inHandler.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            if (!matchesOutputEntry(level, stack, targetEntry)) continue;
            if (!MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, outputChestPos, stack)) continue;
            ItemStack extracted = inHandler.extractItem(i, stack.getCount(), false);
            if (!extracted.isEmpty()) {
                carrying.add(extracted);
            }
        }
    }

    private void deliverCarriedStacks(ServerLevel level, EntityMaid maid) {
        boolean deliveredAny = false;
        Iterator<ItemStack> it = carrying.iterator();
        while (it.hasNext()) {
            ItemStack stack = it.next();
            if (stack.isEmpty()) {
                it.remove();
                continue;
            }
            ItemStack rem = MaidChestHelper.insertWithOverflow(level, maid, outputChestPos, stack);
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

    private BlockPos findMatchingOutputChest(ServerLevel level, EntityMaid maid, ItemStack stack,
                                             List<SorterOutputEntry> outputs) {
        // Pass 1: Explicit filter rules (item / @mod / #tag) take priority
        for (SorterOutputEntry entry : outputs) {
            if (entry.filter().isBlank()) continue;
            if (matchesExplicitFilter(stack, entry.filter())
                    && MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, entry.pos(), stack)) {
                return entry.pos();
            }
        }
        // Pass 2: Auto-Match chests (empty filter) matching items already inside that chest
        for (SorterOutputEntry entry : outputs) {
            if (!entry.filter().isBlank()) continue;
            if (matchesExistingChestContents(level, stack, entry.pos())
                    && MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, entry.pos(), stack)) {
                return entry.pos();
            }
        }
        return null;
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
            if (!existing.isEmpty() && existing.is(stack.getItem())) {
                return true;
            }
        }
        return false;
    }
}
