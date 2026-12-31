package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData.RancherConfig;
import com.maidoverdrive.data.MaidStatus;
import com.maidoverdrive.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.MushroomCow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.items.IItemHandler;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rancher (Breeder / Shearer / Milker / Collector / Optional Butcher) AI:
 * - Feeds breedable animals from inventory or linked chest until configurable per-species mob cap is reached.
 * - Shears sheep directly into inventory (zero ground drops unless full).
 * - Milks cows into buckets from inventory or linked chest.
 * - Collects nearby eggs/feathers directly into inventory.
 * - Optional Butcher Mode: kills excess adult animals (preferring a Looting tool) down to keepCount (default 4)
 *   so they can breed again; LivingDropsEvent transfers all drops directly into her inventory.
 * - Deposits all ranch products into her linked chest (with multi-chest overflow).
 */
public class MaidRancherTask extends Behavior<EntityMaid> {
    private static final Map<UUID, Long> COW_MILK_COOLDOWN = new ConcurrentHashMap<>();
    private static final long MILK_COOLDOWN_TICKS = 400L;

    private enum ActionType {
        SHEAR, MILK, BREED, BUTCHER, DEPOSIT
    }

    private ActionType currentAction = null;
    private Animal targetAnimal = null;
    private BlockPos cachedChest = null;
    private int scanCooldown = 0;

    public MaidRancherTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED
        ), 200);
    }

    public static void clearAllCooldowns() {
        COW_MILK_COOLDOWN.clear();
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        BlockFilterHelper.syncHomeRadius(maid);
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = 14;

        int radius = Math.max(8, BlockFilterHelper.getEffectiveWorkRadius(maid));
        BlockPos center = maid.hasRestriction() ? maid.getRestrictCenter() : maid.blockPosition();
        Optional<BlockPos> chestOpt = MaidChestHelper.findLinkedOrNearestChest(level, maid, radius);
        BlockPos chestPos = chestOpt.orElse(null);

        // Immediately absorb nearby eggs and feathers into inventory (direct transfer, no wandering needed)
        if (MaidOverdriveConfig.RANCHER_COLLECT_DROPS.get()) {
            collectNearbyRanchDrops(level, maid, center, radius, chestPos);
        }

        // If backpack is nearly full and we have a chest, deposit first
        if (!MaidChestHelper.hasEmptySlot(maid)) {
            if (chestPos != null && MaidChestHelper.hasDepositableItems(maid)) {
                this.currentAction = ActionType.DEPOSIT;
                this.targetAnimal = null;
                this.cachedChest = chestPos;
                MaidStatusTracker.clearStatus(maid);
                return true;
            }
            MaidStatusTracker.setStatus(maid, MaidStatus.INVENTORY_FULL);
            scanCooldown = 25;
            return false;
        }

        RancherConfig cfg = BlockFilterHelper.getFilterData(maid).getRancherConfig();
        AABB box = new AABB(center).inflate(radius, 6.0D, radius);
        List<Animal> animals = level.getEntitiesOfClass(Animal.class, box,
                a -> a.isAlive() && !a.isRemoved() && !(a instanceof TamableAnimal t && t.isTame()));

        // Count total & adult animals per EntityType
        Map<EntityType<?>, Integer> totalByType = new HashMap<>();
        Map<EntityType<?>, Integer> adultByType = new HashMap<>();
        for (Animal a : animals) {
            EntityType<?> type = a.getType();
            totalByType.merge(type, 1, Integer::sum);
            if (!a.isBaby()) {
                adultByType.merge(type, 1, Integer::sum);
            }
        }

        // 1. Shear unsheared sheep
        if (cfg.shearSheep() && MaidOverdriveConfig.RANCHER_SHEAR_SHEEP.get()
                && hasOrCanPullShears(level, maid, chestPos)) {
            Sheep bestSheep = null;
            double bestDist = Double.MAX_VALUE;
            for (Animal a : animals) {
                if (a instanceof Sheep sheep && !sheep.isBaby() && sheep.readyForShearing()) {
                    double d = maid.distanceToSqr(sheep);
                    if (d < bestDist) {
                        bestDist = d;
                        bestSheep = sheep;
                    }
                }
            }
            if (bestSheep != null) {
                this.currentAction = ActionType.SHEAR;
                this.targetAnimal = bestSheep;
                this.cachedChest = chestPos;
                MaidStatusTracker.clearStatus(maid);
                return true;
            }
        }

        // 2. Milk cows (excluding Mooshrooms) if we have an empty bucket
        if (cfg.milkCows() && MaidOverdriveConfig.RANCHER_MILK_COWS.get()
                && hasItemInMaidOrChest(level, maid, chestPos, s -> s.is(Items.BUCKET))) {
            long now = level.getGameTime();
            Cow bestCow = null;
            double bestDist = Double.MAX_VALUE;
            for (Animal a : animals) {
                if (a instanceof Cow cow && !(a instanceof MushroomCow) && !cow.isBaby()) {
                    long lastMilk = COW_MILK_COOLDOWN.getOrDefault(cow.getUUID(), -MILK_COOLDOWN_TICKS);
                    if (now - lastMilk < MILK_COOLDOWN_TICKS) continue;
                    double d = maid.distanceToSqr(cow);
                    if (d < bestDist) {
                        bestDist = d;
                        bestCow = cow;
                    }
                }
            }
            if (bestCow != null) {
                this.currentAction = ActionType.MILK;
                this.targetAnimal = bestCow;
                this.cachedChest = chestPos;
                MaidStatusTracker.clearStatus(maid);
                return true;
            }
        }

        // 3. Breed animals below mobCap
        Animal bestBreed = null;
        double bestBreedDist = Double.MAX_VALUE;
        for (Animal a : animals) {
            if (a.isBaby() || a.getAge() != 0 || a.isInLove() || !a.canFallInLove()) continue;
            int total = totalByType.getOrDefault(a.getType(), 0);
            if (total >= cfg.mobCap()) continue;
            if (!hasItemInMaidOrChest(level, maid, chestPos, a::isFood)) continue;
            double d = maid.distanceToSqr(a);
            if (d < bestBreedDist) {
                bestBreedDist = d;
                bestBreed = a;
            }
        }
        if (bestBreed != null) {
            this.currentAction = ActionType.BREED;
            this.targetAnimal = bestBreed;
            this.cachedChest = chestPos;
            MaidStatusTracker.clearStatus(maid);
            return true;
        }

        // 4. Optional Butcher Mode: cull excess adults down to keepCount when species >= mobCap
        if (cfg.butcherMode()) {
            Animal bestButcher = null;
            double bestButcherDist = Double.MAX_VALUE;
            for (Animal a : animals) {
                if (a.isBaby() || a.hasCustomName()) continue;
                int total = totalByType.getOrDefault(a.getType(), 0);
                int adults = adultByType.getOrDefault(a.getType(), 0);
                if (total >= cfg.mobCap() && adults > cfg.keepCount()) {
                    double d = maid.distanceToSqr(a);
                    if (d < bestButcherDist) {
                        bestButcherDist = d;
                        bestButcher = a;
                    }
                }
            }
            if (bestButcher != null) {
                this.currentAction = ActionType.BUTCHER;
                this.targetAnimal = bestButcher;
                this.cachedChest = chestPos;
                MaidStatusTracker.clearStatus(maid);
                return true;
            }
        }

        // 5. Idle deposit of collected ranch products
        if (chestPos != null && hasRanchProductsToDeposit(maid)) {
            this.currentAction = ActionType.DEPOSIT;
            this.targetAnimal = null;
            this.cachedChest = chestPos;
            MaidStatusTracker.clearStatus(maid);
            return true;
        }

        MaidStatusTracker.clearStatus(maid);
        return false;
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        if (currentAction == ActionType.DEPOSIT && cachedChest != null) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, cachedChest, 0.7f, 2);
        } else if (targetAnimal != null && targetAnimal.isAlive()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetAnimal, 0.7f, 2);
        }
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        if (currentAction == ActionType.DEPOSIT) {
            return cachedChest != null && level.isLoaded(cachedChest);
        }
        return currentAction != null && targetAnimal != null && targetAnimal.isAlive();
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        if (currentAction == ActionType.DEPOSIT) {
            if (cachedChest == null) return;
            if (cachedChest.closerToCenterThan(maid.position(), 3.2D)) {
                int moved = MaidChestHelper.depositGatheredItemsWithOverflow(level, maid, cachedChest);
                if (moved > 0) {
                    maid.swing(InteractionHand.MAIN_HAND);
                    maid.playSound(SoundEvents.CHEST_CLOSE, 0.5f, 1.1f);
                    MaidStatusTracker.clearStatus(maid);
                } else {
                    MaidStatusTracker.setStatus(maid, MaidStatus.CHEST_FULL);
                }
                finishAction(maid);
            } else if (maid.getNavigation().isDone()) {
                BehaviorUtils.setWalkAndLookTargetMemories(maid, cachedChest, 0.7f, 2);
            }
            return;
        }

        if (targetAnimal == null || !targetAnimal.isAlive()) {
            finishAction(maid);
            return;
        }

        if (maid.distanceToSqr(targetAnimal) <= 3.2D * 3.2D) {
            switch (currentAction) {
                case SHEAR -> performShear(level, maid, (Sheep) targetAnimal);
                case MILK -> performMilk(level, maid, (Cow) targetAnimal, gameTime);
                case BREED -> performBreed(level, maid, targetAnimal);
                case BUTCHER -> performButcher(level, maid, targetAnimal);
                default -> {}
            }
            finishAction(maid);
        } else if (maid.getNavigation().isDone()) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, targetAnimal, 0.7f, 2);
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        currentAction = null;
        targetAnimal = null;
        cachedChest = null;
    }

    private void finishAction(EntityMaid maid) {
        currentAction = null;
        targetAnimal = null;
        cachedChest = null;
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        scanCooldown = 8;
    }

    private void performShear(ServerLevel level, EntityMaid maid, Sheep sheep) {
        if (!sheep.readyForShearing()) return;
        if (!MaidToolHelper.equipBestTool(maid, MaidToolHelper::isShears)) {
            if (cachedChest == null
                    || !MaidToolHelper.restockToolFromChest(level, maid, cachedChest, MaidToolHelper::isShears, false)) {
                return;
            }
        }
        ItemStack shears = maid.getMainHandItem();
        if (!MaidToolHelper.isUsableTool(shears, MaidToolHelper::isShears)) return;

        // Direct-to-inventory shearing (drops safely if both maid and chest are full)
        sheep.setSheared(true);
        int count = 1 + level.random.nextInt(3);
        ItemStack wool = new ItemStack(woolForColor(sheep.getColor()), count);
        MaidInventoryHelper.giveToMaidOrChestOrDrop(level, maid, wool, cachedChest);

        maid.swing(InteractionHand.MAIN_HAND);
        maid.playSound(SoundEvents.SHEEP_SHEAR, 0.9f, 1.0f);
        if (shears.isDamageableItem()) {
            shears.hurtAndBreak(1, maid, m -> m.broadcastBreakEvent(EquipmentSlot.MAINHAND));
        }
    }

    private void performMilk(ServerLevel level, EntityMaid maid, Cow cow, long gameTime) {
        ItemStack bucket = extractFromMaidOrChest(level, maid, cachedChest, s -> s.is(Items.BUCKET), 1);
        if (bucket.isEmpty()) return;

        if (COW_MILK_COOLDOWN.size() > 256) {
            COW_MILK_COOLDOWN.entrySet().removeIf(e -> gameTime - e.getValue() >= MILK_COOLDOWN_TICKS);
        }
        COW_MILK_COOLDOWN.put(cow.getUUID(), gameTime);

        ItemStack milk = new ItemStack(Items.MILK_BUCKET);
        MaidInventoryHelper.giveToMaidOrChestOrDrop(level, maid, milk, cachedChest);
        maid.swing(InteractionHand.MAIN_HAND);
        maid.playSound(SoundEvents.COW_MILK, 0.8f, 1.0f);
    }

    private void performBreed(ServerLevel level, EntityMaid maid, Animal animal) {
        if (animal.isInLove() || !animal.canFallInLove() || animal.getAge() != 0) return;
        ItemStack food = extractFromMaidOrChest(level, maid, cachedChest, animal::isFood, 1);
        if (food.isEmpty()) return;

        animal.setInLove(null);
        maid.swing(InteractionHand.MAIN_HAND);
        maid.playSound(SoundEvents.GENERIC_EAT, 0.7f, 1.0f);
    }

    private void performButcher(ServerLevel level, EntityMaid maid, Animal animal) {
        if (!MaidToolHelper.equipBestButcherWeapon(maid) && cachedChest != null) {
            MaidToolHelper.restockToolFromChest(level, maid, cachedChest, MaidToolHelper::isButcherWeapon, true);
        }
        ItemStack weapon = maid.getMainHandItem();
        if (weapon.isDamageableItem() && MaidToolHelper.isLowDurability(weapon)) {
            MaidStatusTracker.setStatus(maid, MaidStatus.TOOL_LOW);
            return;
        }
        float damage = 8.0f;
        if (weapon.getItem() instanceof SwordItem sword) {
            damage = Math.max(damage, sword.getDamage() + 4.0f);
        } else if (weapon.getItem() instanceof AxeItem axe) {
            damage = Math.max(damage, axe.getAttackDamage() + 2.0f);
        }
        damage += weapon.getEnchantmentLevel(Enchantments.SHARPNESS) * 1.5f;

        maid.swing(InteractionHand.MAIN_HAND);
        // LivingDropsEvent in MaidDropCaptureEvents captures all drops (with Looting!) straight into maid inventory
        animal.hurt(level.damageSources().mobAttack(maid), Math.max(damage, animal.getHealth() + 2.0f));
        if (weapon.isDamageableItem()) {
            weapon.hurtAndBreak(1, maid, m -> m.broadcastBreakEvent(EquipmentSlot.MAINHAND));
        }
    }

    private void collectNearbyRanchDrops(ServerLevel level, EntityMaid maid, BlockPos center, int radius, BlockPos chestPos) {
        AABB box = new AABB(center).inflate(radius, 4.0D, radius);
        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, box,
                e -> e.isAlive() && (e.getItem().is(Items.EGG) || e.getItem().is(Items.FEATHER)));
        for (ItemEntity entity : items) {
            ItemStack rem = MaidInventoryHelper.giveToMaidOrChest(level, maid, entity.getItem(), chestPos);
            if (rem.isEmpty()) {
                entity.discard();
            } else {
                entity.setItem(rem);
            }
        }
    }

    private boolean hasOrCanPullShears(ServerLevel level, EntityMaid maid, BlockPos chestPos) {
        if (MaidToolHelper.hasUsableShears(maid)) return true;
        return chestPos != null && MaidToolHelper.chestHasUsableTool(level, maid, chestPos, MaidToolHelper::isShears);
    }

    private boolean hasItemInMaidOrChest(ServerLevel level, EntityMaid maid, BlockPos chestPos,
                                         java.util.function.Predicate<ItemStack> pred) {
        IItemHandler inv = maid.getAvailableInv(true);
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (!s.isEmpty() && pred.test(s)) return true;
        }
        return chestPos != null && MaidChestHelper.containsMatchingWithOverflow(level, maid, chestPos, pred);
    }

    private ItemStack extractFromMaidOrChest(ServerLevel level, EntityMaid maid, BlockPos chestPos,
                                             java.util.function.Predicate<ItemStack> pred, int count) {
        IItemHandler inv = maid.getAvailableInv(true);
        ItemStack fromMaid = MaidChestHelper.extractMatching(inv, pred, count);
        if (!fromMaid.isEmpty()) return fromMaid;
        if (chestPos != null) {
            return MaidChestHelper.extractMatchingWithOverflow(level, maid, chestPos, pred, count);
        }
        return ItemStack.EMPTY;
    }

    private boolean hasRanchProductsToDeposit(EntityMaid maid) {
        IItemHandler inv = maid.getAvailableBackpackInv();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (s.isEmpty()) continue;
            if (s.is(Items.MILK_BUCKET) || s.is(Items.EGG) || s.is(Items.FEATHER)
                    || s.is(Items.LEATHER) || s.is(Items.RABBIT_HIDE) || s.is(Items.RABBIT_FOOT)
                    || s.is(net.minecraft.tags.ItemTags.WOOL)) {
                return true;
            }
        }
        return false;
    }

    private static Item woolForColor(DyeColor color) {
        return switch (color) {
            case WHITE -> Blocks.WHITE_WOOL.asItem();
            case ORANGE -> Blocks.ORANGE_WOOL.asItem();
            case MAGENTA -> Blocks.MAGENTA_WOOL.asItem();
            case LIGHT_BLUE -> Blocks.LIGHT_BLUE_WOOL.asItem();
            case YELLOW -> Blocks.YELLOW_WOOL.asItem();
            case LIME -> Blocks.LIME_WOOL.asItem();
            case PINK -> Blocks.PINK_WOOL.asItem();
            case GRAY -> Blocks.GRAY_WOOL.asItem();
            case LIGHT_GRAY -> Blocks.LIGHT_GRAY_WOOL.asItem();
            case CYAN -> Blocks.CYAN_WOOL.asItem();
            case PURPLE -> Blocks.PURPLE_WOOL.asItem();
            case BLUE -> Blocks.BLUE_WOOL.asItem();
            case BROWN -> Blocks.BROWN_WOOL.asItem();
            case GREEN -> Blocks.GREEN_WOOL.asItem();
            case RED -> Blocks.RED_WOOL.asItem();
            case BLACK -> Blocks.BLACK_WOOL.asItem();
        };
    }
}
