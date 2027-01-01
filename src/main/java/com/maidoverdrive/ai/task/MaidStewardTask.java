package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.block.NoticeBoardBlockEntity;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.HouseholdSavedData;
import com.maidoverdrive.event.StewardRepairManager;
import com.maidoverdrive.task.TaskChef;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidAiPerformanceTracker;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidSpeechHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.*;
import java.util.function.Predicate;

/**
 * Steward AI behavior:
 * 1. Zero-scan Notice Board supply delivery (tools, torches, food, ammo, saplings) to maids in need.
 * 2. Explosion-damage structural repair using StewardRepairManager's bounded queue.
 * 3. Chef-aware furnace fueling (skips furnaces tended by a TaskChef maid, optionally topping up
 *    fuel into the Chef's linked chest instead of fighting over the furnace).
 */
public class MaidStewardTask extends Behavior<EntityMaid> {
    private enum Mode {
        NONE,
        DELIVER_SUPPLY,
        REPAIR_BLOCK,
        FUEL_FURNACE
    }

    private Mode currentMode = Mode.NONE;
    private int actionTicks = 0;
    private int nextScanTick = 0;

    // Supply delivery state
    private UUID targetMaidId = null;
    private NoticeBoardBlockEntity.NeedType targetNeed = null;
    private BlockPos noticeBoardPos = null;
    private ItemStack carriedSupply = ItemStack.EMPTY;

    // Repair state
    private StewardRepairManager.RepairEntry targetRepair = null;

    // Furnace fuel state
    private BlockPos targetFurnacePos = null;
    private BlockPos chefFuelChestPos = null;

    public MaidStewardTask() {
        super(ImmutableMap.of(), 180);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (maid.isMaidInSittingPose() || maid.isSleeping()) return false;
        if (maid.tickCount < nextScanTick) return false;

        int radius = getHomeRadius(maid);
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        Optional<BlockPos> supplyChestOpt = MaidChestHelper.findLinkedOrNearestChest(level, maid, radius);

        // Priority 1: Zero-scan Notice Board supply needs
        if (supplyChestOpt.isPresent()) {
            BlockPos supplyChest = supplyChestOpt.get();
            NoticeBoardBlockEntity board = findNearestNoticeBoard(level, center, radius);
            if (board != null) {
                Map<UUID, NoticeBoardBlockEntity.SupplyNeed> needs = board.getActiveNeeds(level.getGameTime());
                for (NoticeBoardBlockEntity.SupplyNeed need : needs.values()) {
                    if (need.maidId().equals(maid.getUUID())) continue;
                    if (need.type() == NoticeBoardBlockEntity.NeedType.INVENTORY_FULL) continue; // handled by Relay
                    Entity ent = level.getEntity(need.maidId());
                    if (!(ent instanceof EntityMaid needy) || !needy.isAlive()) continue;

                    Predicate<ItemStack> pred = predicateForNeed(need.type());
                    int count = countForNeed(need.type());
                    if (pred != null && MaidChestHelper.containsMatchingWithOverflow(level, maid, supplyChest, pred)) {
                        ItemStack extracted = MaidChestHelper.extractMatchingWithOverflow(level, maid, supplyChest, pred, count);
                        if (!extracted.isEmpty()) {
                            currentMode = Mode.DELIVER_SUPPLY;
                            targetMaidId = need.maidId();
                            targetNeed = need.type();
                            noticeBoardPos = board.getBlockPos().immutable();
                            carriedSupply = extracted;
                            actionTicks = 0;
                            MaidAiPerformanceTracker.recordActiveWork(maid);
                            return true;
                        }
                    }
                }
            }
        }

        // Priority 2: Explosion-damaged block repair from bounded queue
        Optional<StewardRepairManager.RepairEntry> repairOpt = StewardRepairManager.findNextRepair(level, center, radius);
        if (repairOpt.isPresent()) {
            StewardRepairManager.RepairEntry entry = repairOpt.get();
            Item neededItem = entry.state().getBlock().asItem();
            if (neededItem != Items.AIR && hasItemInMaidOrChest(level, maid, supplyChestOpt.orElse(null), neededItem)) {
                currentMode = Mode.REPAIR_BLOCK;
                targetRepair = entry;
                actionTicks = 0;
                MaidAiPerformanceTracker.recordActiveWork(maid);
                return true;
            }
        }

        // Priority 3: Chef-aware furnace fueling via chunk BE map
        if (supplyChestOpt.isPresent()) {
            BlockPos supplyChest = supplyChestOpt.get();
            Predicate<ItemStack> fuelPred = s -> ForgeHooks.getBurnTime(s, null) >= 200;
            if (MaidChestHelper.containsMatchingWithOverflow(level, maid, supplyChest, fuelPred)) {
                BlockPos furnace = findFuelNeedyFurnace(level, maid, center, radius);
                if (furnace != null) {
                    currentMode = Mode.FUEL_FURNACE;
                    targetFurnacePos = furnace;
                    chefFuelChestPos = findOwningChefChest(level, furnace);
                    actionTicks = 0;
                    MaidAiPerformanceTracker.recordActiveWork(maid);
                    return true;
                }
            }
        }

        int delay = MaidAiPerformanceTracker.recordEmptyScanAndComputeDelay(level, maid, 30);
        nextScanTick = maid.tickCount + delay;
        return false;
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return currentMode != Mode.NONE && actionTicks < 160;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        actionTicks++;
        switch (currentMode) {
            case DELIVER_SUPPLY -> tickDeliverSupply(level, maid);
            case REPAIR_BLOCK -> tickRepairBlock(level, maid);
            case FUEL_FURNACE -> tickFuelFurnace(level, maid);
            default -> currentMode = Mode.NONE;
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        // Return any undelivered supply to maid's backpack so nothing is ever lost
        if (!carriedSupply.isEmpty()) {
            ItemStack rem = ItemHandlerHelper.insertItemStacked(maid.getAvailableBackpackInv(), carriedSupply, false);
            if (!rem.isEmpty()) {
                maid.spawnAtLocation(rem);
            }
            carriedSupply = ItemStack.EMPTY;
        }
        currentMode = Mode.NONE;
        targetMaidId = null;
        targetNeed = null;
        noticeBoardPos = null;
        targetRepair = null;
        targetFurnacePos = null;
        chefFuelChestPos = null;
        actionTicks = 0;
        nextScanTick = maid.tickCount + 25;
    }

    private void tickDeliverSupply(ServerLevel level, EntityMaid maid) {
        if (targetMaidId == null || carriedSupply.isEmpty()) {
            currentMode = Mode.NONE;
            return;
        }
        Entity ent = level.getEntity(targetMaidId);
        if (!(ent instanceof EntityMaid needy) || !needy.isAlive()) {
            currentMode = Mode.NONE;
            return;
        }
        if (maid.distanceToSqr(needy) > 6.25) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, needy, 0.7f, 1);
            return;
        }

        ItemStack rem = ItemHandlerHelper.insertItemStacked(needy.getAvailableBackpackInv(), carriedSupply, false);
        int delivered = carriedSupply.getCount() - rem.getCount();
        carriedSupply = rem;
        if (delivered > 0) {
            maid.swing(InteractionHand.MAIN_HAND);
            level.playSound(null, needy.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.6f, 1.15f);
            MaidSpeechHelper.sayKey(maid, "dialogue.maidoverdrive.steward.resupplied", needy.getName().getString());
            if (noticeBoardPos != null && level.isLoaded(noticeBoardPos)
                    && level.getBlockEntity(noticeBoardPos) instanceof NoticeBoardBlockEntity board) {
                board.clearNeed(targetMaidId);
            }
            HouseholdSavedData.get(level).addActivity(level.getGameTime(), maid.getName().getString(),
                    "Resupplied " + needy.getName().getString() + " (" + targetNeed.name().toLowerCase() + ").");
        }
        currentMode = Mode.NONE;
    }

    private void tickRepairBlock(ServerLevel level, EntityMaid maid) {
        if (targetRepair == null || !level.isLoaded(targetRepair.pos())) {
            currentMode = Mode.NONE;
            return;
        }
        BlockPos pos = targetRepair.pos();
        if (maid.blockPosition().distSqr(pos) > 9.0) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, pos, 0.7f, 2);
            return;
        }

        if (!level.getBlockState(pos).canBeReplaced()) {
            StewardRepairManager.markRepaired(level, pos);
            currentMode = Mode.NONE;
            return;
        }

        Item neededItem = targetRepair.state().getBlock().asItem();
        BlockPos supplyChest = MaidChestHelper.findLinkedOrNearestChest(level, maid, getHomeRadius(maid)).orElse(null);
        if (!consumeOneItem(level, maid, supplyChest, neededItem)) {
            currentMode = Mode.NONE;
            return;
        }

        level.setBlock(pos, targetRepair.state(), 3);
        StewardRepairManager.markRepaired(level, pos);
        maid.swing(InteractionHand.MAIN_HAND);
        level.playSound(null, pos, targetRepair.state().getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8f, 1.0f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                4, 0.25, 0.25, 0.25, 0.02);

        HouseholdSavedData data = HouseholdSavedData.get(level);
        data.incrementBlocksRepaired(1);
        if (data.getBlocksRepaired() % 10 == 0) {
            data.addActivity(level.getGameTime(), maid.getName().getString(),
                    "Repaired " + data.getBlocksRepaired() + " explosion-damaged blocks.");
        }
        currentMode = Mode.NONE;
    }

    private void tickFuelFurnace(ServerLevel level, EntityMaid maid) {
        BlockPos dest = chefFuelChestPos != null ? chefFuelChestPos : targetFurnacePos;
        if (dest == null || !level.isLoaded(dest)) {
            currentMode = Mode.NONE;
            return;
        }
        if (maid.blockPosition().distSqr(dest) > 6.25) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, dest, 0.65f, 1);
            return;
        }

        Optional<BlockPos> supplyChestOpt = MaidChestHelper.findLinkedOrNearestChest(level, maid, getHomeRadius(maid));
        if (supplyChestOpt.isEmpty()) {
            currentMode = Mode.NONE;
            return;
        }
        Predicate<ItemStack> fuelPred = s -> ForgeHooks.getBurnTime(s, null) >= 200;
        ItemStack fuel = MaidChestHelper.extractMatchingWithOverflow(level, maid, supplyChestOpt.get(), fuelPred, 8);
        if (fuel.isEmpty()) {
            currentMode = Mode.NONE;
            return;
        }

        if (chefFuelChestPos != null) {
            // Chef-aware coordination: deliver fuel to Chef's linked chest instead of contending for the furnace
            ItemStack rem = MaidChestHelper.insertWithOverflow(level, maid, chefFuelChestPos, fuel);
            if (!rem.isEmpty()) {
                MaidChestHelper.insertWithOverflow(level, maid, supplyChestOpt.get(), rem);
            } else {
                maid.swing(InteractionHand.MAIN_HAND);
                MaidSpeechHelper.sayKey(maid, "dialogue.maidoverdrive.steward.fueled_chef");
            }
        } else if (level.getBlockEntity(targetFurnacePos) instanceof AbstractFurnaceBlockEntity furnace) {
            ItemStack currentFuel = furnace.getItem(1);
            if (currentFuel.isEmpty()) {
                furnace.setItem(1, fuel);
                furnace.setChanged();
                maid.swing(InteractionHand.MAIN_HAND);
                level.playSound(null, targetFurnacePos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.4f, 1.2f);
            } else if (ItemStack.isSameItemSameTags(currentFuel, fuel) && currentFuel.getCount() < currentFuel.getMaxStackSize()) {
                int add = Math.min(fuel.getCount(), currentFuel.getMaxStackSize() - currentFuel.getCount());
                currentFuel.grow(add);
                fuel.shrink(add);
                furnace.setChanged();
                if (!fuel.isEmpty()) {
                    MaidChestHelper.insertWithOverflow(level, maid, supplyChestOpt.get(), fuel);
                }
                maid.swing(InteractionHand.MAIN_HAND);
            } else {
                MaidChestHelper.insertWithOverflow(level, maid, supplyChestOpt.get(), fuel);
            }
        }
        currentMode = Mode.NONE;
    }

    private NoticeBoardBlockEntity findNearestNoticeBoard(ServerLevel level, BlockPos center, int radius) {
        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;
        NoticeBoardBlockEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof NoticeBoardBlockEntity board) {
                        double d = be.getBlockPos().distSqr(center);
                        if (d <= (double) radius * radius && d < bestDist) {
                            bestDist = d;
                            best = board;
                        }
                    }
                }
            }
        }
        return best;
    }

    private BlockPos findFuelNeedyFurnace(ServerLevel level, EntityMaid maid, BlockPos center, int radius) {
        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof AbstractFurnaceBlockEntity furnace) {
                        BlockPos pos = be.getBlockPos();
                        if (Math.abs(pos.getX() - center.getX()) > radius
                                || Math.abs(pos.getZ() - center.getZ()) > radius
                                || Math.abs(pos.getY() - center.getY()) > 8) {
                            continue;
                        }
                        ItemStack input = furnace.getItem(0);
                        ItemStack fuel = furnace.getItem(1);
                        if (!input.isEmpty() && (fuel.isEmpty() || fuel.getCount() < 4)) {
                            return pos.immutable();
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * Checks if a TaskChef maid's Home area owns/tends this furnace.
     * If so, returns the Chef's linked chest so the Steward fuels the Chef's supply instead of fighting over the furnace.
     */
    private BlockPos findOwningChefChest(ServerLevel level, BlockPos furnacePos) {
        AABB box = new AABB(furnacePos).inflate(20.0);
        List<EntityMaid> chefs = level.getEntitiesOfClass(EntityMaid.class, box,
                m -> m.isAlive() && TaskChef.UID.equals(m.getTask().getUid()));
        for (EntityMaid chef : chefs) {
            BlockPos c = chef.hasRestriction() ? chef.getRestrictCenter() : chef.blockPosition();
            double r = chef.hasRestriction() ? Math.max(8.0, chef.getRestrictRadius()) : 16.0;
            if (c.distSqr(furnacePos) <= r * r) {
                BlockFilterData data = BlockFilterHelper.getFilterData(chef);
                if (data.getLinkedChest().isPresent()) {
                    return data.getLinkedChest().get();
                }
            }
        }
        return null;
    }

    private boolean hasItemInMaidOrChest(ServerLevel level, EntityMaid maid, BlockPos chestPos, Item item) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        for (int i = 0; i < inv.getSlots(); i++) {
            if (inv.getStackInSlot(i).is(item)) return true;
        }
        if (chestPos != null) {
            return MaidChestHelper.containsMatchingWithOverflow(level, maid, chestPos, s -> s.is(item));
        }
        return false;
    }

    private boolean consumeOneItem(ServerLevel level, EntityMaid maid, BlockPos chestPos, Item item) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        for (int i = 0; i < inv.getSlots(); i++) {
            if (inv.getStackInSlot(i).is(item)) {
                ItemStack ex = inv.extractItem(i, 1, false);
                if (!ex.isEmpty()) return true;
            }
        }
        if (chestPos != null) {
            ItemStack ex = MaidChestHelper.extractMatchingWithOverflow(level, maid, chestPos, s -> s.is(item), 1);
            return !ex.isEmpty();
        }
        return false;
    }

    private Predicate<ItemStack> predicateForNeed(NoticeBoardBlockEntity.NeedType type) {
        return switch (type) {
            case LOW_TOOL -> s -> s.getItem() instanceof DiggerItem && (!s.isDamageableItem() || (s.getMaxDamage() - s.getDamageValue()) > 10);
            case NEEDS_TORCHES -> s -> s.is(Items.TORCH);
            case NEEDS_FOOD -> s -> s.getItem().isEdible();
            case NEEDS_AMMO -> s -> s.getItem() instanceof ArrowItem;
            case NEEDS_SAPLINGS -> s -> s.is(ItemTags.SAPLINGS);
            default -> null;
        };
    }

    private int countForNeed(NoticeBoardBlockEntity.NeedType type) {
        return switch (type) {
            case LOW_TOOL -> 1;
            case NEEDS_TORCHES -> 16;
            case NEEDS_FOOD -> 8;
            case NEEDS_AMMO -> 16;
            case NEEDS_SAPLINGS -> 8;
            default -> 1;
        };
    }

    private int getHomeRadius(EntityMaid maid) {
        return maid.hasRestriction() ? Math.max(10, (int) maid.getRestrictRadius()) : 16;
    }
}
