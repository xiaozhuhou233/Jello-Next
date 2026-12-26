package io.github.sst.remake.util.render.effect;

import org.lwjgl.opengl.GL33C;

import java.nio.ByteBuffer;

/** Small raw-GL helpers shared by the world post-process effects. */
public final class EffectGl {
    private static int fullscreenVao = -1;

    private EffectGl() {
    }

    public static int fullscreenVao() {
        if (fullscreenVao == -1) fullscreenVao = GL33C.glGenVertexArrays();
        return fullscreenVao;
    }

    public static int createTexture(int width, int height, int internalFormat, int format, int type, int filter) {
        int texture = GL33C.glGenTextures();
        GL33C.glActiveTexture(GL33C.GL_TEXTURE0);
        GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, texture);
        GL33C.glTexImage2D(GL33C.GL_TEXTURE_2D, 0, internalFormat, width, height, 0, format, type, (ByteBuffer) null);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_MIN_FILTER, filter);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_MAG_FILTER, filter);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_WRAP_S, GL33C.GL_CLAMP_TO_EDGE);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_WRAP_T, GL33C.GL_CLAMP_TO_EDGE);
        return texture;
    }

    public static int createRgba8(int width, int height, int filter) {
        return createTexture(width, height, GL33C.GL_RGBA8, GL33C.GL_RGBA, GL33C.GL_UNSIGNED_BYTE, filter);
    }

    public static int createDepth32(int width, int height) {
        return createTexture(width, height, GL33C.GL_DEPTH_COMPONENT32, GL33C.GL_DEPTH_COMPONENT, GL33C.GL_FLOAT, GL33C.GL_NEAREST);
    }

    public static int createFramebuffer() {
        return GL33C.glGenFramebuffers();
    }

    public static void deleteTexture(int[] texture) {
        if (texture[0] != -1) {
            GL33C.glDeleteTextures(texture[0]);
            texture[0] = -1;
        }
    }

    public static void deleteFramebuffer(int[] framebuffer) {
        if (framebuffer[0] != -1) {
            GL33C.glDeleteFramebuffers(framebuffer[0]);
            framebuffer[0] = -1;
        }
    }

    /** Binds {@code texture} to the given texture unit using the raw driver. */
    public static void bindTexture(int unit, int texture) {
        GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + unit);
        GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, texture);
    }

    public static void drawFullscreen() {
        GL33C.glBindVertexArray(fullscreenVao());
        GL33C.glDrawArrays(GL33C.GL_TRIANGLES, 0, 3);
    }

    public static void setActiveTexture0() {
        GL33C.glActiveTexture(GL33C.GL_TEXTURE0);
    }
}
