package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/** Remembers how each master has died, so their maids can bring it up. Kept across respawns. */
public final class MasterMishaps {
    private static final String ROOT = "MaidOverdriveMishaps";
    private static final String COUNTS = "Counts";
    private static final String LAST = "Last";

    public static void record(ServerPlayer player, DamageSource source) {
        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        CompoundTag root = persisted.getCompound(ROOT);
        CompoundTag counts = root.getCompound(COUNTS);
        String kind = classify(source);
        counts.putInt(kind, counts.getInt(kind) + 1);
        root.put(COUNTS, counts);
        root.putString(LAST, kind);
        persisted.put(ROOT, root);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }

    /** A speech key about one of the master's deaths, or null if there is nothing to tease about. */
    public static String remark(EntityMaid maid) {
        LivingEntity owner = maid.getOwner();
        if (owner == null) {
            return null;
        }
        CompoundTag root = owner.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(ROOT);
        CompoundTag counts = root.getCompound(COUNTS);
        if (counts.isEmpty()) {
            return null;
        }
        // Half the time the latest blunder, otherwise any old one
        List<String> kinds = new ArrayList<>(counts.getAllKeys());
        String kind = maid.getRandom().nextBoolean() ? root.getString(LAST)
                : kinds.get(maid.getRandom().nextInt(kinds.size()));
        if (counts.getInt(kind) > 1 && maid.getRandom().nextInt(4) == 0) {
            return "death_again_" + (1 + maid.getRandom().nextInt(3));
        }
        return "death_" + kind + "_" + (1 + maid.getRandom().nextInt(3));
    }

    private static String classify(DamageSource source) {
        Entity killer = source.getEntity();
        Entity direct = source.getDirectEntity();
        switch (source.getMsgId()) {
            case "cactus": return "cactus";
            case "sweetBerryBush": return "berries";
            case "fall": return "fall";
            case "lava": return "lava";
            case "drown": return "drown";
            case "inFire", "onFire", "hotFloor": return "fire";
            case "lightningBolt": return "lightning";
            case "badRespawnPoint": return "bed";
            case "starve": return "starve";
            case "freeze": return "freeze";
            case "inWall", "cramming": return "wall";
            case "flyIntoWall": return "elytra";
            case "anvil": return "anvil";
            case "fallingStalactite", "stalagmite": return "stalactite";
            case "outOfWorld": return "void";
            case "felled.tree_crushing": return "tree";
            default: break;
        }
        String direction = idOf(direct);
        if (direction.equals("llama_spit")) {
            return "llama";
        }
        String id = idOf(killer);
        switch (id) {
            case "llama", "trader_llama": return "llama";
            case "creeper": return "creeper";
            case "bee": return "bee";
            case "goat": return "goat";
            case "chicken": return "chicken";
            case "pufferfish": return "puffer";
            case "wolf": return "wolf";
            case "iron_golem": return "golem";
            case "witch": return "magic";
            default: break;
        }
        if (killer instanceof Mob mob && mob.isBaby()) {
            return "baby";
        }
        String msg = source.getMsgId();
        if (msg.startsWith("explosion") || msg.equals("fireworks")) {
            return "explosion";
        }
        if (msg.equals("magic") || msg.equals("indirectMagic")) {
            return "magic";
        }
        return killer instanceof LivingEntity ? "mob" : "other";
    }

    private static String idOf(Entity entity) {
        if (entity == null) {
            return "";
        }
        var key = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType());
        return key == null ? "" : key.getPath();
    }

    private MasterMishaps() {}
}
