package io.github.sst.remake.util.cosmetics;

import io.github.sst.remake.util.render.image.Resources;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Software-renders crisp, accurately textured 3D showcase thumbnails for every cosmetic:
 * - Cloaks: extracts ONLY the canonical 10x16 outer cape face ([1..11]/22 x [1..17]/17)
 *   from frame 0 so previews never show the black/mirrored inner half or vertical animation strip.
 * - Wings / Headwear / Pets / Companions (Bedrock & OBJ): Z-buffered 3/4 isometric 3D render
 *   using the exact model geometry + frame-0 texture sampling + directional lighting.
 */
public final class CosmeticPreviewRenderer {
    private CosmeticPreviewRenderer() {
    }

    private static final class Tri {
        final float[] sx = new float[3];
        final float[] sy = new float[3];
        final float[] sz = new float[3];
        final float[] u = new float[3];
        final float[] v = new float[3];
        final float shade;

        Tri(float x0, float y0, float z0, float u0, float v0,
            float x1, float y1, float z1, float u1, float v1,
            float x2, float y2, float z2, float u2, float v2,
            float shade) {
            sx[0] = x0; sy[0] = y0; sz[0] = z0; u[0] = u0; v[0] = v0;
            sx[1] = x1; sy[1] = y1; sz[1] = z1; u[1] = u1; v[1] = v1;
            sx[2] = x2; sy[2] = y2; sz[2] = z2; u[2] = u2; v[2] = v2;
            this.shade = shade;
        }
    }

    /** Generates a clean RGBA preview image for the given cosmetic (never returns raw UV sheets). */
    public static BufferedImage renderPreview(CosmeticDefinition def) {
        if (def == null || def.texturePath == null) return null;
        BufferedImage rawSheet = loadFrame0(def);
        if (rawSheet == null) return null;

        if (def.isCloak()) {
            return renderCloakFront(rawSheet);
        }

        if (def.isBedrock()) {
            BedrockModel model = CosmeticLibrary.INSTANCE.bedrock(def);
            if (model != null && !model.cubes.isEmpty()) {
                BufferedImage rendered = renderBedrock3D(model, rawSheet, def.category);
                if (rendered != null) return rendered;
            }
        } else if (def.isObj()) {
            ObjModel obj = CosmeticLibrary.INSTANCE.obj(def);
            if (obj != null && !obj.triangles.isEmpty()) {
                BufferedImage rendered = renderObj3D(obj, rawSheet);
                if (rendered != null) return rendered;
            }
        }

        return rawSheet;
    }

    private static BufferedImage loadFrame0(CosmeticDefinition def) {
        try (InputStream in = Resources.readInputStream(def.texturePath)) {
            BufferedImage full = ImageIO.read(in);
            if (full == null) return null;
            int fw = def.frameWidth > 0 ? Math.min(def.frameWidth, full.getWidth()) : full.getWidth();
            int fh = def.frameHeight > 0 ? Math.min(def.frameHeight, full.getHeight()) : full.getHeight();
            if (fw == full.getWidth() && fh == full.getHeight()) {
                return full;
            }
            return full.getSubimage(0, 0, fw, fh);
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Crops the canonical 10:16 front cape face ([1..11]/22 x [1..17]/17) and upscales crisply. */
    private static BufferedImage renderCloakFront(BufferedImage frame0) {
        int fw = frame0.getWidth();
        int fh = frame0.getHeight();
        int x0 = Math.max(0, Math.round(fw / 22.0F));
        int y0 = Math.max(0, Math.round(fh / 17.0F));
        int cw = Math.max(1, Math.min(fw - x0, Math.round(fw * 10.0F / 22.0F)));
        int ch = Math.max(1, Math.min(fh - y0, fh - y0));

        BufferedImage cropped = frame0.getSubimage(x0, y0, cw, ch);
        int outW = 160;
        int outH = 256;
        BufferedImage out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(cropped, 0, 0, outW, outH, null);
        g.dispose();
        return out;
    }

    private static BufferedImage renderBedrock3D(BedrockModel model, BufferedImage tex, String category) {
        model.resetPose();
        model.solvePose(0.0F, 0.0F);

        // View angles: wings face back (+Z) so showcase from rear-3/4; headwear/pets/companions face front (-Z)
        float yawDeg = "wings".equals(category) ? 158.0F : -28.0F;
        float pitchDeg = "headwear".equals(category) ? 18.0F : 16.0F;
        Matrix4f view = new Matrix4f()
                .rotateX((float) Math.toRadians(pitchDeg))
                .rotateY((float) Math.toRadians(yawDeg));

        List<Tri> tris = new ArrayList<>(model.cubes.size() * 12);
        Matrix4f m = new Matrix4f();
        Vector3f[] vp = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
        Vector3f vn = new Vector3f();

        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;

        for (BedrockModel.Cube cube : model.cubes) {
            if (cube.bone == null) continue;
            m.set(view).mul(cube.bone.total).mul(cube.local);
            for (BedrockModel.Face face : cube.faces) {
                float nx = m.m00() * face.nx + m.m10() * face.ny + m.m20() * face.nz;
                float ny = m.m01() * face.nx + m.m11() * face.ny + m.m21() * face.nz;
                float nz = m.m02() * face.nx + m.m12() * face.ny + m.m22() * face.nz;
                vn.set(nx, ny, nz);
                if (vn.lengthSquared() > 1.0E-8F) vn.normalize();
                float shade = computeShade(vn.x, vn.y, vn.z);

                for (int i = 0; i < 4; i++) {
                    m.transformPosition(face.pos[i * 3], face.pos[i * 3 + 1], face.pos[i * 3 + 2], vp[i]);
                    if (vp[i].x < minX) minX = vp[i].x;
                    if (vp[i].x > maxX) maxX = vp[i].x;
                    if (vp[i].y < minY) minY = vp[i].y;
                    if (vp[i].y > maxY) maxY = vp[i].y;
                }
                tris.add(new Tri(
                        vp[0].x, vp[0].y, vp[0].z, face.uv[0], face.uv[1],
                        vp[1].x, vp[1].y, vp[1].z, face.uv[2], face.uv[3],
                        vp[2].x, vp[2].y, vp[2].z, face.uv[4], face.uv[5],
                        shade));
                tris.add(new Tri(
                        vp[0].x, vp[0].y, vp[0].z, face.uv[0], face.uv[1],
                        vp[2].x, vp[2].y, vp[2].z, face.uv[4], face.uv[5],
                        vp[3].x, vp[3].y, vp[3].z, face.uv[6], face.uv[7],
                        shade));
            }
        }
        return rasterize(tris, tex, minX, maxX, minY, maxY, 192);
    }

    private static BufferedImage renderObj3D(ObjModel obj, BufferedImage tex) {
        Matrix4f view = new Matrix4f()
                .rotateX((float) Math.toRadians(16.0F))
                .rotateY((float) Math.toRadians(-26.0F));

        List<Tri> tris = new ArrayList<>(obj.triangles.size());
        Vector3f[] vp = {new Vector3f(), new Vector3f(), new Vector3f()};
        Vector3f vn = new Vector3f();
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;

        for (ObjModel.Triangle t : obj.triangles) {
            float nx = 0.0F, ny = 0.0F, nz = 0.0F;
            for (int k = 0; k < 3; k++) {
                view.transformPosition(t.pos[k * 3], t.pos[k * 3 + 1], t.pos[k * 3 + 2], vp[k]);
                if (vp[k].x < minX) minX = vp[k].x;
                if (vp[k].x > maxX) maxX = vp[k].x;
                if (vp[k].y < minY) minY = vp[k].y;
                if (vp[k].y > maxY) maxY = vp[k].y;
                nx += t.normal[k * 3];
                ny += t.normal[k * 3 + 1];
                nz += t.normal[k * 3 + 2];
            }
            vn.set(
                    view.m00() * nx + view.m10() * ny + view.m20() * nz,
                    view.m01() * nx + view.m11() * ny + view.m21() * nz,
                    view.m02() * nx + view.m12() * ny + view.m22() * nz
            );
            if (vn.lengthSquared() > 1.0E-8F) vn.normalize();
            float shade = computeShade(vn.x, vn.y, vn.z);
            tris.add(new Tri(
                    vp[0].x, vp[0].y, vp[0].z, t.uv[0], t.uv[1],
                    vp[1].x, vp[1].y, vp[1].z, t.uv[2], t.uv[3],
                    vp[2].x, vp[2].y, vp[2].z, t.uv[4], t.uv[5],
                    shade));
        }
        return rasterize(tris, tex, minX, maxX, minY, maxY, 192);
    }

    private static float computeShade(float nx, float ny, float nz) {
        // Soft studio lighting: key from upper-front-left + gentle ambient so dark faces remain readable
        float dot = Math.abs(nx * 0.32F + ny * 0.62F - nz * 0.72F);
        float topBoost = ny > 0.0F ? ny * 0.14F : 0.0F;
        return Math.min(1.06F, 0.68F + dot * 0.34F + topBoost);
    }

    private static BufferedImage rasterize(List<Tri> tris, BufferedImage tex,
                                           float minX, float maxX, float minY, float maxY, int size) {
        if (tris.isEmpty() || minX >= maxX || minY >= maxY) return null;

        float spanX = Math.max(1.0E-4F, maxX - minX);
        float spanY = Math.max(1.0E-4F, maxY - minY);
        float pad = size * 0.10F;
        float scale = (size - pad * 2.0F) / Math.max(spanX, spanY);
        float cx = (minX + maxX) * 0.5F;
        float cy = (minY + maxY) * 0.5F;
        float half = size * 0.5F;

        int texW = tex.getWidth();
        int texH = tex.getHeight();
        int[] texPixels = tex.getRGB(0, 0, texW, texH, null, 0, texW);

        int[] outPixels = new int[size * size];
        float[] zBuf = new float[size * size];
        Arrays.fill(zBuf, Float.POSITIVE_INFINITY);

        for (Tri t : tris) {
            // Camera sits at -Z looking toward +Z (+Y up), so viewer's right is -X
            float x0 = half - (t.sx[0] - cx) * scale;
            float y0 = half - (t.sy[0] - cy) * scale;
            float x1 = half - (t.sx[1] - cx) * scale;
            float y1 = half - (t.sy[1] - cy) * scale;
            float x2 = half - (t.sx[2] - cx) * scale;
            float y2 = half - (t.sy[2] - cy) * scale;

            float area = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
            if (Math.abs(area) < 0.05F) continue;
            float invArea = 1.0F / area;

            int bx0 = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
            int bx1 = Math.min(size - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
            int by0 = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
            int by1 = Math.min(size - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));

            for (int py = by0; py <= by1; py++) {
                float fy = py + 0.5F;
                for (int px = bx0; px <= bx1; px++) {
                    float fx = px + 0.5F;
                    float w0 = ((x1 - fx) * (y2 - fy) - (y1 - fy) * (x2 - fx)) * invArea;
                    float w1 = ((x2 - fx) * (y0 - fy) - (y2 - fy) * (x0 - fx)) * invArea;
                    float w2 = 1.0F - w0 - w1;
                    if (w0 < -1.0E-4F || w1 < -1.0E-4F || w2 < -1.0E-4F) continue;

                    // Smaller z is closer to camera (camera looks along +Z toward -Z front face)
                    float z = w0 * t.sz[0] + w1 * t.sz[1] + w2 * t.sz[2];
                    int idx = py * size + px;
                    if (z >= zBuf[idx]) continue;

                    float uu = w0 * t.u[0] + w1 * t.u[1] + w2 * t.u[2];
                    float vv = w0 * t.v[0] + w1 * t.v[1] + w2 * t.v[2];
                    int tx = clampIndex((int) Math.floor(uu * texW), texW);
                    int ty = clampIndex((int) Math.floor(vv * texH), texH);
                    int argb = texPixels[ty * texW + tx];
                    int a = (argb >>> 24) & 0xFF;
                    if (a < 24) continue;

                    int r = Math.min(255, Math.round(((argb >>> 16) & 0xFF) * t.shade));
                    int g = Math.min(255, Math.round(((argb >>> 8) & 0xFF) * t.shade));
                    int b = Math.min(255, Math.round((argb & 0xFF) * t.shade));
                    zBuf[idx] = z;
                    outPixels[idx] = (a << 24) | (r << 16) | (g << 8) | b;
                }
            }
        }

        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, size, size, outPixels, 0, size);
        return out;
    }

    private static int clampIndex(int idx, int len) {
        if (len <= 1) return 0;
        if (idx < 0) return 0;
        if (idx >= len) return len - 1;
        return idx;
    }
}
