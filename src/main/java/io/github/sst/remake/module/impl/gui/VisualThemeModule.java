package io.github.sst.remake.module.impl.gui;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen;
import io.github.sst.remake.gui.screen.aetheris.AetherisHudRenderer;
import io.github.sst.remake.gui.screen.aetheris.AetherisPalette;
import io.github.sst.remake.gui.screen.aetheris.ClientColorPalette;
import io.github.sst.remake.gui.screen.clickgui.ClickGuiScreen;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.ModuleScope;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ColorSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.client.ClientVisualTheme;
import io.github.sst.remake.util.render.RenderUtils;
import net.minecraft.util.math.MathHelper;

/**
 * Switches the client's visual system between classic Jello and Jello Next (Fluent Acrylic),
 * controls individual animated Jello Next HUD panels, and provides global real-time
 * Shadow & Bloom controls for ALL HUD widgets and ClickGUIs.
 */
public final class VisualThemeModule extends Module {
    // Group 1: Appearance — Core visual identity (Style, Palette, Font, Icons, Standee)
    public final ModeSetting style = new ModeSetting("Style", "Switch between Jello and Jello Next visual systems", 0, "Jello", "Jello Next")
            .group("Appearance");
    public final ModeSetting palette = new ModeSetting("Palette", "Switch low-saturation acrylic color palette", 0, ClientColorPalette.displayNames())
            .group("Appearance");
    public final ModeSetting font = new ModeSetting("Font", "Global client UI font (artistic display fonts stay unchanged)", 0, AetherisPalette.ClientFontFamily.displayNames())
            .group("Appearance");
    public final ModeSetting iconPack = new ModeSetting("Icon Pack", "Switch ClickGUI & HUD icon set (Google Material or Moon)", 0, "Google", "Moon")
            .group("Appearance")
            .hide(() -> !isAetheris());
    public final ModeSetting standee = new ModeSetting("Standee", "Character standee & avatar for Jello Next", 0, "Auto", "Bocchi", "Nijika", "Ryo", "Kita", "Off")
            .group("Appearance")
            .hide(() -> !isAetheris());
    public final SliderSetting standeeOpacity = new SliderSetting("Standee Alpha", "Jello Next character standee opacity", 0.90F, 0.25F, 1.0F, 0.05F)
            .group("Appearance")
            .hide(() -> !isAetheris() || "Off".equalsIgnoreCase(standee.value));

    // Group 2: Glass & Shadow — Unified frosted glass backdrop, blur & 9-slice Moon shadow/bloom
    public final ColorSetting hudBgColor = new ColorSetting("HUD BG Color", "Unified frosted-glass background color for all HUDs", 0xFF0E1115)
            .group("Glass & Shadow")
            .hide(() -> !isAetheris());
    public final SliderSetting hudBgAlpha = new SliderSetting("HUD BG Alpha", "Unified background opacity for all HUD panels", 0.42F, 0.05F, 0.95F, 0.02F)
            .group("Glass & Shadow")
            .hide(() -> !isAetheris());
    public final SliderSetting hudBlurStrength = new SliderSetting("Blur Strength", "Gaussian blur intensity for HUDs and ClickGUI (0 = off)", 12.0F, 0.0F, 28.0F, 1.0F)
            .group("Glass & Shadow");
    public final BooleanSetting shadowEnabled = new BooleanSetting("Shadow", "Enable unified soft shadows behind HUD and ClickGUI", true)
            .group("Glass & Shadow");
    public final SliderSetting shadowStrength = new SliderSetting("Shadow Strength", "Shadow opacity multiplier for HUD and ClickGUI", 0.65F, 0.0F, 2.0F, 0.05F)
            .group("Glass & Shadow")
            .hide(() -> !shadowEnabled.value);
    public final SliderSetting shadowRadius = new SliderSetting("Shadow Radius", "Soft spread radius of HUD and ClickGUI shadows", 13.0F, 2.0F, 36.0F, 1.0F)
            .group("Glass & Shadow")
            .hide(() -> !shadowEnabled.value);
    public final SliderSetting shadowOffsetY = new SliderSetting("Shadow Offset Y", "Vertical offset of HUD and ClickGUI shadows", 0.0F, -10.0F, 10.0F, 0.5F)
            .group("Glass & Shadow")
            .hide(() -> !shadowEnabled.value);
    public final BooleanSetting bloomEnabled = new BooleanSetting("Bloom", "Enable luminous Bloom glow around HUD and ClickGUI", false)
            .group("Glass & Shadow");
    public final SliderSetting bloomStrength = new SliderSetting("Bloom Strength", "Bloom glow intensity for HUD and ClickGUI", 0.35F, 0.0F, 1.5F, 0.05F)
            .group("Glass & Shadow")
            .hide(() -> !bloomEnabled.value);
    public final SliderSetting bloomRadius = new SliderSetting("Bloom Radius", "Bloom glow spread radius", 16.0F, 2.0F, 40.0F, 1.0F)
            .group("Glass & Shadow")
            .hide(() -> !bloomEnabled.value);

    // Group 3: Fluid Effect — Procedural GPU fill shader for capsules, sliders & toggles
    public final ModeSetting smokeStyle = new ModeSetting("Fluid Style", "Dynamic procedural GPU fill material for capsules, bars and toggles", 0,
            "Smoke", "Aurora Silk", "Liquid Marble", "Caustic Water", "Velvet Mist")
            .group("Fluid Effect")
            .hide(() -> !isAetheris());
    public final ColorSetting smokeHighlightColor = new ColorSetting("Smoke Highlight", "Adjusts tone & mist neutrality of the live palette/Monet secondary color", 0xFFF4F6FA)
            .group("Fluid Effect")
            .hide(() -> !isAetheris());
    public final SliderSetting smokeHighlightMix = new SliderSetting("Highlight Mix", "How strongly Smoke Highlight tone modulates the live secondary crest", 0.55F, 0.00F, 1.00F, 0.05F)
            .group("Fluid Effect")
            .hide(() -> !isAetheris());
    public final SliderSetting smokeSaturation = new SliderSetting("Smoke Saturation", "Color saturation multiplier for swirling smoke fills", 1.00F, 0.00F, 2.00F, 0.05F)
            .group("Fluid Effect")
            .hide(() -> !isAetheris());
    public final SliderSetting smokeSpeed = new SliderSetting("Smoke Speed", "Animation flow speed multiplier for swirling smoke", 1.00F, 0.00F, 3.00F, 0.10F)
            .group("Fluid Effect")
            .hide(() -> !isAetheris());

    // Group 4: HUD & Island — All HUD widgets, Dynamic Island, Scoreboard & Chat unified cleanly in one place
    public final SliderSetting hudScale = new SliderSetting("HUD Scale", "Unified scale for all HUD widgets (excludes ClickGUI)", 1.00F, 0.50F, 1.80F, 0.05F)
            .group("HUD & Island");
    public final BooleanSetting clientNameHud = new BooleanSetting("Watermark HUD", "Top-center Dynamic Island / status pill", true)
            .group("HUD & Island")
            .hide(() -> !isAetheris());
    public final ModeSetting islandStyle = new ModeSetting("Island Style", "Jello Next Dynamic Island animated icon theme", 0, "All Bocchi", "Kessoku Band", "Chibi Actions", "Classic Pill")
            .group("HUD & Island")
            .hide(() -> !isAetheris() || !clientNameHud.value);
    public final ModeSetting islandAnim = new ModeSetting("Island Anim", "Dynamic Island switch animation (Bounce dip or 3D Flip)", 0, "Bounce", "Flip")
            .group("HUD & Island")
            .hide(() -> !isAetheris() || !clientNameHud.value);
    public final BooleanSetting moduleListHud = new BooleanSetting("Module List", "Adaptive capsule Hotkey List (bound core modules + Sprint/AutoTool)", true)
            .group("HUD & Island")
            .hide(() -> !isAetheris());
    public final BooleanSetting effectHud = new BooleanSetting("Effect HUD", "Left-side potion effect card", true)
            .group("HUD & Island")
            .hide(() -> !isAetheris());
    public final BooleanSetting armorHud = new BooleanSetting("Armor HUD", "Right-side armor durability card", true)
            .group("HUD & Island")
            .hide(() -> !isAetheris());
    public final BooleanSetting notificationsHud = new BooleanSetting("Notifications", "Bottom-right animated notifications", true)
            .group("HUD & Island")
            .hide(() -> !isAetheris());
    public final BooleanSetting customScoreboard = new BooleanSetting("Scoreboard", "Custom frosted-glass Scoreboard using unified HUD color/alpha/blur", true)
            .group("HUD & Island")
            .hide(() -> !isAetheris());
    public final BooleanSetting hideScoreboardNumbers = new BooleanSetting("Hide Score Nums", "Hide red score index numbers on the custom Scoreboard", true)
            .group("HUD & Island")
            .hide(() -> !isAetheris() || !customScoreboard.value);
    public final BooleanSetting customChat = new BooleanSetting("Custom Chat", "Custom frosted-glass Chat using unified HUD color/alpha/blur", true)
            .group("HUD & Island")
            .hide(() -> !isAetheris());
    public final BooleanSetting hideServerBossBar = new BooleanSetting("Hide BossBar", "Hide Hypixel and similar servers' top BossBar banners", true)
            .group("HUD & Island");

    private boolean syncing;

    public VisualThemeModule() {
        super(Category.GUI, "Theme", "Switch visual style and tune HUD/ClickGUI Shadow & Bloom.", ModuleScope.SHARED);
        style.addListener(setting -> {
            if (!syncing) {
                applyTheme(ClientVisualTheme.fromName(style.value), true);
            }
        });
        palette.addListener(setting -> {
            if (!syncing) {
                applyPalette(ClientColorPalette.fromName(palette.value), true);
            }
        });
    }

    public static VisualThemeModule instance() {
        return Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(VisualThemeModule.class) : null;
    }

    public static ClientVisualTheme currentTheme() {
        if (Client.INSTANCE.configManager == null) return ClientVisualTheme.JELLO;
        return Client.INSTANCE.configManager.visualTheme;
    }

    public static boolean isAetheris() {
        return currentTheme() == ClientVisualTheme.AETHERIS;
    }

    /**
     * Returns true for Classic Jello-only HUD/GUI modules that do not exist in Jello Next (NG) mode.
     * In NG mode these modules are neither rendered on HUD nor shown in NG ClickGUI's Gui tab,
     * while Classic Jello mode remains completely unaffected.
     */
    public static boolean isClassicOnlyGuiModule(Module mod) {
        if (mod == null) return false;
        return mod instanceof ActiveModsModule
                || mod instanceof CompassModule
                || mod instanceof CoordsModule
                || mod instanceof KeyStrokesModule
                || mod instanceof MiniMapModule
                || mod instanceof TabGuiModule
                || mod instanceof RearViewModule
                || mod instanceof FadeModule
                || mod instanceof MusicParticlesModule
                || mod instanceof BrainFreezeModule;
    }

    public static boolean isIslandFlipAnim() {
        VisualThemeModule mod = instance();
        return mod != null && "Flip".equalsIgnoreCase(mod.islandAnim.value);
    }

    public static float hudScaleFactor() {
        VisualThemeModule mod = instance();
        return mod == null ? 1.00F : MathHelper.clamp(mod.hudScale.value, 0.50F, 1.80F);
    }

    public static AetherisPalette.ClientFontFamily activeFontFamily() {
        VisualThemeModule mod = instance();
        return mod == null ? AetherisPalette.ClientFontFamily.GOOGLE_SANS
                : AetherisPalette.ClientFontFamily.fromName(mod.font.value);
    }

    public static String activeIconPackFolder() {
        VisualThemeModule mod = instance();
        return (mod != null && "Moon".equalsIgnoreCase(mod.iconPack.value)) ? "moon" : "material";
    }

    public static int hudBgRgb() {
        VisualThemeModule mod = instance();
        return mod == null ? 0x131720 : (mod.hudBgColor.value & 0x00FFFFFF);
    }

    public static float hudBgAlphaFactor() {
        VisualThemeModule mod = instance();
        return mod == null ? 0.56F : MathHelper.clamp(mod.hudBgAlpha.value, 0.05F, 0.95F);
    }

    public static float hudBlurStrengthFactor() {
        VisualThemeModule mod = instance();
        return mod == null ? 12.0F : MathHelper.clamp(mod.hudBlurStrength.value, 0.0F, 28.0F);
    }

    public static int smokeStyleIndex() {
        VisualThemeModule mod = instance();
        if (mod == null || mod.smokeStyle.value == null) return 0;
        return switch (mod.smokeStyle.value) {
            case "Aurora Silk" -> 1;
            case "Liquid Marble" -> 2;
            case "Caustic Water" -> 3;
            case "Velvet Mist" -> 4;
            default -> 0;
        };
    }

    private static final float[] FLUID_SYS_HSB = new float[3];
    private static final float[] FLUID_USER_HSB = new float[3];

    public static int smokeHighlightRgb() {
        VisualThemeModule mod = instance();
        return mod == null ? 0xF4F6FA : (mod.smokeHighlightColor.value & 0x00FFFFFF);
    }

    public static float smokeHighlightMixFactor() {
        VisualThemeModule mod = instance();
        return mod == null ? 0.55F : MathHelper.clamp(mod.smokeHighlightMix.value, 0.00F, 1.00F);
    }

    /**
     * Resolves the fluid secondary/crest color rooted strictly in the live color-extraction system
     * (NG Monet album-art secondary hue when music is playing, or active Color Palette secondary hue when idle),
     * modulated by the user's Smoke Highlight lightness & mist neutrality so switching songs ALWAYS switches
     * the secondary fluid color while still honoring white/grey/smoky-mist customization.
     */
    public static int resolveFluidSecondaryRgb(int systemCrestRgb) {
        int baseRgb = systemCrestRgb & 0x00FFFFFF;
        float hiMix = smokeHighlightMixFactor();
        if (hiMix <= 0.005F) {
            return baseRgb;
        }
        int userRgb = smokeHighlightRgb();
        java.awt.Color.RGBtoHSB((baseRgb >> 16) & 0xFF, (baseRgb >> 8) & 0xFF, baseRgb & 0xFF, FLUID_SYS_HSB);
        java.awt.Color.RGBtoHSB((userRgb >> 16) & 0xFF, (userRgb >> 8) & 0xFF, userRgb & 0xFF, FLUID_USER_HSB);

        // Hue stays 100% faithful to the live color system (switches immediately with Monet song changes / palette changes!)
        float outH = FLUID_SYS_HSB[0];
        float sysS = FLUID_SYS_HSB[1];
        float sysV = FLUID_SYS_HSB[2];
        float userS = FLUID_USER_HSB[1];
        float userV = MathHelper.clamp(FLUID_USER_HSB[2], 0.24F, 1.00F);

        // Brightness tracks user's Smoke Highlight tone (white=1.0, light grey~0.75, smoky grey~0.50, charcoal~0.32)
        float outV = MathHelper.lerp(hiMix, sysV, userV);

        // Preserve pure achromatic monochrome covers / palettes (NEVER inject artificial chroma into B&W!)
        if (sysS <= 0.02F) {
            return java.awt.Color.HSBtoRGB(0.0F, 0.0F, MathHelper.clamp(outV, 0.0F, 1.0F)) & 0x00FFFFFF;
        }

        // Saturation stays tinted by the active song/palette secondary color even when user picks neutral white/grey,
        // or intensifies on the same dynamic hue if user picks a richer shade.
        float targetS = (userS < 0.10F)
                ? Math.max(sysS * 0.48F, 0.09F)
                : MathHelper.clamp(Math.max(sysS * 0.72F, userS * 0.78F), 0.14F, 0.82F);
        float outS = MathHelper.lerp(hiMix, sysS, targetS);

        return java.awt.Color.HSBtoRGB(outH, MathHelper.clamp(outS, 0.0F, 1.0F), MathHelper.clamp(outV, 0.0F, 1.0F)) & 0x00FFFFFF;
    }

    public static float smokeSaturationFactor() {
        VisualThemeModule mod = instance();
        return mod == null ? 1.00F : MathHelper.clamp(mod.smokeSaturation.value, 0.00F, 2.00F);
    }

    public static float smokeSpeedFactor() {
        VisualThemeModule mod = instance();
        return mod == null ? 1.00F : MathHelper.clamp(mod.smokeSpeed.value, 0.00F, 3.00F);
    }

    public static boolean shouldUseCustomScoreboard() {
        if (!isAetheris()) return false;
        VisualThemeModule mod = instance();
        return mod == null || mod.customScoreboard.value;
    }

    public static boolean shouldHideScoreboardNumbers() {
        VisualThemeModule mod = instance();
        return mod == null || mod.hideScoreboardNumbers.value;
    }

    public static boolean shouldUseCustomChat() {
        if (!isAetheris()) return false;
        VisualThemeModule mod = instance();
        return mod == null || mod.customChat.value;
    }

    public static boolean shouldHideServerBossBar() {
        VisualThemeModule mod = instance();
        return mod == null || mod.hideServerBossBar.value;
    }

    public static String standeeMode() {
        VisualThemeModule mod = instance();
        return mod == null ? "Auto" : mod.standee.value;
    }

    public static float standeeOpacityFactor() {
        VisualThemeModule mod = instance();
        return mod == null ? 0.90F : MathHelper.clamp(mod.standeeOpacity.value, 0.25F, 1.0F);
    }

    public static float shadowStrengthFactor() {
        VisualThemeModule mod = instance();
        if (mod == null) return 0.65F;
        return mod.shadowEnabled.value ? MathHelper.clamp(mod.shadowStrength.value, 0.0F, 2.0F) : 0.0F;
    }

    public static float shadowSpreadPx() {
        VisualThemeModule mod = instance();
        return mod == null ? 14.0F : MathHelper.clamp(mod.shadowRadius.value, 0.0F, 36.0F);
    }

    public static float shadowOffsetYPx() {
        VisualThemeModule mod = instance();
        return mod == null ? 1.5F : MathHelper.clamp(mod.shadowOffsetY.value, -10.0F, 10.0F);
    }

    public static float bloomStrengthFactor() {
        VisualThemeModule mod = instance();
        if (mod == null) return 0.35F;
        return mod.bloomEnabled.value ? MathHelper.clamp(mod.bloomStrength.value, 0.0F, 1.5F) : 0.0F;
    }

    public static float bloomSpreadPx() {
        VisualThemeModule mod = instance();
        return mod == null ? 16.0F : MathHelper.clamp(mod.bloomRadius.value, 2.0F, 40.0F);
    }

    /**
     * Draws Moon's multi-pass Dual-Kawase FBO drop shadow (shadow_down + shadow_up + interior stencil cutout).
     * Because Dual-Kawase blurs a step edge to ~0.50 outside the stencil cutout, totalAlpha scales into
     * Moon's authentic uAlpha intensity range so user Shadow Strength (e.g. 0.70..2.0) renders richly and cleanly.
     */
    public static void drawAlignedShadow(float x, float y, float w, float h, float radius, float baseAlpha) {
        float strength = shadowStrengthFactor();
        float spread = shadowSpreadPx();
        if (strength <= 0.005F || spread <= 0.5F || baseAlpha <= 0.005F || w <= 1.0F || h <= 1.0F) return;

        float offY = shadowOffsetYPx();
        float totalAlpha = MathHelper.clamp(baseAlpha * strength * 1.85F, 0.0F, 2.20F);
        io.github.sst.remake.util.porting.MoonShadowRenderer.drawShadow(x, y, w, h, radius, spread, offY, totalAlpha);
    }

    /**
     * Draws Moon's multi-pass Dual-Kawase outer luminous Bloom halo around (x, y, w, h).
     */
    public static void drawAlignedBloom(float x, float y, float w, float h, float radius, int rgb, float baseAlpha) {
        float strength = bloomStrengthFactor();
        float spread = bloomSpreadPx();
        if (strength <= 0.005F || spread <= 0.5F || baseAlpha <= 0.005F || w <= 1.0F || h <= 1.0F) return;

        float totalAlpha = MathHelper.clamp(baseAlpha * strength * 1.15F, 0.0F, 1.45F);
        io.github.sst.remake.util.porting.MoonShadowRenderer.drawBloom(x, y, w, h, radius, spread, rgb & 0x00FFFFFF, totalAlpha);
    }

    public static void applyTheme(ClientVisualTheme target, boolean saveAndSwitchGui) {
        if (target == null) target = ClientVisualTheme.JELLO;
        boolean changed = Client.INSTANCE.configManager.visualTheme != target;
        Client.INSTANCE.configManager.visualTheme = target;

        VisualThemeModule mod = instance();
        if (mod != null && !mod.syncing) {
            mod.syncing = true;
            try {
                mod.style.setValue(target.displayName);
            } finally {
                mod.syncing = false;
            }
        }

        if (changed && Client.INSTANCE.hudProcessor != null) {
            Client.INSTANCE.hudProcessor.aetherisHud.onThemeSwitched(target);
        }

        if (saveAndSwitchGui) {
            if (Client.INSTANCE.configManager != null) {
                Client.INSTANCE.configManager.saveClientConfig();
            }
            if (Client.INSTANCE.screenProcessor != null) {
                var current = Client.INSTANCE.screenProcessor.currentScreen;
                if (target == ClientVisualTheme.AETHERIS && current instanceof ClickGuiScreen) {
                    Client.INSTANCE.screenProcessor.handle(new AetherisClickGuiScreen());
                } else if (target == ClientVisualTheme.JELLO && current instanceof AetherisClickGuiScreen) {
                    Client.INSTANCE.screenProcessor.handle(new ClickGuiScreen());
                }
            }
        }
    }

    public static ClientColorPalette currentPalette() {
        if (Client.INSTANCE.configManager == null) return ClientColorPalette.MIST_SLATE;
        return Client.INSTANCE.configManager.colorPalette;
    }

    public static void applyPalette(ClientColorPalette target, boolean saveAndNotify) {
        if (target == null) target = ClientColorPalette.MIST_SLATE;
        boolean changed = Client.INSTANCE.configManager != null
                && Client.INSTANCE.configManager.colorPalette != target;
        if (Client.INSTANCE.configManager != null) {
            Client.INSTANCE.configManager.colorPalette = target;
        }
        AetherisPalette.setActivePalette(target, saveAndNotify);

        VisualThemeModule mod = instance();
        if (mod != null && !mod.syncing) {
            mod.syncing = true;
            try {
                mod.palette.setValue(target.displayName);
            } finally {
                mod.syncing = false;
            }
        }

        if (saveAndNotify) {
            if (Client.INSTANCE.configManager != null) {
                Client.INSTANCE.configManager.saveClientConfig();
            }
            if (changed && Client.INSTANCE.hudProcessor != null && isAetheris()) {
                Client.INSTANCE.hudProcessor.aetherisHud.pushToast(
                        "Palette: " + target.displayName, AetherisHudRenderer.ToastVariant.INFO);
            }
        }
    }

    public static void toggleTheme() {
        applyTheme(isAetheris() ? ClientVisualTheme.JELLO : ClientVisualTheme.AETHERIS, true);
    }

    @Override
    public void onEnable() {
        if (!syncing && Client.INSTANCE.started) {
            toggleTheme();
        }
    }

    @Override
    public void onDisable() {
        if (!syncing && Client.INSTANCE.started) {
            toggleTheme();
        }
    }
}
