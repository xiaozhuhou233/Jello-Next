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
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.LightType;
import org.lwjgl.opengl.GL33C;

import java.util.Arrays;

/** Dreamy post filter: dispersion, overexposure and distance haze over a half/quarter-resolution blur chain. */
public final class HazeRenderer {
    private static final long SCAN_INTERVAL = 120L;
    private static final int SCAN_RADIUS = 10, SCAN_UP = 7, SCAN_DOWN = 4, SCAN_NODES = 4500;
    // encode() packs 5 bits each for x and z and 4 bits for y.
    private static final int ENCODE_SPACE = 1 << 14;
    private static final int[][] NEIGHBOR = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private final SceneCopy scene = new SceneCopy(true, GL33C.GL_LINEAR);
    private EffectShader down, up, composite;
    private int half = -1, quarter = -1, halfFbo = -1, quarterFbo = -1, targetFbo = -1;
    private int width, height;
    private boolean failed;
    private long previous;
    private long lastScan;
    private float scan = 1.0F;
    private float env = 1.0F, adapted = 1.0F, flash;
    private boolean[] visited = new boolean[0];
    private int[] queue = new int[0];
    private final BlockPos.Mutable scanPos = new BlockPos.Mutable();

    public void reset() {
        failed = false;
        previous = 0L;
        lastScan = 0L;
        scan = env = adapted = 1.0F;
        flash = 0.0F;
    }

    public void dispose() {
        if (half != -1) {
            GL33C.glDeleteTextures(half);
            half = -1;
        }
        if (quarter != -1) {
            GL33C.glDeleteTextures(quarter);
            quarter = -1;
        }
        if (halfFbo != -1) {
            GL33C.glDeleteFramebuffers(halfFbo);
            halfFbo = -1;
        }
        if (quarterFbo != -1) {
            GL33C.glDeleteFramebuffers(quarterFbo);
            quarterFbo = -1;
        }
        if (targetFbo != -1) {
            GL33C.glDeleteFramebuffers(targetFbo);
            targetFbo = -1;
        }
        scene.dispose();
        width = height = 0;
    }

    public void render(RenderWorldLastEvent event, float intensity, float dispersion, float overexposure,
                       float softness, float exitFlash, boolean adaptive) {
        if (failed || intensity <= 0) return;
        int w = event.width, h = event.height;
        if (w < 2 || h < 2 || event.mainColorTexture <= 0 || event.mainDepthTexture <= 0) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null) return;

        try (GlStateScope ignored = new GlStateScope()) {
            try {
                if (down == null) {
                    down = EffectShader.fullscreen("fog_blur_down");
                    up = EffectShader.fullscreen("fog_blur_up");
                    composite = EffectShader.fullscreen("haze");
                }
                if (!down.valid() || !up.valid() || !composite.valid()) {
                    failed = true;
                    dispose();
                    return;
                }
                ensure(w, h);
                scene.copy(event.mainColorTexture, event.mainDepthTexture, w, h);
                updateEnvironment(event);

                float proj22 = event.projection.m22();
                float proj32 = event.projection.m32();
                float range = Math.max(32.0F, mc.options.getClampedViewDistance() * 16.0F * 0.8F);

                GL33C.glDisable(GL33C.GL_DEPTH_TEST);
                GL33C.glDisable(GL33C.GL_BLEND);
                GL33C.glDisable(GL33C.GL_CULL_FACE);
                GL33C.glDisable(GL33C.GL_COLOR_LOGIC_OP);
                GL33C.glDisable(GL33C.GL_STENCIL_TEST);
                GL33C.glViewport(0, 0, w, h);

                int hw = Math.max(1, w / 2), hh = Math.max(1, h / 2);
                int qw = Math.max(1, hw / 2), qh = Math.max(1, hh / 2);
                pass(down, scene.sceneTexture(), halfFbo, hw, hh, w, h);
                pass(down, half, quarterFbo, qw, qh, hw, hh);
                pass(up, quarter, halfFbo, hw, hh, qw, qh);

                GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, targetFbo);
                GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                        GL33C.GL_TEXTURE_2D, event.mainColorTexture, 0);
                GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
                GL33C.glViewport(0, 0, w, h);

                composite.use();
                composite.uniform1i("SceneSampler", 0);
                composite.uniform1i("BlurSampler", 1);
                composite.uniform1i("DepthSampler", 2);
                composite.uniform4f("uParams", intensity, dispersion, overexposure, softness);
                composite.uniform4f("uAdapt", adaptive ? 1.0F : 0.0F, env, range, flash);
                composite.uniform4f("uExtra", exitFlash, 0.0F, 0.0F, 0.0F);
                composite.uniform1f("uMonet", MonetModule.amount());
                composite.uniform1f("uBoost", MonetModule.boost());
                composite.uniformColor("uHaze", MonetModule.color(Role.HAZE));
                composite.uniformColor("uGlow", MonetModule.color(Role.GLOW));
                composite.uniformColor("uHorizon", MonetModule.color(Role.FAR));
                composite.uniform2f("uProj", proj22, proj32);
                EffectGl.bindTexture(2, scene.depthTexture());
                EffectGl.bindTexture(1, half);
                EffectGl.bindTexture(0, scene.sceneTexture());
                GL33C.glDisable(GL33C.GL_BLEND);
                EffectGl.drawFullscreen();
            } catch (RuntimeException error) {
                failed = true;
                dispose();
                Client.LOGGER.error("HazeFilter disabled after render failure", error);
            }
        }
    }

    /**
     * Flood-fills the reachable air around the eyes (limited box) and weighs each cell by its sky
     * light. An open field reads ~1, a closed room ~0, a half-covered space lands in between.
     * Runs at most every SCAN_INTERVAL ms; the result is smoothed into a continuous value.
     */
    private void updateEnvironment(RenderWorldLastEvent event) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity player = mc.player;
        if (player == null || mc.world == null) return;

        long now = System.nanoTime();
        double dt = previous == 0L ? 1.0 / 60.0 : Math.min(0.25, (now - previous) * 1e-9);
        previous = now;

        long clock = System.currentTimeMillis();
        if (clock - lastScan >= SCAN_INTERVAL) {
            lastScan = clock;
            scan = flood(player);
        }
        float eyeHeight = player.getEyeHeight(player.getPose());
        BlockPos eye = BlockPos.ofFloored(player.getX(), player.getY() + eyeHeight, player.getZ());
        float eyeSky = mc.world.getLightLevel(LightType.SKY, eye) / 15.0F;
        float target = Math.max(0.0F, Math.min(1.0F, scan * 0.75F + eyeSky * 0.25F));

        // Ramp of the environment itself: crossing a doorway never steps 0 to 1 in one frame.
        env += (target - env) * (float) (1.0 - Math.exp(-dt / 0.25));
        env = Math.max(0.0F, Math.min(1.0F, env));
        // Eye adaptation: the eye constricts quickly in bright light but dilates slowly in the dark.
        // The overexposure is the gap between what the eye is adapted to and how bright it is now,
        // so it climbs over ~0.4 s and then decays smoothly as the adaptation catches up.
        float tau = env > adapted ? 1.15F : 2.6F;
        adapted += (env - adapted) * (float) (1.0 - Math.exp(-dt / tau));
        flash = Math.max(0.0F, Math.min(1.0F, (env - adapted) * 1.7F));
    }

    private float flood(ClientPlayerEntity player) {
        float eyeHeight = player.getEyeHeight(player.getPose());
        int ox = MathHelper.floor(player.getX());
        int oy = MathHelper.floor(player.getY() + eyeHeight);
        int oz = MathHelper.floor(player.getZ());
        int w = SCAN_RADIUS * 2 + 1;
        int h = SCAN_UP + SCAN_DOWN + 1;
        if (visited.length < ENCODE_SPACE) {
            visited = new boolean[ENCODE_SPACE];
            queue = new int[ENCODE_SPACE];
        }
        Arrays.fill(visited, 0, ENCODE_SPACE, false);
        int cy = -1;
        for (int dy = 0; dy >= -3; dy--) {
            if (skyAt(ox, oy + dy, oz) >= 0) {
                cy = dy;
                break;
            }
        }
        if (cy < 0) return 0.0F;
        int head = 0, tail = 0, nodes = 0;
        int start = encode(SCAN_RADIUS, cy + SCAN_DOWN, SCAN_RADIUS);
        visited[start] = true;
        queue[tail++] = start;
        double weighted = 0.0, weights = 0.0;
        while (head < tail && nodes++ < SCAN_NODES) {
            int packed = queue[head++];
            int zi = packed & 31, yi = (packed >> 5) & 15, xi = (packed >> 9) & 31;
            int x = ox + xi - SCAN_RADIUS, y = oy + yi - SCAN_DOWN, z = oz + zi - SCAN_RADIUS;
            int sky = skyAt(x, y, z);
            if (sky < 0) continue;
            // Nearer cells carry more weight, so crossing a doorway changes the reading promptly.
            int dist = Math.abs(xi - SCAN_RADIUS) + Math.abs(yi - cy - SCAN_DOWN) + Math.abs(zi - SCAN_RADIUS);
            double weight = 1.0 / (1.0 + dist * 0.3);
            weighted += sky / 15.0 * weight;
            weights += weight;
            for (int d = 0; d < 6; d++) {
                int nx = x + NEIGHBOR[d][0], ny = y + NEIGHBOR[d][1], nz = z + NEIGHBOR[d][2];
                int nxi = nx - ox + SCAN_RADIUS, nyi = ny - oy + SCAN_DOWN, nzi = nz - oz + SCAN_RADIUS;
                if (nxi < 0 || nxi >= w || nyi < 0 || nyi >= h || nzi < 0 || nzi >= w) continue;
                int neighbour = encode(nxi, nyi, nzi);
                if (visited[neighbour]) continue;
                visited[neighbour] = true;
                queue[tail++] = neighbour;
            }
        }
        return weights <= 0.0 ? 0.0F : (float) (weighted / weights);
    }

    /** Sky light at a cell, or -1 when the cell is not passable air. */
    private int skyAt(int x, int y, int z) {
        MinecraftClient mc = MinecraftClient.getInstance();
        scanPos.set(x, y, z);
        BlockState state = mc.world.getBlockState(scanPos);
        if (!state.isAir() && !state.getCollisionShape(mc.world, scanPos).isEmpty()) return -1;
        return mc.world.getLightLevel(LightType.SKY, scanPos);
    }

    private static int encode(int xi, int yi, int zi) {
        return (xi << 9) | (yi << 5) | zi;
    }

    private void ensure(int w, int h) {
        if (width == w && height == h && half != -1) return;
        dispose();
        half = EffectGl.createRgba8(Math.max(1, w / 2), Math.max(1, h / 2), GL33C.GL_LINEAR);
        quarter = EffectGl.createRgba8(Math.max(1, w / 4), Math.max(1, h / 4), GL33C.GL_LINEAR);
        halfFbo = EffectGl.createFramebuffer();
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, halfFbo);
        GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                GL33C.GL_TEXTURE_2D, half, 0);
        GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
        quarterFbo = EffectGl.createFramebuffer();
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, quarterFbo);
        GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                GL33C.GL_TEXTURE_2D, quarter, 0);
        GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
        targetFbo = EffectGl.createFramebuffer();
        width = w;
        height = h;
    }

    private static void pass(EffectShader shader, int sourceTexture, int destFbo,
                             int destWidth, int destHeight, int sourceWidth, int sourceHeight) {
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, destFbo);
        GL33C.glViewport(0, 0, destWidth, destHeight);
        GL33C.glDisable(GL33C.GL_BLEND);
        EffectGl.bindTexture(0, sourceTexture);
        shader.use();
        shader.uniform1i("Sampler0", 0);
        shader.uniform2f("uSourceSize", sourceWidth, sourceHeight);
        EffectGl.drawFullscreen();
    }
}
