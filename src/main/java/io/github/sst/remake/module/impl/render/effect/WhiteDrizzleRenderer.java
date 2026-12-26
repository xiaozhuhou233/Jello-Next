package io.github.sst.remake.module.impl.render.effect;

import io.github.sst.remake.module.impl.render.MonetModule;
import io.github.sst.remake.util.monet.AlbumPalette.Role;
import io.github.sst.remake.Client;
import io.github.sst.remake.event.impl.game.render.RenderWorldLastEvent;
import io.github.sst.remake.util.render.effect.EffectGl;
import io.github.sst.remake.util.render.effect.EffectShader;
import io.github.sst.remake.util.render.effect.GlStateScope;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import org.lwjgl.opengl.GL33C;

import java.nio.FloatBuffer;
import java.util.Random;

/**
 * Replaces falling rain with fine white streaks swaying in a light breeze.
 * The geometry mirrors the 1.8.9 weather pass: one strand set per column, clipped at the
 * rain volume's lower edge and wrapped vertically around the camera.
 */
public final class WhiteDrizzleRenderer {
    private static final int RADIUS = 10;
    private static final int HEIGHT = 2 * RADIUS;
    private static final int STRAND_MASK = 4095;
    private static final Strand[] SAMPLES = new Strand[STRAND_MASK + 1];

    static {
        Random random = new Random(8753);
        for (int i = 0; i < SAMPLES.length; i++) SAMPLES[i] = new Strand(random);
    }

    private static final class Strand {
        final double x, z, speed, phase, size, brightness;

        Strand(Random random) {
            x = random.nextDouble();
            z = random.nextDouble();
            speed = 4.7 + 2.9 * random.nextDouble();
            phase = HEIGHT * random.nextDouble();
            size = .13 + .17 * random.nextDouble();
            brightness = .55 + .45 * random.nextDouble();
        }
    }

    private final BlockPos.Mutable column = new BlockPos.Mutable();
    private EffectShader shader;
    private int vao = -1, vbo = -1, targetFbo = -1;
    private int width, height;
    private float[] data = new float[0];
    private FloatBuffer upload;
    private int floats, vertices;
    private boolean failed;

    public void reset() {
        failed = false;
    }

    public void dispose() {
        if (targetFbo != -1) {
            GL33C.glDeleteFramebuffers(targetFbo);
            targetFbo = -1;
        }
        if (vao != -1) {
            GL33C.glDeleteVertexArrays(vao);
            vao = -1;
        }
        if (vbo != -1) {
            GL33C.glDeleteBuffers(vbo);
            vbo = -1;
        }
        width = height = 0;
    }

    public void render(RenderWorldLastEvent event, float densityPct, float opacityPct,
                       float lengthSetting, float breezeSetting) {
        if (failed) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null) return;
        Entity view = mc.getCameraEntity();
        if (view == null) return;
        float strength = mc.world.getRainGradient(event.tickDelta);
        if (strength <= 0) return;

        Vec3d camera = event.cameraPos;
        double viewX = camera.x, viewY = camera.y, viewZ = camera.z;
        double time = (view.age + event.tickDelta) / 20.0;
        double opacity = (opacityPct / 100.0) * strength;
        double length = lengthSetting;
        int count = (int) Math.round(30 * (densityPct / 100.0));
        if (count <= 0) return;

        // The tip follows the breeze. Its instantaneous velocity determines the trail's slope.
        double windX = .16 * breezeSetting * Math.sin(2.1 * time);
        double windZ = .14 * breezeSetting * Math.sin(1.7 * time + 1);
        double velocityX = .16 * breezeSetting * 2.1 * Math.cos(2.1 * time);
        double velocityZ = .14 * breezeSetting * 1.7 * Math.cos(1.7 * time + 1);

        int baseX = MathHelper.floor(viewX);
        int baseY = MathHelper.floor(viewY);
        int baseZ = MathHelper.floor(viewZ);
        floats = 0;
        vertices = 0;

        try (GlStateScope ignored = new GlStateScope()) {
            if (shader == null) shader = EffectShader.load("white_drizzle.vert", "white_drizzle.fsh");
            if (!shader.valid()) {
                failed = true;
                return;
            }
            for (int blockZ = baseZ - RADIUS; blockZ <= baseZ + RADIUS; blockZ++) {
                int chunkZ = blockZ >> 4;
                for (int blockX = baseX - RADIUS; blockX <= baseX + RADIUS; blockX++) {
                    int chunkX = blockX >> 4;
                    double dx = blockX + .5 - viewX;
                    double dz = blockZ + .5 - viewZ;
                    if (dx * dx + dz * dz > (RADIUS + 1) * (RADIUS + 1)) continue;
                    if (!mc.world.getChunkManager().isChunkLoaded(chunkX, chunkZ)) continue;
                    column.set(blockX, baseY, blockZ);
                    Biome biome = mc.world.getBiome(column).value();
                    if (biome.getPrecipitation(column, mc.world.getSeaLevel()) != Biome.Precipitation.RAIN) continue;

                    int surfaceTop = mc.world.getTopY(Heightmap.Type.MOTION_BLOCKING, blockX, blockZ);
                    double bottom = Math.max(baseY - RADIUS, surfaceTop);
                    if (bottom > viewY + RADIUS) continue;
                    int lightY = Math.max(baseY, surfaceTop);
                    float brightness = Math.max(0.2F, mc.world.getBrightness(column.set(blockX, lightY, blockZ)));

                    int seed = blockX * 73428767 ^ blockZ * 912931;
                    for (int i = 0; i < count; i++) {
                        Strand drop = SAMPLES[(seed + i) & STRAND_MASK];
                        double y = drop.phase - drop.speed * time;
                        double size = length * drop.size;
                        y -= HEIGHT * Math.floor((y - viewY) / HEIGHT + .5);
                        if (y + size <= bottom) continue;
                        // Ease out the drift at block edges so a gust cannot push rain under a roof.
                        double driftX = 3 * drop.x * (1 - drop.x);
                        double driftZ = 3 * drop.z * (1 - drop.z);
                        double x = blockX + drop.x + windX * driftX;
                        double z = blockZ + drop.z + windZ * driftZ;
                        double rx = x - viewX;
                        double rz = z - viewZ;
                        double radial = Math.sqrt(rx * rx + rz * rz);
                        if (radial < .7 || radial >= RADIUS) continue;
                        double fade = Math.min(1, (radial - .7) / 1.5) * (1 - radial * radial / (RADIUS * RADIUS));
                        fade *= Math.min(1, (RADIUS - Math.abs(y - viewY)) * .5);
                        float alpha = (float) (opacity * fade * drop.brightness);
                        if (alpha < .01F) continue;
                        double halfWidth = (.009 + .0014 * radial) / radial;
                        double wx = -rz * halfWidth;
                        double wz = rx * halfWidth;
                        double clipped = Math.max(0, bottom - y);
                        double sx = velocityX * driftX / drop.speed;
                        double sz = velocityZ * driftZ / drop.speed;
                        double lowX = x - clipped * sx;
                        double lowZ = z - clipped * sz;
                        double highX = x - size * sx;
                        double highZ = z - size * sz;
                        double v = clipped / size;

                        float lx = (float) (lowX - viewX), lz = (float) (lowZ - viewZ);
                        float hx = (float) (highX - viewX), hz = (float) (highZ - viewZ);
                        float lowY = (float) (y + clipped - viewY);
                        float highY = (float) (y + size - viewY);
                        float wxf = (float) wx, wzf = (float) wz;

                        emit(lx - wxf, lowY, lz - wzf, 0, (float) v, brightness, brightness, brightness, alpha);
                        emit(lx + wxf, lowY, lz + wzf, 1, (float) v, brightness, brightness, brightness, alpha);
                        emit(hx + wxf, highY, hz + wzf, 1, 1, brightness, brightness, brightness, alpha);
                        emit(lx - wxf, lowY, lz - wzf, 0, (float) v, brightness, brightness, brightness, alpha);
                        emit(hx + wxf, highY, hz + wzf, 1, 1, brightness, brightness, brightness, alpha);
                        emit(hx - wxf, highY, hz - wzf, 0, 1, brightness, brightness, brightness, alpha);
                    }
                }
            }
            if (vertices == 0) return;

            if (targetFbo == -1) targetFbo = EffectGl.createFramebuffer();
            GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, targetFbo);
            GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                    GL33C.GL_TEXTURE_2D, event.mainColorTexture, 0);
            GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT,
                    GL33C.GL_TEXTURE_2D, event.mainDepthTexture, 0);
            GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
            GL33C.glViewport(0, 0, event.width, event.height);
            width = event.width;
            height = event.height;

            if (vao == -1) {
                vao = GL33C.glGenVertexArrays();
                vbo = GL33C.glGenBuffers();
                GL33C.glBindVertexArray(vao);
                GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, vbo);
                int stride = 9 * Float.BYTES;
                GL33C.glEnableVertexAttribArray(0);
                GL33C.glVertexAttribPointer(0, 3, GL33C.GL_FLOAT, false, stride, 0L);
                GL33C.glEnableVertexAttribArray(1);
                GL33C.glVertexAttribPointer(1, 2, GL33C.GL_FLOAT, false, stride, 12L);
                GL33C.glEnableVertexAttribArray(2);
                GL33C.glVertexAttribPointer(2, 4, GL33C.GL_FLOAT, false, stride, 20L);
            }
            GL33C.glBindVertexArray(vao);
            GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, vbo);
            if (upload == null || upload.capacity() < floats) {
                upload = org.lwjgl.BufferUtils.createFloatBuffer(Math.max(32768, floats));
            }
            upload.clear();
            upload.put(data, 0, floats);
            upload.flip();
            GL33C.glBufferData(GL33C.GL_ARRAY_BUFFER, upload, GL33C.GL_STREAM_DRAW);

            GL33C.glEnable(GL33C.GL_DEPTH_TEST);
            GL33C.glDepthFunc(GL33C.GL_LEQUAL);
            GL33C.glDepthMask(false);
            GL33C.glEnable(GL33C.GL_BLEND);
            GL33C.glBlendFuncSeparate(GL33C.GL_SRC_ALPHA, GL33C.GL_ONE_MINUS_SRC_ALPHA,
                    GL33C.GL_ONE, GL33C.GL_ONE_MINUS_SRC_ALPHA);
            shader.use();
            shader.uniform1f("uMonet", MonetModule.amount());
            shader.uniform1f("uBoost", MonetModule.boost());
            shader.uniformColor("uDrop", MonetModule.tint(Role.RAIN, 0xffffffff));
            shader.uniformColor("uTrail", MonetModule.tint(Role.DRIZZLE, 0xffffffff));
            shader.uniformMatrix4f("uViewProjection", event.viewProjection);
            GL33C.glDrawArrays(GL33C.GL_TRIANGLES, 0, vertices);
        } catch (RuntimeException error) {
            failed = true;
            dispose();
            Client.LOGGER.error("WhiteDrizzle disabled after render failure", error);
        }
    }

    private void emit(float x, float y, float z, float u, float v,
                      float r, float g, float b, float a) {
        if (floats + 9 > data.length) {
            data = java.util.Arrays.copyOf(data, Math.max(32768, data.length * 2));
        }
        data[floats++] = x;
        data[floats++] = y;
        data[floats++] = z;
        data[floats++] = u;
        data[floats++] = v;
        data[floats++] = r;
        data[floats++] = g;
        data[floats++] = b;
        data[floats++] = a;
        vertices++;
    }
}
