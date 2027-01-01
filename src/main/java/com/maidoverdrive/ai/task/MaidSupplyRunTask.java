package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.task.TaskLighter;
import com.maidoverdrive.task.TaskStripMiner;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChatter;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.MaidJobLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** A Crafter carries torches to a Lighter or Strip-Miner of the same owner who has run out. */
public class MaidSupplyRunTask extends Behavior<EntityMaid> {
    private static final double RANGE = 48.0D;
    private static final int LOAD = 32;
    /** Which crafter is serving which maid, so two never make the same delivery. */
    private static final Map<EntityMaid, UUID> CLAIMS = new WeakHashMap<>();
    private static final Map<EntityMaid, Long> RUNNING = new WeakHashMap<>();

    private EntityMaid customer;
    private BlockPos pickup;
    private long nextLook;

    public MaidSupplyRunTask() {
        super(ImmutableMap.of(MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED), 600);
    }

    /** True while a delivery is under way, so crafting waits. */
    static boolean isRunning(EntityMaid maid) {
        Long seen = RUNNING.get(maid);
        return seen != null && maid.level().getGameTime() - seen <= 2L;
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (level.getGameTime() < nextLook
                || maid.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)) {
            return false;
        }
        nextLook = level.getGameTime() + 60L;
        BlockPos chest = BlockFilterHelper.getFilterData(maid).getLinkedChest().orElse(null);
        pickup = null;
        if (!MaidLighterTask.hasTorchesInInventory(maid)) {
            if (chest == null || !level.isLoaded(chest) || !MaidChestHelper.containsMatchingWithOverflow(
                    level, maid, chest, MaidLighterTask::isTorchItem)) {
                return false;
            }
            pickup = chest;
        }
        customer = level.getEntitiesOfClass(EntityMaid.class, maid.getBoundingBox().inflate(RANGE),
                        other -> needsTorches(level, maid, other))
                .stream().findFirst().orElse(null);
        return customer != null;
    }

    private static boolean needsTorches(ServerLevel level, EntityMaid courier, EntityMaid other) {
        if (other == courier || !other.isAlive() || other.getOwnerUUID() == null
                || !other.getOwnerUUID().equals(courier.getOwnerUUID())
                || MaidLighterTask.hasTorchesInInventory(other)
                || !MaidChestHelper.hasEmptySlot(other)) {
            return false;
        }
        UUID claimedBy = CLAIMS.get(other);
        if (claimedBy != null && !claimedBy.equals(courier.getUUID())) {
            return false;
        }
        // Strip-Miners only use what they carry
        if (TaskStripMiner.UID.equals(other.getTask().getUid())) {
            return true;
        }
        if (!TaskLighter.UID.equals(other.getTask().getUid())) {
            return false;
        }
        // A Lighter fetches her own while her chest has any
        BlockPos theirs = BlockFilterHelper.getFilterData(other).getLinkedChest().orElse(null);
        return theirs == null || !level.isLoaded(theirs) || !MaidChestHelper.containsMatchingWithOverflow(
                level, other, theirs, MaidLighterTask::isTorchItem);
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return customer != null && customer.isAlive() && customer.level() == level;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        CLAIMS.put(customer, maid.getUUID());
        RUNNING.put(maid, gameTime);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        RUNNING.put(maid, gameTime);
        if (pickup != null) {
            if (!pickup.closerToCenterThan(maid.position(), 3.4D)) {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, pickup, 0.65f, 2);
                return;
            }
            ItemStack load = MaidChestHelper.extractMatchingWithOverflow(
                    level, maid, pickup, MaidLighterTask::isTorchItem, LOAD);
            if (!load.isEmpty()) {
                MaidInventoryHelper.giveToMaidOrDrop(maid, load);
            }
            pickup = null;
            if (!MaidLighterTask.hasTorchesInInventory(maid)) {
                customer = null;
            }
            return;
        }
        if (maid.distanceToSqr(customer) > 6.25D) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, customer, 0.7f, 2);
            return;
        }
        deliver(level, maid, customer);
        customer = null;
    }

    private static void deliver(ServerLevel level, EntityMaid maid, EntityMaid customer) {
        IItemHandler inventory = maid.getAvailableInv(true);
        int given = 0;
        for (int slot = 0; slot < inventory.getSlots() && given < LOAD; slot++) {
            if (!MaidLighterTask.isTorchItem(inventory.getStackInSlot(slot))) {
                continue;
            }
            ItemStack taken = inventory.extractItem(slot, LOAD - given, false);
            int count = taken.getCount();
            ItemStack rest = MaidInventoryHelper.giveToMaid(customer, taken);
            given += count - rest.getCount();
            if (!rest.isEmpty()) {
                MaidInventoryHelper.giveToMaidOrDrop(maid, rest);
                break;
            }
        }
        if (given > 0) {
            maid.swing(InteractionHand.MAIN_HAND);
            level.sendParticles(ParticleTypes.HEART, customer.getX(), customer.getY() + 1.8D, customer.getZ(),
                    4, 0.3D, 0.2D, 0.3D, 0.0D);
            MaidChatter.say(maid, "delivery");
            MaidChatter.say(customer, "thanks");
            MaidJobLog.record(maid, 1);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        CLAIMS.values().removeIf(maid.getUUID()::equals);
        RUNNING.remove(maid);
        customer = null;
        pickup = null;
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }
}
