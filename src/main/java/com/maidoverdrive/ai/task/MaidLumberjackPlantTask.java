package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.TreeDetector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Allows a Lumberjack maid to continue planting saplings she carries even while
 * tree-cutting is paused due to a full inventory (or when no trees are currently targeted).
 * Prioritizes recently felled tree bases that couldn't be replanted immediately, then
 * well-spaced open soil spots within her Home Mode work radius away from player structures.
 */
public class MaidLumberjackPlantTask extends Behavior<EntityMaid> {
    private static final Map<UUID, Deque<BlockPos>> PENDING_SPOTS = new ConcurrentHashMap<>();
    private static final int MAX_PENDING_PER_MAID = 32;
    private static final int SAPLING_SPACING = 3;

    private BlockPos targetPlantPos = null;
    private int scanCooldown = 0;

    public MaidLumberjackPlantTask() {
        super(ImmutableMap.of(
                InitEntities.TARGET_POS.get(), MemoryStatus.VALUE_ABSENT,
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 120);
    }

    /**
     * Records a felled tree-base spot that couldn't be replanted right away so the maid
     * can return and plant it once she has a sapling.
     */
    public static void rememberReplantSpot(EntityMaid maid, BlockPos pos) {
        if (PENDING_SPOTS.size() > 64) {
            PENDING_SPOTS.clear();
        }
        Deque<BlockPos> queue = PENDING_SPOTS.computeIfAbsent(maid.getUUID(), id -> new ArrayDeque<>());
        BlockPos immutable = pos.immutable();
        if (!queue.contains(immutable)) {
            while (queue.size() >= MAX_PENDING_PER_MAID) {
                queue.pollFirst();
            }
            queue.addLast(immutable);
        }
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        if (!BlockFilterHelper.getProfile(maid).isAutoReplant()) {
            return false;
        }
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        IItemHandler inv = maid.getAvailableInv(true);
        int saplingSlot = TreeDetector.findAnySaplingSlot(inv);
        if (saplingSlot < 0) {
            scanCooldown = 20;
            return false;
        }
        ItemStack stack = inv.getStackInSlot(saplingSlot);
        if (!(stack.getItem() instanceof BlockItem blockItem)) {
            scanCooldown = 20;
            return false;
        }
        BlockState saplingState = blockItem.getBlock().defaultBlockState();
        BlockPos found = findPlantSpot(level, maid, saplingState);
        if (found == null) {
            scanCooldown = 25;
            return false;
        }
        this.targetPlantPos = found;
        return true;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetPlantPos != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetPlantPos, 0.65f, 1);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return targetPlantPos != null
                && BlockFilterHelper.getProfile(maid).isAutoReplant()
                && !maid.getBrain().hasMemoryValue(InitEntities.TARGET_POS.get())
                && TreeDetector.findAnySaplingSlot(maid.getAvailableInv(true)) >= 0;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetPlantPos == null) return;

        if (targetPlantPos.closerToCenterThan(maid.position(), 3.5D)) {
            boolean planted = tryPlantAnySapling(level, maid, targetPlantPos);
            if (!planted && level.getBlockState(targetPlantPos).isAir()) {
                MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetPlantPos, gameTime);
            }
            targetPlantPos = null;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            scanCooldown = planted ? 4 : 15;
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetPlantPos, 0.65f, 1);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetPlantPos != null) {
            MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetPlantPos, gameTime);
            targetPlantPos = null;
        }
    }

    private boolean tryPlantAnySapling(ServerLevel level, EntityMaid maid, BlockPos plantPos) {
        if (!level.getBlockState(plantPos).isAir()) {
            return false;
        }
        IItemHandler inv = maid.getAvailableInv(true);
        int slot = TreeDetector.findAnySaplingSlot(inv);
        if (slot < 0) {
            return false;
        }
        ItemStack peek = inv.getStackInSlot(slot);
        if (!(peek.getItem() instanceof BlockItem blockItem)) {
            return false;
        }
        BlockState saplingState = blockItem.getBlock().defaultBlockState();
        if (!saplingState.canSurvive(level, plantPos)) {
            return false;
        }
        ItemStack extracted = inv.extractItem(slot, 1, false);
        if (extracted.isEmpty()) {
            return false;
        }
        if (level.setBlock(plantPos, saplingState, Block.UPDATE_ALL)) {
            level.playSound(null, plantPos, saplingState.getSoundType().getPlaceSound(),
                    SoundSource.BLOCKS, 0.8f, 1.0f);
            maid.swing(InteractionHand.MAIN_HAND);
            return true;
        } else {
            inv.insertItem(slot, extracted, false);
            return false;
        }
    }

    private BlockPos findPlantSpot(ServerLevel level, EntityMaid maid, BlockState saplingState) {
        long gameTime = level.getGameTime();

        // 1. Prioritize remembered tree-base spots that couldn't be replanted earlier
        Deque<BlockPos> pending = PENDING_SPOTS.get(maid.getUUID());
        if (pending != null && !pending.isEmpty()) {
            while (!pending.isEmpty()) {
                BlockPos spot = pending.pollFirst();
                if (spot == null) continue;
                if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, spot, gameTime)) continue;
                if (!BlockFilterHelper.isWithinWorkArea(maid, spot) || !isWithinOwnerFollowRange(maid, spot)) continue;
                if (isValidPendingSpot(level, spot, saplingState)) {
                    return spot;
                }
            }
        }

        // 2. Otherwise scan nearby open soil with clean spacing away from existing trees & structures
        BlockPos origin = maid.blockPosition();
        int horizRange = Math.min(16, Math.max(4, BlockFilterHelper.getEffectiveWorkRadius(maid)));
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (int r = 1; r <= horizRange; r++) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (Math.abs(x) != r && Math.abs(z) != r) continue;
                    for (int dy = 0; dy <= 3; dy = dy > 0 ? -dy : 1 - dy) {
                        cursor.setWithOffset(origin, x, dy, z);
                        if (!BlockFilterHelper.isWithinWorkArea(maid, cursor) || !isWithinOwnerFollowRange(maid, cursor)) {
                            continue;
                        }
                        if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, cursor, gameTime)) {
                            continue;
                        }
                        if (isValidOpenPlantSpot(level, cursor, saplingState)) {
                            return cursor.immutable();
                        }
                    }
                }
            }
        }
        return null;
    }

    private boolean isValidPendingSpot(ServerLevel level, BlockPos pos, BlockState saplingState) {
        if (!level.getBlockState(pos).isAir()) return false;
        if (BlockFilterHelper.isLogLikeBlock(level.getBlockState(pos.above()))) return false;
        if (!TreeDetector.isValidTreeGround(level, pos.below(), level.getBlockState(pos.below()))) return false;
        return saplingState.canSurvive(level, pos);
    }

    private boolean isValidOpenPlantSpot(ServerLevel level, BlockPos pos, BlockState saplingState) {
        if (!level.getBlockState(pos).isAir()) return false;
        BlockState below = level.getBlockState(pos.below());
        if (!TreeDetector.isValidTreeGround(level, pos.below(), below)) return false;
        if (!saplingState.canSurvive(level, pos)) return false;

        // Require at least 4 blocks of open vertical headroom so saplings aren't planted indoors
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int y = 1; y <= 4; y++) {
            probe.set(pos.getX(), pos.getY() + y, pos.getZ());
            if (!level.getBlockState(probe).getCollisionShape(level, probe).isEmpty()) {
                return false;
            }
        }

        // Keep clean spacing from other saplings, trees, and player structures
        for (int dx = -SAPLING_SPACING; dx <= SAPLING_SPACING; dx++) {
            for (int dz = -SAPLING_SPACING; dz <= SAPLING_SPACING; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    probe.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    BlockState s = level.getBlockState(probe);
                    if (s.isAir()) continue;
                    if (s.is(BlockTags.SAPLINGS) || BlockFilterHelper.isLogLikeBlock(s)) {
                        return false;
                    }
                    if (Math.abs(dx) <= 2 && Math.abs(dz) <= 2 && TreeDetector.isPlayerStructureBlock(s)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private boolean isWithinOwnerFollowRange(EntityMaid maid, BlockPos pos) {
        if (maid.isHomeModeEnable()) {
            return true;
        }
        LivingEntity owner = maid.getOwner();
        return owner == null || pos.closerToCenterThan(owner.position(), 8.0D);
    }
}
