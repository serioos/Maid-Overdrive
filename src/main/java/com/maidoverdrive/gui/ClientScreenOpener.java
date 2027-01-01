package com.maidoverdrive.gui;

import com.maidoverdrive.network.OpenMaidManagementPacket;
import com.maidoverdrive.network.OpenMerchantBarterPacket;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

@OnlyIn(Dist.CLIENT)
public final class ClientScreenOpener {

    public static void openWandRadialMenu(String currentBindTarget) {
        Minecraft.getInstance().setScreen(new WandRadialMenuScreen(currentBindTarget));
    }

    public static void openMaidManagement(OpenMaidManagementPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        int prevSelectedId = -1;
        if (mc.screen instanceof MaidManagementScreen existing) {
            prevSelectedId = existing.getSelectedMaidId();
        }
        mc.setScreen(new MaidManagementScreen(packet, prevSelectedId));
    }

    public static void openFoodPicker(int maidEntityId, String maidName) {
        Minecraft.getInstance().setScreen(new MaidFoodPickerScreen(maidEntityId, maidName));
    }

    public static void openChronicle(List<String> chronicleLines, long[] stats) {
        Minecraft.getInstance().setScreen(new HouseholdChronicleScreen(chronicleLines, stats));
    }

    public static void openMerchantBarter(OpenMerchantBarterPacket packet) {
        Minecraft.getInstance().setScreen(new MerchantBarterScreen(packet));
    }

    private ClientScreenOpener() {}
}
