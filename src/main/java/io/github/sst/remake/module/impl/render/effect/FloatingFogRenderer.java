package io.github.sst.remake.module.impl.render.effect;

import io.github.sst.remake.module.impl.render.MonetModule;
import io.github.sst.remake.util.monet.AlbumPalette.Role;
import io.github.sst.remake.Client;
import io.github.sst.remake.event.impl.game.render.RenderWorldLastEvent;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.render.effect.EffectGl;
import io.github.sst.remake.util.render.effect.EffectShader;
import io.github.sst.remake.util.render.effect.GlStateScope;
import io.github.sst.remake.util.render.effect.SceneCopy;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL33C;

import java.nio.FloatBuffer;

/** Depth-clipped volumetric mist and independently depth-tested world motes. */
public final class FloatingFogRenderer {
    private static final float CELL_XZ = 8.0f;
    private static final float CELL_Y = 4.5f;
    private static final int NOISE_PERIOD = 128;
    private static final double PARTICLE_CELL = 4.0;

    private final SceneCopy depth = new SceneCopy(false, GL33C.GL_NEAREST);
    private EffectShader volume, composite, mote;
    private int fogTexture = -1, fogTarget = -1, targetFbo = -1;
    private int moteVao = -1, moteVbo = -1;
    private float[] moteData = new float[0];
    private FloatBuffer moteUpload;
    private int moteFloats, moteVertices;
    private int width, height;
    private boolean failed;
    private ClientWorld world;
    private long previousFrame;
    private double drift;

    public void reset() {
        failed = false;
        previousFrame = 0;
    }

    public void dispose() {
        disposeTargets();
        depth.dispose();
        if (moteVao != -1) {
            GL33C.glDeleteVertexArrays(moteVao);
            moteVao = -1;
        }
        if (moteVbo != -1) {
            GL33C.glDeleteBuffers(moteVbo);
            moteVbo = -1;
        }
        width = height = 0;
        world = null;
        previousFrame = 0;
        drift = 0;
    }

    private void disposeTargets() {
        if (fogTarget != -1) {
            GL33C.glDeleteFramebuffers(fogTarget);
            fogTarget = -1;
        }
        if (fogTexture != -1) {
            GL33C.glDeleteTextures(fogTexture);
            fogTexture = -1;
        }
        if (targetFbo != -1) {
            GL33C.glDeleteFramebuffers(targetFbo);
            targetFbo = -1;
        }
    }

    public void render(RenderWorldLastEvent event, float density, float range, float speed, int color, boolean particles) {
        if (failed || (density <= 0 && !particles)) return;
        int w = event.width, h = event.height;
        if (w < 2 || h < 2 || event.mainColorTexture <= 0 || event.mainDepthTexture <= 0) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null) return;

        if (world != mc.world) {
            world = mc.world;
            previousFrame = 0;
            drift = 0;
        }
        long now = System.nanoTime();
        if (previousFrame != 0) drift += Math.min(.1, (now - previousFrame) * 1e-9) * speed;
        previousFrame = now;

        Vec3d player = mc.player.getLerpedPos(event.tickDelta);
        try (GlStateScope ignored = new GlStateScope()) {
            try {
                if (volume == null) {
                    volume = EffectShader.fullscreen("floating_fog");
                    composite = EffectShader.fullscreen("floating_fog_composite");
                }
                if (!volume.valid() || !composite.valid()) {
                    failed = true;
                    dispose();
                    return;
                }
                ensureTargets(w, h);
                depth.copy(event.mainColorTexture, event.mainDepthTexture, w, h);
                GL33C.glDisable(GL33C.GL_COLOR_LOGIC_OP);
                GL33C.glDisable(GL33C.GL_SCISSOR_TEST);
                GL33C.glDisable(GL33C.GL_STENCIL_TEST);
                GL33C.glColorMask(true, true, true, true);
                GL33C.glBlendEquation(GL33C.GL_FUNC_ADD);

                boolean drawFog = density > 0;
                if (drawFog) drawVolume(event, w, h, player, density, range, color);
                if (particles) {
                    if (!drawFog) bindTarget(event, w, h);
                    drawMotes(event, player, range, color);
                }
            } catch (RuntimeException error) {
                failed = true;
                dispose();
                Client.LOGGER.error("FloatingFog disabled after render failure", error);
            }
        }
    }

    private void drawVolume(RenderWorldLastEvent event, int w, int h, Vec3d player,
                            float density, float range, int color) {
        int fw = Math.max(1, (w + 1) / 2), fh = Math.max(1, (h + 1) / 2);
        Vec3d origin = event.cameraPos;

        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, fogTarget);
        GL33C.glViewport(0, 0, fw, fh);
        GL33C.glDisable(GL33C.GL_BLEND);
        GL33C.glDisable(GL33C.GL_DEPTH_TEST);
        volume.use();
        volume.uniform1i("DepthSampler", 0);
        Matrix4f inv = event.inverseViewProjection;
        volume.uniform4f("uInverse0", inv.m00(), inv.m01(), inv.m02(), inv.m03());
        volume.uniform4f("uInverse1", inv.m10(), inv.m11(), inv.m12(), inv.m13());
        volume.uniform4f("uInverse2", inv.m20(), inv.m21(), inv.m22(), inv.m23());
        volume.uniform4f("uInverse3", inv.m30(), inv.m31(), inv.m32(), inv.m33());
        Matrix4f camera = event.cameraMatrix;
        volume.uniform3f("uEye", camera.m30(), camera.m31(), camera.m32());
        volume.uniform3f("uPlayer",
                (float) (player.x - origin.x),
                (float) (player.y + 1.0 - origin.y),
                (float) (player.z - origin.z));
        volume.uniform3f("uNoiseOrigin",
                noiseOrigin(origin.x - drift * .78, CELL_XZ),
                noiseOrigin(origin.y - drift * .16, CELL_Y),
                noiseOrigin(origin.z + drift * .36, CELL_XZ));
        volume.uniformColor("uColor", MonetModule.tint(Role.MIST, color));
        volume.uniform1f("uMonet", MonetModule.amount());
        volume.uniformColor("uShadow", MonetModule.color(Role.SHADOW));
        volume.uniformColor("uRim", MonetModule.color(Role.RIM));
        volume.uniform2f("uFog", density, range);
        EffectGl.bindTexture(0, depth.depthTexture());
        EffectGl.drawFullscreen();

        bindTarget(event, w, h);
        EffectGl.bindTexture(0, depth.depthTexture());
        EffectGl.bindTexture(1, fogTexture);
        composite.use();
        composite.uniform1i("DepthSampler", 0);
        composite.uniform1i("FogSampler", 1);
        composite.uniform2f("uFogSize", fw, fh);
        composite.uniform2f("uProjection", event.projection.m22(), event.projection.m32());
        GL33C.glEnable(GL33C.GL_BLEND);
        GL33C.glBlendFuncSeparate(GL33C.GL_ONE, GL33C.GL_ONE_MINUS_SRC_ALPHA, GL33C.GL_ZERO, GL33C.GL_ONE);
        EffectGl.drawFullscreen();
    }

    private static float noiseOrigin(double position, float cellSize) {
        double cell = position / cellSize;
        return (float) (cell - NOISE_PERIOD * Math.floor(cell / NOISE_PERIOD));
    }

    private void bindTarget(RenderWorldLastEvent event, int w, int h) {
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, targetFbo);
        GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                GL33C.GL_TEXTURE_2D, event.mainColorTexture, 0);
        GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT,
                GL33C.GL_TEXTURE_2D, event.mainDepthTexture, 0);
        GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
        GL33C.glViewport(0, 0, w, h);
    }

    private void drawMotes(RenderWorldLastEvent event, Vec3d player, float range, int color) {
        if (mote == null) mote = EffectShader.load("floating_fog_mote.vert", "floating_fog_mote.fsh");
        if (!mote.valid()) throw new IllegalStateException("Floating Fog particle shader unavailable");

        Matrix4f view = event.view;
        Matrix4f projection = event.projection;
        Matrix4f camera = event.cameraMatrix;
        Vec3d origin = event.cameraPos;

        double span = Math.min(range * .66, 36);
        double windX = drift * 1.08, windY = drift * .24, windZ = -drift * .5;
        double eyeX = origin.x + camera.m30();
        double eyeY = origin.y + camera.m31();
        double eyeZ = origin.z + camera.m32();
        int minX = cell(eyeX - windX - span), maxX = cell(eyeX - windX + span);
        int minY = cell(player.y - windY - 13), maxY = cell(player.y - windY + 16);
        int minZ = cell(eyeZ - windZ - span), maxZ = cell(eyeZ - windZ + span);

        float vx0 = view.m00(), vx1 = view.m01(), vx2 = view.m02();
        float vx4 = view.m10(), vx5 = view.m11(), vx6 = view.m12();
        float vx8 = view.m20(), vx9 = view.m21(), vx10 = view.m22();
        float p00 = projection.m00(), p11 = projection.m11();

        double c00 = camera.m00(), c10 = camera.m10();
        double c01 = camera.m01(), c11 = camera.m11();
        double c02 = camera.m02(), c12 = camera.m12();

        moteFloats = 0;
        moteVertices = 0;
        for (int cy = minY; cy <= maxY; cy++) {
            for (int cz = minZ; cz <= maxZ; cz++) {
                for (int cx = minX; cx <= maxX; cx++) {
                    long hash = seed(cx, cy, cz);
                    double phase = fraction(hash, 30) * (2 * Math.PI) + drift * .56;
                    double px = (cx + fraction(hash, 0)) * PARTICLE_CELL + windX + .55 * Math.sin(phase);
                    double py = (cy + fraction(hash, 10)) * PARTICLE_CELL + windY + .35 * Math.cos(phase);
                    double pz = (cz + fraction(hash, 20)) * PARTICLE_CELL + windZ + .55 * Math.cos(phase);
                    double dx = px - eyeX, dy = py - eyeY, dz = pz - eyeZ;
                    double forward = -(vx2 * dx + vx6 * dy + vx10 * dz);
                    double distance2 = dx * dx + dy * dy + dz * dz;
                    if (forward < .55 || distance2 >= span * span) continue;
                    double side = vx0 * dx + vx4 * dy + vx8 * dz;
                    double up = vx1 * dx + vx5 * dy + vx9 * dz;
                    if (Math.abs(side * p00) > forward + .24
                            || Math.abs(up * p11) > forward + .24) continue;
                    double distance = Math.sqrt(distance2);
                    double fade = smooth((distance - .75) / 2.5) * smooth((span - distance) / 10)
                            * smooth((14 - Math.abs(py - player.y - 1)) / 7);
                    float strength = (float) fraction(hash, 40);
                    float alpha = (float) (fade * (.36 + .55 * strength));
                    if (alpha < .01f) continue;
                    double size = .034 + .104 * strength * strength;
                    double tilt = phase * .38;
                    double a = Math.cos(tilt), b = Math.sin(tilt);
                    double rx = size * (c00 * a + c10 * b);
                    double ry = size * (c01 * a + c11 * b);
                    double rz = size * (c02 * a + c12 * b);
                    double ux = size * .60 * (c10 * a - c00 * b);
                    double uy = size * .60 * (c11 * a - c01 * b);
                    double uz = size * .60 * (c12 * a - c02 * b);
                    double x = px - origin.x, y = py - origin.y, z = pz - origin.z;

                    // Two triangles for the camera-facing quad.
                    emitMoteVertex(x - rx - ux, y - ry - uy, z - rz - uz, 0, 0, alpha);
                    emitMoteVertex(x + rx - ux, y + ry - uy, z + rz - uz, 1, 0, alpha);
                    emitMoteVertex(x + rx + ux, y + ry + uy, z + rz + uz, 1, 1, alpha);
                    emitMoteVertex(x - rx - ux, y - ry - uy, z - rz - uz, 0, 0, alpha);
                    emitMoteVertex(x + rx + ux, y + ry + uy, z + rz + uz, 1, 1, alpha);
                    emitMoteVertex(x - rx + ux, y - ry + uy, z - rz + uz, 0, 1, alpha);
                }
            }
        }
        if (moteVertices == 0) return;

        if (moteVao == -1) {
            moteVao = GL33C.glGenVertexArrays();
            moteVbo = GL33C.glGenBuffers();
            GL33C.glBindVertexArray(moteVao);
            GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, moteVbo);
            int stride = 6 * Float.BYTES;
            GL33C.glEnableVertexAttribArray(0);
            GL33C.glVertexAttribPointer(0, 3, GL33C.GL_FLOAT, false, stride, 0L);
            GL33C.glEnableVertexAttribArray(1);
            GL33C.glVertexAttribPointer(1, 2, GL33C.GL_FLOAT, false, stride, 12L);
            GL33C.glEnableVertexAttribArray(2);
            GL33C.glVertexAttribPointer(2, 1, GL33C.GL_FLOAT, false, stride, 20L);
        }
        GL33C.glBindVertexArray(moteVao);
        GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, moteVbo);
        if (moteUpload == null || moteUpload.capacity() < moteFloats) {
            moteUpload = org.lwjgl.BufferUtils.createFloatBuffer(Math.max(4096, moteFloats));
        }
        moteUpload.clear();
        moteUpload.put(moteData, 0, moteFloats);
        moteUpload.flip();
        GL33C.glBufferData(GL33C.GL_ARRAY_BUFFER, moteUpload, GL33C.GL_STREAM_DRAW);

        GL33C.glEnable(GL33C.GL_DEPTH_TEST);
        GL33C.glDepthFunc(GL33C.GL_LEQUAL);
        GL33C.glDepthMask(false);
        GL33C.glEnable(GL33C.GL_BLEND);
        GL33C.glBlendFuncSeparate(GL33C.GL_SRC_ALPHA, GL33C.GL_ONE_MINUS_SRC_ALPHA, GL33C.GL_ZERO, GL33C.GL_ONE);
        mote.use();
        mote.uniformMatrix4f("uViewProjection", event.viewProjection);
        mote.uniformColor("uColor", color);
        mote.uniform1f("uMonet", MonetModule.amount());
        mote.uniformColor("uMote", MonetModule.color(Role.MOTE));
        GL33C.glDrawArrays(GL33C.GL_TRIANGLES, 0, moteVertices);
    }

    private void emitMoteVertex(double x, double y, double z, float u, float v, float alpha) {
        if (moteFloats + 6 > moteData.length) {
            moteData = java.util.Arrays.copyOf(moteData, Math.max(4096, moteData.length * 2));
        }
        moteData[moteFloats++] = (float) x;
        moteData[moteFloats++] = (float) y;
        moteData[moteFloats++] = (float) z;
        moteData[moteFloats++] = u;
        moteData[moteFloats++] = v;
        moteData[moteFloats++] = alpha;
        moteVertices++;
    }

    private static int cell(double value) {
        return MathHelper.floor(value / PARTICLE_CELL);
    }

    private static long seed(int x, int y, int z) {
        long hash = x * 0x9e3779b97f4a7c15L ^ y * 0x632be59bd9b4e019L ^ z * 0x94d049bb133111ebL;
        hash = (hash ^ (hash >>> 30)) * 0xbf58476d1ce4e5b9L;
        hash = (hash ^ (hash >>> 27)) * 0x94d049bb133111ebL;
        return hash ^ (hash >>> 31);
    }

    private static double fraction(long hash, int shift) {
        return ((hash >>> shift) & 1023) / 1024.0;
    }

    private static double smooth(double x) {
        double t = MathHelper.clamp(x, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private void ensureTargets(int w, int h) {
        if (width == w && height == h && fogTarget != -1) return;
        disposeTargets();
        depth.dispose();
        int fw = Math.max(1, (w + 1) / 2), fh = Math.max(1, (h + 1) / 2);
        fogTexture = EffectGl.createRgba8(fw, fh, GL33C.GL_NEAREST);
        fogTarget = EffectGl.createFramebuffer();
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, fogTarget);
        GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                GL33C.GL_TEXTURE_2D, fogTexture, 0);
        GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
        targetFbo = EffectGl.createFramebuffer();
        width = w;
        height = h;
    }
}
