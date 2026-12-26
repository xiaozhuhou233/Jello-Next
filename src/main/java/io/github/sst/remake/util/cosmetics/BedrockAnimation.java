package io.github.sst.remake.util.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Bedrock animation JSON (format_version 1.8.0) parser and evaluator used by
 * the Lunar cosmetic models. Channels contain constant Molang vectors or
 * keyframed vectors; rotation values are degrees, position offsets are pixels
 * relative to the bone pivot and scale multiplies the bone uniformly.
 */
public final class BedrockAnimation {
    public static final class Animation {
        public final String name;
        public final boolean loop;
        public final double length;
        public final Map<String, BoneAnim> bones = new HashMap<>();

        Animation(String name, boolean loop, double length) {
            this.name = name;
            this.loop = loop;
            this.length = length;
        }
    }

    public static final class BoneAnim {
        public Channel rotation;
        public Channel position;
        public Channel scale;
    }

    public static final class Channel {
        private final Molang.Expression[] constant;
        private final double[] times;
        private final Molang.Expression[][] values;
        private final float missingDefault;

        private Channel(Molang.Expression[] constant, double[] times, Molang.Expression[][] values, float missingDefault) {
            this.constant = constant;
            this.times = times;
            this.values = values;
            this.missingDefault = missingDefault;
        }

        public void evaluate(double t, Molang.Context ctx, float[] out) {
            if (constant != null) {
                out[0] = (float) constant[0].eval(ctx);
                out[1] = (float) constant[1].eval(ctx);
                out[2] = (float) constant[2].eval(ctx);
                return;
            }
            int n = times.length;
            if (n == 0) {
                out[0] = out[1] = out[2] = missingDefault;
                return;
            }
            if (t <= times[0]) {
                evalKey(0, ctx, out);
                return;
            }
            if (t >= times[n - 1]) {
                evalKey(n - 1, ctx, out);
                return;
            }
            int lo = 0;
            int hi = n - 1;
            while (hi - lo > 1) {
                int mid = (lo + hi) >>> 1;
                if (times[mid] <= t) lo = mid;
                else hi = mid;
            }
            double t0 = times[lo];
            double t1 = times[hi];
            double f = t1 == t0 ? 0.0D : (t - t0) / (t1 - t0);
            float[] a = new float[3];
            float[] b = new float[3];
            evalKey(lo, ctx, a);
            evalKey(hi, ctx, b);
            out[0] = (float) (a[0] + (b[0] - a[0]) * f);
            out[1] = (float) (a[1] + (b[1] - a[1]) * f);
            out[2] = (float) (a[2] + (b[2] - a[2]) * f);
        }

        private void evalKey(int i, Molang.Context ctx, float[] out) {
            Molang.Expression[] ex = values[i];
            out[0] = (float) ex[0].eval(ctx);
            out[1] = (float) ex[1].eval(ctx);
            out[2] = (float) ex[2].eval(ctx);
        }
    }

    // ------------------------------------------------------------------ parse

    public static Map<String, Animation> parse(JsonObject root) {
        Map<String, Animation> out = new LinkedHashMap<>();
        if (root == null || !root.has("animations") || !root.get("animations").isJsonObject()) return out;
        JsonObject anims = root.getAsJsonObject("animations");
        for (Map.Entry<String, JsonElement> de : anims.entrySet()) {
            if (!de.getValue().isJsonObject()) continue;
            String name = de.getKey();
            JsonObject ao = de.getValue().getAsJsonObject();
            boolean loop = ao.has("loop") && ao.get("loop").isJsonPrimitive() && ao.get("loop").getAsJsonPrimitive().isBoolean()
                    && ao.get("loop").getAsBoolean();
            double declaredLength = ao.has("animation_length") ? ao.get("animation_length").getAsDouble() : 0.0D;

            Map<String, BoneAnim> bones = new HashMap<>();
            double maxKey = 0.0D;
            if (ao.has("bones") && ao.get("bones").isJsonObject()) {
                for (Map.Entry<String, JsonElement> be : ao.getAsJsonObject("bones").entrySet()) {
                    if (!be.getValue().isJsonObject()) continue;
                    JsonObject bo = be.getValue().getAsJsonObject();
                    BoneAnim ba = new BoneAnim();
                    if (bo.has("rotation")) {
                        ba.rotation = parseChannel(bo.get("rotation"), 0.0F);
                        maxKey = Math.max(maxKey, maxKeyTime(ba.rotation));
                    }
                    if (bo.has("position")) {
                        ba.position = parseChannel(bo.get("position"), 0.0F);
                        maxKey = Math.max(maxKey, maxKeyTime(ba.position));
                    }
                    if (bo.has("scale")) {
                        ba.scale = parseChannel(bo.get("scale"), 1.0F);
                        maxKey = Math.max(maxKey, maxKeyTime(ba.scale));
                    }
                    if (ba.rotation != null || ba.position != null || ba.scale != null) {
                        bones.put(be.getKey(), ba);
                    }
                }
            }
            double length = declaredLength > 0.0D ? declaredLength : maxKey;
            if (length <= 0.0D) length = 1.0D;
            Animation animation = new Animation(name, loop, length);
            animation.bones.putAll(bones);
            out.put(name, animation);
        }
        return out;
    }

    private static double maxKeyTime(Channel channel) {
        if (channel == null || channel.times == null || channel.times.length == 0) return 0.0D;
        return channel.times[channel.times.length - 1];
    }

    private static Channel parseChannel(JsonElement el, float missingDefault) {
        if (el == null) return null;
        if (el.isJsonArray()) {
            Molang.Expression[] vec = vectorFromArray(el.getAsJsonArray(), missingDefault);
            return vec == null ? null : new Channel(vec, null, null, missingDefault);
        }
        if (!el.isJsonObject()) return null;
        JsonObject o = el.getAsJsonObject();
        TreeMap<Double, JsonElement> keys = new TreeMap<>();
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            Double time = tryParseTime(e.getKey());
            if (time != null) keys.put(time, e.getValue());
        }
        if (keys.isEmpty()) {
            JsonArray vec = extractVector(o);
            if (vec == null) return null;
            Molang.Expression[] arr = vectorFromArray(vec, missingDefault);
            return arr == null ? null : new Channel(arr, null, null, missingDefault);
        }
        double[] times = new double[keys.size()];
        Molang.Expression[][] values = new Molang.Expression[keys.size()][];
        int i = 0;
        for (Map.Entry<Double, JsonElement> e : keys.entrySet()) {
            times[i] = e.getKey();
            JsonArray vec = extractVector(e.getValue());
            Molang.Expression[] arr = vectorFromArray(vec, missingDefault);
            values[i] = arr != null ? arr : new Molang.Expression[]{
                    Molang.constant(missingDefault), Molang.constant(missingDefault), Molang.constant(missingDefault)};
            i++;
        }
        return new Channel(null, times, values, missingDefault);
    }

    private static Double tryParseTime(String key) {
        try {
            return Double.parseDouble(key);
        } catch (Exception e) {
            return null;
        }
    }

    private static JsonArray extractVector(JsonElement el) {
        if (el == null) return null;
        if (el.isJsonArray()) return el.getAsJsonArray();
        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();
            if (o.has("vector")) {
                JsonElement v = o.get("vector");
                if (v.isJsonArray()) return v.getAsJsonArray();
                if (v.isJsonPrimitive()) {
                    JsonArray arr = new JsonArray();
                    arr.add(v);
                    return arr;
                }
            }
            if (o.has("post")) {
                JsonArray a = extractVector(o.get("post"));
                if (a != null) return a;
            }
            if (o.has("pre")) {
                JsonArray a = extractVector(o.get("pre"));
                if (a != null) return a;
            }
        }
        if (el.isJsonPrimitive()) {
            JsonArray arr = new JsonArray();
            arr.add(el);
            return arr;
        }
        return null;
    }

    private static Molang.Expression[] vectorFromArray(JsonArray arr, float missingDefault) {
        if (arr == null) return null;
        Molang.Expression[] out = new Molang.Expression[3];
        for (int i = 0; i < 3; i++) {
            if (i < arr.size()) {
                JsonElement c = arr.get(i);
                if (c.isJsonPrimitive()) {
                    JsonPrimitive p = c.getAsJsonPrimitive();
                    if (p.isNumber()) {
                        out[i] = Molang.constant(p.getAsDouble());
                    } else if (p.isBoolean()) {
                        out[i] = Molang.constant(p.getAsBoolean() ? 1.0D : 0.0D);
                    } else {
                        out[i] = Molang.compile(p.getAsString());
                    }
                } else {
                    out[i] = Molang.constant(missingDefault);
                }
            } else {
                out[i] = Molang.constant(missingDefault);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ apply

    /**
     * Applies the animation at {@code elapsedSeconds} onto the model's pose
     * arrays (does not call solvePose). Returns the effective animation time.
     */
    public static double apply(Animation anim, BedrockModel model, double elapsedSeconds, Molang.Context ctx) {
        double t = elapsedSeconds;
        if (anim.loop) {
            if (anim.length > 0.0D) {
                t = elapsedSeconds - anim.length * Math.floor(elapsedSeconds / anim.length);
            }
        } else if (t < 0.0D) {
            t = 0.0D;
        } else if (anim.length > 0.0D && t > anim.length) {
            t = anim.length;
        }
        ctx.animTime = t;

        float[] tmp = new float[3];
        for (Map.Entry<String, BoneAnim> e : anim.bones.entrySet()) {
            BedrockModel.Bone bone = model.bonesByName.get(e.getKey());
            if (bone == null) continue;
            BoneAnim ba = e.getValue();
            if (ba.rotation != null) {
                ba.rotation.evaluate(t, ctx, tmp);
                bone.animRot[0] = tmp[0];
                bone.animRot[1] = tmp[1];
                bone.animRot[2] = tmp[2];
            }
            if (ba.position != null) {
                ba.position.evaluate(t, ctx, tmp);
                bone.animPos[0] = tmp[0];
                bone.animPos[1] = tmp[1];
                bone.animPos[2] = tmp[2];
            }
            if (ba.scale != null) {
                ba.scale.evaluate(t, ctx, tmp);
                bone.animScale[0] = tmp[0];
                bone.animScale[1] = tmp[1];
                bone.animScale[2] = tmp[2];
            }
        }
        return t;
    }

    // ------------------------------------------------------------- selection

    /**
     * Picks the animation name for a cosmetic from extra.state_machine (or the
     * companion state list) evaluated with the current Molang context.
     */
    public static String selectAnimation(CosmeticDefinition def, Map<String, Animation> animations, Molang.Context ctx) {
        String picked = null;
        JsonObject extra = def.extra;
        if (extra != null) {
            if ("companions".equals(def.category)) {
                picked = selectCompanion(extra, ctx);
            } else if (extra.has("state_machine") && extra.get("state_machine").isJsonObject()) {
                picked = selectStateMachine(extra.getAsJsonObject("state_machine"), ctx);
            }
        }
        if (picked != null) {
            String lower = picked.toLowerCase(Locale.ROOT);
            for (String key : animations.keySet()) {
                if (key.equalsIgnoreCase(picked)) return key;
            }
            for (String key : animations.keySet()) {
                if (key.toLowerCase(Locale.ROOT).equals(lower)) return key;
            }
        }
        if (animations.containsKey("idle")) return "idle";
        if (animations.containsKey("main")) return "main";
        return animations.isEmpty() ? null : animations.keySet().iterator().next();
    }

    private static String selectStateMachine(JsonObject sm, Molang.Context ctx) {
        String name = sm.has("name") ? sm.get("name").getAsString() : "";
        if (name.equalsIgnoreCase("single")) {
            return sm.has("anim") ? sm.get("anim").getAsString() : null;
        }
        if (sm.has("anim") && sm.get("anim").isJsonPrimitive() && name.isEmpty()) {
            return sm.get("anim").getAsString();
        }
        if (sm.has("controllers") && sm.get("controllers").isJsonArray()) {
            for (JsonElement ce : sm.getAsJsonArray("controllers")) {
                if (!ce.isJsonObject()) continue;
                JsonObject ctrl = ce.getAsJsonObject();
                if (!ctrl.has("states") || !ctrl.get("states").isJsonArray()) continue;
                String fallback = null;
                for (JsonElement se : ctrl.getAsJsonArray("states")) {
                    if (!se.isJsonObject()) continue;
                    JsonObject st = se.getAsJsonObject();
                    String anim = st.has("anim") ? st.get("anim").getAsString() : null;
                    if (anim == null) continue;
                    fallback = anim;
                    if (!st.has("plays_when")) return anim;
                    String cond = st.get("plays_when").getAsString();
                    if (Molang.eval(cond, ctx) != 0.0D) return anim;
                }
                if (fallback != null) return fallback;
            }
        }
        return null;
    }

    private static String selectCompanion(JsonObject extra, Molang.Context ctx) {
        ctx.setClient("lunar.is_or_was_state_follow_owner", 0.0D);
        ctx.setClient("lunar.is_or_was_state_playful_wander", 0.0D);
        String stateId = null;
        JsonElement spec = null;
        if (extra.has("states") && extra.get("states").isJsonArray()) {
            for (JsonElement se : extra.getAsJsonArray("states")) {
                if (!se.isJsonObject()) continue;
                JsonObject st = se.getAsJsonObject();
                String cond = st.has("condition") ? st.get("condition").getAsString() : "1";
                if (Molang.eval(cond, ctx) != 0.0D) {
                    stateId = st.has("id") ? st.get("id").getAsString() : "";
                    spec = st.get("animation");
                    break;
                }
            }
        }
        if (spec == null) spec = extra.get("default_anim");
        if (stateId != null) {
            if (stateId.contains("follow_owner")) {
                ctx.setClient("lunar.is_or_was_state_follow_owner", 1.0D);
            }
            if (stateId.contains("playful_wander")) {
                ctx.setClient("lunar.is_or_was_state_playful_wander", 1.0D);
            }
        }
        return pickAnimSpec(spec, ctx);
    }

    private static String pickAnimSpec(JsonElement spec, Molang.Context ctx) {
        if (spec == null) return null;
        if (spec.isJsonPrimitive()) {
            return spec.getAsString();
        }
        if (spec.isJsonObject()) {
            String first = null;
            for (Map.Entry<String, JsonElement> e : spec.getAsJsonObject().entrySet()) {
                if (first == null) first = e.getKey();
                JsonElement condEl = e.getValue();
                if (condEl == null) continue;
                if (condEl.isJsonPrimitive()) {
                    if (condEl.getAsJsonPrimitive().isBoolean()) {
                        if (condEl.getAsBoolean()) return e.getKey();
                    } else if (condEl.getAsJsonPrimitive().isNumber()) {
                        if (condEl.getAsDouble() != 0.0D) return e.getKey();
                    } else if (Molang.eval(condEl.getAsString(), ctx) != 0.0D) {
                        return e.getKey();
                    }
                }
            }
            return first;
        }
        if (spec.isJsonArray()) {
            List<String> names = new ArrayList<>();
            for (JsonElement e : spec.getAsJsonArray()) {
                if (e.isJsonPrimitive()) names.add(e.getAsString());
            }
            return names.isEmpty() ? null : names.get(0);
        }
        return null;
    }
}
