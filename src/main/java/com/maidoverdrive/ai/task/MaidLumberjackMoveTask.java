package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.maidoverdrive.ai.core.MaidStuckRecoveryBehavior;
import com.maidoverdrive.data.BlockFilterData.TaskFilterProfile;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidToolHelper;
import com.maidoverdrive.util.TreeDetector;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.HashSet;
import java.util.Set;

public class MaidLumberjackMoveTask extends AbstractGatheringMoveTask {
    private TaskFilterProfile cachedProfile;
    private Set<BlockPos> rejectedLogs;

    public MaidLumberjackMoveTask(float movementSpeed) {
        super(movementSpeed, MaidLumberjackChopTask.REACH_DIST);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel worldIn, EntityMaid maid) {
        return super.checkExtraStartConditions(worldIn, maid) && MaidToolHelper.hasUsableAxe(maid)
                && !MaidLumberjackFallenTreeTask.hasWork(worldIn, maid);
    }

    @Override
    protected void beforeSearch(ServerLevel worldIn, EntityMaid maid) {
        this.cachedProfile = BlockFilterHelper.getProfile(maid);
        this.rejectedLogs = new HashSet<>();
    }

    @Override
    protected void afterSearch() {
        this.cachedProfile = null;
        this.rejectedLogs = null;
    }

    @Override
    protected boolean shouldMoveTo(ServerLevel worldIn, EntityMaid maid, BlockPos pos) {
        if (MaidStuckRecoveryBehavior.isTemporarilyBlacklisted(maid, pos, worldIn.getGameTime())) {
            return false;
        }
        if (!maid.canDestroyBlock(pos)) {
            return false;
        }
        TaskFilterProfile profile = this.cachedProfile != null ? this.cachedProfile : BlockFilterHelper.getProfile(maid);
        return TreeDetector.isNaturalTreeLog(worldIn, profile, pos, this.rejectedLogs);
    }
}
