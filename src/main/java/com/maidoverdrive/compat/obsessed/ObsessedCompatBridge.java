package com.maidoverdrive.compat.obsessed;

import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Isolated, zero-hard-dependency reflection bridge for optional compatibility with "the_obsessed".
 * Loaded and invoked strictly when ModList.get().isLoaded("the_obsessed") is true,
 * with defensive try/catch guards and a one-time circuit breaker on unexpected version drift.
 */
public final class ObsessedCompatBridge {
    public static final String MOD_ID = "the_obsessed";

    public enum ObsessedDisposition {
        NONE,
        FRIENDLY,
        STALKING,
        HOSTILE
    }

    private static volatile boolean initialized = false;
    private static volatile boolean bridgeBroken = false;

    private static Method mapVarsGetMethod;
    private static Field obsessedExistsField;
    private static Capability<?> playerVarsCap;
    private static Field idkMoodField;
    private static Method markSyncDirtyMethod;

    public static boolean isEnabled() {
        return !bridgeBroken
                && ModList.get().isLoaded(MOD_ID)
                && MaidOverdriveConfig.ENABLE_THE_OBSESSED_COMPAT.get();
    }

    private static synchronized void ensureInit() {
        if (initialized || bridgeBroken) return;
        initialized = true;
        try {
            Class<?> outer = Class.forName("net.theobsessed.network.TheObsessedModVariables");
            Field capField = outer.getField("PLAYER_VARIABLES");
            Object capObj = capField.get(null);
            if (capObj instanceof Capability<?> cap) {
                playerVarsCap = cap;
            }

            Class<?> mapVarsClass = Class.forName("net.theobsessed.network.TheObsessedModVariables$MapVariables");
            mapVarsGetMethod = mapVarsClass.getMethod("get", LevelAccessor.class);
            obsessedExistsField = mapVarsClass.getField("obsessed_exists");

            Class<?> playerVarsClass = Class.forName("net.theobsessed.network.TheObsessedModVariables$PlayerVariables");
            idkMoodField = playerVarsClass.getField("idkmood");
            markSyncDirtyMethod = playerVarsClass.getMethod("markSyncDirty");
        } catch (Throwable t) {
            bridgeBroken = true;
            MaidOverdriveMod.LOGGER.warn("Maid Overdrive: the_obsessed compat bridge disabled due to reflection mismatch: {}", t.getMessage());
        }
    }

    /**
     * Checks MapVariables.obsessed_exists so compat AI stays completely dormant when The Obsessed is not active.
     */
    public static boolean isObsessedActiveInWorld(ServerLevel level) {
        if (!isEnabled() || level == null) return false;
        ensureInit();
        if (bridgeBroken || mapVarsGetMethod == null || obsessedExistsField == null) return false;
        try {
            Object mapVars = mapVarsGetMethod.invoke(null, level);
            if (mapVars == null) return false;
            double exists = obsessedExistsField.getDouble(mapVars);
            return exists > 0.0;
        } catch (Throwable t) {
            bridgeBroken = true;
            return false;
        }
    }

    /**
     * Classifies any entity from the_obsessed by its registry ID path.
     */
    public static ObsessedDisposition classifyEntity(Entity entity) {
        if (entity == null) return ObsessedDisposition.NONE;
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType());
        if (id == null || !MOD_ID.equals(id.getNamespace())) {
            return ObsessedDisposition.NONE;
        }
        String path = id.getPath().toLowerCase();
        if (path.contains("protective") || path.contains("tamed") || path.contains("saviour")) {
            return ObsessedDisposition.FRIENDLY;
        }
        if (path.contains("murderous") || path.contains("enraged") || path.contains("jealous")
                || path.contains("threatening") || path.contains("nightmare")
                || path.contains("abduct") || path.contains("trap") || path.contains("unhappy")) {
            return ObsessedDisposition.HOSTILE;
        }
        return ObsessedDisposition.STALKING;
    }

    /**
     * Gently nudges the player's idkmood during a friendly encounter, clamped to OBSESSED_COMPAT_MOOD_GAIN_CAP.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean nudgePlayerMood(ServerPlayer player, double delta) {
        if (!isEnabled() || player == null || delta <= 0.0) return false;
        ensureInit();
        if (bridgeBroken || playerVarsCap == null || idkMoodField == null || markSyncDirtyMethod == null) {
            return false;
        }
        double cap = MaidOverdriveConfig.OBSESSED_COMPAT_MOOD_GAIN_CAP.get();
        if (cap <= 0.0) return false;
        double clamped = Math.min(delta, cap);

        try {
            Object vars = player.getCapability((Capability) playerVarsCap, null).orElse(null);
            if (vars == null) return false;
            double current = idkMoodField.getDouble(vars);
            idkMoodField.setDouble(vars, current + clamped);
            markSyncDirtyMethod.invoke(vars);
            return true;
        } catch (Throwable t) {
            bridgeBroken = true;
            return false;
        }
    }

    private ObsessedCompatBridge() {}
}
