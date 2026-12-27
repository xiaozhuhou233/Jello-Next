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
 * Dual-engine Jello Next (NG) album-art color system:
 * 1. Google Monet: Material You HCT dark frosted acrylic with strict achromatic B&W support
 *    (black-and-white / grayscale covers stay pure silver/white/obsidian — never falling back to blue).
 * 2. Passion Fruit: Luminous translucent frosted-gradient extraction with airy high-key pastel glow,
 *    distinctively tinted frosted glass surfaces, and pearlescent dual-hue fluid highlights
 *    (and frosted alabaster-grey glass on B&W covers).
 */
public final class NgMonetPalette {
    public final ClientColorPalette.MorandiTokens tokens;
    public final int primaryAccent;
    public final int secondaryAccent;
    public final int highlightAccent;
    public final boolean monochrome;
    public final AlbumPalette.ColorSystem system;

    // Base HSB parameters for the 3-stop FBM fluid shader so Smoke Saturation slider always works cleanly
    public final float deepHue, deepBaseSat, deepVal;
    public final float midHue, midBaseSat, midVal;
    public final float crestHue, crestBaseSat, crestVal;

    private NgMonetPalette(ClientColorPalette.MorandiTokens tokens,
                           int primaryAccent, int secondaryAccent, int highlightAccent,
                           boolean monochrome, AlbumPalette.ColorSystem system,
                           float deepHue, float deepBaseSat, float deepVal,
                           float midHue, float midBaseSat, float midVal,
                           float crestHue, float crestBaseSat, float crestVal) {
        this.tokens = tokens;
        this.primaryAccent = primaryAccent;
        this.secondaryAccent = secondaryAccent;
        this.highlightAccent = highlightAccent;
        this.monochrome = monochrome;
        this.system = system;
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
        return extract(cover, AlbumPalette.ColorSystem.GOOGLE_MONET);
    }

    public static NgMonetPalette extract(BufferedImage cover, AlbumPalette.ColorSystem system) {
        if (cover == null || cover.getWidth() <= 0 || cover.getHeight() <= 0) return null;
        if (system == null) system = AlbumPalette.ColorSystem.GOOGLE_MONET;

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

        float chromaScale = AlbumPalette.measureChromaScale(pixels, count);
        if (chromaScale <= 0.005F) {
            return buildMonochromePalette(system);
        }

        var histogram = QuantizerCelebi.quantize(Arrays.copyOf(pixels, count), 64);

        if (system == AlbumPalette.ColorSystem.PASSION_FRUIT) {
            return buildPassionFruitPalette(histogram, chromaScale);
        }
        return buildGoogleMonetPalette(histogram, chromaScale);
    }

    /** Pure achromatic B&W / silver / charcoal editorial palette (ZERO blue/red cast). */
    private static NgMonetPalette buildMonochromePalette(AlbumPalette.ColorSystem system) {
        boolean pf = (system == AlbumPalette.ColorSystem.PASSION_FRUIT);
        int primary = pf ? 0xF0F2F4 : 0xE2E4E7;
        int onPrimary = pf ? 0x1A1B1D : 0x18191B;
        int primaryContainer = pf ? 0xB8BCC2 : 0x9CA0A6;
        int onPrimaryContainer = pf ? 0x141517 : 0x121315;
        int sliderRing = pf ? 0x52555A : 0x424448;

        int surface = pf ? 0x1C1E20 : 0x141415;
        int surfaceLowest = pf ? 0x141517 : 0x0E0E0F;
        int surfaceContainer = pf ? 0x25272A : 0x1E1F21;
        int surfaceHigh = pf ? 0x313438 : 0x292A2C;
        int surfaceBright = pf ? 0x3E4146 : 0x36373A;
        int statusActive = pf ? 0xDCE0E5 : 0xC6C9CE;

        int primaryAccent = pf ? 0xEAECEF : 0xD6D8DC;
        int secondaryAccent = pf ? 0xC4C8CE : 0xA6AAB0;
        int highlightAccent = pf ? 0xF9FAFB : 0xECEEF0;

        int[] swatches = new int[]{
                primary, secondaryAccent, primaryContainer,
                pf ? 0x9A9EA4 : 0x808388, statusActive, highlightAccent
        };
        ClientColorPalette.MorandiTokens tokens = new ClientColorPalette.MorandiTokens(
                primary, onPrimary, primaryContainer, onPrimaryContainer, sliderRing,
                surface, surfaceLowest, surfaceContainer, surfaceHigh, surfaceBright,
                statusActive, swatches
        );

        // Zero base saturation across all 3 smoke stops -> pure charcoal / silver / white mist!
        return new NgMonetPalette(
                tokens, primaryAccent, secondaryAccent, highlightAccent,
                true, system,
                0.0F, 0.0F, pf ? 0.34F : 0.24F,
                0.0F, 0.0F, pf ? 0.72F : 0.58F,
                0.0F, 0.0F, pf ? 0.98F : 0.93F
        );
    }

    private static NgMonetPalette buildGoogleMonetPalette(java.util.Map<Integer, Integer> histogram, float chromaScale) {
        var seeds = Score.score(histogram, 6, 0xFFD0D2D6, true);
        if (seeds == null || seeds.isEmpty()) return buildMonochromePalette(AlbumPalette.ColorSystem.GOOGLE_MONET);

        Hct mainHct = Hct.fromInt(seeds.getFirst());
        if (mainHct.getChroma() < 5.0) {
            return buildMonochromePalette(AlbumPalette.ColorSystem.GOOGLE_MONET);
        }
        double pHue = mainHct.getHue();
        double pChroma = mainHct.getChroma();

        double sHue = MathUtils.sanitizeDegreesDouble(pHue + 34.0);
        double sChroma = Math.max(12.0, pChroma * 0.85);
        for (int i = 1; i < seeds.size(); i++) {
            Hct cand = Hct.fromInt(seeds.get(i));
            double diff = MathUtils.differenceDegrees(pHue, cand.getHue());
            if (diff >= 26.0 && diff <= 135.0 && cand.getChroma() >= 11.0) {
                sHue = cand.getHue();
                sChroma = cand.getChroma();
                break;
            }
        }

        double signedDiff = MathUtils.sanitizeDegreesDouble(sHue - pHue + 180.0) - 180.0;
        double crestDeg = MathUtils.sanitizeDegreesDouble(pHue + signedDiff * 0.78);
        double cs = chromaScale;

        double uiPrimaryChroma = MathHelper.clamp((float) (pChroma * 0.62), 18.0F, 36.0F) * cs;
        double uiContainerChroma = MathHelper.clamp((float) (pChroma * 0.54), 16.0F, 30.0F) * cs;
        double surfaceChroma = MathHelper.clamp((float) (pChroma * 0.16), 4.0F, 9.5F) * cs;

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

        int statusActive = hctRgb(sHue, MathHelper.clamp((float) (sChroma * 0.50), 16.0F, 30.0F) * cs, 70.0);

        int primaryAccent = hctRgb(pHue, MathHelper.clamp((float) (pChroma * 0.78), 22.0F, 48.0F) * cs, 76.0);
        int secondaryAccent = hctRgb(sHue, MathHelper.clamp((float) (sChroma * 0.72), 20.0F, 44.0F) * cs, 74.0);
        int highlightAccent = hctRgb(crestDeg, MathHelper.clamp((float) (sChroma * 0.36), 10.0F, 22.0F) * cs, 93.0);

        int[] swatches = new int[]{
                primary,
                secondaryAccent,
                primaryContainer,
                hctRgb(MathUtils.sanitizeDegreesDouble(pHue - signedDiff * 0.45), 24.0 * cs, 74.0),
                statusActive,
                highlightAccent
        };

        ClientColorPalette.MorandiTokens tokens = new ClientColorPalette.MorandiTokens(
                primary, onPrimary, primaryContainer, onPrimaryContainer, sliderRing,
                surface, surfaceLowest, surfaceContainer, surfaceHigh, surfaceBright,
                statusActive, swatches
        );

        int deepRgb = hctRgb(MathUtils.sanitizeDegreesDouble(pHue - Math.copySign(14.0, signedDiff)),
                MathHelper.clamp((float) (pChroma * 0.85), 24.0F, 52.0F) * cs, 36.0);
        int midRgb = hctRgb(pHue, MathHelper.clamp((float) (pChroma * 0.82), 24.0F, 52.0F) * cs, 72.0);
        int crestRgb = hctRgb(crestDeg, MathHelper.clamp((float) (sChroma * 0.56), 16.0F, 36.0F) * cs, 88.0);

        float[] dHsb = rgbToHsb(deepRgb);
        float[] mHsb = rgbToHsb(midRgb);
        float[] cHsb = rgbToHsb(crestRgb);

        return new NgMonetPalette(
                tokens, primaryAccent, secondaryAccent, highlightAccent,
                false, AlbumPalette.ColorSystem.GOOGLE_MONET,
                dHsb[0], MathHelper.clamp(dHsb[1], 0.32F * chromaScale, 0.78F * chromaScale), 0.46F,
                mHsb[0], MathHelper.clamp(mHsb[1], 0.28F * chromaScale, 0.68F * chromaScale), 0.85F,
                cHsb[0], MathHelper.clamp(cHsb[1], 0.22F * chromaScale, 0.48F * chromaScale), 0.96F
        );
    }

    /**
     * Passion Fruit extraction system:
     * Translucent, airy frosted-glass surfaces tinted distinctly with the cover's luminous pastel-vibrant
     * dual anchors + glowing milky-frost specular crests (inspired by Passion Fruit client's glacial glass aesthetic).
     */
    private static NgMonetPalette buildPassionFruitPalette(java.util.Map<Integer, Integer> histogram, float chromaScale) {
        double[] anchors = AlbumPalette.extractPassionFruitAnchors(histogram);
        double pHue = anchors[0];
        double pChroma = anchors[1];
        double sHue = anchors[2];
        double sChroma = anchors[3];
        if (pChroma < 5.0) {
            return buildMonochromePalette(AlbumPalette.ColorSystem.PASSION_FRUIT);
        }

        double signedDiff = MathUtils.sanitizeDegreesDouble(sHue - pHue + 180.0) - 180.0;
        double crestDeg = MathUtils.sanitizeDegreesDouble(pHue + signedDiff * 0.68);
        double cs = chromaScale;

        // Brighter, fresher luminous frost-pastel UI accents & distinctly tinted translucent glass surfaces
        double uiPrimaryChroma = MathHelper.clamp((float) (pChroma * 0.88), 32.0F, 54.0F) * cs;
        double uiContainerChroma = MathHelper.clamp((float) (sChroma * 0.78), 26.0F, 46.0F) * cs;
        double glassChroma = MathHelper.clamp((float) (pChroma * 0.38), 14.0F, 25.0F) * cs;

        int primary = hctRgb(pHue, uiPrimaryChroma, 87.0);
        int onPrimary = hctRgb(pHue, Math.min(34.0, uiPrimaryChroma), 17.0);
        int primaryContainer = hctRgb(sHue, uiContainerChroma, 72.0);
        int onPrimaryContainer = hctRgb(sHue, Math.min(30.0, uiContainerChroma), 14.0);
        int sliderRing = hctRgb(pHue, Math.min(32.0, uiContainerChroma), 38.0);

        // Airier translucent frosted-glass surface ramp (noticeably lighter & cleaner than Google dark slate)
        int surface = hctRgb(pHue, glassChroma, 14.5);
        int surfaceLowest = hctRgb(pHue, glassChroma * 0.88, 10.0);
        int surfaceContainer = hctRgb(pHue, glassChroma * 1.12, 19.5);
        int surfaceHigh = hctRgb(pHue, glassChroma * 1.15, 25.5);
        int surfaceBright = hctRgb(pHue, glassChroma * 1.10, 32.0);

        int statusActive = hctRgb(sHue, MathHelper.clamp((float) (sChroma * 0.72), 26.0F, 46.0F) * cs, 80.0);

        int primaryAccent = hctRgb(pHue, MathHelper.clamp((float) (pChroma * 0.96), 36.0F, 62.0F) * cs, 84.0);
        int secondaryAccent = hctRgb(sHue, MathHelper.clamp((float) (sChroma * 0.90), 30.0F, 56.0F) * cs, 82.0);
        int highlightAccent = hctRgb(crestDeg, MathHelper.clamp((float) (sChroma * 0.42), 14.0F, 28.0F) * cs, 96.0);

        int[] swatches = new int[]{
                highlightAccent,
                primary,
                secondaryAccent,
                primaryContainer,
                statusActive,
                hctRgb(crestDeg, 10.0 * cs, 97.5)
        };

        ClientColorPalette.MorandiTokens tokens = new ClientColorPalette.MorandiTokens(
                primary, onPrimary, primaryContainer, onPrimaryContainer, sliderRing,
                surface, surfaceLowest, surfaceContainer, surfaceHigh, surfaceBright,
                statusActive, swatches
        );

        // Passion Fruit luminous translucent gradient stops: cool translucent depth -> luminous mid -> milky-frost crest
        int deepRgb = hctRgb(MathUtils.sanitizeDegreesDouble(pHue - Math.copySign(10.0, signedDiff)),
                MathHelper.clamp((float) (pChroma * 0.95), 34.0F, 60.0F) * cs, 48.0);
        int midRgb = hctRgb(pHue, MathHelper.clamp((float) (pChroma * 0.92), 34.0F, 58.0F) * cs, 80.0);
        int crestRgb = hctRgb(crestDeg, MathHelper.clamp((float) (sChroma * 0.48), 16.0F, 34.0F) * cs, 95.0);

        float[] dHsb = rgbToHsb(deepRgb);
        float[] mHsb = rgbToHsb(midRgb);
        float[] cHsb = rgbToHsb(crestRgb);

        return new NgMonetPalette(
                tokens, primaryAccent, secondaryAccent, highlightAccent,
                false, AlbumPalette.ColorSystem.PASSION_FRUIT,
                dHsb[0], MathHelper.clamp(dHsb[1], 0.42F * chromaScale, 0.78F * chromaScale), 0.56F,
                mHsb[0], MathHelper.clamp(mHsb[1], 0.34F * chromaScale, 0.66F * chromaScale), 0.90F,
                cHsb[0], MathHelper.clamp(cHsb[1], 0.16F * chromaScale, 0.40F * chromaScale), 0.99F
        );
    }

    /**
     * Resolves the 3-stop smoke palette [deep, mid, crest] with the user's Smoke Saturation slider applied.
     */
    public int[] resolveSmokeStops(float satMultiplier, float boost01) {
        if (monochrome) {
            int deep = Color.HSBtoRGB(0.0F, 0.0F, deepVal) & 0x00FFFFFF;
            int mid = Color.HSBtoRGB(0.0F, 0.0F, midVal) & 0x00FFFFFF;
            int crest = Color.HSBtoRGB(0.0F, 0.0F, crestVal) & 0x00FFFFFF;
            return new int[]{deep, mid, crest};
        }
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
