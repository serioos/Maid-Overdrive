package com.maidoverdrive.block;

import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Non-ticking BlockEntity for the Incinerator block.
 * Uses Minecraft's scheduled block ticks (level.scheduleTick) instead of a per-tick BE ticker,
 * providing a configurable 10-second undo buffer and high-value item protection at zero idle TPS cost.
 */
public class IncineratorBlockEntity extends BlockEntity {
    public static final int MAX_BUFFER = 16;

    public record QueuedBurn(ItemStack stack, long burnAtTick) {}

    private final List<QueuedBurn> undoBuffer = new ArrayList<>();
    private final Set<ResourceLocation> preserveFilter = new HashSet<>();

    public IncineratorBlockEntity(BlockPos pos, BlockState state) {
        super(MaidOverdriveMod.INCINERATOR_BE.get(), pos, state);
    }

    /**
     * Returns true if the item is protected by high-value safety rules or the user's preserve filter.
     */
    public boolean isPreservedOrProtected(ItemStack stack) {
        if (stack.isEmpty()) return false;
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id != null && preserveFilter.contains(id)) {
            return true;
        }
        if (MaidOverdriveConfig.INCINERATOR_PROTECT_VALUABLE_ITEMS.get()) {
            return isValuableItem(stack);
        }
        return false;
    }

    public static boolean isValuableItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.isEnchanted()) return true;
        if (stack.getRarity() != Rarity.COMMON) return true;
        if (stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof ShulkerBoxBlock) {
            return true;
        }
        return stack.is(Items.NETHER_STAR)
                || stack.is(Items.TOTEM_OF_UNDYING)
                || stack.is(Items.ELYTRA)
                || stack.is(Items.BEACON)
                || stack.is(Items.DRAGON_EGG)
                || stack.is(Items.DIAMOND)
                || stack.is(Items.NETHERITE_INGOT)
                || stack.is(Items.NETHERITE_SCRAP)
                || stack.is(Items.ANCIENT_DEBRIS);
    }

    public boolean togglePreserveItem(ItemStack stack) {
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id == null) return false;
        boolean added;
        if (preserveFilter.contains(id)) {
            preserveFilter.remove(id);
            added = false;
        } else {
            if (preserveFilter.size() < 32) {
                preserveFilter.add(id);
            }
            added = true;
        }
        setChanged();
        return added;
    }

    /**
     * Queues an item for incineration after the configured undo delay.
     * Returns false if the item is protected/preserved or the undo buffer is full.
     */
    public boolean queueForIncineration(ServerLevel level, ItemStack stack) {
        if (stack.isEmpty() || isPreservedOrProtected(stack)) {
            return false;
        }
        if (undoBuffer.size() >= MAX_BUFFER) {
            processDueBurns(level);
            if (undoBuffer.size() >= MAX_BUFFER) {
                return false;
            }
        }
        int delayTicks = Math.max(0, MaidOverdriveConfig.INCINERATOR_UNDO_SECONDS.get()) * 20;
        long burnAt = level.getGameTime() + delayTicks;
        if (delayTicks == 0) {
            spawnBurnEffects(level);
            return true;
        }
        undoBuffer.add(new QueuedBurn(stack.copy(), burnAt));
        setChanged();
        level.scheduleTick(worldPosition, getBlockState().getBlock(), Math.max(20, delayTicks));
        return true;
    }

    /**
     * Retrieves the most recently queued item from the undo buffer before it burns.
     */
    public ItemStack undoLast() {
        if (undoBuffer.isEmpty()) return ItemStack.EMPTY;
        QueuedBurn removed = undoBuffer.remove(undoBuffer.size() - 1);
        setChanged();
        return removed.stack();
    }

    public int getBufferSize() {
        return undoBuffer.size();
    }

    /**
     * Called from IncineratorBlock#tick when a scheduled tick fires.
     */
    public void processDueBurns(ServerLevel level) {
        if (undoBuffer.isEmpty()) return;
        long now = level.getGameTime();
        boolean burnedAny = false;
        long nextEarliest = Long.MAX_VALUE;

        Iterator<QueuedBurn> it = undoBuffer.iterator();
        while (it.hasNext()) {
            QueuedBurn qb = it.next();
            if (now >= qb.burnAtTick()) {
                it.remove();
                burnedAny = true;
            } else {
                nextEarliest = Math.min(nextEarliest, qb.burnAtTick());
            }
        }

        if (burnedAny) {
            spawnBurnEffects(level);
            setChanged();
        }
        if (!undoBuffer.isEmpty() && nextEarliest < Long.MAX_VALUE) {
            int delay = (int) Math.max(20L, nextEarliest - now);
            level.scheduleTick(worldPosition, getBlockState().getBlock(), delay);
        }
    }

    private void spawnBurnEffects(ServerLevel level) {
        level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.35f, 1.3f);
        level.sendParticles(ParticleTypes.SMOKE,
                worldPosition.getX() + 0.5, worldPosition.getY() + 1.05, worldPosition.getZ() + 0.5,
                6, 0.18, 0.1, 0.18, 0.02);
        level.sendParticles(ParticleTypes.FLAME,
                worldPosition.getX() + 0.5, worldPosition.getY() + 0.95, worldPosition.getZ() + 0.5,
                3, 0.12, 0.05, 0.12, 0.01);
    }

    public void dropUndoBuffer() {
        if (level == null || level.isClientSide) return;
        for (QueuedBurn qb : undoBuffer) {
            if (!qb.stack().isEmpty()) {
                Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, qb.stack());
            }
        }
        undoBuffer.clear();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ListTag filterList = new ListTag();
        for (ResourceLocation id : preserveFilter) {
            filterList.add(StringTag.valueOf(id.toString()));
        }
        tag.put("PreserveFilter", filterList);

        ListTag bufList = new ListTag();
        for (QueuedBurn qb : undoBuffer) {
            CompoundTag entry = new CompoundTag();
            entry.put("Item", qb.stack().save(new CompoundTag()));
            entry.putLong("BurnAt", qb.burnAtTick());
            bufList.add(entry);
        }
        tag.put("UndoBuffer", bufList);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        preserveFilter.clear();
        if (tag.contains("PreserveFilter", Tag.TAG_LIST)) {
            ListTag list = tag.getList("PreserveFilter", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                ResourceLocation rl = ResourceLocation.tryParse(list.getString(i));
                if (rl != null) preserveFilter.add(rl);
            }
        }
        undoBuffer.clear();
        if (tag.contains("UndoBuffer", Tag.TAG_LIST)) {
            ListTag list = tag.getList("UndoBuffer", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                ItemStack s = ItemStack.of(entry.getCompound("Item"));
                long burnAt = entry.getLong("BurnAt");
                if (!s.isEmpty()) {
                    undoBuffer.add(new QueuedBurn(s, burnAt));
                }
            }
        }
    }
}
