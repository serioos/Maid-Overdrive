package com.maidoverdrive.client;

import com.maidoverdrive.MaidOverdriveMod;
import com.maidoverdrive.config.MaidOverdriveConfig;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Head-snap camera tilt: a hard roll to one side that wobbles back, plus a small pitch kick.
 * Scales with vanilla's "Damage Tilt" accessibility slider and our own impactShakeStrength.
 */
@Mod.EventBusSubscriber(modid = MaidOverdriveMod.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CameraShakeHandler {
    private static float strength = 0.0f;
    private static int duration = 0;
    private static int age = 0;
    private static float side = 1.0f;

    public static void start(float newStrength, int newDuration) {
        float scale = Minecraft.getInstance().options.damageTiltStrength().get().floatValue()
                * MaidOverdriveConfig.IMPACT_SHAKE_STRENGTH.get().floatValue();
        strength = newStrength * scale;
        duration = Math.max(1, newDuration);
        age = 0;
        side = -side; // alternate sides so a flurry really rattles
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && age < duration && !Minecraft.getInstance().isPaused()) {
            age++;
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (age >= duration || strength <= 0.0f) return;
        float t = age + (float) event.getPartialTick();
        float left = Math.max(0.0f, 1.0f - t / duration);
        float falloff = left * left;
        event.setRoll(event.getRoll() + side * strength * falloff * (float) Math.cos(t * 0.9f));
        event.setPitch(event.getPitch() + strength * 0.4f * falloff * (float) Math.sin(t * 1.4f));
    }

    private CameraShakeHandler() {}
}
