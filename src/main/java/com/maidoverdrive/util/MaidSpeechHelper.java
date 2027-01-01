package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.IChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.implement.EmojiChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.implement.TextChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.ai.social.MaidSocialGossipBehavior;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.MaidPersonality;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.event.CleanerLitterEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Wrapper around Touhou Little Maid's native ChatBubbleManager.
 *
 * TLM's default text bubble lasts 15 seconds and up to five can stack, which turns chatter into
 * an unreadable wall. So every line from Maid Overdrive (1) replaces that maid's previous bubble
 * and (2) stays up for a time based on its length. Unprompted chatter goes through
 * {@link #ambient}, which also keeps a household from talking over itself.
 */
public final class MaidSpeechHelper {
    public static final ResourceLocation EMOJI_HEART =
            new ResourceLocation("touhou_little_maid", "textures/chat_bubble/maid_emoji/emoji_01.png");
    public static final ResourceLocation EMOJI_HAPPY =
            new ResourceLocation("touhou_little_maid", "textures/chat_bubble/maid_emoji/emoji_03.png");
    public static final ResourceLocation EMOJI_ANGRY =
            new ResourceLocation("touhou_little_maid", "textures/chat_bubble/maid_emoji/emoji_07.png");
    public static final ResourceLocation EMOJI_SURPRISE =
            new ResourceLocation("touhou_little_maid", "textures/chat_bubble/maid_emoji/emoji_09.png");

    /** Minimum quiet time between two unprompted lines from one owner's household. */
    private static final long HOUSEHOLD_QUIET_TICKS = 100L;

    private static final Map<UUID, List<Long>> OWN_BUBBLES = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> HOUSEHOLD_QUIET_UNTIL = new ConcurrentHashMap<>();

    /** How long a person needs to notice and read a line, in ticks. */
    public static int readingTicks(Component text) {
        String s = text.getString();
        // An unresolved key (no server-side translation) tells us nothing about the length
        int length = s.startsWith("dialogue.") ? 60 : s.length();
        double pace = MaidOverdriveConfig.SPEECH_READING_PACE.get();
        return (int) (Math.max(60, Math.min(180, 40 + length * 1.4)) * pace);
    }

    /** A direct line (reaction to something that just happened). Returns its reading time. */
    public static int say(EntityMaid maid, Component text) {
        if (maid == null || maid.level().isClientSide || text == null) return 0;
        clear(maid);
        int ticks = readingTicks(text);
        long id = maid.getChatBubbleManager().addChatBubble(TextChatBubbleData.create(
                ticks + 10, text, IChatBubbleData.TYPE_1, IChatBubbleData.DEFAULT_PRIORITY));
        remember(maid, id);
        return ticks;
    }

    public static int sayKey(EntityMaid maid, String langKey, Object... args) {
        return say(maid, Component.translatable(langKey, args));
    }

    /**
     * Unprompted chatter (weather, status grumbles, chores). Silently dropped if the maid is in a
     * tea party or tantrum, or her household spoke very recently.
     */
    public static boolean ambient(EntityMaid maid, String langKey, Object... args) {
        if (maid == null || maid.level().isClientSide) return false;
        if (MaidSocialGossipBehavior.isInActiveTeaParty(maid) || CleanerLitterEvents.hasTantrum(maid.getUUID())) {
            return false;
        }
        UUID household = maid.getOwnerUUID() != null ? maid.getOwnerUUID() : maid.getUUID();
        long now = maid.level().getGameTime();
        Long until = HOUSEHOLD_QUIET_UNTIL.get(household);
        // "until - now" can only be large if the game clock was reset (new world in the same session)
        if (until != null && now < until && until - now < 1200L) return false;
        int ticks = sayKey(maid, langKey, args);
        HOUSEHOLD_QUIET_UNTIL.put(household, now + ticks + HOUSEHOLD_QUIET_TICKS);
        return true;
    }

    /** Adds an emoji alongside whatever she is saying; it is removed with her next line. */
    public static void showEmoji(EntityMaid maid, ResourceLocation emojiTexture) {
        if (maid == null || maid.level().isClientSide) return;
        EmojiChatBubbleData data = emojiTexture != null
                ? new EmojiChatBubbleData(emojiTexture)
                : EmojiChatBubbleData.create();
        remember(maid, maid.getChatBubbleManager().addChatBubble(data));
    }

    /** Removes the bubbles this mod put above the maid (never TLM's own or other addons'). */
    public static void clear(EntityMaid maid) {
        List<Long> ids = OWN_BUBBLES.remove(maid.getUUID());
        if (ids == null) return;
        for (long id : ids) {
            if (maid.getChatBubbleManager().getChatBubble(id) != null) {
                maid.getChatBubbleManager().removeChatBubble(id);
            }
        }
    }

    private static void remember(EntityMaid maid, long id) {
        if (id < 0) return;
        if (OWN_BUBBLES.size() > 512) OWN_BUBBLES.clear();
        OWN_BUBBLES.computeIfAbsent(maid.getUUID(), k -> new ArrayList<>()).add(id);
    }

    public static void sayPersonalityStatusAlert(EntityMaid maid, MaidStatus status) {
        if (maid == null || status == null || status == MaidStatus.NONE) return;
        MaidPersonality p = MaidSocialData.getPersonality(maid);
        ambient(maid, "dialogue.maidoverdrive.status." + p.getId() + "." + status.name().toLowerCase());
    }

    private MaidSpeechHelper() {}
}
