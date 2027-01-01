package com.maidoverdrive.data;

import com.github.tartaricacid.touhoulittlemaid.api.entity.data.TaskDataKey;
import com.github.tartaricacid.touhoulittlemaid.entity.data.TaskDataRegister;
import com.maidoverdrive.MaidOverdriveMod;
import net.minecraft.resources.ResourceLocation;

public final class OverdriveTaskDataKeys {
    public static final ResourceLocation BLOCK_FILTER_ID =
            new ResourceLocation(MaidOverdriveMod.MOD_ID, "block_filter");
    public static final ResourceLocation SOCIAL_DATA_ID =
            new ResourceLocation(MaidOverdriveMod.MOD_ID, "social_data");

    public static TaskDataKey<BlockFilterData> BLOCK_FILTER;
    public static TaskDataKey<MaidSocialData> SOCIAL_DATA;

    public static void registerAll(TaskDataRegister register) {
        BLOCK_FILTER = register.register(BLOCK_FILTER_ID, BlockFilterData.CODEC);
        SOCIAL_DATA = register.register(SOCIAL_DATA_ID, MaidSocialData.CODEC);
    }

    private OverdriveTaskDataKeys() {}
}
