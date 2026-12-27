package io.github.sst.remake.record;

import io.github.sst.remake.Client;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

import java.nio.FloatBuffer;

/**
 * Ultra-low-overhead, double-buffered OpenGL 3.3 Core GPU converter from Minecraft's RGBA framebuffer
 * directly into a 4x-packed RGBA8 BT.709 planar YUV420p (I420) FBO of size
 * {@code (outW / 4) x (outH * 3 / 2)}.
 *
 * Key performance wins over naive GL_R8 single-FBO capture:
 *  - 4x fewer fragment shader invocations (packs 4 sequential Y/U/V bytes into one vec4 RGBA8 pixel).
 *  - Native 32-bit GL_RGBA8 -> GL_RGBA / GL_UNSIGNED_BYTE PCIe Copy-Engine DMA fast path (avoids NVIDIA's
 *    slow 1-byte GL_RED glReadPixels software swizzle & pipeline sync!).
 *  - Ping-pong double FBO: current frame renders into fbo[writeIdx] while glReadPixels reads the already-finished
 *    fbo[readIdx] from the prior capture step -> eliminates same-frame FBO->PBO graphics pipeline stalls!
 *  - Dedicated GL33 Sampler object on TEX_UNIT=13: never calls glGetTexParameteri/glTexParameteri on
 *    Minecraft's active framebuffer texture (eliminates driver state revalidation flushes).
 */
final class GpuYuvPacker {
    private static final int TEX_UNIT = 13; // Outside Blaze3D TEXTURES[0..11]

    private int program = 0;
    private int vao = 0;
    private int vbo = 0;
    private int linearSampler = 0;
    private final int[] fbos = new int[2];
    private final int[] yuvTexs = new int[2];
    private int writeIdx = 0;
    private boolean hasPendingReadFbo = false;

    private int texLoc = -1;
    private int sizeLoc = -1;

    private int outW = 0;
    private int outH = 0;
    private int packW = 0;
    private int packedH = 0;

    boolean ensureReady(int targetW, int targetH) {
        // 4x RGBA8 packing into (W/4) x (H*3/2) requires W multiple of 8 (so halfW is multiple of 4) and H multiple of 4
        int w = Math.max(16, targetW & ~7);
        int h = Math.max(16, targetH & ~3);
        int pw = w >> 2;
        int ph = (h * 3) / 2;

        if (program == 0 && !initShader()) {
            return false;
        }
        if (w == outW && h == outH && fbos[0] != 0 && fbos[1] != 0) {
            writeIdx = 0;
            hasPendingReadFbo = false;
            return true;
        }

        deleteFbos();
        outW = w;
        outH = h;
        packW = pw;
        packedH = ph;
        writeIdx = 0;
        hasPendingReadFbo = false;

        int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + TEX_UNIT);
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int prevFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);

        try {
            for (int i = 0; i < 2; i++) {
                yuvTexs[i] = GL11.glGenTextures();
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, yuvTexs[i]);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, packW, packedH, 0,
                        GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);

                fbos[i] = GL30.glGenFramebuffers();
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbos[i]);
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                        GL11.GL_TEXTURE_2D, yuvTexs[i], 0);
                if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
                    Client.LOGGER.error("GpuYuvPacker RGBA8 FBO[{}] incomplete for {}x{}", i, packW, packedH);
                    dispose();
                    return false;
                }
            }
            return true;
        } finally {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevFbo);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
            GL13.glActiveTexture(prevActive);
        }
    }

    int getOutWidth() {
        return outW;
    }

    int getOutHeight() {
        return outH;
    }

    int getPackWidth() {
        return packW;
    }

    int getPackedHeight() {
        return packedH;
    }

    int getFrameByteSize() {
        return outW * packedH;
    }

    /**
     * Renders srcColorTexId into the current write FBO and returns the previously-finished FBO id
     * ready for zero-stall glReadPixels DMA (or 0 on the very first frame to prime the ping-pong pipeline).
     */
    int convertAndSwap(int srcColorTexId) {
        int targetFbo = fbos[writeIdx];
        int readyReadFbo = hasPendingReadFbo ? fbos[writeIdx ^ 1] : 0;

        int prevProg = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        boolean prevStencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        int[] prevVp = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, prevVp);

        GL13.glActiveTexture(GL13.GL_TEXTURE0 + TEX_UNIT);
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int prevSampler = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);

        try {
            if (prevBlend) GL11.glDisable(GL11.GL_BLEND);
            if (prevDepth) GL11.glDisable(GL11.GL_DEPTH_TEST);
            if (prevScissor) GL11.glDisable(GL11.GL_SCISSOR_TEST);
            if (prevStencil) GL11.glDisable(GL11.GL_STENCIL_TEST);
            if (prevCull) GL11.glDisable(GL11.GL_CULL_FACE);

            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, targetFbo);
            GL11.glViewport(0, 0, packW, packedH);

            // Bind dedicated GL33 sampler -> ZERO glGetTexParameteri/glTexParameteri mutations on MC's texture!
            GL33.glBindSampler(TEX_UNIT, linearSampler);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, srcColorTexId);

            GL20.glUseProgram(program);
            GL20.glUniform1i(texLoc, TEX_UNIT);
            GL20.glUniform2i(sizeLoc, outW, outH);
            GL30.glBindVertexArray(vao);
            GL11.glDrawArrays(GL11.GL_TRIANGLE_STRIP, 0, 4);
        } finally {
            GL33.glBindSampler(TEX_UNIT, prevSampler);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
            GL13.glActiveTexture(prevActive);
            GL30.glBindVertexArray(prevVao);
            GL20.glUseProgram(prevProg);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            GL11.glViewport(prevVp[0], prevVp[1], prevVp[2], prevVp[3]);
            if (prevBlend) GL11.glEnable(GL11.GL_BLEND);
            if (prevDepth) GL11.glEnable(GL11.GL_DEPTH_TEST);
            if (prevScissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
            if (prevStencil) GL11.glEnable(GL11.GL_STENCIL_TEST);
            if (prevCull) GL11.glEnable(GL11.GL_CULL_FACE);
        }

        writeIdx ^= 1;
        hasPendingReadFbo = true;
        return readyReadFbo;
    }

    private boolean initShader() {
        String vsSrc = """
                #version 330 core
                layout(location=0) in vec2 aPos;
                void main() {
                    gl_Position = vec4(aPos, 0.0, 1.0);
                }
                """;
        // Packs 4 consecutive BT.709 limited-range YUV420p (I420) bytes into one RGBA8 pixel:
        //  rows [0, H)         -> Y plane (top-down, 4 adjacent luma samples per fragment)
        //  rows [H, H+H/4)     -> U (Cb) plane (4 adjacent 2x2 bilinear chroma samples per fragment)
        //  rows [H+H/4, H+H/2) -> V (Cr) plane (4 adjacent 2x2 bilinear chroma samples per fragment)
        String fsSrc = """
                #version 330 core
                uniform sampler2D uSrc;
                uniform ivec2 uSize;
                out vec4 outBytes;

                const vec3 Y_COEFF = vec3(0.182586, 0.614231, 0.062007);
                const vec3 U_COEFF = vec3(-0.100644, -0.338572, 0.439216);
                const vec3 V_COEFF = vec3(0.439216, -0.398942, -0.040274);

                void main() {
                    int w = uSize.x;
                    int h = uSize.y;
                    float invW = 1.0 / float(w);
                    float invH = 1.0 / float(h);
                    int px = int(gl_FragCoord.x);
                    int py = int(gl_FragCoord.y);

                    if (py < h) {
                        float v = 1.0 - (float(py) + 0.5) * invH;
                        float x0 = float(px << 2) + 0.5;
                        vec3 c0 = texture(uSrc, vec2(x0 * invW, v)).rgb;
                        vec3 c1 = texture(uSrc, vec2((x0 + 1.0) * invW, v)).rgb;
                        vec3 c2 = texture(uSrc, vec2((x0 + 2.0) * invW, v)).rgb;
                        vec3 c3 = texture(uSrc, vec2((x0 + 3.0) * invW, v)).rgb;
                        outBytes = clamp(vec4(
                                0.062745 + dot(c0, Y_COEFF),
                                0.062745 + dot(c1, Y_COEFF),
                                0.062745 + dot(c2, Y_COEFF),
                                0.062745 + dot(c3, Y_COEFF)
                        ), 0.0, 1.0);
                        return;
                    }

                    int halfW = w >> 1;
                    int uRows = h >> 2;
                    bool isU = py < (h + uRows);
                    int baseIdx = (isU ? (py - h) : (py - h - uRows)) * w + (px << 2);
                    int cx0 = baseIdx % halfW;
                    int cy = baseIdx / halfW;
                    float v = 1.0 - (float(cy) * 2.0 + 1.0) * invH;
                    float u0 = float(cx0) * 2.0 + 1.0;

                    vec3 c0 = texture(uSrc, vec2(u0 * invW, v)).rgb;
                    vec3 c1 = texture(uSrc, vec2((u0 + 2.0) * invW, v)).rgb;
                    vec3 c2 = texture(uSrc, vec2((u0 + 4.0) * invW, v)).rgb;
                    vec3 c3 = texture(uSrc, vec2((u0 + 6.0) * invW, v)).rgb;
                    vec3 coeff = isU ? U_COEFF : V_COEFF;
                    outBytes = clamp(vec4(
                            0.501961 + dot(c0, coeff),
                            0.501961 + dot(c1, coeff),
                            0.501961 + dot(c2, coeff),
                            0.501961 + dot(c3, coeff)
                    ), 0.0, 1.0);
                }
                """;
        try {
            int vs = compile(GL20.GL_VERTEX_SHADER, vsSrc);
            int fs = compile(GL20.GL_FRAGMENT_SHADER, fsSrc);
            program = GL20.glCreateProgram();
            GL20.glAttachShader(program, vs);
            GL20.glAttachShader(program, fs);
            GL20.glLinkProgram(program);
            GL20.glDeleteShader(vs);
            GL20.glDeleteShader(fs);
            if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) {
                Client.LOGGER.error("GpuYuvPacker link failed: {}", GL20.glGetProgramInfoLog(program));
                GL20.glDeleteProgram(program);
                program = 0;
                return false;
            }
            texLoc = GL20.glGetUniformLocation(program, "uSrc");
            sizeLoc = GL20.glGetUniformLocation(program, "uSize");

            linearSampler = GL33.glGenSamplers();
            GL33.glSamplerParameteri(linearSampler, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL33.glSamplerParameteri(linearSampler, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL33.glSamplerParameteri(linearSampler, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL33.glSamplerParameteri(linearSampler, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);

            int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            int prevVbo = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            try {
                vao = GL30.glGenVertexArrays();
                vbo = GL15.glGenBuffers();
                GL30.glBindVertexArray(vao);
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
                FloatBuffer quad = BufferUtils.createFloatBuffer(8);
                quad.put(new float[]{-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f}).flip();
                GL15.glBufferData(GL15.GL_ARRAY_BUFFER, quad, GL15.GL_STATIC_DRAW);
                GL20.glEnableVertexAttribArray(0);
                GL20.glVertexAttribPointer(0, 2, GL11.GL_FLOAT, false, 8, 0L);
            } finally {
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevVbo);
                GL30.glBindVertexArray(prevVao);
            }
            return true;
        } catch (Exception e) {
            Client.LOGGER.error("GpuYuvPacker init failed", e);
            dispose();
            return false;
        }
    }

    private static int compile(int type, String src) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, src);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(s);
            GL20.glDeleteShader(s);
            throw new IllegalStateException("GpuYuvPacker shader compile failed: " + log);
        }
        return s;
    }

    private void deleteFbos() {
        for (int i = 0; i < 2; i++) {
            if (fbos[i] != 0) { GL30.glDeleteFramebuffers(fbos[i]); fbos[i] = 0; }
            if (yuvTexs[i] != 0) { GL11.glDeleteTextures(yuvTexs[i]); yuvTexs[i] = 0; }
        }
        hasPendingReadFbo = false;
    }

    void dispose() {
        deleteFbos();
        if (linearSampler != 0) { GL33.glDeleteSamplers(linearSampler); linearSampler = 0; }
        if (vbo != 0) { GL15.glDeleteBuffers(vbo); vbo = 0; }
        if (vao != 0) { GL30.glDeleteVertexArrays(vao); vao = 0; }
        if (program != 0) { GL20.glDeleteProgram(program); program = 0; }
        outW = outH = packW = packedH = 0;
    }
}
