package io.github.sst.remake.util.cosmetics;

import java.util.ArrayList;
import java.util.List;

/**
 * Wavefront OBJ loader for the "default" headwear cosmetics (bandannas, early
 * hats/glasses). Coordinates are authored in blocks relative to the head
 * pivot, Y up, facing -Z.
 */
public final class ObjModel {
    public static final class Triangle {
        public final float[] pos = new float[9];
        public final float[] uv = new float[6];
        public final float[] normal = new float[9];
    }

    public final List<Triangle> triangles = new ArrayList<>();

    private ObjModel() {
    }

    public static ObjModel parse(String text) {
        ObjModel model = new ObjModel();
        List<float[]> verts = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<float[]> norms = new ArrayList<>();
        List<int[][]> faces = new ArrayList<>();

        for (String rawLine : text.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("v ")) {
                String[] p = line.split("\\s+");
                if (p.length >= 4) {
                    try {
                        verts.add(new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3])});
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else if (line.startsWith("vt ")) {
                String[] p = line.split("\\s+");
                if (p.length >= 3) {
                    try {
                        uvs.add(new float[]{Float.parseFloat(p[1]), 1.0F - Float.parseFloat(p[2])});
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else if (line.startsWith("vn ")) {
                String[] p = line.split("\\s+");
                if (p.length >= 4) {
                    try {
                        norms.add(new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3])});
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else if (line.startsWith("f ")) {
                String[] tokens = line.split("\\s+");
                if (tokens.length < 4) continue;
                int count = tokens.length - 1;
                int[][] corners = new int[count][3];
                boolean ok = true;
                for (int i = 0; i < count; i++) {
                    String[] parts = tokens[i + 1].split("/", -1);
                    try {
                        int vi = Integer.parseInt(parts[0]);
                        corners[i][0] = vi > 0 ? vi - 1 : verts.size() + vi;
                        if (parts.length > 1 && !parts[1].isEmpty()) {
                            int ti = Integer.parseInt(parts[1]);
                            corners[i][1] = ti > 0 ? ti - 1 : uvs.size() + ti;
                        } else {
                            corners[i][1] = -1;
                        }
                        if (parts.length > 2 && !parts[2].isEmpty()) {
                            int ni = Integer.parseInt(parts[2]);
                            corners[i][2] = ni > 0 ? ni - 1 : norms.size() + ni;
                        } else {
                            corners[i][2] = -1;
                        }
                    } catch (Exception e) {
                        ok = false;
                        break;
                    }
                }
                if (ok) faces.add(corners);
            }
        }

        for (int[][] face : faces) {
            for (int i = 1; i + 1 < face.length; i++) {
                int[] a = face[0];
                int[] b = face[i];
                int[] c = face[i + 1];
                if (!validIndex(a[0], verts) || !validIndex(b[0], verts) || !validIndex(c[0], verts)) continue;
                Triangle tri = new Triangle();
                int[] idx = {a[0], b[0], c[0]};
                int[] tidx = {a[1], b[1], c[1]};
                int[] nidx = {a[2], b[2], c[2]};
                for (int k = 0; k < 3; k++) {
                    float[] v = verts.get(idx[k]);
                    tri.pos[k * 3] = v[0];
                    tri.pos[k * 3 + 1] = v[1];
                    tri.pos[k * 3 + 2] = v[2];
                    if (validIndex(tidx[k], uvs)) {
                        float[] uv = uvs.get(tidx[k]);
                        tri.uv[k * 2] = uv[0];
                        tri.uv[k * 2 + 1] = uv[1];
                    }
                }
                float fx = 0.0F, fy = 0.0F, fz = 1.0F;
                float ux = tri.pos[3] - tri.pos[0];
                float uy = tri.pos[4] - tri.pos[1];
                float uz = tri.pos[5] - tri.pos[2];
                float vx = tri.pos[6] - tri.pos[0];
                float vy = tri.pos[7] - tri.pos[1];
                float vz = tri.pos[8] - tri.pos[2];
                fx = uy * vz - uz * vy;
                fy = uz * vx - ux * vz;
                fz = ux * vy - uy * vx;
                float fl = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
                if (fl > 1.0E-8F) {
                    fx /= fl;
                    fy /= fl;
                    fz /= fl;
                }
                for (int k = 0; k < 3; k++) {
                    if (validIndex(nidx[k], norms)) {
                        float[] n = norms.get(nidx[k]);
                        tri.normal[k * 3] = n[0];
                        tri.normal[k * 3 + 1] = n[1];
                        tri.normal[k * 3 + 2] = n[2];
                    } else {
                        tri.normal[k * 3] = fx;
                        tri.normal[k * 3 + 1] = fy;
                        tri.normal[k * 3 + 2] = fz;
                    }
                }
                model.triangles.add(tri);
            }
        }
        return model;
    }

    private static boolean validIndex(int i, List<float[]> list) {
        return i >= 0 && i < list.size();
    }
}
