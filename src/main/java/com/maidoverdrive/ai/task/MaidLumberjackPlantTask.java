package com.maidoverdrive.ai.task;

import com.maidoverdrive.util.MaidPermissions;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.TreeDetector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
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

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Allows a Lumberjack maid to continue planting saplings she carries even while
 * tree-cutting is paused due to a full inventory (or when no trees are currently targeted),
 * and automatically restocks saplings from her linked chest when she runs out.
 */
public class MaidLumberjackPlantTask extends Behavior<EntityMaid> {
    private static final Map<UUID, Deque<BlockPos>> PENDING_SPOTS = new ConcurrentHashMap<>();
    private static final int MAX_PENDING_PER_MAID = 32;
    private static final int MAX_TRACKED_MAIDS = 256;
    private static final int SAPLING_SPACING = 3;

    private BlockPos targetPlantPos = null;
    private boolean restockingSaplings = false;
    private int scanCooldown = 0;

    public MaidLumberjackPlantTask() {
        super(ImmutableMap.of(
                InitEntities.TARGET_POS.get(), MemoryStatus.VALUE_ABSENT,
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 140);
    }

    public static void rememberReplantSpot(EntityMaid maid, BlockPos pos) {
        if (PENDING_SPOTS.size() >= MAX_TRACKED_MAIDS && !PENDING_SPOTS.containsKey(maid.getUUID())) {
            Iterator<UUID> it = PENDING_SPOTS.keySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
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

    public static void removeMaidPendingSpots(UUID maidId) {
        PENDING_SPOTS.remove(maidId);
    }

    public static void clearAllPendingSpots() {
        PENDING_SPOTS.clear();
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
            // Pull saplings from linked/nearby chest if restocking is enabled and backpack has room
            if (MaidOverdriveConfig.ENABLE_LUMBERJACK_SAPLING_RESTOCK.get() && MaidChestHelper.hasEmptySlot(maid)) {
                int radius = Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid));
                Optional<BlockPos> chestOpt = MaidChestHelper.findLinkedOrNearestChest(level, maid, radius);
                if (chestOpt.isPresent()
                        && MaidChestHelper.containsMatchingWithOverflow(level, maid, chestOpt.get(),
                                TreeDetector::isSaplingStack)) {
                    this.targetPlantPos = chestOpt.get();
                    this.restockingSaplings = true;
                    return true;
                }
            }
            scanCooldown = 25;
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
        this.restockingSaplings = false;
        return true;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetPlantPos != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetPlantPos, 0.65f, restockingSaplings ? 2 : 1);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetPlantPos == null
                || !level.isLoaded(targetPlantPos)
                || !BlockFilterHelper.getProfile(maid).isAutoReplant()
                || maid.getBrain().hasMemoryValue(InitEntities.TARGET_POS.get())) {
            return false;
        }
        if (restockingSaplings) {
            return TreeDetector.findAnySaplingSlot(maid.getAvailableInv(true)) < 0;
        }
        return level.getBlockState(targetPlantPos).isAir()
                && TreeDetector.findAnySaplingSlot(maid.getAvailableInv(true)) >= 0;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetPlantPos == null || !level.isLoaded(targetPlantPos)) return;

        if (targetPlantPos.closerToCenterThan(maid.getEyePosition(), 3.8D)) {
            if (restockingSaplings) {
                ItemStack pulled = MaidChestHelper.extractMatchingWithOverflow(
                        level, maid, targetPlantPos, TreeDetector::isSaplingStack, 16);
                if (!pulled.isEmpty()) {
                    ItemStack rem = MaidInventoryHelper.giveToMaid(maid, pulled);
                    if (!rem.isEmpty()) {
                        rem = MaidChestHelper.insertWithOverflow(level, maid, targetPlantPos, rem);
                    }
                    if (!rem.isEmpty()) {
                        MaidInventoryHelper.giveToMaidOrDrop(maid, rem);
                    }
                    maid.swing(InteractionHand.MAIN_HAND);
                    maid.playSound(SoundEvents.CHEST_CLOSE, 0.5f, 1.1f);
                }
                scanCooldown = 6;
            } else {
                boolean planted = tryPlantAnySapling(level, maid, targetPlantPos);
                if (!planted && level.getBlockState(targetPlantPos).isAir()) {
                    MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetPlantPos, gameTime);
                }
                scanCooldown = planted ? 4 : 15;
            }
            targetPlantPos = null;
            restockingSaplings = false;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetPlantPos, 0.65f, restockingSaplings ? 2 : 1);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        targetPlantPos = null;
        restockingSaplings = false;
    }

    private boolean tryPlantAnySapling(ServerLevel level, EntityMaid maid, BlockPos plantPos) {
        if (!level.isLoaded(plantPos) || !level.getBlockState(plantPos).isAir()) {
            return false;
        }
        IItemHandler inv = maid.getAvailableInv(true);
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack peek = inv.getStackInSlot(slot);
            if (peek.isEmpty() || !TreeDetector.isSaplingStack(peek)) {
                continue;
            }
            if (!(peek.getItem() instanceof BlockItem blockItem)) {
                continue;
            }
            BlockState saplingState = blockItem.getBlock().defaultBlockState();
            if (!saplingState.canSurvive(level, plantPos)) {
                continue;
            }
            ItemStack extracted = inv.extractItem(slot, 1, false);
            if (extracted.isEmpty()) {
                continue;
            }
            if (MaidPermissions.placeBlock(level, maid, plantPos, saplingState)) {
                level.playSound(null, plantPos, saplingState.getSoundType().getPlaceSound(),
                        SoundSource.BLOCKS, 0.8f, 1.0f);
                maid.swing(InteractionHand.MAIN_HAND);
                return true;
            } else {
                MaidInventoryHelper.giveToMaidOrDrop(maid, extracted);
                return false;
            }
        }
        return false;
    }

    private BlockPos findPlantSpot(ServerLevel level, EntityMaid maid, BlockState saplingState) {
        long gameTime = level.getGameTime();

        Deque<BlockPos> pending = PENDING_SPOTS.get(maid.getUUID());
        if (pending != null && !pending.isEmpty()) {
            Iterator<BlockPos> it = pending.iterator();
            while (it.hasNext()) {
                BlockPos spot = it.next();
                if (spot == null) {
                    it.remove();
                    continue;
                }
                if (!level.isLoaded(spot) || MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, spot, gameTime)) {
                    continue;
                }
                if (!BlockFilterHelper.isWithinWorkArea(maid, spot) || !isWithinOwnerFollowRange(maid, spot)) {
                    it.remove();
                    continue;
                }
                if (isValidPendingSpot(level, spot, saplingState)) {
                    it.remove();
                    return spot;
                } else if (!level.getBlockState(spot).isAir()) {
                    it.remove();
                }
            }
        }

        BlockPos origin = maid.blockPosition();
        int horizRange = Math.min(16, Math.max(4, BlockFilterHelper.getEffectiveWorkRadius(maid)));
        // Pre-collect existing saplings/logs/structures once per scan (O(V) instead of O(V * 196))
        List<BlockPos> treeBlockers = new ArrayList<>();
        List<BlockPos> structureBlockers = new ArrayList<>();
        collectPlantBlockers(level, origin, horizRange + SAPLING_SPACING, treeBlockers, structureBlockers);

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int r = 1; r <= horizRange; r++) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (Math.abs(x) != r && Math.abs(z) != r) continue;
                    for (int dy = 0; dy <= 3; dy = dy > 0 ? -dy : 1 - dy) {
                        cursor.setWithOffset(origin, x, dy, z);
                        if (!level.isLoaded(cursor)) {
                            continue;
                        }
                        if (!BlockFilterHelper.isWithinWorkArea(maid, cursor) || !isWithinOwnerFollowRange(maid, cursor)) {
                            continue;
                        }
                        if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, cursor, gameTime)) {
                            continue;
                        }
                        if (isValidOpenPlantSpot(level, cursor, saplingState, treeBlockers, structureBlockers)) {
                            return cursor.immutable();
                        }
                    }
                }
            }
        }
        return null;
    }

    private boolean isValidPendingSpot(ServerLevel level, BlockPos pos, BlockState saplingState) {
        if (!level.isLoaded(pos)) return false;
        if (!level.getBlockState(pos).isAir()) return false;
        if (BlockFilterHelper.isLogLikeBlock(level.getBlockState(pos.above()))) return false;
        if (!TreeDetector.isValidTreeGround(level, pos.below(), level.getBlockState(pos.below()))) return false;
        return saplingState.canSurvive(level, pos);
    }

    private void collectPlantBlockers(ServerLevel level, BlockPos origin, int scanRadius,
                                      List<BlockPos> treeBlockers, List<BlockPos> structureBlockers) {
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int dy = -4; dy <= 5; dy++) {
            int y = origin.getY() + dy;
            for (int dx = -scanRadius; dx <= scanRadius; dx++) {
                int x = origin.getX() + dx;
                for (int dz = -scanRadius; dz <= scanRadius; dz++) {
                    int z = origin.getZ() + dz;
                    probe.set(x, y, z);
                    if (!level.isLoaded(probe)) continue;
                    BlockState s = level.getBlockState(probe);
                    if (s.isAir()) continue;
                    if (s.is(BlockTags.SAPLINGS) || BlockFilterHelper.isLogLikeBlock(s)) {
                        treeBlockers.add(probe.immutable());
                    } else if (TreeDetector.isPlayerStructureBlock(s)) {
                        structureBlockers.add(probe.immutable());
                    }
                }
            }
        }
    }

    private boolean isValidOpenPlantSpot(ServerLevel level, BlockPos pos, BlockState saplingState,
                                         List<BlockPos> treeBlockers, List<BlockPos> structureBlockers) {
        if (!level.isLoaded(pos)) return false;
        if (!level.getBlockState(pos).isAir()) return false;
        BlockState below = level.getBlockState(pos.below());
        if (!TreeDetector.isValidTreeGround(level, pos.below(), below)) return false;
        if (!saplingState.canSurvive(level, pos)) return false;

        int px = pos.getX(), py = pos.getY(), pz = pos.getZ();
        for (BlockPos tb : treeBlockers) {
            if (Math.abs(tb.getX() - px) <= SAPLING_SPACING
                    && Math.abs(tb.getZ() - pz) <= SAPLING_SPACING
                    && tb.getY() >= py - 1 && tb.getY() <= py + 2) {
                return false;
            }
        }
        for (BlockPos sb : structureBlockers) {
            if (Math.abs(sb.getX() - px) <= 2
                    && Math.abs(sb.getZ() - pz) <= 2
                    && sb.getY() >= py - 1 && sb.getY() <= py + 2) {
                return false;
            }
        }

        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int y = 1; y <= 4; y++) {
            probe.set(px, py + y, pz);
            if (!level.isLoaded(probe) || !level.getBlockState(probe).getCollisionShape(level, probe).isEmpty()) {
                return false;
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
