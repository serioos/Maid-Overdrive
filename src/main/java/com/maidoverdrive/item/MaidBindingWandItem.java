package com.maidoverdrive.item;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Maid Binding Wand:
 * - Shift + Right-Click a storage container (chest/barrel/crate): copies container coordinates.
 * - Shift + Right-Click any other block: copies that block's Registry ID.
 * - Right-Click a Maid you own: applies the copied container as her linked chest OR
 *   toggles the copied block ID inside her current task's active block filter!
 */
public class MaidBindingWandItem extends Item {
    private static final String TAG_MODE = "Mode";
    private static final String MODE_CHEST = "chest";
    private static final String MODE_BLOCK = "block";
    private static final String TAG_CHEST_X = "ChestX";
    private static final String TAG_CHEST_Y = "ChestY";
    private static final String TAG_CHEST_Z = "ChestZ";
    private static final String TAG_BLOCK_ID = "BlockId";

    public MaidBindingWandItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        ItemStack stack = context.getItemInHand();

        BlockEntity be = level.getBlockEntity(pos);
        boolean isContainer = MaidChestHelper.isStorageContainer(be);

        if (!level.isClientSide) {
            CompoundTag tag = stack.getOrCreateTag();
            if (isContainer) {
                tag.putString(TAG_MODE, MODE_CHEST);
                tag.putInt(TAG_CHEST_X, pos.getX());
                tag.putInt(TAG_CHEST_Y, pos.getY());
                tag.putInt(TAG_CHEST_Z, pos.getZ());
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.chest_saved",
                                pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.AQUA),
                        true);
            } else {
                BlockState state = level.getBlockState(pos);
                ResourceLocation blockKey = ForgeRegistries.BLOCKS.getKey(state.getBlock());
                if (blockKey != null) {
                    tag.putString(TAG_MODE, MODE_BLOCK);
                    tag.putString(TAG_BLOCK_ID, blockKey.toString().toLowerCase(Locale.ROOT));
                    player.displayClientMessage(
                            Component.translatable("message.maidoverdrive.wand.block_saved",
                                    blockKey.toString()).withStyle(ChatFormatting.GREEN),
                            true);
                }
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof EntityMaid maid)) {
            return InteractionResult.PASS;
        }
        if (!maid.isOwnedBy(player)) {
            return InteractionResult.PASS;
        }
        if (player.level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (OverdriveTaskDataKeys.BLOCK_FILTER == null) {
            return InteractionResult.FAIL;
        }

        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG_MODE)) {
            player.displayClientMessage(
                    Component.translatable("message.maidoverdrive.wand.empty").withStyle(ChatFormatting.YELLOW),
                    true);
            return InteractionResult.CONSUME;
        }

        String mode = tag.getString(TAG_MODE);
        BlockFilterData current = maid.getOrCreateData(OverdriveTaskDataKeys.BLOCK_FILTER, BlockFilterData.createDefault());

        if (MODE_CHEST.equals(mode)) {
            BlockPos chestPos = new BlockPos(tag.getInt(TAG_CHEST_X), tag.getInt(TAG_CHEST_Y), tag.getInt(TAG_CHEST_Z));
            maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, current.withLinkedChest(Optional.of(chestPos)));
            player.displayClientMessage(
                    Component.translatable("message.maidoverdrive.wand.chest_linked",
                            chestPos.getX(), chestPos.getY(), chestPos.getZ(), maid.getDisplayName())
                            .withStyle(ChatFormatting.AQUA),
                    true);
            return InteractionResult.CONSUME;
        } else if (MODE_BLOCK.equals(mode)) {
            String blockId = tag.getString(TAG_BLOCK_ID).trim().toLowerCase(Locale.ROOT);
            String taskId = BlockFilterHelper.getTaskId(maid);
            TaskFilterProfile profile = current.getProfile(taskId);
            List<String> list = new ArrayList<>(profile.getActiveEntries());
            if (list.contains(blockId)) {
                list.remove(blockId);
                maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER,
                        current.withProfile(taskId, profile.withActiveEntries(list)));
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.block_removed",
                                blockId, maid.getDisplayName()).withStyle(ChatFormatting.GOLD),
                        true);
            } else {
                list.add(blockId);
                maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER,
                        current.withProfile(taskId, profile.withActiveEntries(list)));
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.block_added",
                                blockId, maid.getDisplayName()).withStyle(ChatFormatting.GREEN),
                        true);
            }
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        CompoundTag tag = stack.getTag();
        if (tag != null && MODE_CHEST.equals(tag.getString(TAG_MODE))) {
            tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.chest",
                    tag.getInt(TAG_CHEST_X), tag.getInt(TAG_CHEST_Y), tag.getInt(TAG_CHEST_Z))
                    .withStyle(ChatFormatting.AQUA));
        } else if (tag != null && MODE_BLOCK.equals(tag.getString(TAG_MODE))) {
            tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.block",
                    tag.getString(TAG_BLOCK_ID)).withStyle(ChatFormatting.GREEN));
        }
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.help1").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.help2").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.help3").withStyle(ChatFormatting.GRAY));
    }
}
