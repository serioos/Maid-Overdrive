package com.maidoverdrive.data;

import com.maidoverdrive.util.MaidChestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

/**
 * Per-dimension persistent storage for chest item filters configured via the Maid Binding Wand
 * (Left-Click any storage container). Sorter maids automatically discover filtered chests within
 * their work radius and sort matching items from their linked input chest into them.
 */
public class ChestFilterSavedData extends SavedData {
    private static final String DATA_NAME = "maidoverdrive_chest_filters";
    private static final String TAG_FILTERS = "ChestFilters";
    private static final String TAG_POS = "Pos";
    private static final String TAG_ITEMS = "Items";

    private final Map<BlockPos, List<String>> filters = new HashMap<>();

    public ChestFilterSavedData() {}

    public static ChestFilterSavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                ChestFilterSavedData::load,
                ChestFilterSavedData::new,
                DATA_NAME
        );
    }

    /**
     * Returns a deterministic canonical BlockPos for a storage container so both halves of a
     * vanilla double chest always map to the same filter key.
     */
    public static BlockPos canonicalPos(Level level, BlockPos pos) {
        if (pos == null) {
            return null;
        }
        Optional<BlockPos> partner = getDoubleChestPartner(level, pos);
        if (partner.isPresent()) {
            BlockPos other = partner.get();
            return pos.compareTo(other) <= 0 ? pos.immutable() : other.immutable();
        }
        return pos.immutable();
    }

    private static Optional<BlockPos> getDoubleChestPartner(Level level, BlockPos pos) {
        if (pos == null || !level.isLoaded(pos)) {
            return Optional.empty();
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)) {
            ChestType type = state.getValue(ChestBlock.TYPE);
            if (type != ChestType.SINGLE) {
                return Optional.of(pos.relative(ChestBlock.getConnectedDirection(state)));
            }
        }
        return Optional.empty();
    }

    public boolean hasAnyFilters() {
        return !filters.isEmpty();
    }

    public List<String> getFilter(Level level, BlockPos pos) {
        if (pos == null || filters.isEmpty()) {
            return List.of();
        }
        BlockPos canonical = canonicalPos(level, pos);
        List<String> found = filters.get(canonical);
        if (found != null && !found.isEmpty()) {
            return found;
        }
        // Fallback: check the clicked pos and its double-chest partner in case a single chest was expanded
        List<String> direct = filters.get(pos);
        if (direct != null && !direct.isEmpty()) {
            return direct;
        }
        Optional<BlockPos> partner = getDoubleChestPartner(level, pos);
        if (partner.isPresent()) {
            List<String> partnerFilter = filters.get(partner.get());
            if (partnerFilter != null && !partnerFilter.isEmpty()) {
                return partnerFilter;
            }
        }
        return List.of();
    }

    public void setFilter(Level level, BlockPos pos, List<String> itemIds) {
        if (pos == null) {
            return;
        }
        BlockPos imm = pos.immutable();
        Optional<BlockPos> partner = getDoubleChestPartner(level, imm);
        BlockPos canonical = canonicalPos(level, imm);

        // Clear any stale entries on either half before writing to canonical
        boolean changed = filters.remove(imm) != null;
        if (partner.isPresent()) {
            changed |= filters.remove(partner.get().immutable()) != null;
        }

        Set<String> normalized = new LinkedHashSet<>();
        if (itemIds != null) {
            for (String raw : itemIds) {
                if (raw == null) continue;
                String id = raw.trim().toLowerCase(Locale.ROOT);
                if (!id.isEmpty()) {
                    normalized.add(id);
                }
            }
        }

        if (!normalized.isEmpty()) {
            filters.put(canonical, Collections.unmodifiableList(new ArrayList<>(normalized)));
            changed = true;
        }

        if (changed) {
            setDirty();
        }
    }

    /**
     * Cleans up or migrates chest filters when a block is broken. If one half of a double chest
     * is broken, any filter stored on the broken half is preserved on the surviving half.
     */
    public void onBlockBroken(ServerLevel level, BlockPos pos) {
        if (pos == null || filters.isEmpty()) {
            return;
        }
        BlockPos imm = pos.immutable();
        Optional<BlockPos> partner = MaidChestHelper.getDoubleChestPartner(level, imm);
        List<String> brokenFilter = filters.remove(imm);
        if (brokenFilter != null) {
            if (partner.isPresent()) {
                BlockPos surviving = partner.get().immutable();
                filters.putIfAbsent(surviving, brokenFilter);
            }
            setDirty();
        }
    }

    public static ChestFilterSavedData load(CompoundTag tag) {
        ChestFilterSavedData data = new ChestFilterSavedData();
        ListTag list = tag.getList(TAG_FILTERS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            if (!entry.contains(TAG_POS, Tag.TAG_LONG)) {
                continue;
            }
            BlockPos pos = BlockPos.of(entry.getLong(TAG_POS));
            ListTag itemsTag = entry.getList(TAG_ITEMS, Tag.TAG_STRING);
            Set<String> items = new LinkedHashSet<>();
            for (int j = 0; j < itemsTag.size(); j++) {
                String id = itemsTag.getString(j).trim().toLowerCase(Locale.ROOT);
                if (!id.isEmpty()) {
                    items.add(id);
                }
            }
            if (!items.isEmpty()) {
                data.filters.put(pos, Collections.unmodifiableList(new ArrayList<>(items)));
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<BlockPos, List<String>> e : filters.entrySet()) {
            List<String> items = e.getValue();
            if (items == null || items.isEmpty()) {
                continue;
            }
            CompoundTag entry = new CompoundTag();
            entry.putLong(TAG_POS, e.getKey().asLong());
            ListTag itemsTag = new ListTag();
            for (String id : items) {
                itemsTag.add(StringTag.valueOf(id));
            }
            entry.put(TAG_ITEMS, itemsTag);
            list.add(entry);
        }
        tag.put(TAG_FILTERS, list);
        return tag;
    }
}
