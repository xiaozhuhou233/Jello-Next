package io.github.sst.remake.module.impl.render;

import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.EndTickEvent;
import io.github.sst.remake.event.impl.game.render.Render3DEvent;
import io.github.sst.remake.event.impl.game.render.RenderWorldLastEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.render.effect.FloatingFogRenderer;
import io.github.sst.remake.module.impl.render.effect.FogBlurRenderer;
import io.github.sst.remake.module.impl.render.effect.HazeRenderer;
import io.github.sst.remake.module.impl.render.effect.LineGlyphsRenderer;
import io.github.sst.remake.module.impl.render.effect.RainReflectionRenderer;
import io.github.sst.remake.module.impl.render.effect.RainSurface;
import io.github.sst.remake.module.impl.render.effect.WhiteDrizzleRenderer;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ColorSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.monet.AlbumPalette.Role;
import net.minecraft.block.enums.CameraSubmersionType;

/**
 * Unified World Render atmosphere & shader suite combining Fog Blur, Floating Fog,
 * Haze Filter, Rain Reflections, White Drizzle, and Weather Color — each with its own
 * independent toggle and full parameter controls.
 */
public class WorldEffectModule extends Module {
    private static WorldEffectModule instance;
    private static boolean snowPass;

    // 1. Fog Blur
    public final BooleanSetting fogBlur = new BooleanSetting("Fog Blur", "Radial depth fog that blurs and tints the distance", false);
    public final SliderSetting fogDistance = new SliderSetting("Fog Distance", "Fog clear radius around the player", 24, 4, 256, 1)
            .hide(() -> !fogBlur.value);
    public final SliderSetting fogFade = new SliderSetting("Fog Fade", "Fog transition width", 48, 4, 256, 1)
            .hide(() -> !fogBlur.value);
    public final BooleanSetting fogClientColor = new BooleanSetting("Fog Client Color", "Tint the blurred scene with the fog color", true)
            .hide(() -> !fogBlur.value);
    public final ColorSetting fogColor = new ColorSetting("Fog Color", "Fog tint color", 0xFF829CAD)
            .hide(() -> !fogBlur.value || !fogClientColor.value);
    public final SliderSetting fogTint = new SliderSetting("Fog Tint", "Strength of the fog color overlay", 0.5F, 0.05F, 0.95F, 0.05F)
            .hide(() -> !fogBlur.value || !fogClientColor.value);

    // 2. Floating Fog
    public final BooleanSetting floatingFog = new BooleanSetting("Floating Fog", "Volumetric drifting mist and floating dust motes", false);
    public final SliderSetting driftDensity = new SliderSetting("Drift Density", "Density of the drifting fog", 58, 0, 100, 1)
            .hide(() -> !floatingFog.value);
    public final SliderSetting driftRange = new SliderSetting("Drift Range", "Radius of the fog volume", 56, 16, 96, 1)
            .hide(() -> !floatingFog.value);
    public final SliderSetting driftSpeed = new SliderSetting("Drift Speed", "How fast the fog drifts", 100, 0, 200, 5)
            .hide(() -> !floatingFog.value);
    public final ColorSetting driftColor = new ColorSetting("Drift Color", "Drifting fog color", 0xFF829CAD)
            .hide(() -> !floatingFog.value);
    public final BooleanSetting floatingParticles = new BooleanSetting("Floating Particles", "Draw floating dust motes", true)
            .hide(() -> !floatingFog.value);

    // 3. Haze Filter
    public final BooleanSetting hazeFilter = new BooleanSetting("Haze Filter", "Dreamy chromatic dispersion, bloom overexposure and soft haze", false);
    public final SliderSetting hazeIntensity = new SliderSetting("Haze Intensity", "Overall haze strength", 0.9F, 0.0F, 1.0F, 0.05F)
            .hide(() -> !hazeFilter.value);
    public final SliderSetting hazeDispersion = new SliderSetting("Dispersion", "Chromatic dispersion amount", 0.85F, 0.0F, 1.0F, 0.05F)
            .hide(() -> !hazeFilter.value);
    public final SliderSetting hazeOverexposure = new SliderSetting("Overexposure", "Highlight bloom and lift", 0.85F, 0.0F, 1.0F, 0.05F)
            .hide(() -> !hazeFilter.value);
    public final SliderSetting hazeSoftness = new SliderSetting("Haze Softness", "Blend toward the blurred scene", 0.85F, 0.0F, 1.0F, 0.05F)
            .hide(() -> !hazeFilter.value);
    public final SliderSetting hazeExitFlash = new SliderSetting("Exit Flash", "Brightness flash when leaving dark areas", 0.9F, 0.0F, 1.0F, 0.05F)
            .hide(() -> !hazeFilter.value);
    public final BooleanSetting hazeAdaptive = new BooleanSetting("Terrain Adaptive", "Scale the haze with sky exposure", true)
            .hide(() -> !hazeFilter.value);

    // 4. Rain Reflections
    public final BooleanSetting rainReflections = new BooleanSetting("Rain Reflections", "Wet ground reflections with glossy puddles and ripples", false);
    public final ModeSetting reflectionQuality = new ModeSetting("Reflection Quality", "Screen-space reflection quality", "Classic", "Classic", "Cinematic SSR")
            .hide(() -> !rainReflections.value);

    // 5. White Drizzle
    public final BooleanSetting whiteDrizzle = new BooleanSetting("White Drizzle", "Replace falling rain with fine white streaks swaying in a breeze", false);
    public final SliderSetting drizzleDensity = new SliderSetting("Drizzle Density", "Density of the drizzle streaks", 100, 25, 180, 5)
            .hide(() -> !whiteDrizzle.value);
    public final SliderSetting drizzleOpacity = new SliderSetting("Drizzle Opacity", "Opacity of the drizzle streaks", 80, 10, 100, 5)
            .hide(() -> !whiteDrizzle.value);
    public final SliderSetting drizzleLength = new SliderSetting("Drizzle Length", "Length multiplier of the streaks", 1.0F, 0.5F, 2.0F, 0.05F)
            .hide(() -> !whiteDrizzle.value);
    public final SliderSetting drizzleBreeze = new SliderSetting("Drizzle Breeze", "How much the streaks sway", 1.0F, 0.0F, 2.0F, 0.05F)
            .hide(() -> !whiteDrizzle.value);

    // 6. Weather Color
    public final BooleanSetting weatherColor = new BooleanSetting("Weather Color", "Tint falling rain and snow independently", false);
    public final ColorSetting rainColor = new ColorSetting("Rain Color", "Tint of falling rain", -1)
            .hide(() -> !weatherColor.value);
    public final ColorSetting snowColor = new ColorSetting("Snow Color", "Tint of falling snow", -1)
            .hide(() -> !weatherColor.value);

    // 7. Line Glyphs (Floating 3D geometric lines & glowing nodes in the sky/air)
    public final BooleanSetting lineGlyphs = new BooleanSetting("Line Glyphs", "Floating 3D geometric polylines & glowing nodes in the air", true);
    public final SliderSetting glyphsCount = new SliderSetting("Glyphs Count", "Number of active floating geometric glyphs", 55, 10, 200, 5)
            .hide(() -> !lineGlyphs.value);
    public final BooleanSetting glyphsSlowSpeed = new BooleanSetting("Glyph Slow Speed", "Slower, calmer geometric line growth", false)
            .hide(() -> !lineGlyphs.value);
    public final SliderSetting glyphsOpacity = new SliderSetting("Glyph Opacity", "Brightness of floating geometric lines", 0.85F, 0.2F, 1.0F, 0.05F)
            .hide(() -> !lineGlyphs.value);

    private final FogBlurRenderer fogBlurRenderer = new FogBlurRenderer();
    private final FloatingFogRenderer floatingFogRenderer = new FloatingFogRenderer();
    private final HazeRenderer hazeRenderer = new HazeRenderer();
    private final RainReflectionRenderer rainReflectionRenderer = new RainReflectionRenderer();
    private final RainSurface rainSurface = new RainSurface();
    private final WhiteDrizzleRenderer whiteDrizzleRenderer = new WhiteDrizzleRenderer();
    private final LineGlyphsRenderer lineGlyphsRenderer = new LineGlyphsRenderer();

    public WorldEffectModule() {
        super("WorldEffect", "Unified fog, haze, rain reflections, drizzle and weather tint effects.", Category.WORLD_RENDER);
        instance = this;

        fogBlur.addListener(s -> {
            if (s.value) fogBlurRenderer.reset();
            else fogBlurRenderer.dispose();
        });
        floatingFog.addListener(s -> {
            if (s.value) floatingFogRenderer.reset();
            else floatingFogRenderer.dispose();
        });
        hazeFilter.addListener(s -> {
            if (s.value) hazeRenderer.reset();
            else hazeRenderer.dispose();
        });
        rainReflections.addListener(s -> {
            if (s.value) rainReflectionRenderer.reset();
            else {
                rainSurface.clear();
                rainReflectionRenderer.dispose();
            }
        });
        whiteDrizzle.addListener(s -> {
            if (s.value) whiteDrizzleRenderer.reset();
            else whiteDrizzleRenderer.dispose();
        });
        lineGlyphs.addListener(s -> {
            if (!s.value) lineGlyphsRenderer.clear();
        });
    }

    public static boolean isWhiteDrizzleActive() {
        return instance != null && instance.enabled && instance.whiteDrizzle.value;
    }

    /** Fast gate so WorldDepthSnapshot & WorldRenderCapture do zero GPU blits when no world shader pass is active. */
    public static boolean needsWorldPostProcess() {
        if (instance == null || !instance.enabled) return false;
        return instance.fogBlur.value
                || instance.floatingFog.value
                || instance.hazeFilter.value
                || instance.rainReflections.value
                || instance.whiteDrizzle.value;
    }

    public static void setSnowPass(boolean snow) {
        snowPass = snow;
    }

    public static boolean isSnowPass() {
        return snowPass;
    }

    /** Applies the configured weather tint (and Monet album tint) to a vanilla precipitation vertex color. */
    public static int tintWeather(int original, boolean snow) {
        if (instance != null && instance.enabled && instance.weatherColor.value) {
            int rgb = (snow ? instance.snowColor : instance.rainColor).getValue() & 0xffffff;
            if (rgb != 0xffffff) original = (original & 0xff000000) | rgb;
        }
        if (!snow && MonetModule.amount() > 0) {
            int red = (original >>> 16 & 255) * 70 / 255;
            int green = (original >>> 8 & 255) * 103 / 255;
            int blue = (original & 255) * 195 / 255;
            int alpha = Math.round((original >>> 24) * (1 - (.44f - .23f * MonetModule.boost()) * MonetModule.amount()));
            original = alpha << 24 | red << 16 | green << 8 | blue;
        }
        return MonetModule.tint(snow ? Role.SNOW : Role.RAIN, original);
    }

    @Override
    public void onEnable() {
        resetAll();
    }

    @Override
    public void onDisable() {
        disposeAll();
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        disposeAll();
        resetAll();
    }

    private void resetAll() {
        fogBlurRenderer.reset();
        floatingFogRenderer.reset();
        hazeRenderer.reset();
        rainReflectionRenderer.reset();
        whiteDrizzleRenderer.reset();
    }

    private void disposeAll() {
        rainSurface.clear();
        fogBlurRenderer.dispose();
        floatingFogRenderer.dispose();
        hazeRenderer.dispose();
        rainReflectionRenderer.dispose();
        whiteDrizzleRenderer.dispose();
        lineGlyphsRenderer.clear();
    }

    @Subscribe
    public void onTick(EndTickEvent event) {
        if (lineGlyphs.value) {
            lineGlyphsRenderer.tick(Math.round(glyphsCount.value), glyphsSlowSpeed.value);
        }
        if (!rainReflections.value || "Classic".equals(reflectionQuality.value)
                || client.world == null || !client.world.getDimension().hasSkyLight()) {
            rainSurface.clear();
            return;
        }
        if (!client.isPaused()) {
            rainSurface.tick(client.world);
        }
    }

    @Subscribe
    public void onRender3D(Render3DEvent event) {
        if (client.world == null || client.player == null || !lineGlyphs.value) return;
        float tickDelta = client.getRenderTickCounter().getTickProgress(false);
        lineGlyphsRenderer.render(tickDelta, glyphsOpacity.value);
    }

    /**
     * Executes all enabled world shader passes in their exact layered order:
     * 1. White Drizzle -> 2. Fog Blur -> 3. Rain Reflections -> 4. Floating Fog -> 5. Haze Filter.
     */
    @Subscribe(priority = Priority.NORMAL)
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        if (client.world == null || client.player == null) return;

        CameraSubmersionType submersion = client.gameRenderer.getCamera().getSubmersionType();
        boolean submerged = submersion == CameraSubmersionType.WATER
                || submersion == CameraSubmersionType.LAVA
                || submersion == CameraSubmersionType.POWDER_SNOW;

        if (whiteDrizzle.value) {
            whiteDrizzleRenderer.render(event, drizzleDensity.value, drizzleOpacity.value, drizzleLength.value, drizzleBreeze.value);
        }

        if (fogBlur.value) {
            fogBlurRenderer.render(event, fogDistance.value, fogFade.value, fogClientColor.value, fogColor.getValue(), fogTint.value);
        }

        if (rainReflections.value && !submerged && client.world.getDimension().hasSkyLight()) {
            float rain = client.world.getRainGradient(event.tickDelta);
            RainSurface film = "Cinematic SSR".equals(reflectionQuality.value) ? rainSurface : null;
            if (rain > 0.01F || (film != null && film.wet())) {
                rainReflectionRenderer.render(event, rain, film);
            }
        }

        if (floatingFog.value && !submerged) {
            floatingFogRenderer.render(event, driftDensity.value / 100.0F, driftRange.value, driftSpeed.value / 100.0F,
                    driftColor.getValue(), floatingParticles.value);
        }

        if (hazeFilter.value) {
            hazeRenderer.render(event, hazeIntensity.value, hazeDispersion.value, hazeOverexposure.value,
                    hazeSoftness.value, hazeExitFlash.value, hazeAdaptive.value);
        }
    }
}
