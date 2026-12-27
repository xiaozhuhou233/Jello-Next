package io.github.sst.remake.util.porting;

import io.github.sst.remake.Client;
import io.github.sst.remake.event.impl.game.render.*;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.shader.ShaderUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.SplashOverlay;
import net.minecraft.client.render.fog.FogRenderer;
import net.minecraft.client.texture.GlTexture;
import net.minecraft.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.system.MemoryUtil;
import org.newdawn.slick.opengl.texture.TextureImpl;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import static org.lwjgl.opengl.GL33C.*;

/** Core-profile drawing pass for the Jello widget API. All GL work runs on the render thread. */
public class CoreRenderer {
    private static final int VBO_RING_BYTES = 4 * 1024 * 1024; // 4 MB ring buffer (~116k vertices before orphan)
    private static int vboRingOffset = 0;

    static final Matrix4fStack model = new Matrix4fStack(256);
    private static final Matrix4f projection = new Matrix4f();
    private static final Matrix4f transform = new Matrix4f();
    private static final Matrix4f worldViewProj = new Matrix4f();
    private static boolean hasWorldMatrix;
    private static double camX, camY, camZ;
    private static final float[] uniform = new float[16];
    private static final FloatBuffer vertices = BufferUtils.createFloatBuffer(9 * 65536);
    private static int vao, buffer, program, matrixLocation, modeLocation, radiusLocation;
    private static int smokeTimeLocation, smokeSizeLocation, smokeColorALocation, smokeColorBLocation, smokeColorCLocation;
    private static int fluidStyleLocation, textSafeRectLocation;
    private static int rectSizeLocation, cornerRadiusLocation, outlineWidthLocation, viewportPxLocation, borderColorLocation, panelAlphaLocation;
    private static int frame, stencil, background, width, height, attachedColorTexId;
    private static int blurHalfFbo, blurHalfTex, blurQuarterFbo, blurQuarterTex;
    private static int blurHalfW, blurHalfH, blurQuarterW, blurQuarterH;
    private static int worldPreviewFbo, worldPreviewTex, worldPreviewW, worldPreviewH;
    private static boolean worldPreviewValid;
    public static volatile boolean requestWorldPreviewCapture = false;
    private static float cachedBlurRadius = -1.0F;
    public static volatile boolean benchSkipJelloRender = false;
    private static volatile double avgRenderFrameUs = 0.0;
    private static volatile double avgWorldOverlayUs = 0.0;

    public static double getAvgRenderFrameUs() { return avgRenderFrameUs; }
    public static double getAvgWorldOverlayUs() { return avgWorldOverlayUs; }
    private static int primitive, count;
    private static float red, green, blue, alpha, u, v;
    private static boolean texture, hasBlur, world;
    private static MinecraftClient activeMc;
    private static DrawContext items;
    private static boolean hasItems;
    private static boolean allowItems;

    // Reusable scratch buffers (zero per-frame heap allocations inside SavedState!)
    private static final java.nio.IntBuffer SCRATCH_VP = BufferUtils.createIntBuffer(4);
    private static final java.nio.IntBuffer SCRATCH_SCISSOR = BufferUtils.createIntBuffer(4);

    private static int shader(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) throw new IllegalStateException(glGetShaderInfoLog(shader));
        return shader;
    }

    private static void init() {
        int vs = shader(GL_VERTEX_SHADER, """
                #version 330 core
                layout(location=0) in vec3 pos;
                layout(location=1) in vec2 uv;
                layout(location=2) in vec4 color;
                uniform mat4 transform;
                out vec2 tex;
                out vec4 tint;
                void main() {
                    gl_Position = transform * vec4(pos,1);
                    tex = uv;
                    tint = color;
                }
                """);
        int fs = shader(GL_FRAGMENT_SHADER, """
                #version 330 core
                in vec2 tex;
                in vec4 tint;
                uniform sampler2D image;
                uniform int mode;
                uniform float radius;
                uniform float uSmokeTime;
                uniform vec2 uSmokeSize;
                uniform vec3 uSmokeA;
                uniform vec3 uSmokeB;
                uniform vec3 uSmokeC;
                uniform int uFluidStyle;
                uniform vec4 uTextSafeRect;
                uniform vec2 uRectSize;
                uniform float uCornerRadius;
                uniform float uOutlineWidth;
                uniform vec2 uViewportPx;
                uniform vec4 uBorderColor;
                uniform float uPanelAlpha;
                out vec4 pixel;

                float roundedBoxSDF(vec2 uv, vec2 sz, float rad) {
                    vec2 p = (uv - 0.5) * sz;
                    float r = min(max(0.0, rad), min(sz.x, sz.y) * 0.5);
                    vec2 q = abs(p) - (sz * 0.5 - vec2(r));
                    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
                }

                float hash21(vec2 p) {
                    p = fract(p * vec2(123.34, 456.21));
                    p += dot(p, p + 45.32);
                    return fract(p.x * p.y);
                }

                float vnoise(vec2 p) {
                    vec2 i = floor(p);
                    vec2 f = fract(p);
                    f = f * f * (3.0 - 2.0 * f);
                    float a = hash21(i);
                    float b = hash21(i + vec2(1.0, 0.0));
                    float c = hash21(i + vec2(0.0, 1.0));
                    float d = hash21(i + vec2(1.0, 1.0));
                    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
                }

                float fbm(vec2 p) {
                    float v = 0.0;
                    float a = 0.55;
                    mat2 rot = mat2(0.80, 0.60, -0.60, 0.80);
                    for (int i = 0; i < 3; i++) {
                        v += a * vnoise(p);
                        p = rot * p * 1.95 + vec2(17.3, 9.2);
                        a *= 0.48;
                    }
                    return v;
                }

                void main() {
                    pixel = tint;
                    if (mode == 1) pixel *= texture(image, tex);
                    if (mode == 2) {
                        // Fast 5-tap Dual-Kawase blur kernel (runs once per frame at 1/2 & 1/4 res instead of 25-tap per widget)
                        vec2 hp = radius / vec2(textureSize(image, 0));
                        vec4 c = texture(image, tex) * 4.0;
                        c += texture(image, tex + vec2(-hp.x, -hp.y));
                        c += texture(image, tex + vec2( hp.x, -hp.y));
                        c += texture(image, tex + vec2(-hp.x,  hp.y));
                        c += texture(image, tex + vec2( hp.x,  hp.y));
                        pixel = vec4(c.rgb * 0.125, 1.0);
                    }
                    if (mode == 3) {
                        // Multi-style procedural GPU fluid materials (0=Smoke, 1=Aurora Silk, 2=Liquid Marble, 3=Caustic Water, 4=Velvet Mist)
                        vec2 p = vec2(tex.x * uSmokeSize.x, tex.y * uSmokeSize.y) / 34.0;
                        float t = uSmokeTime * 0.72;
                        float wisp = 0.5;
                        float crest = 0.5;

                        if (uFluidStyle == 1) {
                            // Aurora Silk: flowing diagonal iridescent silk curtains & luminous folds
                            vec2 ap = vec2(p.x * 0.78 - p.y * 0.42, p.y * 1.15 + p.x * 0.25);
                            float drift = fbm(ap * 0.95 + vec2(t * 0.35, -t * 0.20));
                            float fold1 = 0.5 + 0.5 * sin(ap.x * 2.85 + drift * 4.2 - t * 0.95);
                            float fold2 = 0.5 + 0.5 * sin(ap.x * 5.20 - ap.y * 2.10 + drift * 3.4 + t * 0.70);
                            float silk = pow(clamp(fold1 * 0.65 + fold2 * 0.45, 0.0, 1.0), 1.35);
                            wisp = clamp(drift * 0.42 + silk * 0.66, 0.0, 1.0);
                            crest = clamp(pow(silk, 1.65) * 0.82 + fold2 * 0.26, 0.0, 1.0);
                        } else if (uFluidStyle == 2) {
                            // Liquid Marble: organic swirling onyx/marble veins with creamy highlight streaks
                            vec2 mp = p * 0.92;
                            float n1 = fbm(mp + vec2(t * 0.24, -t * 0.16));
                            float n2 = fbm(mp * 1.65 + vec2(n1 * 2.4 - t * 0.20, n1 * 1.8 + t * 0.14));
                            float wave = sin(mp.x * 2.35 + mp.y * 1.45 + 5.2 * n2 + t * 0.42);
                            float vein = 1.0 - abs(wave);
                            wisp = clamp(0.25 + 0.55 * n1 + 0.32 * smoothstep(0.15, 0.90, vein), 0.0, 1.0);
                            crest = clamp(pow(clamp(vein, 0.0, 1.0), 3.2) * 0.92 + n2 * 0.22, 0.0, 1.0);
                        } else if (uFluidStyle == 3) {
                            // Caustic Water: shimmering optical water refraction web
                            vec2 cp = p * 1.25;
                            float a = sin(cp.x * 2.2 + t * 0.85 + fbm(cp + vec2(t * 0.25, 0.0)) * 3.0);
                            float b = sin(cp.y * 2.5 - t * 0.72 + fbm(cp * 1.2 - vec2(0.0, t * 0.28)) * 3.0);
                            float c = sin((cp.x - cp.y) * 1.85 + t * 0.62 + fbm(cp * 0.9 + vec2(3.1, t * 0.22)) * 2.6);
                            float ridge = 1.0 - min(abs(a + b) * 0.55, abs(b - c) * 0.55);
                            float caustic = pow(clamp(ridge, 0.0, 1.0), 2.4);
                            float bed = fbm(cp * 0.85 + vec2(-t * 0.18, t * 0.16));
                            wisp = clamp(bed * 0.58 + caustic * 0.55, 0.0, 1.0);
                            crest = clamp(caustic * 0.95 + bed * 0.18, 0.0, 1.0);
                        } else if (uFluidStyle == 4) {
                            // Velvet Mist: calm pearlescent clouds & slow silky directional gleam
                            vec2 vp = p * 0.68;
                            float cloud = fbm(vp + vec2(t * 0.22, -t * 0.12));
                            float cloud2 = fbm(vp * 1.35 + vec2(5.2 - t * 0.16, 2.4 + t * 0.15));
                            float sheen = 0.5 + 0.5 * sin((tex.x * 1.4 - tex.y * 0.8) * 3.14159 - t * 0.55 + cloud * 2.2);
                            wisp = clamp(smoothstep(0.18, 0.84, cloud * 0.62 + cloud2 * 0.38), 0.0, 1.0);
                            crest = clamp(wisp * 0.56 + pow(sheen, 2.0) * 0.42, 0.0, 1.0);
                        } else {
                            // Smoke (default): domain-warped volumetric smoke plumes & curling mist ribbons
                            vec2 q = vec2(
                                fbm(p + vec2(t * 0.44, -t * 0.18)),
                                fbm(p + vec2(4.7 - t * 0.30, 1.9 + t * 0.24))
                            );
                            vec2 r = vec2(
                                fbm(p + 2.45 * q + vec2(1.4 + t * 0.36, 8.6 - t * 0.22)),
                                fbm(p + 2.45 * q + vec2(7.9 - t * 0.28, 2.5 + t * 0.28))
                            );
                            float f = fbm(p + 2.20 * r);
                            float plume = smoothstep(0.22, 0.78, f);
                            float ribbon = pow(clamp(1.0 - abs(r.x - r.y) * 2.35, 0.0, 1.0), 1.65);
                            wisp = clamp(plume * 0.68 + ribbon * 0.50, 0.0, 1.0);
                            crest = clamp(wisp * 0.76 + ribbon * 0.42, 0.0, 1.0);
                        }

                        // Text-safe highlight modulation: when text occupies uTextSafeRect, gently restrain the bright
                        // mist/highlight crest inside the letter footprint (keeping a subtle 24% wisp for harmony!)
                        // while allowing 100% unconstrained fluid motion outside the text area.
                        float textMask = 0.0;
                        if (uTextSafeRect.z > uTextSafeRect.x && uTextSafeRect.w > uTextSafeRect.y) {
                            vec2 dLo = smoothstep(uTextSafeRect.xy - vec2(0.08, 0.14), uTextSafeRect.xy + vec2(0.04, 0.06), tex);
                            vec2 dHi = 1.0 - smoothstep(uTextSafeRect.zw - vec2(0.04, 0.06), uTextSafeRect.zw + vec2(0.08, 0.14), tex);
                            textMask = dLo.x * dLo.y * dHi.x * dHi.y;
                        }
                        float baseMix = smoothstep(0.06, 0.58, wisp) * mix(1.0, 0.80, textMask);
                        float crestMix = smoothstep(0.42, 0.90, crest) * mix(1.0, 0.24, textMask);
                        vec3 col = mix(uSmokeA, uSmokeB, baseMix);
                        col = mix(col, uSmokeC, crestMix);
                        float outA = tint.a;
                        if (uCornerRadius > 0.01) {
                            float d = roundedBoxSDF(tex, uSmokeSize, uCornerRadius);
                            float aa = max(fwidth(d) * 0.70, 0.55);
                            outA *= (1.0 - smoothstep(-aa, aa, d));
                        }
                        pixel = vec4(col, outA);
                    }
                    if (mode == 4) {
                        // Analytical sub-pixel anti-aliased rounded rectangle (1 quad, zero jagged corners!)
                        float d = roundedBoxSDF(tex, uRectSize, uCornerRadius);
                        float aa = max(fwidth(d) * 0.70, 0.55);
                        float cov = 1.0 - smoothstep(-aa, aa, d);
                        pixel = vec4(tint.rgb, tint.a * cov);
                    }
                    if (mode == 5) {
                        // Analytical AA frosted acrylic glass (shared blur backdrop + translucent fill + subtle inner rim in ONE quad!)
                        float d = roundedBoxSDF(tex, uRectSize, uCornerRadius);
                        float aa = max(fwidth(d) * 0.70, 0.55);
                        float cov = 1.0 - smoothstep(-aa, aa, d);
                        vec3 rgb = tint.rgb;
                        float outA = tint.a * cov;
                        if (uOutlineWidth > 0.5) {
                            vec2 screenUv = clamp(gl_FragCoord.xy / max(uViewportPx, vec2(1.0)), vec2(0.0), vec2(1.0));
                            vec3 blurred = texture(image, screenUv).rgb;
                            rgb = mix(blurred, tint.rgb, tint.a);
                            outA = uPanelAlpha * cov;
                        }
                        if (uBorderColor.a > 0.002) {
                            float innerBand = smoothstep(-1.55, -0.35, d) * cov;
                            rgb = mix(rgb, uBorderColor.rgb, uBorderColor.a * innerBand);
                            outA = max(outA, uBorderColor.a * innerBand * uPanelAlpha);
                        }
                        pixel = vec4(rgb, outA);
                    }
                    if (mode == 6) {
                        // Analytical AA rounded outline stroke (smooth at any thickness!)
                        float d = roundedBoxSDF(tex, uRectSize, uCornerRadius);
                        float aa = max(fwidth(d) * 0.70, 0.55);
                        float halfW = max(0.5, uOutlineWidth * 0.5);
                        float ring = 1.0 - smoothstep(-aa, aa, abs(d + halfW) - halfW);
                        pixel = vec4(tint.rgb, tint.a * ring);
                    }
                    if (mode == 7) {
                        // Analytical AA rounded texture with optional UV crop/flip via uTextSafeRect (zero binary stencil!)
                        float d = roundedBoxSDF(tex, uRectSize, uCornerRadius);
                        float aa = max(fwidth(d) * 0.70, 0.55);
                        float cov = 1.0 - smoothstep(-aa, aa, d);
                        vec2 uv = (abs(uTextSafeRect.z - uTextSafeRect.x) > 0.0001 || abs(uTextSafeRect.w - uTextSafeRect.y) > 0.0001)
                                ? mix(uTextSafeRect.xy, uTextSafeRect.zw, tex)
                                : tex;
                        vec4 sampled = texture(image, uv) * tint;
                        pixel = vec4(sampled.rgb, sampled.a * cov);
                    }
                    if (pixel.a < 0.001) discard;
                }
                """);
        program = glCreateProgram();
        glAttachShader(program, vs);
        glAttachShader(program, fs);
        glLinkProgram(program);
        glDeleteShader(vs);
        glDeleteShader(fs);
        if (glGetProgrami(program, GL_LINK_STATUS) == 0) throw new IllegalStateException(glGetProgramInfoLog(program));
        matrixLocation = glGetUniformLocation(program, "transform");
        modeLocation = glGetUniformLocation(program, "mode");
        radiusLocation = glGetUniformLocation(program, "radius");
        smokeTimeLocation = glGetUniformLocation(program, "uSmokeTime");
        smokeSizeLocation = glGetUniformLocation(program, "uSmokeSize");
        smokeColorALocation = glGetUniformLocation(program, "uSmokeA");
        smokeColorBLocation = glGetUniformLocation(program, "uSmokeB");
        smokeColorCLocation = glGetUniformLocation(program, "uSmokeC");
        fluidStyleLocation = glGetUniformLocation(program, "uFluidStyle");
        textSafeRectLocation = glGetUniformLocation(program, "uTextSafeRect");
        rectSizeLocation = glGetUniformLocation(program, "uRectSize");
        cornerRadiusLocation = glGetUniformLocation(program, "uCornerRadius");
        outlineWidthLocation = glGetUniformLocation(program, "uOutlineWidth");
        viewportPxLocation = glGetUniformLocation(program, "uViewportPx");
        borderColorLocation = glGetUniformLocation(program, "uBorderColor");
        panelAlphaLocation = glGetUniformLocation(program, "uPanelAlpha");
        vao = glGenVertexArrays();
        glBindVertexArray(vao);
        buffer = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, VBO_RING_BYTES, GL_STREAM_DRAW);
        vboRingOffset = 0;
        for (int i = 0; i < 3; ++i) glEnableVertexAttribArray(i);
        glVertexAttribPointer(0,3,GL_FLOAT,false,36,0L);
        glVertexAttribPointer(1,2,GL_FLOAT,false,36,12L);
        glVertexAttribPointer(2,4,GL_FLOAT,false,36,20L);
        frame = glGenFramebuffers();
        stencil = glGenRenderbuffers();
        background = glGenTextures();
        blurHalfFbo = glGenFramebuffers();
        blurHalfTex = glGenTextures();
        blurQuarterFbo = glGenFramebuffers();
        blurQuarterTex = glGenTextures();
    }

    /**
     * Lean zero-allocation GL state saver: eliminates 18+ redundant synchronous glGet* stalls per pass
     * (removes ~1.5-2.5 ms/frame NVIDIA threaded-driver sync overhead!).
     */
    private static final class SavedState implements AutoCloseable {
        final int active = glGetInteger(GL_ACTIVE_TEXTURE), vao = glGetInteger(GL_VERTEX_ARRAY_BINDING),
                buffer = glGetInteger(GL_ARRAY_BUFFER_BINDING), program = glGetInteger(GL_CURRENT_PROGRAM),
                read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING), draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING),
                src = glGetInteger(GL_BLEND_SRC_RGB), dst = glGetInteger(GL_BLEND_DST_RGB),
                srcA = glGetInteger(GL_BLEND_SRC_ALPHA), dstA = glGetInteger(GL_BLEND_DST_ALPHA);
        final int vp0, vp1, vp2, vp3, sc0, sc1, sc2, sc3;
        final boolean enDepth, enCull, enBlend, enStencil, enScissor;
        final int texture, sampler;
        SavedState() {
            enDepth = glIsEnabled(GL_DEPTH_TEST);
            enCull = glIsEnabled(GL_CULL_FACE);
            enBlend = glIsEnabled(GL_BLEND);
            enStencil = glIsEnabled(GL_STENCIL_TEST);
            enScissor = glIsEnabled(GL_SCISSOR_TEST);
            SCRATCH_VP.clear();
            glGetIntegerv(GL_VIEWPORT, SCRATCH_VP);
            vp0 = SCRATCH_VP.get(0); vp1 = SCRATCH_VP.get(1); vp2 = SCRATCH_VP.get(2); vp3 = SCRATCH_VP.get(3);
            SCRATCH_SCISSOR.clear();
            glGetIntegerv(GL_SCISSOR_BOX, SCRATCH_SCISSOR);
            sc0 = SCRATCH_SCISSOR.get(0); sc1 = SCRATCH_SCISSOR.get(1); sc2 = SCRATCH_SCISSOR.get(2); sc3 = SCRATCH_SCISSOR.get(3);
            glActiveTexture(GL_TEXTURE0);
            texture = glGetInteger(GL_TEXTURE_BINDING_2D);
            sampler = glGetInteger(GL_SAMPLER_BINDING);
            glBindSampler(0, 0);
            TextureImpl.unbind();
        }
        public void close() {
            TextureImpl.unbind();
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, texture);
            glBindSampler(0, sampler);
            glActiveTexture(active);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            glUseProgram(program);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, read);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, draw);
            glViewport(vp0, vp1, vp2, vp3);
            glScissor(sc0, sc1, sc2, sc3);
            glBlendFuncSeparate(src, dst, srcA, dstA);
            glColorMask(true, true, true, true);
            glDepthMask(true);
            if (enDepth) glEnable(GL_DEPTH_TEST); else glDisable(GL_DEPTH_TEST);
            if (enCull) glEnable(GL_CULL_FACE); else glDisable(GL_CULL_FACE);
            if (enBlend) glEnable(GL_BLEND); else glDisable(GL_BLEND);
            if (enStencil) glEnable(GL_STENCIL_TEST); else glDisable(GL_STENCIL_TEST);
            if (enScissor) glEnable(GL_SCISSOR_TEST); else glDisable(GL_SCISSOR_TEST);
        }
    }

    private static void prepare(MinecraftClient mc, GlTexture color) {
        if (program == 0) init();
        int w = mc.getFramebuffer().textureWidth, h = mc.getFramebuffer().textureHeight;
        int colorId = color.getGlId();
        glBindFramebuffer(GL_FRAMEBUFFER, frame);
        if (attachedColorTexId != colorId || width != w || height != h) {
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, colorId, 0);
            attachedColorTexId = colorId;
        }
        if (width != w || height != h) {
            width = w;
            height = h;
            glBindRenderbuffer(GL_RENDERBUFFER,stencil);
            glRenderbufferStorage(GL_RENDERBUFFER,GL_DEPTH24_STENCIL8,w,h);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_DEPTH_STENCIL_ATTACHMENT,GL_RENDERBUFFER,stencil);
            glBindTexture(GL_TEXTURE_2D,background);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,0L);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);

            blurHalfW = Math.max(1, w / 2);
            blurHalfH = Math.max(1, h / 2);
            glBindTexture(GL_TEXTURE_2D, blurHalfTex);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, blurHalfW, blurHalfH, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glBindFramebuffer(GL_FRAMEBUFFER, blurHalfFbo);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, blurHalfTex, 0);

            blurQuarterW = Math.max(1, blurHalfW / 2);
            blurQuarterH = Math.max(1, blurHalfH / 2);
            glBindTexture(GL_TEXTURE_2D, blurQuarterTex);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, blurQuarterW, blurQuarterH, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glBindFramebuffer(GL_FRAMEBUFFER, blurQuarterFbo);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, blurQuarterTex, 0);

            glBindFramebuffer(GL_FRAMEBUFFER, frame);
            if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE)
                throw new IllegalStateException("Jello framebuffer is incomplete");
        }
        cachedBlurRadius = -1.0F;
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_SCISSOR_TEST);
        glDisable(GL_STENCIL_TEST);
        glDepthMask(true);
        glViewport(0, 0, w, h);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glUseProgram(program);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        color4f(1, 1, 1, 1);
        texture = true;
        hasBlur = hasItems = false;
        activeMc = mc;
        items = null;
        allowItems = true;
        model.clear().identity();
    }

    private static DrawContext ensureItemsContext() {
        if (!allowItems || activeMc == null) return null;
        if (items == null) {
            items = new DrawContext(activeMc, activeMc.gameRenderer.guiState, 0, 0);
        }
        return items;
    }

    /**
     * Renders 3D world overlays (ESP, Waypoints, TargetESP, etc.) and world-projected 2D overlays
     * (Nametags) before Minecraft's GuiRenderer draws InGameHud and any open GUI screen on top.
     */
    public static void renderWorldOverlays(MinecraftClient mc, float delta) {
        if (benchSkipJelloRender) return;
        if (!(mc.getFramebuffer().getColorAttachment() instanceof GlTexture color)) return;
        if (mc.world == null || mc.player == null || mc.getOverlay() != null) {
            hasWorldMatrix = false;
            worldPreviewValid = false;
            return;
        }
        long t0 = System.nanoTime();
        var bus = Client.BUS;
        boolean has3D = bus.hasSubscribers(RenderLevelEvent.class) || bus.hasSubscribers(Render3DEvent.class);
        boolean hasW2D = bus.hasSubscribers(RenderWorld2DEvent.class);
        if (!has3D && !hasW2D) {
            // Fast path: zero FBO switches & zero glGet* when no 3D/world-2D overlay modules are enabled!
            var game = mc.gameRenderer;
            var camera = game.getCamera();
            var pos = camera.getCameraPos();
            camX = pos.x; camY = pos.y; camZ = pos.z;
            projection.set(game.getBasicProjectionMatrix(game.getFov(camera, delta, true)));
            model.clear().identity().rotate(camera.getRotation().conjugate(new org.joml.Quaternionf()));
            worldViewProj.set(projection).mul(model);
            hasWorldMatrix = true;
            if (requestWorldPreviewCapture) {
                captureWorldPreview(mc, color);
            }
            double us = (System.nanoTime() - t0) / 1000.0;
            avgWorldOverlayUs = avgWorldOverlayUs == 0.0 ? us : (avgWorldOverlayUs * 0.92 + us * 0.08);
            return;
        }
        var game = mc.gameRenderer;
        var window = mc.getWindow();
        if (window.getWidth() <= 0 || window.getHeight() <= 0 || window.hasZeroWidthOrHeight()) return;
        long time = System.nanoTime();
        try (var saved = new SavedState()) {
            prepare(mc, color);
            glClear(GL_DEPTH_BUFFER_BIT);
            if (mc.currentScreen != null) {
                allowItems = false;
            }
            world = true;
            var camera = game.getCamera();
            var pos = camera.getCameraPos();
            camX = pos.x;
            camY = pos.y;
            camZ = pos.z;
            projection.set(game.getBasicProjectionMatrix(game.getFov(camera, delta, true)));
            model.rotate(camera.getRotation().conjugate(new org.joml.Quaternionf()));
            worldViewProj.set(projection).mul(model);
            hasWorldMatrix = true;
            if (has3D) {
                new RenderLevelEvent(delta, time).call();
                new Render3DEvent().call();
            }

            if (hasW2D) {
                world = false;
                model.clear().identity();
                projection.setOrtho(0, window.getScaledWidth(), window.getScaledHeight(), 0, -10000, 10000);
                model.scale((float) window.getScaledWidth() / window.getWidth(),
                        (float) window.getScaledHeight() / window.getHeight(), 1.0f);
                glDisable(GL_DEPTH_TEST);
                glDisable(GL_CULL_FACE);
                glDisable(GL_STENCIL_TEST);
                glEnable(GL_BLEND);
                glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
                new RenderWorld2DEvent().call();
            }
        }
        if (requestWorldPreviewCapture) {
            captureWorldPreview(mc, color);
        }
        items = null;
        allowItems = false;
        hasItems = false;
    }

    /**
     * Captures the live, unblurred, UI-free 3D Minecraft world framebuffer (with Weather, Custom Skybox,
     * FogBlur, FloatingFog, HazeFilter, RainReflections, WhiteDrizzle, LineGlyphs & Monet already rendered live!)
     * into a dedicated preview texture via a single hardware glBlitFramebuffer (~0.03 ms).
     */
    private static void captureWorldPreview(MinecraftClient mc, GlTexture color) {
        if (program == 0) init();
        int srcW = mc.getFramebuffer().textureWidth;
        int srcH = mc.getFramebuffer().textureHeight;
        if (srcW < 2 || srcH < 2) return;
        int dstW = Math.min(1280, srcW);
        int dstH = Math.max(2, Math.round(srcH * (dstW / (float) srcW)));

        int prevRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        int prevDraw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        boolean prevScissor = glIsEnabled(GL_SCISSOR_TEST);
        if (prevScissor) glDisable(GL_SCISSOR_TEST);

        if (worldPreviewFbo == 0) {
            worldPreviewFbo = glGenFramebuffers();
            worldPreviewTex = glGenTextures();
        }
        if (worldPreviewW != dstW || worldPreviewH != dstH) {
            int prevTex = glGetInteger(GL_TEXTURE_BINDING_2D);
            worldPreviewW = dstW;
            worldPreviewH = dstH;
            glBindTexture(GL_TEXTURE_2D, worldPreviewTex);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, dstW, dstH, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, worldPreviewFbo);
            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, worldPreviewTex, 0);
            glBindTexture(GL_TEXTURE_2D, prevTex);
        }

        int colorId = color.getGlId();
        glBindFramebuffer(GL_READ_FRAMEBUFFER, frame);
        if (attachedColorTexId != colorId) {
            glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, colorId, 0);
            attachedColorTexId = colorId;
        }
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, worldPreviewFbo);
        glBlitFramebuffer(0, 0, srcW, srcH, 0, 0, dstW, dstH, GL_COLOR_BUFFER_BIT, GL_LINEAR);

        glBindFramebuffer(GL_READ_FRAMEBUFFER, prevRead);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, prevDraw);
        if (prevScissor) glEnable(GL_SCISSOR_TEST);
        worldPreviewValid = true;
    }

    public static boolean hasWorldPreview() {
        return worldPreviewValid && worldPreviewTex != 0 && worldPreviewW > 0 && worldPreviewH > 0;
    }

    public static int getWorldPreviewTexId() {
        return worldPreviewTex;
    }

    public static int getWorldPreviewWidth() {
        return worldPreviewW;
    }

    public static int getWorldPreviewHeight() {
        return worldPreviewH;
    }

    public static void renderFrame(MinecraftClient mc, float delta, boolean tick) {
        if (benchSkipJelloRender) return;
        if (!(mc.getFramebuffer().getColorAttachment() instanceof GlTexture color)) return;
        var game = mc.gameRenderer;
        var window = mc.getWindow();
        long time = System.nanoTime();
        try (var saved = new SavedState()) {
            prepare(mc, color);
            world = false;
            if (mc.world == null || mc.player == null || mc.getOverlay() != null) {
                hasWorldMatrix = false;
            }
            model.clear().identity();
            projection.setOrtho(0, window.getScaledWidth(), window.getScaledHeight(), 0, -10000, 10000);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_CULL_FACE);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            if (mc.getOverlay() instanceof SplashOverlay splash) {
                model.scale(1f / window.getScaleFactor());
                RenderUtils.renderFadeOut(1f, splash.reload.getProgress());
            } else if (mc.getOverlay() == null) {
                if (ShaderUtils.radius > 0 && Client.INSTANCE.screenProcessor.currentScreen != null) drawBlur();
                new Render2DEvent(delta, time, tick).call();
                if (mc.currentScreen != null) new RenderScreenEvent(delta, time, tick).call();
            }
        }
        if (hasItems) game.guiRenderer.render(game.fogRenderer.getFogBuffer(FogRenderer.FogType.NONE));
        items = null;
        double rfUs = (System.nanoTime() - time) / 1000.0;
        avgRenderFrameUs = avgRenderFrameUs == 0.0 ? rfUs : (avgRenderFrameUs * 0.92 + rfUs * 0.08);
        io.github.sst.remake.record.ClientRecorderManager.INSTANCE.captureFrame(
                mc, color.getGlId(), mc.getFramebuffer().textureWidth, mc.getFramebuffer().textureHeight);
    }


    public static float[] projectToWindow(double worldX, double worldY, double worldZ) {
        if (!hasWorldMatrix) return null;
        var win = MinecraftClient.getInstance().getWindow();
        int w = win.getWidth();
        int h = win.getHeight();
        if (w <= 0 || h <= 0) return null;
        Vector4f clip = new Vector4f((float) (worldX - camX), (float) (worldY - camY), (float) (worldZ - camZ), 1.0f);
        worldViewProj.transform(clip);
        if (clip.w <= 0.001f) return null;
        float invW = 1.0f / clip.w;
        float ndcX = clip.x * invW;
        float ndcY = clip.y * invW;
        float ndcZ = clip.z * invW;
        if (ndcZ < -1.0f || ndcZ > 1.0f) return null;
        float winX = (ndcX * 0.5f + 0.5f) * w;
        float winY = (0.5f - ndcY * 0.5f) * h;
        return new float[]{winX, winY, ndcZ};
    }

    public static void drawSkin(net.minecraft.client.render.entity.model.PlayerEntityModel player,
                                net.minecraft.util.Identifier textureId, int x, int y, int w, int h) {
        DrawContext ctx = ensureItemsContext();
        if (ctx == null) return;
        var pos = model.transform(new Vector4f(x,y,0,1));
        int left = Math.round(pos.x), top = Math.round(pos.y);
        int width = Math.round(w * model.m00()), height = Math.round(h * model.m11());
        if (width <= 0 || height <= 0) return;
        var mc = MinecraftClient.getInstance();
        float yaw = (float) (left + width / 2f - mc.mouse.getScaledX(mc.getWindow())) * 0.25f;
        float pitch = (float) (top + height / 2f - mc.mouse.getScaledY(mc.getWindow())) * 0.2f;
        ctx.addPlayerSkin(player,textureId,0.97f * height / 2.125f, Math.clamp(pitch,-35f,35f),
                Math.clamp(yaw,-60f,60f), -1.0625f, left, top, left+width, top+height);
        hasItems = true;
    }

    /** Draws a 64x64 Minecraft player skin face (base + hat layer) inside the active CoreRenderer pass. */
    public static void drawPlayerHead(net.minecraft.util.Identifier skinId, float x, float y, float size,
                                      float headAlpha, float hurtTint) {
        if (skinId == null || size <= 0 || headAlpha <= 0.005f) return;
        var mc = MinecraftClient.getInstance();
        var abstractTex = mc.getTextureManager().getTexture(skinId);
        if (abstractTex == null || !(abstractTex.getGlTexture() instanceof GlTexture glTex)) return;
        int texId = glTex.getGlId();
        if (texId <= 0) return;

        int prevTexId = glGetInteger(GL_TEXTURE_BINDING_2D);
        boolean prevTex = texture;
        boolean prevBlend = glIsEnabled(GL_BLEND);

        TextureImpl.unbind();
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glBindTexture(GL_TEXTURE_2D, texId);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        texture = true;

        float gb = Math.clamp(1.0f - hurtTint * 0.58f, 0.35f, 1.0f);
        color4f(1.0f, gb, gb, headAlpha);

        // Base head face (UV 8..16 / 64)
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(8.0f / 64.0f, 8.0f / 64.0f);   vertex2f(x, y);
        texCoord2f(8.0f / 64.0f, 16.0f / 64.0f);  vertex2f(x, y + size);
        texCoord2f(16.0f / 64.0f, 8.0f / 64.0f);  vertex2f(x + size, y);
        texCoord2f(16.0f / 64.0f, 16.0f / 64.0f); vertex2f(x + size, y + size);
        end();

        // Hat overlay layer (UV 40..48 / 64)
        float pad = size * 0.045f;
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(40.0f / 64.0f, 8.0f / 64.0f);  vertex2f(x - pad, y - pad);
        texCoord2f(40.0f / 64.0f, 16.0f / 64.0f); vertex2f(x - pad, y + size + pad);
        texCoord2f(48.0f / 64.0f, 8.0f / 64.0f);  vertex2f(x + size + pad, y - pad);
        texCoord2f(48.0f / 64.0f, 16.0f / 64.0f); vertex2f(x + size + pad, y + size + pad);
        end();

        color4f(1.0f, 1.0f, 1.0f, 1.0f);
        glBindTexture(GL_TEXTURE_2D, prevTexId);
        TextureImpl.unbind();
        texture = prevTex;
        if (!prevBlend) glDisable(GL_BLEND);
    }

    public static void close() {
        MoonShadowRenderer.close();
        if (program == 0) return;
        glDeleteFramebuffers(frame);
        glDeleteRenderbuffers(stencil);
        glDeleteTextures(background);
        glDeleteFramebuffers(blurHalfFbo);
        glDeleteTextures(blurHalfTex);
        glDeleteFramebuffers(blurQuarterFbo);
        glDeleteTextures(blurQuarterTex);
        if (worldPreviewFbo != 0) glDeleteFramebuffers(worldPreviewFbo);
        if (worldPreviewTex != 0) glDeleteTextures(worldPreviewTex);
        glDeleteBuffers(buffer);
        glDeleteVertexArrays(vao);
        glDeleteProgram(program);
        program = width = height = attachedColorTexId = blurHalfFbo = blurHalfTex = blurQuarterFbo = blurQuarterTex
                = worldPreviewFbo = worldPreviewTex = worldPreviewW = worldPreviewH = 0;
        worldPreviewValid = false;
        requestWorldPreviewCapture = false;
    }

    public static void drawText(String text, float x, float y, int color) {
        DrawContext ctx = ensureItemsContext();
        if (ctx == null) return;
        var pos = model.transform(new Vector4f(x,y,0,1));
        var m = ctx.getMatrices();
        m.pushMatrix().translate(pos.x,pos.y).scale(model.m00(),model.m11());
        ctx.drawTextWithShadow(MinecraftClient.getInstance().textRenderer,text,0,0,color);
        m.popMatrix();
        hasItems = true;
    }

    public static void drawItem(ItemStack stack,int x,int y,int w,int h) {
        DrawContext ctx = ensureItemsContext();
        if (ctx == null || stack.isEmpty()) return;
        var pos = model.transform(new Vector4f(x,y,0,1));
        float sx = model.m00(), sy = model.m11();
        if (world) {
            var win = MinecraftClient.getInstance().getWindow();
            var right = transform.set(projection).mul(model).transformProject(new org.joml.Vector3f(x+w,y+h,0));
            projection.transform(pos);
            if (pos.w <= 0) return;
            pos.x = (1+pos.x/pos.w)*win.getScaledWidth()/2;
            pos.y = (1-pos.y/pos.w)*win.getScaledHeight()/2;
            sx = ((1+right.x)*win.getScaledWidth()/2-pos.x)/w;
            sy = ((1-right.y)*win.getScaledHeight()/2-pos.y)/h;
        }
        var m = ctx.getMatrices();
        m.pushMatrix().translate(pos.x,pos.y).scale(sx*w/16,sy*h/16);
        ctx.drawItem(stack,0,0);
        m.popMatrix();
        hasItems = true;
    }

    public static void requestBlur() {
        // Blur pyramid is built lazily once per frame inside drawBlur() at 1/2 & 1/4 res
    }

    private static void buildSharedBlurPyramid(float blurRad) {
        boolean prevStencil = glIsEnabled(GL_STENCIL_TEST);
        boolean prevScissor = glIsEnabled(GL_SCISSOR_TEST);
        boolean prevBlend = glIsEnabled(GL_BLEND);
        if (prevStencil) glDisable(GL_STENCIL_TEST);
        if (prevScissor) glDisable(GL_SCISSOR_TEST);
        if (prevBlend) glDisable(GL_BLEND);

        // 1) Fast hardware linear downsample main framebuffer -> 1/2 res
        glBindFramebuffer(GL_READ_FRAMEBUFFER, frame);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, blurHalfFbo);
        glBlitFramebuffer(0, 0, width, height, 0, 0, blurHalfW, blurHalfH, GL_COLOR_BUFFER_BIT, GL_LINEAR);

        // 2) Dual-Kawase downsample 1/2 -> 1/4 res
        float offset = Math.max(0.65F, blurRad * 0.22F);
        glBindFramebuffer(GL_FRAMEBUFFER, blurQuarterFbo);
        glViewport(0, 0, blurQuarterW, blurQuarterH);
        glBindTexture(GL_TEXTURE_2D, blurHalfTex);
        glUniform1f(radiusLocation, offset);
        color4f(1.0F, 1.0F, 1.0F, 1.0F);
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(0, 0); vertex2f(-1, -1);
        texCoord2f(1, 0); vertex2f(1, -1);
        texCoord2f(0, 1); vertex2f(-1, 1);
        texCoord2f(1, 1); vertex2f(1, 1);
        submit(2, transform.identity());

        // 3) Dual-Kawase upsample 1/4 -> 1/2 res (smooth bokeh acrylic backdrop)
        glBindFramebuffer(GL_FRAMEBUFFER, blurHalfFbo);
        glViewport(0, 0, blurHalfW, blurHalfH);
        glBindTexture(GL_TEXTURE_2D, blurQuarterTex);
        glUniform1f(radiusLocation, offset * 1.15F);
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(0, 0); vertex2f(-1, -1);
        texCoord2f(1, 0); vertex2f(1, -1);
        texCoord2f(0, 1); vertex2f(-1, 1);
        texCoord2f(1, 1); vertex2f(1, 1);
        submit(2, transform.identity());

        // Restore main Jello FBO + viewport + stencil/scissor/blend state
        glBindFramebuffer(GL_FRAMEBUFFER, frame);
        glViewport(0, 0, width, height);
        if (prevBlend) glEnable(GL_BLEND);
        if (prevScissor) glEnable(GL_SCISSOR_TEST);
        if (prevStencil) glEnable(GL_STENCIL_TEST);
        hasBlur = true;
        cachedBlurRadius = blurRad;
    }

    public static void drawBlur() {
        float configured = io.github.sst.remake.module.impl.gui.VisualThemeModule.hudBlurStrengthFactor();
        float blurRad = ShaderUtils.radius > 0 ? Math.max(ShaderUtils.radius, configured) : configured;
        if (blurRad <= 0.4F) return;
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        if (!hasBlur || Math.abs(cachedBlurRadius - blurRad) > 1.5F) {
            buildSharedBlurPyramid(blurRad);
        }
        // Single 1-tap bilinear composite of the shared frame-blurred backdrop (25x fewer texture fetches per widget!)
        glBindTexture(GL_TEXTURE_2D, blurHalfTex);
        color4f(1.0F, 1.0F, 1.0F, 1.0F);
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(0, 0); vertex2f(-1, -1);
        texCoord2f(1, 0); vertex2f(1, -1);
        texCoord2f(0, 1); vertex2f(-1, 1);
        texCoord2f(1, 1); vertex2f(1, 1);
        submit(1, transform.identity());
        glBindTexture(GL_TEXTURE_2D, previous);
    }

    /**
     * Renders a single 4-vertex quad with analytical sub-pixel anti-aliased rounded corners (ZERO jagged edges!).
     */
    public static void drawRoundedRectSDF(float x, float y, float w, float h, float cornerRadius, int argb) {
        if (program == 0 || w <= 0.0F || h <= 0.0F) return;
        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        if (a <= 0.002F) return;
        float r = ((argb >> 16) & 0xFF) / 255.0F;
        float g = ((argb >> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;

        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glUniform2f(rectSizeLocation, w, h);
        glUniform1f(cornerRadiusLocation, Math.min(Math.max(0.0F, cornerRadius), Math.min(w, h) * 0.5F));

        color4f(r, g, b, a);
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(0.0F, 0.0F); vertex2f(x, y);
        texCoord2f(0.0F, 1.0F); vertex2f(x, y + h);
        texCoord2f(1.0F, 0.0F); vertex2f(x + w, y);
        texCoord2f(1.0F, 1.0F); vertex2f(x + w, y + h);
        submit(4, transform.set(projection).mul(model));
        color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * Renders a single 4-vertex anti-aliased rounded outline ring (smooth at any thickness!).
     */
    public static void drawRoundedOutlineSDF(float x, float y, float w, float h, float cornerRadius,
                                             float lineWidth, int argb) {
        if (program == 0 || w <= 0.0F || h <= 0.0F || lineWidth <= 0.0F) return;
        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        if (a <= 0.002F) return;
        float r = ((argb >> 16) & 0xFF) / 255.0F;
        float g = ((argb >> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;

        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glUniform2f(rectSizeLocation, w, h);
        glUniform1f(cornerRadiusLocation, Math.min(Math.max(0.0F, cornerRadius), Math.min(w, h) * 0.5F));
        glUniform1f(outlineWidthLocation, Math.max(0.75F, lineWidth));

        color4f(r, g, b, a);
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(0.0F, 0.0F); vertex2f(x, y);
        texCoord2f(0.0F, 1.0F); vertex2f(x, y + h);
        texCoord2f(1.0F, 0.0F); vertex2f(x + w, y);
        texCoord2f(1.0F, 1.0F); vertex2f(x + w, y + h);
        submit(6, transform.set(projection).mul(model));
        color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * Single-pass analytical AA Frosted Acrylic Glass panel:
     * Composites shared Dual-Kawase blur backdrop + translucent dark tint + optional subtle inner glass rim
     * inside ONE 4-vertex SDF quad (ZERO binary stencil, ZERO glClear(STENCIL), razor-smooth AA corners!).
     */
    public static void drawAcrylicGlassSDF(float x, float y, float w, float h, float cornerRadius,
                                           int fillRgb, float fillAlpha, float panelAlpha,
                                           int borderRgb, float borderAlpha, boolean useBlur) {
        if (program == 0 || w <= 0.5F || h <= 0.5F || panelAlpha <= 0.002F) return;
        float blurRad = 0.0F;
        if (useBlur && Client.INSTANCE.configManager.hqBlur) {
            float configured = io.github.sst.remake.module.impl.gui.VisualThemeModule.hudBlurStrengthFactor();
            blurRad = ShaderUtils.radius > 0 ? Math.max(ShaderUtils.radius, configured) : configured;
        }
        boolean doBlur = blurRad > 0.4F;
        if (doBlur && (!hasBlur || Math.abs(cachedBlurRadius - blurRad) > 1.5F)) {
            buildSharedBlurPyramid(blurRad);
        }

        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        if (doBlur) {
            TextureImpl.unbind();
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, blurHalfTex);
        }

        glUniform2f(rectSizeLocation, w, h);
        glUniform1f(cornerRadiusLocation, Math.min(Math.max(0.0F, cornerRadius), Math.min(w, h) * 0.5F));
        glUniform1f(outlineWidthLocation, doBlur ? 1.0F : 0.0F);
        glUniform2f(viewportPxLocation, Math.max(1.0F, width), Math.max(1.0F, height));
        glUniform1f(panelAlphaLocation, Math.max(0.0F, Math.min(1.0F, panelAlpha)));
        glUniform4f(borderColorLocation,
                ((borderRgb >> 16) & 0xFF) / 255.0F,
                ((borderRgb >> 8) & 0xFF) / 255.0F,
                (borderRgb & 0xFF) / 255.0F,
                Math.max(0.0F, Math.min(1.0F, borderAlpha)));

        color4f(((fillRgb >> 16) & 0xFF) / 255.0F,
                ((fillRgb >> 8) & 0xFF) / 255.0F,
                (fillRgb & 0xFF) / 255.0F,
                Math.max(0.0F, Math.min(1.0F, fillAlpha)));
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(0.0F, 0.0F); vertex2f(x, y);
        texCoord2f(0.0F, 1.0F); vertex2f(x, y + h);
        texCoord2f(1.0F, 0.0F); vertex2f(x + w, y);
        texCoord2f(1.0F, 1.0F); vertex2f(x + w, y + h);
        submit(5, transform.set(projection).mul(model));
        color4f(1.0F, 1.0F, 1.0F, 1.0F);
        if (doBlur) TextureImpl.unbind();
    }

    /**
     * Renders an OpenGL 2D texture clipped to an analytical sub-pixel AA rounded rectangle (mode == 7),
     * supporting UV sub-rectangle crop and vertical flip via {@code (u0, v0, u1, v1)} with ZERO binary stencil!
     */
    public static void drawRoundedTextureSDF(float x, float y, float w, float h, float cornerRadius,
                                             int texId, float u0, float v0, float u1, float v1, float alpha) {
        if (program == 0 || texId <= 0 || w <= 0.5F || h <= 0.5F || alpha <= 0.002F) return;
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        TextureImpl.unbind();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, texId);

        glUniform2f(rectSizeLocation, w, h);
        glUniform1f(cornerRadiusLocation, Math.min(Math.max(0.0F, cornerRadius), Math.min(w, h) * 0.5F));
        glUniform4f(textSafeRectLocation, u0, v0, u1, v1);

        color4f(1.0F, 1.0F, 1.0F, Math.max(0.0F, Math.min(1.0F, alpha)));
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(0.0F, 0.0F); vertex2f(x, y);
        texCoord2f(0.0F, 1.0F); vertex2f(x, y + h);
        texCoord2f(1.0F, 0.0F); vertex2f(x + w, y);
        texCoord2f(1.0F, 1.0F); vertex2f(x + w, y + h);
        submit(7, transform.set(projection).mul(model));
        color4f(1.0F, 1.0F, 1.0F, 1.0F);
        TextureImpl.unbind();
    }

    /**
     * Renders a real-time GPU procedural fluid quad (Smoke / Aurora Silk / Liquid Marble / Caustic Water / Velvet Mist)
     * with no text-avoidance zone (for progress bars, sliders, toggles).
     */
    public static void drawSmokeQuad(float x, float y, float w, float h,
                                     int colorA, int colorB, int colorC,
                                     float alpha, float timeSec, float seed) {
        drawSmokeQuad(x, y, w, h, 0.0F, colorA, colorB, colorC, alpha, timeSec, seed, 0.0F, 0.0F, 0.0F, 0.0F);
    }

    public static void drawSmokeQuad(float x, float y, float w, float h,
                                     int colorA, int colorB, int colorC,
                                     float alpha, float timeSec, float seed,
                                     float textU0, float textV0, float textU1, float textV1) {
        drawSmokeQuad(x, y, w, h, 0.0F, colorA, colorB, colorC, alpha, timeSec, seed, textU0, textV0, textU1, textV1);
    }

    /**
     * Renders a real-time GPU procedural fluid quad with optional built-in SDF anti-aliased rounded corners
     * ({@code cornerRadius > 0}) and optional normalized UV text-safe rectangle — ZERO binary stencil needed!
     */
    public static void drawSmokeQuad(float x, float y, float w, float h, float cornerRadius,
                                     int colorA, int colorB, int colorC,
                                     float alpha, float timeSec, float seed,
                                     float textU0, float textV0, float textU1, float textV1) {
        if (program == 0 || w <= 0.5F || h <= 0.5F || alpha <= 0.004F) return;
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);

        glUniform1f(smokeTimeLocation, timeSec + seed);
        glUniform2f(smokeSizeLocation, Math.max(8.0F, w), Math.max(8.0F, h));
        glUniform1f(cornerRadiusLocation, Math.min(Math.max(0.0F, cornerRadius), Math.min(w, h) * 0.5F));
        glUniform3f(smokeColorALocation, ((colorA >> 16) & 0xFF) / 255.0F, ((colorA >> 8) & 0xFF) / 255.0F, (colorA & 0xFF) / 255.0F);
        glUniform3f(smokeColorBLocation, ((colorB >> 16) & 0xFF) / 255.0F, ((colorB >> 8) & 0xFF) / 255.0F, (colorB & 0xFF) / 255.0F);
        glUniform3f(smokeColorCLocation, ((colorC >> 16) & 0xFF) / 255.0F, ((colorC >> 8) & 0xFF) / 255.0F, (colorC & 0xFF) / 255.0F);
        glUniform1i(fluidStyleLocation, io.github.sst.remake.module.impl.gui.VisualThemeModule.smokeStyleIndex());
        glUniform4f(textSafeRectLocation, textU0, textV0, textU1, textV1);

        color4f(1.0F, 1.0F, 1.0F, Math.max(0.0F, Math.min(1.0F, alpha)));
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(0.0F, 0.0F); vertex2f(x, y);
        texCoord2f(0.0F, 1.0F); vertex2f(x, y + h);
        texCoord2f(1.0F, 0.0F); vertex2f(x + w, y);
        texCoord2f(1.0F, 1.0F); vertex2f(x + w, y + h);
        submit(3, transform.set(projection).mul(model));

        color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * Delegates rounded drop shadow directly to Moon's multi-pass Dual-Kawase shadow system.
     */
    public static void drawRoundedShadow(float x, float y, float w, float h, float cornerRadius,
                                         float spread, float offsetY, float alpha) {
        MoonShadowRenderer.drawShadow(x, y, w, h, cornerRadius, spread, offsetY, alpha);
    }

    /**
     * Delegates rounded outer bloom directly to Moon's multi-pass Dual-Kawase bloom system.
     */
    public static void drawRoundedBloom(float x, float y, float w, float h, float cornerRadius,
                                        float spread, int rgb, float alpha) {
        MoonShadowRenderer.drawBloom(x, y, w, h, cornerRadius, spread, rgb, alpha);
    }

    public static void begin(int mode) {
        vertices.clear();
        primitive = mode;
        count = 0;
    }

    public static void vertex3f(float x,float y,float z) {
        // Turn each group of four vertices into two triangles, keeping the original UV and tint.
        if (primitive == 7 && count % 4 == 3) {
            int start = vertices.position() - 27;
            for (int j=0;j<9;j++) vertices.put(vertices.get(start+j));
            for (int j=0;j<9;j++) vertices.put(vertices.get(start+18+j));
        }
        vertices.put(x).put(y).put(z).put(u).put(v).put(red).put(green).put(blue).put(alpha);
        ++count;
    }

    public static void end() { submit(texture ? 1 : 0,transform.set(projection).mul(model)); }
    private static void submit(int mode, Matrix4f matrix) {
        if (count == 0) return;
        vertices.flip();
        int floatCount = vertices.limit();
        int vertCount = floatCount / 9;
        int byteLen = floatCount * 4;
        if (vertCount <= 0) return;

        glUniformMatrix4fv(matrixLocation, false, matrix.get(uniform));
        glUniform1i(modeLocation, mode);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, buffer);

        // Pre-allocated 4 MB ring VBO: eliminates ~1000 glBufferData reallocations/frame with zero map conflicts
        if (byteLen > VBO_RING_BYTES) {
            glBufferData(GL_ARRAY_BUFFER, vertices, GL_STREAM_DRAW);
            glDrawArrays(primitive == 7 ? GL_TRIANGLES : primitive, 0, vertCount);
            glBufferData(GL_ARRAY_BUFFER, VBO_RING_BYTES, GL_STREAM_DRAW);
            vboRingOffset = 0;
            return;
        }
        if (vboRingOffset + byteLen > VBO_RING_BYTES) {
            glBufferData(GL_ARRAY_BUFFER, VBO_RING_BYTES, GL_STREAM_DRAW);
            vboRingOffset = 0;
        }
        glBufferSubData(GL_ARRAY_BUFFER, vboRingOffset, vertices);
        int firstVert = vboRingOffset / 36;
        vboRingOffset += byteLen;
        glDrawArrays(primitive == 7 ? GL_TRIANGLES : primitive, firstVert, vertCount);
    }

    public static void vertex3d(double x,double y,double z) { vertex3f((float)x,(float)y,(float)z); }
    public static void vertex2f(float x,float y) { vertex3f(x,y,0); }
    public static void vertex2d(double x,double y) { vertex3d(x,y,0); }
    public static void texCoord2f(float x,float y) { u=x; v=y; }
    public static void color4f(float r,float g,float b,float a) { red=r; green=g; blue=b; alpha=a; }
    public static void color4d(double r,double g,double b,float a) { color4f((float)r,(float)g,(float)b,a); }
    public static void color3f(float r,float g,float b) { color4f(r,g,b,1); }
    public static void color4fv(float[] c) { color4f(c[0],c[1],c[2],c[3]); }
    public static void enable(int cap) { set(cap,true); }
    public static void disable(int cap) { set(cap,false); }
    private static void set(int cap,boolean flag) {
        switch (cap) {
            case GL_TEXTURE_2D -> texture=flag;
            case GL_BLEND,GL_DEPTH_TEST,GL_SCISSOR_TEST,GL_STENCIL_TEST,GL_LINE_SMOOTH,GL_MULTISAMPLE -> {
                if (flag) glEnable(cap); else glDisable(cap);
            }
        }
    }
    public static void enableTexture() { texture=true; }
    public static void disableTexture() { texture=false; }
    public static void enableBlend() { glEnable(GL_BLEND); }
    public static void disableBlend() { glDisable(GL_BLEND); }
    public static void blendFunc(int src,int dst) { glBlendFunc(src,dst); }
    public static void defaultBlendFunc() { glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA); }
    public static void enableDepthTest() { glEnable(GL_DEPTH_TEST); }
    public static void disableDepthTest() { glDisable(GL_DEPTH_TEST); }
    public static void pushMatrix() { model.pushMatrix(); }
    public static void popMatrix() { model.popMatrix(); }
    public static void loadIdentity() { model.identity(); }
    public static void translatef(float x,float y,float z) { model.translate(x,y,z); }
    public static void translated(double x,double y,double z) { model.translate((float)x,(float)y,(float)z); }
    public static void scalef(float x,float y,float z) { model.scale(x,y,z); }
    public static void scaled(double x,double y,double z) { model.scale((float)x,(float)y,(float)z); }
    public static void rotatef(float degrees,float x,float y,float z) { model.rotate((float)Math.toRadians(degrees),x,y,z); }
    public static void rotated(double degrees,double x,double y,double z) { rotatef((float)degrees,(float)x,(float)y,(float)z); }
    public static void getFloatv(int name,FloatBuffer out) { model.get(out); }
    public static void ortho(double l,double r,double b,double t,double n,double f) {
        projection.setOrtho((float)l,(float)r,(float)b,(float)t,(float)n,(float)f);
    }
}
