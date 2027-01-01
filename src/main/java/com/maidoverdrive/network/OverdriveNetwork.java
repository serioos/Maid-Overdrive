package com.maidoverdrive.network;

import com.maidoverdrive.MaidOverdriveMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

public final class OverdriveNetwork {
    private static final String PROTOCOL_VERSION = "7";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(MaidOverdriveMod.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    public static void register() {
        int id = 0;
        CHANNEL.registerMessage(id++, SyncBlockFilterPacket.class,
                SyncBlockFilterPacket::encode, SyncBlockFilterPacket::decode, SyncBlockFilterPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, SyncMaidStatusPacket.class,
                SyncMaidStatusPacket::encode, SyncMaidStatusPacket::decode, SyncMaidStatusPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, OpenChestFilterPacket.class,
                OpenChestFilterPacket::encode, OpenChestFilterPacket::decode, OpenChestFilterPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, SyncChestFilterPacket.class,
                SyncChestFilterPacket::encode, SyncChestFilterPacket::decode, SyncChestFilterPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, ToggleAutoAttackPacket.class,
                ToggleAutoAttackPacket::encode, ToggleAutoAttackPacket::decode, ToggleAutoAttackPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        // Update 2.0 Phase 2 packets
        CHANNEL.registerMessage(id++, SetWandModePacket.class,
                SetWandModePacket::encode, SetWandModePacket::decode, SetWandModePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, RequestMaidManagementPacket.class,
                RequestMaidManagementPacket::encode, RequestMaidManagementPacket::decode, RequestMaidManagementPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, OpenMaidManagementPacket.class,
                OpenMaidManagementPacket::encode, OpenMaidManagementPacket::decode, OpenMaidManagementPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, MaidManagementActionPacket.class,
                MaidManagementActionPacket::encode, MaidManagementActionPacket::decode, MaidManagementActionPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        // Update 2.0 Phase 3 packets
        CHANNEL.registerMessage(id++, OpenFoodPickerPacket.class,
                OpenFoodPickerPacket::encode, OpenFoodPickerPacket::decode, OpenFoodPickerPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, SelectCookedFoodPacket.class,
                SelectCookedFoodPacket::encode, SelectCookedFoodPacket::decode, SelectCookedFoodPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, OpenChroniclePacket.class,
                OpenChroniclePacket::encode, OpenChroniclePacket::decode, OpenChroniclePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // Update 2.0 Phase 4 packets
        CHANNEL.registerMessage(id++, OpenMerchantBarterPacket.class,
                OpenMerchantBarterPacket::encode, OpenMerchantBarterPacket::decode, OpenMerchantBarterPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, ExecuteMerchantBarterPacket.class,
                ExecuteMerchantBarterPacket::encode, ExecuteMerchantBarterPacket::decode, ExecuteMerchantBarterPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, CameraShakePacket.class,
                CameraShakePacket::encode, CameraShakePacket::decode, CameraShakePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    private OverdriveNetwork() {}
}
