package io.github.sst.remake.util.client;

/**
 * Switchable client visual themes: classic Jello and Jello Next (Fluent Acrylic).
 */
public enum ClientVisualTheme {
    JELLO("Jello"),
    AETHERIS("Jello Next");

    public final String displayName;

    ClientVisualTheme(String displayName) {
        this.displayName = displayName;
    }

    public static ClientVisualTheme fromName(String raw) {
        if (raw == null) return JELLO;
        String clean = raw.trim();
        if (clean.equalsIgnoreCase("Aetheris")
                || clean.equalsIgnoreCase("Jello Next")
                || clean.equalsIgnoreCase("JelloNext")) {
            return AETHERIS;
        }
        return JELLO;
    }
}
