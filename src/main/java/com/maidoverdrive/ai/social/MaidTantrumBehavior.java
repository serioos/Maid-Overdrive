package com.maidoverdrive.ai.social;

import com.github.tartaricacid.touhoulittlemaid.entity.item.EntitySit;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitSounds;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.event.CleanerLitterEvents;
import com.maidoverdrive.network.CameraShakePacket;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.task.TaskCleaner;
import com.maidoverdrive.util.MaidPropHelper;
import com.maidoverdrive.util.MaidSpeechHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

/**
 * The Cleaner loses it. Acts out the {@link CleanerLitterEvents.Tantrum}: shriek, storm over,
 * then scold / smack / broom rampage. She yells in her own TLM sound-pack voice. Every hit is
 * pure theatre: sound, sparks, camera tilt and a ledge-safe shove, never any damage.
 */
public class MaidTantrumBehavior extends Behavior<EntityMaid> {
    private enum Phase { SHRIEK, APPROACH, ATTACK, SCOLD, HUFF }

    private static final double REACH_SQ = 7.8D;

    private Phase phase = Phase.SHRIEK;
    private int phaseTicks = 0;
    private int stage = 1;
    private int hitsLeft = 0;
    private int windup = -1;
    private int hitCooldown = 0;
    private boolean done = false;

    public MaidTantrumBehavior() {
        super(ImmutableMap.of(), 900);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        CleanerLitterEvents.Tantrum t = CleanerLitterEvents.getTantrum(maid.getUUID());
        if (t == null) return false;
        if (!TaskCleaner.UID.equals(maid.getTask().getUid()) || maid.isMaidInSittingPose() || maid.isSleeping()
                || target(level, maid, t) == null) {
            CleanerLitterEvents.endTantrum(maid.getUUID());
            return false;
        }
        return true;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        CleanerLitterEvents.Tantrum t = CleanerLitterEvents.getTantrum(maid.getUUID());
        if (t == null) return;
        t.started = true;
        done = false;
        if (maid.getVehicle() instanceof EntitySit) maid.stopRiding();
        maid.setInSittingPose(false);
        MaidPropHelper.restore(maid); // drop whatever chore prop she was using
        shriek(level, maid, t);
    }

    private static ServerPlayer target(ServerLevel level, EntityMaid maid, CleanerLitterEvents.Tantrum t) {
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(t.playerId);
        if (p == null || !p.isAlive() || p.isSpectator() || p.level() != level) return null;
        if (!TaskCleaner.UID.equals(maid.getTask().getUid())) return null;
        if (CleanerLitterEvents.isAborted(t.playerId, level.getGameTime())) return null;
        if (CleanerLitterEvents.hasHostiles(level, maid)) return null;
        return p;
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        CleanerLitterEvents.Tantrum t = CleanerLitterEvents.getTantrum(maid.getUUID());
        return !done && t != null && target(level, maid, t) != null;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        CleanerLitterEvents.Tantrum t = CleanerLitterEvents.getTantrum(maid.getUUID());
        if (t == null) return;
        ServerPlayer player = target(level, maid, t);
        if (player == null) return;
        phaseTicks++;
        if (hitCooldown > 0) hitCooldown--;

        if (t.redeemed && phase != Phase.HUFF) {
            // He picked it up! Forgiveness, with attitude.
            MaidPropHelper.restore(maid);
            line(maid, "tantrum.forgive." + maid.getRandom().nextInt(2), ChatFormatting.WHITE);
            voice(maid, InitSounds.MAID_ITEM_GET.get(), 1.1f);
            particles(level, ParticleTypes.HAPPY_VILLAGER, maid, 8);
            enter(Phase.HUFF);
            return;
        }
        if (t.escalated && phase != Phase.HUFF) {
            t.escalated = false;
            shriek(level, maid, t);
            return;
        }

        maid.getLookControl().setLookAt(player, 60.0f, 60.0f);
        double distSq = maid.distanceToSqr(player);

        switch (phase) {
            case SHRIEK -> {
                maid.getNavigation().stop();
                maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                if (stage >= 3 && (phaseTicks == 10 || phaseTicks == 20)) maid.getJumpControl().jump();
                if (phaseTicks % 6 == 0) particles(level, ParticleTypes.ANGRY_VILLAGER, maid, 2);
                if (stage >= 3 && phaseTicks % 4 == 0) particles(level, ParticleTypes.LARGE_SMOKE, maid, 4);
                if (phaseTicks >= (stage >= 3 ? 40 : 28)) {
                    if (stage >= 3) {
                        MaidPropHelper.equip(maid, MaidOverdriveMod.MAID_BROOM.get());
                        sound(level, maid, SoundEvents.ARMOR_EQUIP_NETHERITE, 1.0f, 0.8f);
                        particles(level, ParticleTypes.FLAME, maid, 14);
                    }
                    enter(Phase.APPROACH);
                }
            }
            case APPROACH -> {
                chase(maid, player, stage >= 3 ? 1.1f : 0.85f);
                if (distSq <= REACH_SQ) {
                    if (stage == 1) {
                        scold(maid);
                        enter(Phase.SCOLD);
                    } else {
                        hitsLeft = stage == 2 ? 1 : 4;
                        windup = -1;
                        enter(Phase.ATTACK);
                    }
                } else if (distSq > 28.0 * 28.0 || phaseTicks > 240) {
                    giveUp(maid);
                }
            }
            case ATTACK -> {
                if (distSq > REACH_SQ) chase(maid, player, stage >= 3 ? 1.1f : 0.85f);
                if (windup > 0) {
                    windup--;
                } else if (windup == 0) {
                    windup = -1;
                    // Dodging the swing is allowed
                    if (distSq <= REACH_SQ + 3.0D && maid.hasLineOfSight(player)) strike(level, maid, player);
                    else sound(level, maid, SoundEvents.PLAYER_ATTACK_NODAMAGE, 1.0f, 0.8f);
                } else if (hitsLeft > 0 && hitCooldown == 0 && distSq <= REACH_SQ) {
                    windup = hitsLeft == 1 ? 10 : 5;
                    if (hitsLeft == 1 && stage >= 3) maid.getJumpControl().jump();
                }
                if (hitsLeft <= 0 && hitCooldown == 0) {
                    if (stage >= 3) {
                        MaidPropHelper.restore(maid);
                        line(maid, persona(maid, "huff"), ChatFormatting.WHITE);
                        voice(maid, InitSounds.GAME_WIN.get(), 1.0f);
                        enter(Phase.HUFF);
                    } else {
                        scold(maid);
                        enter(Phase.SCOLD);
                    }
                } else if (distSq > 28.0 * 28.0 || phaseTicks > 300) {
                    giveUp(maid);
                }
            }
            case SCOLD -> {
                // Stay in his face, wagging a finger
                if (distSq > REACH_SQ) chase(maid, player, 0.8f);
                if (phaseTicks % 9 == 0 && phaseTicks < 60) maid.swing(InteractionHand.OFF_HAND);
                if (phaseTicks % 15 == 0) particles(level, ParticleTypes.ANGRY_VILLAGER, maid, 1);
                if (phaseTicks >= 100) done = true;
            }
            case HUFF -> {
                maid.getNavigation().stop();
                if (phaseTicks % 12 == 0 && phaseTicks < 48) particles(level, ParticleTypes.CLOUD, maid, 2);
                if (phaseTicks >= 70) done = true;
            }
        }
    }

    private void shriek(ServerLevel level, EntityMaid maid, CleanerLitterEvents.Tantrum t) {
        stage = t.stage;
        windup = -1;
        MaidPropHelper.restore(maid);
        enter(Phase.SHRIEK);
        ChatFormatting color = stage >= 3 ? ChatFormatting.DARK_RED : ChatFormatting.RED;
        line(maid, persona(maid, "spot" + stage + "." + maid.getRandom().nextInt(2)), color);
        MaidSpeechHelper.showEmoji(maid, stage == 1 ? MaidSpeechHelper.EMOJI_SURPRISE : MaidSpeechHelper.EMOJI_ANGRY);
        voice(maid, stage >= 3 ? InitSounds.MAID_FIND_TARGET.get() : InitSounds.MAID_PLAYER.get(),
                stage >= 3 ? 1.15f : 1.05f);
        maid.getJumpControl().jump();
        particles(level, ParticleTypes.ANGRY_VILLAGER, maid, 4 + stage * 2);
    }

    private void scold(EntityMaid maid) {
        line(maid, persona(maid, "scold" + Math.min(stage, 2) + "." + maid.getRandom().nextInt(2)), ChatFormatting.RED);
        voice(maid, InitSounds.MAID_PLAYER.get(), 1.0f);
    }

    private void strike(ServerLevel level, EntityMaid maid, ServerPlayer player) {
        boolean finisher = stage >= 3 && hitsLeft == 1;
        hitsLeft--;
        hitCooldown = finisher ? 24 : 16;

        maid.swing(InteractionHand.MAIN_HAND, true);
        line(maid, persona(maid, finisher ? "finisher" : "hit." + maid.getRandom().nextInt(3)),
                finisher ? ChatFormatting.DARK_RED : ChatFormatting.RED);
        voice(maid, InitSounds.MAID_ATTACK.get(), finisher ? 1.25f : 1.0f + maid.getRandom().nextFloat() * 0.2f);

        Vec3 at = player.position().add(0, player.getBbHeight() * 0.75, 0);
        sound(level, player, SoundEvents.PLAYER_ATTACK_KNOCKBACK, 1.0f, 0.9f);
        sound(level, player, SoundEvents.PLAYER_ATTACK_CRIT, 1.0f, finisher ? 0.7f : 1.1f);
        level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, finisher ? 40 : 16, 0.3, 0.3, 0.3, 0.5);
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, at.x, at.y - 0.4, at.z, 1, 0, 0, 0, 0);
        if (finisher) {
            level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.FIREWORK, at.x, at.y + 0.4, at.z, 20, 0.2, 0.2, 0.2, 0.15);
            sound(level, player, SoundEvents.GENERIC_EXPLODE, 0.35f, 1.6f);
            sound(level, player, SoundEvents.ANVIL_LAND, 0.4f, 1.5f);
        }

        float tilt = finisher ? 22.0f : stage >= 3 ? 12.0f : 9.0f;
        OverdriveNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new CameraShakePacket(tilt, finisher ? 22 : 12));
        player.displayClientMessage(Component.translatable(
                        "message.maidoverdrive.tantrum." + (finisher ? "finisher" : "bonk"))
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), true);
        shove(level, maid, player, finisher ? 0.9 : 0.4);
    }

    /** Knockback without damage, skipped if it could carry the master off a ledge or into fire. */
    private static void shove(ServerLevel level, EntityMaid maid, ServerPlayer player, double power) {
        if (player.isPassenger()) return;
        Vec3 away = new Vec3(player.getX() - maid.getX(), 0, player.getZ() - maid.getZ());
        if (away.lengthSqr() < 1.0E-4) return;
        away = away.normalize();
        int reach = power > 0.5 ? 5 : 3;
        for (int step = 1; step <= reach; step++) {
            BlockPos feet = BlockPos.containing(player.getX() + away.x * step, player.getY() + 0.1,
                    player.getZ() + away.z * step);
            if (dangerous(level, feet) || dangerous(level, feet.below())) return;
            boolean floor = level.getBlockState(feet.below()).blocksMotion()
                    || level.getBlockState(feet.below(2)).blocksMotion()
                    || level.getBlockState(feet).blocksMotion();
            if (!floor) return;
        }
        player.knockback(power, -away.x, -away.z);
        player.hurtMarked = true;
    }

    private static boolean dangerous(ServerLevel level, BlockPos pos) {
        return level.getFluidState(pos).is(FluidTags.LAVA)
                || level.getBlockState(pos).is(Blocks.FIRE)
                || level.getBlockState(pos).is(Blocks.SOUL_FIRE)
                || level.getBlockState(pos).is(Blocks.MAGMA_BLOCK)
                || level.getBlockState(pos).is(Blocks.CACTUS)
                || level.getBlockState(pos).is(Blocks.CAMPFIRE);
    }

    private void giveUp(EntityMaid maid) {
        MaidPropHelper.restore(maid);
        line(maid, "tantrum.escaped", ChatFormatting.RED);
        voice(maid, InitSounds.GAME_LOST.get(), 1.0f);
        enter(Phase.HUFF);
    }

    private void enter(Phase next) {
        phase = next;
        phaseTicks = 0;
    }

    private static void chase(EntityMaid maid, LivingEntity player, float speed) {
        BehaviorUtils.setWalkAndLookTargetMemories(maid, player, speed, 1);
    }

    private static String persona(EntityMaid maid, String key) {
        return "tantrum." + MaidSocialData.getPersonality(maid).getId() + "." + key;
    }

    private static void line(EntityMaid maid, String key, ChatFormatting color) {
        MaidSpeechHelper.say(maid, Component.translatable("dialogue.maidoverdrive." + key).withStyle(color));
    }

    private static void voice(EntityMaid maid, SoundEvent sound, float pitch) {
        maid.playSound(sound, 1.0f, pitch);
    }

    private static void sound(ServerLevel level, LivingEntity at, SoundEvent sound, float volume, float pitch) {
        level.playSound(null, at.blockPosition(), sound, SoundSource.NEUTRAL, volume, pitch);
    }

    private static void particles(ServerLevel level, ParticleOptions type, EntityMaid maid, int count) {
        level.sendParticles(type, maid.getX(), maid.getY() + maid.getBbHeight() + 0.1, maid.getZ(),
                count, 0.3, 0.15, 0.3, 0.02);
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        MaidPropHelper.restore(maid);
        CleanerLitterEvents.endTantrum(maid.getUUID());
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }
}
