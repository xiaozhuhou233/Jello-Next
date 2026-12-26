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
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL33C;

/** Depth-reconstructed, player-centred radial fog over a half/quarter-resolution Kawase blur. */
public final class FogBlurRenderer {
    private final SceneCopy depth = new SceneCopy(true, GL33C.GL_LINEAR);
    private EffectShader down, up, composite;
    private int half = -1, quarter = -1, halfFbo = -1, quarterFbo = -1, targetFbo = -1;
    private int width, height;
    private boolean failed;

    public void reset() {
        failed = false;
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
        depth.dispose();
        width = height = 0;
    }

    public void render(RenderWorldLastEvent event, float distance, float fade, boolean clientColor, int color, float tint) {
        if (failed) return;
        int w = event.width, h = event.height;
        if (w < 2 || h < 2 || event.mainColorTexture <= 0 || event.mainDepthTexture <= 0) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;

        try (GlStateScope ignored = new GlStateScope()) {
            try {
                if (down == null) {
                    down = EffectShader.fullscreen("fog_blur_down");
                    up = EffectShader.fullscreen("fog_blur_up");
                    composite = EffectShader.fullscreen("fog_blur_composite");
                }
                if (!down.valid() || !up.valid() || !composite.valid()) {
                    failed = true;
                    dispose();
                    return;
                }
                ensure(w, h);
                depth.copy(event.mainColorTexture, event.mainDepthTexture, w, h);

                GL33C.glDisable(GL33C.GL_DEPTH_TEST);
                GL33C.glDisable(GL33C.GL_BLEND);
                GL33C.glDisable(GL33C.GL_CULL_FACE);
                GL33C.glDisable(GL33C.GL_COLOR_LOGIC_OP);
                GL33C.glDisable(GL33C.GL_STENCIL_TEST);
                GL33C.glViewport(0, 0, w, h);

                int hw = Math.max(1, w / 2), hh = Math.max(1, h / 2);
                int qw = Math.max(1, hw / 2), qh = Math.max(1, hh / 2);
                pass(down, depth.sceneTexture(), halfFbo, hw, hh, w, h);
                pass(down, half, quarterFbo, qw, qh, hw, hh);
                pass(up, quarter, halfFbo, hw, hh, qw, qh);

                GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, targetFbo);
                GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                        GL33C.GL_TEXTURE_2D, event.mainColorTexture, 0);
                GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
                GL33C.glViewport(0, 0, w, h);

                composite.use();
                composite.uniform1i("BlurSampler", 1);
                composite.uniform1i("DepthSampler", 2);
                Matrix4f inverse = event.inverseViewProjection;
                composite.uniform4f("uInverse0", inverse.m00(), inverse.m01(), inverse.m02(), inverse.m03());
                composite.uniform4f("uInverse1", inverse.m10(), inverse.m11(), inverse.m12(), inverse.m13());
                composite.uniform4f("uInverse2", inverse.m20(), inverse.m21(), inverse.m22(), inverse.m23());
                composite.uniform4f("uInverse3", inverse.m30(), inverse.m31(), inverse.m32(), inverse.m33());
                Vec3d player = mc.player.getLerpedPos(event.tickDelta);
                composite.uniform2f("uPlayer",
                        (float) (player.x - event.cameraPos.x),
                        (float) (player.z - event.cameraPos.z));
                composite.uniform4f("uFog", distance, fade, tint, clientColor ? 1.0F : 0.0F);
                int lighter = ColorHelper.adjustColorTowardsWhite(color, 0.28F);
                composite.uniformColor("uColor1", MonetModule.tint(Role.FAR, color));
                composite.uniformColor("uColor2", MonetModule.tint(Role.SKY, color));
                composite.uniformColor("uColor3", MonetModule.tint(Role.MIST, lighter));
                composite.uniformColor("uColor4", MonetModule.tint(Role.RIM, lighter));
                EffectGl.bindTexture(1, half);
                EffectGl.bindTexture(2, depth.depthTexture());
                GL33C.glEnable(GL33C.GL_BLEND);
                GL33C.glBlendFuncSeparate(GL33C.GL_SRC_ALPHA, GL33C.GL_ONE_MINUS_SRC_ALPHA,
                        GL33C.GL_ONE, GL33C.GL_ONE_MINUS_SRC_ALPHA);
                EffectGl.drawFullscreen();
            } catch (RuntimeException error) {
                failed = true;
                dispose();
                Client.LOGGER.error("FogBlur disabled after render failure", error);
            }
        }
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
