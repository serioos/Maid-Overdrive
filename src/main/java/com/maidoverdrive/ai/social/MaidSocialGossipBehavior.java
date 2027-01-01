package com.maidoverdrive.ai.social;

import com.github.tartaricacid.touhoulittlemaid.block.BlockPicnicMat;
import com.github.tartaricacid.touhoulittlemaid.entity.item.EntitySit;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.tileentity.TileEntityPicnicMat;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.*;
import com.maidoverdrive.event.CleanerLitterEvents;
import com.maidoverdrive.util.MaidAiPerformanceTracker;
import com.maidoverdrive.util.MaidSpeechHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tea time. Up to four maids gather at a Picnic Mat, Campfire or in place, then act out short
 * scripts from {@link SkitLibrary}: ONE speaker at a time, each line held long enough to read,
 * with a quiet sip between conversations.
 *
 * Eavesdropping: a sneaking master is never noticed and hears the secrets. A master who walks up
 * openly is greeted once; one who stands up out of hiding gets caught.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class MaidSocialGossipBehavior extends Behavior<EntityMaid> {
    private static final double LISTEN_RANGE = 9.0D;
    private static final int LINE_GAP = 20;

    private record ForcedPartyRequest(BlockPos spot, long expiresAtTick) {}

    private record Line(EntityMaid speaker, Component text, Runnable onSpoken) {}

    private static final Map<UUID, ForcedPartyRequest> FORCED_PARTIES = new ConcurrentHashMap<>();
    /** Maid -> game time until which she counts as "at tea". Expires by itself if her host unloads. */
    private static final Map<UUID, Long> AT_TEA = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_TEA_PARTY_TICK = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_CRAVING_HINT = new ConcurrentHashMap<>();
    /** Per household, so back-to-back parties don't repeat themselves. */
    private static final Map<UUID, Deque<String>> RECENT_SKITS = new ConcurrentHashMap<>();

    private int cooldownTicks = 100;
    private int socialTicks = 0;
    private int seatedTicks = 0;
    private int targetSeatedTicks = 640;
    private BlockPos gatheringSpot = null;
    private boolean spotIsPicnicMat = false;
    private final List<EntityMaid> partyMembers = new ArrayList<>();
    private final Set<UUID> seatedByUs = new HashSet<>();
    private final Deque<Line> script = new ArrayDeque<>();
    private int nextLineTick = 0;
    private int nextSlurpTick = 60;
    private EntityMaid currentSpeaker = null;
    private boolean masterWasHidden = false;
    private int hiddenTicks = 0;
    private boolean noticedMaster = false;
    private boolean toldHiddenHint = false;
    private int greetUntilTick = 0;

    public MaidSocialGossipBehavior() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 1800);
    }

    public static boolean isInActiveTeaParty(EntityMaid maid) {
        if (maid == null) return false;
        Long until = AT_TEA.get(maid.getUUID());
        long now = maid.level().getGameTime();
        return until != null && now <= until && until - now < 100L;
    }

    public static void requestParty(EntityMaid host, BlockPos spot, long gameTime) {
        if (host == null || spot == null) return;
        FORCED_PARTIES.put(host.getUUID(), new ForcedPartyRequest(spot.immutable(), gameTime + 200L));
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        FORCED_PARTIES.clear();
        AT_TEA.clear();
        LAST_TEA_PARTY_TICK.clear();
        LAST_CRAVING_HINT.clear();
        RECENT_SKITS.clear();
    }

    private static boolean isBusy(EntityMaid m) {
        return m.isSleeping() || m.isMaidInSittingPose()
                || m.getVehicle() instanceof EntitySit
                || isInActiveTeaParty(m)
                || CleanerLitterEvents.hasTantrum(m.getUUID());
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        if (!MaidOverdriveConfig.ENABLE_SOCIAL_SYSTEMS.get()
                || !MaidOverdriveConfig.ENABLE_SPONTANEOUS_GOSSIP.get()) {
            return false;
        }
        if (isBusy(maid)) return false;

        long now = level.getGameTime();
        ForcedPartyRequest forced = FORCED_PARTIES.remove(maid.getUUID());
        boolean isForced = forced != null && now <= forced.expiresAtTick();

        long baseCooldown = MaidOverdriveConfig.TEA_PARTY_FREQUENCY.get();
        if (!isForced) {
            if (cooldownTicks > 0) {
                cooldownTicks--;
                return false;
            }
            cooldownTicks = 60;
            if (!MaidAiPerformanceTracker.isWithinCosmeticLod(level, maid)) return false;
            if ((now - LAST_TEA_PARTY_TICK.getOrDefault(maid.getUUID(), -baseCooldown)) < baseCooldown) return false;
            MaidPersonality personality = MaidSocialData.getPersonality(maid);
            if (maid.getRandom().nextFloat() > (0.25f * personality.getGossipWeight())) return false;
        }

        final boolean forcedParty = isForced;
        AABB box = maid.getBoundingBox().inflate(24.0D);
        List<EntityMaid> nearby = level.getEntitiesOfClass(EntityMaid.class, box,
                m -> m != maid && m.isAlive() && Objects.equals(m.getOwnerUUID(), maid.getOwnerUUID()));
        // One conversation per area: two parties side by side is exactly the bubble soup we avoid
        if (!forcedParty && nearby.stream().anyMatch(MaidSocialGossipBehavior::isInActiveTeaParty)) return false;

        List<EntityMaid> others = new ArrayList<>();
        for (EntityMaid m : nearby) {
            if (!isBusy(m) && (forcedParty
                    || (now - LAST_TEA_PARTY_TICK.getOrDefault(m.getUUID(), -baseCooldown)) >= baseCooldown)) {
                others.add(m);
            }
        }
        if (others.isEmpty() && !isForced) return false;

        partyMembers.clear();
        seatedByUs.clear();
        partyMembers.add(maid);
        Collections.shuffle(others, new Random(maid.getRandom().nextLong()));
        partyMembers.addAll(others.subList(0, Math.min(3, others.size())));

        BlockPos spot = isForced ? forced.spot() : findGatheringSpot(level, maid.blockPosition(), 24).orElse(null);
        this.gatheringSpot = spot;
        this.spotIsPicnicMat = isPicnicMatCenter(level, spot);
        this.socialTicks = 0;
        this.seatedTicks = 0;
        this.script.clear();
        this.nextLineTick = 30;
        this.nextSlurpTick = 60;
        this.currentSpeaker = null;
        this.masterWasHidden = false;
        this.hiddenTicks = 0;
        this.noticedMaster = false;
        this.toldHiddenHint = false;
        this.greetUntilTick = 0;
        this.targetSeatedTicks = Math.max(600,
                (int) ((spotIsPicnicMat ? 800 : 700) * MaidSocialData.getPersonality(maid).getTeaBreakFactor()));
        return true;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        for (EntityMaid member : partyMembers) {
            AT_TEA.put(member.getUUID(), gameTime + 40L);
        }
        guidePartyToSpot();
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        if (partyMembers.isEmpty() || !maid.isAlive()) return false;
        if (CleanerLitterEvents.hasTantrum(maid.getUUID())) return false;
        if (!MaidAiPerformanceTracker.isWithinCosmeticLod(level, maid)) return false;
        // Anyone getting hurt ends tea time immediately
        if (partyMembers.stream().anyMatch(m -> m.hurtTime > 0)) return false;
        if (seatedTicks == 0 && socialTicks > 240) return false;
        // Let the current conversation finish before standing up
        if (seatedTicks >= targetSeatedTicks && script.isEmpty() && seatedTicks >= nextLineTick) return false;
        return seatedTicks < targetSeatedTicks + 400;
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        socialTicks++;

        partyMembers.removeIf(m -> {
            boolean gone = !m.isAlive() || CleanerLitterEvents.hasTantrum(m.getUUID());
            if (gone) AT_TEA.remove(m.getUUID());
            return gone;
        });
        if (partyMembers.isEmpty()) return;
        for (EntityMaid member : partyMembers) {
            AT_TEA.put(member.getUUID(), gameTime + 40L);
        }

        if (spotIsPicnicMat && !isPicnicMatCenter(level, gatheringSpot)) spotIsPicnicMat = false;
        if (socialTicks % 10 == 1) guidePartyToSpot();

        int readyCount = seatArrivals(level);
        if (readyCount < Math.min(2, partyMembers.size()) && !(readyCount >= 1 && socialTicks >= 160)) return;
        seatedTicks++;

        LivingEntity owner = maid.getOwner();
        boolean inEarshot = owner instanceof ServerPlayer && owner.isAlive() && owner.level() == level
                && maid.distanceToSqr(owner) <= LISTEN_RANGE * LISTEN_RANGE;
        boolean hidden = inEarshot && owner.isCrouching();
        if (inEarshot) {
            handleEavesdropper(level, (ServerPlayer) owner, hidden);
        } else {
            masterWasHidden = false;
            hiddenTicks = 0;
        }
        faceSpeaker(inEarshot && !hidden && seatedTicks < greetUntilTick ? owner : null);
        sipTea(level);

        if (seatedTicks >= nextLineTick) {
            if (!script.isEmpty()) {
                speakNextLine();
            } else if (seatedTicks < targetSeatedTicks) {
                queueSkit(level, hidden);
            }
        }
    }

    private void speakNextLine() {
        Line line = script.poll();
        if (line == null) return;
        if (!line.speaker().isAlive() || !partyMembers.contains(line.speaker())) {
            script.clear();
            return;
        }
        if (currentSpeaker != null && currentSpeaker != line.speaker()) MaidSpeechHelper.clear(currentSpeaker);
        currentSpeaker = line.speaker();
        int reading = MaidSpeechHelper.say(line.speaker(), line.text());
        line.speaker().swing(InteractionHand.OFF_HAND);
        if (line.onSpoken() != null) line.onSpoken().run();
        // A short beat between lines, a long comfortable silence between conversations
        int pause = script.isEmpty() ? 100 + line.speaker().getRandom().nextInt(60) : LINE_GAP;
        nextLineTick = seatedTicks + reading + pause;
    }

    private void handleEavesdropper(ServerLevel level, ServerPlayer owner, boolean hidden) {
        if (hidden) {
            hiddenTicks++;
            masterWasHidden = true;
            if (!toldHiddenHint && hiddenTicks == 20) {
                toldHiddenHint = true;
                owner.displayClientMessage(Component.translatable("message.maidoverdrive.eavesdrop.hidden")
                        .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC), true);
            }
            return;
        }
        if (masterWasHidden && hiddenTicks < 60) {
            // A quick shuffle-crouch doesn't count as spying
            masterWasHidden = false;
            hiddenTicks = 0;
        }
        if (seatedTicks < 30) return;

        String ownerName = owner.getName().getString();
        if (masterWasHidden) {
            // Popped out of hiding: drop everything, they have been CAUGHT
            masterWasHidden = false;
            hiddenTicks = 0;
            noticedMaster = true;
            EntityMaid spotter = partyMembers.get(level.random.nextInt(partyMembers.size()));
            script.clear();
            script.add(new Line(spotter, Component.translatable("dialogue.maidoverdrive.caught."
                    + MaidSocialData.getPersonality(spotter).getId(), ownerName), () -> {
                MaidSpeechHelper.showEmoji(spotter, MaidSpeechHelper.EMOJI_SURPRISE);
                spotter.getJumpControl().jump();
            }));
            if (partyMembers.size() >= 2) {
                EntityMaid friend = partyMembers.get((partyMembers.indexOf(spotter) + 1) % partyMembers.size());
                script.add(new Line(friend, Component.translatable("dialogue.maidoverdrive.caught_reply"), null));
            }
            nextLineTick = seatedTicks + 5;
            greetUntilTick = seatedTicks + 160;
        } else if (!noticedMaster) {
            // Walked up openly: greet once, after the current line has had its time
            noticedMaster = true;
            greetUntilTick = seatedTicks + 160;
            EntityMaid spotter = partyMembers.get(level.random.nextInt(partyMembers.size()));
            script.clear();
            script.add(new Line(spotter, Component.translatable("dialogue.maidoverdrive.gossip.eavesdrop."
                    + MaidSocialData.getPersonality(spotter).getId(), ownerName), null));
            if (partyMembers.size() >= 2) {
                EntityMaid friend = partyMembers.get((partyMembers.indexOf(spotter) + 1) % partyMembers.size());
                script.add(new Line(friend, Component.translatable("dialogue.maidoverdrive.gossip.eavesdrop_reply."
                        + MaidSocialData.getPersonality(friend).getId()), null));
            }
        }
    }

    // ---------------------------------------------------------------- choosing what to talk about

    private void queueSkit(ServerLevel level, boolean secretTime) {
        EntityMaid host = partyMembers.get(0);
        Random rng = new Random(host.getRandom().nextLong());
        UUID household = host.getOwnerUUID() != null ? host.getOwnerUUID() : host.getUUID();
        Deque<String> recent = RECENT_SKITS.computeIfAbsent(household, k -> new ArrayDeque<>());
        long now = level.getGameTime();

        SkitLibrary.Category category = chooseCategory(level, household, now, secretTime, rng);
        List<SkitLibrary.Skit> fits = skitsFor(category, recent);
        if (fits.isEmpty()) {
            category = partyMembers.size() == 1 ? SkitLibrary.Category.SOLO : SkitLibrary.Category.PUBLIC;
            fits = skitsFor(category, recent);
        }
        if (fits.isEmpty()) {
            recent.clear();
            fits = skitsFor(category, recent);
        }
        if (fits.isEmpty()) {
            nextLineTick = seatedTicks + 100;
            return;
        }
        SkitLibrary.Skit skit = fits.get(rng.nextInt(fits.size()));
        recent.addLast(skit.id());
        while (recent.size() > 16) recent.removeFirst();

        // Cast: the required personality takes role A, everyone else is shuffled
        List<EntityMaid> cast = new ArrayList<>(partyMembers);
        Collections.shuffle(cast, new Random(rng.nextLong()));
        if (skit.lead() != null) {
            cast.sort(Comparator.comparingInt(m -> MaidSocialData.getPersonality(m) == skit.lead() ? 0 : 1));
        }

        LivingEntity owner = host.getOwner();
        Object[] args;
        String[] crave = null;
        if (category == SkitLibrary.Category.DEATH) {
            HouseholdSavedData.MasterDeathRecord death =
                    HouseholdSavedData.get(level).getRandomDeath(household, new Random(rng.nextLong())).orElse(null);
            if (death == null) return;
            args = new Object[]{death.playerName(), DeathPhrases.of(death.damageId()), death.heldItem()};
        } else {
            args = new Object[]{
                    owner != null ? owner.getName() : Component.literal("Master"),
                    cast.get(0).getName(),
                    cast.size() > 1 ? cast.get(1).getName() : Component.literal(""),
                    cast.size() > 2 ? cast.get(2).getName() : Component.literal("")
            };
        }
        if (category == SkitLibrary.Category.CRAVING) crave = cravingFor(skit.id());

        for (int i = 0; i < skit.speakers().length(); i++) {
            EntityMaid speaker = cast.get(Math.min(skit.speakers().charAt(i) - 'A', cast.size() - 1));
            Runnable effect = null;
            if (i == skit.speakers().length() - 1) {
                if (crave != null) {
                    String[] c = crave;
                    effect = () -> setCraving(level, speaker, household, c);
                } else {
                    effect = () -> finishSkit(level, speaker, cast, rng);
                }
            }
            script.add(new Line(speaker, Component.translatable(skit.key(i), args), effect));
        }
        speakNextLine();
    }

    private SkitLibrary.Category chooseCategory(ServerLevel level, UUID household, long now,
                                                boolean secretTime, Random rng) {
        if (partyMembers.size() == 1) return SkitLibrary.Category.SOLO;
        long cravingWait = MaidOverdriveConfig.HIDDEN_CRAVING_FREQUENCY.get();
        // Sneaking listeners are rewarded with clues twice as often
        if (now - LAST_CRAVING_HINT.getOrDefault(household, -cravingWait) >= (secretTime ? cravingWait / 2 : cravingWait)) {
            return SkitLibrary.Category.CRAVING;
        }
        if (secretTime && rng.nextFloat() < 0.75f) return SkitLibrary.Category.SECRET;
        if (MaidOverdriveConfig.ENABLE_DEATH_ROASTING.get() && rng.nextFloat() < 0.25f
                && !HouseholdSavedData.get(level).getDeaths(household).isEmpty()) {
            return SkitLibrary.Category.DEATH;
        }
        return SkitLibrary.Category.PUBLIC;
    }

    private List<SkitLibrary.Skit> skitsFor(SkitLibrary.Category category, Deque<String> recent) {
        List<SkitLibrary.Skit> out = new ArrayList<>();
        int favor = partyMembers.get(0).getFavorabilityManager().getLevel();
        for (SkitLibrary.Skit s : SkitLibrary.all()) {
            if (s.category() != category || recent.contains(s.id())) continue;
            if (s.cast() > partyMembers.size() || favor < s.minFavor()) continue;
            if (s.lead() != null && partyMembers.stream()
                    .noneMatch(m -> MaidSocialData.getPersonality(m) == s.lead())) continue;
            out.add(s);
        }
        return out;
    }

    /** {item or tag id, isTag} for a "crave_*" skit. */
    private static String[] cravingFor(String skitId) {
        return switch (skitId) {
            case "crave_cake" -> new String[]{"minecraft:cake", "false"};
            case "crave_cookie" -> new String[]{"minecraft:cookie", "false"};
            case "crave_honey" -> new String[]{"minecraft:honey_bottle", "false"};
            case "crave_pie" -> new String[]{"minecraft:pumpkin_pie", "false"};
            case "crave_apple" -> new String[]{"minecraft:apple", "false"};
            case "crave_berries" -> new String[]{"minecraft:sweet_berries", "false"};
            default -> new String[]{"minecraft:flowers", "true"};
        };
    }

    private static void setCraving(ServerLevel level, EntityMaid maid, UUID household, String[] craving) {
        long now = level.getGameTime();
        LAST_CRAVING_HINT.put(household, now);
        MaidSocialData social = MaidSocialData.get(maid);
        if (social.getActiveCraving().isPresent() && !social.getActiveCraving().get().isExpired(now)) return;
        MaidSocialData.save(maid, social.withActiveCraving(Optional.of(
                new MaidCraving(craving[0], Boolean.parseBoolean(craving[1]), now, now + 12000L))));
    }

    private static void finishSkit(ServerLevel level, EntityMaid last, List<EntityMaid> cast, Random rng) {
        if (rng.nextFloat() < 0.5f) {
            level.sendParticles(ParticleTypes.NOTE, last.getX(), last.getY() + last.getBbHeight() + 0.3, last.getZ(),
                    1, 0.2, 0.1, 0.2, 0.0);
        }
        if (cast.size() > 1 && rng.nextFloat() < 0.15f) {
            EntityMaid friend = cast.get(0) == last ? cast.get(1) : cast.get(0);
            MaidSocialData.save(last, MaidSocialData.get(last).addMemory(new MaidMemoryEntry(
                    MaidMemoryEntry.TYPE_TEA_PARTY, level.getGameTime(),
                    friend.getDisplayName().getString(), "tea_chat")));
        }
    }

    // ---------------------------------------------------------------- staging

    private int seatArrivals(ServerLevel level) {
        int ready = 0;
        for (EntityMaid member : partyMembers) {
            boolean arrived = false;
            if (member.getVehicle() instanceof EntitySit) {
                arrived = true;
            } else if (spotIsPicnicMat) {
                if (gatheringSpot.closerToCenterThan(member.position(), 2.8D)
                        && trySeatOnPicnicMat(level, member, gatheringSpot)) {
                    seatedByUs.add(member.getUUID());
                    arrived = true;
                }
            } else if (gatheringSpot != null) {
                if (gatheringSpot.closerToCenterThan(member.position(), 3.0D)) {
                    if (!member.isInSittingPose()) {
                        member.setInSittingPose(true);
                        seatedByUs.add(member.getUUID());
                    }
                    arrived = true;
                }
            } else {
                arrived = partyMembers.size() < 2 || member.distanceToSqr(partyMembers.get(0)) <= 20.0D;
            }
            if (arrived) {
                ready++;
                // Stop work tasks from walking a guest away mid-sentence
                member.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                member.getNavigation().stop();
            }
        }
        return ready;
    }

    private void faceSpeaker(LivingEntity greet) {
        for (int i = 0; i < partyMembers.size(); i++) {
            EntityMaid m = partyMembers.get(i);
            if (greet != null) {
                m.getLookControl().setLookAt(greet);
            } else if (currentSpeaker != null && m != currentSpeaker) {
                m.getLookControl().setLookAt(currentSpeaker);
            } else if (partyMembers.size() >= 2) {
                m.getLookControl().setLookAt(partyMembers.get((i + 1) % partyMembers.size()));
            }
        }
    }

    private void sipTea(ServerLevel level) {
        if (gatheringSpot == null || seatedTicks < nextSlurpTick) return;
        nextSlurpTick = seatedTicks + 90 + level.random.nextInt(60);
        EntityMaid sipper = partyMembers.get(level.random.nextInt(partyMembers.size()));
        if (sipper == currentSpeaker) return;
        sipper.swing(InteractionHand.MAIN_HAND);
        level.playSound(null, sipper.blockPosition(), SoundEvents.GENERIC_DRINK, SoundSource.NEUTRAL,
                0.3f, 0.95f + level.random.nextFloat() * 0.3f);
        level.sendParticles(ParticleTypes.CLOUD,
                sipper.getX(), sipper.getY() + sipper.getEyeHeight() - 0.1, sipper.getZ(),
                1, 0.1, 0.08, 0.1, 0.01);
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        for (EntityMaid member : partyMembers) {
            AT_TEA.remove(member.getUUID());
            LAST_TEA_PARTY_TICK.put(member.getUUID(), gameTime);
            if (member.isAlive() && seatedByUs.contains(member.getUUID())) {
                standUpFromTeaParty(member);
            }
        }
        partyMembers.clear();
        seatedByUs.clear();
        script.clear();
        currentSpeaker = null;
        gatheringSpot = null;
        spotIsPicnicMat = false;
        seatedTicks = 0;
    }

    private void guidePartyToSpot() {
        if (gatheringSpot != null) {
            for (EntityMaid member : partyMembers) {
                if (member.getVehicle() instanceof EntitySit || seatedByUs.contains(member.getUUID())) continue;
                BehaviorUtils.setWalkAndLookTargetMemories(member, gatheringSpot, 0.65f, 1);
            }
        } else if (partyMembers.size() >= 2 && seatedTicks == 0) {
            EntityMaid host = partyMembers.get(0);
            for (int i = 1; i < partyMembers.size(); i++) {
                if (partyMembers.get(i).distanceToSqr(host) > 9.0D) {
                    BehaviorUtils.setWalkAndLookTargetMemories(partyMembers.get(i), host, 0.6f, 2);
                }
            }
        }
    }

    private static boolean isPicnicMatCenter(ServerLevel level, BlockPos pos) {
        if (pos == null || !level.isLoaded(pos)) return false;
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof BlockPicnicMat
                && state.hasProperty(BlockPicnicMat.PART)
                && state.getValue(BlockPicnicMat.PART).isCenter();
    }

    private static boolean trySeatOnPicnicMat(ServerLevel level, EntityMaid maid, BlockPos centerPos) {
        if (!isPicnicMatCenter(level, centerPos)) return false;
        BlockState state = level.getBlockState(centerPos);
        if (state.getBlock() instanceof BlockPicnicMat matBlock) {
            maid.getNavigation().stop();
            matBlock.startMaidSit(maid, state, level, centerPos);
            return maid.getVehicle() instanceof EntitySit;
        }
        return false;
    }

    private static void standUpFromTeaParty(EntityMaid maid) {
        Entity vehicle = maid.getVehicle();
        if (vehicle instanceof EntitySit sit) {
            maid.stopRiding();
            if (!sit.isVehicle()) {
                sit.discard();
            }
        } else if (maid.isInSittingPose() && !maid.isMaidInSittingPose()) {
            maid.setInSittingPose(false);
        }
    }

    /**
     * Zero-3D-scan gathering spot lookup via chunk BlockEntity maps:
     * Priority 1: TileEntityPicnicMat (always resolved to its CENTER block so startMaidSit seats on all 4 corners).
     * Priority 2: CampfireBlockEntity.
     */
    public static Optional<BlockPos> findGatheringSpot(ServerLevel level, BlockPos center, int radius) {
        BlockPos bestPicnic = null;
        double bestPicnicDist = Double.MAX_VALUE;
        BlockPos bestCampfire = null;
        double bestCampfireDist = Double.MAX_VALUE;

        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be.isRemoved()) continue;
                    BlockPos p = be.getBlockPos();
                    if (Math.abs(p.getX() - center.getX()) > radius
                            || Math.abs(p.getZ() - center.getZ()) > radius
                            || Math.abs(p.getY() - center.getY()) > 8) {
                        continue;
                    }
                    if (be instanceof TileEntityPicnicMat picnic) {
                        BlockPos matCenter = picnic.getCenterPos() != null ? picnic.getCenterPos() : p;
                        if (isPicnicMatCenter(level, matCenter)) {
                            double d = matCenter.distSqr(center);
                            if (d < bestPicnicDist) {
                                bestPicnicDist = d;
                                bestPicnic = matCenter.immutable();
                            }
                        }
                    } else if (be instanceof CampfireBlockEntity) {
                        double d = p.distSqr(center);
                        if (d < bestCampfireDist) {
                            bestCampfireDist = d;
                            bestCampfire = p.immutable();
                        }
                    }
                }
            }
        }
        return Optional.ofNullable(bestPicnic != null ? bestPicnic : bestCampfire);
    }
}
