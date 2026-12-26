package io.github.sst.remake.util.monet;

import io.github.sst.remake.util.monet.material.hct.Hct;
import io.github.sst.remake.util.monet.material.quantize.QuantizerCelebi;
import io.github.sst.remake.util.monet.material.score.Score;
import io.github.sst.remake.util.monet.material.utils.MathUtils;

import java.awt.image.BufferedImage;
import java.util.Arrays;

/** Material Celebi + Score, then a lower chroma, multi-seed adaptation of Tonal Spot. */
public final class AlbumPalette {
    public enum Role { RAIN, DRIZZLE, SNOW, MIST, SHADOW, RIM, FAR, SKY, HAZE, GLOW, REFLECTION, MOTE }
    public final int seed;
    private final int[] colors = new int[Role.values().length];

    public int color(Role role) { return colors[role.ordinal()]; }

    /** Preserve each role's perceptual lightness and hue, including neutrals at mid-fade. */
    public static int boost(int argb, float percent) {
        if (percent <= 0 || argb == 0) return argb;
        Hct color = Hct.fromInt(argb);
        double chroma = Math.min(42, color.getChroma() * (1 + Math.min(percent, 100) / 100.0));
        return Hct.from(color.getHue(), chroma, color.getTone()).toInt();
    }

    public static AlbumPalette extract(BufferedImage cover) {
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
        var histogram = QuantizerCelebi.quantize(Arrays.copyOf(pixels, count), 64);
        var seeds = Score.score(histogram, 5, 0xff8095b2, true);
        double primary = Hct.fromInt(seeds.getFirst()).getHue();
        // Prefer a complementary accent already present in the cover. A single-hue
        // image uses Tonal Spot's +60 degree tertiary and a cool counterpoint.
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
        return new AlbumPalette(seeds.getFirst(), primary, accent, counter, primary + signed * .5);
    }

    private AlbumPalette(int seed, double primary, double accent, double counter, double middle) {
        this.seed = seed;
        tone(Role.RAIN, primary, 26, 74);
        tone(Role.DRIZZLE, counter, 19, 87);
        tone(Role.SNOW, middle, 9, 95);
        tone(Role.MIST, counter, 17, 68);
        tone(Role.SHADOW, primary, 19, 42);
        tone(Role.RIM, middle, 14, 86);
        tone(Role.FAR, middle, 18, 71);
        tone(Role.SKY, primary, 17, 80);
        tone(Role.HAZE, accent, 19, 82);
        tone(Role.GLOW, accent + 18, 11, 93);
        tone(Role.REFLECTION, primary - 12, 22, 55);
        tone(Role.MOTE, accent + 28, 21, 84);
    }

    private void tone(Role role, double hue, double chroma, double lightness) {
        colors[role.ordinal()] = Hct.from(MathUtils.sanitizeDegreesDouble(hue), chroma, lightness).toInt();
    }
}
