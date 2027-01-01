package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.block.IncineratorBlockEntity;
import com.maidoverdrive.block.TrashcanBlockEntity;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.HouseholdSavedData;
import com.maidoverdrive.ai.social.MaidSocialGossipBehavior;
import com.maidoverdrive.event.CleanerLitterEvents;
import com.maidoverdrive.task.TaskSorter;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidAiPerformanceTracker;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidPropHelper;
import com.maidoverdrive.util.MaidSpeechHelper;
import com.google.common.collect.ImmutableMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.items.ItemStackHandler;

import java.util.*;

/**
 * Cleaner AI behavior:
 * 1. Empties nearby Trashcans (chunk BE lookup) -> routes preserved/protected items to nearest Sorter input
 *    or linked chest, and queues waste in the nearest Incinerator.
 * 2. When within cosmetic LOD, periodically spawns capped Dust Piles, sweeps them up,
 *    scrubs floors (universal sit pose + bubble/splash particles), and washes laundry at cached water cauldrons.
 * Littering tantrums live in MaidTantrumBehavior; chores here step aside for them.
 */
public class MaidCleanerTask extends Behavior<EntityMaid> {
    private enum Mode {
        NONE,
        EMPTY_TRASHCAN,
        SWEEP_DUST,
        SCRUB_FLOOR,
        LAUNDRY
    }

    private Mode currentMode = Mode.NONE;
    private BlockPos targetPos = null;
    private int workTicks = 0;
    private boolean kneeling = false;
    private long trashBackoffUntil = 0;
    private int actionTicks = 0;
    private int nextScanTick = 0;
    private long lastDustSpawnTick = 0;
    private long lastCauldronSearchTick = -400;
    private BlockPos cachedCauldronPos = null;
    private final List<BlockPos> trackedDustPiles = new ArrayList<>();

    public MaidCleanerTask() {
        super(ImmutableMap.of(), 260);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (maid.isMaidInSittingPose() || maid.isSleeping()) return false;
        // Chores wait while she is busy yelling at someone or having tea
        if (CleanerLitterEvents.hasTantrum(maid.getUUID()) || MaidSocialGossipBehavior.isInActiveTeaParty(maid)) {
            return false;
        }
        long now = level.getGameTime();

        if (maid.tickCount < nextScanTick) return false;

        int radius = getHomeRadius(maid);
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();

        // Priority 1: Non-empty Trashcan via chunk BlockEntity map (zero 3D block scan)
        BlockPos trashcan = now < trashBackoffUntil ? null : findNearestNonEmptyTrashcan(level, center, radius);
        if (trashcan != null) {
            currentMode = Mode.EMPTY_TRASHCAN;
            targetPos = trashcan;
            actionTicks = 0;
            workTicks = 0;
            MaidAiPerformanceTracker.recordActiveWork(maid);
            return true;
        }

        // Cosmetic / social cleaning routines are strictly LOD-gated
        if (!MaidAiPerformanceTracker.isWithinCosmeticLod(level, maid)) {
            int delay = MaidAiPerformanceTracker.recordEmptyScanAndComputeDelay(level, maid, 40);
            nextScanTick = maid.tickCount + delay;
            return false;
        }

        // Prune removed dust piles from our bounded list
        trackedDustPiles.removeIf(p -> !level.isLoaded(p) || !level.getBlockState(p).is(MaidOverdriveMod.DUST_PILE.get()));

        // Spawn a cosmetic dust pile if under cap and interval elapsed
        int maxDust = MaidOverdriveConfig.CLEANER_MAX_DUST_PER_MAID.get();
        int dustInterval = MaidOverdriveConfig.CLEANER_DUST_SPAWN_INTERVAL.get();
        if (maxDust > 0 && trackedDustPiles.size() < maxDust && (now - lastDustSpawnTick) >= dustInterval) {
            lastDustSpawnTick = now;
            trySpawnDustPile(level, center, Math.min(radius, 12));
        }

        // Priority 2: Sweep a tracked dust pile
        if (!trackedDustPiles.isEmpty()) {
            BlockPos nearestDust = null;
            double bestDist = Double.MAX_VALUE;
            for (BlockPos p : trackedDustPiles) {
                double d = p.distSqr(maid.blockPosition());
                if (d < bestDist) {
                    bestDist = d;
                    nearestDust = p;
                }
            }
            if (nearestDust != null) {
                currentMode = Mode.SWEEP_DUST;
                targetPos = nearestDust;
                actionTicks = 0;
                MaidAiPerformanceTracker.recordActiveWork(maid);
                return true;
            }
        }

        // Priority 3: Occasional laundry at cached water cauldron
        if (level.random.nextInt(10) == 0) {
            BlockPos cauldron = getOrFindWaterCauldron(level, center, Math.min(radius, 10), now);
            if (cauldron != null) {
                currentMode = Mode.LAUNDRY;
                targetPos = cauldron;
                actionTicks = 0;
                return true;
            }
        }

        // Priority 4: Occasional floor scrubbing
        if (level.random.nextInt(12) == 0) {
            currentMode = Mode.SCRUB_FLOOR;
            targetPos = maid.blockPosition().immutable();
            actionTicks = 0;
            return true;
        }

        int delay = MaidAiPerformanceTracker.recordEmptyScanAndComputeDelay(level, maid, 30);
        nextScanTick = maid.tickCount + delay;
        return false;
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        if (currentMode == Mode.NONE) return false;
        if (CleanerLitterEvents.hasTantrum(maid.getUUID()) || maid.hurtTime > 0) return false;
        return actionTicks < 240;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        actionTicks++;
        switch (currentMode) {
            case EMPTY_TRASHCAN -> tickEmptyTrashcan(level, maid);
            case SWEEP_DUST -> tickSweepDust(level, maid);
            case SCRUB_FLOOR -> tickScrubFloor(level, maid);
            case LAUNDRY -> tickLaundry(level, maid);
            default -> currentMode = Mode.NONE;
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        // A tantrum manages its own pose and hand
        if (!CleanerLitterEvents.hasTantrum(maid.getUUID())) {
            if (kneeling) maid.setInSittingPose(false);
            MaidPropHelper.restore(maid);
        }
        kneeling = false;
        currentMode = Mode.NONE;
        targetPos = null;
        actionTicks = 0;
        workTicks = 0;
        nextScanTick = maid.tickCount + 25;
    }

    private void tickEmptyTrashcan(ServerLevel level, EntityMaid maid) {
        if (targetPos == null || !level.isLoaded(targetPos)) {
            currentMode = Mode.NONE;
            return;
        }
        if (maid.blockPosition().distSqr(targetPos) > 6.25) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetPos, 0.65f, 1);
            return;
        }
        BlockEntity be = level.getBlockEntity(targetPos);
        if (!(be instanceof TrashcanBlockEntity trashcan) || trashcan.isEmpty()) {
            currentMode = Mode.NONE;
            return;
        }

        int radius = getHomeRadius(maid);
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        IncineratorBlockEntity incinerator = findNearestIncinerator(level, center, radius);
        BlockPos preserveChest = findPreserveDestinationChest(level, maid, center, radius);

        ItemStackHandler inv = trashcan.getInventory();
        int burnedCount = 0;
        int savedCount = 0;
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (stack.isEmpty()) continue;

            boolean preserve = (incinerator != null && incinerator.isPreservedOrProtected(stack))
                    || IncineratorBlockEntity.isValuableItem(stack);

            if (preserve) {
                if (preserveChest != null) {
                    ItemStack rem = MaidChestHelper.insertWithOverflow(level, maid, preserveChest, stack.copy());
                    int moved = stack.getCount() - rem.getCount();
                    if (moved > 0) {
                        inv.extractItem(i, moved, false);
                        savedCount += moved;
                    }
                }
            } else if (incinerator != null) {
                if (incinerator.queueForIncineration(level, stack.copy())) {
                    inv.extractItem(i, stack.getCount(), false);
                    burnedCount += stack.getCount();
                }
            }
        }

        if (burnedCount > 0 || savedCount > 0) {
            maid.swing(InteractionHand.MAIN_HAND);
            level.playSound(null, targetPos, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 0.6f, 1.2f);
            if (savedCount > 0) {
                MaidSpeechHelper.sayKey(maid, "dialogue.maidoverdrive.cleaner.saved_valuable");
            }
        }
        if (burnedCount == 0 && savedCount == 0) {
            // Nowhere to put it (no incinerator, chest full): come back in a minute
            trashBackoffUntil = level.getGameTime() + 1200L;
        }
        currentMode = Mode.NONE;
    }

    private void tickSweepDust(ServerLevel level, EntityMaid maid) {
        if (targetPos == null || !level.isLoaded(targetPos)
                || !level.getBlockState(targetPos).is(MaidOverdriveMod.DUST_PILE.get())) {
            if (targetPos != null) trackedDustPiles.remove(targetPos);
            currentMode = Mode.NONE;
            return;
        }
        if (workTicks == 0 && maid.blockPosition().distSqr(targetPos) > 4.0) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetPos, 0.6f, 1);
            return;
        }
        if (workTicks++ == 0) {
            MaidPropHelper.equip(maid, MaidOverdriveMod.MAID_BROOM.get());
            maid.getNavigation().stop();
            maybeMutter(maid, "sweep", 4, 0.35f);
        }
        maid.getLookControl().setLookAt(targetPos.getX() + 0.5, targetPos.getY(), targetPos.getZ() + 0.5);
        if (workTicks % 8 == 0) {
            maid.swing(InteractionHand.MAIN_HAND);
            level.playSound(null, targetPos, SoundEvents.BRUSH_GENERIC, SoundSource.BLOCKS, 0.7f, 1.1f);
            level.sendParticles(ParticleTypes.POOF,
                    targetPos.getX() + 0.5, targetPos.getY() + 0.1, targetPos.getZ() + 0.5,
                    3, 0.25, 0.03, 0.25, 0.02);
        }
        if (workTicks < 40) return;

        level.removeBlock(targetPos, false);
        trackedDustPiles.remove(targetPos);
        HouseholdSavedData data = HouseholdSavedData.get(level);
        data.incrementTrashCleaned(1);
        if (data.getTrashCleaned() % 20 == 0) {
            data.addActivity(level.getGameTime(), maid.getName().getString(), "Swept 20 dust piles around the house.");
        }
        currentMode = Mode.NONE;
    }

    private void tickScrubFloor(ServerLevel level, EntityMaid maid) {
        if (workTicks++ == 0) {
            maid.getNavigation().stop();
            maid.setInSittingPose(true);
            kneeling = true;
            MaidPropHelper.equip(maid, MaidOverdriveMod.SCRUB_RAG.get());
            maybeMutter(maid, "scrub", 3, 0.5f);
        }
        if (workTicks % 7 == 0) {
            maid.swing(InteractionHand.MAIN_HAND);
            level.sendParticles(ParticleTypes.BUBBLE_POP,
                    maid.getX(), maid.getY() + 0.2, maid.getZ(), 5, 0.35, 0.05, 0.35, 0.02);
            level.sendParticles(ParticleTypes.SPLASH,
                    maid.getX(), maid.getY() + 0.15, maid.getZ(), 4, 0.25, 0.05, 0.25, 0.02);
            level.playSound(null, maid.blockPosition(), SoundEvents.PLAYER_SPLASH, SoundSource.NEUTRAL, 0.15f, 1.6f);
        }
        if (workTicks >= 80) currentMode = Mode.NONE;
    }

    private void tickLaundry(ServerLevel level, EntityMaid maid) {
        if (targetPos == null || !level.isLoaded(targetPos) || !level.getBlockState(targetPos).is(Blocks.WATER_CAULDRON)) {
            cachedCauldronPos = null;
            currentMode = Mode.NONE;
            return;
        }
        if (workTicks == 0 && maid.blockPosition().distSqr(targetPos) > 4.0) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetPos, 0.55f, 1);
            return;
        }
        if (workTicks++ == 0) {
            maid.getNavigation().stop();
            maid.setInSittingPose(true);
            kneeling = true;
            MaidPropHelper.equip(maid, MaidOverdriveMod.SCRUB_RAG.get());
            maybeMutter(maid, "laundry", 3, 0.6f);
        }
        maid.getLookControl().setLookAt(targetPos.getX() + 0.5, targetPos.getY() + 0.9, targetPos.getZ() + 0.5);
        if (workTicks % 9 == 0) {
            maid.swing(InteractionHand.MAIN_HAND);
            level.sendParticles(ParticleTypes.SPLASH,
                    targetPos.getX() + 0.5, targetPos.getY() + 0.95, targetPos.getZ() + 0.5, 8, 0.2, 0.1, 0.2, 0.04);
            level.sendParticles(ParticleTypes.BUBBLE_POP,
                    targetPos.getX() + 0.5, targetPos.getY() + 1.1, targetPos.getZ() + 0.5, 4, 0.25, 0.15, 0.25, 0.01);
            level.playSound(null, targetPos, SoundEvents.PLAYER_SPLASH, SoundSource.BLOCKS, 0.25f, 1.25f);
        }
        if (workTicks >= 80) currentMode = Mode.NONE;
    }

    private static void maybeMutter(EntityMaid maid, String chore, int variants, float chance) {
        if (maid.getRandom().nextFloat() < chance) {
            MaidSpeechHelper.ambient(maid, "dialogue.maidoverdrive.chore." + chore + "."
                    + maid.getRandom().nextInt(variants));
        }
    }

    private void trySpawnDustPile(ServerLevel level, BlockPos center, int radius) {
        for (int attempt = 0; attempt < 4; attempt++) {
            int dx = level.random.nextInt(radius * 2 + 1) - radius;
            int dz = level.random.nextInt(radius * 2 + 1) - radius;
            int dy = level.random.nextInt(5) - 2;
            BlockPos pos = center.offset(dx, dy, dz);
            if (!level.isLoaded(pos)) continue;
            if (level.getBlockState(pos).isAir()) {
                BlockPos below = pos.below();
                BlockState belowState = level.getBlockState(below);
                if (belowState.isFaceSturdy(level, below, Direction.UP)
                        && !belowState.is(Blocks.GRASS_BLOCK)
                        && !belowState.is(Blocks.DIRT)
                        && !belowState.is(Blocks.SAND)) {
                    level.setBlock(pos, MaidOverdriveMod.DUST_PILE.get().defaultBlockState(), 3);
                    trackedDustPiles.add(pos.immutable());
                    return;
                }
            }
        }
    }

    private BlockPos findNearestNonEmptyTrashcan(ServerLevel level, BlockPos center, int radius) {
        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof TrashcanBlockEntity tc && !tc.isEmpty()) {
                        BlockPos pos = be.getBlockPos();
                        if (Math.abs(pos.getX() - center.getX()) <= radius
                                && Math.abs(pos.getZ() - center.getZ()) <= radius
                                && Math.abs(pos.getY() - center.getY()) <= 8) {
                            double d = pos.distSqr(center);
                            if (d < bestDist) {
                                bestDist = d;
                                best = pos.immutable();
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    private IncineratorBlockEntity findNearestIncinerator(ServerLevel level, BlockPos center, int radius) {
        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;
        IncineratorBlockEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof IncineratorBlockEntity inc) {
                        BlockPos pos = be.getBlockPos();
                        if (Math.abs(pos.getX() - center.getX()) <= radius
                                && Math.abs(pos.getZ() - center.getZ()) <= radius
                                && Math.abs(pos.getY() - center.getY()) <= 8) {
                            double d = pos.distSqr(center);
                            if (d < bestDist) {
                                bestDist = d;
                                best = inc;
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    /**
     * Routes preserved/protected items to the nearest Sorter maid's linked input chest,
     * falling back to the Cleaner maid's own linked chest.
     */
    private BlockPos findPreserveDestinationChest(ServerLevel level, EntityMaid maid, BlockPos center, int radius) {
        AABB box = new AABB(center).inflate(Math.max(radius, 24));
        List<EntityMaid> sorters = level.getEntitiesOfClass(EntityMaid.class, box,
                m -> m.isAlive() && TaskSorter.UID.equals(m.getTask().getUid()));
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (EntityMaid sorter : sorters) {
            BlockFilterData data = BlockFilterHelper.getFilterData(sorter);
            if (data.getLinkedChest().isPresent()) {
                BlockPos chest = data.getLinkedChest().get();
                double d = chest.distSqr(maid.blockPosition());
                if (d < bestDist) {
                    bestDist = d;
                    best = chest;
                }
            }
        }
        if (best != null) return best;
        return MaidChestHelper.findLinkedOrNearestChest(level, maid, radius).orElse(null);
    }

    private BlockPos getOrFindWaterCauldron(ServerLevel level, BlockPos center, int radius, long now) {
        if (cachedCauldronPos != null && level.isLoaded(cachedCauldronPos)
                && level.getBlockState(cachedCauldronPos).is(Blocks.WATER_CAULDRON)) {
            return cachedCauldronPos;
        }
        if (now - lastCauldronSearchTick < 600L) return null;
        lastCauldronSearchTick = now;
        // One small bounded pass (at most 21 x 5 x 21) every 30 seconds, then cached
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (!level.hasChunk((center.getX() + dx) >> 4, (center.getZ() + dz) >> 4)) continue;
                for (int dy = -2; dy <= 2; dy++) {
                    p.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (level.getBlockState(p).is(Blocks.WATER_CAULDRON)) {
                        cachedCauldronPos = p.immutable();
                        return cachedCauldronPos;
                    }
                }
            }
        }
        return null;
    }

    private int getHomeRadius(EntityMaid maid) {
        return maid.hasRestriction() ? Math.max(8, (int) maid.getRestrictRadius()) : 16;
    }
}
