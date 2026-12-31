package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidMoveToBlockTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.MaidPathFindingBFS;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidToolHelper;
import com.maidoverdrive.util.VeinFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

public class MaidShovelerMoveTask extends MaidMoveToBlockTask {
    public MaidShovelerMoveTask(float movementSpeed) {
        super(movementSpeed, MaidOverdriveConfig.SEARCH_VERTICAL_RANGE.get());
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel worldIn, EntityMaid maid) {
        return MaidToolHelper.hasUsableShovel(maid) && super.checkExtraStartConditions(worldIn, maid);
    }

    @Override
    protected void start(ServerLevel worldIn, EntityMaid maid, long gameTimeIn) {
        this.searchForDestination(worldIn, maid);
    }

    @Override
    protected boolean shouldMoveTo(ServerLevel worldIn, EntityMaid maid, BlockPos pos) {
        if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, pos, worldIn.getGameTime())) {
            return false;
        }
        if (pos.equals(maid.blockPosition().below())) {
            return false;
        }
        BlockState state = worldIn.getBlockState(pos);
        if (!BlockFilterHelper.matchesShovelFilter(maid, state)) {
            return false;
        }
        return !VeinFinder.isAdjacentToLava(worldIn, pos);
    }

    @Override
    protected boolean checkPathReach(EntityMaid maid, MaidPathFindingBFS pathFinding, BlockPos pos) {
        if (super.checkPathReach(maid, pathFinding, pos)) {
            return true;
        }
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            if (pathFinding.canPathReach(pos.relative(dir))) {
                return true;
            }
        }
        return pathFinding.canPathReach(pos.above());
    }
}
