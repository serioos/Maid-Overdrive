package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.fml.ModList;
import org.joml.Vector3d;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Optional hooks into Felled, all by reflection so the addon builds and runs without it.
 * Written against Felled 0.2.0. Any failure turns the hooks off until the game restarts.
 */
public final class FelledCompat {
    private static boolean broken;

    /** One log of a fallen tree: the entity, its cell number, where it is and what it is. */
    public record FallenLog(Entity tree, int cell, BlockPos pos, BlockState state) {}

    public static boolean active() {
        return !broken && ModList.get().isLoaded("felled") && MaidOverdriveConfig.FELLED_PHYSICS_FELLING.get();
    }

    public static boolean canFell() {
        if (!active()) {
            return false;
        }
        try {
            return (boolean) api().getMethod("canFell").invoke(null);
        } catch (Throwable t) {
            return fail(t);
        }
    }

    /** Topples whatever the removed logs were holding up, away from the owner (or the maid). */
    public static boolean fell(ServerLevel level, EntityMaid maid, List<BlockPos> cut) {
        try {
            BlockPos base = cut.get(0);
            LivingEntity owner = maid.getOwner();
            Entity from = owner != null && owner.level() == level
                    && owner.blockPosition().closerThan(base, 32.0D) ? owner : maid;
            // The maid's own UUID marks the tree as hers
            Player feller = FakePlayerFactory.get(level, new GameProfile(maid.getUUID(), "[Maid]"));
            int felled = (int) api().getMethod("fellCut", ServerLevel.class, Collection.class,
                            Player.class, double.class, double.class)
                    .invoke(null, level, cut, feller,
                            base.getX() + 0.5D - from.getX(), base.getZ() + 0.5D - from.getZ());
            return felled > 0;
        } catch (Throwable t) {
            return fail(t);
        }
    }

    /** Every log still lying in trees this maid felled within range. */
    public static List<FallenLog> fallenLogs(ServerLevel level, EntityMaid maid, double range) {
        List<FallenLog> logs = new ArrayList<>();
        if (!active()) {
            return logs;
        }
        try {
            Collection<?> trees = (Collection<?>) Class.forName("com.raiiiden.felled.entity.TreeRegistry")
                    .getMethod("in", Level.class).invoke(null, level);
            for (Object candidate : trees) {
                // Give a new tree a few seconds to finish falling before walking up to it
                if (!(candidate instanceof Entity tree) || !tree.isAlive() || tree.tickCount < 100
                        || tree.distanceToSqr(maid) > range * range
                        || !maid.getUUID().equals(feller(tree))) {
                    continue;
                }
                Object grid = call(tree, "grid");
                for (int i = (int) call(grid, "firstLive"); i >= 0; i = (int) call(grid, "nextLive", i)) {
                    if (!"SOLID".equals(((Enum<?>) call(grid, "kind", i)).name())) {
                        continue;
                    }
                    BlockState state = (BlockState) call(grid, "state", i);
                    if (BlockFilterHelper.isLogLikeBlock(state)) {
                        Vector3d at = (Vector3d) call(tree, "cellToWorld", i, new Vector3d());
                        logs.add(new FallenLog(tree, i, BlockPos.containing(at.x, at.y, at.z), state));
                    }
                }
            }
        } catch (Throwable t) {
            fail(t);
        }
        return logs;
    }

    /** Takes one log out of a fallen tree. True only if it is really gone, so drops are never doubled. */
    public static boolean remove(ServerLevel level, FallenLog log) {
        try {
            Object grid = call(log.tree(), "grid");
            if (!(boolean) call(grid, "isLive", log.cell())) {
                return false;
            }
            IntList cells = new IntArrayList(new int[]{log.cell()});
            call(log.tree(), "removeCells", level, cells);
            return !(boolean) call(grid, "isLive", log.cell());
        } catch (Throwable t) {
            return fail(t);
        }
    }

    private static Class<?> api() throws ClassNotFoundException {
        return Class.forName("com.raiiiden.felled.api.FelledApi");
    }

    private static UUID feller(Entity tree) throws ReflectiveOperationException {
        Field field = Class.forName("com.raiiiden.felled.entity.FallingTreeEntity").getDeclaredField("fellerId");
        field.setAccessible(true);
        return (UUID) field.get(tree);
    }

    /** Calls a method by name and argument count, searching superclasses. */
    private static Object call(Object target, String name, Object... args) throws ReflectiveOperationException {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == args.length
                        && !method.isBridge()) {
                    method.setAccessible(true);
                    return method.invoke(target, args);
                }
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static boolean fail(Throwable t) {
        broken = true;
        LogUtils.getLogger().warn("Maid Overdrive: Felled support switched off after an error", t);
        return false;
    }

    private FelledCompat() {}
}
