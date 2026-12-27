package io.github.sst.remake.util.monet;

import io.github.sst.remake.util.monet.material.hct.Hct;
import io.github.sst.remake.util.monet.material.quantize.QuantizerCelebi;
import io.github.sst.remake.util.monet.material.score.Score;
import io.github.sst.remake.util.monet.material.utils.MathUtils;
import net.minecraft.util.math.MathHelper;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Map;

/**
 * Dual-engine album-art color extraction for World Render & Jello Next:
 * - GOOGLE_MONET: Material Celebi + Score with achromatic B&W detection (zero blue fallback on grayscale covers).
 * - PASSION_FRUIT: Luminous frosted-pastel dual-anchor vibrancy extractor inspired by Passion Fruit UI aesthetics.
 */
public final class AlbumPalette {
    public enum ColorSystem {
        GOOGLE_MONET("Google Monet"),
        PASSION_FRUIT("Passion Fruit");

        public final String displayName;

        ColorSystem(String displayName) {
            this.displayName = displayName;
        }

        public static ColorSystem fromName(String raw) {
            if (raw != null && raw.trim().equalsIgnoreCase("Passion Fruit")) {
                return PASSION_FRUIT;
            }
            return GOOGLE_MONET;
        }
    }

    public enum Role { RAIN, DRIZZLE, SNOW, MIST, SHADOW, RIM, FAR, SKY, HAZE, GLOW, REFLECTION, MOTE }
    public final int seed;
    public final boolean monochrome;
    private final int[] colors = new int[Role.values().length];

    public int color(Role role) { return colors[role.ordinal()]; }

    /** Preserve each role's perceptual lightness and hue; keep pure achromatic neutrals strictly monochrome. */
    public static int boost(int argb, float percent) {
        if (percent <= 0 || argb == 0) return argb;
        Hct color = Hct.fromInt(argb);
        if (color.getChroma() < 1.5) return argb;
        double chroma = Math.min(48, color.getChroma() * (1 + Math.min(percent, 100) / 100.0));
        return Hct.from(color.getHue(), chroma, color.getTone()).toInt();
    }

    /**
     * Measures how chromatic an image truly is [0.0 = pure B&W/grayscale, 1.0 = full color].
     * Prevents Material Score's blue fallback (0xFF8095B2) from tinting monochrome album covers blue.
     */
    public static float measureChromaScale(int[] pixels, int count) {
        if (pixels == null || count <= 0) return 0.0F;
        int chromaticPixels = 0;
        double satSum = 0.0;
        double spreadSum = 0.0;
        for (int i = 0; i < count; i++) {
            int argb = pixels[i];
            int r = (argb >> 16) & 0xFF;
            int g = (argb >> 8) & 0xFF;
            int b = argb & 0xFF;
            int max = Math.max(r, Math.max(g, b));
            int min = Math.min(r, Math.min(g, b));
            int spread = max - min;
            double sat = max > 0 ? (double) spread / (double) max : 0.0;
            spreadSum += spread;
            if (spread >= 16 && sat >= 0.09) {
                chromaticPixels++;
                satSum += sat;
            }
        }
        double colorfulRatio = (double) chromaticPixels / (double) count;
        double avgSpread = spreadSum / (double) count;
        double avgColorfulSat = chromaticPixels > 0 ? (satSum / (double) chromaticPixels) : 0.0;

        // Pure B&W / grayscale / charcoal / low-chroma ink covers -> 0.0 (strict monochrome!)
        if (colorfulRatio < 0.025 || (avgSpread < 6.0 && colorfulRatio < 0.06)) {
            return 0.0F;
        }
        float ratioFactor = MathHelper.clamp((float) ((colorfulRatio - 0.025) / 0.085), 0.0F, 1.0F);
        float satFactor = MathHelper.clamp((float) ((avgColorfulSat - 0.09) / 0.16), 0.0F, 1.0F);
        return MathHelper.clamp(Math.min(ratioFactor, satFactor), 0.0F, 1.0F);
    }

    /**
     * Extracts the two strongest luminous-vibrant clusters for the Passion Fruit color system.
     * Returns double[]{primaryHue, primaryChroma, secondaryHue, secondaryChroma}.
     */
    public static double[] extractPassionFruitAnchors(Map<Integer, Integer> histogram) {
        if (histogram == null || histogram.isEmpty()) {
            return new double[]{200.0, 0.0, 224.0, 0.0};
        }
        long totalPop = 0L;
        for (int pop : histogram.values()) totalPop += Math.max(0, pop);
        if (totalPop <= 0L) return new double[]{200.0, 0.0, 224.0, 0.0};

        double bestScore = -1.0;
        double pHue = 200.0;
        double pChroma = 0.0;
        float[] hsb = new float[3];

        for (Map.Entry<Integer, Integer> entry : histogram.entrySet()) {
            int argb = entry.getKey();
            double frac = (double) entry.getValue() / (double) totalPop;
            int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
            Color.RGBtoHSB(r, g, b, hsb);
            Hct hct = Hct.fromInt(argb);
            double chroma = hct.getChroma();
            double tone = hct.getTone();
            if (chroma < 6.0) continue;

            // Passion Fruit favors fresh, airy, luminous colors (avoiding muddy darks and neon clipped edges)
            double lumWeight = 1.0 - Math.min(1.0, Math.abs(tone - 66.0) / 52.0);
            double chromaWeight = Math.min(1.35, chroma / 46.0);
            double popWeight = Math.pow(frac, 0.42);
            double score = popWeight * (0.45 + 0.55 * lumWeight) * (0.35 + 0.65 * chromaWeight);
            if (score > bestScore) {
                bestScore = score;
                pHue = hct.getHue();
                pChroma = chroma;
            }
        }

        // Secondary luminous companion: prefer a distinct cover cluster 22..145 deg away; otherwise harmonious +30 deg shift
        double bestSecScore = -1.0;
        double sHue = MathUtils.sanitizeDegreesDouble(pHue + 30.0);
        double sChroma = Math.max(14.0, pChroma * 0.88);
        for (Map.Entry<Integer, Integer> entry : histogram.entrySet()) {
            int argb = entry.getKey();
            double frac = (double) entry.getValue() / (double) totalPop;
            Hct hct = Hct.fromInt(argb);
            double chroma = hct.getChroma();
            if (chroma < 10.0) continue;
            double diff = MathUtils.differenceDegrees(pHue, hct.getHue());
            if (diff < 22.0 || diff > 145.0) continue;

            double distPref = 1.0 - Math.min(1.0, Math.abs(diff - 55.0) / 90.0);
            double lumWeight = 1.0 - Math.min(1.0, Math.abs(hct.getTone() - 68.0) / 54.0);
            double score = Math.pow(frac, 0.38) * (0.45 + 0.55 * distPref) * (0.45 + 0.55 * lumWeight) * Math.min(1.25, chroma / 42.0);
            if (score > bestSecScore) {
                bestSecScore = score;
                sHue = hct.getHue();
                sChroma = chroma;
            }
        }

        return new double[]{pHue, pChroma, sHue, sChroma};
    }

    public static AlbumPalette extract(BufferedImage cover) {
        return extract(cover, ColorSystem.GOOGLE_MONET);
    }

    public static AlbumPalette extract(BufferedImage cover, ColorSystem system) {
        if (cover == null || cover.getWidth() <= 0 || cover.getHeight() <= 0) return null;
        if (system == null) system = ColorSystem.GOOGLE_MONET;

        int width = Math.min(112, cover.getWidth()), height = Math.min(112, cover.getHeight());
        int[] pixels = new int[width * height];
        int count = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = cover.getRGB((int)((x + .5) * cover.getWidth() / width),
                        (int)((y + .5) * cover.getHeight() / height));
                if ((argb >>> 24) >= 128) pixels[count++] = argb | 0xff000000;
            }
        }
        if (count == 0) return null;

        float chromaScale = measureChromaScale(pixels, count);
        var histogram = QuantizerCelebi.quantize(Arrays.copyOf(pixels, count), 64);

        // Strict achromatic monochrome output when cover is black & white / grayscale (NEVER fall back to blue!)
        if (chromaScale <= 0.005F) {
            return new AlbumPalette(0xFFD8DADC, 0.0, 0.0, 0.0, 0.0, 0.0F, system == ColorSystem.PASSION_FRUIT);
        }

        if (system == ColorSystem.PASSION_FRUIT) {
            double[] pf = extractPassionFruitAnchors(histogram);
            double primary = pf[0];
            double accent = pf[2];
            double signed = MathUtils.sanitizeDegreesDouble(accent - primary + 180) - 180;
            double counter = MathUtils.sanitizeDegreesDouble(primary - Math.copySign(28.0, signed));
            double middle = MathUtils.sanitizeDegreesDouble(primary + signed * 0.5);
            int seedRgb = Hct.from(primary, Math.max(24.0, pf[1]), 72.0).toInt();
            return new AlbumPalette(seedRgb, primary, accent, counter, middle, chromaScale, true);
        }

        // Google Monet (Material Celebi + Score), now strictly honoring chromaScale so B&W never turns blue
        var seeds = Score.score(histogram, 5, 0xffd0d2d6, true);
        Hct firstHct = Hct.fromInt(seeds.getFirst());
        if (firstHct.getChroma() < 5.0) {
            return new AlbumPalette(0xFFD8DADC, 0.0, 0.0, 0.0, 0.0, 0.0F, false);
        }
        double primary = firstHct.getHue();
        double accent = primary + 60;
        for (int rgb : seeds) {
            Hct hct = Hct.fromInt(rgb);
            double difference = MathUtils.differenceDegrees(primary, hct.getHue());
            if (difference >= 42 && difference <= 155 && hct.getChroma() >= 9) {
                accent = hct.getHue();
                break;
            }
        }
        double signed = MathUtils.sanitizeDegreesDouble(accent - primary + 180) - 180;
        double counter = primary - Math.copySign(52, signed);
        for (int rgb : seeds) {
            Hct other = Hct.fromInt(rgb);
            if (other.getChroma() >= 10 && MathUtils.differenceDegrees(other.getHue(), counter) < 28
                    && MathUtils.differenceDegrees(other.getHue(), primary) >= 34) {
                counter = other.getHue();
                break;
            }
        }
        return new AlbumPalette(seeds.getFirst(), primary, accent, counter, primary + signed * .5, chromaScale, false);
    }

    private AlbumPalette(int seed, double primary, double accent, double counter, double middle,
                         float chromaScale, boolean passionFruit) {
        this.seed = seed;
        this.monochrome = chromaScale <= 0.005F;
        double cs = chromaScale;
        if (passionFruit) {
            // Airier, brighter frosted-pastel World Render atmosphere for Passion Fruit color system
            tone(Role.RAIN, primary, 34 * cs, 80);
            tone(Role.DRIZZLE, counter, 24 * cs, 91);
            tone(Role.SNOW, middle, 12 * cs, 97);
            tone(Role.MIST, counter, 24 * cs, 76);
            tone(Role.SHADOW, primary, 22 * cs, 48);
            tone(Role.RIM, middle, 18 * cs, 90);
            tone(Role.FAR, middle, 25 * cs, 78);
            tone(Role.SKY, primary, 26 * cs, 86);
            tone(Role.HAZE, accent, 27 * cs, 88);
            tone(Role.GLOW, accent + 14, 16 * cs, 96);
            tone(Role.REFLECTION, primary - 10, 30 * cs, 64);
            tone(Role.MOTE, accent + 20, 28 * cs, 90);
        } else {
            tone(Role.RAIN, primary, 26 * cs, 74);
            tone(Role.DRIZZLE, counter, 19 * cs, 87);
            tone(Role.SNOW, middle, 9 * cs, 95);
            tone(Role.MIST, counter, 17 * cs, 68);
            tone(Role.SHADOW, primary, 19 * cs, 42);
            tone(Role.RIM, middle, 14 * cs, 86);
            tone(Role.FAR, middle, 18 * cs, 71);
            tone(Role.SKY, primary, 17 * cs, 80);
            tone(Role.HAZE, accent, 19 * cs, 82);
            tone(Role.GLOW, accent + 18, 11 * cs, 93);
            tone(Role.REFLECTION, primary - 12, 22 * cs, 55);
            tone(Role.MOTE, accent + 28, 21 * cs, 84);
        }
    }

    private void tone(Role role, double hue, double chroma, double lightness) {
        colors[role.ordinal()] = Hct.from(MathUtils.sanitizeDegreesDouble(hue), chroma, lightness).toInt();
    }
}
