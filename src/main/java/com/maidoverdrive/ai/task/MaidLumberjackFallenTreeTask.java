package com.maidoverdrive.ai.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitEntities;
import com.google.common.collect.ImmutableMap;
import com.maidoverdrive.config.MaidOverdriveConfig;
import com.maidoverdrive.data.BlockFilterData;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.FelledCompat;
import com.maidoverdrive.util.MaidChestHelper;
import com.maidoverdrive.util.MaidInventoryHelper;
import com.maidoverdrive.util.MaidJobLog;
import com.maidoverdrive.util.MaidToolHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.Comparator;
import java.util.Map;
import java.util.WeakHashMap;

/** Walks to a tree the maid toppled with Felled and chops the trunk up, one log at a time. */
public class MaidLumberjackFallenTreeTask extends Behavior<EntityMaid> {
    private static final double RANGE = 48.0D;
    private static final double REACH_SQ = 4.5D * 4.5D;
    private static final int CHOP_TICKS = 12;
    private static final int GIVE_UP_TICKS = 300;
    /** Maids who could not reach their trunk, and when to try again. */
    private static final Map<EntityMaid, Long> GAVE_UP = new WeakHashMap<>();

    private int cooldown;
    private int walking;

    public MaidLumberjackFallenTreeTask() {
        super(ImmutableMap.of(), 2400);
    }

    public static boolean hasWork(ServerLevel level, EntityMaid maid) {
        return FelledCompat.active()
                && level.getGameTime() >= GAVE_UP.getOrDefault(maid, 0L)
                && MaidChestHelper.hasEmptySlot(maid)
                && MaidToolHelper.hasUsableAxe(maid)
                && !FelledCompat.fallenLogs(level, maid, RANGE).isEmpty();
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, EntityMaid maid) {
        // Scanning trunks costs a little, so look twice a second
        return level.getGameTime() % 10 == 0 && hasWork(level, maid);
    }

    @Override
    protected boolean canStillUse(ServerLevel level, EntityMaid maid, long gameTime) {
        return hasWork(level, maid);
    }

    @Override
    protected void start(ServerLevel level, EntityMaid maid, long gameTime) {
        cooldown = CHOP_TICKS;
        walking = 0;
        maid.getBrain().eraseMemory(InitEntities.TARGET_POS.get());
    }

    @Override
    protected void tick(ServerLevel level, EntityMaid maid, long gameTime) {
        FelledCompat.FallenLog log = FelledCompat.fallenLogs(level, maid, RANGE).stream()
                .min(Comparator.comparingDouble(l -> l.pos().distSqr(maid.blockPosition())))
                .orElse(null);
        if (log == null) {
            return;
        }
        BlockPos pos = log.pos();
        if (pos.distToCenterSqr(maid.getEyePosition()) > REACH_SQ) {
            BehaviorUtils.setWalkAndLookTargetMemories(maid, pos, 0.65f, 2);
            if (++walking > GIVE_UP_TICKS) {
                GAVE_UP.put(maid, gameTime + 1200L);
            }
            return;
        }
        walking = 0;
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        maid.getLookControl().setLookAt(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        if (--cooldown > 0) {
            return;
        }
        cooldown = CHOP_TICKS;
        if (!MaidToolHelper.equipBestToolForBlock(maid, log.state(), MaidToolHelper::isAxe)) {
            return;
        }
        ItemStack tool = maid.getMainHandItem();
        var drops = Block.getDrops(log.state(), level, pos, null, maid, tool);
        if (!FelledCompat.remove(level, log)) {
            GAVE_UP.put(maid, gameTime + 1200L);
            return;
        }
        level.levelEvent(2001, pos, Block.getId(log.state()));
        maid.swing(InteractionHand.MAIN_HAND);
        BlockFilterData data = BlockFilterHelper.getFilterData(maid);
        BlockPos chest = MaidOverdriveConfig.ENABLE_AUTO_DEPOSIT.get() && data.isAutoDeposit()
                ? data.getLinkedChest().orElse(null) : null;
        for (ItemStack drop : drops) {
            ItemStack rest = MaidInventoryHelper.giveToMaidOrChest(level, maid, drop, chest);
            if (!rest.isEmpty()) {
                Block.popResource(level, pos, rest);
            }
        }
        MaidJobLog.record(maid, 1);
        if (tool.isDamageableItem()) {
            tool.hurtAndBreak(1, maid, m -> m.broadcastBreakEvent(EquipmentSlot.MAINHAND));
        }
    }

    @Override
    protected void stop(ServerLevel level, EntityMaid maid, long gameTime) {
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }
}
