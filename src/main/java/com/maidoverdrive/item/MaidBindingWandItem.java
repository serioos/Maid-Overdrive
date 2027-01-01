package com.maidoverdrive.item;

import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.effect.MobEffectInstance;
import com.maidoverdrive.util.MaidJobLog;
import com.maidoverdrive.util.MaidStatusTracker;
import com.maidoverdrive.data.MaidStatus;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.data.BlockFilterData.SorterOutputEntry;
import com.maidoverdrive.data.BlockFilterData.StripMinerConfig;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.data.ChestFilterSavedData;
import com.maidoverdrive.data.OverdriveTaskDataKeys;
import com.maidoverdrive.task.TaskSorter;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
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

import java.util.*;

/**
 * Maid Binding Wand:
 * - Left-Click a storage container: opens the block & item filter picker for automatic Sorter sorting.
 * - Shift + Right-Click Air: cycles bind mode (Primary/Filter -> Overflow/Output -> Quarry Corners -> Chest Filter Copy/Paste).
 * - In Chest Filter Copy/Paste mode: Shift + Right-Click a chest to copy its filter; Right-Click any chest(s) to paste it.
 * - Shift + Right-Click a storage container: copies container coordinates (and dimension).
 * - Shift + Right-Click any block: copies block ID (or sets Quarry Corner 1/2 in Quarry mode).
 * - Shift + Right-Click an owned Maid: copies her full Maid Overdrive config onto the wand!
 * - Right-Click an owned Maid: links copied container (Primary, Overflow/Output, or Sorter Output),
 *   applies Quarry corners, toggles block filter, or pastes copied Maid config!
 * - Holding the wand highlights nearby maids' Home Mode radius, quarry areas, and linked chests.
 */
public class MaidBindingWandItem extends Item {
    private static final String TAG_MODE = "Mode";
    private static final String TAG_BIND_TARGET = "BindTarget";
    private static final String TAG_DIM = "Dim";
    private static final String MODE_CHEST = "chest";
    private static final String MODE_BLOCK = "block";
    private static final String MODE_QUARRY = "quarry";
    private static final String MODE_CONFIG = "config";

    private static final String TARGET_PRIMARY = "primary";
    private static final String TARGET_OVERFLOW = "overflow";
    private static final String TARGET_QUARRY = "quarry";
    private static final String TARGET_CHEST_FILTER = "chest_filter";

    private static final String TAG_CHEST_X = "ChestX";
    private static final String TAG_CHEST_Y = "ChestY";
    private static final String TAG_CHEST_Z = "ChestZ";
    private static final String TAG_BLOCK_ID = "BlockId";
    private static final String TAG_C1_X = "C1X";
    private static final String TAG_C1_Y = "C1Y";
    private static final String TAG_C1_Z = "C1Z";
    private static final String TAG_C2_X = "C2X";
    private static final String TAG_C2_Y = "C2Y";
    private static final String TAG_C2_Z = "C2Z";
    private static final String TAG_HAS_C1 = "HasC1";
    private static final String TAG_HAS_C2 = "HasC2";
    private static final String TAG_COPIED_CONFIG = "CopiedConfig";
    private static final String TAG_COPIED_FROM = "CopiedFrom";
    private static final String TAG_COPIED_CHEST_FILTER = "CopiedChestFilter";

    public MaidBindingWandItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        if (MaidChestHelper.isStorageContainer(level.getBlockEntity(pos))) {
            return false;
        }
        return super.canAttackBlock(state, level, pos, player);
    }

    private String getBindTarget(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG_BIND_TARGET)) {
            return TARGET_PRIMARY;
        }
        String raw = tag.getString(TAG_BIND_TARGET);
        return switch (raw) {
            case TARGET_PRIMARY, TARGET_OVERFLOW, TARGET_QUARRY, TARGET_CHEST_FILTER -> raw;
            default -> TARGET_PRIMARY;
        };
    }

    private static void clearSupersededModeData(CompoundTag tag, String newMode) {
        if (!MODE_CHEST.equals(newMode)) {
            tag.remove(TAG_CHEST_X);
            tag.remove(TAG_CHEST_Y);
            tag.remove(TAG_CHEST_Z);
        }
        if (!MODE_BLOCK.equals(newMode)) {
            tag.remove(TAG_BLOCK_ID);
        }
        if (!MODE_QUARRY.equals(newMode)) {
            tag.remove(TAG_C1_X);
            tag.remove(TAG_C1_Y);
            tag.remove(TAG_C1_Z);
            tag.remove(TAG_C2_X);
            tag.remove(TAG_C2_Y);
            tag.remove(TAG_C2_Z);
            tag.remove(TAG_HAS_C1);
            tag.remove(TAG_HAS_C2);
        }
        if (!MODE_CONFIG.equals(newMode)) {
            tag.remove(TAG_COPIED_CONFIG);
            tag.remove(TAG_COPIED_FROM);
        }
        if (!MODE_CHEST.equals(newMode) && !MODE_QUARRY.equals(newMode)) {
            tag.remove(TAG_DIM);
        }
    }

    private static boolean isWrongDimension(CompoundTag tag, Level targetLevel) {
        if (!tag.contains(TAG_DIM, Tag.TAG_STRING)) {
            return false;
        }
        String storedDim = tag.getString(TAG_DIM);
        if (storedDim.isEmpty()) {
            return false;
        }
        return !storedDim.equals(targetLevel.dimension().location().toString());
    }

    /** Lists the player's loaded maids nearby and makes them glow briefly. */
    private void sendHouseholdReport(Level level, Player player) {
        List<EntityMaid> maids = level.getEntitiesOfClass(EntityMaid.class,
                player.getBoundingBox().inflate(96.0D), m -> m.isAlive() && m.isOwnedBy(player));
        if (maids.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.maidoverdrive.report.none")
                    .withStyle(ChatFormatting.YELLOW), false);
            return;
        }
        maids.sort(Comparator.comparingDouble((EntityMaid m) -> m.distanceToSqr(player)));
        player.displayClientMessage(Component.translatable("message.maidoverdrive.report.title", maids.size())
                .withStyle(ChatFormatting.LIGHT_PURPLE), false);
        for (EntityMaid maid : maids) {
            MaidStatus status = MaidStatusTracker.getServerStatus(maid);
            Component state = status == MaidStatus.NONE
                    ? Component.translatable("message.maidoverdrive.report.ok").withStyle(ChatFormatting.GREEN)
                    : status.getShortLabel().copy().withStyle(status.getChatFormatting());
            int total = MaidJobLog.total(maid);
            player.displayClientMessage(Component.translatable("message.maidoverdrive.report.line",
                    maid.getDisplayName(), maid.getTask().getName(), MaidJobLog.rank(total), total,
                    (int) maid.distanceTo(player), state), false);
            maid.addEffect(new MobEffectInstance(MobEffects.GLOWING, 100, 0, false, false));
        }
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                CompoundTag tag = stack.getOrCreateTag();
                String current = getBindTarget(stack);
                String next = switch (current) {
                    case TARGET_PRIMARY -> TARGET_OVERFLOW;
                    case TARGET_OVERFLOW -> TARGET_QUARRY;
                    case TARGET_QUARRY -> TARGET_CHEST_FILTER;
                    default -> TARGET_PRIMARY;
                };
                tag.putString(TAG_BIND_TARGET, next);
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.target." + next)
                                .withStyle(ChatFormatting.LIGHT_PURPLE),
                        true);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE).getType() != HitResult.Type.MISS) {
            return InteractionResultHolder.pass(stack);
        }
        if (!level.isClientSide) {
            sendHouseholdReport(level, player);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !TARGET_CHEST_FILTER.equals(getBindTarget(stack))) {
            return InteractionResult.PASS;
        }
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!MaidChestHelper.isStorageContainer(level.getBlockEntity(pos))) {
            return InteractionResult.PASS;
        }

        if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
            if (!(player instanceof ServerPlayer serverPlayer)
                    || !MaidChestHelper.canPlayerAccessContainer(serverPlayer, serverLevel, pos)) {
                return InteractionResult.FAIL;
            }
            if (player.isShiftKeyDown()) {
                // Copy chest filter onto the wand
                List<String> filter = ChestFilterSavedData.get(serverLevel).getFilter(serverLevel, pos);
                if (filter.isEmpty()) {
                    player.displayClientMessage(
                            Component.translatable("message.maidoverdrive.wand.chest_filter_copy_empty",
                                    pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.YELLOW),
                            true);
                } else {
                    ListTag listTag = new ListTag();
                    for (String id : filter) {
                        listTag.add(StringTag.valueOf(id));
                    }
                    stack.getOrCreateTag().put(TAG_COPIED_CHEST_FILTER, listTag);
                    level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.3f);
                    player.displayClientMessage(
                            Component.translatable("message.maidoverdrive.wand.chest_filter_copied",
                                    filter.size(), pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.AQUA),
                            true);
                }
            } else {
                // Paste copied chest filter onto this chest
                CompoundTag tag = stack.getTag();
                if (tag == null || !tag.contains(TAG_COPIED_CHEST_FILTER, Tag.TAG_LIST)) {
                    player.displayClientMessage(
                            Component.translatable("message.maidoverdrive.wand.chest_filter_paste_empty")
                                    .withStyle(ChatFormatting.YELLOW),
                            true);
                } else {
                    ListTag listTag = tag.getList(TAG_COPIED_CHEST_FILTER, Tag.TAG_STRING);
                    List<String> items = new ArrayList<>(listTag.size());
                    for (int i = 0; i < listTag.size(); i++) {
                        String id = listTag.getString(i).trim().toLowerCase(Locale.ROOT);
                        if (!id.isEmpty()) {
                            items.add(id);
                        }
                    }
                    if (items.isEmpty()) {
                        player.displayClientMessage(
                                Component.translatable("message.maidoverdrive.wand.chest_filter_paste_empty")
                                        .withStyle(ChatFormatting.YELLOW),
                                true);
                    } else {
                        ChestFilterSavedData.get(serverLevel).setFilter(serverLevel, pos, items);
                        level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.1f);
                        player.displayClientMessage(
                                Component.translatable("message.maidoverdrive.wand.chest_filter_pasted",
                                        items.size(), pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.GREEN),
                                true);
                    }
                }
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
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
        String bindTarget = getBindTarget(stack);

        if (TARGET_CHEST_FILTER.equals(bindTarget)) {
            return InteractionResult.PASS;
        }

        if (!level.isClientSide) {
            CompoundTag tag = stack.getOrCreateTag();
            String currentDim = level.dimension().location().toString();

            // Quarry corner marking mode
            if (TARGET_QUARRY.equals(bindTarget)) {
                clearSupersededModeData(tag, MODE_QUARRY);
                tag.putString(TAG_MODE, MODE_QUARRY);
                boolean dimMismatch = tag.contains(TAG_DIM, Tag.TAG_STRING) && !currentDim.equals(tag.getString(TAG_DIM));
                if (!tag.getBoolean(TAG_HAS_C1) || tag.getBoolean(TAG_HAS_C2) || dimMismatch) {
                    tag.putString(TAG_DIM, currentDim);
                    tag.putInt(TAG_C1_X, pos.getX());
                    tag.putInt(TAG_C1_Y, pos.getY());
                    tag.putInt(TAG_C1_Z, pos.getZ());
                    tag.putBoolean(TAG_HAS_C1, true);
                    tag.putBoolean(TAG_HAS_C2, false);
                    player.displayClientMessage(
                            Component.translatable("message.maidoverdrive.wand.quarry_c1",
                                    pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.GREEN),
                            true);
                } else {
                    tag.putInt(TAG_C2_X, pos.getX());
                    tag.putInt(TAG_C2_Y, pos.getY());
                    tag.putInt(TAG_C2_Z, pos.getZ());
                    tag.putBoolean(TAG_HAS_C2, true);
                    player.displayClientMessage(
                            Component.translatable("message.maidoverdrive.wand.quarry_c2",
                                    pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.GREEN),
                            true);
                }
                return InteractionResult.SUCCESS;
            }

            BlockEntity be = level.getBlockEntity(pos);
            boolean isContainer = MaidChestHelper.isStorageContainer(be);
            if (isContainer) {
                clearSupersededModeData(tag, MODE_CHEST);
                tag.putString(TAG_MODE, MODE_CHEST);
                tag.putString(TAG_DIM, currentDim);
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
                    clearSupersededModeData(tag, MODE_BLOCK);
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

        BlockFilterData current = maid.getOrCreateData(OverdriveTaskDataKeys.BLOCK_FILTER, BlockFilterData.createDefault());

        // Shift + Right-Click Maid: Copy Maid Config onto the wand!
        if (player.isShiftKeyDown()) {
            CompoundTag tag = stack.getOrCreateTag();
            Optional<Tag> encoded = BlockFilterData.CODEC.encodeStart(NbtOps.INSTANCE, current).result();
            if (encoded.isPresent() && encoded.get() instanceof CompoundTag cfgTag) {
                clearSupersededModeData(tag, MODE_CONFIG);
                tag.putString(TAG_MODE, MODE_CONFIG);
                tag.put(TAG_COPIED_CONFIG, cfgTag);
                tag.putString(TAG_COPIED_FROM, maid.getDisplayName().getString());
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.config_copied",
                                maid.getDisplayName()).withStyle(ChatFormatting.LIGHT_PURPLE),
                        true);
                return InteractionResult.CONSUME;
            }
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
        String bindTarget = getBindTarget(stack);

        // Paste Copied Maid Config
        if (MODE_CONFIG.equals(mode) && tag.contains(TAG_COPIED_CONFIG, Tag.TAG_COMPOUND)) {
            Optional<BlockFilterData> decoded = BlockFilterData.CODEC
                    .parse(NbtOps.INSTANCE, tag.getCompound(TAG_COPIED_CONFIG))
                    .result();
            if (decoded.isPresent()) {
                boolean includeChests = MaidOverdriveConfig.COPY_CONFIG_INCLUDES_CHEST.get();
                BlockFilterData pasted = current.copyFrom(decoded.get(), includeChests);
                maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, pasted);
                BlockFilterHelper.syncHomeRadius(maid);
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.config_pasted",
                                maid.getDisplayName()).withStyle(ChatFormatting.LIGHT_PURPLE),
                        true);
                return InteractionResult.CONSUME;
            }
            return InteractionResult.FAIL;
        }

        // Apply Quarry Corners to Strip-Miner Maid
        if (MODE_QUARRY.equals(mode)) {
            if (!tag.getBoolean(TAG_HAS_C1) || !tag.getBoolean(TAG_HAS_C2)) {
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.quarry_incomplete")
                                .withStyle(ChatFormatting.YELLOW),
                        true);
                return InteractionResult.CONSUME;
            }
            if (isWrongDimension(tag, maid.level())) {
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.wrong_dimension", maid.getDisplayName())
                                .withStyle(ChatFormatting.RED),
                        true);
                return InteractionResult.CONSUME;
            }
            BlockPos c1 = new BlockPos(tag.getInt(TAG_C1_X), tag.getInt(TAG_C1_Y), tag.getInt(TAG_C1_Z));
            BlockPos c2 = new BlockPos(tag.getInt(TAG_C2_X), tag.getInt(TAG_C2_Y), tag.getInt(TAG_C2_Z));
            StripMinerConfig updatedSm = current.getStripMinerConfig().withCorners(Optional.of(c1), Optional.of(c2));
            maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, current.withStripMinerConfig(updatedSm));
            player.displayClientMessage(
                    Component.translatable("message.maidoverdrive.wand.quarry_linked",
                            maid.getDisplayName()).withStyle(ChatFormatting.GREEN),
                    true);
            return InteractionResult.CONSUME;
        }

        // Link Chest (Primary / Overflow-Output / Sorter Output)
        if (MODE_CHEST.equals(mode)) {
            if (isWrongDimension(tag, maid.level())) {
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.wrong_dimension", maid.getDisplayName())
                                .withStyle(ChatFormatting.RED),
                        true);
                return InteractionResult.CONSUME;
            }
            BlockPos chestPos = new BlockPos(tag.getInt(TAG_CHEST_X), tag.getInt(TAG_CHEST_Y), tag.getInt(TAG_CHEST_Z));

            // Sorter maid: first chest = Input Chest, additional chests (or Overflow mode) = Output Chests
            if (maid.getTask() instanceof TaskSorter) {
                if (TARGET_OVERFLOW.equals(bindTarget)
                        || (current.getLinkedChest().isPresent() && !current.getLinkedChest().get().equals(chestPos))) {
                    List<SorterOutputEntry> outputs = new ArrayList<>(current.getSorterOutputs());
                    boolean removed = outputs.removeIf(e -> e.pos().equals(chestPos));
                    if (removed) {
                        maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, current.withSorterOutputs(outputs));
                        player.displayClientMessage(
                                Component.translatable("message.maidoverdrive.wand.sorter_output_removed",
                                        chestPos.getX(), chestPos.getY(), chestPos.getZ(), maid.getDisplayName())
                                        .withStyle(ChatFormatting.GOLD),
                                true);
                    } else {
                        int max = MaidOverdriveConfig.SORTER_MAX_OUTPUT_CHESTS.get();
                        if (outputs.size() >= max) {
                            player.displayClientMessage(
                                    Component.translatable("message.maidoverdrive.wand.sorter_output_full", max)
                                            .withStyle(ChatFormatting.RED),
                                    true);
                        } else {
                            outputs.add(new SorterOutputEntry(chestPos, ""));
                            maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, current.withSorterOutputs(outputs));
                            player.displayClientMessage(
                                    Component.translatable("message.maidoverdrive.wand.sorter_output_added",
                                            chestPos.getX(), chestPos.getY(), chestPos.getZ(), maid.getDisplayName())
                                            .withStyle(ChatFormatting.GREEN),
                                    true);
                        }
                    }
                    return InteractionResult.CONSUME;
                }
            }

            // Secondary Overflow / Output Chest mode
            if (TARGET_OVERFLOW.equals(bindTarget)) {
                maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, current.withOverflowChest(Optional.of(chestPos)));
                player.displayClientMessage(
                        Component.translatable("message.maidoverdrive.wand.overflow_linked",
                                chestPos.getX(), chestPos.getY(), chestPos.getZ(), maid.getDisplayName())
                                .withStyle(ChatFormatting.GOLD),
                        true);
                return InteractionResult.CONSUME;
            }

            // Default: Primary / Input Chest
            maid.setAndSyncData(OverdriveTaskDataKeys.BLOCK_FILTER, current.withLinkedChest(Optional.of(chestPos)));
            player.displayClientMessage(
                    Component.translatable("message.maidoverdrive.wand.chest_linked",
                            chestPos.getX(), chestPos.getY(), chestPos.getZ(), maid.getDisplayName())
                            .withStyle(ChatFormatting.AQUA),
                    true);
            return InteractionResult.CONSUME;
        }

        // Toggle Block Filter Entry
        if (MODE_BLOCK.equals(mode)) {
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
            } else if (list.size() >= BlockFilterData.MAX_ENTRIES) {
                player.displayClientMessage(
                        Component.translatable("gui.maidoverdrive.picker.tooltip.limit_reached")
                                .withStyle(ChatFormatting.RED),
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
        String bindTarget = getBindTarget(stack);
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.mode." + bindTarget)
                .withStyle(ChatFormatting.LIGHT_PURPLE));

        CompoundTag tag = stack.getTag();
        if (tag != null) {
            if (tag.contains(TAG_COPIED_CHEST_FILTER, Tag.TAG_LIST)) {
                int filterCount = tag.getList(TAG_COPIED_CHEST_FILTER, Tag.TAG_STRING).size();
                if (filterCount > 0) {
                    tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.chest_filter_copied",
                            filterCount).withStyle(ChatFormatting.GREEN));
                }
            }
            String mode = tag.getString(TAG_MODE);
            if (MODE_CHEST.equals(mode)) {
                tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.chest",
                        tag.getInt(TAG_CHEST_X), tag.getInt(TAG_CHEST_Y), tag.getInt(TAG_CHEST_Z))
                        .withStyle(ChatFormatting.AQUA));
            } else if (MODE_BLOCK.equals(mode)) {
                tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.block",
                        tag.getString(TAG_BLOCK_ID)).withStyle(ChatFormatting.GREEN));
            } else if (MODE_QUARRY.equals(mode) && tag.getBoolean(TAG_HAS_C1)) {
                if (tag.getBoolean(TAG_HAS_C2)) {
                    tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.quarry_both",
                            tag.getInt(TAG_C1_X), tag.getInt(TAG_C1_Y), tag.getInt(TAG_C1_Z),
                            tag.getInt(TAG_C2_X), tag.getInt(TAG_C2_Y), tag.getInt(TAG_C2_Z))
                            .withStyle(ChatFormatting.GREEN));
                } else {
                    tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.quarry_one",
                            tag.getInt(TAG_C1_X), tag.getInt(TAG_C1_Y), tag.getInt(TAG_C1_Z))
                            .withStyle(ChatFormatting.YELLOW));
                }
            } else if (MODE_CONFIG.equals(mode)) {
                tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.config",
                        tag.getString(TAG_COPIED_FROM)).withStyle(ChatFormatting.LIGHT_PURPLE));
            }
        }
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.help1").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.help2").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.help3").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.help4").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.help5").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.help6").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("item.maidoverdrive.binding_wand.tooltip.help7").withStyle(ChatFormatting.AQUA));
    }
}
