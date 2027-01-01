package com.maidoverdrive.block;

import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Household Incinerator block with a configurable preserve filter, valuable-item safety guard,
 * and scheduled-tick undo buffer (zero per-tick BlockEntity overhead).
 */
public class IncineratorBlock extends Block implements EntityBlock {

    public IncineratorBlock(Properties props) {
        super(props);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new IncineratorBlockEntity(pos, state);
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof IncineratorBlockEntity inc) {
            inc.processDueBurns(level);
        }
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel sl)) return InteractionResult.PASS;
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof IncineratorBlockEntity inc)) return InteractionResult.PASS;

        ItemStack held = player.getItemInHand(hand);
        if (player.isShiftKeyDown() && !held.isEmpty()) {
            boolean added = inc.togglePreserveItem(held);
            level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.get(), SoundSource.BLOCKS, 0.5f, added ? 1.2f : 0.8f);
            player.displayClientMessage(
                    Component.translatable(added
                            ? "message.maidoverdrive.incinerator_preserve_added"
                            : "message.maidoverdrive.incinerator_preserve_removed",
                            held.getHoverName()), true);
            return InteractionResult.CONSUME;
        }

        if (held.isEmpty()) {
            ItemStack undone = inc.undoLast();
            if (!undone.isEmpty()) {
                if (!player.getInventory().add(undone)) {
                    player.drop(undone, false);
                }
                level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.7f, 1.2f);
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.incinerator_undone",
                                undone.getCount(), undone.getHoverName()), true);
            } else {
                player.displayClientMessage(Component.translatable("message.maidoverdrive.incinerator_empty"), true);
            }
            return InteractionResult.CONSUME;
        }

        if (inc.isPreservedOrProtected(held)) {
            level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.BLOCKS, 0.6f, 1.0f);
            player.displayClientMessage(
                    Component.translatable("message.maidoverdrive.incinerator_protected", held.getHoverName()), true);
            return InteractionResult.CONSUME;
        }

        ItemStack toBurn = held.copy();
        if (inc.queueForIncineration(sl, toBurn)) {
            held.setCount(0);
            level.playSound(null, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS, 0.6f, 1.1f);
            int secs = MaidOverdriveConfig.INCINERATOR_UNDO_SECONDS.get();
            player.displayClientMessage(
                    Component.translatable("message.maidoverdrive.incinerator_queued",
                            toBurn.getCount(), toBurn.getHoverName(), secs), true);
        } else {
            player.displayClientMessage(Component.translatable("message.maidoverdrive.incinerator_busy"), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        if (!state.is(newState.getBlock())) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof IncineratorBlockEntity inc) {
                inc.dropUndoBuffer();
            }
        }
        super.onRemove(state, level, pos, newState, isMoving);
    }
}
