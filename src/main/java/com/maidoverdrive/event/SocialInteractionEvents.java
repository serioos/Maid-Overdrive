package com.maidoverdrive.event;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.*;
import com.maidoverdrive.util.MaidSpeechHelper;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Optional;

/**
 * Event-driven turn-in for Hidden Craving quests (Art of Eavesdropping) and
 * universal Max-Favorability Kiss / Affection reward (model-agnostic).
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SocialInteractionEvents {

    @SubscribeEvent
    public static void onPlayerInteractMaid(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide) return;
        if (!MaidOverdriveConfig.ENABLE_SOCIAL_SYSTEMS.get()) return;
        if (!(event.getTarget() instanceof EntityMaid maid)) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!maid.isOwnedBy(player)) return;

        ItemStack held = player.getItemInHand(event.getHand());
        if (held.isEmpty()) return;

        MaidSocialData social = MaidSocialData.get(maid);
        Optional<MaidCraving> cravingOpt = social.getActiveCraving();
        if (cravingOpt.isEmpty()) return;

        long now = event.getLevel().getGameTime();
        MaidCraving craving = cravingOpt.get();
        if (craving.isExpired(now)) {
            // Silently clear with zero penalty
            MaidSocialData.save(maid, social.withActiveCraving(Optional.empty()));
            return;
        }

        if (!craving.matches(held)) {
            return;
        }

        // Consume 1 item and reward!
        if (!player.getAbilities().instabuild) {
            held.shrink(1);
        }

        boolean quick = craving.isQuickDelivery(now);
        boolean isMaxFav = maid.getFavorabilityManager().getLevel() >= 3;
        int favGain = quick ? 20 : 10;
        maid.getFavorabilityManager().add(favGain);

        ServerLevel serverLevel = (ServerLevel) event.getLevel();
        MaidPersonality personality = MaidSocialData.getPersonality(maid);

        MaidSocialData updated = social
                .withActiveCraving(Optional.empty())
                .addMemory(new MaidMemoryEntry(
                        MaidMemoryEntry.TYPE_CRAVING_FULFILLED,
                        now,
                        held.getHoverName().getString(),
                        quick ? "quick" : "normal"
                ));
        MaidSocialData.save(maid, updated);

        maid.getLookControl().setLookAt(player);
        serverLevel.sendParticles(ParticleTypes.HEART,
                maid.getX(), maid.getY() + maid.getBbHeight() + 0.2, maid.getZ(),
                quick ? 10 : 5, 0.4, 0.4, 0.4, 0.05);

        if (isMaxFav && maid.getRandom().nextFloat() < 0.65f) {
            // Universal Max-Favorability Kiss / Affection Reaction (works on ALL TLM models)
            serverLevel.playSound(null, maid.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME,
                    SoundSource.NEUTRAL, 0.8f, 1.4f);
            serverLevel.sendParticles(ParticleTypes.HEART,
                    (maid.getX() + player.getX()) * 0.5,
                    maid.getY() + maid.getBbHeight() * 0.9,
                    (maid.getZ() + player.getZ()) * 0.5,
                    14, 0.35, 0.35, 0.35, 0.04);
            MaidSpeechHelper.sayKey(maid, "dialogue.maidoverdrive.affection.kiss." + personality.getId(),
                    player.getName().getString());
            MaidSpeechHelper.showEmoji(maid, MaidSpeechHelper.EMOJI_HEART);
            HouseholdSavedData.get(serverLevel).addChronicleEntry(now, "affection",
                    maid.getDisplayName().getString() + " shared a special affection moment with " + player.getName().getString() + "!");
        } else {
            serverLevel.playSound(null, maid.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP,
                    SoundSource.NEUTRAL, 0.6f, 1.2f);
            MaidSpeechHelper.sayKey(maid,
                    quick ? "dialogue.maidoverdrive.craving.fulfilled_quick." + personality.getId()
                          : "dialogue.maidoverdrive.craving.fulfilled." + personality.getId());
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private SocialInteractionEvents() {}
}
