package com.maidoverdrive.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitSounds;
import com.github.tartaricacid.touhoulittlemaid.util.SoundUtil;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.ai.task.MaidLumberjackChopTask;
import com.maidoverdrive.ai.task.MaidLumberjackFallenTreeTask;
import com.maidoverdrive.ai.task.MaidLumberjackMoveTask;
import com.maidoverdrive.ai.task.MaidLumberjackPlantTask;
import com.maidoverdrive.util.BlockFilterHelper;
import com.maidoverdrive.util.MaidToolHelper;
import com.mojang.datafixers.util.Pair;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Lists;
import java.util.List;
import java.util.function.Predicate;

public class TaskLumberjack extends AbstractFilterableTask {
    public static final ResourceLocation UID = new ResourceLocation(MaidOverdriveMod.MOD_ID, "lumberjack");

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    @Override
    public ItemStack getIcon() {
        return Items.IRON_AXE.getDefaultInstance();
    }

    @Nullable
    @Override
    public SoundEvent getAmbientSound(EntityMaid maid) {
        return SoundUtil.environmentSound(maid, InitSounds.MAID_BREAK.get(), 0.5f);
    }

    @Override
    public List<Pair<Integer, BehaviorControl<? super EntityMaid>>> createBrainTasks(EntityMaid maid) {
        return Lists.newArrayList(
                Pair.of(4, new MaidLumberjackFallenTreeTask()),
                Pair.of(5, new MaidLumberjackMoveTask(0.65f)),
                Pair.of(6, new MaidLumberjackChopTask()),
                Pair.of(7, new MaidLumberjackPlantTask())
        );
    }

    @Override
    public List<Pair<String, Predicate<EntityMaid>>> getConditionDescription(EntityMaid maid) {
        return Lists.newArrayList(Pair.of("has_axe", m -> MaidToolHelper.hasUsableAxe(m) || BlockFilterHelper.getFilterData(m).getLinkedChest().isPresent()));
    }
}
