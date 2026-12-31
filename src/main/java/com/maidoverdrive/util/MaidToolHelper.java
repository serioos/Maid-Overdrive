package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Smart tool selection, auto-swapping, chest tool restocking, harvest-tier checking,
 * durability protection, and direct-to-inventory block breaking.
 */
public final class MaidToolHelper {

    public static boolean isLowDurability(ItemStack stack) {
        if (stack.isEmpty() || !stack.isDamageableItem()) {
            return false;
        }
        int minDurability = MaidOverdriveConfig.TOOL_PROTECT_DURABILITY.get();
        if (minDurability <= 0) {
            return false;
        }
        int remaining = stack.getMaxDamage() - stack.getDamageValue();
        return remaining <= minDurability;
    }

    public static boolean isUsableTool(ItemStack stack, Predicate<ItemStack> toolMatcher) {
        if (stack.isEmpty() || !toolMatcher.test(stack)) {
            return false;
        }
        return !isLowDurability(stack);
    }

    public static boolean canToolHarvest(ItemStack stack, BlockState state) {
        return !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
    }

    public static boolean isAxe(ItemStack stack) {
        return stack.getItem() instanceof AxeItem || stack.canPerformAction(ToolActions.AXE_DIG);
    }

    public static boolean isPickaxe(ItemStack stack) {
        return stack.getItem() instanceof PickaxeItem || stack.canPerformAction(ToolActions.PICKAXE_DIG);
    }

    public static boolean isShovel(ItemStack stack) {
        return stack.getItem() instanceof ShovelItem || stack.canPerformAction(ToolActions.SHOVEL_DIG);
    }

    public static boolean isShears(ItemStack stack) {
        return stack.getItem() instanceof ShearsItem || stack.canPerformAction(ToolActions.SHEARS_HARVEST);
    }

    public static boolean isButcherWeapon(ItemStack stack) {
        return stack.getItem() instanceof SwordItem || stack.getItem() instanceof AxeItem;
    }

    public static boolean hasUsableAxe(EntityMaid maid) {
        return hasUsableTool(maid, MaidToolHelper::isAxe);
    }

    public static boolean hasUsablePickaxe(EntityMaid maid) {
        return hasUsableTool(maid, MaidToolHelper::isPickaxe);
    }

    public static boolean hasUsableShovel(EntityMaid maid) {
        return hasUsableTool(maid, MaidToolHelper::isShovel);
    }

    public static boolean hasUsableShears(EntityMaid maid) {
        return hasUsableTool(maid, MaidToolHelper::isShears);
    }

    public static boolean hasUsableButcherWeapon(EntityMaid maid) {
        return hasUsableTool(maid, MaidToolHelper::isButcherWeapon);
    }

    public static boolean hasUsableTool(EntityMaid maid, Predicate<ItemStack> matcher) {
        if (isUsableTool(maid.getMainHandItem(), matcher)) {
            return true;
        }
        IItemHandler inv = maid.getAvailableInv(false);
        for (int i = 0; i < inv.getSlots(); i++) {
            if (isUsableTool(inv.getStackInSlot(i), matcher)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns true if the maid holds a matching tool that is currently retired due to low durability.
     */
    public static boolean hasLowDurabilityToolInHand(EntityMaid maid, Predicate<ItemStack> matcher) {
        ItemStack main = maid.getMainHandItem();
        return !main.isEmpty() && matcher.test(main) && isLowDurability(main);
    }

    /**
     * Checks whether the maid currently holds or carries a usable tool matching toolMatcher
     * that meets the harvest tier required by the given BlockState.
     */
    public static boolean canHarvestBlock(EntityMaid maid, BlockState state, Predicate<ItemStack> matcher) {
        ItemStack main = maid.getMainHandItem();
        if (isUsableTool(main, matcher) && canToolHarvest(main, state)) {
            return true;
        }
        IItemHandler inv = maid.getAvailableInv(false);
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (isUsableTool(candidate, matcher) && canToolHarvest(candidate, state)) {
                return true;
            }
        }
        return false;
    }

    public static boolean equipBestTool(EntityMaid maid, Predicate<ItemStack> toolMatcher) {
        return equipBestToolInternal(maid, null, toolMatcher, false);
    }

    public static boolean equipBestToolForBlock(EntityMaid maid, BlockState state, Predicate<ItemStack> toolMatcher) {
        return equipBestToolInternal(maid, state, toolMatcher, false);
    }

    public static boolean equipBestButcherWeapon(EntityMaid maid) {
        return equipBestToolInternal(maid, null, MaidToolHelper::isButcherWeapon, true);
    }

    private static boolean equipBestToolInternal(EntityMaid maid, BlockState targetState,
                                                 Predicate<ItemStack> toolMatcher, boolean preferLooting) {
        ItemStack current = maid.getMainHandItem();
        boolean currentValid = isUsableTool(current, toolMatcher)
                && (targetState == null || canToolHarvest(current, targetState));
        float currentScore = currentValid ? scoreTool(current, preferLooting) : -1f;

        IItemHandler inv = maid.getAvailableInv(false);
        int bestSlot = -1;
        float bestScore = currentScore;

        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (!isUsableTool(candidate, toolMatcher)) continue;
            if (targetState != null && !canToolHarvest(candidate, targetState)) continue;
            float score = scoreTool(candidate, preferLooting);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }

        if (bestSlot < 0) {
            return currentValid;
        }

        ItemStack extracted = inv.extractItem(bestSlot, 1, false);
        if (extracted.isEmpty()) {
            return currentValid;
        }
        ItemStack oldMain = maid.getMainHandItem().copy();
        maid.setItemInHand(InteractionHand.MAIN_HAND, extracted);
        if (!oldMain.isEmpty()) {
            ItemStack leftover = inv.insertItem(bestSlot, oldMain, false);
            if (!leftover.isEmpty()) {
                leftover = ItemHandlerHelper.insertItemStacked(inv, leftover, false);
            }
            if (!leftover.isEmpty()) {
                maid.spawnAtLocation(leftover);
            }
        }
        return true;
    }

    /**
     * Pulls the highest-scoring usable replacement tool matching toolMatcher from primaryChest
     * (or its overflow/adjacent chests) into the maid's mainhand, safely depositing her worn
     * mainhand tool into the chest (or backpack) so enchanted tools are never lost!
     */
    public static boolean restockToolFromChest(ServerLevel level, EntityMaid maid, BlockPos primaryChest,
                                               Predicate<ItemStack> toolMatcher, boolean preferLooting) {
        BlockPos bestChestPos = null;
        int bestSlot = -1;
        float bestScore = -1f;

        for (BlockPos chestPos : MaidChestHelper.getDepositChestPositions(level, maid, primaryChest)) {
            Optional<IItemHandler> handlerOpt = MaidChestHelper.getItemHandler(level, chestPos);
            if (handlerOpt.isEmpty()) continue;
            IItemHandler chest = handlerOpt.get();
            for (int i = 0; i < chest.getSlots(); i++) {
                ItemStack candidate = chest.getStackInSlot(i);
                if (!isUsableTool(candidate, toolMatcher)) continue;
                float score = scoreTool(candidate, preferLooting);
                if (score > bestScore) {
                    bestScore = score;
                    bestSlot = i;
                    bestChestPos = chestPos;
                }
            }
        }

        if (bestChestPos == null || bestSlot < 0) {
            return false;
        }

        Optional<IItemHandler> bestHandlerOpt = MaidChestHelper.getItemHandler(level, bestChestPos);
        if (bestHandlerOpt.isEmpty()) {
            return false;
        }
        IItemHandler chest = bestHandlerOpt.get();
        ItemStack fresh = chest.extractItem(bestSlot, 1, false);
        if (fresh.isEmpty()) {
            return false;
        }

        ItemStack oldMain = maid.getMainHandItem().copy();
        maid.setItemInHand(InteractionHand.MAIN_HAND, fresh);
        if (!oldMain.isEmpty()) {
            // Deposit worn/retired tool safely into the chest first, falling back to maid backpack
            ItemStack rem = MaidChestHelper.insertWithOverflow(level, maid, primaryChest, oldMain);
            if (!rem.isEmpty()) {
                rem = MaidInventoryHelper.giveToMaid(maid, rem);
            }
            if (!rem.isEmpty()) {
                maid.spawnAtLocation(rem);
            }
        }
        return true;
    }

    /**
     * Checks whether primaryChest (or overflow/adjacent chests) holds any usable replacement tool.
     */
    public static boolean chestHasUsableTool(ServerLevel level, EntityMaid maid, BlockPos primaryChest,
                                             Predicate<ItemStack> toolMatcher) {
        return MaidChestHelper.containsMatchingWithOverflow(level, maid, primaryChest,
                stack -> isUsableTool(stack, toolMatcher));
    }

    private static float scoreTool(ItemStack stack, boolean preferLooting) {
        float score = 1.0f;
        if (preferLooting) {
            score += stack.getEnchantmentLevel(Enchantments.MOB_LOOTING) * 20.0f;
            score += stack.getEnchantmentLevel(Enchantments.SHARPNESS) * 3.0f;
            if (stack.getItem() instanceof SwordItem sword) {
                score += sword.getDamage() * 2.0f + 5.0f;
            } else if (stack.getItem() instanceof AxeItem axe) {
                score += axe.getAttackDamage() * 1.5f;
            }
            return score;
        }
        if (stack.getItem() instanceof DiggerItem digger) {
            score += digger.getTier().getSpeed() * 2.0f + digger.getTier().getLevel() * 5.0f;
        }
        score += stack.getEnchantmentLevel(Enchantments.BLOCK_EFFICIENCY) * 2.0f;
        score += stack.getEnchantmentLevel(Enchantments.BLOCK_FORTUNE) * 1.5f;
        score += stack.getEnchantmentLevel(Enchantments.SILK_TOUCH) * 1.0f;
        return score;
    }

    /**
     * Breaks a block with the maid's mainhand tool, respecting tool harvest tiers, Fortune/Silk Touch,
     * durability protection, sound/particles, and inserting drops directly into the maid's inventory
     * without spawning ground item entities.
     */
    public static boolean breakBlockWithTool(ServerLevel level, EntityMaid maid, BlockPos pos) {
        if (!maid.canDestroyBlock(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0) {
            return false;
        }
        ItemStack tool = maid.getMainHandItem();
        if (!canToolHarvest(tool, state)) {
            return false;
        }

        BlockEntity blockEntity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        List<ItemStack> drops = Block.getDrops(state, level, pos, blockEntity, maid, tool);
        boolean removed = level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        if (removed) {
            level.levelEvent(2001, pos, Block.getId(state));
            BlockPos linkedChest = BlockFilterHelper.getFilterData(maid).getLinkedChest().orElse(null);
            for (ItemStack drop : drops) {
                if (drop.isEmpty()) {
                    continue;
                }
                ItemStack remainder = MaidInventoryHelper.giveToMaidOrChest(level, maid, drop, linkedChest);
                if (!remainder.isEmpty()) {
                    Block.popResource(level, pos, remainder);
                }
            }
            maid.swing(InteractionHand.MAIN_HAND);
            if (tool.isDamageableItem()) {
                tool.hurtAndBreak(1, maid, m -> {
                    m.broadcastBreakEvent(EquipmentSlot.MAINHAND);
                    m.sendItemBreakMessage(tool);
                });
            }
        }
        return removed;
    }

    private MaidToolHelper() {}
}
