package io.github.sst.remake.module.impl.gui;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.math.color.ColorHelper;
import net.minecraft.util.math.MathHelper;

/**
 * GUI visual polish module that slowly flows soft shadows underneath
 * ActiveMods (ModuleList), Watermark, and Compass with subtle depth variation.
 */
public final class FadeModule extends Module {
    public final SliderSetting speed = new SliderSetting("Speed", "Shadow flow speed", 0.80f, 0.15f, 2.50f, 0.05f);
    public final SliderSetting shadowFlow = new SliderSetting("Shadow Depth", "Shadow drift and depth variation", 1.00f, 0.0f, 1.60f, 0.05f);
    public final SliderSetting waveScale = new SliderSetting("Wave Scale", "Spatial frequency of the shadow wave", 1.00f, 0.30f, 2.50f, 0.05f);

    private static volatile FadeModule instance;

    public FadeModule() {
        super(Category.GUI, "Fade", "Slowly flows HUD shadows underneath ActiveMods, Watermark, and Compass.");
        instance = this;
    }

    public static FadeModule get() {
        FadeModule cached = instance;
        if (cached != null) return cached;
        if (Client.INSTANCE != null && Client.INSTANCE.moduleManager != null) {
            cached = Client.INSTANCE.moduleManager.getModule(FadeModule.class);
            instance = cached;
        }
        return cached;
    }

    public static boolean isActive() {
        FadeModule mod = get();
        return mod != null && mod.enabled;
    }

    /**
     * Evaluates a smooth two-harmonic wave in [0, 1] at screen coordinate (x, y).
     */
    public static float sampleWave(float x, float y, float phaseShift) {
        FadeModule mod = get();
        if (mod == null || !mod.enabled) return 1.0f;
        double timeSec = System.nanoTime() / 1_000_000_000.0;
        double t = timeSec * mod.speed.value * 1.15;
        double spatial = (x * 0.0026 + y * 0.0044) * mod.waveScale.value;
        double phase = t - spatial + phaseShift;
        double v = 0.5 + 0.36 * Math.sin(phase) + 0.14 * Math.sin(phase * 0.53 + 1.35);
        return MathHelper.clamp((float) v, 0.0f, 1.0f);
    }

    /**
     * Subtly modulates shadow opacity around baseAlpha with slow spatial-temporal breathing.
     */
    public static float shadowAlpha(float baseAlpha, float x, float y) {
        FadeModule mod = get();
        if (mod == null || !mod.enabled) return baseAlpha;
        float strength = mod.shadowFlow.value;
        if (strength <= 0.001f) return baseAlpha;
        float wave = sampleWave(x, y, 0.9f);
        float mult = 1.0f + (wave - 0.5f) * 0.56f * strength;
        return MathHelper.clamp(baseAlpha * mult, 0.0f, 0.95f);
    }

    /**
     * Gentle horizontal drift (in pixels) for flowing shadows underneath HUD elements.
     */
    public static float shadowOffsetX(float x, float y) {
        FadeModule mod = get();
        if (mod == null || !mod.enabled) return 0.0f;
        float strength = mod.shadowFlow.value;
        if (strength <= 0.001f) return 0.0f;
        double timeSec = System.nanoTime() / 1_000_000_000.0;
        double phase = timeSec * mod.speed.value * 0.95 - (x * 0.0020 + y * 0.0038) * mod.waveScale.value;
        return (float) (Math.sin(phase) * 11.0 * strength);
    }

    /**
     * Gentle vertical drift (in pixels) for flowing shadows underneath HUD elements.
     */
    public static float shadowOffsetY(float x, float y) {
        FadeModule mod = get();
        if (mod == null || !mod.enabled) return 0.0f;
        float strength = mod.shadowFlow.value;
        if (strength <= 0.001f) return 0.0f;
        double timeSec = System.nanoTime() / 1_000_000_000.0;
        double phase = timeSec * mod.speed.value * 0.72 - (x * 0.0022 + y * 0.0032) * mod.waveScale.value + 0.8;
        return (float) (Math.cos(phase) * 4.5 * strength);
    }

    /**
     * Steady crisp white color helper (text luminance fade disabled per user preference).
     */
    public static int whiteColor(int baseRgb, float x, float y, float alpha) {
        return ColorHelper.applyAlpha(baseRgb, MathHelper.clamp(alpha, 0.0f, 1.0f));
    }

    public static int whiteColor(float x, float y, float alpha) {
        return whiteColor(0xFFFFFFFF, x, y, alpha);
    }
}
