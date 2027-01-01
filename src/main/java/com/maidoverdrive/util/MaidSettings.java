package com.maidoverdrive.util;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

/** Small per-maid preferences, saved on the maid herself. */
public final class MaidSettings {
    private static final String FOLLOW = "MaidOverdriveFollowRadius";
    private static final String QUIET = "MaidOverdriveQuiet";
    public static final int[] FOLLOW_STEPS = {0, 4, 6, 8, 12, 16, 24, 32};

    private static final String STOCK = "MaidOverdriveStock";
    public static final int[] STOCK_STEPS = {0, 16, 32, 64, 128, 256, 512};

    /** How many of each recipe's output a Crafter keeps on the shelf; 0 means no limit. */
    public static int stockTarget(EntityMaid maid) {
        return maid.getPersistentData().getInt(STOCK);
    }

    public static void setStockTarget(EntityMaid maid, int amount) {
        maid.getPersistentData().putInt(STOCK, Math.max(0, Math.min(amount, 512)));
    }

    /** 0 means Touhou Little Maid's own follow distance. */
    public static int followRadius(EntityMaid maid) {
        return maid.getPersistentData().getInt(FOLLOW);
    }

    public static void setFollowRadius(EntityMaid maid, int radius) {
        maid.getPersistentData().putInt(FOLLOW, Math.max(0, Math.min(radius, 32)));
    }

    public static boolean chatty(EntityMaid maid) {
        return !maid.getPersistentData().getBoolean(QUIET);
    }

    public static void toggleChatty(EntityMaid maid) {
        maid.getPersistentData().putBoolean(QUIET, chatty(maid));
    }

    private MaidSettings() {}
}
