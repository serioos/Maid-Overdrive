package com.maidoverdrive.ai.social;

import net.minecraft.network.chat.Component;

import java.util.Set;

/** Turns a recorded death ("fall", "mob|entity.minecraft.zombie") into a roastable phrase. */
public final class DeathPhrases {
    private static final Set<String> KNOWN = Set.of(
            "cactus", "sweetBerryBush", "fall", "stalagmite", "flyIntoWall", "lava", "inFire", "onFire", "hotFloor",
            "drown", "inWall", "cramming", "starve", "freeze", "lightningBolt", "explosion", "explosion.player",
            "arrow", "anvil", "fallingBlock", "fallingStalactite", "outOfWorld", "magic", "wither", "sting", "thorns");

    public static Component of(String damageId) {
        if (damageId != null && damageId.startsWith("mob|")) {
            return Component.translatable("dialogue.maidoverdrive.death.mob",
                    Component.translatable(damageId.substring(4)));
        }
        return Component.translatable("dialogue.maidoverdrive.death."
                + (damageId != null && KNOWN.contains(damageId) ? damageId : "generic"));
    }

    private DeathPhrases() {}
}
