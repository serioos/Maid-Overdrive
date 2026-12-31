package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.MaidStatusTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Lighter (Torch Placer / Cave Lighter) AI:
 * Walks around her Home Mode area (or follows her owner while mining) and places torches
 * from her inventory or linked chest whenever block light drops below the configured threshold
 * (default: 1, i.e., light level 0), keeping bases and strip mines spawn-proof automatically.
 */
public class MaidLighterTask extends Behavior<EntityMaid> {
    private BlockPos targetPos = null;
    private boolean restockingFromChest = false;
    private int scanCooldown = 0;

    public MaidLighterTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 160);
    }

    public static boolean isTorchItem(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(Items.TORCH) || stack.is(Items.SOUL_TORCH));
    }

    public static boolean hasTorchesInInventory(EntityMaid maid) {
        if (isTorchItem(maid.getMainHandItem()) || isTorchItem(maid.getOffhandItem())) {
            return true;
        }
        IItemHandler inv = maid.getAvailableInv(true);
        for (int i = 0; i < inv.getSlots(); i++) {
            if (isTorchItem(inv.getStackInSlot(i))) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = 10;

        int radius = Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid));

        // 1. Restock torches from linked/nearby chest if out of torches
        if (!hasTorchesInInventory(maid)) {
            Optional<BlockPos> chestOpt = MaidChestHelper.findLinkedOrNearestChest(level, maid, radius);
            if (chestOpt.isPresent()
                    && MaidChestHelper.containsMatchingWithOverflow(level, maid, chestOpt.get(), MaidLighterTask::isTorchItem)) {
                this.targetPos = chestOpt.get();
                this.restockingFromChest = true;
                MaidStatusTracker.clearStatus(maid);
                return true;
            }
            MaidStatusTracker.setStatus(maid, MaidStatus.NO_SUPPLIES);
            scanCooldown = 30;
            return false;
        }

        // 2. Find nearest dark spot below configured light threshold
        if (!maid.isHomeModeEnable() && !MaidOverdriveConfig.LIGHTER_FOLLOW_OWNER.get()) {
            return false;
        }

        BlockPos darkSpot = findDarkSpot(level, maid, radius);
        if (darkSpot != null) {
            this.targetPos = darkSpot;
            this.restockingFromChest = false;
            MaidStatusTracker.clearStatus(maid);
            return true;
        }
        MaidStatusTracker.clearStatus(maid);
        scanCooldown = 20;
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetPos != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetPos, 0.7f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetPos == null || !level.isLoaded(targetPos)) {
            return false;
        }
        if (!restockingFromChest) {
            if (!hasTorchesInInventory(maid)) {
                return false;
            }
            if (level.getBrightness(LightLayer.BLOCK, targetPos) >= MaidOverdriveConfig.LIGHTER_MIN_BLOCK_LIGHT.get()) {
                return false;
            }
        }
        return true;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetPos == null || !level.isLoaded(targetPos)) return;

        if (targetPos.closerToCenterThan(maid.position(), 3.6D)) {
            if (restockingFromChest) {
                int count = MaidOverdriveConfig.LIGHTER_RESTOCK_COUNT.get();
                ItemStack pulled = MaidChestHelper.extractMatchingWithOverflow(
                        level, maid, targetPos, MaidLighterTask::isTorchItem, count);
                if (!pulled.isEmpty()) {
                    ItemStack rem = MaidInventoryHelper.giveToMaid(maid, pulled);
                    if (!rem.isEmpty()) {
                        rem = MaidChestHelper.insertWithOverflow(level, maid, targetPos, rem);
                    }
                    if (!rem.isEmpty()) {
                        MaidInventoryHelper.giveToMaidOrDrop(maid, rem);
                    }
                    maid.swing(InteractionHand.MAIN_HAND);
                    maid.playSound(SoundEvents.CHEST_CLOSE, 0.5f, 1.1f);
                }
            } else {
                boolean placed = tryPlaceTorch(level, maid, targetPos);
                if (!placed) {
                    MaidStuckRecoveryBehavior.blacklistBriefly(maid, targetPos, gameTime);
                }
            }
            targetPos = null;
            restockingFromChest = false;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            scanCooldown = 6;
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetPos, 0.7f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        targetPos = null;
        restockingFromChest = false;
    }

    private BlockPos findDarkSpot(ServerLevel level, EntityMaid maid, int homeRadius) {
        BlockPos origin;
        int searchRadius;
        if (maid.isHomeModeEnable()) {
            origin = maid.blockPosition();
            searchRadius = Math.min(20, homeRadius);
        } else {
            LivingEntity owner = maid.getOwner();
            origin = owner != null ? owner.blockPosition() : maid.blockPosition();
            searchRadius = 8;
        }

        int minLight = MaidOverdriveConfig.LIGHTER_MIN_BLOCK_LIGHT.get();
        int spacing = MaidOverdriveConfig.LIGHTER_TORCH_SPACING.get();
        int checkDist = Math.max(2, spacing - 1);
        int checkDistSq = checkDist * checkDist;
        long gameTime = level.getGameTime();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();

        // Pre-collect existing torches once per scan to avoid nested O(R^2 * S^2) block queries
        List<BlockPos> existingTorches = collectExistingTorches(level, origin, searchRadius + checkDist);

        for (int r = 0; r <= searchRadius; r++) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (Math.abs(x) != r && Math.abs(z) != r) continue;
                    for (int dy = 0; dy <= 3; dy = dy > 0 ? -dy : 1 - dy) {
                        cursor.setWithOffset(origin, x, dy, z);
                        if (!level.isLoaded(cursor)) {
                            continue;
                        }
                        if (maid.isHomeModeEnable() && !BlockFilterHelper.isWithinWorkArea(maid, cursor)) {
                            continue;
                        }
                        if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, cursor, gameTime)) {
                            continue;
                        }
                        if (!level.getBlockState(cursor).isAir() || !level.getFluidState(cursor).isEmpty()) {
                            continue;
                        }
                        if (level.getBrightness(LightLayer.BLOCK, cursor) >= minLight) {
                            continue;
                        }
                        below.set(cursor.getX(), cursor.getY() - 1, cursor.getZ());
                        BlockState belowState = level.getBlockState(below);
                        if (belowState.hasBlockEntity()
                                || !belowState.isFaceSturdy(level, below, Direction.UP)
                                || !Blocks.TORCH.defaultBlockState().canSurvive(level, cursor)) {
                            continue;
                        }
                        if (hasNearbyTorch(cursor, existingTorches, checkDistSq)) {
                            continue;
                        }
                        return cursor.immutable();
                    }
                }
            }
        }
        return null;
    }

    private List<BlockPos> collectExistingTorches(ServerLevel level, BlockPos origin, int scanRadius) {
        List<BlockPos> torches = new ArrayList<>();
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int dy = -5; dy <= 5; dy++) {
            int y = origin.getY() + dy;
            for (int dx = -scanRadius; dx <= scanRadius; dx++) {
                int x = origin.getX() + dx;
                for (int dz = -scanRadius; dz <= scanRadius; dz++) {
                    int z = origin.getZ() + dz;
                    probe.set(x, y, z);
                    if (!level.isLoaded(probe)) continue;
                    Block block = level.getBlockState(probe).getBlock();
                    if (block instanceof TorchBlock || block instanceof WallTorchBlock) {
                        torches.add(probe.immutable());
                    }
                }
            }
        }
        return torches;
    }

    private boolean hasNearbyTorch(BlockPos pos, List<BlockPos> existingTorches, int checkDistSq) {
        int px = pos.getX();
        int py = pos.getY();
        int pz = pos.getZ();
        for (BlockPos torch : existingTorches) {
            if (Math.abs(torch.getY() - py) <= 2) {
                int dx = torch.getX() - px;
                int dz = torch.getZ() - pz;
                if (dx * dx + dz * dz <= checkDistSq) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean tryPlaceTorch(ServerLevel level, EntityMaid maid, BlockPos pos) {
        if (!level.isLoaded(pos) || !level.getBlockState(pos).isAir() || !level.getFluidState(pos).isEmpty()) {
            return false;
        }
        if (level.getBrightness(LightLayer.BLOCK, pos) >= MaidOverdriveConfig.LIGHTER_MIN_BLOCK_LIGHT.get()) {
            return false;
        }
        ItemStack torchStack = extractOneTorch(maid);
        if (torchStack.isEmpty()) {
            return false;
        }
        BlockState torchState = torchStack.is(Items.SOUL_TORCH)
                ? Blocks.SOUL_TORCH.defaultBlockState()
                : Blocks.TORCH.defaultBlockState();
        if (!torchState.canSurvive(level, pos)) {
            MaidInventoryHelper.giveToMaidOrDrop(maid, torchStack);
            return false;
        }
        if (level.setBlock(pos, torchState, Block.UPDATE_ALL)) {
            level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 0.8f, 1.0f);
            maid.swing(InteractionHand.MAIN_HAND);
            return true;
        } else {
            MaidInventoryHelper.giveToMaidOrDrop(maid, torchStack);
            return false;
        }
    }

    private ItemStack extractOneTorch(EntityMaid maid) {
        ItemStack main = maid.getMainHandItem();
        if (isTorchItem(main)) {
            return main.split(1);
        }
        ItemStack off = maid.getOffhandItem();
        if (isTorchItem(off)) {
            return off.split(1);
        }
        IItemHandler inv = maid.getAvailableInv(true);
        for (int i = 0; i < inv.getSlots(); i++) {
            if (isTorchItem(inv.getStackInSlot(i))) {
                return inv.extractItem(i, 1, false);
            }
        }
        return ItemStack.EMPTY;
    }
}
