package io.github.sst.remake.util.playermotion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import net.minecraft.util.Identifier;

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
 * Loads the bundled PlayerMotion manifest (169 Lunar Client emotes) and caches
 * the parsed BOBJ models/actions/props from the mod resources.
 */
public final class PlayerMotionLibrary {
    public static final PlayerMotionLibrary INSTANCE = new PlayerMotionLibrary();

    private static final String ROOT = "/assets/sigma/playermotion/";

    private boolean loaded;
    private final List<EmoteDefinition> emotes = new ArrayList<>();
    private final Map<Integer, EmoteDefinition> byId = new LinkedHashMap<>();
    private final Map<String, EmoteDefinition> bySlug = new HashMap<>();

    private BobjModel wideModel;
    private BobjModel slimModel;
    private final Map<String, BobjAction> actionCache = new HashMap<>();
    private final Map<String, BobjModel> propCache = new HashMap<>();

    private PlayerMotionLibrary() {
    }

    public synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try (InputStream in = PlayerMotionLibrary.class.getResourceAsStream(ROOT + "manifest.json")) {
            if (in == null) {
                Client.LOGGER.error("PlayerMotion manifest is missing from the mod resources");
                return;
            }
            JsonObject root = new JsonParser().parse(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray arr = root.getAsJsonArray("emotes");
            for (JsonElement element : arr) {
                try {
                    EmoteDefinition emote = readEmote(element.getAsJsonObject());
                    emotes.add(emote);
                    byId.put(emote.id, emote);
                    bySlug.put(emote.slug, emote);
                } catch (Exception e) {
                    Client.LOGGER.warn("Skipping malformed PlayerMotion emote entry", e);
                }
            }
            emotes.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        } catch (Exception e) {
            Client.LOGGER.error("Failed to load PlayerMotion manifest", e);
        }
    }

    private EmoteDefinition readEmote(JsonObject o) {
        int id = o.get("id").getAsInt();
        String slug = o.get("slug").getAsString();
        String name = o.get("name").getAsString();
        String displayName = o.has("displayName") ? o.get("displayName").getAsString() : name;
        String author = o.has("author") ? o.get("author").getAsString() : "";
        boolean looping = o.has("looping") && o.get("looping").getAsBoolean();
        boolean stopOnMove = o.has("stopOnMove") && o.get("stopOnMove").getAsBoolean();
        boolean renderCloak = o.has("renderCloak") && o.get("renderCloak").getAsBoolean();
        int durationMs = o.has("durationMs") ? o.get("durationMs").getAsInt() : 1000;
        int animationEndMs = o.has("animationEndMs") ? o.get("animationEndMs").getAsInt() : durationMs;
        String action = o.get("action").getAsString();

        List<EmoteDefinition.Prop> props = new ArrayList<>();
        if (o.has("props")) {
            for (JsonElement pe : o.getAsJsonArray("props")) {
                JsonObject po = pe.getAsJsonObject();
                String file = po.get("file").getAsString();
                List<EmoteDefinition.Mesh> meshes = new ArrayList<>();
                if (po.has("meshes")) {
                    for (Map.Entry<String, JsonElement> entry : po.getAsJsonObject("meshes").entrySet()) {
                        JsonObject mo = entry.getValue().getAsJsonObject();
                        Identifier texture = null;
                        if (mo.has("texture") && !mo.get("texture").isJsonNull()) {
                            texture = Identifier.tryParse(mo.get("texture").getAsString());
                        }
                        int showAt = mo.has("showAt") ? mo.get("showAt").getAsInt() : 0;
                        meshes.add(new EmoteDefinition.Mesh(entry.getKey(), texture, showAt));
                    }
                }
                props.add(new EmoteDefinition.Prop(file, meshes));
            }
        }

        return new EmoteDefinition(id, slug, name, displayName, author, looping, stopOnMove, renderCloak,
                durationMs, animationEndMs, action, props);
    }

    public List<EmoteDefinition> emotes() {
        ensureLoaded();
        return Collections.unmodifiableList(emotes);
    }

    public EmoteDefinition byId(int id) {
        ensureLoaded();
        return byId.get(id);
    }

    public EmoteDefinition bySlug(String slug) {
        ensureLoaded();
        return bySlug.get(slug);
    }

    public synchronized BobjModel model(boolean slim) {
        ensureLoaded();
        if (slim) {
            if (slimModel == null) slimModel = loadModel("slim.obj");
            return slimModel;
        }
        if (wideModel == null) wideModel = loadModel("wide.obj");
        return wideModel;
    }

    private BobjModel loadModel(String file) {
        try (InputStream in = PlayerMotionLibrary.class.getResourceAsStream(ROOT + "models/" + file)) {
            if (in == null) {
                Client.LOGGER.error("PlayerMotion model {} is missing", file);
                return null;
            }
            return BobjModel.parse(in);
        } catch (Exception e) {
            Client.LOGGER.error("Failed to parse PlayerMotion model {}", file, e);
            return null;
        }
    }

    public synchronized BobjAction action(EmoteDefinition emote) {
        ensureLoaded();
        if (emote == null) return null;
        BobjAction cached = actionCache.get(emote.slug);
        if (cached != null) return cached;
        try (InputStream in = PlayerMotionLibrary.class.getResourceAsStream(ROOT + emote.action)) {
            if (in == null) {
                Client.LOGGER.error("PlayerMotion action {} is missing", emote.action);
                return null;
            }
            BobjAction parsed = BobjAction.parse(in);
            actionCache.put(emote.slug, parsed);
            return parsed;
        } catch (Exception e) {
            Client.LOGGER.error("Failed to parse PlayerMotion action {}", emote.action, e);
            return null;
        }
    }

    public synchronized BobjModel prop(EmoteDefinition.Prop prop) {
        ensureLoaded();
        BobjModel cached = propCache.get(prop.file);
        if (cached != null) return cached;
        try (InputStream in = PlayerMotionLibrary.class.getResourceAsStream(ROOT + prop.file)) {
            if (in == null) {
                Client.LOGGER.error("PlayerMotion prop {} is missing", prop.file);
                return null;
            }
            BobjModel parsed = BobjModel.parse(in);
            propCache.put(prop.file, parsed);
            return parsed;
        } catch (Exception e) {
            Client.LOGGER.error("Failed to parse PlayerMotion prop {}", prop.file, e);
            return null;
        }
    }
}
