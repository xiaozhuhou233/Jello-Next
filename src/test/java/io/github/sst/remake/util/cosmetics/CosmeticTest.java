package io.github.sst.remake.util.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Vector3f;

import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Run with: gradlew.bat runCosmeticTest */
public final class CosmeticTest {
    public static void main(String[] args) throws Exception {
        CosmeticLibrary lib = CosmeticLibrary.INSTANCE;
        List<CosmeticDefinition> all = lib.all();
        System.out.println("manifest cosmetics: " + all.size());
        assert all.size() == 532 : "expected 532 cosmetics, got " + all.size();

        int[] expected = {120, 116, 119, 120, 57};
        for (int i = 0; i < CosmeticLibrary.CATEGORIES.length; i++) {
            List<CosmeticDefinition> list = lib.byCategory(CosmeticLibrary.CATEGORIES[i]);
            System.out.println("  " + CosmeticLibrary.CATEGORIES[i] + ": " + list.size());
            assert list.size() == expected[i] : CosmeticLibrary.CATEGORIES[i] + " count " + list.size();
        }

        // ---- molang sanity ----
        Molang.Context ctx = new Molang.Context();
        ctx.lifeTime = 0.5D;
        ctx.animTime = 0.25D;
        assert Math.abs(Molang.eval("math.cos(q.life_time * 0) * 5", ctx) - 5.0D) < 1e-9;
        assert Math.abs(Molang.eval("math.clamp(12, 0, 10)", ctx) - 10.0D) < 1e-9;
        assert Math.abs(Molang.eval("math.mod(7.5, 2)", ctx) - 1.5D) < 1e-6;
        assert Math.abs(Molang.eval("q.life_time > 0.4 ? 3 : 4", ctx) - 3.0D) < 1e-9;
        assert Math.abs(Molang.eval("math.lerp(2, 4, 0.25)", ctx) - 2.5D) < 1e-9;
        assert Math.abs(Molang.eval("(q.life_time > 0) ? { v.last = 0; v.next = 5; };(v.next > 1) ? { v.last = v.next; }; v.last", ctx) - 5.0D) < 1e-9;
        assert Math.abs(Molang.eval("temp.rot=math.abs(-3);return math.max(temp.rot,4);", ctx) - 4.0D) < 1e-9;
        assert Math.abs(Molang.eval("lunar.interval(4, 1)", ctx) - 1.0D) < 1e-9;
        ctx.lifeTime = 2.0D;
        assert Math.abs(Molang.eval("lunar.interval(4, 1)", ctx)) < 1e-9;
        assert Math.abs(Molang.eval("math.sigmoid", ctx)) < 1e-9; // unknown -> 0
        ctx.lifeTime = 100.0D;
        assert Math.abs(Molang.eval("lunar.sigmoid(0, 20, 0.9)", ctx)) < 1e-9;
        assert Math.abs(Molang.eval("lunar.sigmoid(100, 20, 0.9)", ctx) - 20.0D) < 1e-6;

        // ---- known examples ----
        CosmeticDefinition crown = lib.bySlug("headwear", "royal-crown");
        assert crown != null && crown.isBedrock() && "headwear".equals(crown.category);
        BedrockModel crownModel = lib.bedrock(crown);
        assert crownModel != null;
        System.out.println("Royal Crown bones=" + crownModel.bones.size() + " cubes=" + crownModel.cubes.size());
        assert crownModel.bones.size() == 23 : crownModel.bones.size();
        assert crownModel.cubes.size() == 62 : crownModel.cubes.size();
        BedrockModel.Bone head = crownModel.bonesByName.get("bipedHead");
        assert head != null && head.py == 24.0F && head.px == 0.0F && head.pz == 0.0F;

        CosmeticDefinition iceWings = lib.bySlug("wings", "ice-wings");
        assert iceWings != null && "wings".equals(iceWings.category);
        BedrockModel wingsModel = lib.bedrock(iceWings);
        assert wingsModel != null && wingsModel.bones.size() == 28 : wingsModel == null ? -1 : wingsModel.bones.size();
        Map<String, BedrockAnimation.Animation> wingAnims = lib.animations(iceWings);
        assert wingAnims.containsKey("idle");
        BedrockAnimation.Animation idle = wingAnims.get("idle");
        assert idle.loop;
        Molang.Context wctx = new Molang.Context();
        wctx.lifeTime = 0.25D;
        wingsModel.resetPose();
        BedrockAnimation.apply(idle, wingsModel, 0.25D, wctx);
        wingsModel.solvePose(0.0F, 0.0F);
        float wingRot = wingsModel.bonesByName.get("wing_L").animRot[1];
        // "-15-math.cos(0.25*200)*22"
        double expectedRot = -15.0D - Math.cos(0.25D * 200.0D) * 22.0D;
        assert Math.abs(wingRot - expectedRot) < 1e-3 : wingRot + " vs " + expectedRot;
        System.out.printf("Ice Wings wing_L rotY at t=0.25: %.3f (expected %.3f)%n", wingRot, expectedRot);

        // ---- every cosmetic round trip ----
        int bedrockCount = 0;
        int objCount = 0;
        int cloakCount = 0;
        int animatedTextures = 0;
        int animatedModels = 0;
        double maxCoord = 0.0D;
        for (CosmeticDefinition def : all) {
            // textures must exist with the exact expected PNG dimensions
            try (InputStream in = CosmeticTest.class.getResourceAsStream("/assets/sigma/" + def.texturePath)) {
                assert in != null : "missing texture " + def.texturePath + " for " + def.slug;
                byte[] hdr = in.readNBytes(24);
                assert hdr.length == 24 && (hdr[0] & 0xFF) == 0x89 && hdr[1] == 'P';
                int w = ((hdr[16] & 0xFF) << 24) | ((hdr[17] & 0xFF) << 16) | ((hdr[18] & 0xFF) << 8) | (hdr[19] & 0xFF);
                int h = ((hdr[20] & 0xFF) << 24) | ((hdr[21] & 0xFF) << 16) | ((hdr[22] & 0xFF) << 8) | (hdr[23] & 0xFF);
                assert w == def.frameWidth : def.slug + " png width " + w + " expected " + def.frameWidth;
                assert h == def.frameHeight * def.frames : def.slug + " png height " + h + " expected " + (def.frameHeight * def.frames);
            }
            if (def.frames > 1) animatedTextures++;

            if (def.isCloak()) {
                cloakCount++;
                assert def.model == null && def.anim == null;
                continue;
            }
            try (InputStream in = CosmeticTest.class.getResourceAsStream("/assets/sigma/cosmetics/" + def.model)) {
                assert in != null : "missing model " + def.model + " for " + def.slug;
            }
            if (def.isObj()) {
                objCount++;
                ObjModel om = lib.obj(def);
                assert om != null && !om.triangles.isEmpty() : "obj empty " + def.slug;
                for (ObjModel.Triangle t : om.triangles) {
                    for (float v : t.pos) assert Float.isFinite(v);
                    for (float v : t.uv) assert Float.isFinite(v);
                }
                continue;
            }
            bedrockCount++;
            BedrockModel model = lib.bedrock(def);
            assert model != null && !model.cubes.isEmpty() : "bedrock model empty " + def.slug;
            assert model.bones.size() == model.bonesByName.size();
            for (BedrockModel.Cube cube : model.cubes) {
                assert cube.faces.length > 0 : def.slug + " cube without faces";
                for (BedrockModel.Face f : cube.faces) {
                    for (float v : f.pos) assert Float.isFinite(v) && Math.abs(v) < 4096.0F : def.slug;
                    for (float v : f.uv) assert Float.isFinite(v) && v > -2.0F && v < 3.0F : def.slug + " uv " + v;
                }
            }
            if (def.anim != null) {
                try (InputStream in = CosmeticTest.class.getResourceAsStream("/assets/sigma/cosmetics/" + def.anim)) {
                    assert in != null : "missing anim " + def.anim;
                }
                Map<String, BedrockAnimation.Animation> anims = lib.animations(def);
                assert !anims.isEmpty() : "no animations parsed for " + def.slug;
                animatedModels++;

                Molang.Context c = new Molang.Context();
                fillOptions(def, c);
                c.lifeTime = 1.5D;
                c.setQuery("is_crouching", 0);
                c.setQuery("owner_distance", 2.0D);
                String picked = BedrockAnimation.selectAnimation(def, anims, c);
                assert picked != null && anims.containsKey(picked) : "bad anim selection for " + def.slug + ": " + picked;
                BedrockAnimation.Animation anim = anims.get(picked);
                for (double t : new double[]{0.0D, 0.37D, 1.25D, 3.4D}) {
                    model.resetPose();
                    BedrockAnimation.apply(anim, model, t, c);
                    model.solvePose(0.15F, -0.1F);
                    Vector3f p = new Vector3f();
                    for (BedrockModel.Cube cube : model.cubes) {
                        for (BedrockModel.Face face : cube.faces) {
                            for (int i = 0; i < 4; i++) {
                                float x = face.pos[i * 3], y = face.pos[i * 3 + 1], z = face.pos[i * 3 + 2];
                                cube.bone.total.transformPosition(x, y, z, p);
                                cube.local.transformPosition(p, p);
                                assert Float.isFinite(p.x) && Float.isFinite(p.y) && Float.isFinite(p.z)
                                        : def.slug + " non-finite pose";
                                double m = Math.max(Math.abs(p.x), Math.max(Math.abs(p.y), Math.abs(p.z)));
                                if (m > maxCoord) maxCoord = m;
                                assert m < 5000.0D : def.slug + " exploded pose " + m;
                            }
                        }
                    }
                }
            } else {
                model.resetPose();
                model.solvePose(0.0F, 0.0F);
            }
        }
        System.out.println("bedrock=" + bedrockCount + " obj=" + objCount + " cloaks=" + cloakCount);
        System.out.println("animated textures=" + animatedTextures + " animated models=" + animatedModels);
        System.out.printf("max posed coord: %.2f px%n", maxCoord);
        assert bedrockCount == 380 && objCount == 32 && cloakCount == 120;
        assert animatedTextures == 169;
        System.out.println("CosmeticTest OK");
    }

    private static void fillOptions(CosmeticDefinition def, Molang.Context ctx) {
        JsonObject extra = def.extra;
        if (extra == null || !extra.has("cosmetic_options") || !extra.get("cosmetic_options").isJsonArray()) return;
        JsonArray opts = extra.getAsJsonArray("cosmetic_options");
        for (JsonElement el : opts) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            if (!o.has("id")) continue;
            String id = o.get("id").getAsString().toLowerCase(Locale.ROOT);
            double d = o.has("default") && o.get("default").isJsonPrimitive() ? o.get("default").getAsDouble() : 0.0D;
            ctx.options.put(id, d);
        }
    }
}
