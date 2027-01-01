package com.maidoverdrive.gui;

import com.maidoverdrive.network.HouseholdReportPacket;
import net.minecraft.client.Minecraft;

import java.util.List;

/** Client-only entry point, so dedicated servers never load screen classes. */
public final class ClientHouseholdHelper {

    public static void show(List<HouseholdReportPacket.Entry> entries, boolean refresh) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof HouseholdScreen screen) {
            screen.update(entries);
        } else if (!refresh && mc.screen == null) {
            mc.setScreen(new HouseholdScreen(entries));
        }
    }

    private ClientHouseholdHelper() {}
}
