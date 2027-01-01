package com.maidoverdrive.ai.core;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.task.*;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidSpeechHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.List;
import java.util.UUID;

/**
 * Maid-to-Maid Relay Handoff behavior:
 * When ENABLE_MAID_RELAY_HANDOFFS is enabled, Steward maids (or any maid with relayEnabled)
 * intercept nearly-full gathering maids (Miner, Strip-Miner, Lumberjack, Shoveler),
 * take their depositable loot in a brief handoff, and haul it directly to the nearest
 * Sorter input chest (or linked chest) so gatherers keep working uninterrupted.
 */
public class MaidRelayBehavior extends Behavior<EntityMaid> {
    private enum Phase {
        NONE,
        APPROACH_GATHERER,
        HAUL_TO_CHEST
    }

    private Phase phase = Phase.NONE;
    private UUID gathererId = null;
    private BlockPos depositChestPos = null;
    private int ticks = 0;
    private int nextCheckTick = 0;

    public MaidRelayBehavior() {
        super(ImmutableMap.of(), 180);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (!MaidOverdriveConfig.ENABLE_MAID_RELAY_HANDOFFS.get()) return false;
        if (maid.isMaidInSittingPose() || maid.isSleeping()) return false;
        if (maid.tickCount < nextCheckTick) return false;
        nextCheckTick = maid.tickCount + 40;

        boolean isRelayRole = TaskSteward.UID.equals(maid.getTask().getUid())
                || MaidSocialData.get(maid).isRelayEnabled();
        if (!isRelayRole) return false;

        // Relay maid needs free space to carry loot
        if (MaidChestHelper.getInventoryFullness(maid) >= 0.75) return false;

        UUID owner = maid.getOwnerUUID();
        if (owner == null) return false;

        AABB box = maid.getBoundingBox().inflate(24.0);
        List<EntityMaid> gatherers = level.getEntitiesOfClass(EntityMaid.class, box,
                m -> m != maid
                        && m.isAlive()
                        && owner.equals(m.getOwnerUUID())
                        && isGatheringTask(m.getTask().getUid())
                        && MaidChestHelper.getInventoryFullness(m) >= 0.70
                        && MaidChestHelper.hasDepositableItems(m));

        if (gatherers.isEmpty()) return false;

        BlockPos destChest = findSorterOrLinkedChest(level, maid);
        if (destChest == null) return false;

        gathererId = gatherers.get(0).getUUID();
        depositChestPos = destChest;
        phase = Phase.APPROACH_GATHERER;
        ticks = 0;
        return true;
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return phase != Phase.NONE && ticks < 160;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        ticks++;
        if (phase == Phase.APPROACH_GATHERER) {
            Entity ent = gathererId != null ? level.getEntity(gathererId) : null;
            if (!(ent instanceof EntityMaid gatherer) || !gatherer.isAlive()) {
                phase = Phase.NONE;
                return;
            }
            if (maid.distanceToSqr(gatherer) > 6.25) {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, gatherer, 0.75f, 1);
                return;
            }

            // Perform handoff from gatherer to relay maid
            int moved = transferDepositable(gatherer, maid);
            if (moved > 0) {
                maid.swing(InteractionHand.MAIN_HAND);
                gatherer.swing(InteractionHand.MAIN_HAND);
                level.playSound(null, maid.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.6f, 1.2f);
                MaidSpeechHelper.sayKey(maid, "dialogue.maidoverdrive.relay.handoff", gatherer.getName().getString());
                phase = Phase.HAUL_TO_CHEST;
            } else {
                phase = Phase.NONE;
            }
        } else if (phase == Phase.HAUL_TO_CHEST) {
            if (depositChestPos == null || !level.isLoaded(depositChestPos)) {
                phase = Phase.NONE;
                return;
            }
            if (maid.blockPosition().distSqr(depositChestPos) > 6.25) {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, depositChestPos, 0.75f, 1);
                return;
            }
            int deposited = MaidChestHelper.depositGatheredItemsWithOverflow(level, maid, depositChestPos);
            if (deposited > 0) {
                maid.swing(InteractionHand.MAIN_HAND);
                level.playSound(null, depositChestPos, SoundEvents.CHEST_CLOSE, SoundSource.BLOCKS, 0.5f, 1.1f);
            }
            phase = Phase.NONE;
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        phase = Phase.NONE;
        gathererId = null;
        depositChestPos = null;
        ticks = 0;
    }

    private int transferDepositable(EntityMaid from, EntityMaid to) {
        IItemHandler dest = to.getAvailableBackpackInv();
        return MaidChestHelper.depositGatheredItems(from, dest);
    }

    private BlockPos findSorterOrLinkedChest(ServerLevel level, EntityMaid maid) {
        AABB box = maid.getBoundingBox().inflate(32.0);
        List<EntityMaid> sorters = level.getEntitiesOfClass(EntityMaid.class, box,
                m -> m.isAlive() && TaskSorter.UID.equals(m.getTask().getUid()));
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (EntityMaid sorter : sorters) {
            BlockFilterData data = BlockFilterHelper.getFilterData(sorter);
            if (data.getLinkedChest().isPresent()) {
                BlockPos c = data.getLinkedChest().get();
                double d = c.distSqr(maid.blockPosition());
                if (d < bestDist) {
                    bestDist = d;
                    best = c;
                }
            }
        }
        if (best != null) return best;
        return MaidChestHelper.findLinkedOrNearestChest(level, maid, 24).orElse(null);
    }

    private static boolean isGatheringTask(ResourceLocation uid) {
        return TaskMiner.UID.equals(uid)
                || TaskStripMiner.UID.equals(uid)
                || TaskLumberjack.UID.equals(uid)
                || TaskShoveler.UID.equals(uid);
    }
}
