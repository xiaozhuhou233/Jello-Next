package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.image.ImageUtils;
import org.newdawn.slick.opengl.texture.Texture;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * High-DPI (64x64) switchable icon renderer for Jello Next ClickGUI & HUD:
 * - Pack "Google" ("material"): official Google Fonts Material Symbols Rounded (wght 500)
 * - Pack "Moon"   ("moon"):     official Moon Client filled Material Icons decoded from Moon's MTSDF atlas
 * Pure white-alpha PNGs tinted in real time via OpenGL vertex color.
 */
public final class AetherisMaterialIcons {
    private static final String BASE_ROOT = "/assets/jello/textures/icons/";
    private static final Map<String, Texture> CACHE = new HashMap<>();

    private AetherisMaterialIcons() {}

    public static Texture get(String name) {
        return getFromPack(VisualThemeModule.activeIconPackFolder(), name);
    }

    public static Texture getFromPack(String packFolder, String name) {
        if (name == null || name.isBlank()) return null;
        String pack = (packFolder == null || packFolder.isBlank()) ? "material" : packFolder;
        String cacheKey = pack + ":" + name;
        if (CACHE.containsKey(cacheKey)) {
            return CACHE.get(cacheKey);
        }
        Texture loaded = loadPng(pack, name);
        if (loaded == null && !"material".equals(pack)) {
            loaded = loadPng("material", name);
        }
        CACHE.put(cacheKey, loaded);
        return loaded;
    }

    private static Texture loadPng(String pack, String name) {
        try (InputStream in = AetherisMaterialIcons.class.getResourceAsStream(BASE_ROOT + pack + "/" + name + ".png")) {
            if (in != null) {
                BufferedImage img = ImageIO.read(in);
                if (img != null) {
                    return ImageUtils.createTexture("aetheris_ico_" + pack + "_" + name, img);
                }
            }
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to load icon '{}/{}'", pack, name, e);
        }
        return null;
    }

    /**
     * Draws a centered Google Fonts Material Symbols Rounded icon tinted with ARGB {@code argbColor}.
     * Returns true if the icon texture was drawn, or false if unavailable (caller may fall back).
     */
    public static boolean draw(String name, float cx, float cy, float size, int argbColor) {
        Texture tex = get(name);
        if (tex == null || size <= 0.5F) return false;
        float half = size * 0.5F;
        RenderUtils.drawImage(cx - half, cy - half, size, size, tex, argbColor, false);
        return true;
    }

    public static String categoryKeyIcon(String key) {
        if (key == null) return "misc";
        return switch (key.toLowerCase(Locale.ROOT)) {
            case "combat" -> "combat";
            case "movement" -> "movement";
            case "player" -> "player";
            case "item" -> "item";
            case "render" -> "render";
            case "world_render" -> "world_render";
            case "gui" -> "gui";
            case "config" -> "config";
            case "music" -> "music";
            case "record" -> "record";
            default -> "misc";
        };
    }

    public static String categoryIcon(Category category) {
        if (category == null) return "misc";
        return switch (category) {
            case COMBAT -> "combat";
            case MOVEMENT -> "movement";
            case PLAYER -> "player";
            case ITEM -> "item";
            case RENDER -> "render";
            case WORLD_RENDER -> "world_render";
            case GUI -> "gui";
            default -> "misc";
        };
    }

    public static String armorSlotIcon(int slotIndex) {
        return switch (slotIndex) {
            case 0 -> "armor_head";
            case 1 -> "armor_chest";
            case 2 -> "armor_legs";
            default -> "armor_feet";
        };
    }

    /**
     * Maps a Minecraft status effect registry path or display name to its matching
     * official Google Fonts Material Symbols Rounded icon.
     */
    public static String effectIcon(String effectIdOrName) {
        if (effectIdOrName == null || effectIdOrName.isBlank()) return "potion_default";
        String k = effectIdOrName.toLowerCase(Locale.ROOT);
        if (k.contains("speed") || k.contains("swift")) return "effect_speed";
        if (k.contains("strength")) return "effect_strength";
        if (k.contains("regen") || k.contains("health_boost") || k.contains("instant_health")) return "effect_regen";
        if (k.contains("jump")) return "effect_jump";
        if (k.contains("fire")) return "effect_fire_res";
        if (k.contains("resistance")) return "effect_resistance";
        if (k.contains("invis")) return "effect_invis";
        if (k.contains("night") || k.contains("dark")) return "effect_night";
        if (k.contains("haste")) return "effect_haste";
        if (k.contains("absorp")) return "effect_absorption";
        if (k.contains("poison") || k.contains("wither") || k.contains("harm") || k.contains("weak")) return "effect_poison";
        if (k.contains("water") || k.contains("conduit") || k.contains("dolphin")) return "effect_water";
        if (k.contains("slow") || k.contains("fatigue")) return "effect_slowness";
        return "potion_default";
    }
}
