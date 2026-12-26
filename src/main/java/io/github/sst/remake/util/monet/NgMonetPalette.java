package io.github.sst.remake.util.monet;

import io.github.sst.remake.gui.screen.aetheris.ClientColorPalette;
import io.github.sst.remake.util.monet.material.hct.Hct;
import io.github.sst.remake.util.monet.material.quantize.QuantizerCelebi;
import io.github.sst.remake.util.monet.material.score.Score;
import io.github.sst.remake.util.monet.material.utils.MathUtils;
import net.minecraft.util.math.MathHelper;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * Custom Jello Next (NG) Monet album-art color engine tailored specifically for
 * dark frosted acrylic ClickGUI cards, multi-tone volumetric FBM smoke bars,
 * and the Dynamic Island concentric smoke badge.
 *
 * Unlike raw World Render pastel roles, NG Monet extracts:
 * - Calibrated dark-tinted acrylic surfaces (calm low-chroma depth that echoes the album mood)
 * - Crisp, readable UI primary/accent tokens with strong contrast on dark glass
 * - A rich 3-stop dual-hue volumetric smoke triplet (deep crevice -> album mid -> luminous mist crest)
 *   whose saturation scales cleanly with VisualThemeModule.smokeSaturationFactor().
 */
public final class NgMonetPalette {
    public final ClientColorPalette.MorandiTokens tokens;
    public final int primaryAccent;
    public final int secondaryAccent;
    public final int highlightAccent;

    // Base HSB parameters for the 3-stop FBM liquid-smoke shader so Smoke Saturation slider always works cleanly
    public final float deepHue, deepBaseSat, deepVal;
    public final float midHue, midBaseSat, midVal;
    public final float crestHue, crestBaseSat, crestVal;

    private NgMonetPalette(ClientColorPalette.MorandiTokens tokens,
                           int primaryAccent, int secondaryAccent, int highlightAccent,
                           float deepHue, float deepBaseSat, float deepVal,
                           float midHue, float midBaseSat, float midVal,
                           float crestHue, float crestBaseSat, float crestVal) {
        this.tokens = tokens;
        this.primaryAccent = primaryAccent;
        this.secondaryAccent = secondaryAccent;
        this.highlightAccent = highlightAccent;
        this.deepHue = deepHue;
        this.deepBaseSat = deepBaseSat;
        this.deepVal = deepVal;
        this.midHue = midHue;
        this.midBaseSat = midBaseSat;
        this.midVal = midVal;
        this.crestHue = crestHue;
        this.crestBaseSat = crestBaseSat;
        this.crestVal = crestVal;
    }

    public static NgMonetPalette extract(BufferedImage cover) {
        if (cover == null || cover.getWidth() <= 0 || cover.getHeight() <= 0) return null;
        int w = Math.min(96, cover.getWidth());
        int h = Math.min(96, cover.getHeight());
        int[] pixels = new int[w * h];
        int count = 0;
        for (int y = 0; y < h; y++) {
            int sy = Math.min(cover.getHeight() - 1, (int) ((y + 0.5) * cover.getHeight() / h));
            for (int x = 0; x < w; x++) {
                int sx = Math.min(cover.getWidth() - 1, (int) ((x + 0.5) * cover.getWidth() / w));
                int argb = cover.getRGB(sx, sy);
                if ((argb >>> 24) >= 128) {
                    pixels[count++] = argb | 0xFF000000;
                }
            }
        }
        if (count == 0) return null;

        var histogram = QuantizerCelebi.quantize(Arrays.copyOf(pixels, count), 64);
        var seeds = Score.score(histogram, 6, 0xFF8095B2, true);
        if (seeds == null || seeds.isEmpty()) return null;

        Hct mainHct = Hct.fromInt(seeds.getFirst());
        double pHue = mainHct.getHue();
        double pChroma = mainHct.getChroma();

        // Pick a genuine secondary cover harmony (26..135 deg away with meaningful chroma)
        double sHue = MathUtils.sanitizeDegreesDouble(pHue + 34.0);
        double sChroma = Math.max(18.0, pChroma * 0.85);
        for (int i = 1; i < seeds.size(); i++) {
            Hct cand = Hct.fromInt(seeds.get(i));
            double diff = MathUtils.differenceDegrees(pHue, cand.getHue());
            if (diff >= 26.0 && diff <= 135.0 && cand.getChroma() >= 11.0) {
                sHue = cand.getHue();
                sChroma = cand.getChroma();
                break;
            }
        }

        // Highlight crest hue leans strongly into the genuine secondary cover harmony so track changes visibly shift the fluid secondary color!
        double signedDiff = MathUtils.sanitizeDegreesDouble(sHue - pHue + 180.0) - 180.0;
        double crestDeg = MathUtils.sanitizeDegreesDouble(pHue + signedDiff * 0.78);

        // Calibrated NG Monet UI chroma: expressive enough to feel unmistakably alive from the album cover,
        // yet restrained to match our dark frosted-acrylic aesthetic (zero neon glare).
        double uiPrimaryChroma = MathHelper.clamp((float) (pChroma * 0.62), 18.0F, 36.0F);
        double uiContainerChroma = MathHelper.clamp((float) (pChroma * 0.54), 16.0F, 30.0F);
        double surfaceChroma = MathHelper.clamp((float) (pChroma * 0.16), 4.0F, 9.5F);

        int primary = hctRgb(pHue, uiPrimaryChroma, 82.0);
        int onPrimary = hctRgb(pHue, Math.min(28.0, uiPrimaryChroma), 19.0);
        int primaryContainer = hctRgb(sHue, uiContainerChroma, 63.0);
        int onPrimaryContainer = hctRgb(sHue, Math.min(26.0, uiContainerChroma), 14.0);
        int sliderRing = hctRgb(pHue, Math.min(24.0, uiContainerChroma), 32.0);

        int surface = hctRgb(pHue, surfaceChroma, 9.0);
        int surfaceLowest = hctRgb(pHue, surfaceChroma * 0.85, 6.2);
        int surfaceContainer = hctRgb(pHue, surfaceChroma * 1.15, 13.2);
        int surfaceHigh = hctRgb(pHue, surfaceChroma * 1.15, 18.0);
        int surfaceBright = hctRgb(pHue, surfaceChroma * 1.05, 23.2);

        // Active status pill subtly harmonized toward secondary cover hue
        int statusActive = hctRgb(sHue, MathHelper.clamp((float) (sChroma * 0.50), 16.0F, 30.0F), 70.0);

        int primaryAccent = hctRgb(pHue, MathHelper.clamp((float) (pChroma * 0.78), 22.0F, 48.0F), 76.0);
        int secondaryAccent = hctRgb(sHue, MathHelper.clamp((float) (sChroma * 0.72), 20.0F, 44.0F), 74.0);
        int highlightAccent = hctRgb(crestDeg, MathHelper.clamp((float) (sChroma * 0.36), 10.0F, 22.0F), 93.0);

        int[] swatches = new int[]{
                primary,
                secondaryAccent,
                primaryContainer,
                hctRgb(MathUtils.sanitizeDegreesDouble(pHue - signedDiff * 0.45), 24.0, 74.0),
                statusActive,
                highlightAccent
        };

        ClientColorPalette.MorandiTokens tokens = new ClientColorPalette.MorandiTokens(
                primary, onPrimary, primaryContainer, onPrimaryContainer, sliderRing,
                surface, surfaceLowest, surfaceContainer, surfaceHigh, surfaceBright,
                statusActive, swatches
        );

        // Compute clean HSB anchor stops for volumetric smoke shader (so user's Smoke Saturation slider modulates smoothly)
        int deepRgb = hctRgb(MathUtils.sanitizeDegreesDouble(pHue - Math.copySign(14.0, signedDiff)),
                MathHelper.clamp((float) (pChroma * 0.85), 24.0F, 52.0F), 36.0);
        int midRgb = hctRgb(pHue, MathHelper.clamp((float) (pChroma * 0.82), 24.0F, 52.0F), 72.0);
        int crestRgb = hctRgb(crestDeg, MathHelper.clamp((float) (sChroma * 0.56), 16.0F, 36.0F), 88.0);

        float[] dHsb = rgbToHsb(deepRgb);
        float[] mHsb = rgbToHsb(midRgb);
        float[] cHsb = rgbToHsb(crestRgb);

        return new NgMonetPalette(
                tokens, primaryAccent, secondaryAccent, highlightAccent,
                dHsb[0], MathHelper.clamp(dHsb[1], 0.32F, 0.78F), 0.46F,
                mHsb[0], MathHelper.clamp(mHsb[1], 0.28F, 0.68F), 0.85F,
                cHsb[0], MathHelper.clamp(cHsb[1], 0.22F, 0.48F), 0.96F
        );
    }

    /**
     * Resolves the 3-stop smoke palette [deep, mid, crest] with the user's Smoke Saturation slider applied.
     */
    public int[] resolveSmokeStops(float satMultiplier, float boost01) {
        float satBoost = 1.0F + MathHelper.clamp(boost01, 0.0F, 1.0F) * 0.32F;
        float effSat = Math.max(0.0F, satMultiplier) * satBoost;
        int deep = Color.HSBtoRGB(deepHue, MathHelper.clamp(deepBaseSat * effSat, 0.0F, 1.0F), deepVal) & 0x00FFFFFF;
        int mid = Color.HSBtoRGB(midHue, MathHelper.clamp(midBaseSat * effSat, 0.0F, 1.0F), midVal) & 0x00FFFFFF;
        int crest = Color.HSBtoRGB(crestHue, MathHelper.clamp(crestBaseSat * effSat, 0.0F, 0.78F), crestVal) & 0x00FFFFFF;
        return new int[]{deep, mid, crest};
    }

    public static ClientColorPalette.MorandiTokens lerpTokens(ClientColorPalette.MorandiTokens a,
                                                              ClientColorPalette.MorandiTokens b,
                                                              float t) {
        if (t <= 0.001F || b == null) return a;
        if (t >= 0.999F || a == null) return b;
        int[] sw = new int[Math.min(a.presetSwatches.length, b.presetSwatches.length)];
        for (int i = 0; i < sw.length; i++) {
            sw[i] = lerpRgb(a.presetSwatches[i], b.presetSwatches[i], t);
        }
        return new ClientColorPalette.MorandiTokens(
                lerpRgb(a.primary, b.primary, t),
                lerpRgb(a.onPrimary, b.onPrimary, t),
                lerpRgb(a.primaryContainer, b.primaryContainer, t),
                lerpRgb(a.onPrimaryContainer, b.onPrimaryContainer, t),
                lerpRgb(a.sliderRing, b.sliderRing, t),
                lerpRgb(a.surface, b.surface, t),
                lerpRgb(a.surfaceLowest, b.surfaceLowest, t),
                lerpRgb(a.surfaceContainer, b.surfaceContainer, t),
                lerpRgb(a.surfaceHigh, b.surfaceHigh, t),
                lerpRgb(a.surfaceBright, b.surfaceBright, t),
                lerpRgb(a.statusActive, b.statusActive, t),
                sw
        );
    }

    public static int lerpRgb(int rgbA, int rgbB, float t) {
        float c = MathHelper.clamp(t, 0.0F, 1.0F);
        int rA = (rgbA >> 16) & 0xFF, gA = (rgbA >> 8) & 0xFF, bA = rgbA & 0xFF;
        int rB = (rgbB >> 16) & 0xFF, gB = (rgbB >> 8) & 0xFF, bB = rgbB & 0xFF;
        int r = Math.round(rA + (rB - rA) * c);
        int g = Math.round(gA + (gB - gA) * c);
        int b = Math.round(bA + (bB - bA) * c);
        return (r << 16) | (g << 8) | b;
    }

    private static int hctRgb(double hue, double chroma, double tone) {
        return Hct.from(MathUtils.sanitizeDegreesDouble(hue), chroma, tone).toInt() & 0x00FFFFFF;
    }

    private static float[] rgbToHsb(int rgb) {
        return Color.RGBtoHSB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, null);
    }
}
