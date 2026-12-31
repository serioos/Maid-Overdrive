package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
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
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.Optional;

/**
 * Feeds surplus compostable items (seeds, leaves, saplings, excess crops) from the maid's
 * linked chest or inventory into nearby Composters and harvests Bone Meal back into the chest.
 */
public class MaidComposterTask extends Behavior<EntityMaid> {
    private BlockPos targetComposter = null;
    private BlockPos cachedChest = null;
    private int scanCooldown = 0;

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
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        BlockPos maidPos = maid.blockPosition();
        Optional<BlockPos> chestPosOpt = MaidChestHelper.findLinkedOrNearestChest(level, maid, radius);
        boolean hasOrganic = hasCompostableItem(level, maid, chestPosOpt);

        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (int dy = -3; dy <= 3; dy++) {
            int y = center.getY() + dy;
            for (int dx = -radius; dx <= radius; dx++) {
                int x = center.getX() + dx;
                for (int dz = -radius; dz <= radius; dz++) {
                    int z = center.getZ() + dz;
                    cursor.set(x, y, z);
                    BlockState state = level.getBlockState(cursor);
                    if (!(state.getBlock() instanceof ComposterBlock)) continue;
                    int fill = state.getValue(ComposterBlock.LEVEL);
                    if (fill == 8 || (fill < 7 && hasOrganic)) {
                        double d = cursor.distSqr(maidPos);
                        if (d < bestDist) {
                            bestDist = d;
                            best = cursor.immutable();
                        }
                    }
                }
            }
        }
        if (best != null) {
            targetComposter = best;
            cachedChest = chestPosOpt.orElse(null);
            return true;
        }
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetComposter != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetComposter, 0.65f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return targetComposter != null;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (targetComposter == null) return;
        if (targetComposter.closerToCenterThan(maid.position(), 3.2)) {
            BlockState state = level.getBlockState(targetComposter);
            if (state.getBlock() instanceof ComposterBlock) {
                int fill = state.getValue(ComposterBlock.LEVEL);
                Optional<IItemHandler> chestOpt = cachedChest != null
                        ? MaidChestHelper.getItemHandler(level, cachedChest)
                        : Optional.empty();

                if (fill == 8) {
                    // Harvest Bone Meal without ever voiding drops if inventories are full
                    level.setBlock(targetComposter, state.setValue(ComposterBlock.LEVEL, 0), Block.UPDATE_ALL);
                    ItemStack boneMeal = new ItemStack(Items.BONE_MEAL);
                    ItemStack rem = boneMeal;
                    if (chestOpt.isPresent()) {
                        rem = ItemHandlerHelper.insertItemStacked(chestOpt.get(), rem, false);
                    }
                    if (!rem.isEmpty()) {
                        rem = ItemHandlerHelper.insertItemStacked(maid.getAvailableBackpackInv(), rem, false);
                    }
                    if (!rem.isEmpty()) {
                        Block.popResource(level, targetComposter.above(), rem);
                    }
                    maid.swing(InteractionHand.MAIN_HAND);
                    maid.playSound(SoundEvents.COMPOSTER_EMPTY, 0.8f, 1.0f);
                } else if (fill < 7) {
                    // Feed compostables until level 7 or out of items
                    boolean fedAny = false;
                    while (fill < 7) {
                        ItemStack organic = takeCompostable(maid, chestOpt);
                        if (organic.isEmpty()) break;
                        fedAny = true;
                        float chance = ComposterBlock.COMPOSTABLES.getFloat(organic.getItem());
                        if (level.random.nextFloat() < chance) {
                            fill = Math.min(7, fill + 1);
                            state = state.setValue(ComposterBlock.LEVEL, fill);
                            level.setBlock(targetComposter, state, Block.UPDATE_ALL);
                            if (fill == 7) {
                                // Schedule vanilla ComposterBlock tick so level 7 converts to harvestable level 8
                                level.scheduleTick(targetComposter, state.getBlock(), 20);
                            }
                        }
                    }
                    if (fedAny) {
                        maid.swing(InteractionHand.MAIN_HAND);
                        maid.playSound(SoundEvents.COMPOSTER_FILL, 0.6f, 1.0f);
                    }
                }
            }
            targetComposter = null;
            cachedChest = null;
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetComposter, 0.65f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        targetComposter = null;
        cachedChest = null;
    }

    private boolean hasCompostableItem(ServerLevel level, EntityMaid maid, Optional<BlockPos> chestPosOpt) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (!s.isEmpty() && isSafeCompostable(s)) return true;
        }
        return chestPosOpt
                .flatMap(p -> MaidChestHelper.getItemHandler(level, p))
                .map(chest -> {
                    for (int i = 0; i < chest.getSlots(); i++) {
                        ItemStack s = chest.getStackInSlot(i);
                        if (!s.isEmpty() && isSafeCompostable(s)) return true;
                    }
                    return false;
                }).orElse(false);
    }

    private ItemStack takeCompostable(EntityMaid maid, Optional<IItemHandler> chestOpt) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        ItemStack fromMaid = MaidChestHelper.extractMatching(inv, this::isSafeCompostable, 1);
        if (!fromMaid.isEmpty()) return fromMaid;
        return chestOpt.map(c -> MaidChestHelper.extractMatching(c, this::isSafeCompostable, 1))
                .orElse(ItemStack.EMPTY);
    }

    private boolean isSafeCompostable(ItemStack stack) {
        return ComposterBlock.COMPOSTABLES.containsKey(stack.getItem())
                && !stack.is(Items.GOLDEN_APPLE)
                && !stack.is(Items.GOLDEN_CARROT)
                && !stack.is(Items.ENCHANTED_GOLDEN_APPLE);
    }
}
