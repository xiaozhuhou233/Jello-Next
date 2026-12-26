package io.github.sst.remake.util.render;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.sst.remake.Client;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Properties;
import java.util.Set;

/**
 * Native Minecraft 1.21.11 Resource Pack Custom Skybox Renderer:
 * Supports:
 * - OptiFine (assets/minecraft/optifine/sky/world0/*.properties)
 * - MCPatcher / 1.8.9 PvP packs (assets/minecraft/mcpatcher/sky/world0/*.properties)
 * - Direct skybox PNG fallback if a pack ships sky*.png without .properties
 * - FabricSkyBoxes / Nuit single-sprite square-textured JSON skies
 *
 * Key 1.21.11 Blaze3D fixes:
 * - Uses TWO matched vertex buffers (POSITION_TEXTURE for POSITION_TEX_COLOR_CELESTIAL additive layers,
 *   POSITION_TEXTURE_COLOR for POSITION_TEX_COLOR_END_SKY alpha/replace layers) so additive packs never fail!
 * - Tracks enabled ResourcePackManager IDs so toggling resource packs in-game immediately reloads skies!
 * - Uses authentic OptiFine 2x3 cubemap UV tile mapping and handles ~/ tilde, ./ relative, and leading / paths.
 */
public final class CustomSkyRenderer {
    private static final class SkyLayer {
        final Identifier textureId;
        final int startFadeIn;
        final int endFadeIn;
        final int startFadeOut;
        final int endFadeOut;
        final boolean hasFade;
        final String blend;
        final boolean rotate;
        final float speed;
        final Vector3f axis;
        final boolean allowClear;
        final boolean allowRain;
        final boolean allowThunder;

        SkyLayer(Identifier textureId, int startFadeIn, int endFadeIn, int startFadeOut, int endFadeOut,
                 boolean hasFade, String blend, boolean rotate, float speed, Vector3f axis,
                 boolean allowClear, boolean allowRain, boolean allowThunder) {
            this.textureId = textureId;
            this.startFadeIn = startFadeIn;
            this.endFadeIn = endFadeIn;
            this.startFadeOut = startFadeOut;
            this.endFadeOut = endFadeOut;
            this.hasFade = hasFade;
            this.blend = blend;
            this.rotate = rotate;
            this.speed = speed;
            this.axis = axis;
            this.allowClear = allowClear;
            this.allowRain = allowRain;
            this.allowThunder = allowThunder;
        }

        float computeAlpha(int timeOfDay, float rainGrad, float thunderGrad) {
            float timeAlpha = 1.0F;
            if (hasFade) {
                if (timeBetween(timeOfDay, startFadeIn, endFadeIn)) {
                    int span = normalizeTime(endFadeIn - startFadeIn);
                    int cur = normalizeTime(timeOfDay - startFadeIn);
                    timeAlpha = span > 0 ? (float) cur / (float) span : 1.0F;
                } else if (timeBetween(timeOfDay, endFadeIn, startFadeOut)) {
                    timeAlpha = 1.0F;
                } else if (timeBetween(timeOfDay, startFadeOut, endFadeOut)) {
                    int span = normalizeTime(endFadeOut - startFadeOut);
                    int cur = normalizeTime(timeOfDay - startFadeOut);
                    timeAlpha = span > 0 ? 1.0F - (float) cur / (float) span : 0.0F;
                } else {
                    timeAlpha = 0.0F;
                }
            }
            if (timeAlpha <= 0.002F) return 0.0F;

            float clearWeight = MathHelper.clamp(1.0F - rainGrad, 0.0F, 1.0F);
            float rainWeight = MathHelper.clamp(rainGrad - thunderGrad, 0.0F, 1.0F);
            float thunderWeight = MathHelper.clamp(thunderGrad, 0.0F, 1.0F);
            float weatherAlpha = (allowClear ? clearWeight : 0.0F)
                    + (allowRain ? rainWeight : 0.0F)
                    + (allowThunder ? thunderWeight : 0.0F);
            return MathHelper.clamp(timeAlpha * weatherAlpha, 0.0F, 1.0F);
        }
    }

    private static ResourceManager lastResourceManager;
    private static String lastPackSignature = "";
    private static String lastWorldFolder = "";
    private static List<SkyLayer> activeLayers = List.of();
    private static GpuBuffer skyboxPosTexBuffer;
    private static GpuBuffer skyboxPosTexColorBuffer;
    private static final Set<Identifier> loggedRenderErrors = new HashSet<>();
    private static SkyLayer smokePreviewLayer;

    public static void setSmokePreviewLayer(Identifier texId, String blend) {
        if (texId == null) {
            smokePreviewLayer = null;
        } else {
            smokePreviewLayer = new SkyLayer(texId, 0, 0, 0, 0, false,
                    blend == null ? "add" : blend, true, 1.0F, new Vector3f(0.0F, 0.0F, 1.0F), true, true, true);
        }
    }

    private CustomSkyRenderer() {
    }

    public static void invalidate() {
        lastResourceManager = null;
        lastPackSignature = "";
        activeLayers = List.of();
        loggedRenderErrors.clear();
    }

    /**
     * Called at the tail of {@link net.minecraft.client.render.SkyRendering#renderTopSky(int)}.
     */
    public static void renderCustomSkyIfPresent() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.world == null || mc.getResourceManager() == null) return;

        ClientWorld world = mc.world;
        String worldFolder = resolveWorldFolder(world);
        String packSig = buildPackSignature(mc);
        if (mc.getResourceManager() != lastResourceManager
                || !packSig.equals(lastPackSignature)
                || !worldFolder.equals(lastWorldFolder)) {
            reloadLayers(mc.getResourceManager(), packSig, worldFolder);
        }
        List<SkyLayer> layersToDraw = smokePreviewLayer != null ? List.of(smokePreviewLayer) : activeLayers;
        if (layersToDraw.isEmpty()) return;

        ensureVertexBuffers();
        if (skyboxPosTexBuffer == null || skyboxPosTexColorBuffer == null) return;

        int timeOfDay = (int) (world.getTimeOfDay() % 24000L);
        if (timeOfDay < 0) timeOfDay += 24000;
        float celestialAngle = (world.getTimeOfDay() % 24000L) / 24000.0F;
        float rainGrad = world.getRainGradient(1.0F);
        float thunderGrad = world.getThunderGradient(1.0F);

        RenderSystem.ShapeIndexBuffer seqBuf = RenderSystem.getSequentialBuffer(VertexFormat.DrawMode.QUADS);
        GpuBuffer indexBuf = seqBuf.getIndexBuffer(36);
        GpuTextureView colorView = RenderSystem.outputColorTextureOverride != null
                ? RenderSystem.outputColorTextureOverride
                : mc.getFramebuffer().getColorAttachmentView();
        GpuTextureView depthView = RenderSystem.outputDepthTextureOverride != null
                ? RenderSystem.outputDepthTextureOverride
                : mc.getFramebuffer().getDepthAttachmentView();
        if (colorView == null) return;

        Matrix4f baseMv = new Matrix4f(RenderSystem.getModelViewMatrix());
        for (SkyLayer layer : layersToDraw) {
            float alpha = layer.computeAlpha(timeOfDay, rainGrad, thunderGrad);
            if (alpha <= 0.005F) continue;

            AbstractTexture tex = mc.getTextureManager().getTexture(layer.textureId);
            if (tex == null) continue;
            GpuTextureView texView = tex.getGlTextureView();
            if (texView == null) continue;

            Matrix4f mv = new Matrix4f(baseMv);
            if (layer.rotate && layer.axis.lengthSquared() > 1.0E-5F) {
                float angleRad = (float) (-celestialAngle * layer.speed * Math.PI * 2.0);
                mv.rotate(angleRad, layer.axis);
            }

            // CRITICAL 1.21.11 FIX:
            // POSITION_TEX_COLOR_CELESTIAL expects VertexFormats.POSITION_TEXTURE (20B/vert, additive OVERLAY blend)
            // POSITION_TEX_COLOR_END_SKY   expects VertexFormats.POSITION_TEXTURE_COLOR (24B/vert, TRANSLUCENT blend)
            boolean additive = "add".equals(layer.blend) || "screen".equals(layer.blend) || "dodge".equals(layer.blend);
            RenderPipeline pipeline = additive
                    ? RenderPipelines.POSITION_TEX_COLOR_CELESTIAL
                    : RenderPipelines.POSITION_TEX_COLOR_END_SKY;
            GpuBuffer vertexBuffer = additive ? skyboxPosTexBuffer : skyboxPosTexColorBuffer;

            Vector4f colorMod = additive
                    ? new Vector4f(alpha, alpha, alpha, alpha)
                    : new Vector4f(1.0F, 1.0F, 1.0F, alpha);

            GpuBufferSlice dynUniform = RenderSystem.getDynamicUniforms().write(
                    mv, colorMod, new Vector3f(), new Matrix4f()
            );

            try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Jello Custom Sky", colorView, OptionalInt.empty(), depthView, OptionalDouble.empty())) {
                pass.setPipeline(pipeline);
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DynamicTransforms", dynUniform);
                pass.bindTexture("Sampler0", texView, tex.getSampler());
                pass.setVertexBuffer(0, vertexBuffer);
                pass.setIndexBuffer(indexBuf, seqBuf.getIndexType());
                pass.drawIndexed(0, 0, 36, 1);
            } catch (Throwable t) {
                if (loggedRenderErrors.add(layer.textureId)) {
                    Client.LOGGER.warn("Custom sky layer render failed for {} (blend={}): {}",
                            layer.textureId, layer.blend, t.toString());
                }
            }
        }
    }

    private static String buildPackSignature(MinecraftClient mc) {
        if (mc.getResourcePackManager() == null) return "";
        Collection<String> ids = mc.getResourcePackManager().getEnabledIds();
        return String.join("|", ids);
    }

    private static String resolveWorldFolder(ClientWorld world) {
        String path = world.getRegistryKey().getValue().getPath();
        if ("the_nether".equals(path)) return "world-1";
        if ("the_end".equals(path)) return "world1";
        return "world0";
    }

    private static void reloadLayers(ResourceManager rm, String packSig, String worldFolder) {
        lastResourceManager = rm;
        lastPackSignature = packSig;
        lastWorldFolder = worldFolder;
        loggedRenderErrors.clear();
        List<SkyLayer> loaded = new ArrayList<>();
        Set<Identifier> usedTextures = new HashSet<>();

        // 1) OptiFine & MCPatcher .properties sky layers
        String[] roots = {"optifine/sky/" + worldFolder, "mcpatcher/sky/" + worldFolder};
        for (String root : roots) {
            Map<Identifier, Resource> found = rm.findResources(root, id -> id.getPath().endsWith(".properties"));
            List<Map.Entry<Identifier, Resource>> entries = new ArrayList<>(found.entrySet());
            entries.sort(Comparator.comparing(e -> e.getKey().toString()));
            for (Map.Entry<Identifier, Resource> entry : entries) {
                SkyLayer layer = parsePropertiesLayer(rm, entry.getKey(), entry.getValue());
                if (layer != null) {
                    loaded.add(layer);
                    usedTextures.add(layer.textureId);
                }
            }
        }

        // 2) FabricSkyBoxes / Nuit JSON single-sprite skyboxes (common in modern 1.20/1.21 packs)
        if (loaded.isEmpty()) {
            String[] jsonRoots = {"sky", "fabricskyboxes/sky", "nuit/sky"};
            for (String root : jsonRoots) {
                Map<Identifier, Resource> found = rm.findResources(root, id -> id.getPath().endsWith(".json"));
                List<Map.Entry<Identifier, Resource>> entries = new ArrayList<>(found.entrySet());
                entries.sort(Comparator.comparing(e -> e.getKey().toString()));
                for (Map.Entry<Identifier, Resource> entry : entries) {
                    SkyLayer layer = parseJsonSkyLayer(rm, entry.getKey(), entry.getValue(), worldFolder);
                    if (layer != null && usedTextures.add(layer.textureId)) {
                        loaded.add(layer);
                    }
                }
            }
        }

        // 3) Fallback: some lightweight PvP packs ship optifine/sky/world0/sky1.png without .properties
        if (loaded.isEmpty()) {
            for (String root : roots) {
                Map<Identifier, Resource> pngs = rm.findResources(root, id -> id.getPath().endsWith(".png"));
                List<Identifier> keys = new ArrayList<>(pngs.keySet());
                keys.sort(Comparator.comparing(Identifier::toString));
                for (Identifier texId : keys) {
                    if (usedTextures.add(texId)) {
                        loaded.add(new SkyLayer(texId, 0, 0, 0, 0, false, "alpha",
                                true, 1.0F, new Vector3f(0.0F, 0.0F, 1.0F), true, true, true));
                    }
                }
            }
        }

        activeLayers = loaded;
        if (!loaded.isEmpty()) {
            Client.LOGGER.info("Loaded {} resource-pack custom sky layer(s) for {} (packs: {})",
                    loaded.size(), worldFolder, packSig);
        }
    }

    private static SkyLayer parsePropertiesLayer(ResourceManager rm, Identifier propId, Resource res) {
        Properties props = new Properties();
        try (InputStream in = res.getInputStream()) {
            props.load(in);
        } catch (Exception e) {
            return null;
        }

        String sourceStr = props.getProperty("source", "").trim();
        Identifier texId = resolveSkyTexture(rm, propId, sourceStr);
        if (texId == null) {
            Client.LOGGER.warn("Custom sky {} references missing texture '{}'", propId, sourceStr);
            return null;
        }

        String sIn = props.getProperty("startFadeIn");
        String eIn = props.getProperty("endFadeIn");
        String sOut = props.getProperty("startFadeOut");
        String eOut = props.getProperty("endFadeOut");
        boolean hasFade = (sIn != null && eIn != null && eOut != null);
        int startFadeIn = parseTime(sIn, 0);
        int endFadeIn = parseTime(eIn, 0);
        int endFadeOut = parseTime(eOut, 0);
        int startFadeOut;
        if (sOut != null) {
            startFadeOut = parseTime(sOut, endFadeOut);
        } else {
            int fadeLen = normalizeTime(endFadeIn - startFadeIn);
            startFadeOut = normalizeTime(endFadeOut - fadeLen);
        }

        String blend = props.getProperty("blend", "add").trim().toLowerCase(Locale.ROOT);
        boolean rotate = Boolean.parseBoolean(props.getProperty("rotate", "true").trim());
        float speed = parseFloat(props.getProperty("speed", "1.0"), 1.0F);
        Vector3f axis = parseAxis(props.getProperty("axis", "0.0 0.0 1.0"));

        String weather = props.getProperty("weather", "clear").trim().toLowerCase(Locale.ROOT);
        boolean allowAll = weather.isEmpty() || weather.contains("all");
        boolean allowClear = allowAll || weather.contains("clear");
        boolean allowRain = allowAll || weather.contains("rain");
        boolean allowThunder = allowAll || weather.contains("thunder");

        return new SkyLayer(texId, startFadeIn, endFadeIn, startFadeOut, endFadeOut,
                hasFade, blend, rotate, speed, axis, allowClear, allowRain, allowThunder);
    }

    private static SkyLayer parseJsonSkyLayer(ResourceManager rm, Identifier jsonId, Resource res, String worldFolder) {
        try (InputStreamReader reader = new InputStreamReader(res.getInputStream(), StandardCharsets.UTF_8)) {
            JsonElement rootEl = JsonParser.parseReader(reader);
            if (!rootEl.isJsonObject()) return null;
            JsonObject obj = rootEl.getAsJsonObject();
            String type = obj.has("type") ? obj.get("type").getAsString() : "";
            if (!type.contains("single-sprite-square-textured") && !type.contains("optifine")) return null;
            if (!obj.has("texture") || !obj.get("texture").isJsonPrimitive()) return null;

            String texStr = obj.get("texture").getAsString().trim();
            Identifier texId = Identifier.tryParse(texStr);
            if (texId == null || rm.getResource(texId).isEmpty()) return null;

            // Optional world filter
            if (obj.has("conditions") && obj.get("conditions").isJsonObject()) {
                JsonObject cond = obj.getAsJsonObject("conditions");
                if (cond.has("worlds") && cond.get("worlds").isJsonArray()) {
                    String want = "world0".equals(worldFolder) ? "overworld"
                            : ("world-1".equals(worldFolder) ? "the_nether" : "the_end");
                    boolean matched = false;
                    for (JsonElement w : cond.getAsJsonArray("worlds")) {
                        if (w.getAsString().contains(want)) {
                            matched = true;
                            break;
                        }
                    }
                    if (!matched) return null;
                }
            }

            String blend = "alpha";
            if (obj.has("blend") && obj.get("blend").isJsonObject()) {
                JsonObject bObj = obj.getAsJsonObject("blend");
                if (bObj.has("type")) blend = bObj.get("type").getAsString().toLowerCase(Locale.ROOT);
            }
            return new SkyLayer(texId, 0, 0, 0, 0, false, blend,
                    true, 1.0F, new Vector3f(0.0F, 0.0F, 1.0F), true, true, true);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Identifier resolveSkyTexture(ResourceManager rm, Identifier propId, String source) {
        String propPath = propId.getPath();
        int slash = propPath.lastIndexOf('/');
        String dir = slash >= 0 ? propPath.substring(0, slash + 1) : "";
        String ns = propId.getNamespace();
        String basePrefix = propPath.startsWith("mcpatcher/") ? "mcpatcher/" : "optifine/";

        List<Identifier> candidates = new ArrayList<>();
        if (source.isEmpty()) {
            String base = propPath.endsWith(".properties")
                    ? propPath.substring(0, propPath.length() - ".properties".length()) + ".png"
                    : propPath + ".png";
            candidates.add(Identifier.of(ns, base));
        } else {
            String norm = source.replace('\\', '/').trim();
            if (!norm.endsWith(".png")) {
                norm = norm + ".png";
            }
            if (norm.startsWith("~/")) {
                String tail = norm.substring(2);
                candidates.add(Identifier.of(ns, basePrefix + tail));
                candidates.add(Identifier.of(ns, "optifine/" + tail));
                candidates.add(Identifier.of(ns, "mcpatcher/" + tail));
            } else if (norm.startsWith("./")) {
                candidates.add(Identifier.of(ns, dir + norm.substring(2)));
            } else if (norm.contains(":")) {
                Identifier parsed = Identifier.tryParse(norm);
                if (parsed != null) candidates.add(parsed);
            } else if (norm.startsWith("/assets/")) {
                addAssetsPath(candidates, norm.substring("/assets/".length()));
            } else if (norm.startsWith("assets/")) {
                addAssetsPath(candidates, norm.substring("assets/".length()));
            } else if (norm.startsWith("/")) {
                String noSlash = norm.substring(1);
                candidates.add(Identifier.of(ns, noSlash));
                candidates.add(Identifier.of(ns, dir + noSlash));
            } else if (norm.contains("/")) {
                candidates.add(Identifier.of(ns, norm));
                candidates.add(Identifier.of(ns, dir + norm));
            } else {
                candidates.add(Identifier.of(ns, dir + norm));
            }
        }

        for (Identifier id : candidates) {
            if (id != null && rm.getResource(id).isPresent()) {
                return id;
            }
        }
        return null;
    }

    private static void addAssetsPath(List<Identifier> out, String trimmed) {
        int firstSlash = trimmed.indexOf('/');
        if (firstSlash > 0) {
            Identifier id = Identifier.tryParse(trimmed.substring(0, firstSlash) + ":" + trimmed.substring(firstSlash + 1));
            if (id != null) out.add(id);
        }
    }

    private static int parseTime(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String trimmed = raw.trim();
        if (!trimmed.contains(":")) {
            try {
                return normalizeTime(Integer.parseInt(trimmed));
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
        String[] parts = trimmed.split(":");
        if (parts.length != 2) return fallback;
        try {
            int h = Integer.parseInt(parts[0].trim());
            int m = Integer.parseInt(parts[1].trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) return fallback;
            // OptiFine clock: 06:00 -> tick 0, 12:00 -> tick 6000, 00:00 -> tick 18000
            int hAdj = (h - 6 + 24) % 24;
            return normalizeTime(hAdj * 1000 + Math.round((m / 60.0F) * 1000.0F));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int normalizeTime(int t) {
        int r = t % 24000;
        return r < 0 ? r + 24000 : r;
    }

    private static boolean timeBetween(int t, int start, int end) {
        if (start <= end) {
            return t >= start && t <= end;
        }
        return t >= start || t <= end;
    }

    private static float parseFloat(String raw, float fallback) {
        try {
            return Float.parseFloat(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static Vector3f parseAxis(String raw) {
        try {
            String[] parts = raw.trim().split("\\s+");
            if (parts.length == 3) {
                Vector3f v = new Vector3f(
                        Float.parseFloat(parts[0]),
                        Float.parseFloat(parts[1]),
                        Float.parseFloat(parts[2])
                );
                if (v.lengthSquared() > 1.0E-5F) {
                    return v.normalize();
                }
            }
        } catch (Exception ignored) {
        }
        return new Vector3f(0.0F, 0.0F, 1.0F);
    }

    /**
     * Builds BOTH GPU vertex buffers (POSITION_TEXTURE and POSITION_TEXTURE_COLOR) using authentic
     * OptiFine 2x3 cubemap face transforms & tile UVs with inward-facing quad winding.
     */
    private static void ensureVertexBuffers() {
        if (skyboxPosTexBuffer != null && skyboxPosTexColorBuffer != null) return;
        skyboxPosTexBuffer = buildSkyboxBuffer(false);
        skyboxPosTexColorBuffer = buildSkyboxBuffer(true);
    }

    private static GpuBuffer buildSkyboxBuffer(boolean includeColor) {
        VertexFormat fmt = includeColor ? VertexFormats.POSITION_TEXTURE_COLOR : VertexFormats.POSITION_TEXTURE;
        try (BufferAllocator alloc = BufferAllocator.fixedSized(24 * fmt.getVertexSize())) {
            BufferBuilder builder = new BufferBuilder(alloc, VertexFormat.DrawMode.QUADS, fmt);
            float d = 100.0F;

            // OptiFine 2x3 cubemap layout:
            // side 0 (col 0, row 0): Bottom (-Y)
            // side 1 (col 1, row 0): Top    (+Y)
            // side 2 (col 2, row 0): West   (-X)
            // side 3 (col 0, row 1): East   (+X)
            // side 4 (col 1, row 1): North  (-Z)
            // side 5 (col 2, row 1): South  (+Z)
            for (int side = 0; side < 6; side++) {
                Matrix4f mat = new Matrix4f();
                switch (side) {
                    case 0 -> {} // Bottom (-Y)
                    case 1 -> mat.rotationX((float) Math.PI).rotateY((float) Math.PI); // Top (+Y)
                    case 2 -> mat.rotationZ((float) (-Math.PI * 0.5)).rotateY((float) (Math.PI * 0.5)); // West (-X)
                    case 3 -> mat.rotationZ((float) (Math.PI * 0.5)).rotateY((float) (-Math.PI * 0.5)); // East (+X)
                    case 4 -> mat.rotationX((float) (Math.PI * 0.5)); // North (-Z)
                    case 5 -> mat.rotationX((float) (-Math.PI * 0.5)).rotateY((float) Math.PI); // South (+Z)
                    default -> {}
                }
                int col = side % 3;
                int row = side / 3;
                float u0 = col / 3.0F;
                float u1 = (col + 1) / 3.0F;
                float v0 = row * 0.5F;
                float v1 = (row + 1) * 0.5F;

                emitSkyVertex(builder, mat, -d, -d, -d, u0, v0, includeColor);
                emitSkyVertex(builder, mat, -d, -d, d, u0, v1, includeColor);
                emitSkyVertex(builder, mat, d, -d, d, u1, v1, includeColor);
                emitSkyVertex(builder, mat, d, -d, -d, u1, v0, includeColor);
            }
            try (BuiltBuffer built = builder.end()) {
                return RenderSystem.getDevice().createBuffer(
                        () -> includeColor ? "Jello Custom Skybox PTC VB" : "Jello Custom Skybox PT VB",
                        GpuBuffer.USAGE_VERTEX,
                        built.getBuffer()
                );
            }
        } catch (Throwable t) {
            Client.LOGGER.warn("Failed to create Custom Skybox GPU buffer (color={})", includeColor, t);
            return null;
        }
    }

    private static void emitSkyVertex(BufferBuilder builder, Matrix4f mat,
                                      float x, float y, float z, float u, float v, boolean includeColor) {
        if (includeColor) {
            builder.vertex(mat, x, y, z).texture(u, v).color(0xFFFFFFFF);
        } else {
            builder.vertex(mat, x, y, z).texture(u, v);
        }
    }
}
