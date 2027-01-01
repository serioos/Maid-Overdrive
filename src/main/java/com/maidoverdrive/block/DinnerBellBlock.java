package com.maidoverdrive.block;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.ai.social.MaidSocialGossipBehavior;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.HouseholdSavedData;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.util.MaidSpeechHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/**
 * Craftable Dinner Bell block: ringing invites nearby Home-Mode maids to gather at the nearest
 * Picnic Mat / Campfire (or the bell), kicks off a seated group Tea Party & gossip session,
 * and grants a balanced Well-Fed / High Morale buff on a per-maid cooldown.
 */
public class DinnerBellBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(4, 0, 4, 12, 10, 12);

    public DinnerBellBlock(Properties properties) {
        super(properties);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
            serverLevel.playSound(null, pos, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 1.5f, 1.15f);
            serverLevel.sendParticles(ParticleTypes.NOTE, pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5,
                    8, 0.4, 0.3, 0.4, 0.05);

            BlockPos gatheringSpot = MaidSocialGossipBehavior.findGatheringSpot(serverLevel, pos, 24).orElse(pos);
            AABB box = new AABB(pos).inflate(48.0D);
            List<EntityMaid> maids = serverLevel.getEntitiesOfClass(EntityMaid.class, box,
                    m -> m.isAlive() && m.isOwnedBy(player) && !m.isMaidInSittingPose() && !m.isSleeping());

            long now = serverLevel.getGameTime();
            long cooldownTicks = MaidOverdriveConfig.DINNER_BELL_COOLDOWN_SECONDS.get() * 20L;
            int buffTicks = MaidOverdriveConfig.DINNER_BELL_BUFF_DURATION_SECONDS.get() * 20;

            int invited = 0;
            for (EntityMaid maid : maids) {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, gatheringSpot, 0.7f, 1);
                MaidSocialData social = MaidSocialData.get(maid);
                if (now - social.getLastTeaBuffTick() >= cooldownTicks) {
                    maid.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, buffTicks, 0, false, true));
                    maid.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, buffTicks, 0, false, true));
                    MaidSocialData.save(maid, social.withLastTeaBuffTick(now));
                }
                invited++;
            }

            // Trigger a seated Picnic Mat / Campfire tea party with the first maid as host
            if (!maids.isEmpty() && MaidOverdriveConfig.ENABLE_SOCIAL_SYSTEMS.get()) {
                MaidSocialGossipBehavior.requestParty(maids.get(0), gatheringSpot, now);
                if (maids.size() == 1) {
                    MaidSpeechHelper.sayKey(maids.get(0), "dialogue.maidoverdrive.dinner_bell.solo");
                }
            }

            if (invited > 0) {
                HouseholdSavedData.get(serverLevel).addActivity(now, player.getName().getString(),
                        "Rang the Dinner Bell (" + invited + " maids gathered for tea)");
            }

            player.displayClientMessage(
                    Component.translatable("message.maidoverdrive.dinner_bell.rung", invited)
                            .withStyle(ChatFormatting.GOLD),
                    true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
