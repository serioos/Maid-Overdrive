package com.maidoverdrive.data;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Compact per-maid NBT storage for Update 2.0 living household & control-center state:
 * - Personality trait
 * - Memory ring buffer (capped at MAX_MEMORIES = 12)
 * - Active hidden craving
 * - Custom Follow Mode wandering radius (0 = TLM default)
 * - Relay/Courier logistics toggle
 * - Pending cooked food request, litter offense escalation, and cooldown timestamps
 */
public class MaidSocialData {
    public static final int MAX_MEMORIES = 12;
    public static final int MAX_FOLLOW_RADIUS = 48;

    public static final Codec<MaidSocialData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.optionalFieldOf("personality", "").forGetter(MaidSocialData::getPersonalityId),
            MaidMemoryEntry.CODEC.listOf().optionalFieldOf("memories", List.of()).forGetter(MaidSocialData::getMemories),
            MaidCraving.CODEC.optionalFieldOf("craving").forGetter(MaidSocialData::getActiveCraving),
            Codec.INT.optionalFieldOf("follow_radius", 0).forGetter(MaidSocialData::getFollowRadius),
            Codec.BOOL.optionalFieldOf("relay_enabled", false).forGetter(MaidSocialData::isRelayEnabled),
            Codec.INT.optionalFieldOf("litter_offenses", 0).forGetter(MaidSocialData::getLitterOffenses),
            Codec.LONG.optionalFieldOf("last_litter_tick", 0L).forGetter(MaidSocialData::getLastLitterTick),
            Codec.BOOL.optionalFieldOf("max_fav_recorded", false).forGetter(MaidSocialData::isMaxFavRecorded),
            Codec.STRING.optionalFieldOf("pending_food_id", "").forGetter(MaidSocialData::getPendingFoodId),
            Codec.LONG.optionalFieldOf("pending_food_ready", 0L).forGetter(MaidSocialData::getPendingFoodReadyTick),
            Codec.LONG.optionalFieldOf("last_tea_buff", 0L).forGetter(MaidSocialData::getLastTeaBuffTick),
            Codec.LONG.optionalFieldOf("last_gift_tick", 0L).forGetter(MaidSocialData::getLastGiftTick)
    ).apply(instance, MaidSocialData::new));

    private final String personalityId;
    private final List<MaidMemoryEntry> memories;
    private final Optional<MaidCraving> activeCraving;
    private final int followRadius;
    private final boolean relayEnabled;
    private final int litterOffenses;
    private final long lastLitterTick;
    private final boolean maxFavRecorded;
    private final String pendingFoodId;
    private final long pendingFoodReadyTick;
    private final long lastTeaBuffTick;
    private final long lastGiftTick;

    public MaidSocialData(String personalityId,
                          List<MaidMemoryEntry> memories,
                          Optional<MaidCraving> activeCraving,
                          int followRadius,
                          boolean relayEnabled,
                          int litterOffenses,
                          long lastLitterTick,
                          boolean maxFavRecorded,
                          String pendingFoodId,
                          long pendingFoodReadyTick,
                          long lastTeaBuffTick,
                          long lastGiftTick) {
        this.personalityId = personalityId != null ? personalityId : "";
        List<MaidMemoryEntry> bounded = new ArrayList<>(memories != null ? memories : List.of());
        while (bounded.size() > MAX_MEMORIES) {
            bounded.remove(0);
        }
        this.memories = Collections.unmodifiableList(bounded);
        this.activeCraving = activeCraving != null ? activeCraving : Optional.empty();
        this.followRadius = Math.max(0, Math.min(followRadius, MAX_FOLLOW_RADIUS));
        this.relayEnabled = relayEnabled;
        this.litterOffenses = Math.max(0, Math.min(litterOffenses, 10));
        this.lastLitterTick = lastLitterTick;
        this.maxFavRecorded = maxFavRecorded;
        this.pendingFoodId = pendingFoodId != null ? pendingFoodId : "";
        this.pendingFoodReadyTick = pendingFoodReadyTick;
        this.lastTeaBuffTick = lastTeaBuffTick;
        this.lastGiftTick = lastGiftTick;
    }

    public static MaidSocialData createDefault() {
        return new MaidSocialData("", List.of(), Optional.empty(), 0, false, 0, 0L, false, "", 0L, 0L, 0L);
    }

    public static MaidSocialData get(EntityMaid maid) {
        if (maid == null || OverdriveTaskDataKeys.SOCIAL_DATA == null) {
            return createDefault();
        }
        MaidSocialData data = maid.getOrCreateData(OverdriveTaskDataKeys.SOCIAL_DATA, createDefault());
        return data != null ? data : createDefault();
    }

    public static void save(EntityMaid maid, MaidSocialData data) {
        if (maid == null || OverdriveTaskDataKeys.SOCIAL_DATA == null || data == null) {
            return;
        }
        maid.setAndSyncData(OverdriveTaskDataKeys.SOCIAL_DATA, data);
    }

    public static MaidPersonality getPersonality(EntityMaid maid) {
        MaidSocialData data = get(maid);
        return MaidPersonality.fromId(data.getPersonalityId(), maid.getUUID());
    }

    public String getPersonalityId() { return personalityId; }
    public List<MaidMemoryEntry> getMemories() { return memories; }
    public Optional<MaidCraving> getActiveCraving() { return activeCraving; }
    public int getFollowRadius() { return followRadius; }
    public boolean isRelayEnabled() { return relayEnabled; }
    public int getLitterOffenses() { return litterOffenses; }
    public long getLastLitterTick() { return lastLitterTick; }
    public boolean isMaxFavRecorded() { return maxFavRecorded; }
    public String getPendingFoodId() { return pendingFoodId; }
    public long getPendingFoodReadyTick() { return pendingFoodReadyTick; }
    public long getLastTeaBuffTick() { return lastTeaBuffTick; }
    public long getLastGiftTick() { return lastGiftTick; }

    public MaidSocialData withPersonality(MaidPersonality p) {
        return new MaidSocialData(p.getId(), memories, activeCraving, followRadius, relayEnabled,
                litterOffenses, lastLitterTick, maxFavRecorded, pendingFoodId, pendingFoodReadyTick, lastTeaBuffTick, lastGiftTick);
    }

    public MaidSocialData addMemory(MaidMemoryEntry entry) {
        List<MaidMemoryEntry> next = new ArrayList<>(memories);
        next.add(entry);
        while (next.size() > MAX_MEMORIES) {
            next.remove(0);
        }
        return new MaidSocialData(personalityId, next, activeCraving, followRadius, relayEnabled,
                litterOffenses, lastLitterTick, maxFavRecorded, pendingFoodId, pendingFoodReadyTick, lastTeaBuffTick, lastGiftTick);
    }

    public MaidSocialData withActiveCraving(Optional<MaidCraving> craving) {
        return new MaidSocialData(personalityId, memories, craving, followRadius, relayEnabled,
                litterOffenses, lastLitterTick, maxFavRecorded, pendingFoodId, pendingFoodReadyTick, lastTeaBuffTick, lastGiftTick);
    }

    public MaidSocialData withFollowRadius(int newFollowRadius) {
        return new MaidSocialData(personalityId, memories, activeCraving, newFollowRadius, relayEnabled,
                litterOffenses, lastLitterTick, maxFavRecorded, pendingFoodId, pendingFoodReadyTick, lastTeaBuffTick, lastGiftTick);
    }

    public MaidSocialData withRelayEnabled(boolean enabled) {
        return new MaidSocialData(personalityId, memories, activeCraving, followRadius, enabled,
                litterOffenses, lastLitterTick, maxFavRecorded, pendingFoodId, pendingFoodReadyTick, lastTeaBuffTick, lastGiftTick);
    }

    public MaidSocialData withLitterOffenses(int offenses, long tick) {
        return new MaidSocialData(personalityId, memories, activeCraving, followRadius, relayEnabled,
                offenses, tick, maxFavRecorded, pendingFoodId, pendingFoodReadyTick, lastTeaBuffTick, lastGiftTick);
    }

    public MaidSocialData withMaxFavRecorded(boolean recorded) {
        return new MaidSocialData(personalityId, memories, activeCraving, followRadius, relayEnabled,
                litterOffenses, lastLitterTick, recorded, pendingFoodId, pendingFoodReadyTick, lastTeaBuffTick, lastGiftTick);
    }

    public MaidSocialData withPendingFood(String itemId, long readyTick) {
        return new MaidSocialData(personalityId, memories, activeCraving, followRadius, relayEnabled,
                litterOffenses, lastLitterTick, maxFavRecorded, itemId, readyTick, lastTeaBuffTick, lastGiftTick);
    }

    public MaidSocialData withLastTeaBuffTick(long tick) {
        return new MaidSocialData(personalityId, memories, activeCraving, followRadius, relayEnabled,
                litterOffenses, lastLitterTick, maxFavRecorded, pendingFoodId, pendingFoodReadyTick, tick, lastGiftTick);
    }

    public MaidSocialData withLastGiftTick(long tick) {
        return new MaidSocialData(personalityId, memories, activeCraving, followRadius, relayEnabled,
                litterOffenses, lastLitterTick, maxFavRecorded, pendingFoodId, pendingFoodReadyTick, lastTeaBuffTick, tick);
    }

    public Optional<MaidMemoryEntry> findLatestMemoryOfType(String type) {
        for (int i = memories.size() - 1; i >= 0; i--) {
            if (type.equals(memories.get(i).type())) {
                return Optional.of(memories.get(i));
            }
        }
        return Optional.empty();
    }
}
