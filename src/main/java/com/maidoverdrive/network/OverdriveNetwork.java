package com.maidoverdrive.network;

import com.maidoverdrive.MaidOverdriveMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

public final class OverdriveNetwork {
    private static final String PROTOCOL_VERSION = "6";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(MaidOverdriveMod.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    public static void register() {
        int id = 0;
        CHANNEL.registerMessage(
                id++,
                SyncBlockFilterPacket.class,
                SyncBlockFilterPacket::encode,
                SyncBlockFilterPacket::decode,
                SyncBlockFilterPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
        CHANNEL.registerMessage(
                id++,
                SyncMaidStatusPacket.class,
                SyncMaidStatusPacket::encode,
                SyncMaidStatusPacket::decode,
                SyncMaidStatusPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
        CHANNEL.registerMessage(
                id++,
                OpenChestFilterPacket.class,
                OpenChestFilterPacket::encode,
                OpenChestFilterPacket::decode,
                OpenChestFilterPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
        CHANNEL.registerMessage(
                id++,
                SyncChestFilterPacket.class,
                SyncChestFilterPacket::encode,
                SyncChestFilterPacket::decode,
                SyncChestFilterPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
        CHANNEL.registerMessage(
                id++,
                ToggleAutoAttackPacket.class,
                ToggleAutoAttackPacket::encode,
                ToggleAutoAttackPacket::decode,
                ToggleAutoAttackPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
        CHANNEL.registerMessage(
                id++,
                HouseholdReportPacket.class,
                HouseholdReportPacket::encode,
                HouseholdReportPacket::decode,
                HouseholdReportPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
        CHANNEL.registerMessage(
                id++,
                HouseholdActionPacket.class,
                HouseholdActionPacket::encode,
                HouseholdActionPacket::decode,
                HouseholdActionPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
    }

    private OverdriveNetwork() {}
}
