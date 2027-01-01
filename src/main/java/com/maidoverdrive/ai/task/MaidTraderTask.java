package com.maidoverdrive.ai.task;

import com.maidoverdrive.util.MaidJobLog;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.MaidStatusTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/**
 * Villager Trader AI:
 * Pulls payment items from her linked chest, walks to nearby Villagers offering any of the
 * maid's configured desired trades, executes the trade cleanly, and places the bought items
 * directly into her linked overflow/output chest or the chest touching her linked chest.
 */
public class MaidTraderTask extends Behavior<EntityMaid> {
    private Villager targetVillager = null;
    private BlockPos inputChestPos = null;
    private BlockPos outputChestPos = null;
    private int scanCooldown = 0;

    public MaidTraderTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 200);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = MaidOverdriveConfig.TRADER_SCAN_INTERVAL_TICKS.get();

        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        if (data.getLinkedChest().isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }
        List<String> desired = data.getTraderTargets();
        if (desired.isEmpty()) {
            MaidStatusTracker.clearStatus(maid);
            return false;
        }

        BlockPos inPos = data.getLinkedChest().get();
        Optional<IItemHandler> inHandlerOpt = MaidChestHelper.getItemHandler(level, inPos);
        if (inHandlerOpt.isEmpty()) {
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_CHEST);
            return false;
        }
        BlockPos outPos = data.getOverflowChest()
                .filter(p -> MaidChestHelper.getItemHandler(level, p).isPresent())
                .or(() -> MaidChestHelper.findAdjacentOutputChest(level, inPos))
                .orElse(inPos);

        IItemHandler inHandler = inHandlerOpt.get();
        Set<String> targetSet = new HashSet<>();
        for (String s : desired) {
            if (s != null && !s.isBlank()) {
                targetSet.add(s.trim().toLowerCase(Locale.ROOT));
            }
        }

        int radius = Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid));
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        AABB box = new AABB(center).inflate(radius, 6.0D, radius);
        List<Villager> villagers = level.getEntitiesOfClass(Villager.class, box,
                v -> v.isAlive() && !v.isBaby() && !v.isSleeping() && !v.isTrading());

        Villager bestVillager = null;
        double bestDist = Double.MAX_VALUE;
        boolean[] sawChestFull = new boolean[]{false};
        for (Villager v : villagers) {
            if (findExecutableOffer(level, maid, v, inHandler, outPos, targetSet, sawChestFull) != null) {
                double d = maid.distanceToSqr(v);
                if (d < bestDist) {
                    bestDist = d;
                    bestVillager = v;
                }
            }
        }

        if (bestVillager != null) {
            this.targetVillager = bestVillager;
            this.inputChestPos = inPos;
            this.outputChestPos = outPos;
            MaidStatusTracker.clearStatus(maid);
            return true;
        }
        if (sawChestFull[0]) {
            MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
        }
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetVillager != null && targetVillager.isAlive()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetVillager, 0.7f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return targetVillager != null && targetVillager.isAlive() && !targetVillager.isTrading()
                && inputChestPos != null && outputChestPos != null
                && level.isLoaded(inputChestPos) && level.isLoaded(outputChestPos);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetVillager == null || !targetVillager.isAlive() || targetVillager.isTrading()) {
            finish(maid);
            return;
        }

        if (maid.distanceToSqr(targetVillager) <= 3.5D * 3.5D) {
            performTrades(level, maid, targetVillager);
            finish(maid);
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetVillager, 0.7f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        targetVillager = null;
        inputChestPos = null;
        outputChestPos = null;
    }

    private void finish(EntityMaid maid) {
        targetVillager = null;
        inputChestPos = null;
        outputChestPos = null;
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        scanCooldown = 12;
    }

    private void performTrades(ServerLevel level, EntityMaid maid, Villager villager) {
        if (villager.isTrading()) return;
        Optional<IItemHandler> inOpt = MaidChestHelper.getItemHandler(level, inputChestPos);
        if (inOpt.isEmpty()) return;
        IItemHandler inHandler = inOpt.get();

        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        Set<String> targetSet = new HashSet<>();
        for (String s : data.getTraderTargets()) {
            if (s != null && !s.isBlank()) {
                targetSet.add(s.trim().toLowerCase(Locale.ROOT));
            }
        }

        int maxTrades = MaidOverdriveConfig.TRADER_MAX_TRADES_PER_CYCLE.get();
        int completed = 0;
        boolean[] sawChestFull = new boolean[]{false};

        for (int t = 0; t < maxTrades; t++) {
            if (villager.isTrading()) break;
            MerchantOffer offer = findExecutableOffer(level, maid, villager, inHandler, outputChestPos, targetSet, sawChestFull);
            if (offer == null) break;

            ItemStack costA = offer.getCostA();
            ItemStack costB = offer.getCostB();
            ItemStack result = offer.getResult().copy();

            if (!consumePayment(inHandler, maid, costA, costB)) {
                break;
            }

            // notifyTrade increments offer uses, grants villager XP, and handles restock/level-up
            villager.notifyTrade(offer);
            MaidJobLog.record(maid, 1);

            // Deposit bought item directly into output chest (excluding inputChestPos from overflow)
            ItemStack rem = MaidChestHelper.insertWithOverflow(level, maid, outputChestPos, result, inputChestPos);
            if (!rem.isEmpty()) {
                MaidInventoryHelper.giveToMaidOrDrop(maid, rem);
            }
            completed++;
        }

        if (completed > 0) {
            maid.swing(InteractionHand.MAIN_HAND);
            villager.playSound(SoundEvents.VILLAGER_YES, 0.8f, 1.0f);
            MaidStatusTracker.clearStatus(maid);
        } else if (sawChestFull[0]) {
            MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
        }
    }

    private MerchantOffer findExecutableOffer(ServerLevel level, EntityMaid maid, Villager villager,
                                              IItemHandler inHandler, BlockPos outPos, Set<String> targetSet,
                                              boolean[] sawChestFull) {
        for (MerchantOffer offer : villager.getOffers()) {
            if (offer.isOutOfStock()) continue;
            ItemStack result = offer.getResult();
            if (result.isEmpty()) continue;
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(result.getItem());
            if (key == null || !targetSet.contains(key.toString().toLowerCase(Locale.ROOT))) continue;
            if (!hasPayment(inHandler, offer.getCostA(), offer.getCostB())) continue;
            if (!MaidChestHelper.canInsertAtLeastOneWithOverflow(level, maid, outPos, result)) {
                sawChestFull[0] = true;
                continue;
            }
            return offer;
        }
        return null;
    }

    private static boolean matchesPaymentItem(ItemStack candidate, ItemStack required) {
        if (required.hasTag()) {
            return ItemStack.isSameItemSameTags(candidate, required);
        }
        return !candidate.hasTag() && ItemStack.isSameItem(candidate, required);
    }

    private boolean hasPayment(IItemHandler chest, ItemStack costA, ItemStack costB) {
        int needA = costA.isEmpty() ? 0 : costA.getCount();
        int needB = costB.isEmpty() ? 0 : costB.getCount();
        int slots = chest.getSlots();
        int[] avail = new int[slots];
        for (int i = 0; i < slots; i++) {
            ItemStack s = chest.getStackInSlot(i);
            avail[i] = s.isEmpty() ? 0 : chest.extractItem(i, s.getCount(), true).getCount();
        }
        if (needA > 0) {
            for (int i = 0; i < slots && needA > 0; i++) {
                if (avail[i] <= 0) continue;
                if (matchesPaymentItem(chest.getStackInSlot(i), costA)) {
                    int take = Math.min(avail[i], needA);
                    avail[i] -= take;
                    needA -= take;
                }
            }
            if (needA > 0) return false;
        }
        if (needB > 0) {
            for (int i = 0; i < slots && needB > 0; i++) {
                if (avail[i] <= 0) continue;
                if (matchesPaymentItem(chest.getStackInSlot(i), costB)) {
                    int take = Math.min(avail[i], needB);
                    avail[i] -= take;
                    needB -= take;
                }
            }
            if (needB > 0) return false;
        }
        return true;
    }

    private boolean consumePayment(IItemHandler chest, EntityMaid maid, ItemStack costA, ItemStack costB) {
        List<ItemStack> taken = new ArrayList<>();
        if (!costA.isEmpty() && !extractExact(chest, costA, taken)) {
            rollback(chest, maid, taken);
            return false;
        }
        if (!costB.isEmpty() && !extractExact(chest, costB, taken)) {
            rollback(chest, maid, taken);
            return false;
        }
        return true;
    }

    private boolean extractExact(IItemHandler chest, ItemStack required, List<ItemStack> taken) {
        int remaining = required.getCount();
        for (int i = 0; i < chest.getSlots() && remaining > 0; i++) {
            ItemStack s = chest.getStackInSlot(i);
            if (!s.isEmpty() && matchesPaymentItem(s, required)) {
                ItemStack ext = chest.extractItem(i, Math.min(remaining, s.getCount()), false);
                if (!ext.isEmpty()) {
                    taken.add(ext);
                    remaining -= ext.getCount();
                }
            }
        }
        return remaining <= 0;
    }

    private void rollback(IItemHandler chest, EntityMaid maid, List<ItemStack> taken) {
        for (ItemStack s : taken) {
            if (s.isEmpty()) continue;
            ItemStack rem = ItemHandlerHelper.insertItemStacked(chest, s, false);
            if (!rem.isEmpty()) {
                MaidInventoryHelper.giveToMaidOrDrop(maid, rem);
            }
        }
    }
}
