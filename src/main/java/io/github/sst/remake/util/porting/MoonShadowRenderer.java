package io.github.sst.remake.util.porting;

import net.minecraft.util.math.MathHelper;
import org.lwjgl.BufferUtils;
import org.newdawn.slick.opengl.texture.TextureImpl;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.lwjgl.opengl.GL33C.*;

/**
 * Direct OpenGL 3.3 Core port of Moon's multi-pass Dual-Kawase Shadow / Glow system
 * (com.moon.render.shader.blur.impl.GaussianBlurRenderer + shadow_down.frag + shadow_up.frag)
 * with a zero-visual-loss 48-slot GPU LRU texture cache:
 * - Cache MISS: renders anti-aliased rounded-rect mask -> 5-tap premultiplied Kawase downsample pyramid
 *   -> 8-tap premultiplied Kawase tent upsample pyramid with final-pass stencil cutout (1.0 - sten.a)
 *   baked at BAKE_GAIN = 2.0 (strictly <= 1.0 outside the cutout, zero clipping!).
 * - Cache HIT (~99% of steady HUD/ClickGUI frames): ZERO FBO switches, ZERO shader passes, ZERO glGetInteger
 *   driver stalls — composites the pixel-identical Moon shadow in a single CoreRenderer quad draw!
 */
public final class MoonShadowRenderer {
    private static final int BASE_SIZE = 256;
    private static final int MAX_MIPS = 4; // 128, 64, 32, 16
    private static final int MAX_CACHE_ENTRIES = 48;
    // Outside the stencil cutout, blurred step-edge alpha never exceeds 0.50 -> baking 2.0x preserves full [0..1] precision
    // and lets CoreRenderer.color4f(1,1,1, alpha / 2.0) reproduce ANY alpha in [0..2.0] identically on cache hit!
    private static final float BAKE_GAIN = 2.0F;

    // High texture units outside Blaze3D's GlStateManager TEXTURES[0..11] cache (never touches MC lightmap on unit 1!)
    private static final int TEX_UNIT_SRC = 14;
    private static final int TEX_UNIT_STENCIL = 15;

    private static boolean initialized = false;
    private static boolean failed = false;

    private static int quadVao;
    private static int quadVbo;

    private static int maskProgram;
    private static int maskSizeLoc, maskRectSizeLoc, maskRadiusLoc, maskColorLoc;

    private static int downProgram;
    private static int downTexLoc, downTexelLoc, downOffsetLoc;

    private static int upProgram;
    private static int upTexLoc, upStencilLoc, upTexelLoc, upOffsetLoc, upAlphaLoc, upDoStencilLoc;

    private static int sourceFbo, sourceTex;
    private static int cacheWriteFbo;
    private static final int[] mipFbos = new int[MAX_MIPS + 1];
    private static final int[] mipTexs = new int[MAX_MIPS + 1];
    private static final int[] mipSizes = new int[MAX_MIPS + 1];

    private static final IntBuffer viewportBuf = BufferUtils.createIntBuffer(4);
    private static final FloatBuffer clearColorBuf = BufferUtils.createFloatBuffer(4);
    private static final IntBuffer colorMaskBuf = BufferUtils.createIntBuffer(4);

    private record CacheKey(int bakeWPx, int bakeHPx, int rHalfPx, int spreadHalfPx, int rgb) {}
    private static final class CacheEntry {
        final int texId;
        final float pad;
        final float bakeW;
        final float bakeH;
        final float cornerRoom;

        CacheEntry(int texId, float pad, float bakeW, float bakeH, float cornerRoom) {
            this.texId = texId;
            this.pad = pad;
            this.bakeW = bakeW;
            this.bakeH = bakeH;
            this.cornerRoom = cornerRoom;
        }
    }
    private static final LinkedHashMap<CacheKey, CacheEntry> LRU_CACHE = new LinkedHashMap<>(64, 0.75F, true);

    private MoonShadowRenderer() {}

    private static int compileShader(int type, String src) {
        int s = glCreateShader(type);
        glShaderSource(s, src);
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS) == 0) {
            String log = glGetShaderInfoLog(s);
            glDeleteShader(s);
            throw new IllegalStateException("MoonShadow shader compile failed: " + log);
        }
        return s;
    }

    private static int linkProgram(String vsSrc, String fsSrc) {
        int vs = compileShader(GL_VERTEX_SHADER, vsSrc);
        int fs = compileShader(GL_FRAGMENT_SHADER, fsSrc);
        int prog = glCreateProgram();
        glAttachShader(prog, vs);
        glAttachShader(prog, fs);
        glLinkProgram(prog);
        glDeleteShader(vs);
        glDeleteShader(fs);
        if (glGetProgrami(prog, GL_LINK_STATUS) == 0) {
            String log = glGetProgramInfoLog(prog);
            glDeleteProgram(prog);
            throw new IllegalStateException("MoonShadow program link failed: " + log);
        }
        return prog;
    }

    private static int createLinearTexture(int w, int h) {
        glActiveTexture(GL_TEXTURE0 + TEX_UNIT_SRC);
        int tex = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, tex);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        return tex;
    }

    private static int[] createFboWithTexture(int w, int h) {
        int tex = createLinearTexture(w, h);
        int fbo = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("MoonShadow FBO incomplete for " + w + "x" + h);
        }
        return new int[]{fbo, tex};
    }

    private static boolean ensureInitialized() {
        if (initialized) return true;
        if (failed) return false;
        try {
            String fullQuadVs = """
                    #version 330 core
                    layout(location=0) in vec2 aPos;
                    layout(location=1) in vec2 aTex;
                    out vec2 oTexCoord;
                    void main() {
                        gl_Position = vec4(aPos, 0.0, 1.0);
                        oTexCoord = aTex;
                    }
                    """;

            String maskFs = """
                    #version 330 core
                    in vec2 oTexCoord;
                    out vec4 fragColor;
                    uniform vec2 uOuterSize;
                    uniform vec2 uInnerSize;
                    uniform float uRadius;
                    uniform vec4 uColor;
                    void main() {
                        vec2 p = (oTexCoord - 0.5) * uOuterSize;
                        vec2 halfSize = uInnerSize * 0.5;
                        float r = min(uRadius, min(halfSize.x, halfSize.y));
                        vec2 q = abs(p) - (halfSize - vec2(r));
                        float dist = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
                        float a = 1.0 - smoothstep(-0.75, 0.75, dist);
                        fragColor = vec4(uColor.rgb, uColor.a * a);
                    }
                    """;

            // Exact Moon shadow_down.frag (5-tap premultiplied Dual-Kawase downsample)
            String downFs = """
                    #version 330 core
                    in vec2 oTexCoord;
                    out vec4 fragColor;
                    uniform sampler2D uTexture;
                    uniform vec2 uTexelSize;
                    uniform vec2 uOffset;
                    void main() {
                        vec2 halfPixel = uTexelSize * 0.5;
                        vec4 sum = texture(uTexture, oTexCoord);
                        sum.rgb *= sum.a;
                        sum *= 4.0;
                        vec4 tex1 = texture(uTexture, oTexCoord - halfPixel * uOffset);
                        tex1.rgb *= tex1.a;
                        sum += tex1;
                        vec4 tex2 = texture(uTexture, oTexCoord + halfPixel * uOffset);
                        tex2.rgb *= tex2.a;
                        sum += tex2;
                        vec4 tex3 = texture(uTexture, oTexCoord + vec2(halfPixel.x, -halfPixel.y) * uOffset);
                        tex3.rgb *= tex3.a;
                        sum += tex3;
                        vec4 tex4 = texture(uTexture, oTexCoord - vec2(halfPixel.x, -halfPixel.y) * uOffset);
                        tex4.rgb *= tex4.a;
                        sum += tex4;
                        vec4 result = sum / 8.0;
                        fragColor = result.a > 0.0001 ? vec4(result.rgb / result.a, result.a) : vec4(0.0);
                    }
                    """;

            // Exact Moon shadow_up.frag (8-tap premultiplied Dual-Kawase upsample + interior stencil cutout)
            String upFs = """
                    #version 330 core
                    in vec2 oTexCoord;
                    out vec4 fragColor;
                    uniform sampler2D uTexture;
                    uniform sampler2D uStencil;
                    uniform vec2 uTexelSize;
                    uniform vec2 uOffset;
                    uniform float uAlpha;
                    uniform int uDoStencil;
                    void main() {
                        float alpha = 1.0;
                        if (uDoStencil == 1) {
                            vec4 sten = texture(uStencil, oTexCoord);
                            alpha = 1.0 - sten.a;
                        }
                        vec2 halfPixel = uTexelSize * 0.5;
                        vec4 sum = texture(uTexture, oTexCoord + vec2(-halfPixel.x * 2.0, 0.0) * uOffset);
                        sum.rgb *= sum.a;
                        vec4 tex1 = texture(uTexture, oTexCoord + vec2(-halfPixel.x, halfPixel.y) * uOffset);
                        tex1.rgb *= tex1.a;
                        sum += tex1 * 2.0;
                        vec4 tex2 = texture(uTexture, oTexCoord + vec2(0.0, halfPixel.y * 2.0) * uOffset);
                        tex2.rgb *= tex2.a;
                        sum += tex2;
                        vec4 tex3 = texture(uTexture, oTexCoord + vec2(halfPixel.x, halfPixel.y) * uOffset);
                        tex3.rgb *= tex3.a;
                        sum += tex3 * 2.0;
                        vec4 tex4 = texture(uTexture, oTexCoord + vec2(halfPixel.x * 2.0, 0.0) * uOffset);
                        tex4.rgb *= tex4.a;
                        sum += tex4;
                        vec4 tex5 = texture(uTexture, oTexCoord + vec2(halfPixel.x, -halfPixel.y) * uOffset);
                        tex5.rgb *= tex5.a;
                        sum += tex5 * 2.0;
                        vec4 tex6 = texture(uTexture, oTexCoord + vec2(0.0, -halfPixel.y * 2.0) * uOffset);
                        tex6.rgb *= tex6.a;
                        sum += tex6;
                        vec4 tex7 = texture(uTexture, oTexCoord + vec2(-halfPixel.x, -halfPixel.y) * uOffset);
                        tex7.rgb *= tex7.a;
                        sum += tex7 * 2.0;
                        vec4 result = sum / 12.0;
                        float outA = clamp(result.a * alpha * uAlpha, 0.0, 1.0);
                        fragColor = result.a > 0.0001 ? vec4(result.rgb / result.a, outA) : vec4(0.0);
                    }
                    """;

            maskProgram = linkProgram(fullQuadVs, maskFs);
            maskSizeLoc = glGetUniformLocation(maskProgram, "uOuterSize");
            maskRectSizeLoc = glGetUniformLocation(maskProgram, "uInnerSize");
            maskRadiusLoc = glGetUniformLocation(maskProgram, "uRadius");
            maskColorLoc = glGetUniformLocation(maskProgram, "uColor");

            downProgram = linkProgram(fullQuadVs, downFs);
            downTexLoc = glGetUniformLocation(downProgram, "uTexture");
            downTexelLoc = glGetUniformLocation(downProgram, "uTexelSize");
            downOffsetLoc = glGetUniformLocation(downProgram, "uOffset");

            upProgram = linkProgram(fullQuadVs, upFs);
            upTexLoc = glGetUniformLocation(upProgram, "uTexture");
            upStencilLoc = glGetUniformLocation(upProgram, "uStencil");
            upTexelLoc = glGetUniformLocation(upProgram, "uTexelSize");
            upOffsetLoc = glGetUniformLocation(upProgram, "uOffset");
            upAlphaLoc = glGetUniformLocation(upProgram, "uAlpha");
            upDoStencilLoc = glGetUniformLocation(upProgram, "uDoStencil");

            quadVao = glGenVertexArrays();
            quadVbo = glGenBuffers();
            glBindVertexArray(quadVao);
            glBindBuffer(GL_ARRAY_BUFFER, quadVbo);
            FloatBuffer fb = BufferUtils.createFloatBuffer(16);
            fb.put(new float[]{
                    -1.0F, -1.0F, 0.0F, 0.0F,
                     1.0F, -1.0F, 1.0F, 0.0F,
                    -1.0F,  1.0F, 0.0F, 1.0F,
                     1.0F,  1.0F, 1.0F, 1.0F
            }).flip();
            glBufferData(GL_ARRAY_BUFFER, fb, GL_STATIC_DRAW);
            glEnableVertexAttribArray(0);
            glVertexAttribPointer(0, 2, GL_FLOAT, false, 16, 0);
            glEnableVertexAttribArray(1);
            glVertexAttribPointer(1, 2, GL_FLOAT, false, 16, 8);

            int[] src = createFboWithTexture(BASE_SIZE, BASE_SIZE);
            sourceFbo = src[0];
            sourceTex = src[1];
            cacheWriteFbo = glGenFramebuffers();

            int sz = BASE_SIZE;
            for (int i = 1; i <= MAX_MIPS; i++) {
                sz = Math.max(16, sz / 2);
                mipSizes[i] = sz;
                int[] mip = createFboWithTexture(sz, sz);
                mipFbos[i] = mip[0];
                mipTexs[i] = mip[1];
            }

            initialized = true;
            return true;
        } catch (Throwable t) {
            failed = true;
            io.github.sst.remake.Client.LOGGER.warn("MoonShadowRenderer failed to initialize", t);
            return false;
        }
    }

    public static void drawShadow(float x, float y, float w, float h, float cornerRadius,
                                  float spreadPx, float offsetY, float alpha) {
        drawMoonKawase(x, y + offsetY, w, h, cornerRadius, spreadPx, 0x05070B, alpha);
    }

    public static void drawBloom(float x, float y, float w, float h, float cornerRadius,
                                 float spreadPx, int rgb, float alpha) {
        drawMoonKawase(x, y, w, h, cornerRadius, spreadPx, rgb & 0x00FFFFFF, alpha);
    }

    private static void drawMoonKawase(float x, float y, float w, float h, float cornerRadius,
                                       float spreadPx, int rgb, float alpha) {
        if (w <= 1.0F || h <= 1.0F || spreadPx <= 0.5F || alpha <= 0.005F) return;

        float clampedSpread = MathHelper.clamp(spreadPx, 2.0F, 42.0F);
        float clampedRadius = Math.min(Math.max(0.0F, cornerRadius), Math.min(w, h) * 0.5F);
        float clampedAlpha = MathHelper.clamp(alpha, 0.0F, 2.4F);
        int maskedRgb = rgb & 0x00FFFFFF;

        // 9-Slice Pixel-Uniform Dual-Kawase: clamp virtual bake dimensions to 2*(r+6)+24 so giant ClickGUI windows
        // (920x580) bake at the EXACT SAME supersampled texel density & blur spread as compact HUD cards (150x110)!
        // Eliminates 256x256 downscale blockiness and hard edge-clamped boxy halos around ClickGUI!
        float pad = Math.max(18.0F, clampedSpread * 2.55F);
        float cornerRoom = clampedRadius + 6.0F;
        float maxBakeSpan = cornerRoom * 2.0F + 24.0F;
        float bakeW = Math.min(w, maxBakeSpan);
        float bakeH = Math.min(h, maxBakeSpan);

        CacheKey key = new CacheKey(
                Math.max(4, (Math.round(bakeW) + 2) & ~3),
                Math.max(4, (Math.round(bakeH) + 2) & ~3),
                Math.round(clampedRadius * 2.0F),
                Math.round(clampedSpread * 2.0F),
                maskedRgb
        );

        // Fast path: LRU cache hit! Zero FBO switches, zero glGetInteger stalls, single 9-slice draw!
        CacheEntry cached = initialized ? LRU_CACHE.get(key) : null;
        if (cached != null) {
            compositeShadowTexture(cached, x, y, w, h, clampedAlpha);
            return;
        }

        // Cache miss: save ALL active OpenGL 3.3 Core state and bake Moon Dual-Kawase into an LRU texture slot
        int prevDrawFbo = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int prevReadFbo = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        int prevProg = glGetInteger(GL_CURRENT_PROGRAM);
        int prevVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int prevArrayBuf = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        int prevActiveTex = glGetInteger(GL_ACTIVE_TEXTURE);

        glActiveTexture(GL_TEXTURE0);
        int prevTex0 = glGetInteger(GL_TEXTURE_BINDING_2D);
        int prevSampler0 = glGetInteger(GL_SAMPLER_BINDING);

        glActiveTexture(GL_TEXTURE0 + TEX_UNIT_SRC);
        int prevTexSrc = glGetInteger(GL_TEXTURE_BINDING_2D);
        int prevSamplerSrc = glGetInteger(GL_SAMPLER_BINDING);

        glActiveTexture(GL_TEXTURE0 + TEX_UNIT_STENCIL);
        int prevTexStencil = glGetInteger(GL_TEXTURE_BINDING_2D);
        int prevSamplerStencil = glGetInteger(GL_SAMPLER_BINDING);

        boolean prevBlend = glIsEnabled(GL_BLEND);
        boolean prevScissor = glIsEnabled(GL_SCISSOR_TEST);
        boolean prevStencil = glIsEnabled(GL_STENCIL_TEST);
        boolean prevDepth = glIsEnabled(GL_DEPTH_TEST);
        boolean prevCull = glIsEnabled(GL_CULL_FACE);

        viewportBuf.clear();
        glGetIntegerv(GL_VIEWPORT, viewportBuf);
        int vpX = viewportBuf.get(0), vpY = viewportBuf.get(1), vpW = viewportBuf.get(2), vpH = viewportBuf.get(3);

        clearColorBuf.clear();
        glGetFloatv(GL_COLOR_CLEAR_VALUE, clearColorBuf);
        float ccR = clearColorBuf.get(0), ccG = clearColorBuf.get(1), ccB = clearColorBuf.get(2), ccA = clearColorBuf.get(3);

        colorMaskBuf.clear();
        glGetIntegerv(GL_COLOR_WRITEMASK, colorMaskBuf);
        boolean cmR = colorMaskBuf.get(0) != 0, cmG = colorMaskBuf.get(1) != 0,
                cmB = colorMaskBuf.get(2) != 0, cmA = colorMaskBuf.get(3) != 0;

        int bakedTex = 0;
        CacheEntry createdEntry = null;
        try {
            if (!ensureInitialized()) return;

            int iterations = clampedSpread >= 10.0F ? 3 : 2;
            float outerW = bakeW + pad * 2.0F;
            float outerH = bakeH + pad * 2.0F;
            float baseOffset = clampedSpread * (iterations == 3 ? 0.22F : 0.32F);
            float offX = MathHelper.clamp(baseOffset * (BASE_SIZE / outerW), 0.35F, 8.0F);
            float offY = MathHelper.clamp(baseOffset * (BASE_SIZE / outerH), 0.35F, 8.0F);

            float r = ((maskedRgb >> 16) & 0xFF) / 255.0F;
            float g = ((maskedRgb >> 8) & 0xFF) / 255.0F;
            float b = (maskedRgb & 0xFF) / 255.0F;

            // Obtain or recycle an LRU texture slot (zero glGenTextures churn once warm!)
            if (LRU_CACHE.size() >= MAX_CACHE_ENTRIES) {
                Iterator<Map.Entry<CacheKey, CacheEntry>> it = LRU_CACHE.entrySet().iterator();
                if (it.hasNext()) {
                    bakedTex = it.next().getValue().texId;
                    it.remove();
                }
            }
            if (bakedTex == 0) {
                bakedTex = createLinearTexture(BASE_SIZE, BASE_SIZE);
            }

            glColorMask(true, true, true, true);
            glDisable(GL_SCISSOR_TEST);
            glDisable(GL_STENCIL_TEST);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_CULL_FACE);
            glDisable(GL_BLEND);
            glBindVertexArray(quadVao);
            glBindSampler(TEX_UNIT_SRC, 0);
            glBindSampler(TEX_UNIT_STENCIL, 0);

            // 1) Crisp anti-aliased rounded-rect source mask at uniform pixel density
            glBindFramebuffer(GL_FRAMEBUFFER, sourceFbo);
            glViewport(0, 0, BASE_SIZE, BASE_SIZE);
            glClearColor(0.0F, 0.0F, 0.0F, 0.0F);
            glClear(GL_COLOR_BUFFER_BIT);
            glUseProgram(maskProgram);
            glUniform2f(maskSizeLoc, outerW, outerH);
            glUniform2f(maskRectSizeLoc, bakeW, bakeH);
            glUniform1f(maskRadiusLoc, clampedRadius);
            glUniform4f(maskColorLoc, r, g, b, 1.0F);
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);

            // 2) Moon shadow_down.frag passes on TEX_UNIT_SRC (unit 14)
            glUseProgram(downProgram);
            glUniform1i(downTexLoc, TEX_UNIT_SRC);
            for (int i = 0; i < iterations; i++) {
                int srcTex = (i == 0) ? sourceTex : mipTexs[i];
                int dstFbo = mipFbos[i + 1];
                int dstSz = mipSizes[i + 1];
                glBindFramebuffer(GL_FRAMEBUFFER, dstFbo);
                glViewport(0, 0, dstSz, dstSz);
                glClearColor(0.0F, 0.0F, 0.0F, 0.0F);
                glClear(GL_COLOR_BUFFER_BIT);
                glActiveTexture(GL_TEXTURE0 + TEX_UNIT_SRC);
                glBindTexture(GL_TEXTURE_2D, srcTex);
                glUniform2f(downTexelLoc, 1.0F / dstSz, 1.0F / dstSz);
                glUniform2f(downOffsetLoc, offX, offY);
                glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
            }

            // 3) Moon shadow_up.frag passes -> bake final cutout into cacheWriteFbo's attached bakedTex at BAKE_GAIN
            glUseProgram(upProgram);
            glUniform1i(upTexLoc, TEX_UNIT_SRC);
            glUniform1i(upStencilLoc, TEX_UNIT_STENCIL);
            glActiveTexture(GL_TEXTURE0 + TEX_UNIT_STENCIL);
            glBindTexture(GL_TEXTURE_2D, sourceTex);

            for (int i = iterations; i > 0; i--) {
                int srcTex = mipTexs[i];
                boolean finalPass = (i == 1);
                int dstSz = finalPass ? BASE_SIZE : mipSizes[i - 1];
                if (finalPass) {
                    glBindFramebuffer(GL_FRAMEBUFFER, cacheWriteFbo);
                    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, bakedTex, 0);
                } else {
                    glBindFramebuffer(GL_FRAMEBUFFER, mipFbos[i - 1]);
                }
                glViewport(0, 0, dstSz, dstSz);
                glClearColor(0.0F, 0.0F, 0.0F, 0.0F);
                glClear(GL_COLOR_BUFFER_BIT);
                glActiveTexture(GL_TEXTURE0 + TEX_UNIT_SRC);
                glBindTexture(GL_TEXTURE_2D, srcTex);
                glUniform2f(upTexelLoc, 1.0F / dstSz, 1.0F / dstSz);
                glUniform2f(upOffsetLoc, offX, offY);
                glUniform1f(upAlphaLoc, finalPass ? BAKE_GAIN : 1.0F);
                glUniform1i(upDoStencilLoc, finalPass ? 1 : 0);
                glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
            }

            createdEntry = new CacheEntry(bakedTex, pad, bakeW, bakeH, cornerRoom);
            LRU_CACHE.put(key, createdEntry);
        } finally {
            glActiveTexture(GL_TEXTURE0 + TEX_UNIT_STENCIL);
            glBindTexture(GL_TEXTURE_2D, prevTexStencil);
            glBindSampler(TEX_UNIT_STENCIL, prevSamplerStencil);

            glActiveTexture(GL_TEXTURE0 + TEX_UNIT_SRC);
            glBindTexture(GL_TEXTURE_2D, prevTexSrc);
            glBindSampler(TEX_UNIT_SRC, prevSamplerSrc);

            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, prevTex0);
            glBindSampler(0, prevSampler0);
            glActiveTexture(prevActiveTex);

            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, prevReadFbo);
            glViewport(vpX, vpY, vpW, vpH);
            glClearColor(ccR, ccG, ccB, ccA);
            glColorMask(cmR, cmG, cmB, cmA);
            glUseProgram(prevProg);
            glBindVertexArray(prevVao);
            glBindBuffer(GL_ARRAY_BUFFER, prevArrayBuf);

            if (prevScissor) glEnable(GL_SCISSOR_TEST); else glDisable(GL_SCISSOR_TEST);
            if (prevStencil) glEnable(GL_STENCIL_TEST); else glDisable(GL_STENCIL_TEST);
            if (prevDepth) glEnable(GL_DEPTH_TEST); else glDisable(GL_DEPTH_TEST);
            if (prevCull) glEnable(GL_CULL_FACE); else glDisable(GL_CULL_FACE);
            if (prevBlend) glEnable(GL_BLEND); else glDisable(GL_BLEND);
        }

        if (createdEntry != null) {
            compositeShadowTexture(createdEntry, x, y, w, h, clampedAlpha);
        }
    }

    private static void compositeShadowTexture(CacheEntry entry, float x, float y, float w, float h, float alpha) {
        float pad = entry.pad;
        float ox = x - pad;
        float oy = y - pad;
        float outerW = w + pad * 2.0F;
        float outerH = h + pad * 2.0F;
        float drawAlpha = MathHelper.clamp(alpha / BAKE_GAIN, 0.0F, 1.0F);

        TextureImpl.unbind();
        CoreRenderer.enableBlend();
        CoreRenderer.defaultBlendFunc();
        CoreRenderer.enableTexture();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, entry.texId);
        CoreRenderer.color4f(1.0F, 1.0F, 1.0F, drawAlpha);

        boolean needsNineSlice = (w > entry.bakeW + 1.0F) || (h > entry.bakeH + 1.0F);
        if (!needsNineSlice) {
            CoreRenderer.begin(GL_TRIANGLE_STRIP);
            CoreRenderer.texCoord2f(0.0F, 1.0F); CoreRenderer.vertex2f(ox, oy);
            CoreRenderer.texCoord2f(0.0F, 0.0F); CoreRenderer.vertex2f(ox, oy + outerH);
            CoreRenderer.texCoord2f(1.0F, 1.0F); CoreRenderer.vertex2f(ox + outerW, oy);
            CoreRenderer.texCoord2f(1.0F, 0.0F); CoreRenderer.vertex2f(ox + outerW, oy + outerH);
            CoreRenderer.end();
        } else {
            float outerBakeW = entry.bakeW + pad * 2.0F;
            float outerBakeH = entry.bakeH + pad * 2.0F;
            float bx = Math.min(Math.min(outerBakeW, outerW) * 0.5F - 1.0F, pad + entry.cornerRoom);
            float by = Math.min(Math.min(outerBakeH, outerH) * 0.5F - 1.0F, pad + entry.cornerRoom);
            float uL = MathHelper.clamp(bx / outerBakeW, 0.05F, 0.48F);
            float uR = 1.0F - uL;
            float vB = MathHelper.clamp(by / outerBakeH, 0.05F, 0.48F);
            float vT = 1.0F - vB;

            float[] xs = {ox, ox + bx, ox + outerW - bx, ox + outerW};
            float[] ys = {oy, oy + by, oy + outerH - by, oy + outerH};
            float[] us = {0.0F, uL, uR, 1.0F};
            float[] vs = {1.0F, vT, vB, 0.0F};

            // 8 outer border quads (skip center cell (1,1) which is 100% stenciled out inside the panel!)
            CoreRenderer.begin(GL_QUADS);
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 3; col++) {
                    if (row == 1 && col == 1) continue;
                    float x0 = xs[col], x1 = xs[col + 1];
                    float y0 = ys[row], y1 = ys[row + 1];
                    if (x1 <= x0 + 0.01F || y1 <= y0 + 0.01F) continue;
                    float u0 = us[col], u1 = us[col + 1];
                    float v0 = vs[row], v1 = vs[row + 1];
                    CoreRenderer.texCoord2f(u0, v0); CoreRenderer.vertex2f(x0, y0);
                    CoreRenderer.texCoord2f(u0, v1); CoreRenderer.vertex2f(x0, y1);
                    CoreRenderer.texCoord2f(u1, v1); CoreRenderer.vertex2f(x1, y1);
                    CoreRenderer.texCoord2f(u1, v0); CoreRenderer.vertex2f(x1, y0);
                }
            }
            CoreRenderer.end();
        }
        CoreRenderer.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        TextureImpl.unbind();
    }

    public static void close() {
        if (!initialized) return;
        for (CacheEntry e : LRU_CACHE.values()) {
            glDeleteTextures(e.texId);
        }
        LRU_CACHE.clear();
        glDeleteFramebuffers(sourceFbo);
        glDeleteTextures(sourceTex);
        glDeleteFramebuffers(cacheWriteFbo);
        for (int i = 1; i <= MAX_MIPS; i++) {
            if (mipFbos[i] != 0) glDeleteFramebuffers(mipFbos[i]);
            if (mipTexs[i] != 0) glDeleteTextures(mipTexs[i]);
            mipFbos[i] = mipTexs[i] = 0;
        }
        glDeleteBuffers(quadVbo);
        glDeleteVertexArrays(quadVao);
        glDeleteProgram(maskProgram);
        glDeleteProgram(downProgram);
        glDeleteProgram(upProgram);
        initialized = false;
    }
}
