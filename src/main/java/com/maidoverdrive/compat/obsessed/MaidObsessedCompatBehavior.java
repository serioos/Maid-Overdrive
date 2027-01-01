package com.maidoverdrive.compat.obsessed;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.ai.social.MaidSocialGossipBehavior;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.HouseholdSavedData;
import com.maidoverdrive.data.MaidPersonality;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.util.MaidAiPerformanceTracker;
import com.maidoverdrive.util.MaidSpeechHelper;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;

import java.util.List;

/**
 * Optional cross-mod social & protective behavior for "the_obsessed".
 * Stays completely dormant when the_obsessed is absent, disabled, outside cosmetic LOD,
 * or when MapVariables.obsessed_exists == 0.
 */
public class MaidObsessedCompatBehavior extends Behavior<EntityMaid> {
    private int nextCheckTick = 0;
    private long lastMoodNudgeTick = -3000L;
    private long lastChronicleTick = -12000L;

    public MaidObsessedCompatBehavior() {
        super(ImmutableMap.of(), 40);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (!ObsessedCompatBridge.isEnabled()) return false;
        if (!MaidOverdriveConfig.ENABLE_SOCIAL_SYSTEMS.get()) return false;
        if (maid.isSleeping() || maid.tickCount < nextCheckTick) return false;
        if (MaidSocialGossipBehavior.isInActiveTeaParty(maid)) return false;
        nextCheckTick = maid.tickCount + 60;

        if (!MaidAiPerformanceTracker.isWithinCosmeticLod(level, maid)) return false;
        if (!ObsessedCompatBridge.isObsessedActiveInWorld(level)) return false;

        List<LivingEntity> nearby = level.getEntitiesOfClass(LivingEntity.class,
                maid.getBoundingBox().inflate(20.0),
                e -> e != maid && e.isAlive() && ObsessedCompatBridge.classifyEntity(e) != ObsessedCompatBridge.ObsessedDisposition.NONE);

        if (nearby.isEmpty()) return false;

        LivingEntity target = nearby.get(0);
        ObsessedCompatBridge.ObsessedDisposition disp = ObsessedCompatBridge.classifyEntity(target);
        MaidPersonality personality = MaidSocialData.getPersonality(maid);
        long now = level.getGameTime();

        maid.getLookControl().setLookAt(target, 30.0f, 30.0f);
        // One line, then keep quiet for a while: 20s when he is dangerous, a minute otherwise
        nextCheckTick = maid.tickCount
                + (disp == ObsessedCompatBridge.ObsessedDisposition.HOSTILE ? 400 : 1200);

        if (disp == ObsessedCompatBridge.ObsessedDisposition.HOSTILE) {
            if (MaidSpeechHelper.ambient(maid, "dialogue.maidoverdrive.obsessed.hostile." + personality.getId())) {
                MaidSpeechHelper.showEmoji(maid, MaidSpeechHelper.EMOJI_ANGRY);
            }
            maid.swing(InteractionHand.MAIN_HAND);
            if (now - lastChronicleTick > 12000L) {
                lastChronicleTick = now;
                HouseholdSavedData.get(level).addChronicleEntry(now, "compat",
                        maid.getName().getString() + " stood guard when The Obsessed turned hostile.");
            }
        } else if (disp == ObsessedCompatBridge.ObsessedDisposition.STALKING) {
            if (MaidSpeechHelper.ambient(maid, "dialogue.maidoverdrive.obsessed.stalking." + personality.getId())) {
                MaidSpeechHelper.showEmoji(maid, MaidSpeechHelper.EMOJI_SURPRISE);
            }
        } else if (disp == ObsessedCompatBridge.ObsessedDisposition.FRIENDLY) {
            if (MaidSpeechHelper.ambient(maid, "dialogue.maidoverdrive.obsessed.friendly." + personality.getId())) {
                MaidSpeechHelper.showEmoji(maid, MaidSpeechHelper.EMOJI_HEART);
            }
            level.sendParticles(ParticleTypes.HEART,
                    target.getX(), target.getY() + target.getBbHeight() + 0.3, target.getZ(),
                    3, 0.25, 0.2, 0.25, 0.01);

            if (now - lastMoodNudgeTick > 2400L && maid.getOwner() instanceof ServerPlayer owner) {
                lastMoodNudgeTick = now;
                ObsessedCompatBridge.nudgePlayerMood(owner, 1.0);
                if (now - lastChronicleTick > 12000L) {
                    lastChronicleTick = now;
                    HouseholdSavedData.get(level).addChronicleEntry(now, "compat",
                            maid.getName().getString() + " chatted warmly with The Obsessed and lifted their mood.");
                }
            }
        }

        // One-shot reaction handled cleanly in checkExtraStartConditions
        return false;
    }
}
