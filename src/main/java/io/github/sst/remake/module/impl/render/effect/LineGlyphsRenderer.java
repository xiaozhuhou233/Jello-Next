package io.github.sst.remake.module.impl.render.effect;

import io.github.sst.remake.gui.screen.aetheris.AetherisPalette;
import io.github.sst.remake.module.impl.render.MonetModule;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.monet.NgMonetPalette;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.image.ImageUtils;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.texture.Texture;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * OpenGL 3.3 Core port of floating 3D orthogonal geometric polylines & glowing nodes in the sky/air.
 * Each glyph grows step-by-step along crisp 90-degree 3D turns around the player, renders as
 * camera-facing glowing energy ribbons + soft Gaussian radial node orbs (zero legacy GL_LINES > 1px
 * or GL_POINTS), and harmonizes automatically with Jello Next palettes & NG Monet album colors.
 */
public final class LineGlyphsRenderer implements IMinecraft {
    private static final long FADE_MS = 420L;
    private final Random rand = new Random(93882L);
    private final List<GlyphPath> glyphs = new ArrayList<>();
    private final List<Vec3d> scratchPts = new ArrayList<>(16);

    private static Texture glowOrbTex;
    private static boolean glowOrbAttempted;

    private static final class GlyphPath {
        final List<int[]> nodes = new ArrayList<>(14);
        int currentStepTicks;
        int lastStepSet = 1;
        int stepsRemaining;
        int yawDeg;
        int pitchDeg;
        final long spawnNs;
        long fadeOutStartNs = 0L;
        final int colorSeed;

        GlyphPath(int x, int y, int z, int maxSteps, int yawDeg, int pitchDeg, int colorSeed) {
            this.nodes.add(new int[]{x, y, z});
            this.stepsRemaining = maxSteps;
            this.yawDeg = yawDeg;
            this.pitchDeg = pitchDeg;
            this.spawnNs = System.nanoTime();
            this.colorSeed = colorSeed;
        }

        float alpha01(long nowNs) {
            float fadeIn = MathHelper.clamp((nowNs - spawnNs) / (float) (FADE_MS * 1_000_000L), 0.0F, 1.0F);
            fadeIn = fadeIn * fadeIn * (3.0F - 2.0F * fadeIn);
            if (fadeOutStartNs == 0L) return fadeIn;
            float fadeOut = 1.0F - MathHelper.clamp((nowNs - fadeOutStartNs) / (float) (FADE_MS * 1_000_000L), 0.0F, 1.0F);
            fadeOut = fadeOut * fadeOut * (3.0F - 2.0F * fadeOut);
            return fadeIn * fadeOut;
        }

        boolean isExpired(long nowNs) {
            return fadeOutStartNs != 0L && (nowNs - fadeOutStartNs) >= (FADE_MS * 1_000_000L);
        }
    }

    public void clear() {
        glyphs.clear();
    }

    public void tick(int maxCount, boolean slowSpeed) {
        if (client.player == null || client.world == null || client.isPaused()) return;
        long nowNs = System.nanoTime();

        for (GlyphPath g : glyphs) {
            if (g.stepsRemaining <= 0 && g.fadeOutStartNs == 0L) {
                g.fadeOutStartNs = nowNs;
            }
            if (g.currentStepTicks > 0) {
                g.currentStepTicks = Math.max(0, g.currentStepTicks - (slowSpeed ? 1 : 2));
                continue;
            }
            if (g.stepsRemaining <= 0) continue;

            // Orthogonal 90-degree turn (alternating yaw/pitch steps to form geometric circuit glyphs)
            int[] nextDir = nextOrthogonalTurn(g.yawDeg, g.pitchDeg);
            g.yawDeg = nextDir[0];
            g.pitchDeg = nextDir[1];

            int stepLen = 1 + rand.nextInt(3); // 1..3 blocks per segment
            g.lastStepSet = Math.max(1, stepLen);
            g.currentStepTicks = stepLen;

            int[] prev = g.nodes.get(g.nodes.size() - 1);
            g.nodes.add(offsetOrthogonal(prev, g.yawDeg, g.pitchDeg, stepLen));
            g.stepsRemaining--;
        }

        glyphs.removeIf(g -> g.isExpired(nowNs));

        int targetCount = MathHelper.clamp(maxCount, 0, 200);
        int spawnBudget = 6;
        while (glyphs.size() < targetCount && spawnBudget-- > 0) {
            int[] pos = randomSpawnPos();
            int steps = 7 + rand.nextInt(6); // 7..12 orthogonal segments
            int initYaw = rand.nextInt(4) * 90;
            int initPitch = (rand.nextInt(3) - 1) * 90; // -90, 0, 90
            glyphs.add(new GlyphPath(pos[0], pos[1], pos[2], steps, initYaw, initPitch, rand.nextInt(360)));
        }
    }

    public void render(float tickDelta, float opacityMul) {
        if (glyphs.isEmpty() || client.player == null || client.gameRenderer == null || opacityMul <= 0.01F) return;

        Vec3d cam = client.gameRenderer.getCamera().getCameraPos();
        long nowNs = System.nanoTime();
        float timeSec = (nowNs % 3_600_000_000_000L) / 1_000_000_000.0F;
        Texture orbTex = ensureGlowTexture();

        int colA = AetherisPalette.primary();
        int colB = AetherisPalette.primaryContainer();
        if (MonetModule.isNgMonetActive()) {
            int mp = MonetModule.ngPrimaryAccent();
            int ms = MonetModule.ngSecondaryAccent();
            if (mp != 0) colA = mp;
            if (ms != 0) colB = ms;
        }

        StateManager.pushMatrix();
        StateManager.enableBlend();
        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE); // Additive ethereal light glow
        StateManager.disable(GL11.GL_LIGHTING);
        StateManager.disable(GL11.GL_CULL_FACE);
        StateManager.enableDepthTest();
        StateManager.depthMask(false);

        // Pass 1: Glowing 3D camera-facing ribbon segments (core + soft outer bloom halo)
        StateManager.disableTexture();
        StateManager.begin(GL11.GL_QUADS);
        for (GlyphPath g : glyphs) {
            if (g.nodes.size() < 2) continue;
            float alpha = g.alpha01(nowNs) * opacityMul;
            if (alpha <= 0.015F) continue;

            float advance = MathHelper.clamp(
                    1.0F - (g.currentStepTicks - tickDelta) / (float) Math.max(1, g.lastStepSet),
                    0.0F, 1.0F
            );
            buildInterpolatedPoints(g, advance);
            if (scratchPts.size() < 2) continue;

            double dist = scratchPts.get(0).distanceTo(cam);
            float distFade = (float) MathHelper.clamp(1.0 - dist / 34.0, 0.15, 1.0);
            float halfW = (0.009F + 0.012F * distFade);
            float haloW = halfW * 2.5F;

            for (int i = 0; i < scratchPts.size() - 1; i++) {
                Vec3d p0 = scratchPts.get(i).subtract(cam);
                Vec3d p1 = scratchPts.get(i + 1).subtract(cam);
                Vec3d seg = p1.subtract(p0);
                double lenSq = seg.lengthSquared();
                if (lenSq < 1.0E-6) continue;

                // Midpoint to camera (camera is at origin in camera-relative space)
                Vec3d mid = p0.add(p1).multiply(0.5);
                Vec3d side = seg.crossProduct(mid);
                double sideLen = side.length();
                if (sideLen < 1.0E-5) continue;
                side = side.multiply(1.0 / sideLen);

                float phase0 = 0.5F + 0.5F * (float) Math.sin(timeSec * 1.4F + (g.colorSeed + i * 28) * 0.05F);
                float phase1 = 0.5F + 0.5F * (float) Math.sin(timeSec * 1.4F + (g.colorSeed + (i + 1) * 28) * 0.05F);
                int rgb0 = NgMonetPalette.lerpRgb(colA, colB, phase0);
                int rgb1 = NgMonetPalette.lerpRgb(colA, colB, phase1);

                // Soft outer glow sheath + refined luminous geometric core
                emitRibbonQuad(p0, p1, side, haloW, rgb0, rgb1, alpha * distFade * 0.16F);
                emitRibbonQuad(p0, p1, side, halfW, rgb0, rgb1, alpha * distFade * 0.78F);
            }
        }
        StateManager.end();

        // Pass 2: Soft radial glow nodes at each 90-degree geometric corner & growing tip
        if (orbTex != null) {
            StateManager.enableTexture();
            org.newdawn.slick.opengl.texture.TextureImpl.unbind();
            StateManager.bindTexture(GL11.GL_TEXTURE_2D, orbTex.getTextureID());
            StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            float yawRad = (float) Math.toRadians(client.gameRenderer.getCamera().getYaw());
            float pitchRad = (float) Math.toRadians(client.gameRenderer.getCamera().getPitch());
            // Camera right & up basis vectors for crisp world-space billboarding
            double rx = -Math.cos(yawRad);
            double ry = 0.0;
            double rz = -Math.sin(yawRad);
            double ux = -Math.sin(yawRad) * Math.sin(pitchRad);
            double uy = Math.cos(pitchRad);
            double uz = Math.cos(yawRad) * Math.sin(pitchRad);

            StateManager.begin(GL11.GL_QUADS);
            for (GlyphPath g : glyphs) {
                if (g.nodes.size() < 2) continue;
                float alpha = g.alpha01(nowNs) * opacityMul;
                if (alpha <= 0.015F) continue;

                float advance = MathHelper.clamp(
                        1.0F - (g.currentStepTicks - tickDelta) / (float) Math.max(1, g.lastStepSet),
                        0.0F, 1.0F
                );
                buildInterpolatedPoints(g, advance);
                double dist = scratchPts.get(0).distanceTo(cam);
                float distFade = (float) MathHelper.clamp(1.0 - dist / 34.0, 0.15, 1.0);

                for (int i = 0; i < scratchPts.size(); i++) {
                    Vec3d p = scratchPts.get(i).subtract(cam);
                    boolean isHead = (i == scratchPts.size() - 1);
                    float sz = (isHead ? 0.16F : 0.105F) * (0.65F + 0.55F * distFade);
                    float phase = 0.5F + 0.5F * (float) Math.sin(timeSec * 1.4F + (g.colorSeed + i * 28) * 0.05F);
                    int rgb = NgMonetPalette.lerpRgb(colA, colB, phase);
                    float r = ((rgb >> 16) & 0xFF) / 255.0F;
                    float gr = ((rgb >> 8) & 0xFF) / 255.0F;
                    float b = (rgb & 0xFF) / 255.0F;
                    float a = alpha * distFade * (isHead ? 0.92F : 0.62F);

                    StateManager.color4f(r, gr, b, a);
                    StateManager.texCoord2f(0.0F, 0.0F);
                    StateManager.vertex3d(p.x - rx * sz - ux * sz, p.y - ry * sz - uy * sz, p.z - rz * sz - uz * sz);
                    StateManager.texCoord2f(0.0F, 1.0F);
                    StateManager.vertex3d(p.x - rx * sz + ux * sz, p.y - ry * sz + uy * sz, p.z - rz * sz + uz * sz);
                    StateManager.texCoord2f(1.0F, 1.0F);
                    StateManager.vertex3d(p.x + rx * sz + ux * sz, p.y + ry * sz + uy * sz, p.z + rz * sz + uz * sz);
                    StateManager.texCoord2f(1.0F, 0.0F);
                    StateManager.vertex3d(p.x + rx * sz - ux * sz, p.y + ry * sz - uy * sz, p.z + rz * sz - uz * sz);
                }
            }
            StateManager.end();
            org.newdawn.slick.opengl.texture.TextureImpl.unbind();
        }

        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        StateManager.depthMask(true);
        StateManager.enable(GL11.GL_CULL_FACE);
        StateManager.defaultBlendFunc();
        StateManager.disableBlend();
        StateManager.enableTexture();
        StateManager.popMatrix();
    }

    private static void emitRibbonQuad(Vec3d p0, Vec3d p1, Vec3d side, float halfW, int rgb0, int rgb1, float alpha) {
        double sx = side.x * halfW;
        double sy = side.y * halfW;
        double sz = side.z * halfW;

        float r0 = ((rgb0 >> 16) & 0xFF) / 255.0F;
        float g0 = ((rgb0 >> 8) & 0xFF) / 255.0F;
        float b0 = (rgb0 & 0xFF) / 255.0F;
        float r1 = ((rgb1 >> 16) & 0xFF) / 255.0F;
        float g1 = ((rgb1 >> 8) & 0xFF) / 255.0F;
        float b1 = (rgb1 & 0xFF) / 255.0F;

        StateManager.color4f(r0, g0, b0, alpha);
        StateManager.vertex3d(p0.x - sx, p0.y - sy, p0.z - sz);
        StateManager.vertex3d(p0.x + sx, p0.y + sy, p0.z + sz);
        StateManager.color4f(r1, g1, b1, alpha);
        StateManager.vertex3d(p1.x + sx, p1.y + sy, p1.z + sz);
        StateManager.vertex3d(p1.x - sx, p1.y - sy, p1.z - sz);
    }

    private void buildInterpolatedPoints(GlyphPath g, float advance) {
        scratchPts.clear();
        int n = g.nodes.size();
        for (int i = 0; i < n; i++) {
            int[] pt = g.nodes.get(i);
            double x = pt[0];
            double y = pt[1];
            double z = pt[2];
            if (i == n - 1 && n >= 2) {
                int[] prev = g.nodes.get(n - 2);
                x = MathHelper.lerp(advance, prev[0], x);
                y = MathHelper.lerp(advance, prev[1], y);
                z = MathHelper.lerp(advance, prev[2], z);
            }
            scratchPts.add(new Vec3d(x, y, z));
        }
    }

    private int[] nextOrthogonalTurn(int curYaw, int curPitch) {
        // Flip between horizontal turns (pitch=0) and vertical turns (pitch=+-90) so shapes look crisp and architectural
        if (curPitch != 0 || rand.nextInt(3) > 0) {
            int turn = rand.nextBoolean() ? 90 : 270;
            return new int[]{(curYaw + turn) % 360, 0};
        }
        return new int[]{curYaw, rand.nextBoolean() ? 90 : -90};
    }

    private static int[] offsetOrthogonal(int[] base, int yawDeg, int pitchDeg, int len) {
        if (pitchDeg != 0) {
            int dy = (int) Math.round(Math.sin(Math.toRadians(pitchDeg)) * len);
            return new int[]{base[0], base[1] + dy, base[2]};
        }
        double yr = Math.toRadians(yawDeg);
        int dx = (int) Math.round(-Math.sin(yr) * len);
        int dz = (int) Math.round(Math.cos(yr) * len);
        return new int[]{base[0] + dx, base[1], base[2] + dz};
    }

    private int[] randomSpawnPos() {
        Vec3d cam = client.gameRenderer.getCamera().getCameraPos();
        double dist = 6.0 + rand.nextDouble() * 18.0; // 6..24 blocks
        double fov = Math.max(50.0, client.options.getFov().getValue());
        double yawDeg = client.player.getYaw() + (rand.nextDouble() * 2.0 - 1.0) * (fov * 0.78);
        double rad = Math.toRadians(yawDeg);
        int ox = (int) Math.round(-Math.sin(rad) * dist);
        int oy = 1 + rand.nextInt(12); // Floating in the air above horizon
        int oz = (int) Math.round(Math.cos(rad) * dist);
        return new int[]{(int) Math.floor(cam.x) + ox, (int) Math.floor(cam.y) + oy, (int) Math.floor(cam.z) + oz};
    }

    public static Texture ensureGlowTexture() {
        if (glowOrbTex != null || glowOrbAttempted) return glowOrbTex;
        glowOrbAttempted = true;
        try {
            int s = 64;
            BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            float c = (s - 1) * 0.5F;
            for (int y = 0; y < s; y++) {
                for (int x = 0; x < s; x++) {
                    float dx = (x - c) / c;
                    float dy = (y - c) / c;
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    float a = 0.0F;
                    if (d < 1.0F) {
                        float soft = (float) Math.pow(1.0F - d, 2.4F);
                        float core = (float) Math.exp(-d * d * 11.0F);
                        a = MathHelper.clamp(soft * 0.58F + core * 0.85F, 0.0F, 1.0F);
                    }
                    int alpha = Math.round(a * 255.0F);
                    img.setRGB(x, y, (alpha << 24) | 0xFFFFFF);
                }
            }
            RenderUtils.resetGlUnpackState();
            glowOrbTex = ImageUtils.createTexture("jello-soft-glow-orb", img);
        } catch (Throwable ignored) {
        }
        return glowOrbTex;
    }
}
