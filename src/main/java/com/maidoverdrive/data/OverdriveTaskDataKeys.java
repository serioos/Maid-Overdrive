package com.maidoverdrive.data;

import com.github.tartaricacid.touhoulittlemaid.api.entity.data.TaskDataKey;
import com.github.tartaricacid.touhoulittlemaid.entity.data.TaskDataRegister;
import com.maidoverdrive.MaidOverdriveMod;
import net.minecraft.resources.ResourceLocation;

public final class OverdriveTaskDataKeys {
    public static final ResourceLocation BLOCK_FILTER_ID =
            new ResourceLocation(MaidOverdriveMod.MOD_ID, "block_filter");

    public static TaskDataKey<BlockFilterData> BLOCK_FILTER;

    public static void registerAll(TaskDataRegister register) {
        BLOCK_FILTER = register.register(BLOCK_FILTER_ID, BlockFilterData.CODEC);
    }

    private OverdriveTaskDataKeys() {}
}
