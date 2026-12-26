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
import org.newdawn.slick.opengl.texture.TextureImpl;

import java.nio.FloatBuffer;
import static org.lwjgl.opengl.GL33C.*;

/** Core-profile drawing pass for the Jello widget API. All GL work runs on the render thread. */
public class CoreRenderer {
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
    private static int frame, stencil, background, width, height;
    private static int primitive, count;
    private static float red, green, blue, alpha, u, v;
    private static boolean texture, hasBlur, world;
    private static DrawContext items;
    private static boolean hasItems;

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
                out vec4 pixel;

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
                        vec2 stepUV = radius / vec2(textureSize(image,0)) / 3.0;
                        pixel = vec4(0);
                        for(int x=-2;x<=2;x++)
                            for(int y=-2;y<=2;y++)
                                pixel += texture(image, tex + vec2(x,y)*stepUV) * 0.04;
                        pixel.a = 1.0;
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
                        pixel = vec4(col, tint.a);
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
        vao = glGenVertexArrays();
        glBindVertexArray(vao);
        buffer = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        for (int i = 0; i < 3; ++i) glEnableVertexAttribArray(i);
        glVertexAttribPointer(0,3,GL_FLOAT,false,36,0L);
        glVertexAttribPointer(1,2,GL_FLOAT,false,36,12L);
        glVertexAttribPointer(2,4,GL_FLOAT,false,36,20L);
        frame = glGenFramebuffers();
        stencil = glGenRenderbuffers();
        background = glGenTextures();
    }

    private static final class SavedState implements AutoCloseable {
        final int active = glGetInteger(GL_ACTIVE_TEXTURE), vao = glGetInteger(GL_VERTEX_ARRAY_BINDING),
                buffer = glGetInteger(GL_ARRAY_BUFFER_BINDING), program = glGetInteger(GL_CURRENT_PROGRAM),
                read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING), draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING),
                renderbuffer = glGetInteger(GL_RENDERBUFFER_BINDING), depth = glGetInteger(GL_DEPTH_FUNC),
                src = glGetInteger(GL_BLEND_SRC_RGB), dst = glGetInteger(GL_BLEND_DST_RGB),
                srcA = glGetInteger(GL_BLEND_SRC_ALPHA), dstA = glGetInteger(GL_BLEND_DST_ALPHA);
        final int[] viewport = new int[4], scissor = new int[4];
        final int[] caps = {GL_DEPTH_TEST,GL_CULL_FACE,GL_BLEND,GL_STENCIL_TEST,GL_SCISSOR_TEST,GL_LINE_SMOOTH};
        final boolean[] enabled = new boolean[caps.length];
        final float point = glGetFloat(GL_POINT_SIZE), line = glGetFloat(GL_LINE_WIDTH);
        final boolean depthMask = glGetBoolean(GL_DEPTH_WRITEMASK);
        final int texture, sampler;
        final int[] writeMask = new int[4];
        final int unpackBuffer = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        final int[] unpackNames = {GL_UNPACK_ALIGNMENT, GL_UNPACK_ROW_LENGTH, GL_UNPACK_SKIP_ROWS,
                GL_UNPACK_SKIP_PIXELS, GL_UNPACK_SWAP_BYTES, GL_UNPACK_LSB_FIRST};
        final int[] unpackValues = new int[unpackNames.length];
        SavedState() {
            for (int i=0;i<caps.length;i++) enabled[i] = glIsEnabled(caps[i]);
            glGetIntegerv(GL_COLOR_WRITEMASK, writeMask);
            glColorMask(true, true, true, true);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            for (int i = 0; i < unpackNames.length; i++) {
                unpackValues[i] = glGetInteger(unpackNames[i]);
                glPixelStorei(unpackNames[i], i == 0 ? 4 : 0);
            }
            glGetIntegerv(GL_VIEWPORT, viewport);
            glGetIntegerv(GL_SCISSOR_BOX, scissor);
            glActiveTexture(GL_TEXTURE0);
            texture = glGetInteger(GL_TEXTURE_BINDING_2D);
            sampler = glGetInteger(GL_SAMPLER_BINDING);
            glBindSampler(0,0);
            TextureImpl.unbind();
        }
        public void close() {
            TextureImpl.unbind();
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D,texture);
            glBindSampler(0,sampler);
            glActiveTexture(active);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER,buffer);
            glUseProgram(program);
            glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,draw);
            glBindRenderbuffer(GL_RENDERBUFFER,renderbuffer);
            glViewport(viewport[0],viewport[1],viewport[2],viewport[3]);
            glScissor(scissor[0],scissor[1],scissor[2],scissor[3]);
            glBlendFuncSeparate(src,dst,srcA,dstA);
            glDepthMask(depthMask);
            glDepthFunc(depth);
            glColorMask(writeMask[0] != 0, writeMask[1] != 0, writeMask[2] != 0, writeMask[3] != 0);
            for (int i = 0; i < unpackNames.length; i++) glPixelStorei(unpackNames[i], unpackValues[i]);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
            glLineWidth(line);
            glPointSize(point);
            for (int i=0;i<caps.length;i++) if (enabled[i]) glEnable(caps[i]); else glDisable(caps[i]);
        }
    }

    private static void prepare(MinecraftClient mc, GlTexture color) {
        if (program == 0) init();
        int w = mc.getFramebuffer().textureWidth, h = mc.getFramebuffer().textureHeight;
        glBindFramebuffer(GL_FRAMEBUFFER, frame);
        glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,color.getGlId(),0);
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
            if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE)
                throw new IllegalStateException("Jello framebuffer is incomplete");
        }
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_SCISSOR_TEST);
        glDisable(GL_STENCIL_TEST);
        glDepthMask(true);
        glClear(GL_DEPTH_BUFFER_BIT | GL_STENCIL_BUFFER_BIT);
        glViewport(0,0,w,h);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        glUseProgram(program);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        color4f(1,1,1,1);
        texture = true;
        hasBlur = hasItems = false;
        items = new DrawContext(mc, mc.gameRenderer.guiState, 0, 0);
        model.clear().identity();
    }

    /**
     * Renders 3D world overlays (ESP, Waypoints, TargetESP, etc.) and world-projected 2D overlays
     * (Nametags) before Minecraft's GuiRenderer draws InGameHud and any open GUI screen on top.
     */
    public static void renderWorldOverlays(MinecraftClient mc, float delta) {
        if (!(mc.getFramebuffer().getColorAttachment() instanceof GlTexture color)) return;
        if (mc.world == null || mc.player == null || mc.getOverlay() != null) {
            hasWorldMatrix = false;
            return;
        }
        var game = mc.gameRenderer;
        var window = mc.getWindow();
        if (window.getWidth() <= 0 || window.getHeight() <= 0 || window.hasZeroWidthOrHeight()) return;
        long time = System.nanoTime();
        try (var saved = new SavedState()) {
            prepare(mc, color);
            // Do not append world item icons (furnace/shulker items) into guiState while a GUI screen is open,
            // otherwise GuiRenderer would draw them on top of the active screen.
            if (mc.currentScreen != null) {
                items = null;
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
            new RenderLevelEvent(delta, time).call();
            new Render3DEvent().call();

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
        // Any items queued while mc.currentScreen == null will be flushed immediately by GameRenderer's guiRenderer.render().
        items = null;
        hasItems = false;
    }

    public static void renderFrame(MinecraftClient mc, float delta, boolean tick) {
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
        if (items == null) return;
        var pos = model.transform(new Vector4f(x,y,0,1));
        int left = Math.round(pos.x), top = Math.round(pos.y);
        int width = Math.round(w * model.m00()), height = Math.round(h * model.m11());
        if (width <= 0 || height <= 0) return;
        var mc = MinecraftClient.getInstance();
        float yaw = (float) (left + width / 2f - mc.mouse.getScaledX(mc.getWindow())) * 0.25f;
        float pitch = (float) (top + height / 2f - mc.mouse.getScaledY(mc.getWindow())) * 0.2f;
        items.addPlayerSkin(player,textureId,0.97f * height / 2.125f, Math.clamp(pitch,-35f,35f),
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
        glDeleteBuffers(buffer);
        glDeleteVertexArrays(vao);
        glDeleteProgram(program);
        program = width = height = 0;
    }

    public static void drawText(String text, float x, float y, int color) {
        if (items == null) return;
        var pos = model.transform(new Vector4f(x,y,0,1));
        var m = items.getMatrices();
        m.pushMatrix().translate(pos.x,pos.y).scale(model.m00(),model.m11());
        items.drawTextWithShadow(MinecraftClient.getInstance().textRenderer,text,0,0,color);
        m.popMatrix();
        hasItems = true;
    }

    public static void drawItem(ItemStack stack,int x,int y,int w,int h) {
        if (items == null || stack.isEmpty()) return;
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
        var m = items.getMatrices();
        m.pushMatrix().translate(pos.x,pos.y).scale(sx*w/16,sy*h/16);
        items.drawItem(stack,0,0);
        m.popMatrix();
        hasItems = true;
    }

    public static void requestBlur() {
        if (hasBlur) return;
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        glBindTexture(GL_TEXTURE_2D,background);
        glCopyTexSubImage2D(GL_TEXTURE_2D,0,0,0,0,0,width,height);
        glBindTexture(GL_TEXTURE_2D,previous);
        hasBlur = true;
    }

    public static void drawBlur() {
        float configured = io.github.sst.remake.module.impl.gui.VisualThemeModule.hudBlurStrengthFactor();
        float blurRad = ShaderUtils.radius > 0 ? Math.max(ShaderUtils.radius, configured) : configured;
        if (blurRad <= 0.4F) return;
        requestBlur();
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        glBindTexture(GL_TEXTURE_2D,background);
        glUniform1f(radiusLocation, blurRad);
        begin(GL_TRIANGLE_STRIP);
        texCoord2f(0,0); vertex2f(-1,-1);
        texCoord2f(1,0); vertex2f(1,-1);
        texCoord2f(0,1); vertex2f(-1,1);
        texCoord2f(1,1); vertex2f(1,1);
        submit(2,transform.identity());
        glBindTexture(GL_TEXTURE_2D,previous);
    }

    /**
     * Renders a real-time GPU procedural fluid quad (Smoke / Aurora Silk / Liquid Marble / Caustic Water / Velvet Mist)
     * with no text-avoidance zone (for progress bars, sliders, toggles).
     */
    public static void drawSmokeQuad(float x, float y, float w, float h,
                                     int colorA, int colorB, int colorC,
                                     float alpha, float timeSec, float seed) {
        drawSmokeQuad(x, y, w, h, colorA, colorB, colorC, alpha, timeSec, seed, 0.0F, 0.0F, 0.0F, 0.0F);
    }

    /**
     * Renders a real-time GPU procedural fluid quad with an optional normalized UV text-safe rectangle
     * {@code (textU0, textV0, textU1, textV1)} where bright highlight wisps are gently tempered for text legibility.
     */
    public static void drawSmokeQuad(float x, float y, float w, float h,
                                     int colorA, int colorB, int colorC,
                                     float alpha, float timeSec, float seed,
                                     float textU0, float textV0, float textU1, float textV1) {
        if (program == 0 || w <= 0.5F || h <= 0.5F || alpha <= 0.004F) return;
        boolean prevTex = texture;
        boolean prevBlend = glIsEnabled(GL_BLEND);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        texture = false;

        glUniform1f(smokeTimeLocation, timeSec + seed);
        glUniform2f(smokeSizeLocation, Math.max(8.0F, w), Math.max(8.0F, h));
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
        texture = prevTex;
        if (!prevBlend) glDisable(GL_BLEND);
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
        glUniformMatrix4fv(matrixLocation,false,matrix.get(uniform));
        glUniform1i(modeLocation,mode);
        glBufferData(GL_ARRAY_BUFFER,vertices.flip(),GL_STREAM_DRAW);
        glDrawArrays(primitive == 7 ? GL_TRIANGLES : primitive,0,vertices.limit()/9);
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
