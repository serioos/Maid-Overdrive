package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.data.MaidStatus;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;

import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/** Short speech bubbles: why she stopped, and the odd remark while working. */
public final class MaidChatter {
    private static final Map<EntityMaid, Long> LAST_PROBLEM = new WeakHashMap<>();
    private static final Map<EntityMaid, Long> LAST_REMARK = new WeakHashMap<>();

    public static void problem(EntityMaid maid, MaidStatus status) {
        if (status != MaidStatus.NONE && ready(LAST_PROBLEM, maid, 600L)) {
            say(maid, status.name().toLowerCase(Locale.ROOT));
        }
    }

    /** Called as work gets done; speaks now and then, at most every two minutes. */
    public static void working(EntityMaid maid) {
        MaidTrait trait = MaidTrait.of(maid);
        boolean talkative = trait == MaidTrait.CHATTERBOX;
        if (maid.getRandom().nextInt(talkative ? 10 : 20) == 0
                && ready(LAST_REMARK, maid, talkative ? 1200L : 2400L)) {
            if (trait == MaidTrait.CHEERFUL && maid.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.NOTE, maid.getX(), maid.getY() + 1.9D, maid.getZ(),
                        3, 0.3D, 0.1D, 0.3D, 1.0D);
            }
            boolean company = !maid.level().getEntitiesOfClass(EntityMaid.class, maid.getBoundingBox().inflate(6.0D),
                    other -> other != maid && other.getOwnerUUID() != null
                            && other.getOwnerUUID().equals(maid.getOwnerUUID())).isEmpty();
            if (company && maid.getRandom().nextBoolean()) {
                say(maid, "friend" + (1 + maid.getRandom().nextInt(8)));
            } else {
                String kind = maid.level().isNight() ? "night" : "work";
                String mishap = maid.getRandom().nextInt(4) == 0 ? MasterMishaps.remark(maid) : null;
                int lines = kind.equals("night") ? 10 : 10;
                say(maid, mishap != null ? mishap : kind + (1 + maid.getRandom().nextInt(lines)));
            }
        }
    }

    private static boolean ready(Map<EntityMaid, Long> last, EntityMaid maid, long gap) {
        long now = maid.level().getGameTime();
        Long before = last.get(maid);
        if (before != null && now - before < gap) {
            return false;
        }
        last.put(maid, now);
        return true;
    }

    public static void say(EntityMaid maid, String key) {
        if (MaidSettings.chatty(maid)) {
            maid.getChatBubbleManager().addTextChatBubble("chatter.maidoverdrive." + key);
        }
    }

    private MaidChatter() {}
}
