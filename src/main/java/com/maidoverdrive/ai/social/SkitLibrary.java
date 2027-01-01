package com.maidoverdrive.ai.social;

import com.maidoverdrive.data.MaidPersonality;

import java.util.ArrayList;
import java.util.List;

/**
 * Every tea-time conversation, as short scripts. Line N of skit X lives at
 * {@code dialogue.maidoverdrive.skit.X.N}; {@code speakers} says who reads each line
 * (A = lead, B = second, C = third). To add a skit: one add(...) here plus its lang lines.
 */
public final class SkitLibrary {

    public enum Category { PUBLIC, SECRET, SOLO, DEATH, CRAVING }

    public record Skit(String id, Category category, String speakers, MaidPersonality lead, int minFavor) {
        public String key(int line) {
            return "dialogue.maidoverdrive.skit." + id + "." + (line + 1);
        }

        public int cast() {
            return speakers.indexOf('C') >= 0 ? 3 : speakers.indexOf('B') >= 0 ? 2 : 1;
        }
    }

    private static final List<Skit> ALL = new ArrayList<>();

    private static void add(String id, Category category, String speakers, MaidPersonality lead, int minFavor) {
        ALL.add(new Skit(id, category, speakers, lead, minFavor));
    }

    static {
        add("chest_crime", Category.PUBLIC, "ABABA", null, 0);
        add("sleep", Category.PUBLIC, "ABAB", null, 0);
        add("architecture", Category.PUBLIC, "ABABA", null, 0);
        add("hoard", Category.PUBLIC, "ABAB", null, 0);
        add("torches", Category.PUBLIC, "ABAB", null, 0);
        add("cooking", Category.PUBLIC, "ABAB", null, 0);
        add("tea_blend", Category.PUBLIC, "ABAB", null, 0);
        add("hardest_worker", Category.PUBLIC, "ABABA", null, 0);
        add("door", Category.PUBLIC, "ABAB", null, 0);
        add("dirt_hut", Category.PUBLIC, "ABAB", null, 0);
        add("inventory", Category.PUBLIC, "ABAB", null, 0);
        add("creeper", Category.PUBLIC, "ABABA", null, 0);
        add("cloud", Category.PUBLIC, "ABAB", null, 0);
        add("incident", Category.PUBLIC, "ABABA", null, 0);
        add("three_way", Category.PUBLIC, "ABCBA", null, 0);
        add("vote", Category.PUBLIC, "ABCA", null, 0);
        add("lead_mischief", Category.PUBLIC, "ABABA", MaidPersonality.MISCHIEVOUS, 0);
        add("lead_gentle", Category.PUBLIC, "ABAB", MaidPersonality.GENTLE, 0);
        add("lead_diligent", Category.PUBLIC, "ABAB", MaidPersonality.DILIGENT, 0);
        add("lead_social", Category.PUBLIC, "ABABA", MaidPersonality.SOCIAL, 0);
        add("lead_protective", Category.PUBLIC, "ABAB", MaidPersonality.PROTECTIVE, 0);
        add("lead_tsundere", Category.PUBLIC, "ABABA", MaidPersonality.TSUNDERE, 0);
        add("lead_yandere", Category.PUBLIC, "ABAB", MaidPersonality.YANDERE, 0);
        add("praise_thanks", Category.PUBLIC, "ABABA", null, 2);
        add("praise_home", Category.PUBLIC, "ABAB", null, 2);
        add("s_crush", Category.SECRET, "ABABA", null, 1);
        add("s_sleeping", Category.SECRET, "ABABA", null, 0);
        add("s_vase", Category.SECRET, "ABABA", null, 0);
        add("s_proud", Category.SECRET, "ABABA", null, 0);
        add("s_snack", Category.SECRET, "ABAB", null, 0);
        add("s_miss", Category.SECRET, "ABABA", null, 1);
        add("solo_1", Category.SOLO, "AAA", null, 0);
        add("solo_2", Category.SOLO, "AAA", null, 0);
        add("d_remember", Category.DEATH, "ABAB", null, 0);
        add("d_memorial", Category.DEATH, "ABAB", null, 0);
        add("d_safety", Category.DEATH, "ABAB", null, 0);
        add("d_worry", Category.DEATH, "ABAB", null, 0);
        add("crave_cake", Category.CRAVING, "BA", null, 0);
        add("crave_cookie", Category.CRAVING, "BA", null, 0);
        add("crave_honey", Category.CRAVING, "BA", null, 0);
        add("crave_pie", Category.CRAVING, "BA", null, 0);
        add("crave_apple", Category.CRAVING, "BA", null, 0);
        add("crave_berries", Category.CRAVING, "BA", null, 0);
        add("crave_flowers", Category.CRAVING, "BA", null, 0);
    }

    public static List<Skit> all() {
        return ALL;
    }

    private SkitLibrary() {}
}
