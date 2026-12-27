package io.github.sst.remake.gui.screen.aetheris;

import java.util.Locale;

/**
 * Curated low-saturation (Morandi / Muted Fluent Acrylic) color palettes
 * anchored to the client's calm desaturated slate aesthetic.
 */
public enum ClientColorPalette {
    MIST_SLATE(
            "Mist Slate",
            0xB9C8D7, 0x24323E, 0x8392A1, 0x15242F, 0x3A4855,
            0x131416, 0x0E0F10, 0x1E2022, 0x292B2E, 0x373A3E,
            0x7E9F8B,
            new int[]{0xB9C8D7, 0x9EADBC, 0x7E9F8B, 0xB59A6B, 0xE1C0A8, 0xE4E2E3}
    ),
    PASSION_FRUIT(
            "Passion Fruit",
            0x8FD8FC, 0x12293A, 0x62AFE3, 0x0D1F2E, 0x2E5474,
            0x14212E, 0x0E1822, 0x1C2E40, 0x263E56, 0x32506E,
            0x7BD4E8,
            new int[]{0xA8E7FF, 0x8FD8FC, 0x6CB8E6, 0x7EA4D8, 0x7BD4E8, 0xE8F6FF}
    ),
    SAGE_MOSS(
            "Sage Moss",
            0xAFC4B5, 0x1E2C23, 0x7E9687, 0x142018, 0x38493E,
            0x131514, 0x0E100F, 0x1E211F, 0x292D2A, 0x373C39,
            0x8BA896,
            new int[]{0xAFC4B5, 0x8CA695, 0xA8B59B, 0xB8A682, 0xC8D1C4, 0xE2E5E1}
    ),
    WARM_SAND(
            "Warm Sand",
            0xD6C3B0, 0x32271D, 0xA38D79, 0x231A12, 0x4E4135,
            0x161413, 0x100F0E, 0x22201E, 0x2E2B28, 0x3D3935,
            0x99A88E,
            new int[]{0xD6C3B0, 0xC2AB96, 0xA38D79, 0xB89B7C, 0x99A88E, 0xE7E2DC}
    ),
    DUSTY_ROSE(
            "Dusty Rose",
            0xD3B8BF, 0x332227, 0x9E828A, 0x24171B, 0x4D393F,
            0x161314, 0x100E0F, 0x221E20, 0x2E282A, 0x3D3638,
            0x93A69A,
            new int[]{0xD3B8BF, 0xB999A2, 0x9E828A, 0xC4A7A0, 0x93A69A, 0xE6E0E2}
    ),
    ASH_LAVENDER(
            "Ash Lavender",
            0xC1BBD6, 0x262236, 0x8B84A3, 0x1A1727, 0x3F3A52,
            0x141317, 0x0F0E11, 0x1F1E24, 0x2B2931, 0x393741,
            0x8EA89D,
            new int[]{0xC1BBD6, 0xA49CBD, 0x8B84A3, 0xB5A6BC, 0x8EA89D, 0xE3E1E8}
    ),
    TITANIUM_MONO(
            "Titanium Mono",
            0xD4D6D9, 0x1F2022, 0x989B9F, 0x141517, 0x3E4044,
            0x131314, 0x0E0E0F, 0x1F2020, 0x2A2A2B, 0x39393A,
            0xA8B0AC,
            new int[]{0xD4D6D9, 0xB4B7BC, 0x989B9F, 0x7A7D82, 0xA8B0AC, 0xE8E9EB}
    ),
    WALLPAPER_AUTO(
            "Wallpaper Auto",
            0xD3B8BF, 0x332227, 0x9E828A, 0x24171B, 0x4D393F,
            0x151314, 0x0F0E0F, 0x211E20, 0x2D292B, 0x3C3638,
            0x93A69A,
            new int[]{0xD3B8BF, 0xB999A2, 0x9E828A, 0xC4A7A0, 0x93A69A, 0xE6E0E2}
    );

    public static final class MorandiTokens {
        public final int primary;
        public final int onPrimary;
        public final int primaryContainer;
        public final int onPrimaryContainer;
        public final int sliderRing;
        public final int surface;
        public final int surfaceLowest;
        public final int surfaceContainer;
        public final int surfaceHigh;
        public final int surfaceBright;
        public final int statusActive;
        public final int[] presetSwatches;

        public MorandiTokens(int primary, int onPrimary, int primaryContainer, int onPrimaryContainer, int sliderRing,
                             int surface, int surfaceLowest, int surfaceContainer, int surfaceHigh, int surfaceBright,
                             int statusActive, int[] presetSwatches) {
            this.primary = primary;
            this.onPrimary = onPrimary;
            this.primaryContainer = primaryContainer;
            this.onPrimaryContainer = onPrimaryContainer;
            this.sliderRing = sliderRing;
            this.surface = surface;
            this.surfaceLowest = surfaceLowest;
            this.surfaceContainer = surfaceContainer;
            this.surfaceHigh = surfaceHigh;
            this.surfaceBright = surfaceBright;
            this.statusActive = statusActive;
            this.presetSwatches = presetSwatches;
        }
    }

    /**
     * Derives a strictly low-saturation Morandi palette from a wallpaper hue angle [0..1),
     * matching the exact calm luminance & low-saturation envelope of the curated presets.
     */
    public static MorandiTokens deriveMorandiFromHue(float hue01) {
        float h = hue01 - (float) Math.floor(hue01);
        int primary = hsbRgb(h, 0.16F, 0.84F);
        int onPrimary = hsbRgb(h, 0.26F, 0.20F);
        int primaryContainer = hsbRgb(h, 0.17F, 0.63F);
        int onPrimaryContainer = hsbRgb(h, 0.28F, 0.14F);
        int sliderRing = hsbRgb(h, 0.22F, 0.31F);

        int surface = hsbRgb(h, 0.08F, 0.088F);
        int surfaceLowest = hsbRgb(h, 0.08F, 0.060F);
        int surfaceContainer = hsbRgb(h, 0.09F, 0.130F);
        int surfaceHigh = hsbRgb(h, 0.09F, 0.175F);
        int surfaceBright = hsbRgb(h, 0.09F, 0.230F);

        // Calm muted sage-eucalyptus active tone harmonized subtly with wallpaper hue
        float sageHue = 0.40F + (float) Math.sin(h * Math.PI * 2.0D) * 0.03F;
        int statusActive = hsbRgb(sageHue, 0.16F, 0.65F);

        int[] swatches = new int[]{
                primary,
                hsbRgb(h, 0.18F, 0.72F),
                primaryContainer,
                hsbRgb((h + 0.08F) % 1.0F, 0.16F, 0.74F),
                statusActive,
                hsbRgb(h, 0.04F, 0.89F)
        };
        return new MorandiTokens(
                primary, onPrimary, primaryContainer, onPrimaryContainer, sliderRing,
                surface, surfaceLowest, surfaceContainer, surfaceHigh, surfaceBright,
                statusActive, swatches
        );
    }

    private static int hsbRgb(float h, float s, float b) {
        return java.awt.Color.HSBtoRGB(h, Math.max(0.0F, Math.min(1.0F, s)), Math.max(0.0F, Math.min(1.0F, b))) & 0x00FFFFFF;
    }

    public final String displayName;
    public final int primary;
    public final int onPrimary;
    public final int primaryContainer;
    public final int onPrimaryContainer;
    public final int sliderRing;
    public final int surface;
    public final int surfaceLowest;
    public final int surfaceContainer;
    public final int surfaceHigh;
    public final int surfaceBright;
    public final int statusActive;
    public final int[] presetSwatches;

    ClientColorPalette(String displayName,
                       int primary, int onPrimary, int primaryContainer, int onPrimaryContainer, int sliderRing,
                       int surface, int surfaceLowest, int surfaceContainer, int surfaceHigh, int surfaceBright,
                       int statusActive, int[] presetSwatches) {
        this.displayName = displayName;
        this.primary = primary;
        this.onPrimary = onPrimary;
        this.primaryContainer = primaryContainer;
        this.onPrimaryContainer = onPrimaryContainer;
        this.sliderRing = sliderRing;
        this.surface = surface;
        this.surfaceLowest = surfaceLowest;
        this.surfaceContainer = surfaceContainer;
        this.surfaceHigh = surfaceHigh;
        this.surfaceBright = surfaceBright;
        this.statusActive = statusActive;
        this.presetSwatches = presetSwatches;
    }

    public static String[] displayNames() {
        ClientColorPalette[] values = values();
        String[] names = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            names[i] = values[i].displayName;
        }
        return names;
    }

    public static ClientColorPalette fromName(String raw) {
        if (raw == null || raw.isBlank()) return MIST_SLATE;
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        for (ClientColorPalette p : values()) {
            if (p.displayName.toLowerCase(Locale.ROOT).equals(norm)
                    || p.name().toLowerCase(Locale.ROOT).equals(norm)) {
                return p;
            }
        }
        return MIST_SLATE;
    }
}
