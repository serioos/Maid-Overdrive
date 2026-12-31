package com.maidoverdrive.data;

import com.maidoverdrive.config.MaidOverdriveConfig;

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
 * Per-maid persistent & synced configuration for all Maid Overdrive tasks.
 * Stores per-task block filter profiles, primary & overflow chest links, Home Mode work radius,
 * Strip-Miner quarry corners & tunnel settings, Rancher caps & butcher toggle, Sorter output
 * chests & rules, Crafter recipes (up to 3), Trader desired trade items, and Auto-Attack toggle.
 */
public class BlockFilterData {
    public static final int MAX_WORK_RADIUS = 48;
    public static final int MAX_SORTER_OUTPUTS = 32;
    public static final int MAX_CRAFTER_RECIPES = 6;
    public static final int MAX_TRADER_TARGETS = 16;
    public static final int MAX_ENTRIES = 256;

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

        public boolean isWhitelist() { return whitelist; }
        public boolean isVeinMode() { return veinMode; }
        public boolean isAutoReplant() { return autoReplant; }
        public List<String> getWhitelistEntries() { return whitelistEntries; }
        public List<String> getBlacklistEntries() { return blacklistEntries; }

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

    /**
     * Per-maid configuration for Strip-Miner (3x3 Tunnel or Marked Quarry Area).
     * tunnelDirection: 0=North, 1=East, 2=South, 3=West.
     */
    public record StripMinerConfig(
            Optional<BlockPos> corner1,
            Optional<BlockPos> corner2,
            int tunnelDirection,
            boolean bridgeHazards,
            boolean quarryMode,
            Optional<BlockPos> tunnelOrigin
    ) {
        public StripMinerConfig(Optional<BlockPos> corner1,
                                Optional<BlockPos> corner2,
                                int tunnelDirection,
                                boolean bridgeHazards,
                                boolean quarryMode) {
            this(corner1, corner2, tunnelDirection, bridgeHazards, quarryMode, Optional.empty());
        }

        public static final Codec<StripMinerConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockPos.CODEC.optionalFieldOf("corner1").forGetter(StripMinerConfig::corner1),
                BlockPos.CODEC.optionalFieldOf("corner2").forGetter(StripMinerConfig::corner2),
                Codec.INT.optionalFieldOf("tunnel_direction", 0).forGetter(StripMinerConfig::tunnelDirection),
                Codec.BOOL.optionalFieldOf("bridge_hazards", true).forGetter(StripMinerConfig::bridgeHazards),
                Codec.BOOL.optionalFieldOf("quarry_mode", false).forGetter(StripMinerConfig::quarryMode),
                BlockPos.CODEC.optionalFieldOf("tunnel_origin").forGetter(StripMinerConfig::tunnelOrigin)
        ).apply(instance, StripMinerConfig::new));

        public static StripMinerConfig createDefault() {
            boolean bridge = true;
            try {
                bridge = MaidOverdriveConfig.STRIP_MINER_DEFAULT_BRIDGE.get();
            } catch (IllegalStateException ignored) {}
            return new StripMinerConfig(Optional.empty(), Optional.empty(), 0, bridge, false, Optional.empty());
        }

        public boolean hasMarkedArea() {
            return corner1.isPresent() && corner2.isPresent();
        }

        public StripMinerConfig withCorners(Optional<BlockPos> c1, Optional<BlockPos> c2) {
            boolean qm = c1.isPresent() && c2.isPresent();
            return new StripMinerConfig(c1, c2, tunnelDirection, bridgeHazards, qm, Optional.empty());
        }

        public StripMinerConfig withTunnelDirection(int dir) {
            return new StripMinerConfig(corner1, corner2, Math.floorMod(dir, 4), bridgeHazards, quarryMode, Optional.empty());
        }

        public StripMinerConfig withBridgeHazards(boolean bridge) {
            return new StripMinerConfig(corner1, corner2, tunnelDirection, bridge, quarryMode, tunnelOrigin);
        }

        public StripMinerConfig withQuarryMode(boolean quarry) {
            return new StripMinerConfig(corner1, corner2, tunnelDirection, bridgeHazards, quarry, Optional.empty());
        }

        public StripMinerConfig withTunnelOrigin(Optional<BlockPos> origin) {
            return new StripMinerConfig(corner1, corner2, tunnelDirection, bridgeHazards, quarryMode,
                    origin != null ? origin : Optional.empty());
        }
    }

    /**
     * Per-maid configuration for Rancher (Breeder / Shearer / Milker / Butcher).
     */
    public record RancherConfig(
            int mobCap,
            int keepCount,
            boolean butcherMode,
            boolean shearSheep,
            boolean milkCows
    ) {
        public static final Codec<RancherConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.optionalFieldOf("mob_cap", 12).forGetter(RancherConfig::mobCap),
                Codec.INT.optionalFieldOf("keep_count", 4).forGetter(RancherConfig::keepCount),
                Codec.BOOL.optionalFieldOf("butcher_mode", false).forGetter(RancherConfig::butcherMode),
                Codec.BOOL.optionalFieldOf("shear_sheep", true).forGetter(RancherConfig::shearSheep),
                Codec.BOOL.optionalFieldOf("milk_cows", true).forGetter(RancherConfig::milkCows)
        ).apply(instance, RancherConfig::new));

        public static RancherConfig createDefault() {
            int mobCap = 12;
            int keepCount = 4;
            boolean butcherMode = false;
            try {
                mobCap = Math.max(4, Math.min(64, MaidOverdriveConfig.RANCHER_DEFAULT_MOB_CAP.get()));
                keepCount = Math.max(2, Math.min(Math.min(32, mobCap), MaidOverdriveConfig.RANCHER_DEFAULT_KEEP_COUNT.get()));
                butcherMode = MaidOverdriveConfig.RANCHER_DEFAULT_BUTCHER_MODE.get();
            } catch (IllegalStateException ignored) {}
            return new RancherConfig(mobCap, keepCount, butcherMode, true, true);
        }

        public RancherConfig withMobCap(int newCap) {
            int clamped = Math.max(4, Math.min(64, newCap));
            return new RancherConfig(clamped, Math.min(keepCount, clamped), butcherMode, shearSheep, milkCows);
        }

        public RancherConfig withKeepCount(int newKeep) {
            int clamped = Math.max(2, Math.min(Math.min(32, mobCap), newKeep));
            return new RancherConfig(mobCap, clamped, butcherMode, shearSheep, milkCows);
        }

        public RancherConfig withButcherMode(boolean butcher) {
            return new RancherConfig(mobCap, keepCount, butcher, shearSheep, milkCows);
        }

        public RancherConfig withShearSheep(boolean shear) {
            return new RancherConfig(mobCap, keepCount, butcherMode, shear, milkCows);
        }

        public RancherConfig withMilkCows(boolean milk) {
            return new RancherConfig(mobCap, keepCount, butcherMode, shearSheep, milk);
        }
    }

    /**
     * A single output chest entry for a Sorter maid.
     * filter: empty = auto-match items already inside chest;
     *         "@modid" = match mod namespace;
     *         "#namespace:tag" = match item tag;
     *         "namespace:item" = match specific item ID (comma-separated allowed).
     */
    public record SorterOutputEntry(BlockPos pos, String filter) {
        public static final Codec<SorterOutputEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockPos.CODEC.fieldOf("pos").forGetter(SorterOutputEntry::pos),
                Codec.STRING.optionalFieldOf("filter", "").forGetter(SorterOutputEntry::filter)
        ).apply(instance, SorterOutputEntry::new));

        public SorterOutputEntry withFilter(String newFilter) {
            return new SorterOutputEntry(pos, newFilter == null ? "" : newFilter.trim());
        }
    }

    public static final Codec<BlockFilterData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.unboundedMap(Codec.STRING, TaskFilterProfile.CODEC)
                    .optionalFieldOf("profiles", Map.of())
                    .forGetter(BlockFilterData::getProfiles),
            BlockPos.CODEC.optionalFieldOf("linked_chest").forGetter(BlockFilterData::getLinkedChest),
            Codec.BOOL.optionalFieldOf("auto_deposit", true).forGetter(BlockFilterData::isAutoDeposit),
            Codec.INT.optionalFieldOf("work_radius", 0).forGetter(BlockFilterData::getWorkRadius),
            BlockPos.CODEC.optionalFieldOf("overflow_chest").forGetter(BlockFilterData::getOverflowChest),
            Codec.BOOL.optionalFieldOf("use_adjacent_overflow", true).forGetter(BlockFilterData::isUseAdjacentOverflow),
            StripMinerConfig.CODEC.optionalFieldOf("strip_miner")
                    .forGetter(d -> Optional.ofNullable(d.getStripMinerConfig())),
            RancherConfig.CODEC.optionalFieldOf("rancher")
                    .forGetter(d -> Optional.ofNullable(d.getRancherConfig())),
            SorterOutputEntry.CODEC.listOf().optionalFieldOf("sorter_outputs", List.of())
                    .forGetter(BlockFilterData::getSorterOutputs),
            Codec.STRING.listOf().optionalFieldOf("crafter_recipes", List.of())
                    .forGetter(BlockFilterData::getCrafterRecipes),
            Codec.STRING.listOf().optionalFieldOf("trader_targets", List.of())
                    .forGetter(BlockFilterData::getTraderTargets),
            Codec.BOOL.optionalFieldOf("auto_attack", false).forGetter(BlockFilterData::isAutoAttack)
    ).apply(instance, (profiles, linkedChest, autoDeposit, workRadius, overflowChest, useAdjacentOverflow,
                       stripMinerOpt, rancherOpt, sorterOutputs, crafterRecipes, traderTargets, autoAttack) ->
            new BlockFilterData(profiles, linkedChest, autoDeposit, workRadius, overflowChest, useAdjacentOverflow,
                    stripMinerOpt.orElseGet(StripMinerConfig::createDefault),
                    rancherOpt.orElseGet(RancherConfig::createDefault),
                    sorterOutputs, crafterRecipes, traderTargets, autoAttack)));

    private final Map<String, TaskFilterProfile> profiles;
    private final Optional<BlockPos> linkedChest;
    private final boolean autoDeposit;
    private final int workRadius;
    private final Optional<BlockPos> overflowChest;
    private final boolean useAdjacentOverflow;
    private final StripMinerConfig stripMinerConfig;
    private final RancherConfig rancherConfig;
    private final List<SorterOutputEntry> sorterOutputs;
    private final List<String> crafterRecipes;
    private final List<String> traderTargets;
    private final boolean autoAttack;

    public BlockFilterData(Map<String, TaskFilterProfile> profiles, Optional<BlockPos> linkedChest) {
        this(profiles, linkedChest, true, 0);
    }

    public BlockFilterData(Map<String, TaskFilterProfile> profiles, Optional<BlockPos> linkedChest, boolean autoDeposit) {
        this(profiles, linkedChest, autoDeposit, 0);
    }

    public BlockFilterData(Map<String, TaskFilterProfile> profiles, Optional<BlockPos> linkedChest,
                           boolean autoDeposit, int workRadius) {
        this(profiles, linkedChest, autoDeposit, workRadius, Optional.empty(), true,
                StripMinerConfig.createDefault(), RancherConfig.createDefault(),
                List.of(), List.of(), List.of(), false);
    }

    public BlockFilterData(Map<String, TaskFilterProfile> profiles,
                           Optional<BlockPos> linkedChest,
                           boolean autoDeposit,
                           int workRadius,
                           Optional<BlockPos> overflowChest,
                           boolean useAdjacentOverflow,
                           StripMinerConfig stripMinerConfig,
                           RancherConfig rancherConfig,
                           List<SorterOutputEntry> sorterOutputs,
                           List<String> crafterRecipes,
                           List<String> traderTargets) {
        this(profiles, linkedChest, autoDeposit, workRadius, overflowChest, useAdjacentOverflow,
                stripMinerConfig, rancherConfig, sorterOutputs, crafterRecipes, traderTargets, false);
    }

    public BlockFilterData(Map<String, TaskFilterProfile> profiles,
                           Optional<BlockPos> linkedChest,
                           boolean autoDeposit,
                           int workRadius,
                           Optional<BlockPos> overflowChest,
                           boolean useAdjacentOverflow,
                           StripMinerConfig stripMinerConfig,
                           RancherConfig rancherConfig,
                           List<SorterOutputEntry> sorterOutputs,
                           List<String> crafterRecipes,
                           List<String> traderTargets,
                           boolean autoAttack) {
        this.profiles = new LinkedHashMap<>(profiles);
        this.linkedChest = linkedChest != null ? linkedChest : Optional.empty();
        this.autoDeposit = autoDeposit;
        this.workRadius = Math.max(0, Math.min(workRadius, MAX_WORK_RADIUS));
        this.overflowChest = overflowChest != null ? overflowChest : Optional.empty();
        this.useAdjacentOverflow = useAdjacentOverflow;
        this.stripMinerConfig = stripMinerConfig != null ? stripMinerConfig : StripMinerConfig.createDefault();
        this.rancherConfig = rancherConfig != null ? rancherConfig : RancherConfig.createDefault();
        this.sorterOutputs = Collections.unmodifiableList(new ArrayList<>(sorterOutputs != null ? sorterOutputs : List.of()));
        this.crafterRecipes = Collections.unmodifiableList(new ArrayList<>(crafterRecipes != null ? crafterRecipes : List.of()));
        this.traderTargets = Collections.unmodifiableList(new ArrayList<>(traderTargets != null ? traderTargets : List.of()));
        this.autoAttack = autoAttack;
    }

    public static BlockFilterData createDefault() {
        return new BlockFilterData(Map.of(), Optional.empty(), true, 0);
    }

    public Map<String, TaskFilterProfile> getProfiles() { return profiles; }
    public TaskFilterProfile getProfile(String taskId) {
        return profiles.getOrDefault(taskId, TaskFilterProfile.createDefault());
    }
    public Optional<BlockPos> getLinkedChest() { return linkedChest; }
    public boolean isAutoDeposit() { return autoDeposit; }
    public int getWorkRadius() { return workRadius; }
    public Optional<BlockPos> getOverflowChest() { return overflowChest; }
    public boolean isUseAdjacentOverflow() { return useAdjacentOverflow; }
    public StripMinerConfig getStripMinerConfig() { return stripMinerConfig; }
    public RancherConfig getRancherConfig() { return rancherConfig; }
    public List<SorterOutputEntry> getSorterOutputs() { return sorterOutputs; }
    public List<String> getCrafterRecipes() { return crafterRecipes; }
    public List<String> getTraderTargets() { return traderTargets; }
    public boolean isAutoAttack() { return autoAttack; }

    public BlockFilterData withProfile(String taskId, TaskFilterProfile profile) {
        Map<String, TaskFilterProfile> next = new LinkedHashMap<>(this.profiles);
        next.put(taskId, profile);
        return new BlockFilterData(next, linkedChest, autoDeposit, workRadius, overflowChest,
                useAdjacentOverflow, stripMinerConfig, rancherConfig, sorterOutputs, crafterRecipes, traderTargets, autoAttack);
    }

    public BlockFilterData withLinkedChest(Optional<BlockPos> newChest) {
        return new BlockFilterData(profiles, newChest, autoDeposit, workRadius, overflowChest,
                useAdjacentOverflow, stripMinerConfig, rancherConfig, sorterOutputs, crafterRecipes, traderTargets, autoAttack);
    }

    public BlockFilterData withAutoDeposit(boolean newAutoDeposit) {
        return new BlockFilterData(profiles, linkedChest, newAutoDeposit, workRadius, overflowChest,
                useAdjacentOverflow, stripMinerConfig, rancherConfig, sorterOutputs, crafterRecipes, traderTargets, autoAttack);
    }

    public BlockFilterData withWorkRadius(int newWorkRadius) {
        return new BlockFilterData(profiles, linkedChest, autoDeposit, newWorkRadius, overflowChest,
                useAdjacentOverflow, stripMinerConfig, rancherConfig, sorterOutputs, crafterRecipes, traderTargets, autoAttack);
    }

    public BlockFilterData withOverflowChest(Optional<BlockPos> newOverflow) {
        return new BlockFilterData(profiles, linkedChest, autoDeposit, workRadius, newOverflow,
                useAdjacentOverflow, stripMinerConfig, rancherConfig, sorterOutputs, crafterRecipes, traderTargets, autoAttack);
    }

    public BlockFilterData withUseAdjacentOverflow(boolean adjacent) {
        return new BlockFilterData(profiles, linkedChest, autoDeposit, workRadius, overflowChest,
                adjacent, stripMinerConfig, rancherConfig, sorterOutputs, crafterRecipes, traderTargets, autoAttack);
    }

    public BlockFilterData withStripMinerConfig(StripMinerConfig cfg) {
        return new BlockFilterData(profiles, linkedChest, autoDeposit, workRadius, overflowChest,
                useAdjacentOverflow, cfg, rancherConfig, sorterOutputs, crafterRecipes, traderTargets, autoAttack);
    }

    public BlockFilterData withRancherConfig(RancherConfig cfg) {
        return new BlockFilterData(profiles, linkedChest, autoDeposit, workRadius, overflowChest,
                useAdjacentOverflow, stripMinerConfig, cfg, sorterOutputs, crafterRecipes, traderTargets, autoAttack);
    }

    public BlockFilterData withSorterOutputs(List<SorterOutputEntry> outputs) {
        return new BlockFilterData(profiles, linkedChest, autoDeposit, workRadius, overflowChest,
                useAdjacentOverflow, stripMinerConfig, rancherConfig, outputs, crafterRecipes, traderTargets, autoAttack);
    }

    public BlockFilterData withCrafterRecipes(List<String> recipes) {
        return new BlockFilterData(profiles, linkedChest, autoDeposit, workRadius, overflowChest,
                useAdjacentOverflow, stripMinerConfig, rancherConfig, sorterOutputs, recipes, traderTargets, autoAttack);
    }

    public BlockFilterData withTraderTargets(List<String> targets) {
        return new BlockFilterData(profiles, linkedChest, autoDeposit, workRadius, overflowChest,
                useAdjacentOverflow, stripMinerConfig, rancherConfig, sorterOutputs, crafterRecipes, targets, autoAttack);
    }

    public BlockFilterData withAutoAttack(boolean newAutoAttack) {
        return new BlockFilterData(profiles, linkedChest, autoDeposit, workRadius, overflowChest,
                useAdjacentOverflow, stripMinerConfig, rancherConfig, sorterOutputs, crafterRecipes, traderTargets, newAutoAttack);
    }

    /**
     * Copies settings from another maid's BlockFilterData onto this maid, optionally preserving
     * this maid's own chest links if includeChests is false.
     */
    public BlockFilterData copyFrom(BlockFilterData source, boolean includeChests) {
        return new BlockFilterData(
                source.getProfiles(),
                includeChests ? source.getLinkedChest() : this.linkedChest,
                source.isAutoDeposit(),
                source.getWorkRadius(),
                includeChests ? source.getOverflowChest() : this.overflowChest,
                source.isUseAdjacentOverflow(),
                includeChests ? source.getStripMinerConfig()
                        : this.stripMinerConfig
                                .withTunnelDirection(source.getStripMinerConfig().tunnelDirection())
                                .withBridgeHazards(source.getStripMinerConfig().bridgeHazards()),
                source.getRancherConfig(),
                includeChests ? source.getSorterOutputs() : this.sorterOutputs,
                source.getCrafterRecipes(),
                source.getTraderTargets(),
                source.isAutoAttack()
        );
    }
}
