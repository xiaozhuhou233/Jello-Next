package io.github.sst.remake.util.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.util.Identifier;
import org.newdawn.slick.opengl.texture.Texture;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the bundled Lunar cosmetics manifest (cloaks, wings, headwear, pets,
 * companions) and lazily parses/caches the Bedrock/OBJ models, animations and
 * UI thumbnail textures.
 */
public final class CosmeticLibrary {
    public static final CosmeticLibrary INSTANCE = new CosmeticLibrary();

    private static final String ROOT = "/assets/sigma/cosmetics/";
    public static final String[] CATEGORIES = {"cloaks", "wings", "headwear", "pets", "companions"};

    private boolean loaded;
    private final List<CosmeticDefinition> all = new ArrayList<>();
    private final Map<String, CosmeticDefinition> byCategorySlug = new HashMap<>();
    private final Map<String, List<CosmeticDefinition>> byCategory = new LinkedHashMap<>();

    private final Map<String, BedrockModel> bedrockCache = new HashMap<>();
    private final Map<String, ObjModel> objCache = new HashMap<>();
    private final Map<String, Map<String, BedrockAnimation.Animation>> animationCache = new HashMap<>();
    private final Map<String, Texture> thumbnailCache = new HashMap<>();

    private CosmeticLibrary() {
    }

    public synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        for (String cat : CATEGORIES) byCategory.put(cat, new ArrayList<>());
        try (InputStream in = CosmeticLibrary.class.getResourceAsStream(ROOT + "manifest.json")) {
            if (in == null) {
                Client.LOGGER.error("Cosmetics manifest is missing from the mod resources");
                return;
            }
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray arr = root.getAsJsonArray("cosmetics");
            for (JsonElement el : arr) {
                try {
                    CosmeticDefinition def = readDefinition(el.getAsJsonObject());
                    all.add(def);
                    byCategorySlug.put(key(def.category, def.slug), def);
                    byCategory.computeIfAbsent(def.category, k -> new ArrayList<>()).add(def);
                } catch (Exception e) {
                    Client.LOGGER.warn("Skipping malformed cosmetic entry", e);
                }
            }
        } catch (Exception e) {
            Client.LOGGER.error("Failed to load cosmetics manifest", e);
        }
    }

    private CosmeticDefinition readDefinition(JsonObject o) {
        int id = o.get("id").getAsInt();
        String slug = o.get("slug").getAsString();
        String name = o.get("name").getAsString();
        String category = o.get("category").getAsString();
        String type = o.has("type") ? o.get("type").getAsString() : "";
        String modelKind = o.has("modelKind") ? o.get("modelKind").getAsString() : "bedrock";
        String model = str(o, "model");
        String anim = str(o, "anim");
        Identifier textureId = Identifier.tryParse(o.get("textureId").getAsString());
        if (textureId == null) throw new IllegalArgumentException("Bad texture id for " + slug);
        String uvMode = o.has("uvMode") ? o.get("uvMode").getAsString() : "pixels";
        float uvW = o.has("uvWidth") ? o.get("uvWidth").getAsFloat() : 1.0F;
        float uvH = o.has("uvHeight") ? o.get("uvHeight").getAsFloat() : 1.0F;
        int fw = o.has("frameWidth") ? o.get("frameWidth").getAsInt() : 1;
        int fh = o.has("frameHeight") ? o.get("frameHeight").getAsInt() : 1;
        int frames = o.has("frames") ? o.get("frames").getAsInt() : 1;
        int frameTime = o.has("frameTime") ? o.get("frameTime").getAsInt() : 0;
        String attached = str(o, "attachedBone");
        String released = str(o, "releasedAt");
        String description = str(o, "description");
        JsonObject extra = o.has("extra") && o.get("extra").isJsonObject() ? o.getAsJsonObject("extra") : new JsonObject();
        return new CosmeticDefinition(id, slug, name, category, type, modelKind, model, anim, textureId, uvMode,
                uvW, uvH, fw, fh, frames, frameTime, attached, released, description, extra);
    }

    private static String str(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull()) return null;
        try {
            return o.get(key).getAsString();
        } catch (Exception e) {
            return null;
        }
    }

    public List<CosmeticDefinition> all() {
        ensureLoaded();
        return Collections.unmodifiableList(all);
    }

    public List<CosmeticDefinition> byCategory(String category) {
        ensureLoaded();
        return Collections.unmodifiableList(byCategory.getOrDefault(category, Collections.emptyList()));
    }

    public CosmeticDefinition bySlug(String category, String slug) {
        ensureLoaded();
        if (slug == null || slug.isEmpty()) return null;
        return byCategorySlug.get(key(category, slug));
    }

    public CosmeticDefinition bySlug(String slug) {
        ensureLoaded();
        if (slug == null || slug.isEmpty()) return null;
        for (CosmeticDefinition def : all) {
            if (def.slug.equals(slug)) return def;
        }
        return null;
    }

    private static String key(String category, String slug) {
        return category + '|' + slug;
    }

    public synchronized BedrockModel bedrock(CosmeticDefinition def) {
        if (def == null || !def.isBedrock() || def.model == null) return null;
        BedrockModel cached = bedrockCache.get(def.model);
        if (cached != null) return cached;
        try (InputStream in = CosmeticLibrary.class.getResourceAsStream(ROOT + def.model)) {
            if (in == null) return null;
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            BedrockModel model = BedrockModel.parse(root);
            bedrockCache.put(def.model, model);
            return model;
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to parse Bedrock model {}", def.model, e);
            return null;
        }
    }

    public synchronized ObjModel obj(CosmeticDefinition def) {
        if (def == null || !def.isObj() || def.model == null) return null;
        ObjModel cached = objCache.get(def.model);
        if (cached != null) return cached;
        try (InputStream in = CosmeticLibrary.class.getResourceAsStream(ROOT + def.model)) {
            if (in == null) return null;
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            ObjModel model = ObjModel.parse(text);
            objCache.put(def.model, model);
            return model;
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to parse OBJ model {}", def.model, e);
            return null;
        }
    }

    public synchronized Map<String, BedrockAnimation.Animation> animations(CosmeticDefinition def) {
        if (def == null || def.anim == null) return Collections.emptyMap();
        Map<String, BedrockAnimation.Animation> cached = animationCache.get(def.anim);
        if (cached != null) return cached;
        try (InputStream in = CosmeticLibrary.class.getResourceAsStream(ROOT + def.anim)) {
            if (in == null) return Collections.emptyMap();
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, BedrockAnimation.Animation> parsed = BedrockAnimation.parse(root);
            animationCache.put(def.anim, parsed);
            return parsed;
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to parse animation {}", def.anim, e);
            return Collections.emptyMap();
        }
    }

    /** Lazily builds and caches an accurate preview texture (front cape crop or 3D model render). */
    public synchronized Texture thumbnail(CosmeticDefinition def) {
        if (def == null) return null;
        String cacheKey = key(def.category, def.slug);
        if (thumbnailCache.containsKey(cacheKey)) {
            return thumbnailCache.get(cacheKey);
        }
        try {
            java.awt.image.BufferedImage preview = CosmeticPreviewRenderer.renderPreview(def);
            Texture texture = preview != null
                    ? io.github.sst.remake.util.render.image.ImageUtils.createTexture("cosmetic_preview_" + cacheKey, preview)
                    : Resources.loadTexture(def.texturePath);
            thumbnailCache.put(cacheKey, texture);
            return texture;
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to load cosmetic thumbnail {}", def.slug, e);
            thumbnailCache.put(cacheKey, null);
            return null;
        }
    }
}
