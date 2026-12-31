package com.maidoverdrive.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;

import java.util.*;

/**
 * Per-maid persistent & synced configuration for Maid Overdrive tasks.
 * Stores an independent TaskFilterProfile per task UID, with separate
 * whitelist and blacklist entry lists so switching tasks or modes never leaks selections.
 */
public class BlockFilterData {

    public static class TaskFilterProfile {
        public static final Codec<TaskFilterProfile> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.optionalFieldOf("whitelist", true).forGetter(TaskFilterProfile::isWhitelist),
                Codec.BOOL.optionalFieldOf("vein_mode", true).forGetter(TaskFilterProfile::isVeinMode),
                Codec.BOOL.optionalFieldOf("auto_replant", true).forGetter(TaskFilterProfile::isAutoReplant),
                Codec.STRING.listOf().optionalFieldOf("whitelist_entries", List.of()).forGetter(TaskFilterProfile::getWhitelistEntries),
                Codec.STRING.listOf().optionalFieldOf("blacklist_entries", List.of()).forGetter(TaskFilterProfile::getBlacklistEntries)
        ).apply(instance, TaskFilterProfile::new));

        private final boolean whitelist;
        private final boolean veinMode;
        private final boolean autoReplant;
        private final List<String> whitelistEntries;
        private final List<String> blacklistEntries;

        public TaskFilterProfile(boolean whitelist, boolean veinMode, boolean autoReplant,
                                 List<String> whitelistEntries, List<String> blacklistEntries) {
            this.whitelist = whitelist;
            this.veinMode = veinMode;
            this.autoReplant = autoReplant;
            this.whitelistEntries = new ArrayList<>(whitelistEntries);
            this.blacklistEntries = new ArrayList<>(blacklistEntries);
        }

        public static TaskFilterProfile createDefault() {
            return new TaskFilterProfile(true, true, true, List.of(), List.of());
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

        public List<String> getWhitelistEntries() {
            return whitelistEntries;
        }

        public List<String> getBlacklistEntries() {
            return blacklistEntries;
        }

        public List<String> getActiveEntries() {
            return whitelist ? whitelistEntries : blacklistEntries;
        }

        public TaskFilterProfile withWhitelist(boolean newWhitelist) {
            return new TaskFilterProfile(newWhitelist, veinMode, autoReplant, whitelistEntries, blacklistEntries);
        }

        public TaskFilterProfile withVeinMode(boolean newVeinMode) {
            return new TaskFilterProfile(whitelist, newVeinMode, autoReplant, whitelistEntries, blacklistEntries);
        }

        public TaskFilterProfile withAutoReplant(boolean newAutoReplant) {
            return new TaskFilterProfile(whitelist, veinMode, newAutoReplant, whitelistEntries, blacklistEntries);
        }

        public TaskFilterProfile withActiveEntries(List<String> newEntries) {
            if (whitelist) {
                return new TaskFilterProfile(true, veinMode, autoReplant, newEntries, blacklistEntries);
            } else {
                return new TaskFilterProfile(false, veinMode, autoReplant, whitelistEntries, newEntries);
            }
        }
    }

    public static final Codec<BlockFilterData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.unboundedMap(Codec.STRING, TaskFilterProfile.CODEC)
                    .optionalFieldOf("profiles", Map.of())
                    .forGetter(BlockFilterData::getProfiles),
            BlockPos.CODEC.optionalFieldOf("linked_chest").forGetter(BlockFilterData::getLinkedChest)
    ).apply(instance, BlockFilterData::new));

    private final Map<String, TaskFilterProfile> profiles;
    private final Optional<BlockPos> linkedChest;

    public BlockFilterData(Map<String, TaskFilterProfile> profiles, Optional<BlockPos> linkedChest) {
        this.profiles = new LinkedHashMap<>(profiles);
        this.linkedChest = linkedChest;
    }

    public static BlockFilterData createDefault() {
        return new BlockFilterData(Map.of(), Optional.empty());
    }

    public Map<String, TaskFilterProfile> getProfiles() {
        return profiles;
    }

    public TaskFilterProfile getProfile(String taskId) {
        return profiles.getOrDefault(taskId, TaskFilterProfile.createDefault());
    }

    public BlockFilterData withProfile(String taskId, TaskFilterProfile profile) {
        Map<String, TaskFilterProfile> next = new LinkedHashMap<>(this.profiles);
        next.put(taskId, profile);
        return new BlockFilterData(next, this.linkedChest);
    }

    public Optional<BlockPos> getLinkedChest() {
        return linkedChest;
    }

    public BlockFilterData withLinkedChest(Optional<BlockPos> newChest) {
        return new BlockFilterData(this.profiles, newChest);
    }
}
