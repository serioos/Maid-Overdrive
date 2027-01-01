package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.fml.ModList;

import java.util.UUID;

/** One gateway for world changes, so claim and protection mods see the maid's owner. */
public final class MaidPermissions {

    /** The owner if online in this dimension, otherwise a stand-in carrying the owner's UUID. */
    public static ServerPlayer resolveActor(ServerLevel level, EntityMaid maid) {
        LivingEntity owner = maid.getOwner();
        if (owner instanceof ServerPlayer player && player.level() == level) {
            return player;
        }
        UUID ownerId = maid.getOwnerUUID();
        if (ownerId == null) {
            return FakePlayerFactory.getMinecraft(level);
        }
        return FakePlayerFactory.get(level, new GameProfile(ownerId, "[Maid]"));
    }

    /**
     * Identity for breaking blocks. Tree-physics mods can treat a break in the owner's name as the
     * owner chopping by hand, so with Felled installed the maid always uses the stand-in.
     */
    public static ServerPlayer resolveBreakActor(ServerLevel level, EntityMaid maid) {
        UUID ownerId = maid.getOwnerUUID();
        if (ownerId != null && ModList.get().isLoaded("felled")) {
            ServerPlayer standIn = FakePlayerFactory.get(level, new GameProfile(ownerId, "[Maid]"));
            // Felled's "sneak to chop normally" rule: a sneaking breaker never topples the tree by accident
            standIn.setShiftKeyDown(true);
            return standIn;
        }
        return resolveActor(level, maid);
    }

    /** Places a block, firing the Forge place event and rolling back if anything cancels it. */
    public static boolean placeBlock(ServerLevel level, EntityMaid maid, BlockPos pos, BlockState state) {
        ServerPlayer actor = resolveActor(level, maid);
        if (!level.mayInteract(actor, pos)) {
            return false;
        }
        BlockSnapshot snapshot = BlockSnapshot.create(level.dimension(), level, pos);
        if (!level.setBlock(pos, state, Block.UPDATE_ALL)) {
            return false;
        }
        if (ForgeEventFactory.onBlockPlace(actor, snapshot, Direction.UP)) {
            snapshot.restore(true, false);
            return false;
        }
        MaidJobLog.record(maid, 1);
        return true;
    }

    private MaidPermissions() {}
}
