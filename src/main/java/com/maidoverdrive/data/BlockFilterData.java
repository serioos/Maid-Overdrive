package com.maidoverdrive.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Per-maid persistent & synced configuration for Maid Overdrive tasks:
 * block whitelist/blacklist, vein/tree/cluster toggle, sapling replant toggle,
 * and an optional linked chest position (used for Chef source/output & gathering drop-off).
 */
public class BlockFilterData {
    public static final Codec<BlockFilterData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("whitelist", true).forGetter(BlockFilterData::isWhitelist),
            Codec.BOOL.optionalFieldOf("vein_mode", true).forGetter(BlockFilterData::isVeinMode),
            Codec.BOOL.optionalFieldOf("auto_replant", true).forGetter(BlockFilterData::isAutoReplant),
            Codec.STRING.listOf().optionalFieldOf("entries", List.of()).forGetter(BlockFilterData::getEntries),
            BlockPos.CODEC.optionalFieldOf("linked_chest").forGetter(BlockFilterData::getLinkedChest)
    ).apply(instance, BlockFilterData::new));

    private final boolean whitelist;
    private final boolean veinMode;
    private final boolean autoReplant;
    private final List<String> entries;
    private final Optional<BlockPos> linkedChest;

    public BlockFilterData(boolean whitelist, boolean veinMode, boolean autoReplant,
                           List<String> entries, Optional<BlockPos> linkedChest) {
        this.whitelist = whitelist;
        this.veinMode = veinMode;
        this.autoReplant = autoReplant;
        this.entries = new ArrayList<>(entries);
        this.linkedChest = linkedChest;
    }

    public static BlockFilterData createDefault() {
        return new BlockFilterData(true, true, true, new ArrayList<>(), Optional.empty());
    }

    public boolean isWhitelist() {
        return whitelist;
    }

    public boolean isVeinMode() {
        return veinMode;
    }

    public boolean isAutoReplant() {
        return autoReplant;
    }

    public List<String> getEntries() {
        return entries;
    }

    public Optional<BlockPos> getLinkedChest() {
        return linkedChest;
    }

    public BlockFilterData withWhitelist(boolean newWhitelist) {
        return new BlockFilterData(newWhitelist, this.veinMode, this.autoReplant, this.entries, this.linkedChest);
    }

    public BlockFilterData withVeinMode(boolean newVeinMode) {
        return new BlockFilterData(this.whitelist, newVeinMode, this.autoReplant, this.entries, this.linkedChest);
    }

    public BlockFilterData withAutoReplant(boolean newAutoReplant) {
        return new BlockFilterData(this.whitelist, this.veinMode, newAutoReplant, this.entries, this.linkedChest);
    }

    public BlockFilterData withEntries(List<String> newEntries) {
        return new BlockFilterData(this.whitelist, this.veinMode, this.autoReplant, newEntries, this.linkedChest);
    }

    public BlockFilterData withLinkedChest(Optional<BlockPos> newChest) {
        return new BlockFilterData(this.whitelist, this.veinMode, this.autoReplant, this.entries, newChest);
    }
}
