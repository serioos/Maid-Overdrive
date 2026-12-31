package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidToolHelper;
import com.maidoverdrive.util.VeinFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

public class MaidShovelerMoveTask extends AbstractGatheringMoveTask {
    private TaskFilterProfile cachedProfile;

    public MaidShovelerMoveTask(float movementSpeed) {
        super(movementSpeed, MaidShovelerDigTask.REACH_DIST);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel worldIn, EntityMaid maid) {
        return super.checkExtraStartConditions(worldIn, maid) && MaidToolHelper.hasUsableShovel(maid);
    }

    @Override
    protected void beforeSearch(ServerLevel worldIn, EntityMaid maid) {
        this.cachedProfile = BlockFilterHelper.getProfile(maid);
    }

    @Override
    protected void afterSearch() {
        this.cachedProfile = null;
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
        TaskFilterProfile profile = this.cachedProfile != null ? this.cachedProfile : BlockFilterHelper.getProfile(maid);
        if (!BlockFilterHelper.matchesShovelFilter(profile, state)) {
            return false;
        }
        if (!MaidToolHelper.canHarvestBlock(maid, state, MaidToolHelper::isShovel)) {
            return false;
        }
        if (!maid.canDestroyBlock(pos)) {
            return false;
        }
        return !VeinFinder.isAdjacentToLava(worldIn, pos);
    }
}
