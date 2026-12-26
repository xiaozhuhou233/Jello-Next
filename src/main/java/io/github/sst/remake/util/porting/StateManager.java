package io.github.sst.remake.util.porting;

import lombok.RequiredArgsConstructor;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

@Environment(EnvType.CLIENT)
public final class StateManager extends CoreRenderer {
    public static void lineWidth(float width) {
        GL11.glLineWidth(width);
    }

    public static void pointSize(float size) {
        GL11.glPointSize(size);
    }

    public static void lightModelfv(int pname, float[] params) {
        GL11.glLightModelfv(pname, params);
    }

    public static void depthFunc(int func) {
        GL11.glDepthFunc(func);
    }

    public static void depthMask(boolean flag) {
        GL11.glDepthMask(flag);
    }

    public static void colorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        GL11.glColorMask(red, green, blue, alpha);
    }

    public static boolean isEnabled(int target) {
        return GL11.glIsEnabled(target);
    }

    public static int getInteger(int pname) {
        return GL11.glGetInteger(pname);
    }

    public static void getIntegerv(int pname, IntBuffer params) {
        GL11.glGetIntegerv(pname, params);
    }

    public static int genTextures() {
        return GL11.glGenTextures();
    }

    public static void genTextures(IntBuffer textures) {
        GL11.glGenTextures(textures);
    }

    public static void texImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.ByteBuffer pixels) {
        GL11.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels);
    }

    public static void texSubImage2D(int target, int level, int xoffset, int yoffset, int width, int height, int format, int type, java.nio.ByteBuffer pixels) {
        GL11.glTexSubImage2D(target, level, xoffset, yoffset, width, height, format, type, pixels);
    }

    public static void pixelStorei(int pname, int param) {
        GL11.glPixelStorei(pname, param);
    }

    public static void activeTexture(int texture) {
        org.lwjgl.opengl.GL13.glActiveTexture(texture);
    }

    public static void texParameteri(int target, int pname, int param) {
        GL11.glTexParameteri(target, pname, param == GL11.GL_CLAMP ? org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE : param);
    }

    public static void bindTexture(int target, int texture) {
        GL11.glBindTexture(target, texture);
    }

    public static void blendFuncSeparate(int srcFactorRGB, int dstFactorRGB, int srcFactorAlpha, int dstFactorAlpha) {
        GL14.glBlendFuncSeparate(srcFactorRGB, dstFactorRGB, srcFactorAlpha, dstFactorAlpha);
    }

    public static void blendFuncSeparate(SrcFactor srcFactor, DstFactor dstFactor, SrcFactor srcAlpha, DstFactor dstAlpha) {
        GL14.glBlendFuncSeparate(srcFactor.value, dstFactor.value, srcAlpha.value, dstAlpha.value);
    }

    public static void scissor(int x, int y, int w, int h) {
        GL11.glScissor(x, y, w, h);
    }

    public static void clear(int mask, boolean check) { GL11.glClear(mask); }
    public static void viewport(int x,int y,int width,int height) { GL11.glViewport(x,y,width,height); }
    public static void polygonMode(int face, int mode) {
        GL11.glPolygonMode(face, mode);
    }

    public static void stencilFunc(int func, int ref, int mask) {
        GL11.glStencilFunc(func, ref, mask);
    }

    public static void stencilOp(int sfail, int dpfail, int dppass) {
        GL11.glStencilOp(sfail, dpfail, dppass);
    }

    public static void stencilMask(int mask) {
        GL11.glStencilMask(mask);
    }

    public static void clear(int mask) {
        GL11.glClear(mask);
    }

    public static void readBuffer(int src) {
        GL11.glReadBuffer(src);
    }

    public static void readPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels) {
        // Minecraft may leave a framebuffer-wide row stride or a pixel buffer bound after a screenshot.
        // Never pass a Java buffer address to glReadPixels until both have been reset.
        int channels = switch (format) {
            case GL11.GL_RGB -> 3;
            case GL11.GL_RGBA -> 4;
            default -> throw new IllegalArgumentException("Unsupported read format");
        };
        if (width < 0 || height < 0 || !pixels.isDirect() || pixels.isReadOnly()
                || (type != GL11.GL_BYTE && type != GL11.GL_UNSIGNED_BYTE)
                || (long) width * height * channels > pixels.remaining()) {
            throw new IllegalArgumentException("Invalid readback buffer");
        }
        int pbo = GL11.glGetInteger(org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        int alignment = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        int rowLength = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
        int skipRows = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
        int skipPixels = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
        try {
            org.lwjgl.opengl.GL15.glBindBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER, 0);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
            GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
            GL11.glReadPixels(x, y, width, height, format, type, pixels);
        } finally {
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, alignment);
            GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, rowLength);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, skipRows);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, skipPixels);
            org.lwjgl.opengl.GL15.glBindBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_PACK_BUFFER, pbo);
        }
    }

    public static void deleteLists(int list, int range) {
        GL11.glDeleteLists(list, range);
    }

    public static void clearDepth(float depth) {
        GL11.glClearDepth(depth);
    }

    public static void loadMatrixf(FloatBuffer m) {
        model.set(m);
    }

    public static void getError() {
        GL11.glGetError();
    }

    public static void newList(int n, int mode) {
        GL11.glNewList(n, mode);
    }

    public static void getTexImage(int tex, int level, int format, int type, ByteBuffer pixels) {
        GL11.glGetTexImage(tex, level, format, type, pixels);
    }

    public static void getFloat(int pname) {
        GL11.glGetFloat(pname);
    }

    public static int genLists(int s) {
        return GL11.glGenLists(s);
    }

    public static void endList() {
        GL11.glEndList();
    }

    public static void deleteTextures(IntBuffer textures) {
        GL11.glDeleteTextures(textures);
    }

    public static void copyTexImage2D(int target, int level, int internalFormat, int x, int y, int width, int height, int border) {
        GL11.glCopyTexImage2D(target, level, internalFormat, x, y, width, height, border);
    }

    public static void clipPlane(int plane, DoubleBuffer equation) {
        GL11.glClipPlane(plane, equation);
    }

    public static void clearColor(float red, float green, float blue, float alpha) {
        GL11.glClearColor(red, green, blue, alpha);
    }

    public static void callList(int list) {
        GL11.glCallList(list);
    }

    public static void clearDepth(double depth) {
        GL11.glClearDepth(depth);
    }

    public static void enableClientState(int cap) {
        GL11.glEnableClientState(cap);
    }

    public static void disableClientState(int cap) {
        GL11.glDisableClientState(cap);
    }

    public static void colorPointer(int size, int type, int stride, FloatBuffer pointer) {
        GL11.glColorPointer(size, type, stride, pointer);
    }

    public static void vertexPointer(int size, int type, int stride, FloatBuffer pointer) {
        GL11.glVertexPointer(size, type, stride, pointer);
    }

    public static void texCoordPointer(int size, int type, int stride, FloatBuffer pointer) {
        GL11.glTexCoordPointer(size, type, stride, pointer);
    }

    public static void drawArrays(int mode, int first, int count) {
        GL11.glDrawArrays(mode, first, count);
    }

    @Environment(EnvType.CLIENT)
    @RequiredArgsConstructor
    public enum SrcFactor {
        CONSTANT_ALPHA(GL14.GL_CONSTANT_ALPHA),
        CONSTANT_COLOR(GL14.GL_CONSTANT_COLOR),
        DST_ALPHA(GL11.GL_DST_ALPHA),
        DST_COLOR(GL11.GL_DST_COLOR),
        ONE(GL11.GL_ONE),
        ONE_MINUS_CONSTANT_ALPHA(GL14.GL_ONE_MINUS_CONSTANT_ALPHA),
        ONE_MINUS_CONSTANT_COLOR(GL14.GL_ONE_MINUS_CONSTANT_COLOR),
        ONE_MINUS_DST_ALPHA(GL11.GL_ONE_MINUS_DST_ALPHA),
        ONE_MINUS_DST_COLOR(GL11.GL_ONE_MINUS_DST_COLOR),
        ONE_MINUS_SRC_ALPHA(GL11.GL_ONE_MINUS_SRC_ALPHA),
        ONE_MINUS_SRC_COLOR(GL11.GL_ONE_MINUS_SRC_COLOR),
        SRC_ALPHA(GL11.GL_SRC_ALPHA),
        SRC_ALPHA_SATURATE(GL11.GL_SRC_ALPHA_SATURATE),
        SRC_COLOR(GL11.GL_SRC_COLOR),
        ZERO(GL11.GL_ZERO);

        public final int value;
    }

    @RequiredArgsConstructor
    public enum DstFactor {
        CONSTANT_ALPHA(GL14.GL_CONSTANT_ALPHA),
        CONSTANT_COLOR(GL14.GL_CONSTANT_COLOR),
        DST_ALPHA(GL11.GL_DST_ALPHA),
        DST_COLOR(GL11.GL_DST_COLOR),
        ONE(GL11.GL_ONE),
        ONE_MINUS_CONSTANT_ALPHA(GL14.GL_ONE_MINUS_CONSTANT_ALPHA),
        ONE_MINUS_CONSTANT_COLOR(GL14.GL_ONE_MINUS_CONSTANT_COLOR),
        ONE_MINUS_DST_ALPHA(GL11.GL_ONE_MINUS_DST_ALPHA),
        ONE_MINUS_DST_COLOR(GL11.GL_ONE_MINUS_DST_COLOR),
        ONE_MINUS_SRC_ALPHA(GL11.GL_ONE_MINUS_SRC_ALPHA),
        ONE_MINUS_SRC_COLOR(GL11.GL_ONE_MINUS_SRC_COLOR),
        SRC_ALPHA(GL11.GL_SRC_ALPHA),
        SRC_COLOR(GL11.GL_SRC_COLOR),
        ZERO(GL11.GL_ZERO);

        public final int value;
    }
}
