package io.github.sst.remake.util.render;

import io.github.sst.remake.gui.screen.aetheris.AetherisPalette;
import io.github.sst.remake.module.impl.render.MonetModule;
import io.github.sst.remake.module.impl.render.effect.LineGlyphsRenderer;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.monet.NgMonetPalette;
import io.github.sst.remake.util.porting.StateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.texture.Texture;

/**
 * OpenGL 3.3 Core TargetESP renderer for Jello Next (NG), ported from MoonLight's glowing wrapping light-bands:
 * - "Ribbon": 3 interwoven counter-rotating helical glowing energy ribbons + soft luminous orbs spiraling around target
 * - "Ghost":  3 intertwined orbital glowing energy trails weaving around the target's torso
 * - "Circle": Smooth vertical-sweeping glowing aura band + luminous rim around target
 * Automatically harmonizes with AetherisPalette & NG Monet album colors and reacts subtly to hurt flashes.
 */
public final class TargetRibbonRenderer implements IMinecraft {
    private static final long START_MS = System.currentTimeMillis();

    private TargetRibbonRenderer() {}

    public static void render(Entity target, String mode, float alphaProgress, int customColorRgb) {
        if (target == null || client.gameRenderer == null || alphaProgress <= 0.01F) return;

        float tickDelta = target.isAlive() ? client.getRenderTickCounter().getTickProgress(false) : 0.0F;
        Vec3d cam = client.gameRenderer.getCamera().getCameraPos();
        double tx = MathHelper.lerp(tickDelta, target.lastX, target.getX()) - cam.x;
        double ty = MathHelper.lerp(tickDelta, target.lastY, target.getY()) - cam.y;
        double tz = MathHelper.lerp(tickDelta, target.lastZ, target.getZ()) - cam.z;

        // Resolve NG theme + Monet dual-tone color pair (with subtle warm flash on hit)
        int primaryRgb = AetherisPalette.primary();
        int secondaryRgb = AetherisPalette.primaryContainer();
        if (MonetModule.isNgMonetActive()) {
            int mp = MonetModule.ngPrimaryAccent();
            int ms = MonetModule.ngSecondaryAccent();
            if (mp != 0) primaryRgb = mp;
            if (ms != 0) secondaryRgb = ms;
        } else if (customColorRgb != 0 && (customColorRgb & 0x00FFFFFF) != 0xCCCCCC && (customColorRgb & 0x00FFFFFF) != 0xFFFFFF) {
            primaryRgb = NgMonetPalette.lerpRgb(primaryRgb, customColorRgb & 0x00FFFFFF, 0.45F);
        }

        if (target instanceof LivingEntity living && living.hurtTime > 0) {
            float hurt = MathHelper.clamp(living.hurtTime / (float) Math.max(1, living.maxHurtTime), 0.0F, 1.0F);
            primaryRgb = NgMonetPalette.lerpRgb(primaryRgb, 0xFFE2EA, hurt * 0.55F);
            secondaryRgb = NgMonetPalette.lerpRgb(secondaryRgb, 0xFF9EB5, hurt * 0.45F);
        }

        switch (mode) {
            case "Ghost" -> renderGhostTrails(target, tx, ty, tz, primaryRgb, secondaryRgb, alphaProgress);
            case "Circle" -> renderSweepingCircle(target, tx, ty, tz, primaryRgb, secondaryRgb, alphaProgress);
            default -> renderWrappingRibbons(target, tx, ty, tz, primaryRgb, secondaryRgb, alphaProgress);
        }
    }

    /**
     * 3 counter-rotating helical glowing light ribbons + luminous energy orbs wrapping snugly around the target.
     */
    private static void renderWrappingRibbons(Entity target, double tx, double ty, double tz,
                                              int colA, int colB, float alpha) {
        double elapsed = (System.currentTimeMillis() - START_MS) / 1500.0;
        float baseTime = (float) (elapsed + Math.sin(elapsed) * 0.1);
        double radius = Math.max(0.56, target.getWidth() * 0.92);
        double centerY = ty + target.getHeight() * 0.55;

        Texture orbTex = LineGlyphsRenderer.ensureGlowTexture();
        float yawRad = (float) Math.toRadians(client.gameRenderer.getCamera().getYaw());
        float pitchRad = (float) Math.toRadians(client.gameRenderer.getCamera().getPitch());
        double rx = -Math.cos(yawRad), ry = 0.0, rz = -Math.sin(yawRad);
        double ux = -Math.sin(yawRad) * Math.sin(pitchRad), uy = Math.cos(pitchRad), uz = Math.cos(yawRad) * Math.sin(pitchRad);

        StateManager.pushMatrix();
        StateManager.enableBlend();
        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        StateManager.disable(GL11.GL_LIGHTING);
        StateManager.disable(GL11.GL_CULL_FACE);
        StateManager.enableDepthTest();
        StateManager.depthMask(false);

        // Pass 1: Continuous tapered glowing energy ribbons along all 3 counter-rotating strands
        StateManager.disableTexture();
        StateManager.begin(GL11.GL_QUADS);
        float time = baseTime;
        float pl = -0.44F;
        boolean reverseFade = false;
        for (int strand = 0; strand < 3; strand++) {
            float startDeg = time * 360.0F;
            int segs = 36;
            float arcDeg = 126.0F;
            Vec3d prevPt = null;
            for (int s = 0; s <= segs; s++) {
                float u = s / (float) segs; // 0 = tail, 1 = bright leading head
                float deg = startDeg + u * arcDeg;
                double rad = Math.toRadians(deg);
                double px = tx + Math.cos(rad) * radius;
                double py = centerY + pl + Math.sin(rad * 1.25) * 0.13;
                double pz = tz + Math.sin(rad) * radius;
                Vec3d curPt = new Vec3d(px, py, pz);

                if (prevPt != null) {
                    Vec3d seg = curPt.subtract(prevPt);
                    Vec3d mid = curPt.add(prevPt).multiply(0.5);
                    Vec3d side = seg.crossProduct(mid);
                    double sl = side.length();
                    if (sl > 1.0E-5) {
                        side = side.multiply(1.0 / sl);
                        float taper = reverseFade ? (1.0F - u) : u;
                        float edgeSoft = (float) Math.sin(u * Math.PI);
                        float weight = MathHelper.clamp(0.18F + taper * 0.82F, 0.0F, 1.0F) * edgeSoft;
                        int rgb = NgMonetPalette.lerpRgb(colA, colB, u);
                        float r = ((rgb >> 16) & 0xFF) / 255.0F;
                        float g = ((rgb >> 8) & 0xFF) / 255.0F;
                        float b = (rgb & 0xFF) / 255.0F;

                        // Wide soft bloom ribbon + crisp bright energy core
                        emitRibbonSeg(prevPt, curPt, side, 0.085F * (0.4F + 0.6F * taper), r, g, b, alpha * weight * 0.34F);
                        emitRibbonSeg(prevPt, curPt, side, 0.026F * (0.4F + 0.6F * taper), r, g, b, alpha * weight * 0.92F);
                    }
                }
                prevPt = curPt;
            }
            time *= -1.025F;
            reverseFade = !reverseFade;
            pl += 0.44F;
        }
        StateManager.end();

        // Pass 2: Soft glowing radial orbs riding along the 3 helical ribbons (signature MoonLight Points look!)
        if (orbTex != null) {
            StateManager.enableTexture();
            org.newdawn.slick.opengl.texture.TextureImpl.unbind();
            StateManager.bindTexture(GL11.GL_TEXTURE_2D, orbTex.getTextureID());
            StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            StateManager.begin(GL11.GL_QUADS);
            time = baseTime;
            pl = -0.44F;
            reverseFade = false;
            for (int strand = 0; strand < 3; strand++) {
                float startDeg = time * 360.0F;
                int orbCount = 26;
                float arcDeg = 112.0F;
                for (int s = 0; s <= orbCount; s++) {
                    float u = s / (float) orbCount;
                    float deg = startDeg + u * arcDeg;
                    double rad = Math.toRadians(deg);
                    double px = tx + Math.cos(rad) * radius;
                    double py = centerY + pl + Math.sin(rad * 1.25) * 0.13;
                    double pz = tz + Math.sin(rad) * radius;

                    float taper = reverseFade ? (1.0F - u) : u;
                    float sz = (0.095F + 0.115F * taper);
                    int rgb = NgMonetPalette.lerpRgb(colA, colB, u);
                    float r = ((rgb >> 16) & 0xFF) / 255.0F;
                    float g = ((rgb >> 8) & 0xFF) / 255.0F;
                    float b = (rgb & 0xFF) / 255.0F;
                    float a = alpha * (0.14F + 0.56F * taper);

                    StateManager.color4f(r, g, b, a);
                    StateManager.texCoord2f(0.0F, 0.0F);
                    StateManager.vertex3d(px - rx * sz - ux * sz, py - ry * sz - uy * sz, pz - rz * sz - uz * sz);
                    StateManager.texCoord2f(0.0F, 1.0F);
                    StateManager.vertex3d(px - rx * sz + ux * sz, py - ry * sz + uy * sz, pz - rz * sz + uz * sz);
                    StateManager.texCoord2f(1.0F, 1.0F);
                    StateManager.vertex3d(px + rx * sz + ux * sz, py + ry * sz + uy * sz, pz + rz * sz + uz * sz);
                    StateManager.texCoord2f(1.0F, 0.0F);
                    StateManager.vertex3d(px + rx * sz - ux * sz, py + ry * sz - uy * sz, pz + rz * sz - uz * sz);
                }
                time *= -1.025F;
                reverseFade = !reverseFade;
                pl += 0.44F;
            }
            StateManager.end();
            org.newdawn.slick.opengl.texture.TextureImpl.unbind();
        }

        restoreGlState();
    }

    /**
     * 3 intertwined 3D tilted orbital light trails (MoonLight Ghost mode ported to OpenGL 3.3 Core).
     */
    private static void renderGhostTrails(Entity target, double tx, double ty, double tz,
                                          int colA, int colB, float alpha) {
        Texture orbTex = LineGlyphsRenderer.ensureGlowTexture();
        if (orbTex == null) return;

        double radius = Math.max(0.62, target.getWidth() * 0.98);
        double cy = ty + target.getHeight() * 0.56;
        long now = System.currentTimeMillis() - START_MS;

        float yawRad = (float) Math.toRadians(client.gameRenderer.getCamera().getYaw());
        float pitchRad = (float) Math.toRadians(client.gameRenderer.getCamera().getPitch());
        double rx = -Math.cos(yawRad), ry = 0.0, rz = -Math.sin(yawRad);
        double ux = -Math.sin(yawRad) * Math.sin(pitchRad), uy = Math.cos(pitchRad), uz = Math.cos(yawRad) * Math.sin(pitchRad);

        StateManager.pushMatrix();
        StateManager.enableBlend();
        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        StateManager.disable(GL11.GL_LIGHTING);
        StateManager.disable(GL11.GL_CULL_FACE);
        StateManager.enableDepthTest();
        StateManager.depthMask(false);
        StateManager.enableTexture();
        org.newdawn.slick.opengl.texture.TextureImpl.unbind();
        StateManager.bindTexture(GL11.GL_TEXTURE_2D, orbTex.getTextureID());
        StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);

        StateManager.begin(GL11.GL_QUADS);
        int length = 22;
        for (int orbit = 0; orbit < 3; orbit++) {
            for (int i = 0; i < length; i++) {
                float u = 1.0F - (i / (float) length);
                double angle = 0.15 * (now - i * 22.0) / 45.0;
                double s = Math.sin(angle) * radius;
                double c = Math.cos(angle) * radius;
                double ox, oy, oz;
                if (orbit == 0) {
                    ox = s; oy = c * 0.72; oz = -c;
                } else if (orbit == 1) {
                    ox = -s; oy = s * 0.72; oz = -c;
                } else {
                    ox = -s; oy = -s * 0.72; oz = c;
                }
                double px = tx + ox, py = cy + oy, pz = tz + oz;
                float sz = 0.11F + 0.12F * u;
                int rgb = NgMonetPalette.lerpRgb(colA, colB, u);
                float r = ((rgb >> 16) & 0xFF) / 255.0F;
                float g = ((rgb >> 8) & 0xFF) / 255.0F;
                float b = (rgb & 0xFF) / 255.0F;
                float a = alpha * (0.14F + 0.70F * u * u);

                StateManager.color4f(r, g, b, a);
                StateManager.texCoord2f(0.0F, 0.0F);
                StateManager.vertex3d(px - rx * sz - ux * sz, py - ry * sz - uy * sz, pz - rz * sz - uz * sz);
                StateManager.texCoord2f(0.0F, 1.0F);
                StateManager.vertex3d(px - rx * sz + ux * sz, py - ry * sz + uy * sz, pz - rz * sz + uz * sz);
                StateManager.texCoord2f(1.0F, 1.0F);
                StateManager.vertex3d(px + rx * sz + ux * sz, py + ry * sz + uy * sz, pz + rz * sz + uz * sz);
                StateManager.texCoord2f(1.0F, 0.0F);
                StateManager.vertex3d(px + rx * sz - ux * sz, py + ry * sz - uy * sz, pz + rz * sz - uz * sz);
            }
        }
        StateManager.end();
        org.newdawn.slick.opengl.texture.TextureImpl.unbind();
        restoreGlState();
    }

    /**
     * Smooth vertical-sweeping glowing aura band around the target (MoonLight Circle mode in GL_QUADS).
     */
    private static void renderSweepingCircle(Entity target, double tx, double ty, double tz,
                                             int colA, int colB, float alpha) {
        double t = (System.currentTimeMillis() - START_MS) / 520.0;
        double h = target.getHeight();
        double yNow = ty + (0.5 + 0.5 * Math.sin(t)) * h;
        double yPrev = ty + (0.5 + 0.5 * Math.sin(t - 0.55)) * h;
        double radius = Math.max(0.58, target.getWidth() * 0.92);

        StateManager.pushMatrix();
        StateManager.enableBlend();
        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        StateManager.disableTexture();
        StateManager.disable(GL11.GL_LIGHTING);
        StateManager.disable(GL11.GL_CULL_FACE);
        StateManager.enableDepthTest();
        StateManager.depthMask(false);

        int segs = 48;
        StateManager.begin(GL11.GL_QUADS);
        for (int i = 0; i < segs; i++) {
            double a0 = (i / (double) segs) * Math.PI * 2.0;
            double a1 = ((i + 1) / (double) segs) * Math.PI * 2.0;
            double x0 = tx + Math.cos(a0) * radius;
            double z0 = tz + Math.sin(a0) * radius;
            double x1 = tx + Math.cos(a1) * radius;
            double z1 = tz + Math.sin(a1) * radius;

            float blend = 0.5F + 0.5F * (float) Math.sin(a0 + t);
            int rgb = NgMonetPalette.lerpRgb(colA, colB, blend);
            float r = ((rgb >> 16) & 0xFF) / 255.0F;
            float g = ((rgb >> 8) & 0xFF) / 255.0F;
            float b = (rgb & 0xFF) / 255.0F;

            // Translucent sweeping curtain quad
            StateManager.color4f(r, g, b, 0.56F * alpha);
            StateManager.vertex3d(x0, yNow, z0);
            StateManager.vertex3d(x1, yNow, z1);
            StateManager.color4f(r, g, b, 0.02F * alpha);
            StateManager.vertex3d(x1, yPrev, z1);
            StateManager.vertex3d(x0, yPrev, z0);

            // Bright crisp top rim quad
            StateManager.color4f(r, g, b, 0.92F * alpha);
            StateManager.vertex3d(x0, yNow + 0.015, z0);
            StateManager.vertex3d(x1, yNow + 0.015, z1);
            StateManager.vertex3d(x1, yNow - 0.015, z1);
            StateManager.vertex3d(x0, yNow - 0.015, z0);
        }
        StateManager.end();
        restoreGlState();
    }

    private static void emitRibbonSeg(Vec3d p0, Vec3d p1, Vec3d side, float halfW,
                                      float r, float g, float b, float alpha) {
        double sx = side.x * halfW, sy = side.y * halfW, sz = side.z * halfW;
        StateManager.color4f(r, g, b, alpha);
        StateManager.vertex3d(p0.x - sx, p0.y - sy, p0.z - sz);
        StateManager.vertex3d(p0.x + sx, p0.y + sy, p0.z + sz);
        StateManager.vertex3d(p1.x + sx, p1.y + sy, p1.z + sz);
        StateManager.vertex3d(p1.x - sx, p1.y - sy, p1.z - sz);
    }

    private static void restoreGlState() {
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        StateManager.depthMask(true);
        StateManager.enable(GL11.GL_CULL_FACE);
        StateManager.defaultBlendFunc();
        StateManager.disableBlend();
        StateManager.enableTexture();
        StateManager.popMatrix();
    }
}
