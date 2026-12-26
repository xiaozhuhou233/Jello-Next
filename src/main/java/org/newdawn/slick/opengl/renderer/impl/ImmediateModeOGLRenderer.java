package org.newdawn.slick.opengl.renderer.impl;

import io.github.sst.remake.util.porting.StateManager;
import org.lwjgl.opengl.EXTSecondaryColor;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.renderer.SGL;

import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * The default OpenGL renderer, uses immediate mode for everything
 *
 * @author kevin
 */
public class ImmediateModeOGLRenderer implements SGL {
    /**
     * The width of the display
     */
    private int width;
    /**
     * The height of the display
     */
    private int height;
    /**
     * The current colour
     */
    private float[] current = new float[]{1.0F, 1.0F, 1.0F, 1.0F};
    /**
     * The global colour scale
     */
    protected float alphaScale = 1.0F;

    /**
     * @see SGL#initDisplay(int, int)
     */
    @Override
    public void initDisplay(int width, int height) {
        this.width = width;
        this.height = height;

        StateManager.enable(GL11.GL_TEXTURE_2D);

        StateManager.disable(GL11.GL_DEPTH_TEST);
        StateManager.disable(GL11.GL_LIGHTING);

        StateManager.clearColor(0.0f, 0.0f, 0.0f, 0.0f);
        StateManager.clearDepth(1.0);

        StateManager.enable(GL11.GL_BLEND);
        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);

        StateManager.viewport(0, 0, width, height);

    }

    /**
     * @see SGL#enterOrtho(int, int)
     */
    @Override
    public void enterOrtho(int xsize, int ysize) {

        StateManager.loadIdentity();
        StateManager.ortho(0.0, (double) this.width, (double) this.height, 0.0, 1.0, -1.0);

        StateManager.translatef((float) ((this.width - xsize) / 2), (float) ((this.height - ysize) / 2), 0.0F);
    }

    /**
     * @see SGL#glBegin(int)
     */
    public void glBegin(int geomType) {
        StateManager.begin(geomType);
    }

    /**
     * @see SGL#glBindTexture(int, int)
     */
    public void glBindTexture(int target, int id) {
        StateManager.bindTexture(target, id);
    }

    /**
     * @see SGL#glBlendFunc(int, int)
     */
    public void glBlendFunc(int src, int dest) {
        StateManager.blendFunc(src, dest);
    }

    /**
     * @see SGL#glCallList(int)
     */
    public void glCallList(int id) {
        StateManager.callList(id);
    }

    /**
     * @see SGL#glClear(int)
     */
    public void glClear(int value) {
        StateManager.clear(value);
    }

    /**
     * @see SGL#glClearColor(float, float, float, float)
     */
    public void glClearColor(float red, float green, float blue, float alpha) {
        StateManager.clearColor(red, green, blue, alpha);
    }

    /**
     * @see SGL#glClipPlane(int, DoubleBuffer)
     */
    public void glClipPlane(int plane, DoubleBuffer buffer) {
        StateManager.clipPlane(plane, buffer);
    }

    /**
     * @see SGL#glColor4f(float, float, float, float)
     */
    public void glColor4f(float r, float g, float b, float a) {
        a *= alphaScale;

        current[0] = r;
        current[1] = g;
        current[2] = b;
        current[3] = a;

        StateManager.color4f(r, g, b, a);
    }

    /**
     * @see SGL#glColorMask(boolean, boolean, boolean, boolean)
     */
    public void glColorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        StateManager.colorMask(red, green, blue, alpha);
    }

    /**
     * @see SGL#glCopyTexImage2D(int, int, int, int, int, int, int, int)
     */
    public void glCopyTexImage2D(int target, int level, int internalFormat, int x, int y, int width, int height, int border) {
        StateManager.copyTexImage2D(target, level, internalFormat, x, y, width, height, border);
    }

    /**
     * @see SGL#glDeleteTextures(IntBuffer)
     */
    public void glDeleteTextures(IntBuffer buffer) {
        StateManager.deleteTextures(buffer);
    }

    /**
     * @see SGL#glDisable(int)
     */
    public void glDisable(int item) {
        StateManager.disable(item);
    }

    /**
     * @see SGL#glEnable(int)
     */
    public void glEnable(int item) {
        StateManager.enable(item);
    }

    /**
     * @see SGL#glEnd()
     */
    public void glEnd() {
        StateManager.end();
    }

    /**
     * @see SGL#glEndList()
     */
    public void glEndList() {
        StateManager.endList();
    }

    /**
     * @see SGL#glGenLists(int)
     */
    public int glGenLists(int count) {
        return StateManager.genLists(count);
    }

    /**
     * @see SGL#glGetFloat(int, FloatBuffer)
     */
    public void glGetFloat(int id, FloatBuffer ret) {
        StateManager.getFloat(id);
    }

    /**
     * @see SGL#glGetInteger(int, IntBuffer)
     */
    public void glGetInteger(int id, IntBuffer ret) {
        StateManager.getInteger(id);
    }

    /**
     * @see SGL#glGetTexImage(int, int, int, int, ByteBuffer)
     */
    public void glGetTexImage(int target, int level, int format, int type, ByteBuffer pixels) {
        StateManager.getTexImage(target, level, format, type, pixels);
    }

    /**
     * @see SGL#glLineWidth(float)
     */
    public void glLineWidth(float width) {
        StateManager.lineWidth(width);
    }

    /**
     * @see SGL#glLoadIdentity()
     */
    public void glLoadIdentity() {
        StateManager.loadIdentity();
    }

    /**
     * @see SGL#glNewList(int, int)
     */
    public void glNewList(int id, int option) {
        StateManager.newList(id, option);
    }

    /**
     * @see SGL#glPointSize(float)
     */
    public void glPointSize(float size) {
        StateManager.pointSize(size);
    }

    /**
     * @see SGL#glPopMatrix()
     */
    public void glPopMatrix() {
        StateManager.popMatrix();
    }

    /**
     * @see SGL#glPushMatrix()
     */
    public void glPushMatrix() {
        StateManager.pushMatrix();
    }

    /**
     * @see SGL#glReadPixels(int, int, int, int, int, int, ByteBuffer)
     */
    public void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels) {
        StateManager.readPixels(x, y, width, height, format, type, pixels);
    }

    /**
     * @see SGL#glRotatef(float, float, float, float)
     */
    public void glRotatef(float angle, float x, float y, float z) {
        StateManager.rotatef(angle, x, y, z);
    }

    /**
     * @see SGL#glScalef(float, float, float)
     */
    public void glScalef(float x, float y, float z) {
        StateManager.scalef(x, y, z);
    }

    /**
     * @see SGL#glScissor(int, int, int, int)
     */
    public void glScissor(int x, int y, int width, int height) {
        StateManager.scissor(x, y, width, height);
    }

    /**
     * @see SGL#glTexCoord2f(float, float)
     */
    public void glTexCoord2f(float u, float v) {
        StateManager.texCoord2f(u, v);
    }

    /**
     * @see SGL#glTexEnvi(int, int, int)
     */
    public void glTexEnvi(int target, int mode, int value) {

    }

    /**
     * @see SGL#glTranslatef(float, float, float)
     */
    public void glTranslatef(float x, float y, float z) {
        StateManager.translatef(x, y, z);
    }

    /**
     * @see SGL#glVertex2f(float, float)
     */
    public void glVertex2f(float x, float y) {
        StateManager.vertex2f(x, y);
    }

    /**
     * @see SGL#glVertex3f(float, float, float)
     */
    public void glVertex3f(float x, float y, float z) {
        StateManager.vertex3f(x, y, z);
    }

    /**
     * @see SGL#flush()
     */
    public void flush() {
    }

    /**
     * @see SGL#glTexParameteri(int, int, int)
     */
    public void glTexParameteri(int target, int param, int value) {
        StateManager.texParameteri(target, param, value);
    }

    /**
     * @see SGL#getCurrentColor()
     */
    public float[] getCurrentColor() {
        return current;
    }

    /**
     * @see SGL#glDeleteLists(int, int)
     */
    public void glDeleteLists(int list, int count) {
        StateManager.deleteLists(list, count);
    }

    /**
     * @see SGL#glClearDepth(float)
     */
    public void glClearDepth(float value) {
        StateManager.clearDepth(value);
    }

    /**
     * @see SGL#glDepthFunc(int)
     */
    public void glDepthFunc(int func) {
        StateManager.depthFunc(func);
    }

    /**
     * @see SGL#glDepthMask(boolean)
     */
    public void glDepthMask(boolean mask) {
        StateManager.depthMask(mask);
    }

    /**
     * @see SGL#setGlobalAlphaScale(float)
     */
    public void setGlobalAlphaScale(float alphaScale) {
        this.alphaScale = alphaScale;
    }

    /**
     * @see SGL#glLoadMatrix(FloatBuffer)
     */
    public void glLoadMatrix(FloatBuffer buffer) {
        StateManager.loadMatrixf(buffer);
    }

    /*
     * (non-Javadoc)
     * @see org.newdawn.slick.opengl.renderer.SGL#glGenTextures(java.nio.IntBuffer)
     */
    public void glGenTextures(IntBuffer ids) {
        StateManager.genTextures(ids);
    }

    /*
     * (non-Javadoc)
     * @see org.newdawn.slick.opengl.renderer.SGL#glGetError()
     */
    public void glGetError() {
        StateManager.getError();
    }

    /*
     * (non-Javadoc)
     * @see org.newdawn.slick.opengl.renderer.SGL#glTexImage2D(int, int, int, int, int, int, int, int, java.nio.ByteBuffer)
     */
    public void glTexImage2D(int target, int i, int dstPixelFormat,
                             int width, int height, int j, int srcPixelFormat,
                             int glUnsignedByte, ByteBuffer textureBuffer) {
        StateManager.texImage2D(target, i, dstPixelFormat, width, height, j, srcPixelFormat, glUnsignedByte, textureBuffer);
    }

    public void glTexSubImage2D(int glTexture2d, int i, int pageX, int pageY,
                                int width, int height, int glBgra, int glUnsignedByte,
                                ByteBuffer scratchByteBuffer) {
        StateManager.texSubImage2D(glTexture2d, i, pageX, pageY, width, height, glBgra, glUnsignedByte, scratchByteBuffer);
    }

    @Override
    public boolean canTextureMirrorClamp() {
        return false;
    }

    @Override
    public boolean canSecondaryColor() {
        return false;
    }

    @Override
    public void glSecondaryColor3ubEXT(byte b, byte c, byte d) {
        EXTSecondaryColor.glSecondaryColor3ubEXT(b, c, d);
    }
}