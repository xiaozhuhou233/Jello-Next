package io.github.sst.remake.module.impl.render.effect;

import io.github.sst.remake.module.impl.render.MonetModule;
import io.github.sst.remake.util.monet.AlbumPalette.Role;
import io.github.sst.remake.Client;
import io.github.sst.remake.event.impl.game.render.RenderWorldLastEvent;
import io.github.sst.remake.util.render.effect.EffectGl;
import io.github.sst.remake.util.render.effect.EffectShader;
import io.github.sst.remake.util.render.effect.GlStateScope;
import io.github.sst.remake.util.render.effect.SceneCopy;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.biome.Biome;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL33C;

import java.nio.FloatBuffer;

/** Traces the visible scene at half resolution and composites onto depth-matched wet terrain. */
public final class RainReflectionRenderer {
    private static final int EXPOSURE_SIZE = 112;
    private static final int EXPOSURE_REFRESH_TICKS = 10;

    private final SceneCopy depth = new SceneCopy(true, GL33C.GL_LINEAR);
    private final WaterSurfaceDepth water = new WaterSurfaceDepth();
    private final float[] exposureData = new float[EXPOSURE_SIZE * EXPOSURE_SIZE * 4];
    private final FloatBuffer exposureBuffer = org.lwjgl.BufferUtils.createFloatBuffer(EXPOSURE_SIZE * EXPOSURE_SIZE * 4);
    private final BlockPos.Mutable column = new BlockPos.Mutable();

    private ClientWorld exposureWorld;
    private long exposureTick;
    private int exposureX, exposureZ;
    private boolean exposureDirty, hasWetColumns, cinematicExposure;

    private EffectShader classic, cinematic, composite;
    private int exposureTexture = -1;
    private int reflection = -1, reflectionTarget = -1, targetFbo = -1, width, height;
    private boolean failed;

    public void reset() {
        failed = false;
    }

    public void dispose() {
        disposeTargets();
        if (exposureTexture != -1) {
            GL33C.glDeleteTextures(exposureTexture);
            exposureTexture = -1;
        }
        exposureWorld = null;
    }

    private void disposeTargets() {
        water.dispose();
        depth.dispose();
        if (reflectionTarget != -1) {
            GL33C.glDeleteFramebuffers(reflectionTarget);
            reflectionTarget = -1;
        }
        if (reflection != -1) {
            GL33C.glDeleteTextures(reflection);
            reflection = -1;
        }
        if (targetFbo != -1) {
            GL33C.glDeleteFramebuffers(targetFbo);
            targetFbo = -1;
        }
        width = height = 0;
    }

    public void render(RenderWorldLastEvent event, float rain, RainSurface film) {
        if (failed) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null) return;
        int w = event.width, h = event.height;
        if (w < 2 || h < 2 || event.mainColorTexture <= 0 || event.mainDepthTexture <= 0) return;

        Vec3d eye = event.cameraPos;
        if (film != null) {
            if (cinematic == null) cinematic = EffectShader.fullscreen("rain_cinematic");
            if (!cinematic.valid()) film = null;
        }
        updateExposure(mc.world, eye.x, eye.z, film != null);
        if (!hasWetColumns) return;

        try (GlStateScope ignored = new GlStateScope()) {
            try {
                if (classic == null) classic = EffectShader.fullscreen("rain_reflection");
                if (composite == null) composite = EffectShader.fullscreen("rain_reflection_composite");
                EffectShader trace = film == null ? classic : cinematic;
                if (!trace.valid() || !composite.valid()) throw new IllegalStateException("Rain Reflections shader unavailable");

                ensureTargets(w, h);
                depth.copy(event.mainColorTexture, event.mainDepthTexture, w, h);
                if (film != null) water.draw(depth.depthTexture(), event);

                GL33C.glDisable(GL33C.GL_SCISSOR_TEST);
                GL33C.glDisable(GL33C.GL_STENCIL_TEST);
                GL33C.glDisable(GL33C.GL_COLOR_LOGIC_OP);
                GL33C.glColorMask(true, true, true, true);
                GL33C.glBlendEquation(GL33C.GL_FUNC_ADD);

                if (exposureDirty) {
                    EffectGl.bindTexture(0, exposureTexture);
                    exposureBuffer.clear();
                    exposureBuffer.put(exposureData);
                    exposureBuffer.flip();
                    GL33C.glTexSubImage2D(GL33C.GL_TEXTURE_2D, 0, 0, 0, EXPOSURE_SIZE, EXPOSURE_SIZE,
                            GL33C.GL_RGBA, GL33C.GL_FLOAT, exposureBuffer);
                    exposureDirty = false;
                }

                Matrix4f proj = event.projection;
                Matrix4f camera = event.cameraMatrix;
                float eyeY = (float) eye.y;
                int halfW = Math.max(1, (w + 1) / 2), halfH = Math.max(1, (h + 1) / 2);

                // Trace pass into the half-resolution reflection target.
                GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, reflectionTarget);
                GL33C.glViewport(0, 0, halfW, halfH);
                GL33C.glDisable(GL33C.GL_BLEND);
                GL33C.glDisable(GL33C.GL_DEPTH_TEST);
                EffectGl.bindTexture(0, depth.depthTexture());
                EffectGl.bindTexture(1, depth.sceneTexture());
                EffectGl.bindTexture(2, exposureTexture);
                trace.use();
                trace.uniform1i("DepthSampler", 0);
                trace.uniform1i("SceneSampler", 1);
                trace.uniform1i("ExposureSampler", 2);
                trace.uniform2f("uPixel", 1.0F / w, 1.0F / h);
                trace.uniform2f("uDepthProjection", proj.m22(), proj.m32());
                trace.uniform4f("uFrustum", proj.m00(), proj.m11(), proj.m20(), proj.m21());
                trace.uniform3f("uWorldX", camera.m00(), camera.m10(), camera.m20());
                trace.uniform3f("uWorldY", camera.m01(), camera.m11(), camera.m21());
                trace.uniform3f("uWorldZ", camera.m02(), camera.m12(), camera.m22());
                trace.uniform4f("uExposure", (float) (eye.x - exposureX), eyeY, (float) (eye.z - exposureZ), EXPOSURE_SIZE);
                trace.uniform2f("uNoiseOrigin", wrap(eye.x), wrap(eye.z));
                int sky = skyColor(mc, event.tickDelta);
                trace.uniform3f("uSky", (sky >> 16 & 255) / 255.0F, (sky >> 8 & 255) / 255.0F, (sky & 255) / 255.0F);
                trace.uniform2f("uRain", rain, ((mc.world.getTimeOfDay() % 1200) + event.tickDelta) / 1200.0F);
                if (film != null) film.upload(trace, eye.x, eye.y, eye.z, event.tickDelta);
                EffectGl.drawFullscreen();

                // Composite onto the main colour attachment.
                GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, targetFbo);
                GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                        GL33C.GL_TEXTURE_2D, event.mainColorTexture, 0);
                GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
                GL33C.glViewport(0, 0, w, h);
                EffectGl.bindTexture(0, depth.depthTexture());
                EffectGl.bindTexture(1, reflection);
                composite.use();
                composite.uniform1i("DepthSampler", 0);
                composite.uniform1i("ReflectionSampler", 1);
                composite.uniform1f("uMonet", MonetModule.amount());
                composite.uniform1f("uBoost", MonetModule.boost());
                composite.uniformColor("uWet", MonetModule.color(Role.REFLECTION));
                composite.uniformColor("uGlint", MonetModule.color(Role.DRIZZLE));
                composite.uniform1i("uCinematic", film == null ? 0 : 1);
                composite.uniform2f("uDepthProjection", proj.m22(), proj.m32());
                composite.uniform2f("uPixel", 1.0F / w, 1.0F / h);
                composite.uniform2f("uReflectionSize", halfW, halfH);
                GL33C.glEnable(GL33C.GL_BLEND);
                GL33C.glBlendFuncSeparate(GL33C.GL_ONE, GL33C.GL_ONE_MINUS_SRC_ALPHA, GL33C.GL_ZERO, GL33C.GL_ONE);
                EffectGl.drawFullscreen();
            } catch (RuntimeException error) {
                failed = true;
                dispose();
                Client.LOGGER.error("RainReflections disabled after render failure", error);
            }
        }
    }

    private static int skyColor(MinecraftClient mc, float tickDelta) {
        try {
            Integer color = mc.gameRenderer.getCamera().getEnvironmentAttributeInterpolator()
                    .get(EnvironmentAttributes.SKY_COLOR_VISUAL, tickDelta);
            return color != null ? color : 0x8080C0;
        } catch (RuntimeException ignored) {
            return 0x8080C0;
        }
    }

    private void updateExposure(ClientWorld world, double eyeX, double eyeZ, boolean film) {
        int minX = (MathHelper.floor(eyeX) & ~15) - 48;
        int minZ = (MathHelper.floor(eyeZ) & ~15) - 48;
        long tick = world.getTimeOfDay();
        if (film == cinematicExposure && world == exposureWorld && minX == exposureX && minZ == exposureZ
                && tick >= exposureTick && tick - exposureTick < EXPOSURE_REFRESH_TICKS) return;
        exposureWorld = world;
        cinematicExposure = film;
        exposureTick = tick;
        exposureX = minX;
        exposureZ = minZ;
        hasWetColumns = false;
        exposureDirty = true;
        java.util.Arrays.fill(exposureData, 0.0F);
        for (int cz = 0; cz < EXPOSURE_SIZE; cz += 16) {
            for (int cx = 0; cx < EXPOSURE_SIZE; cx += 16) {
                int chunkX = (minX + cx) >> 4, chunkZ = (minZ + cz) >> 4;
                if (!world.getChunkManager().isChunkLoaded(chunkX, chunkZ)) continue;
                for (int z = cz; z < cz + 16; z++) {
                    for (int x = cx; x < cx + 16; x++) {
                        int offset = (z * EXPOSURE_SIZE + x) * 4;
                        if (fillColumn(world, minX + x, minZ + z, film, offset)) {
                            hasWetColumns = true;
                        }
                    }
                }
            }
        }
        if (film) water.update(exposureData, EXPOSURE_SIZE, minX, minZ);
    }

    /** Stores block top Y in R and kind flag in G: 1.0 rain-exposed ground, 0.5 exposed water. */
    private boolean fillColumn(ClientWorld world, int x, int z, boolean cinematic, int offset) {
        int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);
        if (top <= world.getBottomY() || top > world.getBottomY() + world.getHeight()) return false;
        int blockY = top - 1;
        column.set(x, blockY, z);
        BlockState state = world.getBlockState(column);
        Biome biome = world.getBiome(column).value();
        if (biome.getPrecipitation(column, world.getSeaLevel()) != Biome.Precipitation.RAIN) return false;
        float flag;
        if (cinematic && state.isOf(Blocks.WATER) && state.getFluidState().isStill()) {
            flag = 0.5F;
        } else if (state.isAir() || !state.getFluidState().isEmpty() || state.isLiquid()
                || state.getBlock() instanceof LeavesBlock || !state.isSolid()) {
            return false;
        } else {
            flag = 1.0F;
        }
        exposureData[offset] = blockY;
        exposureData[offset + 1] = flag;
        return true;
    }

    private void ensureTargets(int w, int h) {
        if (width == w && height == h && reflectionTarget != -1) return;
        if (reflectionTarget != -1) {
            GL33C.glDeleteFramebuffers(reflectionTarget);
            reflectionTarget = -1;
        }
        if (reflection != -1) {
            GL33C.glDeleteTextures(reflection);
            reflection = -1;
        }
        if (targetFbo != -1) {
            GL33C.glDeleteFramebuffers(targetFbo);
            targetFbo = -1;
        }
        depth.dispose();
        if (exposureTexture == -1) {
            exposureTexture = EffectGl.createTexture(EXPOSURE_SIZE, EXPOSURE_SIZE,
                    GL33C.GL_RGBA16F, GL33C.GL_RGBA, GL33C.GL_FLOAT, GL33C.GL_NEAREST);
        }
        reflection = EffectGl.createRgba8(Math.max(1, (w + 1) / 2), Math.max(1, (h + 1) / 2), GL33C.GL_NEAREST);
        reflectionTarget = EffectGl.createFramebuffer();
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, reflectionTarget);
        GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                GL33C.GL_TEXTURE_2D, reflection, 0);
        GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
        targetFbo = EffectGl.createFramebuffer();
        width = w;
        height = h;
    }

    private static float wrap(double position) {
        return (float) (position - Math.floor(position / 1024.0) * 1024.0);
    }
}
