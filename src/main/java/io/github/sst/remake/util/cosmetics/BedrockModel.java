package io.github.sst.remake.util.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parsed Bedrock entity geometry (minecraft:geometry) used by Lunar Client
 * cosmetics: bones with pivots/rotations, cubes with box UV or per-face UV
 * (including inflate/mirror/uv_rotation).
 *
 * Coordinates are Bedrock model pixels (16 px = 1 block), Y up, origin at the
 * player's feet, facing -Z (same layout as the vanilla player skeleton bones
 * "bipedHead", "bipedBody", etc. that these models embed).
 */
public final class BedrockModel {
    private static final float DEG = (float) (Math.PI / 180.0);

    public final float textureWidth;
    public final float textureHeight;
    public final List<Bone> bones = new ArrayList<>();
    public final Map<String, Bone> bonesByName = new HashMap<>();
    public final List<Bone> roots = new ArrayList<>();
    public final List<Cube> cubes = new ArrayList<>();
    public Bone headBone;

    private BedrockModel(float textureWidth, float textureHeight) {
        this.textureWidth = textureWidth;
        this.textureHeight = textureHeight;
    }

    public static final class Bone {
        public final int index;
        public final String name;
        public int parentIndex = -1;
        public Bone parent;
        public final List<Bone> children = new ArrayList<>();
        public final float px, py, pz;
        public final float rx, ry, rz;
        public final List<Cube> cubes = new ArrayList<>();

        public final Matrix4f total = new Matrix4f();
        public final float[] animPos = new float[3];
        public final float[] animRot = new float[3];
        public final float[] animScale = {1.0F, 1.0F, 1.0F};

        Bone(int index, String name, float px, float py, float pz, float rx, float ry, float rz) {
            this.index = index;
            this.name = name;
            this.px = px;
            this.py = py;
            this.pz = pz;
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
        }
    }

    public static final class Cube {
        public final Bone bone;
        public final float[] pivot = new float[3];
        public final float rotX, rotY, rotZ;
        public final Face[] faces;
        public final Matrix4f local = new Matrix4f();

        Cube(Bone bone, float[] pivot, float rotX, float rotY, float rotZ, Face[] faces) {
            this.bone = bone;
            System.arraycopy(pivot, 0, this.pivot, 0, 3);
            this.rotX = rotX;
            this.rotY = rotY;
            this.rotZ = rotZ;
            this.faces = faces;
            if (rotX != 0.0F || rotY != 0.0F || rotZ != 0.0F) {
                local.translation(pivot[0], pivot[1], pivot[2]);
                local.rotateZ(rotZ * DEG);
                local.rotateY(rotY * DEG);
                local.rotateX(rotX * DEG);
                local.translate(-pivot[0], -pivot[1], -pivot[2]);
            }
        }
    }

    public static final class Face {
        /** 4 corners x 3 coordinates, model pixels. */
        public final float[] pos = new float[12];
        /** 4 corners x 2 normalized UV (top-left, top-right, bottom-right, bottom-left). */
        public final float[] uv = new float[8];
        /** Outward normal in rest model space. */
        public final float nx, ny, nz;

        Face(float nx, float ny, float nz) {
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
        }
    }

    public static BedrockModel parse(JsonObject root) {
        JsonArray geos = root.getAsJsonArray("minecraft:geometry");
        if (geos == null || geos.isEmpty()) throw new IllegalArgumentException("No minecraft:geometry");
        JsonObject geo = geos.get(0).getAsJsonObject();
        JsonObject desc = geo.has("description") ? geo.getAsJsonObject("description") : new JsonObject();
        float tw = desc.has("texture_width") ? desc.get("texture_width").getAsFloat() : 64.0F;
        float th = desc.has("texture_height") ? desc.get("texture_height").getAsFloat() : 64.0F;
        if (tw <= 0.0F) tw = 64.0F;
        if (th <= 0.0F) th = 64.0F;

        BedrockModel model = new BedrockModel(tw, th);
        JsonArray bonesArr = geo.has("bones") ? geo.getAsJsonArray("bones") : new JsonArray();

        Map<String, Integer> indexByName = new HashMap<>();
        List<JsonObject> boneObjs = new ArrayList<>();
        for (JsonElement be : bonesArr) {
            if (!be.isJsonObject()) continue;
            JsonObject bo = be.getAsJsonObject();
            if (!bo.has("name")) continue;
            boneObjs.add(bo);
            indexByName.put(bo.get("name").getAsString(), indexByName.size());
        }

        // create bones
        for (int i = 0; i < boneObjs.size(); i++) {
            JsonObject bo = boneObjs.get(i);
            String name = bo.get("name").getAsString();
            float[] pivot = readVec3(bo.get("pivot"), 0.0F, 0.0F, 0.0F);
            float[] rot = readVec3(bo.get("rotation"), 0.0F, 0.0F, 0.0F);
            Bone bone = new Bone(i, name, pivot[0], pivot[1], pivot[2], rot[0], rot[1], rot[2]);
            model.bones.add(bone);
            model.bonesByName.put(name, bone);
            if (name.equalsIgnoreCase("bipedHead") || name.equalsIgnoreCase("head")) {
                if (model.headBone == null || name.equalsIgnoreCase("bipedHead")) model.headBone = bone;
            }
            if (bo.has("parent") && !bo.get("parent").isJsonNull()) {
                Integer pi = indexByName.get(bo.get("parent").getAsString());
                if (pi != null && pi != i) bone.parentIndex = pi;
            }
        }
        // link parents / roots
        for (Bone bone : model.bones) {
            if (bone.parentIndex >= 0) {
                bone.parent = model.bones.get(bone.parentIndex);
                bone.parent.children.add(bone);
            } else {
                model.roots.add(bone);
            }
        }

        // parse cubes into faces
        for (int i = 0; i < boneObjs.size(); i++) {
            JsonObject bo = boneObjs.get(i);
            Bone bone = model.bones.get(i);
            JsonArray cubesArr = bo.has("cubes") ? bo.getAsJsonArray("cubes") : null;
            if (cubesArr == null) continue;
            for (JsonElement ce : cubesArr) {
                if (!ce.isJsonObject()) continue;
                Cube cube = parseCube(ce.getAsJsonObject(), bone, tw, th);
                if (cube.faces.length == 0) continue;
                bone.cubes.add(cube);
                model.cubes.add(cube);
            }
        }
        return model;
    }

    private static float[] readVec3(JsonElement el, float dx, float dy, float dz) {
        float[] out = {dx, dy, dz};
        if (el != null && el.isJsonArray()) {
            JsonArray a = el.getAsJsonArray();
            for (int i = 0; i < Math.min(3, a.size()); i++) {
                try {
                    out[i] = a.get(i).getAsFloat();
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }

    private static Cube parseCube(JsonObject co, Bone bone, float tw, float th) {
        float[] origin = readVec3(co.get("origin"), 0.0F, 0.0F, 0.0F);
        float[] size = readVec3(co.get("size"), 0.0F, 0.0F, 0.0F);
        float inflate = co.has("inflate") ? co.get("inflate").getAsFloat() : 0.0F;
        boolean mirror = co.has("mirror") && co.get("mirror").getAsBoolean();
        float[] pivot = co.has("pivot") ? readVec3(co.get("pivot"), 0.0F, 0.0F, 0.0F)
                : new float[] {0.0F, 0.0F, 0.0F};
        float[] rot = readVec3(co.get("rotation"), 0.0F, 0.0F, 0.0F);

        float x0 = origin[0] - inflate;
        float y0 = origin[1] - inflate;
        float z0 = origin[2] - inflate;
        float x1 = origin[0] + size[0] + inflate;
        float y1 = origin[1] + size[1] + inflate;
        float z1 = origin[2] + size[2] + inflate;

        List<Face> faces = new ArrayList<>();
        JsonElement uvEl = co.get("uv");
        if (uvEl != null && uvEl.isJsonArray()) {
            JsonArray uv = uvEl.getAsJsonArray();
            float u = uv.size() > 0 ? uv.get(0).getAsFloat() : 0.0F;
            float v = uv.size() > 1 ? uv.get(1).getAsFloat() : 0.0F;
            float w = size[0], h = size[1], d = size[2];
            // Canonical Bedrock/Blockbench Box UV layout:
            // east (+X) at u, north (-Z) at u+d, west (-X) at u+d+w, south (+Z) at u+d+w+d,
            // up (+Y) at (u+d, v), down (-Y) at (u+d+w, v).
            // Mirror swaps east/west slots and flips U horizontally without inverting geometry bounds.
            float eastU = mirror ? (u + d + w) : u;
            float westU = mirror ? u : (u + d + w);
            addQuadBox(faces, "up", x0, y0, z0, x1, y1, z1, u + d, v, w, d, tw, th, mirror, false);
            addQuadBox(faces, "down", x0, y0, z0, x1, y1, z1, u + d + w, v, w, d, tw, th, mirror, false);
            addQuadBox(faces, "north", x0, y0, z0, x1, y1, z1, u + d, v + d, w, h, tw, th, mirror, false);
            addQuadBox(faces, "south", x0, y0, z0, x1, y1, z1, u + d + w + d, v + d, w, h, tw, th, mirror, false);
            addQuadBox(faces, "east", x0, y0, z0, x1, y1, z1, eastU, v + d, d, h, tw, th, mirror, false);
            addQuadBox(faces, "west", x0, y0, z0, x1, y1, z1, westU, v + d, d, h, tw, th, mirror, false);
        } else if (uvEl != null && uvEl.isJsonObject()) {
            JsonObject uvObj = uvEl.getAsJsonObject();
            for (String kind : FACE_ORDER) {
                if (!uvObj.has(kind) || !uvObj.get(kind).isJsonObject()) continue;
                JsonObject f = uvObj.getAsJsonObject(kind);
                float[] uv = readVec3(f.get("uv"), 0.0F, 0.0F, 0.0F);
                float[] uvSize = readVec3(f.get("uv_size"), size[0], size[1], 0.0F);
                if (Math.abs(uvSize[0]) < 1.0E-6F && Math.abs(uvSize[1]) < 1.0E-6F) continue;
                if (isFaceDegenerate(kind, x1 - x0, y1 - y0, z1 - z0)) continue;
                float uvRot = f.has("uv_rotation") ? f.get("uv_rotation").getAsFloat() : 0.0F;
                addQuadPerFace(faces, kind, x0, y0, z0, x1, y1, z1,
                        uv[0], uv[1], uvSize[0], uvSize[1], uvRot, tw, th);
            }
        }
        return new Cube(bone, pivot, rot[0], rot[1], rot[2], faces.toArray(new Face[0]));
    }

    private static boolean isFaceDegenerate(String kind, float dx, float dy, float dz) {
        return switch (kind) {
            case "north", "south" -> Math.abs(dx) < 1.0E-6F || Math.abs(dy) < 1.0E-6F;
            case "east", "west" -> Math.abs(dz) < 1.0E-6F || Math.abs(dy) < 1.0E-6F;
            default -> Math.abs(dx) < 1.0E-6F || Math.abs(dz) < 1.0E-6F;
        };
    }

    private static final String[] FACE_ORDER = {"north", "east", "south", "west", "up", "down"};

    /**
     * Canonical Bedrock / Blockbench face corner order (TL, TR, BR, BL) matching
     * Bedrock's coordinate convention (+X = west, +Y = up, -Z = north).
     */
    private static float[][] corners(String kind,
                                     float x0, float y0, float z0, float x1, float y1, float z1) {
        return switch (kind) {
            case "north" -> new float[][]{
                    {x0, y1, z0}, {x1, y1, z0}, {x1, y0, z0}, {x0, y0, z0}};
            case "south" -> new float[][]{
                    {x1, y1, z1}, {x0, y1, z1}, {x0, y0, z1}, {x1, y0, z1}};
            case "east" -> new float[][]{
                    {x1, y1, z0}, {x1, y1, z1}, {x1, y0, z1}, {x1, y0, z0}};
            case "west" -> new float[][]{
                    {x0, y1, z1}, {x0, y1, z0}, {x0, y0, z0}, {x0, y0, z1}};
            case "up" -> new float[][]{
                    {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}, {x0, y1, z0}};
            default -> new float[][]{ // down
                    {x0, y0, z1}, {x1, y0, z1}, {x1, y0, z0}, {x0, y0, z0}};
        };
    }

    private static Face newFace(String kind) {
        return switch (kind) {
            case "north" -> new Face(0, 0, -1);
            case "south" -> new Face(0, 0, 1);
            case "east" -> new Face(1, 0, 0);
            case "west" -> new Face(-1, 0, 0);
            case "up" -> new Face(0, 1, 0);
            default -> new Face(0, -1, 0);
        };
    }

    private static void addQuadBox(List<Face> out, String kind,
                                   float x0, float y0, float z0, float x1, float y1, float z1,
                                   float ru, float rv, float rw, float rh, float tw, float th,
                                   boolean mirror, boolean flipV) {
        if (Math.abs(rw) < 1.0E-6F || Math.abs(rh) < 1.0E-6F) return;
        if (isFaceDegenerate(kind, x1 - x0, y1 - y0, z1 - z0)) return;
        Face face = newFace(kind);
        float[][] c = corners(kind, x0, y0, z0, x1, y1, z1);
        float[] us = mirror ? new float[]{1.0F, 0.0F, 0.0F, 1.0F} : new float[]{0.0F, 1.0F, 1.0F, 0.0F};
        float[] vs = flipV ? new float[]{1.0F, 1.0F, 0.0F, 0.0F} : new float[]{0.0F, 0.0F, 1.0F, 1.0F};
        for (int i = 0; i < 4; i++) {
            face.pos[i * 3] = c[i][0];
            face.pos[i * 3 + 1] = c[i][1];
            face.pos[i * 3 + 2] = c[i][2];
            face.uv[i * 2] = (ru + rw * us[i]) / tw;
            face.uv[i * 2 + 1] = (rv + rh * vs[i]) / th;
        }
        out.add(face);
    }

    private static void addQuadPerFace(List<Face> out, String kind,
                                       float x0, float y0, float z0, float x1, float y1, float z1,
                                       float u, float v, float su, float sv, float uvRotation,
                                       float tw, float th) {
        Face face = newFace(kind);
        float[][] c = corners(kind, x0, y0, z0, x1, y1, z1);
        float[] ts = {0.0F, 1.0F, 1.0F, 0.0F};
        float[] ss = {0.0F, 0.0F, 1.0F, 1.0F};
        double ang = -uvRotation * Math.PI / 180.0;
        double cos = Math.cos(ang);
        double sin = Math.sin(ang);
        for (int i = 0; i < 4; i++) {
            face.pos[i * 3] = c[i][0];
            face.pos[i * 3 + 1] = c[i][1];
            face.pos[i * 3 + 2] = c[i][2];
            double t = ts[i] - 0.5D;
            double s = ss[i] - 0.5D;
            double rt = 0.5D + (t * cos - s * sin);
            double rs = 0.5D + (t * sin + s * cos);
            face.uv[i * 2] = (float) ((u + su * rt) / tw);
            face.uv[i * 2 + 1] = (float) ((v + sv * rs) / th);
        }
        out.add(face);
    }

    /** Resets every bone's animated pose values. */
    public void resetPose() {
        for (Bone b : bones) {
            b.animPos[0] = 0.0F;
            b.animPos[1] = 0.0F;
            b.animPos[2] = 0.0F;
            b.animRot[0] = 0.0F;
            b.animRot[1] = 0.0F;
            b.animRot[2] = 0.0F;
            b.animScale[0] = 1.0F;
            b.animScale[1] = 1.0F;
            b.animScale[2] = 1.0F;
        }
    }

    /**
     * Computes model-space transforms for all bones.
     *
     * @param headYawRad   relative head yaw (vanilla relativeHeadYaw, radians)
     * @param headPitchRad vanilla head pitch (radians, positive looks down)
     */
    public void solvePose(float headYawRad, float headPitchRad) {
        for (Bone root : roots) {
            solveBone(root, null, headYawRad, headPitchRad);
        }
    }

    private void solveBone(Bone bone, Matrix4f parentTotal, float headYawRad, float headPitchRad) {
        float rx = (bone.rx + bone.animRot[0]) * DEG;
        float ry = (bone.ry + bone.animRot[1]) * DEG;
        float rz = (bone.rz + bone.animRot[2]) * DEG;
        if (bone == headBone) {
            // Bedrock space is Y-up while vanilla model space is Y-down: both yaw and pitch negate.
            ry -= headYawRad;
            rx -= headPitchRad;
        }
        Matrix4f local = new Matrix4f();
        local.translation(bone.px + bone.animPos[0], bone.py + bone.animPos[1], bone.pz + bone.animPos[2]);
        local.rotateZ(rz);
        local.rotateY(ry);
        local.rotateX(rx);
        local.scale(bone.animScale[0], bone.animScale[1], bone.animScale[2]);
        local.translate(-bone.px, -bone.py, -bone.pz);
        if (parentTotal == null) {
            bone.total.set(local);
        } else {
            bone.total.set(parentTotal).mul(local);
        }
        for (Bone child : bone.children) {
            solveBone(child, bone.total, headYawRad, headPitchRad);
        }
    }

    /** Returns the ordered map of bone name -> bone for debug/tests. */
    public Map<String, Bone> boneMap() {
        return new LinkedHashMap<>(bonesByName);
    }
}
