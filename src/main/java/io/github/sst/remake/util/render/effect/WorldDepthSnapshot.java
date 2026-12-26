package io.github.sst.remake.util.render.effect;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.texture.GlTexture;
import org.lwjgl.opengl.GL33C;

/**
 * 1.21.11 clears the main depth attachment before drawing the first-person hand in
 * {@code GameRenderer.renderWorld}. The world depth is captured right after
 * {@code WorldRenderer.render} so post-process effects can still reconstruct world
 * positions for the rest of the frame.
 */
public final class WorldDepthSnapshot {
    private static int texture = -1;
    private static int sourceFbo = -1;
    private static int destFbo = -1;
    private static int width, height;

    private WorldDepthSnapshot() {
    }

    public static void capture(MinecraftClient client) {
        if (client == null) return;
        Framebuffer framebuffer = client.getFramebuffer();
        if (framebuffer == null || framebuffer.textureWidth < 1 || framebuffer.textureHeight < 1) return;
        if (!(framebuffer.getDepthAttachment() instanceof GlTexture depth)) return;
        int depthId = depth.getGlId();
        if (depthId <= 0) return;

        int w = framebuffer.textureWidth, h = framebuffer.textureHeight;
        try (GlStateScope ignored = new GlStateScope()) {
            if (texture == -1 || width != w || height != h) {
                release();
                texture = EffectGl.createDepth32(w, h);
                sourceFbo = EffectGl.createFramebuffer();
                destFbo = EffectGl.createFramebuffer();
                width = w;
                height = h;
            }
            GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, sourceFbo);
            GL33C.glDrawBuffer(GL33C.GL_NONE);
            GL33C.glReadBuffer(GL33C.GL_NONE);
            GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT,
                    GL33C.GL_TEXTURE_2D, depthId, 0);

            GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, destFbo);
            GL33C.glDrawBuffer(GL33C.GL_NONE);
            GL33C.glReadBuffer(GL33C.GL_NONE);
            GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT,
                    GL33C.GL_TEXTURE_2D, texture, 0);

            GL33C.glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, sourceFbo);
            GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, destFbo);
            GL33C.glDisable(GL33C.GL_SCISSOR_TEST);
            GL33C.glDisable(GL33C.GL_DEPTH_TEST);
            GL33C.glDepthMask(true);
            GL33C.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL33C.GL_DEPTH_BUFFER_BIT, GL33C.GL_NEAREST);
        }
    }

    public static int depthTexture() {
        return texture;
    }

    private static void release() {
        if (texture != -1) {
            GL33C.glDeleteTextures(texture);
            texture = -1;
        }
        if (sourceFbo != -1) {
            GL33C.glDeleteFramebuffers(sourceFbo);
            sourceFbo = -1;
        }
        if (destFbo != -1) {
            GL33C.glDeleteFramebuffers(destFbo);
            destFbo = -1;
        }
        width = height = 0;
    }
}
