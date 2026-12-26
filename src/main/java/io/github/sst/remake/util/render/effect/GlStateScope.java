package io.github.sst.remake.util.render.effect;

import org.lwjgl.opengl.GL33C;

/**
 * Saves and restores every raw GL state touched by the effect renderers.
 * Blaze3D caches its own state, so raw changes must be undone exactly before
 * the GUI pass continues.
 */
public final class GlStateScope implements AutoCloseable {
    private static final int[] UNITS = {0, 1, 2, 3};
    private static final int[] CAPS = {
            GL33C.GL_DEPTH_TEST,
            GL33C.GL_BLEND,
            GL33C.GL_CULL_FACE,
            GL33C.GL_SCISSOR_TEST,
            GL33C.GL_STENCIL_TEST,
            GL33C.GL_COLOR_LOGIC_OP,
            GL33C.GL_LINE_SMOOTH,
            GL33C.GL_MULTISAMPLE
    };

    private final int activeTexture;
    private final int program;
    private final int vao;
    private final int arrayBuffer;
    private final int pixelUnpackBuffer;
    private final int readFbo;
    private final int drawFbo;
    private final int[] textureBindings = new int[UNITS.length];
    private final int[] samplerBindings = new int[UNITS.length];
    private final int[] viewport = new int[4];
    private final int[] scissorBox = new int[4];
    private final int[] colorMask = new int[4];
    private final int depthFunc;
    private final boolean depthMask;
    private final int blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha;
    private final int blendEquationRgb, blendEquationAlpha;
    private final int cullFace;
    private final boolean[] capValues = new boolean[CAPS.length];
    private final int unpackAlignment, unpackRowLength, unpackSkipPixels, unpackSkipRows;

    public GlStateScope() {
        activeTexture = GL33C.glGetInteger(GL33C.GL_ACTIVE_TEXTURE);
        program = GL33C.glGetInteger(GL33C.GL_CURRENT_PROGRAM);
        vao = GL33C.glGetInteger(GL33C.GL_VERTEX_ARRAY_BINDING);
        arrayBuffer = GL33C.glGetInteger(GL33C.GL_ARRAY_BUFFER_BINDING);
        pixelUnpackBuffer = GL33C.glGetInteger(GL33C.GL_PIXEL_UNPACK_BUFFER_BINDING);
        readFbo = GL33C.glGetInteger(GL33C.GL_READ_FRAMEBUFFER_BINDING);
        drawFbo = GL33C.glGetInteger(GL33C.GL_DRAW_FRAMEBUFFER_BINDING);

        for (int i = 0; i < UNITS.length; i++) {
            GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + UNITS[i]);
            textureBindings[i] = GL33C.glGetInteger(GL33C.GL_TEXTURE_BINDING_2D);
            samplerBindings[i] = GL33C.glGetInteger(GL33C.GL_SAMPLER_BINDING);
            // Sampler objects override the texture's own filter/wrap state; a Blaze3D
            // mipmap sampler left bound would make our single-level targets incomplete.
            GL33C.glBindSampler(UNITS[i], 0);
        }
        GL33C.glActiveTexture(activeTexture);

        GL33C.glGetIntegerv(GL33C.GL_VIEWPORT, viewport);
        GL33C.glGetIntegerv(GL33C.GL_SCISSOR_BOX, scissorBox);
        GL33C.glGetIntegerv(GL33C.GL_COLOR_WRITEMASK, colorMask);
        depthFunc = GL33C.glGetInteger(GL33C.GL_DEPTH_FUNC);
        depthMask = GL33C.glGetBoolean(GL33C.GL_DEPTH_WRITEMASK);
        blendSrcRgb = GL33C.glGetInteger(GL33C.GL_BLEND_SRC_RGB);
        blendDstRgb = GL33C.glGetInteger(GL33C.GL_BLEND_DST_RGB);
        blendSrcAlpha = GL33C.glGetInteger(GL33C.GL_BLEND_SRC_ALPHA);
        blendDstAlpha = GL33C.glGetInteger(GL33C.GL_BLEND_DST_ALPHA);
        blendEquationRgb = GL33C.glGetInteger(GL33C.GL_BLEND_EQUATION_RGB);
        blendEquationAlpha = GL33C.glGetInteger(GL33C.GL_BLEND_EQUATION_ALPHA);
        cullFace = GL33C.glGetInteger(GL33C.GL_CULL_FACE_MODE);

        for (int i = 0; i < CAPS.length; i++) {
            capValues[i] = GL33C.glIsEnabled(CAPS[i]);
        }
        unpackAlignment = GL33C.glGetInteger(GL33C.GL_UNPACK_ALIGNMENT);
        unpackRowLength = GL33C.glGetInteger(GL33C.GL_UNPACK_ROW_LENGTH);
        unpackSkipPixels = GL33C.glGetInteger(GL33C.GL_UNPACK_SKIP_PIXELS);
        unpackSkipRows = GL33C.glGetInteger(GL33C.GL_UNPACK_SKIP_ROWS);

        // Typed texture uploads read client memory, never a PBO Blaze3D may have left bound.
        GL33C.glBindBuffer(GL33C.GL_PIXEL_UNPACK_BUFFER, 0);
        GL33C.glPixelStorei(GL33C.GL_UNPACK_ALIGNMENT, 4);
        GL33C.glPixelStorei(GL33C.GL_UNPACK_ROW_LENGTH, 0);
        GL33C.glPixelStorei(GL33C.GL_UNPACK_SKIP_PIXELS, 0);
        GL33C.glPixelStorei(GL33C.GL_UNPACK_SKIP_ROWS, 0);
    }

    @Override
    public void close() {
        GL33C.glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, readFbo);
        GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, drawFbo);
        GL33C.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        GL33C.glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);

        for (int i = 0; i < UNITS.length; i++) {
            GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + UNITS[i]);
            GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, textureBindings[i]);
            GL33C.glBindSampler(UNITS[i], samplerBindings[i]);
        }
        GL33C.glActiveTexture(activeTexture);

        GL33C.glUseProgram(program);
        GL33C.glBindVertexArray(vao);
        GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, arrayBuffer);
        GL33C.glBindBuffer(GL33C.GL_PIXEL_UNPACK_BUFFER, pixelUnpackBuffer);

        GL33C.glColorMask(colorMask[0] != 0, colorMask[1] != 0, colorMask[2] != 0, colorMask[3] != 0);
        GL33C.glDepthMask(depthMask);
        GL33C.glDepthFunc(depthFunc);
        GL33C.glBlendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha);
        GL33C.glBlendEquationSeparate(blendEquationRgb, blendEquationAlpha);
        GL33C.glCullFace(cullFace);

        for (int i = 0; i < CAPS.length; i++) {
            if (capValues[i]) {
                GL33C.glEnable(CAPS[i]);
            } else {
                GL33C.glDisable(CAPS[i]);
            }
        }

        GL33C.glPixelStorei(GL33C.GL_UNPACK_ALIGNMENT, unpackAlignment);
        GL33C.glPixelStorei(GL33C.GL_UNPACK_ROW_LENGTH, unpackRowLength);
        GL33C.glPixelStorei(GL33C.GL_UNPACK_SKIP_PIXELS, unpackSkipPixels);
        GL33C.glPixelStorei(GL33C.GL_UNPACK_SKIP_ROWS, unpackSkipRows);
    }
}
