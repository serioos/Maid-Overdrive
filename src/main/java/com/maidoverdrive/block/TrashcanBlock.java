package com.maidoverdrive.block;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Household Trashcan block. Players can toss unwanted items inside with Right-Click,
 * retrieve the last item with Shift+Right-Click, and Cleaner maids automatically empty it.
 */
public class TrashcanBlock extends Block implements EntityBlock {
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 14, 14);

    public TrashcanBlock(Properties props) {
        super(props);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TrashcanBlockEntity(pos, state);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof TrashcanBlockEntity trashcan)) return InteractionResult.PASS;

        ItemStack held = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            ItemStack extracted = trashcan.extractLastItem();
            if (!extracted.isEmpty()) {
                if (!player.getInventory().add(extracted)) {
                    player.drop(extracted, false);
                }
                level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.7f, 1.1f);
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.trashcan_retrieved",
                                extracted.getCount(), extracted.getHoverName()), true);
            } else {
                player.displayClientMessage(Component.translatable("message.maidoverdrive.trashcan_empty"), true);
            }
            return InteractionResult.CONSUME;
        }

        if (!held.isEmpty()) {
            ItemStack remainder = trashcan.insertItem(held.copy());
            int inserted = held.getCount() - remainder.getCount();
            if (inserted > 0) {
                held.shrink(inserted);
                level.playSound(null, pos, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 0.6f, 1.3f);
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.trashcan_deposited",
                                inserted, trashcan.countOccupiedStacks(), TrashcanBlockEntity.SLOTS), true);
            } else {
                player.displayClientMessage(Component.translatable("message.maidoverdrive.trashcan_full"), true);
            }
            return InteractionResult.CONSUME;
        }

        player.displayClientMessage(
                Component.translatable("message.maidoverdrive.trashcan_status",
                        trashcan.countOccupiedStacks(), TrashcanBlockEntity.SLOTS), true);
        return InteractionResult.CONSUME;
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        if (!state.is(newState.getBlock())) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof TrashcanBlockEntity trashcan) {
                trashcan.dropContents();
            }
        }
        super.onRemove(state, level, pos, newState, isMoving);
    }
}
