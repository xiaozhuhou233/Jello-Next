package io.github.sst.remake.storage.impl;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import io.github.sst.remake.storage.Storage;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.system.io.FileUtils;
import io.github.sst.remake.util.system.io.GsonUtils;

import java.io.File;
import java.util.Arrays;

/** Persists the PlayerMotion wheel: one emote package id per slot (0 = empty). */
public final class PlayerMotionStorage extends Storage {
    public static final int MAX_SLOTS = 8;

    public static final File FILE = new File(ConfigUtils.CLIENT_FOLDER, "playermotion.json");

    private final int[] slots = new int[MAX_SLOTS];

    @Override
    public void init() {
        load();
    }

    public int[] getSlots() {
        return Arrays.copyOf(slots, slots.length);
    }

    public int getSlot(int index) {
        if (index < 0 || index >= slots.length) return 0;
        return slots[index];
    }

    public void setSlot(int index, int emoteId) {
        if (index < 0 || index >= slots.length) return;
        slots[index] = Math.max(0, emoteId);
        save();
    }

    public void clearSlot(int index) {
        setSlot(index, 0);
    }

    public void load() {
        Arrays.fill(slots, 0);
        try {
            if (!FILE.exists()) return;
            String content = FileUtils.readFile(FILE);
            if (content.trim().isEmpty()) return;
            JsonElement parsed = new JsonParser().parse(content);
            if (!parsed.isJsonObject()) return;
            JsonObject object = parsed.getAsJsonObject();
            if (!object.has("slots") || !object.get("slots").isJsonArray()) return;
            JsonArray array = object.getAsJsonArray("slots");
            for (int i = 0; i < Math.min(array.size(), slots.length); i++) {
                try {
                    slots[i] = Math.max(0, array.get(i).getAsInt());
                } catch (Exception ignored) {
                    slots[i] = 0;
                }
            }
        } catch (Exception e) {
            Client.LOGGER.error("Failed to load PlayerMotion wheel config", e);
        }
    }

    public void save() {
        try {
            if (!ConfigUtils.CLIENT_FOLDER.exists() && !ConfigUtils.CLIENT_FOLDER.mkdirs()) {
                Client.LOGGER.warn("Could not create {}", ConfigUtils.CLIENT_FOLDER.getAbsolutePath());
            }
            JsonObject object = new JsonObject();
            JsonArray array = new JsonArray();
            for (int slot : slots) array.add(slot);
            object.add("slots", array);
            GsonUtils.save(object, FILE);
        } catch (Exception e) {
            Client.LOGGER.error("Failed to save PlayerMotion wheel config", e);
        }
    }
}
