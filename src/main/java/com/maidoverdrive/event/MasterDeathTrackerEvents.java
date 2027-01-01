package com.maidoverdrive.event;

import com.github.tartaricacid.touhoulittlemaid.api.event.MaidFavorabilityLevelChangeEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.HouseholdSavedData;
import com.maidoverdrive.data.MaidMemoryEntry;
import com.maidoverdrive.data.MaidPersonality;
import com.maidoverdrive.data.MaidSocialData;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;

/**
 * Event-driven trackers for:
 * - Master's ridiculous/notable deaths (LivingDeathEvent -> HouseholdSavedData + nearby maid memories)
 * - First-time max favorability milestones (MaidFavorabilityLevelChangeEvent -> Household Chronicle)
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MasterDeathTrackerEvents {

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (!MaidOverdriveConfig.ENABLE_SOCIAL_SYSTEMS.get()) {
            return;
        }

        String damageId = event.getSource().getMsgId();
        if (damageId == null || damageId.isBlank()) {
            damageId = "generic";
        }
        net.minecraft.world.entity.Entity killer = event.getSource().getEntity();
        if (("mob".equals(damageId) || "arrow".equals(damageId)) && killer != null && !(killer instanceof ServerPlayer)) {
            damageId = "mob|" + killer.getType().getDescriptionId();
        }
        ItemStack held = player.getMainHandItem();
        String heldName = held.isEmpty() ? "empty hands" : held.getHoverName().getString();
        Holder<Biome> biomeHolder = level.getBiome(player.blockPosition());
        String biomeName = biomeHolder.unwrapKey()
                .map(k -> k.location().getPath().replace('_', ' '))
                .orElse("the wilderness");

        String snarkyQuote = buildSnarkyDeathQuote(damageId, heldName, player.getName().getString());
        long now = level.getGameTime();

        HouseholdSavedData data = HouseholdSavedData.get(level);
        data.recordMasterDeath(player.getUUID(), new HouseholdSavedData.MasterDeathRecord(
                now, player.getName().getString(), damageId, heldName, biomeName, snarkyQuote
        ));
        data.addChronicleEntry(now, "death",
                player.getName().getString() + " " + com.maidoverdrive.ai.social.DeathPhrases.of(damageId).getString()
                        + " (holding " + heldName + " in " + biomeName + ") — \"" + snarkyQuote + "\"");

        // Record into nearby owned maids' memory ring buffers (zero tick polling)
        AABB box = player.getBoundingBox().inflate(64.0D);
        List<EntityMaid> maids = level.getEntitiesOfClass(EntityMaid.class, box,
                m -> m.isAlive() && m.isOwnedBy(player));
        MaidMemoryEntry mem = new MaidMemoryEntry(
                MaidMemoryEntry.TYPE_MASTER_DEATH, now, damageId, heldName
        );
        for (EntityMaid maid : maids) {
            MaidSocialData social = MaidSocialData.get(maid);
            MaidSocialData.save(maid, social.addMemory(mem));
        }
    }

    @SubscribeEvent
    public static void onFavorabilityLevelChange(MaidFavorabilityLevelChangeEvent event) {
        EntityMaid maid = event.getMaid();
        if (maid == null || !(maid.level() instanceof ServerLevel level)) {
            return;
        }
        int newLevel = event.getNewLevel();
        // TLM max favorability level is 3
        if (newLevel >= 3) {
            MaidSocialData social = MaidSocialData.get(maid);
            if (!social.isMaxFavRecorded()) {
                MaidSocialData.save(maid, social.withMaxFavRecorded(true));
                HouseholdSavedData.get(level).addChronicleEntry(
                        level.getGameTime(),
                        "favorability",
                        maid.getDisplayName().getString() + " (" + MaidSocialData.getPersonality(maid).getId() + ") reached Max Favorability!"
                );
            }
        }
    }

    private static String buildSnarkyDeathQuote(String damageId, String heldName, String playerName) {
        String lower = damageId.toLowerCase();
        if (lower.contains("cactus") || lower.contains("sweetberry")) {
            return "Master lost a duel to a plant while clutching " + heldName + ".";
        }
        if (lower.contains("fall")) {
            return "Gravity remains undefeated against " + playerName + ".";
        }
        if (lower.contains("lava") || lower.contains("fire") || lower.contains("hotfloor")) {
            return "Someone mistook lava for a hot spring again.";
        }
        if (lower.contains("drown")) {
            return "Breathing underwater is still not a feature, Master.";
        }
        if (lower.contains("llama")) {
            return "Defeated by llama spit. We will never let this go.";
        }
        if (lower.contains("freeze")) {
            return "Frozen solid in powdered snow—truly majestic.";
        }
        if (lower.contains("suffocat") || lower.contains("inwall")) {
            return "Tried to phase through solid blocks with " + heldName + ".";
        }
        return "Master met an unforgettable end while holding " + heldName + ".";
    }

    private MasterDeathTrackerEvents() {}
}
