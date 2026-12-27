package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.processor.impl.HudProcessor;
import io.github.sst.remake.util.porting.CoreRenderer;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.font.TrueTypeFont;

/**
 * Dynamic low-saturation design tokens, easing curves, typography, and borderless
 * Win11 Fluent Acrylic drawing primitives with smooth live palette transitions.
 */
public final class AetherisPalette {
    // Static baseline fallbacks (Mist Slate)
    public static final int SURFACE = 0x131314;
    public static final int SURFACE_LOWEST = 0x0E0E0F;
    public static final int SURFACE_LOW = 0x1B1C1C;
    public static final int SURFACE_CONTAINER = 0x1F2020;
    public static final int SURFACE_HIGH = 0x2A2A2B;
    public static final int SURFACE_HIGHEST = 0x343536;
    public static final int SURFACE_BRIGHT = 0x39393A;

    public static final int PRIMARY = 0xB9C8D7;
    public static final int ON_PRIMARY = 0x24323E;
    public static final int PRIMARY_CONTAINER = 0x8392A1;
    public static final int ON_PRIMARY_CONTAINER = 0x15242F;

    public static final int ON_SURFACE = 0xE4E2E3;
    public static final int ON_SURFACE_VARIANT = 0xC4C7CB;
    public static final int OUTLINE = 0x8E9196;
    public static final int OUTLINE_VARIANT = 0x43474B;

    public static final int STATUS_ACTIVE = 0x7E9F8B;
    public static final int STATUS_CAUTION = 0xB59A6B;
    public static final int TERTIARY = 0xE1C0A8;
    public static final int SLIDER_RING = 0x3A4855;

    // Border radii
    public static final float RADIUS_SM = 8.0F;
    public static final float RADIUS_CARD = 10.0F;
    public static final float RADIUS_MD = 14.0F;

    // Global selectable client UI font families with per-family optical scaling so proportions stay balanced across every font.
    // Artistic display fonts (visual_next_artistic.ttf / mode_artistic.ttf) remain completely untouched!
    public enum ClientFontFamily {
        GOOGLE_SANS("Google Sans", "font/GoogleSans-Bold.ttf", "font/GoogleSans-Medium.ttf", "font/GoogleSans-Medium.ttf", 1.00F),
        INTER("Inter", "font/Inter-Bold.ttf", "font/Inter-Medium.ttf", "font/Inter-Medium.ttf", 0.96F),
        SF_UI("SF UI", "font/SF-UI-Display-Bold.ttf", "font/SF-UI-Display-Medium.ttf", "font/SF-UI-Display-Medium.ttf", 1.00F),
        PLUS_JAKARTA("Jakarta", "font/Jakarta-Bold.ttf", "font/Jakarta-Medium.ttf", "font/Jakarta-Medium.ttf", 0.96F),
        ROBOTO("Roboto", "font/Roboto-Bold.ttf", "font/Roboto-Medium.ttf", "font/Roboto-Medium.ttf", 1.00F),
        HELVETICA("Helvetica", "font/helvetica-neue medium.ttf", "font/helvetica-neue medium.ttf", "font/regular.ttf", 1.02F);

        public final String displayName;
        final String boldPath;
        final String mediumPath;
        final String regularPath;
        final float opticalScale;

        ClientFontFamily(String displayName, String boldPath, String mediumPath, String regularPath, float opticalScale) {
            this.displayName = displayName;
            this.boldPath = boldPath;
            this.mediumPath = mediumPath;
            this.regularPath = regularPath;
            this.opticalScale = opticalScale;
        }

        public static String[] displayNames() {
            ClientFontFamily[] all = values();
            String[] names = new String[all.length];
            for (int i = 0; i < all.length; i++) names[i] = all[i].displayName;
            return names;
        }

        public static ClientFontFamily fromName(String raw) {
            if (raw != null) {
                for (ClientFontFamily f : values()) {
                    if (f.displayName.equalsIgnoreCase(raw.trim())) return f;
                }
            }
            return GOOGLE_SANS;
        }
    }

    private static final class FontPack {
        final TrueTypeFont headlineLg;
        final TrueTypeFont headlineMd;
        final TrueTypeFont titleSm;
        final TrueTypeFont bodyMd;
        final TrueTypeFont labelLg;
        final TrueTypeFont labelSm;
        final TrueTypeFont chatBody;
        final TrueTypeFont chatBold;
        final TrueTypeFont monoSm;

        FontPack(ClientFontFamily family) {
            float s = family.opticalScale;
            this.headlineLg = loadPair(family.boldPath, 20.0F * s);
            this.headlineMd = loadPair(family.boldPath, 16.0F * s);
            this.titleSm = loadPair(family.boldPath, 14.5F * s);
            this.bodyMd = loadPair(family.mediumPath, 13.0F * s);
            this.labelLg = loadPair(family.boldPath, 13.0F * s);
            this.labelSm = loadPair(family.boldPath, 12.0F * s);
            this.chatBody = loadPair(family.mediumPath, 12.5F * s);
            this.chatBold = loadPair(family.boldPath, 13.0F * s);
            this.monoSm = loadPair(family.boldPath, 11.5F * s);
        }
    }

    private static final java.util.Map<TrueTypeFont, TrueTypeFont> HI_DPI_MAP = new java.util.IdentityHashMap<>();
    private static final java.util.EnumMap<ClientFontFamily, FontPack> FONT_PACKS = new java.util.EnumMap<>(ClientFontFamily.class);

    private static TrueTypeFont loadPair(String path, float ptSize) {
        float rounded = Math.max(9.0F, Math.round(ptSize * 2.0F) * 0.5F);
        TrueTypeFont f1 = FontUtils.loadAntiAliasedFont(path, rounded);
        TrueTypeFont f2 = FontUtils.loadAntiAliasedFont(path, rounded * 2.0F);
        f1.setHiDpiPartner(f2, true);
        HI_DPI_MAP.put(f1, f2);
        return f1;
    }

    private static FontPack activePack() {
        ClientFontFamily fam = io.github.sst.remake.module.impl.gui.VisualThemeModule.activeFontFamily();
        return FONT_PACKS.computeIfAbsent(fam, FontPack::new);
    }

    // Crisp high-legibility Syne Bold geometric artistic display font (2x supersampled hi-DPI)
    private static final class ArtisticFonts {
        static final TrueTypeFont ISLAND_ART = loadPair("font/visual_next_artistic.ttf", 15.0F);
    }

    public static TrueTypeFont headlineLg() { return activePack().headlineLg; }
    public static TrueTypeFont headlineMd() { return activePack().headlineMd; }
    public static TrueTypeFont titleSm() { return activePack().titleSm; }
    public static TrueTypeFont bodyMd() { return activePack().bodyMd; }
    public static TrueTypeFont labelLg() { return activePack().labelLg; }
    public static TrueTypeFont labelSm() { return activePack().labelSm; }
    public static TrueTypeFont chatBody() { return activePack().chatBody; }
    public static TrueTypeFont chatBold() { return activePack().chatBold; }
    public static TrueTypeFont monoSm() { return activePack().monoSm; }
    public static TrueTypeFont islandArt() { return ArtisticFonts.ISLAND_ART; }
    public static TrueTypeFont googleSansMd() { return activePack().labelLg; }
    public static TrueTypeFont googleSansSm() { return activePack().chatBody; }

    public static TrueTypeFont hiDpiCounterpart(TrueTypeFont font) {
        return font == null ? null : HI_DPI_MAP.get(font);
    }

    // Live animated palette state (smoothly transitions between low-saturation palettes & Wallpaper Auto)
    private static ClientColorPalette fromPalette = ClientColorPalette.MIST_SLATE;
    private static ClientColorPalette targetPalette = ClientColorPalette.MIST_SLATE;
    private static float paletteBlend = 1.0F;
    private static long lastPaletteTickNs = 0L;
    private static float smoothedWallpaperHue = -1.0F;
    private static long lastHueTickNs = 0L;
    private static ClientColorPalette.MorandiTokens cachedLiveTokens = null;
    private static long cachedLiveTokensNs = 0L;
    private static final float[] SMOKE_HSB_BUF = new float[3];

    private AetherisPalette() {}

    public static ClientColorPalette activePalette() {
        return targetPalette;
    }

    public static void setActivePalette(ClientColorPalette palette, boolean animate) {
        if (palette == null) palette = ClientColorPalette.MIST_SLATE;
        if (palette == targetPalette && paletteBlend >= 0.999F) return;
        if (!animate) {
            fromPalette = palette;
            targetPalette = palette;
            paletteBlend = 1.0F;
        } else {
            fromPalette = targetPalette;
            targetPalette = palette;
            paletteBlend = 0.0F;
            lastPaletteTickNs = System.nanoTime();
        }
        invalidateTokenCache();
    }

    public static void invalidateTokenCache() {
        cachedLiveTokens = null;
        cachedLiveTokensNs = 0L;
    }

    private static ClientColorPalette.MorandiTokens resolveTokens(ClientColorPalette pal) {
        if (pal == ClientColorPalette.WALLPAPER_AUTO) {
            float targetHue = MenuBackgroundManager.INSTANCE.activeAccentHue();
            long now = System.nanoTime();
            if (smoothedWallpaperHue < 0.0F) {
                smoothedWallpaperHue = targetHue;
                lastHueTickNs = now;
            } else {
                float dt = MathHelper.clamp((now - lastHueTickNs) / 1_000_000_000.0F, 0.001F, 0.08F);
                lastHueTickNs = now;
                float diff = targetHue - smoothedWallpaperHue;
                while (diff > 0.5F) diff -= 1.0F;
                while (diff < -0.5F) diff += 1.0F;
                smoothedWallpaperHue += diff * (1.0F - (float) Math.exp(-7.0 * dt));
                smoothedWallpaperHue -= (float) Math.floor(smoothedWallpaperHue);
            }
            return ClientColorPalette.deriveMorandiFromHue(smoothedWallpaperHue);
        }
        return new ClientColorPalette.MorandiTokens(
                pal.primary, pal.onPrimary, pal.primaryContainer, pal.onPrimaryContainer, pal.sliderRing,
                pal.surface, pal.surfaceLowest, pal.surfaceContainer, pal.surfaceHigh, pal.surfaceBright,
                pal.statusActive, pal.presetSwatches
        );
    }

    private static float currentBlend() {
        if (paletteBlend >= 1.0F) return 1.0F;
        long now = System.nanoTime();
        float dt = lastPaletteTickNs == 0L
                ? 0.016F
                : MathHelper.clamp((now - lastPaletteTickNs) / 1_000_000_000.0F, 0.001F, 0.08F);
        lastPaletteTickNs = now;
        paletteBlend = Math.min(1.0F, paletteBlend + dt * 4.2F);
        return fluentEase(paletteBlend);
    }

    private static int blendRgb(int rgbA, int rgbB) {
        float t = currentBlend();
        if (t >= 0.999F || rgbA == rgbB) return rgbB;
        int rA = (rgbA >> 16) & 0xFF, gA = (rgbA >> 8) & 0xFF, bA = rgbA & 0xFF;
        int rB = (rgbB >> 16) & 0xFF, gB = (rgbB >> 8) & 0xFF, bB = rgbB & 0xFF;
        int r = Math.round(rA + (rB - rA) * t);
        int g = Math.round(gA + (gB - gA) * t);
        int b = Math.round(bA + (bB - bA) * t);
        return (r << 16) | (g << 8) | b;
    }

    private static ClientColorPalette.MorandiTokens resolveLiveTokens() {
        long now = System.nanoTime();
        if (cachedLiveTokens != null && (now - cachedLiveTokensNs) < 4_000_000L) {
            return cachedLiveTokens;
        }
        ClientColorPalette.MorandiTokens base = (currentBlend() >= 0.999F)
                ? resolveTokens(targetPalette)
                : io.github.sst.remake.util.monet.NgMonetPalette.lerpTokens(
                        resolveTokens(fromPalette), resolveTokens(targetPalette), currentBlend());
        ClientColorPalette.MorandiTokens resolved = base;
        if (io.github.sst.remake.module.impl.render.MonetModule.isNgMonetActive()) {
            ClientColorPalette.MorandiTokens monet = io.github.sst.remake.module.impl.render.MonetModule.ngTokens();
            if (monet != null) {
                resolved = io.github.sst.remake.util.monet.NgMonetPalette.lerpTokens(
                        base, monet, io.github.sst.remake.module.impl.render.MonetModule.ngBlendAmount());
            }
        }
        cachedLiveTokens = resolved;
        cachedLiveTokensNs = now;
        return resolved;
    }

    public static int primary() { return resolveLiveTokens().primary; }
    public static int onPrimary() { return resolveLiveTokens().onPrimary; }
    public static int primaryContainer() { return resolveLiveTokens().primaryContainer; }
    public static int onPrimaryContainer() { return resolveLiveTokens().onPrimaryContainer; }
    public static int sliderRing() { return resolveLiveTokens().sliderRing; }
    public static int surface() { return resolveLiveTokens().surface; }
    public static int surfaceLowest() { return resolveLiveTokens().surfaceLowest; }
    public static int surfaceContainer() { return resolveLiveTokens().surfaceContainer; }
    public static int surfaceHigh() { return resolveLiveTokens().surfaceHigh; }
    public static int surfaceBright() { return resolveLiveTokens().surfaceBright; }
    public static int statusActive() { return resolveLiveTokens().statusActive; }
    public static int[] presetSwatches() { return resolveLiveTokens().presetSwatches; }

    public static ClientColorPalette.MorandiTokens previewTokensFor(ClientColorPalette pal) {
        return resolveTokens(pal);
    }

    public static int rgba(int rgb, float alpha) {
        int a = MathHelper.clamp(Math.round(alpha * 255.0F), 0, 255);
        return (a << 24) | (rgb & 0x00FFFFFF);
    }

    public static int lerpRgba(int rgbA, int rgbB, float t, float alpha) {
        float c = MathHelper.clamp(t, 0.0F, 1.0F);
        int rA = (rgbA >> 16) & 0xFF, gA = (rgbA >> 8) & 0xFF, bA = rgbA & 0xFF;
        int rB = (rgbB >> 16) & 0xFF, gB = (rgbB >> 8) & 0xFF, bB = rgbB & 0xFF;
        int r = Math.round(rA + (rB - rA) * c);
        int g = Math.round(gA + (gB - gA) * c);
        int b = Math.round(bA + (bB - bA) * c);
        int a = MathHelper.clamp(Math.round(alpha * 255.0F), 0, 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Approximates cubic-bezier(0.2, 0, 0, 1) (Fluent / Material standard decelerate). */
    public static float fluentEase(float t) {
        float x = MathHelper.clamp(t, 0.0F, 1.0F);
        float inv = 1.0F - x;
        return 1.0F - inv * inv * inv * (1.0F - 0.15F * x);
    }

    /** Subtle spring-like settle curve for popovers & modals. */
    public static float easeOutBackSoft(float t) {
        float x = MathHelper.clamp(t, 0.0F, 1.0F);
        float c1 = 1.15F;
        float c3 = c1 + 1.0F;
        float u = x - 1.0F;
        return 1.0F + c3 * u * u * u + c1 * u * u;
    }

    public static float approach(float current, float target, float speed, float dt) {
        float k = 1.0F - (float) Math.exp(-speed * MathHelper.clamp(dt, 0.001F, 0.08F));
        float next = current + (target - current) * k;
        return Math.abs(target - next) < 0.0015F ? target : next;
    }

    /**
     * Renders an analytical SDF anti-aliased frosted acrylic surface in ONE 4-vertex quad:
     * - Pixel-uniform 9-slice Moon Dual-Kawase drop shadow + bloom
     * - Single-pass GPU shared Dual-Kawase blur + translucent acrylic fill + ultra-subtle glass rim (ZERO binary stencil!)
     */
    public static void drawAcrylicPanel(float x, float y, float w, float h, float radius,
                                        int fillRgb, float fillAlpha,
                                        int borderRgb, float borderAlpha,
                                        float topSpecAlpha, float shadowAlpha,
                                        boolean useBlur) {
        if (w <= 1.0F || h <= 1.0F) return;

        if (shadowAlpha > 0.005F) {
            io.github.sst.remake.module.impl.gui.VisualThemeModule.drawAlignedShadow(
                    x, y, w, h, radius, shadowAlpha * 1.45F
            );
            io.github.sst.remake.module.impl.gui.VisualThemeModule.drawAlignedBloom(
                    x, y, w, h, radius, primary(), shadowAlpha * 0.85F
            );
        }

        // Smoothly fade frosted blur in during open/close animations while keeping full blur clarity at low HUD BG Alpha
        float panelAlpha = useBlur ? MathHelper.clamp(fillAlpha / 0.12F, 0.0F, 1.0F) : 1.0F;
        CoreRenderer.drawAcrylicGlassSDF(x, y, w, h, radius, fillRgb, fillAlpha, panelAlpha,
                borderRgb, borderAlpha, useBlur);
    }

    /**
     * Renders a rounded capsule or progress bar filled with our Passion-Fruit optical liquid-smoke shader:
     * Exact sampled analogous HSB 3-stop blend:
     *   Stop A (deep cool depth):   H+0.025, S=0.58, B=0.53  (e.g. #376586)
     *   Stop B (luminous mid):      H,       S=0.44, B=0.86  (e.g. #64A8CC)
     *   Stop C (airy mist crest):   H-0.045, S=0.17, B=1.00  (e.g. #D2FCFF)
     */
    public static void drawSmokePill(float x, float y, float w, float h, float radius,
                                     int accentRgb, float alpha, float seed) {
        drawSmokePillWithTextZone(x, y, w, h, radius, accentRgb, alpha, seed, 0.0F, 0.0F, 0.0F, 0.0F);
    }

    /**
     * Renders a rounded capsule or progress bar filled with the active procedural GPU fluid shader
     * (Smoke / Aurora Silk / Liquid Marble / Caustic Water / Velvet Mist), honoring custom Smoke Highlight color
     * and an optional normalized UV text-safe rectangle {@code (textU0, textV0, textU1, textV1)}.
     */
    public static void drawSmokePillWithTextZone(float x, float y, float w, float h, float radius,
                                                 int accentRgb, float alpha, float seed,
                                                 float textU0, float textV0, float textU1, float textV1) {
        if (w <= 0.5F || h <= 0.5F || alpha <= 0.005F) return;
        float r = Math.min(Math.max(0.0F, radius), Math.min(w, h) * 0.5F);
        int baseAccent = (accentRgb == 0) ? primary() : (accentRgb & 0x00FFFFFF);

        java.awt.Color.RGBtoHSB((baseAccent >> 16) & 0xFF, (baseAccent >> 8) & 0xFF, baseAccent & 0xFF, SMOKE_HSB_BUF);
        float h0 = SMOKE_HSB_BUF[0];
        float baseSat = SMOKE_HSB_BUF[1];
        float accentChromaFactor = MathHelper.clamp((baseSat - 0.02F) / 0.12F, 0.0F, 1.0F);
        float hDeep = (h0 + 0.025F) % 1.0F;
        // Derive non-Monet secondary crest hue from the active Color Palette's secondary container/swatch harmony
        int palSec = primaryContainer();
        java.awt.Color.RGBtoHSB((palSec >> 16) & 0xFF, (palSec >> 8) & 0xFF, palSec & 0xFF, SMOKE_HSB_BUF);
        float secSat = SMOKE_HSB_BUF[1];
        float crestChromaFactor = Math.min(accentChromaFactor, MathHelper.clamp((secSat - 0.02F) / 0.12F, 0.0F, 1.0F));
        float hCrest = (accentRgb == 0) ? SMOKE_HSB_BUF[0] : ((h0 - 0.045F + 1.0F) % 1.0F);
        float satMul = io.github.sst.remake.module.impl.gui.VisualThemeModule.smokeSaturationFactor();
        float spdMul = io.github.sst.remake.module.impl.gui.VisualThemeModule.smokeSpeedFactor();
        int smokeA = java.awt.Color.HSBtoRGB(hDeep, MathHelper.clamp(0.64F * satMul * accentChromaFactor, 0.0F, 1.0F),
                MathHelper.lerp(accentChromaFactor, 0.28F, 0.46F)) & 0x00FFFFFF;
        int smokeB = java.awt.Color.HSBtoRGB(h0, MathHelper.clamp(0.50F * satMul * accentChromaFactor, 0.0F, 1.0F),
                MathHelper.lerp(accentChromaFactor, 0.62F, 0.84F)) & 0x00FFFFFF;
        int smokeC = java.awt.Color.HSBtoRGB(hCrest, MathHelper.clamp(0.24F * satMul * crestChromaFactor, 0.0F, 0.78F),
                MathHelper.lerp(crestChromaFactor, 0.94F, 0.96F)) & 0x00FFFFFF;

        // When Jello Next Monet is active, blend in the live album-art NG Monet 3-stop palette (including its
        // genuine secondary crest color!) so switching songs dynamically switches both primary AND secondary colors!
        if (io.github.sst.remake.module.impl.render.MonetModule.isNgMonetActive()) {
            int[] mStops = io.github.sst.remake.module.impl.render.MonetModule.ngSmokeStops(satMul);
            if (mStops != null) {
                float mw = io.github.sst.remake.module.impl.render.MonetModule.ngBlendAmount();
                float share = (accentRgb == 0) ? mw : (mw * 0.86F);
                smokeA = io.github.sst.remake.util.monet.NgMonetPalette.lerpRgb(smokeA, mStops[0], share);
                smokeB = io.github.sst.remake.util.monet.NgMonetPalette.lerpRgb(smokeB, mStops[1], share);
                smokeC = io.github.sst.remake.util.monet.NgMonetPalette.lerpRgb(smokeC, mStops[2], share);
            }
        }
        // Modulate the live system secondary crest with user's Smoke Highlight lightness/neutrality
        // (strictly preserving the dynamic Monet/Palette secondary hue across song changes!)
        smokeC = io.github.sst.remake.module.impl.gui.VisualThemeModule.resolveFluidSecondaryRgb(smokeC);
        float timeSec = ((System.nanoTime() % 3_600_000_000_000L) / 1_000_000_000.0F) * spdMul;

        // Single-pass analytical SDF AA rounded fluid quad (ZERO binary stencil, ZERO jagged corners!)
        CoreRenderer.drawSmokeQuad(x, y, w, h, r, smokeA, smokeB, smokeC, alpha, timeSec, seed,
                textU0, textV0, textU1, textV1);
    }

    /**
     * Draws a balanced borderless Acrylic toggle switch (44x22) infused with swirling GPU smoke craft:
     * - Colored ON track streams continuous GPU swirling Morandi smoke + 4-bar mini equalizer
     * - Knob smoothly rotates & morphs from circle (OFF) to rounded cube housing the twin Bocchi hairpin dots (ON)
     */
    public static void drawGlassToggle(float x, float y, float progress, float alpha) {
        float w = 44.0F;
        float h = 22.0F;
        float p = MathHelper.clamp(progress, 0.0F, 1.0F);

        RenderUtils.drawSmoothRoundedRect(x, y, w, h, h * 0.5F, rgba(surfaceLowest(), 0.84F * alpha));

        if (p > 0.04F) {
            // Dynamic GPU swirling smoke material filling the ON toggle track!
            drawSmokePill(x, y, w, h, h * 0.5F, primary(), p * 0.94F * alpha, (x + y) * 0.013F);
        }

        if (p > 0.14F) {
            float onVis = MathHelper.clamp((p - 0.14F) / 0.86F, 0.0F, 1.0F);
            // 4 crisp thin breathing equalizer bars on the left active area
            float phase = (System.nanoTime() / 1_000_000_000.0F) * 3.6F + x * 0.03F;
            int barCol = rgba(0xF6F9FF, 0.62F * onVis * alpha);
            float midY = y + h * 0.5F;
            for (int i = 0; i < 4; i++) {
                float bh = 3.5F + (0.5F + 0.5F * (float) Math.sin(phase + i * 1.4F)) * 6.0F;
                RenderUtils.drawSmoothRoundedRect(x + 6.0F + i * 3.1F, midY - bh * 0.5F, 1.4F, bh, 0.7F, barCol);
            }
        }

        float thumbSize = 16.0F;
        float thumbX = x + 3.0F + p * (w - thumbSize - 6.0F);
        float thumbY = y + (h - thumbSize) * 0.5F;
        float thumbRadius = MathHelper.lerp(p, thumbSize * 0.5F, 4.4F);
        RenderUtils.drawSmoothRoundedRect(thumbX, thumbY + 1.0F, thumbSize, thumbSize, thumbRadius,
                rgba(0x000000, 0.28F * alpha));
        int thumbColor = lerpRgba(ON_SURFACE_VARIANT, surfaceHigh(), p, (0.88F + 0.12F * p) * alpha);
        RenderUtils.drawSmoothRoundedRect(thumbX, thumbY, thumbSize, thumbSize, thumbRadius, thumbColor);

        if (p > 0.15F) {
            BocchiVectorIcons.drawToggleHairpinInlay(thumbX + thumbSize * 0.5F, thumbY + thumbSize * 0.5F,
                    thumbSize, p, alpha);
        } else {
            float dot = 4.0F;
            RenderUtils.drawSmoothRoundedRect(thumbX + (thumbSize - dot) * 0.5F, thumbY + (thumbSize - dot) * 0.5F,
                    dot, dot, 2.0F, rgba(surfaceLowest(), 0.55F * (1.0F - p) * alpha));
        }
    }

    /** Draws a balanced Fluent Acrylic guitar-neck slider (6.5px track) without pluck energy. */
    public static void drawFluentSlider(float x, float y, float w, float ratio, float hoverScale, float alpha) {
        drawFluentSlider(x, y, w, ratio, hoverScale, 0.0F, alpha);
    }

    /**
     * Draws a balanced Fluent Acrylic slider (6.5px track) powered by GPU swirling smoke material:
     * - Unfilled guitar neck with fret ticks & Les Paul fretboard inlay dots
     * - Active fill streams real-time domain-warped swirling Morandi smoke + damped string pluck vibration
     * - Compact rounded guitar-pick thumb with muted Bocchi twin-cube inlay (zero outlines)
     */
    public static void drawFluentSlider(float x, float y, float w, float ratio, float hoverScale,
                                        float pluckEnergy, float alpha) {
        float r = MathHelper.clamp(ratio, 0.0F, 1.0F);
        float trackH = 6.5F;
        float trackY = y + 4.8F;
        float trackR = trackH * 0.5F;
        float cy = trackY + trackH * 0.5F;

        // Clean uninterrupted smoked track (zero divider ticks/notches)
        RenderUtils.drawSmoothRoundedRect(x, trackY, w, trackH, trackR, rgba(surfaceLowest(), 0.82F * alpha));

        // Active GPU swirling smoke fill + guitar-string pluck vibration
        int activeFillRgb = lerpRgba(primaryContainer(), primary(), 0.58F, 1.0F) & 0x00FFFFFF;
        float fillW = Math.max(trackH, w * r);
        float smokeSeed = (x * 0.017F + y * 0.031F);
        if (pluckEnergy > 0.015F && fillW > 14.0F) {
            float phase = (System.nanoTime() / 1_000_000_000.0F) * 40.0F;
            float amp = 1.6F * pluckEnergy * (float) Math.sin(phase);
            drawSmokePill(x, trackY + amp * 0.45F, fillW, trackH, trackR, activeFillRgb, 0.96F * alpha, smokeSeed);
        } else {
            drawSmokePill(x, trackY, fillW, trackH, trackR, activeFillRgb, 0.95F * alpha, smokeSeed);
        }

        // Sleek rounded guitar-pick thumb with twin Bocchi micro-cubes
        float scale = 1.0F + 0.14F * MathHelper.clamp(hoverScale, 0.0F, 1.0F);
        float thumbR = 7.4F * scale;
        float cx = x + w * r;
        float tilt = (float) Math.sin((System.nanoTime() / 1_000_000_000.0F) * 16.0F) * 9.0F * pluckEnergy
                + hoverScale * 7.0F;
        BocchiVectorIcons.drawGuitarPickThumb(cx, cy, thumbR, tilt, sliderRing(), ON_SURFACE, alpha);
    }

    /** Draws a crisp vector icon line strip/loop helper. */
    public static void drawVectorStroke(float[] pts, boolean loop, float lineWidth, int argb) {
        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        if (a <= 0.005F) return;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;

        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.lineWidth(1.0F);
        StateManager.color4f(r, g, b, a);
        StateManager.begin(loop ? GL11.GL_LINE_LOOP : GL11.GL_LINE_STRIP);
        for (int i = 0; i < pts.length; i += 2) {
            StateManager.vertex2f(pts[i], pts[i + 1]);
        }
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    public static void drawCircleOutline(float cx, float cy, float radius, float lineWidth, int argb) {
        int segs = 20;
        float[] pts = new float[segs * 2];
        for (int i = 0; i < segs; i++) {
            double ang = (Math.PI * 2.0 * i) / segs;
            pts[i * 2] = cx + (float) Math.cos(ang) * radius;
            pts[i * 2 + 1] = cy + (float) Math.sin(ang) * radius;
        }
        drawVectorStroke(pts, true, lineWidth, argb);
    }
}
