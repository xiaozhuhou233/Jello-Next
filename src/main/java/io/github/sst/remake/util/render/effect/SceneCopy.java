package io.github.sst.remake.util.render.effect;

import org.lwjgl.opengl.GL33C;

/**
 * Copies the main framebuffer's colour and/or depth attachments into private textures.
 * A dedicated source FBO references the game's attachments so the copy is a plain
 * {@code glBlitFramebuffer} and does not disturb Blaze3D's cached framebuffers.
 */
public final class SceneCopy implements AutoCloseable {
    private final boolean copyColor;
    private final int filter;
    private int sceneTex = -1;
    private int depthTex = -1;
    private int externalDepthTex = -1;
    private int copyFbo = -1;
    private int sourceFbo = -1;
    private int width, height;

    public SceneCopy(boolean copyColor, int filter) {
        this.copyColor = copyColor;
        this.filter = filter;
    }

    public int sceneTexture() {
        return sceneTex;
    }

    public int depthTexture() {
        return externalDepthTex > 0 ? externalDepthTex : depthTex;
    }

    public void copy(int mainColorTexture, int mainDepthTexture, int w, int h) {
        if (w < 1 || h < 1) return;
        boolean reuseWorldDepth = mainDepthTexture > 0 && mainDepthTexture == WorldDepthSnapshot.depthTexture();
        externalDepthTex = reuseWorldDepth ? mainDepthTexture : -1;
        if (!copyColor && reuseWorldDepth) return;

        ensure(w, h, !reuseWorldDepth);
        if (sourceFbo == -1) sourceFbo = EffectGl.createFramebuffer();

        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, sourceFbo);
        if (copyColor) {
            GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                    GL33C.GL_TEXTURE_2D, mainColorTexture, 0);
            GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
        }
        if (!reuseWorldDepth) {
            GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT,
                    GL33C.GL_TEXTURE_2D, mainDepthTexture, 0);
        }

        GL33C.glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, sourceFbo);
        if (copyColor) GL33C.glReadBuffer(GL33C.GL_COLOR_ATTACHMENT0);
        GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, copyFbo);
        GL33C.glDisable(GL33C.GL_SCISSOR_TEST);
        GL33C.glDisable(GL33C.GL_DEPTH_TEST);
        GL33C.glColorMask(true, true, true, true);
        GL33C.glDepthMask(true);
        int mask = (reuseWorldDepth ? 0 : GL33C.GL_DEPTH_BUFFER_BIT) | (copyColor ? GL33C.GL_COLOR_BUFFER_BIT : 0);
        if (mask != 0) {
            GL33C.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, mask, GL33C.GL_NEAREST);
        }
    }

    private void ensure(int w, int h, boolean needOwnDepth) {
        if (width == w && height == h && (!copyColor || sceneTex != -1) && (!needOwnDepth || depthTex != -1)) return;
        dispose();
        if (copyColor) {
            sceneTex = EffectGl.createRgba8(w, h, filter);
        }
        if (needOwnDepth) {
            depthTex = EffectGl.createDepth32(w, h);
        }
        copyFbo = EffectGl.createFramebuffer();
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, copyFbo);
        if (copyColor) {
            GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0,
                    GL33C.GL_TEXTURE_2D, sceneTex, 0);
            GL33C.glDrawBuffers(GL33C.GL_COLOR_ATTACHMENT0);
            GL33C.glReadBuffer(GL33C.GL_COLOR_ATTACHMENT0);
        } else {
            GL33C.glDrawBuffer(GL33C.GL_NONE);
            GL33C.glReadBuffer(GL33C.GL_NONE);
        }
        if (needOwnDepth) {
            GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT,
                    GL33C.GL_TEXTURE_2D, depthTex, 0);
        }
        width = w;
        height = h;
    }

    public void dispose() {
        if (sceneTex != -1) {
            GL33C.glDeleteTextures(sceneTex);
            sceneTex = -1;
        }
        if (depthTex != -1) {
            GL33C.glDeleteTextures(depthTex);
            depthTex = -1;
        }
        if (copyFbo != -1) {
            GL33C.glDeleteFramebuffers(copyFbo);
            copyFbo = -1;
        }
        if (sourceFbo != -1) {
            GL33C.glDeleteFramebuffers(sourceFbo);
            sourceFbo = -1;
        }
        width = height = 0;
    }

    @Override
    public void close() {
        dispose();
    }
}
