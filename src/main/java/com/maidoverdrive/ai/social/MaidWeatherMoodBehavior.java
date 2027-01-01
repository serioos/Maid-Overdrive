package com.maidoverdrive.ai.social;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.MaidPersonality;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.util.MaidAiPerformanceTracker;
import com.maidoverdrive.util.MaidSpeechHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;

/**
 * Lightweight ambient weather reactions:
 * - During thunderstorms, Gentle & Social maids seek roofed shelter and remark on the storm.
 * - Diligent maids grumble about working in the rain.
 * Strictly throttled and paused beyond LOD_COSMETIC_DISTANCE.
 */
public class MaidWeatherMoodBehavior extends Behavior<EntityMaid> {
    private int checkCooldown = 120;

    public MaidWeatherMoodBehavior() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 80);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (!MaidOverdriveConfig.ENABLE_SOCIAL_SYSTEMS.get()
                || !MaidOverdriveConfig.ENABLE_WEATHER_REACTIONS.get()) {
            return false;
        }
        if (checkCooldown > 0) {
            checkCooldown--;
            return false;
        }
        checkCooldown = 1200 + maid.getRandom().nextInt(1200);
        if (!level.isRaining() && !level.isThundering()) {
            return false;
        }
        if (maid.isMaidInSittingPose() || !MaidAiPerformanceTracker.isWithinCosmeticLod(level, maid)) {
            return false;
        }
        return level.canSeeSky(maid.blockPosition());
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        MaidPersonality p = MaidSocialData.getPersonality(maid);
        if (level.isThundering() && p.seeksStormShelter()) {
            MaidSpeechHelper.ambient(maid, "dialogue.maidoverdrive.weather.storm." + p.getId());
            BlockPos shelter = findNearbyRoofedPos(level, maid.blockPosition(), 10);
            if (shelter != null) {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, shelter, 0.7f, 1);
            }
        } else if (level.isRaining()) {
            MaidSpeechHelper.ambient(maid, "dialogue.maidoverdrive.weather.rain." + p.getId());
        }
    }

    private static BlockPos findNearbyRoofedPos(ServerLevel level, BlockPos origin, int radius) {
        // Sample a small deterministic ring rather than scanning full 3D volume
        for (int r = 2; r <= radius; r += 2) {
            for (int dx = -r; dx <= r; dx += r) {
                for (int dz = -r; dz <= r; dz += r) {
                    BlockPos pos = origin.offset(dx, 0, dz);
                    if (!level.canSeeSky(pos)
                            && !level.getBlockState(pos).blocksMotion()
                            && !level.getBlockState(pos.above()).blocksMotion()
                            && level.getBlockState(pos.below()).blocksMotion()) {
                        return pos;
                    }
                }
            }
        }
        return null;
    }
}
