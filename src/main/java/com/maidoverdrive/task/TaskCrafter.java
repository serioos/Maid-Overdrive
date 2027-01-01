package com.maidoverdrive.task;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitSounds;
import com.github.tartaricacid.touhoulittlemaid.util.SoundUtil;
import com.google.common.collect.Lists;
import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.ai.task.MaidCrafterTask;
import com.maidoverdrive.util.BlockFilterHelper;
import com.mojang.datafixers.util.Pair;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

public class TaskCrafter extends AbstractFilterableTask {
    public static final ResourceLocation UID = new ResourceLocation(MaidOverdriveMod.MOD_ID, "crafter");

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    @Override
    public ItemStack getIcon() {
        return Items.CRAFTING_TABLE.getDefaultInstance();
    }

    @Nullable
    @Override
    public SoundEvent getAmbientSound(EntityMaid maid) {
        return SoundUtil.environmentSound(maid, InitSounds.MAID_IDLE.get(), 0.5f);
    }

    @Override
    public List<Pair<Integer, BehaviorControl<? super EntityMaid>>> createBrainTasks(EntityMaid maid) {
        return Lists.newArrayList(
                Pair.of(4, new com.maidoverdrive.ai.task.MaidSupplyRunTask()),
                Pair.of(5, new MaidCrafterTask())
        );
    }

    @Override
    public List<Pair<String, Predicate<EntityMaid>>> getConditionDescription(EntityMaid maid) {
        return Lists.newArrayList(
                Pair.of("has_chest", m -> BlockFilterHelper.getFilterData(m).getLinkedChest().isPresent()),
                Pair.of("has_recipes", m -> !BlockFilterHelper.getFilterData(m).getCrafterRecipes().isEmpty())
        );
    }
}
