package io.github.sst.remake.util.playermotion;

import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.io.InputStream;
import java.util.List;

/** Run with: gradlew.bat runPlayerMotionTest */
public final class PlayerMotionTest {
    public static void main(String[] args) throws Exception {
        PlayerMotionLibrary lib = PlayerMotionLibrary.INSTANCE;
        List<EmoteDefinition> emotes = lib.emotes();
        System.out.println("manifest emotes: " + emotes.size());
        assert emotes.size() == 169 : "expected 169 emotes, got " + emotes.size();

        EmoteDefinition twerk = lib.bySlug("twerk");
        assert twerk != null;
        assert twerk.id == 3720241;
        assert twerk.looping && twerk.stopOnMove;
        assert twerk.durationMs == 700;
        assert twerk.animationEndMs == 650 : twerk.animationEndMs;

        // ---- model parse ----
        BobjModel model = lib.model(false);
        assert model != null;
        assert model.orderedBones.size() == 22 : model.orderedBones.size();
        assert model.meshes.containsKey("body");
        BobjModel.Mesh body = model.meshes.get("body");
        assert body.cornerCount == 5016 * 3 : body.cornerCount;
        assert model.vertexPos.size() == 2532;

        BobjModel.Bone head = model.bones.get("head");
        assert head != null && head.parent == model.bones.get("low_body");
        Vector4f headPivot = head.rest.transform(new Vector4f(0, 0, 0, 1));
        System.out.printf("head pivot: %.4f %.4f %.4f%n", headPivot.x, headPivot.y, headPivot.z);
        assert Math.abs(headPivot.x) < 1e-4 && Math.abs(headPivot.y - 1.5) < 1e-4 && Math.abs(headPivot.z) < 1e-4;

        BobjModel.Bone leftArm = model.bones.get("left_arm");
        Vector4f armPivot = leftArm.rest.transform(new Vector4f(0, 0, 0, 1));
        assert Math.abs(armPivot.x - 0.375) < 1e-3 && Math.abs(armPivot.y - 1.375) < 1e-3;

        // skinning weights are normalised
        for (List<BobjModel.Weight> weights : model.weights) {
            float sum = 0;
            for (BobjModel.Weight w : weights) sum += w.factor;
            assert Math.abs(sum - 1.0f) < 1e-3 : sum;
        }

        // ---- action parse/evaluate ----
        BobjAction action = lib.action(twerk);
        assert action != null;
        assert Math.abs(action.endFrame - 13.0f) < 1e-3;

        action.apply(model, 0.0f);
        model.solvePose();
        assert Math.abs(model.bones.get("left_arm").rotX + 0.198028f) < 1e-4f;
        assert Math.abs(model.bones.get("left_arm").rotY + 0.208481f) < 1e-4f;

        action.apply(model, 3.0f);
        model.solvePose();
        assert Math.abs(model.bones.get("left_arm").rotX + 0.333318f) < 1e-4f;
        assert Math.abs(model.bones.get("left_arm").rotY + 0.410695f) < 1e-4f;

        // skinning positions (checked against an independent Python reference implementation)
        float[][] f3 = skinAll(model, model);
        System.out.printf("twerk f3 v0: %.6f %.6f %.6f%n", f3[0][0], f3[0][1], f3[0][2]);
        System.out.printf("twerk f3 v100: %.6f %.6f %.6f%n", f3[100][0], f3[100][1], f3[100][2]);
        System.out.printf("twerk f3 v2531: %.6f %.6f %.6f%n", f3[2531][0], f3[2531][1], f3[2531][2]);
        for (int i = 0; i < f3.length; i++) {
            assert Float.isFinite(f3[i][0]) && Float.isFinite(f3[i][1]) && Float.isFinite(f3[i][2]) : i;
        }

        // ---- all emotes parse, pose, skin, props + textures exist ----
        BobjModel slim = lib.model(true);
        assert slim != null && slim.meshes.containsKey("body");

        int propFiles = 0;
        int propTextures = 0;
        for (EmoteDefinition emote : emotes) {
            BobjAction a = lib.action(emote);
            assert a != null : emote.slug;
            assert a.endFrame > 0 : emote.slug;
            assert a.groups.size() > 0 : emote.slug;

            a.apply(model, a.endFrame * 0.37f);
            model.solvePose();
            for (BobjModel.Bone bone : model.orderedBones) {
                Matrix4f m = bone.skin;
                assert Float.isFinite(m.m00()) && Float.isFinite(m.m01()) && Float.isFinite(m.m12())
                        && Float.isFinite(m.m23()) && Float.isFinite(m.m33()) : emote.slug;
            }
            float[][] skinned = skinAll(model, model);
            for (int i = 0; i < skinned.length; i++) {
                assert Float.isFinite(skinned[i][0]) && Float.isFinite(skinned[i][1]) && Float.isFinite(skinned[i][2])
                        : emote.slug + "#" + i;
                assert Math.abs(skinned[i][0]) < 6 && Math.abs(skinned[i][1]) < 6 && Math.abs(skinned[i][2]) < 6
                        : emote.slug + "#" + i + " out of range: " + skinned[i][0] + "," + skinned[i][1] + "," + skinned[i][2];
            }

            for (EmoteDefinition.Prop prop : emote.props) {
                BobjModel propModel = lib.prop(prop);
                assert propModel != null && !propModel.meshes.isEmpty() : emote.slug;
                propFiles++;
                float[][] propSkinned = skinAll(model, propModel);
                for (int i = 0; i < propSkinned.length; i++) {
                    assert Float.isFinite(propSkinned[i][0]) && Float.isFinite(propSkinned[i][1])
                            && Float.isFinite(propSkinned[i][2]) : emote.slug + " prop#" + i;
                }
                for (EmoteDefinition.Mesh mesh : prop.meshes) {
                    assert mesh.texture != null : emote.slug + "/" + mesh.name;
                    if ("sigma".equals(mesh.texture.getNamespace())) {
                        String path = "/assets/" + mesh.texture.getNamespace() + "/" + mesh.texture.getPath();
                        try (InputStream in = PlayerMotionTest.class.getResourceAsStream(path)) {
                            assert in != null : "missing texture resource " + path;
                        }
                        propTextures++;
                    }
                }
            }
        }
        System.out.println("all emotes ok; prop files: " + propFiles + ", sigma textures: " + propTextures);

        // slim model quick check
        BobjAction wave = lib.action(lib.bySlug("wave"));
        assert wave != null;
        wave.apply(slim, 5.0f);
        slim.solvePose();
        assert Float.isFinite(slim.bones.get("head").skin.m00());

        System.out.println("PlayerMotionTest OK");
    }

    /** Same weighting math as PlayerMotionRenderer.skin(), returns per-vertex skinned positions. */
    private static float[][] skinAll(BobjModel boneSource, BobjModel meshSource) {
        float[][] out = new float[meshSource.vertexPos.size()][3];
        for (int v = 0; v < out.length; v++) {
            float a00 = 0, a01 = 0, a02 = 0, a03 = 0;
            float a10 = 0, a11 = 0, a12 = 0, a13 = 0;
            float a20 = 0, a21 = 0, a22 = 0, a23 = 0;
            float a30 = 0, a31 = 0, a32 = 0, a33 = 0;
            boolean any = false;
            for (BobjModel.Weight w : meshSource.weights.get(v)) {
                BobjModel.Bone bone = boneSource.bones.get(w.bone);
                if (bone == null) continue;
                any = true;
                Matrix4f m = bone.skin;
                float f = w.factor;
                a00 += f * m.m00(); a01 += f * m.m10(); a02 += f * m.m20(); a03 += f * m.m30();
                a10 += f * m.m01(); a11 += f * m.m11(); a12 += f * m.m21(); a13 += f * m.m31();
                a20 += f * m.m02(); a21 += f * m.m12(); a22 += f * m.m22(); a23 += f * m.m32();
                a30 += f * m.m03(); a31 += f * m.m13(); a32 += f * m.m23(); a33 += f * m.m33();
            }
            if (!any) {
                a00 = 1; a11 = 1; a22 = 1; a33 = 1;
            }
            float[] p = meshSource.vertexPos.get(v);
            float x = p[0], y = p[1], z = p[2];
            float wOut = a30 * x + a31 * y + a32 * z + a33;
            if (wOut == 0) wOut = 1;
            out[v][0] = (a00 * x + a01 * y + a02 * z + a03) / wOut;
            out[v][1] = (a10 * x + a11 * y + a12 * z + a13) / wOut;
            out[v][2] = (a20 * x + a21 * y + a22 * z + a23) / wOut;
        }
        return out;
    }
}
