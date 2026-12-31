package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

/**
 * Smart tool selection, auto-swapping, chest tool restocking, harvest-tier checking,
 * durability protection, and direct-to-inventory block breaking with Forge break events and XP.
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
     * Returns true if the maid's backpack holds a strictly higher-scoring usable tool than her current mainhand.
     */
    public static boolean hasBetterToolInBackpack(EntityMaid maid, Predicate<ItemStack> matcher, boolean preferLooting) {
        ItemStack main = maid.getMainHandItem();
        float currentScore = isUsableTool(main, matcher) ? scoreTool(main, preferLooting) : -1f;
        IItemHandler inv = maid.getAvailableInv(false);
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (isUsableTool(candidate, matcher) && scoreTool(candidate, preferLooting) > currentScore) {
                return true;
            }
        }
        return false;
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
     * mainhand tool into the chest (or keeping non-tool items in her backpack).
     */
    public static boolean restockToolFromChest(ServerLevel level, EntityMaid maid, BlockPos primaryChest,
                                               Predicate<ItemStack> toolMatcher, boolean preferLooting) {
        IItemHandler bestHandler = null;
        int bestSlot = -1;
        float bestScore = -1f;

        for (MaidChestHelper.ResolvedChest resolved : MaidChestHelper.getDepositChests(level, maid, primaryChest)) {
            IItemHandler chest = resolved.handler();
            for (int i = 0; i < chest.getSlots(); i++) {
                ItemStack candidate = chest.getStackInSlot(i);
                if (!isUsableTool(candidate, toolMatcher)) continue;
                float score = scoreTool(candidate, preferLooting);
                if (score > bestScore) {
                    bestScore = score;
                    bestSlot = i;
                    bestHandler = chest;
                }
            }
        }

        if (bestHandler == null || bestSlot < 0) {
            return false;
        }

        ItemStack fresh = bestHandler.extractItem(bestSlot, 1, false);
        if (fresh.isEmpty()) {
            return false;
        }

        ItemStack oldMain = maid.getMainHandItem().copy();
        maid.setItemInHand(InteractionHand.MAIN_HAND, fresh);
        if (!oldMain.isEmpty()) {
            ItemStack rem;
            if (toolMatcher.test(oldMain)) {
                // Deposit worn/retired tool safely into the chest first, falling back to maid backpack
                rem = MaidChestHelper.insertWithOverflow(level, maid, primaryChest, oldMain);
                if (!rem.isEmpty()) {
                    rem = MaidInventoryHelper.giveToMaid(maid, rem);
                }
            } else {
                // Keep non-tool items (food, torches, blocks) in the maid's backpack first
                rem = MaidInventoryHelper.giveToMaid(maid, oldMain);
                if (!rem.isEmpty()) {
                    rem = MaidChestHelper.insertWithOverflow(level, maid, primaryChest, rem);
                }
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
     * Breaks a block with the maid's mainhand tool, firing Forge's BlockEvent.BreakEvent,
     * preserving fluid states for waterlogged blocks, awarding ore XP, respecting durability
     * protection, and inserting drops directly into the maid's inventory.
     */
    public static boolean breakBlockWithTool(ServerLevel level, EntityMaid maid, BlockPos pos) {
        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        BlockPos linkedChest = (MaidOverdriveConfig.ENABLE_AUTO_DEPOSIT.get() && data.isAutoDeposit())
                ? data.getLinkedChest().orElse(null)
                : null;
        return breakBlockWithTool(level, maid, pos, linkedChest);
    }

    public static boolean breakBlockWithTool(ServerLevel level, EntityMaid maid, BlockPos pos,
                                             @Nullable BlockPos linkedChest) {
        if (!level.isLoaded(pos) || !maid.canDestroyBlock(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0) {
            return false;
        }
        ItemStack tool = maid.getMainHandItem();
        if (isLowDurability(tool) || !canToolHarvest(tool, state)) {
            return false;
        }

        BlockFilterData filterData = BlockFilterHelper.getFilterData(maid);
        BlockPos effectiveChest = (MaidOverdriveConfig.ENABLE_AUTO_DEPOSIT.get() && filterData.isAutoDeposit())
                ? linkedChest
                : null;

        // Fire Forge BlockEvent.BreakEvent so claim/protection mods and break listeners work properly
        ServerPlayer actor = resolveBreakActor(level, maid);
        int eventExp = ForgeHooks.onBlockBreakEvent(level, GameType.SURVIVAL, actor, pos);
        if (eventExp == -1) {
            return false;
        }
        // Compute XP from the maid's actual tool enchantments rather than the owner's live held item
        int fortune = tool.getEnchantmentLevel(Enchantments.BLOCK_FORTUNE);
        int silkTouch = tool.getEnchantmentLevel(Enchantments.SILK_TOUCH);
        int exp = state.getExpDrop(level, level.random, pos, fortune, silkTouch);

        BlockEntity blockEntity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        List<ItemStack> drops = Block.getDrops(state, level, pos, blockEntity, maid, tool);
        BlockState replacement = state.getFluidState().createLegacyBlock();
        boolean removed = level.setBlock(pos, replacement, Block.UPDATE_ALL);
        if (removed) {
            level.levelEvent(2001, pos, Block.getId(state));
            for (ItemStack drop : drops) {
                if (drop.isEmpty()) {
                    continue;
                }
                ItemStack remainder = MaidInventoryHelper.giveToMaidOrChest(level, maid, drop, effectiveChest);
                if (!remainder.isEmpty()) {
                    Block.popResource(level, pos, remainder);
                }
            }
            if (exp > 0) {
                state.getBlock().popExperience(level, pos, exp);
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

    private static ServerPlayer resolveBreakActor(ServerLevel level, EntityMaid maid) {
        LivingEntity owner = maid.getOwner();
        if (owner instanceof ServerPlayer ownerPlayer && ownerPlayer.level() == level) {
            return ownerPlayer;
        }
        return FakePlayerFactory.getMinecraft(level);
    }

    private MaidToolHelper() {}
}
