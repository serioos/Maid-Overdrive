package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/** A small quirk fixed by the maid's UUID, so every maid has one and nothing needs saving. */
public enum MaidTrait {
    TEA_LOVER, CHATTERBOX, CHEERFUL, NIGHT_OWL;

    public static MaidTrait of(EntityMaid maid) {
        return values()[Math.floorMod(maid.getUUID().hashCode(), values().length)];
    }

    public Component label() {
        return Component.translatable("trait.maidoverdrive." + name().toLowerCase(Locale.ROOT));
    }
}
