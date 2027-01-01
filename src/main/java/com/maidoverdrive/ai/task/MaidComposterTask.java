package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

/**
 * Feeds surplus compostable items (seeds, leaves, excess crops) from the maid's
 * linked chest or inventory into nearby Composters and harvests Bone Meal directly into the
 * linked chest (with overflow) or maid inventory without spawning ground entities.
 */
public class MaidComposterTask extends Behavior<EntityMaid> {
    private static final int MAX_COMPOSTER_SCAN_RADIUS = 24;
    private static final long FULL_SCAN_INTERVAL_TICKS = 200L;

    private final List<BlockPos> cachedComposters = new ArrayList<>();
    private long lastFullScanTick = Long.MIN_VALUE;
    private BlockPos lastScanCenter = null;
    private int lastScanRadius = -1;
    private int emptyScanStreak = 0;

    private BlockPos targetComposter = null;
    private BlockPos cachedChest = null;
    private int scanCooldown = 0;
    private int unreachableTicks = 0;

    public MaidComposterTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 120);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = 14;

        int radius = Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid));
        int scanRadius = Math.min(MAX_COMPOSTER_SCAN_RADIUS, radius);
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        BlockPos maidPos = maid.blockPosition();
        long gameTime = level.getGameTime();
        Optional<BlockPos> chestPosOpt = MaidChestHelper.findLinkedOrNearestChest(level, maid, radius);
        boolean hasOrganic = hasCompostableItem(level, maid, chestPosOpt);

        boolean needFullScan = lastScanCenter == null
                || !lastScanCenter.equals(center)
                || lastScanRadius != scanRadius
                || (gameTime - lastFullScanTick) >= FULL_SCAN_INTERVAL_TICKS;

        if (needFullScan) {
            cachedComposters.clear();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            for (int dy = -3; dy <= 3; dy++) {
                int y = center.getY() + dy;
                for (int dx = -scanRadius; dx <= scanRadius; dx++) {
                    int x = center.getX() + dx;
                    for (int dz = -scanRadius; dz <= scanRadius; dz++) {
                        int z = center.getZ() + dz;
                        cursor.set(x, y, z);
                        if (!level.isLoaded(cursor)) continue;
                        if (level.getBlockState(cursor).getBlock() instanceof ComposterBlock) {
                            cachedComposters.add(cursor.immutable());
                        }
                    }
                }
            }
            lastFullScanTick = gameTime;
            lastScanCenter = center.immutable();
            lastScanRadius = scanRadius;
        }

        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        Iterator<BlockPos> it = cachedComposters.iterator();
        while (it.hasNext()) {
            BlockPos pos = it.next();
            if (!level.isLoaded(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof ComposterBlock)) {
                it.remove();
                continue;
            }
            if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, pos, gameTime)) continue;
            int fill = state.getValue(ComposterBlock.LEVEL);
            if (fill == 8 || (fill < 7 && hasOrganic)) {
                double d = pos.distSqr(maidPos);
                if (d < bestDist) {
                    bestDist = d;
                    best = pos;
                }
            }
        }
        if (best != null) {
            emptyScanStreak = 0;
            targetComposter = best;
            cachedChest = chestPosOpt.orElse(null);
            unreachableTicks = 0;
            return true;
        }
        emptyScanStreak = Math.min(emptyScanStreak + 1, 10);
        scanCooldown = emptyScanStreak >= 3 ? 60 : 30;
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        unreachableTicks = 0;
        if (targetComposter != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetComposter, 0.65f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return targetComposter != null && level.isLoaded(targetComposter);
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetComposter == null || !level.isLoaded(targetComposter)) return;
        if (targetComposter.closerToCenterThan(maid.position(), 3.2)) {
            BlockState state = level.getBlockState(targetComposter);
            if (state.getBlock() instanceof ComposterBlock) {
                int fill = state.getValue(ComposterBlock.LEVEL);

                if (fill == 8) {
                    level.setBlock(targetComposter, state.setValue(ComposterBlock.LEVEL, 0), Block.UPDATE_ALL);
                    ItemStack boneMeal = new ItemStack(Items.BONE_MEAL);
                    ItemStack rem = boneMeal;
                    if (cachedChest != null) {
                        rem = MaidChestHelper.insertWithOverflow(level, maid, cachedChest, rem);
                    }
                    if (!rem.isEmpty()) {
                        rem = MaidInventoryHelper.giveToMaid(maid, rem);
                    }
                    if (!rem.isEmpty()) {
                        Block.popResource(level, targetComposter.above(), rem);
                    }
                    maid.swing(InteractionHand.MAIN_HAND);
                    maid.playSound(SoundEvents.COMPOSTER_EMPTY, 0.8f, 1.0f);
                } else if (fill < 7) {
                    boolean fedAny = false;
                    while (fill < 7) {
                        ItemStack organic = takeCompostable(level, maid, cachedChest);
                        if (organic.isEmpty()) break;
                        fedAny = true;
                        float chance = ComposterBlock.COMPOSTABLES.getFloat(organic.getItem());
                        // Vanilla composter guarantees level 0 -> 1 on the first compostable item
                        if (fill == 0 || level.random.nextFloat() < chance) {
                            fill = Math.min(7, fill + 1);
                            state = state.setValue(ComposterBlock.LEVEL, fill);
                            level.setBlock(targetComposter, state, Block.UPDATE_ALL);
                            if (fill == 7) {
                                level.scheduleTick(targetComposter, state.getBlock(), 20);
                            }
                        }
                    }
                    if (fedAny) {
                        maid.swing(InteractionHand.MAIN_HAND);
                        maid.playSound(SoundEvents.COMPOSTER_FILL, 0.6f, 1.0f);
                    } else {
                        MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetComposter, gameTime);
                    }
                }
            }
            targetComposter = null;
            cachedChest = null;
            unreachableTicks = 0;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        } else if (maid.getNavigation().isDone()) {
            unreachableTicks += 20;
            if (unreachableTicks >= 40) {
                MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetComposter, gameTime);
                targetComposter = null;
                cachedChest = null;
                unreachableTicks = 0;
                maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            } else {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, targetComposter, 0.65f, 2);
            }
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        targetComposter = null;
        cachedChest = null;
        unreachableTicks = 0;
    }

    private boolean hasCompostableItem(ServerLevel level, EntityMaid maid, Optional<BlockPos> chestPosOpt) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (!s.isEmpty() && isSafeCompostable(s)) return true;
        }
        return chestPosOpt.map(p -> MaidChestHelper.containsMatchingWithOverflow(level, maid, p, MaidComposterTask::isSafeCompostable))
                .orElse(false);
    }

    private ItemStack takeCompostable(ServerLevel level, EntityMaid maid, BlockPos chestPos) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        ItemStack fromMaid = MaidChestHelper.extractMatching(inv, MaidComposterTask::isSafeCompostable, 1);
        if (!fromMaid.isEmpty()) return fromMaid;
        if (chestPos != null) {
            return MaidChestHelper.extractMatchingWithOverflow(level, maid, chestPos, MaidComposterTask::isSafeCompostable, 1);
        }
        return ItemStack.EMPTY;
    }

    public static boolean isSafeCompostable(ItemStack stack) {
        return !MaidInventoryHelper.isPrecious(stack)
                && ComposterBlock.COMPOSTABLES.containsKey(stack.getItem())
                && !stack.is(ItemTags.SAPLINGS)
                && !stack.is(Items.GOLDEN_APPLE)
                && !stack.is(Items.GOLDEN_CARROT)
                && !stack.is(Items.ENCHANTED_GOLDEN_APPLE)
                && !stack.is(Items.BREAD)
                && !stack.is(Items.CAKE)
                && !stack.is(Items.PUMPKIN_PIE)
                && !stack.is(Items.COOKIE);
    }
}
