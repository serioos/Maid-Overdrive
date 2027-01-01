package com.maidoverdrive.ai.social;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.MaidMemoryEntry;
import com.maidoverdrive.data.MaidPersonality;
import com.maidoverdrive.data.MaidSocialData;
import com.maidoverdrive.event.CleanerLitterEvents;
import com.maidoverdrive.network.OpenFoodPickerPacket;
import com.maidoverdrive.network.OverdriveNetwork;
import com.maidoverdrive.util.MaidAiPerformanceTracker;
import com.maidoverdrive.util.MaidSpeechHelper;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * High-favorability reciprocal gestures:
 * 1. Delivers pending cooked food requested via "Let the Maid Cook Something!" once the prep timer finishes.
 * 2. Occasionally approaches her master to offer a personality-flavored survival gift OR ask what they'd like to eat.
 */
public class MaidGiftAndCookBehavior extends Behavior<EntityMaid> {
    private static final Item[] GENTLE_GIFTS = {Items.POPPY, Items.DANDELION, Items.COOKIE, Items.HONEY_BOTTLE, Items.SWEET_BERRIES};
    private static final Item[] MISCHIEVOUS_GIFTS = {Items.SLIME_BALL, Items.COOKIE, Items.CAKE, Items.GLOW_BERRIES, Items.FIREWORK_ROCKET};
    private static final Item[] DILIGENT_GIFTS = {Items.TORCH, Items.BREAD, Items.COAL, Items.IRON_NUGGET, Items.ARROW};
    private static final Item[] PROTECTIVE_GIFTS = {Items.ARROW, Items.COOKED_BEEF, Items.APPLE, Items.TORCH, Items.SHIELD};
    private static final Item[] TSUNDERE_GIFTS = {Items.PUMPKIN_PIE, Items.BAKED_POTATO, Items.ALLIUM, Items.COOKIE, Items.APPLE};

    private int checkCooldown = 160;
    private boolean deliveringPendingFood = false;
    private boolean finished = false;

    public MaidGiftAndCookBehavior() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 160);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (!MaidOverdriveConfig.ENABLE_SOCIAL_SYSTEMS.get()) return false;
        if (maid.isMaidInSittingPose() || maid.isSleeping()) return false;
        if (MaidSocialGossipBehavior.isInActiveTeaParty(maid) || CleanerLitterEvents.hasTantrum(maid.getUUID())) {
            return false;
        }
        if (checkCooldown > 0) {
            checkCooldown--;
            return false;
        }
        checkCooldown = 120;

        LivingEntity owner = maid.getOwner();
        if (!(owner instanceof ServerPlayer player) || !player.isAlive() || player.level() != level) {
            return false;
        }
        if (maid.distanceToSqr(player) > 20.0D * 20.0D) {
            return false;
        }

        MaidSocialData social = MaidSocialData.get(maid);
        long now = level.getGameTime();

        // Priority 1: Deliver ready cooked food!
        if (!social.getPendingFoodId().isEmpty() && now >= social.getPendingFoodReadyTick()) {
            this.deliveringPendingFood = true;
            return true;
        }

        // Priority 2: High-favorability surprise gift or "Let the Maid Cook Something!"
        if (maid.getFavorabilityManager().getLevel() < 2) {
            return false;
        }
        if (!MaidAiPerformanceTracker.isWithinCosmeticLod(level, maid)) {
            return false;
        }
        MaidPersonality p = MaidSocialData.getPersonality(maid);
        long freq = Math.max(1200L, (long) (MaidOverdriveConfig.GIFT_FREQUENCY.get() / Math.max(0.5f, p.getGiftWeight())));
        if (now - social.getLastGiftTick() < freq) {
            return false;
        }
        this.deliveringPendingFood = false;
        return maid.getRandom().nextFloat() < 0.35f;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        finished = false;
        LivingEntity owner = maid.getOwner();
        if (owner != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, owner, 0.7f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        LivingEntity owner = maid.getOwner();
        return !finished && !CleanerLitterEvents.hasTantrum(maid.getUUID())
                && owner instanceof ServerPlayer player && player.isAlive() && maid.distanceToSqr(player) < 24.0D * 24.0D;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        LivingEntity owner = maid.getOwner();
        if (!(owner instanceof ServerPlayer player)) return;
        if (finished) return;
        if (maid.distanceToSqr(player) > 9.0D) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, player, 0.7f, 2);
            return;
        }

        maid.getLookControl().setLookAt(player);
        maid.swing(InteractionHand.MAIN_HAND);
        MaidSocialData social = MaidSocialData.get(maid);
        MaidPersonality p = MaidSocialData.getPersonality(maid);

        if (deliveringPendingFood) {
            ResourceLocation rl = ResourceLocation.tryParse(social.getPendingFoodId());
            Item foodItem = rl != null ? ForgeRegistries.ITEMS.getValue(rl) : Items.BREAD;
            if (foodItem == null || foodItem == Items.AIR) foodItem = Items.BREAD;
            ItemStack meal = new ItemStack(foodItem, 1);
            if (!player.getInventory().add(meal)) {
                player.drop(meal, false);
            }
            MaidSocialData.save(maid, social.withPendingFood("", 0L)
                    .addMemory(new MaidMemoryEntry(MaidMemoryEntry.TYPE_GIFT_RECEIVED, gameTime,
                            meal.getHoverName().getString(), "cooked_meal")));
            MaidSpeechHelper.sayKey(maid, "dialogue.maidoverdrive.cook.delivered." + p.getId(), meal.getHoverName());
            level.sendParticles(ParticleTypes.HEART, maid.getX(), maid.getY() + 1.4, maid.getZ(), 5, 0.3, 0.3, 0.3, 0.02);
            maid.playSound(SoundEvents.ITEM_PICKUP, 0.6f, 1.2f);
            deliveringPendingFood = false;
            finished = true;
            return;
        }

        // Update cooldown immediately
        MaidSocialData.save(maid, social.withLastGiftTick(gameTime));

        // 40% chance to offer "Let the Maid Cook Something!" menu; 60% surprise gift
        if (social.getPendingFoodId().isEmpty() && maid.getRandom().nextFloat() < 0.40f) {
            MaidSpeechHelper.sayKey(maid, "dialogue.maidoverdrive.cook.offer." + p.getId());
            OverdriveNetwork.CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new OpenFoodPickerPacket(maid.getId(), maid.getDisplayName().getString())
            );
        } else {
            Item giftItem = pickGiftItem(p, maid);
            ItemStack gift = new ItemStack(giftItem, 1);
            if (!player.getInventory().add(gift)) {
                player.drop(gift, false);
            }
            MaidSpeechHelper.sayKey(maid, "dialogue.maidoverdrive.gift." + p.getId(), gift.getHoverName());
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, maid.getX(), maid.getY() + 1.3, maid.getZ(), 5, 0.3, 0.3, 0.3, 0.02);
            maid.playSound(SoundEvents.ITEM_PICKUP, 0.6f, 1.3f);
        }
        finished = true;
    }

    private static Item pickGiftItem(MaidPersonality p, EntityMaid maid) {
        Item[] pool = switch (p) {
            case MISCHIEVOUS -> MISCHIEVOUS_GIFTS;
            case DILIGENT -> DILIGENT_GIFTS;
            case PROTECTIVE, YANDERE -> PROTECTIVE_GIFTS;
            case TSUNDERE -> TSUNDERE_GIFTS;
            default -> GENTLE_GIFTS;
        };
        return pool[maid.getRandom().nextInt(pool.length)];
    }
}
