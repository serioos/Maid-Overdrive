package com.maidoverdrive.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;

/**
 * Per-maid persistent & synced configuration for Maid Overdrive tasks.
 * Stores an independent TaskFilterProfile per task UID, with separate
 * whitelist and blacklist entry lists so switching tasks or modes never leaks selections,
 * plus per-maid chest linking, auto-deposit toggle, and Home Mode work radius.
 */
public class BlockFilterData {
    public static final int MAX_WORK_RADIUS = 48;

    /**
     * Pre-compiled O(1) block and tag matcher cached per TaskFilterProfile so scanning
     * thousands of blocks per tick incurs zero string parsing or registry lookups.
     */
    public static final class CompiledFilter {
        private final Set<Block> exactBlocks;
        private final List<TagKey<Block>> tags;
        private final Set<String> fallbackIds;

        private CompiledFilter(Set<Block> exactBlocks, List<TagKey<Block>> tags, Set<String> fallbackIds) {
            this.exactBlocks = exactBlocks;
            this.tags = tags;
            this.fallbackIds = fallbackIds;
        }

        public static CompiledFilter compile(List<String> entries) {
            if (entries == null || entries.isEmpty()) {
                return new CompiledFilter(Collections.emptySet(), Collections.emptyList(), Collections.emptySet());
            }
            Set<Block> blocks = new HashSet<>();
            List<TagKey<Block>> tagKeys = new ArrayList<>();
            Set<String> fallback = null;

            for (String raw : entries) {
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                String entry = raw.trim().toLowerCase(Locale.ROOT);
                if (entry.startsWith("#")) {
                    ResourceLocation tagLoc = ResourceLocation.tryParse(entry.substring(1));
                    if (tagLoc != null) {
                        tagKeys.add(TagKey.create(Registries.BLOCK, tagLoc));
                    }
                } else {
                    ResourceLocation blockLoc = ResourceLocation.tryParse(entry);
                    if (blockLoc != null && ForgeRegistries.BLOCKS.containsKey(blockLoc)) {
                        Block block = ForgeRegistries.BLOCKS.getValue(blockLoc);
                        if (block != null && block != Blocks.AIR) {
                            blocks.add(block);
                        }
                    } else {
                        if (fallback == null) {
                            fallback = new HashSet<>();
                        }
                        fallback.add(entry);
                    }
                }
            }

            return new CompiledFilter(
                    blocks.isEmpty() ? Collections.emptySet() : blocks,
                    tagKeys.isEmpty() ? Collections.emptyList() : tagKeys,
                    fallback == null ? Collections.emptySet() : fallback
            );
        }

        public boolean matches(BlockState state) {
            Block block = state.getBlock();
            if (!exactBlocks.isEmpty() && exactBlocks.contains(block)) {
                return true;
            }
            if (!tags.isEmpty()) {
                for (int i = 0, len = tags.size(); i < len; i++) {
                    if (state.is(tags.get(i))) {
                        return true;
                    }
                }
            }
            if (!fallbackIds.isEmpty()) {
                ResourceLocation key = ForgeRegistries.BLOCKS.getKey(block);
                if (key != null && fallbackIds.contains(key.toString())) {
                    return true;
                }
            }
            return false;
        }
    }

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
        private transient volatile CompiledFilter cachedActiveFilter;

        public TaskFilterProfile(boolean whitelist, boolean veinMode, boolean autoReplant,
                                 List<String> whitelistEntries, List<String> blacklistEntries) {
            this.whitelist = whitelist;
            this.veinMode = veinMode;
            this.autoReplant = autoReplant;
            this.whitelistEntries = Collections.unmodifiableList(new ArrayList<>(whitelistEntries));
            this.blacklistEntries = Collections.unmodifiableList(new ArrayList<>(blacklistEntries));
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

        public CompiledFilter getCompiledActiveFilter() {
            CompiledFilter compiled = this.cachedActiveFilter;
            if (compiled == null) {
                compiled = CompiledFilter.compile(getActiveEntries());
                this.cachedActiveFilter = compiled;
            }
            return compiled;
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
            BlockPos.CODEC.optionalFieldOf("linked_chest").forGetter(BlockFilterData::getLinkedChest),
            Codec.BOOL.optionalFieldOf("auto_deposit", true).forGetter(BlockFilterData::isAutoDeposit),
            Codec.INT.optionalFieldOf("work_radius", 0).forGetter(BlockFilterData::getWorkRadius)
    ).apply(instance, BlockFilterData::new));

    private final Map<String, TaskFilterProfile> profiles;
    private final Optional<BlockPos> linkedChest;
    private final boolean autoDeposit;
    private final int workRadius;

    public BlockFilterData(Map<String, TaskFilterProfile> profiles, Optional<BlockPos> linkedChest) {
        this(profiles, linkedChest, true, 0);
    }

    public BlockFilterData(Map<String, TaskFilterProfile> profiles, Optional<BlockPos> linkedChest, boolean autoDeposit) {
        this(profiles, linkedChest, autoDeposit, 0);
    }

    public BlockFilterData(Map<String, TaskFilterProfile> profiles, Optional<BlockPos> linkedChest,
                           boolean autoDeposit, int workRadius) {
        this.profiles = new LinkedHashMap<>(profiles);
        this.linkedChest = linkedChest;
        this.autoDeposit = autoDeposit;
        this.workRadius = Math.max(0, Math.min(workRadius, MAX_WORK_RADIUS));
    }

    public static BlockFilterData createDefault() {
        return new BlockFilterData(Map.of(), Optional.empty(), true, 0);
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
        return new BlockFilterData(next, this.linkedChest, this.autoDeposit, this.workRadius);
    }

    public Optional<BlockPos> getLinkedChest() {
        return linkedChest;
    }

    public BlockFilterData withLinkedChest(Optional<BlockPos> newChest) {
        return new BlockFilterData(this.profiles, newChest, this.autoDeposit, this.workRadius);
    }

    public boolean isAutoDeposit() {
        return autoDeposit;
    }

    public BlockFilterData withAutoDeposit(boolean newAutoDeposit) {
        return new BlockFilterData(this.profiles, this.linkedChest, newAutoDeposit, this.workRadius);
    }

    /**
     * Custom Home Mode work radius in blocks (0 = use Touhou Little Maid's default radius).
     */
    public int getWorkRadius() {
        return workRadius;
    }

    public BlockFilterData withWorkRadius(int newWorkRadius) {
        return new BlockFilterData(this.profiles, this.linkedChest, this.autoDeposit, newWorkRadius);
    }
}
