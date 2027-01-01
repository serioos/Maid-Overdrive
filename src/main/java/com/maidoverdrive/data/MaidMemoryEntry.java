package com.maidoverdrive.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * Compact memory entry stored in a maid's bounded ring buffer (MAX_MEMORIES = 12).
 */
public record MaidMemoryEntry(String type, long gameTime, String subject, String detail) {
    public static final String TYPE_MASTER_DEATH = "master_death";
    public static final String TYPE_GIFT_RECEIVED = "gift_received";
    public static final String TYPE_CRAVING_FULFILLED = "craving_fulfilled";
    public static final String TYPE_TIME_TOGETHER = "time_together";
    public static final String TYPE_WORK_MILESTONE = "work_milestone";
    public static final String TYPE_OBSESSED_ENCOUNTER = "obsessed_encounter";
    public static final String TYPE_TEA_PARTY = "tea_party";

    public static final Codec<MaidMemoryEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("type").forGetter(MaidMemoryEntry::type),
            Codec.LONG.optionalFieldOf("time", 0L).forGetter(MaidMemoryEntry::gameTime),
            Codec.STRING.optionalFieldOf("subject", "").forGetter(MaidMemoryEntry::subject),
            Codec.STRING.optionalFieldOf("detail", "").forGetter(MaidMemoryEntry::detail)
    ).apply(instance, MaidMemoryEntry::new));
}
