package io.github.sst.remake.storage.impl;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import io.github.sst.remake.storage.Storage;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.system.io.FileUtils;
import io.github.sst.remake.util.system.io.GsonUtils;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/** Persists equipped Lunar cosmetics (cloak/wings/hat/pet/companion slugs). */
public final class CosmeticStorage extends Storage {
    public static final String[] CATEGORIES = {"cloaks", "wings", "headwear", "pets", "companions"};
    public static final File FILE = new File(ConfigUtils.CLIENT_FOLDER, "cosmetics.json");

    private final Map<String, String> equipped = new LinkedHashMap<>();

    @Override
    public void init() {
        load();
    }

    public String get(String category) {
        return equipped.get(category);
    }

    public void set(String category, String slug) {
        if (slug == null || slug.isEmpty()) {
            equipped.remove(category);
        } else {
            equipped.put(category, slug);
        }
        save();
    }

    public void clear(String category) {
        set(category, null);
    }

    public void load() {
        equipped.clear();
        try {
            if (!FILE.exists()) return;
            String content = FileUtils.readFile(FILE);
            if (content.trim().isEmpty()) return;
            JsonElement parsed = new JsonParser().parse(content);
            if (!parsed.isJsonObject()) return;
            JsonObject object = parsed.getAsJsonObject();
            for (String category : CATEGORIES) {
                if (object.has(category) && object.get(category).isJsonPrimitive()) {
                    String slug = object.get(category).getAsString();
                    if (!slug.isEmpty()) equipped.put(category, slug);
                }
            }
        } catch (Exception e) {
            Client.LOGGER.error("Failed to load cosmetics config", e);
        }
    }

    public void save() {
        try {
            if (!ConfigUtils.CLIENT_FOLDER.exists() && !ConfigUtils.CLIENT_FOLDER.mkdirs()) {
                Client.LOGGER.warn("Could not create {}", ConfigUtils.CLIENT_FOLDER.getAbsolutePath());
            }
            JsonObject object = new JsonObject();
            for (Map.Entry<String, String> e : equipped.entrySet()) {
                object.addProperty(e.getKey(), e.getValue());
            }
            GsonUtils.save(object, FILE);
        } catch (Exception e) {
            Client.LOGGER.error("Failed to save cosmetics config", e);
        }
    }
}
