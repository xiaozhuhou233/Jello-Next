package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.util.render.image.ImageUtils;
import io.github.sst.remake.util.render.image.Resources;
import org.newdawn.slick.opengl.texture.Texture;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * Loads and prepares clean transparent anime character standees and circular bust avatars
 * exclusively for Jello Next (strictly isolated from Classic Jello).
 *
 * Processing pipeline per character PNG:
 * 1) Boundary flood-fill removes the high-saturation promotional hard drop-shadow rim
 *    baked into the raw official web PNGs (zero neon halo!).
 * 2) Subtle low-saturation Morandi editorial color grading harmonizes the character
 *    with Jello Next's calm frosted-glass palette.
 * 3) Auto-trims empty transparent margins for pixel-accurate ClickGUI placement.
 * 4) Generates a crisp 96x96 face-centered circular avatar for HUD & ClickGUI accents.
 */
public final class CharacterStandeeManager {
    public enum Character {
        BOCCHI("Bocchi", "Hitori Gotoh", "jello/menu/standees/bocchi.png", 0.16F, 0.50F, 0x2A2125),
        NIJIKA("Nijika", "Nijika Ijichi", "jello/menu/standees/nijika.png", 0.16F, 0.45F, 0x26251F),
        RYO("Ryo", "Ryo Yamada", "jello/menu/standees/ryo.png", 0.15F, 0.40F, 0x1E222B),
        KITA("Kita", "Ikuyo Kita", "jello/menu/standees/kita.png", 0.14F, 0.43F, 0x2A2022);

        public final String displayName;
        public final String fullName;
        public final String resourcePath;
        final float faceCenterYRatio;
        final float faceCenterXRatio;
        final int avatarBackdropRgb;

        Character(String displayName, String fullName, String resourcePath,
                  float faceCenterYRatio, float faceCenterXRatio, int avatarBackdropRgb) {
            this.displayName = displayName;
            this.fullName = fullName;
            this.resourcePath = resourcePath;
            this.faceCenterYRatio = faceCenterYRatio;
            this.faceCenterXRatio = faceCenterXRatio;
            this.avatarBackdropRgb = avatarBackdropRgb;
        }
    }

    public static final class StandeeAsset {
        public final Character character;
        public final Texture standeeTexture;
        public final Texture bustTexture;
        public final Texture avatarTexture;
        public final Texture[] animatedFrames;
        public final int[] frameDelaysMs;
        public final int width;
        public final int height;
        public final int bustWidth;
        public final int bustHeight;

        StandeeAsset(Character character, Texture standeeTexture, Texture bustTexture, Texture avatarTexture,
                     Texture[] animatedFrames, int[] frameDelaysMs,
                     int width, int height, int bustWidth, int bustHeight) {
            this.character = character;
            this.standeeTexture = standeeTexture;
            this.bustTexture = bustTexture;
            this.avatarTexture = avatarTexture;
            this.animatedFrames = animatedFrames;
            this.frameDelaysMs = frameDelaysMs;
            this.width = Math.max(1, width);
            this.height = Math.max(1, height);
            this.bustWidth = Math.max(1, bustWidth);
            this.bustHeight = Math.max(1, bustHeight);
        }

        public float aspectRatio() {
            return (float) width / Math.max(1.0F, (float) height);
        }

        public float bustAspectRatio() {
            return (float) bustWidth / Math.max(1.0F, (float) bustHeight);
        }

        /** Returns the live current animated GIF frame if a custom GIF standee is loaded, else the feathered bust. */
        public Texture activeBustFrame() {
            if (animatedFrames != null && animatedFrames.length > 1 && frameDelaysMs != null) {
                long total = 0L;
                for (int d : frameDelaysMs) total += Math.max(30, d);
                if (total > 0L) {
                    long pos = Math.floorMod(System.currentTimeMillis(), total);
                    long acc = 0L;
                    for (int i = 0; i < animatedFrames.length; i++) {
                        acc += Math.max(30, frameDelaysMs[i]);
                        if (pos < acc) return animatedFrames[i];
                    }
                }
            }
            return bustTexture != null ? bustTexture : standeeTexture;
        }
    }

    public static final CharacterStandeeManager INSTANCE = new CharacterStandeeManager();

    private final Map<Character, StandeeAsset> cache = new EnumMap<>(Character.class);

    private CharacterStandeeManager() {
    }

    /** Resolves the currently active character according to VisualThemeModule.standee (or null if Off). */
    public Character resolveActiveCharacter() {
        String mode = VisualThemeModule.standeeMode();
        if (mode == null || mode.equalsIgnoreCase("Off")) {
            return null;
        }
        String norm = mode.trim().toLowerCase(Locale.ROOT);
        if (norm.equals("bocchi")) return Character.BOCCHI;
        if (norm.equals("nijika")) return Character.NIJIKA;
        if (norm.equals("ryo")) return Character.RYO;
        if (norm.equals("kita")) return Character.KITA;

        // "Auto": follow active wallpaper preset seamlessly
        MenuBackgroundManager.BackgroundPreset preset = MenuBackgroundManager.INSTANCE.activePreset();
        if (preset != null && preset.id != null) {
            String pid = preset.id.toLowerCase(Locale.ROOT);
            if (pid.contains("nijika")) return Character.NIJIKA;
            if (pid.contains("ryo")) return Character.RYO;
            if (pid.contains("kessoku") || pid.contains("kita")) return Character.KITA;
        }
        return Character.BOCCHI;
    }

    public synchronized StandeeAsset activeAsset() {
        Character ch = resolveActiveCharacter();
        return ch != null ? get(ch) : null;
    }

    public synchronized StandeeAsset get(Character ch) {
        if (ch == null) return null;
        if (cache.containsKey(ch)) {
            return cache.get(ch);
        }
        try (InputStream stream = Resources.readInputStream(ch.resourcePath)) {
            BufferedImage raw = ImageIO.read(stream);
            if (raw == null) {
                cache.put(ch, null);
                return null;
            }
            BufferedImage cleaned = cleanAndHarmonizeStandee(raw);
            BufferedImage trimmed = trimTransparentBounds(cleaned, 4);
            BufferedImage bust = buildFeatheredUpperBust(trimmed);
            BufferedImage avatar = buildCircularAvatar(trimmed, ch, 96);

            String key = ch.name().toLowerCase(Locale.ROOT);
            Texture standeeTex = ImageUtils.createTexture("jello_next_standee_" + key, trimmed);
            Texture bustTex = ImageUtils.createTexture("jello_next_bust_" + key, bust);
            Texture avatarTex = ImageUtils.createTexture("jello_next_avatar_" + key, avatar);

            // Optional user-supplied animated GIF standee in jello-remake/standees/<name>.gif
            Texture[] animFrames = null;
            int[] animDelays = null;
            java.io.File customGif = new java.io.File(new java.io.File(io.github.sst.remake.util.client.ConfigUtils.CLIENT_FOLDER, "standees"), key + ".gif");
            if (customGif.isFile()) {
                Object[] decoded = loadAnimatedGifStandee(customGif, key);
                if (decoded != null) {
                    animFrames = (Texture[]) decoded[0];
                    animDelays = (int[]) decoded[1];
                }
            }

            StandeeAsset asset = new StandeeAsset(ch, standeeTex, bustTex, avatarTex,
                    animFrames, animDelays,
                    trimmed.getWidth(), trimmed.getHeight(), bust.getWidth(), bust.getHeight());
            cache.put(ch, asset);
            return asset;
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to load character standee {}", ch.displayName, e);
            cache.put(ch, null);
            return null;
        }
    }

    /**
     * Strips the high-saturation promotional outer drop-shadow silhouette via boundary flood-fill
     * and applies gentle low-saturation Morandi editorial harmonization so the artwork sits
     * naturally alongside frosted glass without neon harshness.
     */
    private static BufferedImage cleanAndHarmonizeStandee(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] px = src.getRGB(0, 0, w, h, null, 0, w);

        // 1) Boundary flood-fill: peel away ONLY ultra-saturated flat promotional shadow pixels
        //    (S >= 0.80, V >= 0.72) touching the transparent exterior. Internal character artwork
        //    is completely protected by the dark anime lineart boundary!
        boolean[] visited = new boolean[w * h];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        float[] hsb = new float[3];

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int idx = y * w + x;
                int a = (px[idx] >>> 24) & 0xFF;
                if (a < 20) {
                    visited[idx] = true;
                    // Seed neighbors of transparent exterior
                    if (x > 0 && ((px[idx - 1] >>> 24) & 0xFF) >= 20) queue.add(idx - 1);
                    if (x + 1 < w && ((px[idx + 1] >>> 24) & 0xFF) >= 20) queue.add(idx + 1);
                    if (y > 0 && ((px[idx - w] >>> 24) & 0xFF) >= 20) queue.add(idx - w);
                    if (y + 1 < h && ((px[idx + w] >>> 24) & 0xFF) >= 20) queue.add(idx + w);
                }
            }
        }

        while (!queue.isEmpty()) {
            int idx = queue.poll();
            if (visited[idx]) continue;
            int argb = px[idx];
            int a = (argb >>> 24) & 0xFF;
            if (a < 20) {
                visited[idx] = true;
                continue;
            }
            int r = (argb >> 16) & 0xFF;
            int g = (argb >> 8) & 0xFF;
            int b = argb & 0xFF;
            Color.RGBtoHSB(r, g, b, hsb);
            boolean isNeonShadowRim = hsb[1] >= 0.78F && hsb[2] >= 0.68F;
            boolean isSemiFringe = a < 185 && hsb[1] >= 0.55F && hsb[2] >= 0.60F;
            if (isNeonShadowRim || isSemiFringe) {
                visited[idx] = true;
                px[idx] = 0x00000000;
                int x = idx % w;
                int y = idx / w;
                if (x > 0 && !visited[idx - 1]) queue.add(idx - 1);
                if (x + 1 < w && !visited[idx + 1]) queue.add(idx + 1);
                if (y > 0 && !visited[idx - w]) queue.add(idx - w);
                if (y + 1 < h && !visited[idx + w]) queue.add(idx + w);
            }
        }

        // 2) Gentle low-saturation Morandi harmonization across remaining visible character pixels
        for (int i = 0; i < px.length; i++) {
            int argb = px[i];
            int a = (argb >>> 24) & 0xFF;
            if (a == 0) continue;
            int r = (argb >> 16) & 0xFF;
            int g = (argb >> 8) & 0xFF;
            int b = argb & 0xFF;
            Color.RGBtoHSB(r, g, b, hsb);
            // Softly desaturate vivid tones while preserving crisp dark lineart & clean skin tones
            float satScale = hsb[1] > 0.45F ? 0.74F : 0.86F;
            float newSat = Math.min(0.62F, hsb[1] * satScale);
            float newVal = hsb[2] > 0.94F ? (0.94F + (hsb[2] - 0.94F) * 0.5F) : hsb[2];
            int rgb = Color.HSBtoRGB(hsb[0], newSat, newVal) & 0x00FFFFFF;
            px[i] = (a << 24) | rgb;
        }

        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, px, 0, w);
        return out;
    }

    private static BufferedImage trimTransparentBounds(BufferedImage img, int pad) {
        int w = img.getWidth();
        int h = img.getHeight();
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (((img.getRGB(x, y) >>> 24) & 0xFF) > 12) {
                    if (x < minX) minX = x;
                    if (y < minY) minY = y;
                    if (x > maxX) maxX = x;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) return img;
        int x0 = Math.max(0, minX - pad);
        int y0 = Math.max(0, minY - pad);
        int cw = Math.min(w - x0, (maxX - minX + 1) + pad * 2);
        int ch = Math.min(h - y0, (maxY - minY + 1) + pad * 2);
        BufferedImage sub = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sub.createGraphics();
        g.drawImage(img, 0, 0, cw, ch, x0, y0, x0 + cw, y0 + ch, null);
        g.dispose();
        return sub;
    }

    /**
     * Crops a crisp waist-up / upper-body bust (top 56% of the cleaned character standee),
     * pre-filters via multi-step Bicubic to crisp 2x sidebar resolution (~320px wide) with
     * subtle anime lineart unsharp-mask sharpening so hair/eyes stay razor-sharp (zero GL minification blur!),
     * and feathers the bottom 24% alpha smoothly to zero.
     */
    private static BufferedImage buildFeatheredUpperBust(BufferedImage trimmed) {
        int w = trimmed.getWidth();
        int h = trimmed.getHeight();
        int cropH = Math.max(64, Math.min(h, Math.round(h * 0.56F)));
        BufferedImage rawCrop = new BufferedImage(w, cropH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gc = rawCrop.createGraphics();
        gc.drawImage(trimmed, 0, 0, w, cropH, 0, 0, w, cropH, null);
        gc.dispose();

        // Multi-step high-quality Bicubic pre-filter to crisp ~320px width (exact 2x for ~160px sidebar display)
        int targetW = Math.min(w, 320);
        int targetH = Math.max(64, Math.round((float) cropH * targetW / Math.max(1, w)));
        BufferedImage scaled = multiStepBicubic(rawCrop, targetW, targetH);

        // Subtle anime lineart unsharp mask (preserves alpha, crispens hair & eyes cleanly without ringing)
        BufferedImage sharp = sharpenLineart(scaled, 0.42F);

        int sw = sharp.getWidth();
        int sh = sharp.getHeight();
        int fadeStart = Math.round(sh * 0.72F);
        int fadeSpan = Math.max(1, sh - fadeStart);
        for (int y = fadeStart; y < sh; y++) {
            float t = (float) (y - fadeStart) / fadeSpan;
            float smooth = t * t * (3.0F - 2.0F * t);
            float yMul = Math.max(0.0F, 1.0F - smooth);
            for (int x = 0; x < sw; x++) {
                int argb = sharp.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                if (a == 0) continue;
                int na = Math.max(0, Math.min(255, Math.round(a * yMul)));
                sharp.setRGB(x, y, (na << 24) | (argb & 0x00FFFFFF));
            }
        }
        return sharp;
    }

    private static BufferedImage multiStepBicubic(BufferedImage src, int targetW, int targetH) {
        BufferedImage cur = src;
        int cw = src.getWidth();
        int ch = src.getHeight();
        while (cw > targetW * 1.5F || ch > targetH * 1.5F) {
            cw = Math.max(targetW, Math.round(cw * 0.65F));
            ch = Math.max(targetH, Math.round(ch * 0.65F));
            BufferedImage next = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
            g.drawImage(cur, 0, 0, cw, ch, null);
            g.dispose();
            cur = next;
        }
        if (cw == targetW && ch == targetH) return cur;
        BufferedImage fin = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = fin.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
        g.drawImage(cur, 0, 0, targetW, targetH, null);
        g.dispose();
        return fin;
    }

    private static BufferedImage sharpenLineart(BufferedImage src, float amount) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] in = src.getRGB(0, 0, w, h, null, 0, w);
        int[] out = new int[in.length];
        System.arraycopy(in, 0, out, 0, in.length);
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int idx = y * w + x;
                int c = in[idx];
                int a = (c >>> 24) & 0xFF;
                if (a < 200) continue; // never sharpen semi-transparent boundary pixels (avoids edge halos)
                int aL = (in[idx - 1] >>> 24) & 0xFF;
                int aR = (in[idx + 1] >>> 24) & 0xFF;
                int aU = (in[idx - w] >>> 24) & 0xFF;
                int aD = (in[idx + w] >>> 24) & 0xFF;
                if (aL < 200 || aR < 200 || aU < 200 || aD < 200) continue;

                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                int avgR = (((in[idx - 1] >> 16) & 0xFF) + ((in[idx + 1] >> 16) & 0xFF)
                        + ((in[idx - w] >> 16) & 0xFF) + ((in[idx + w] >> 16) & 0xFF)) >> 2;
                int avgG = (((in[idx - 1] >> 8) & 0xFF) + ((in[idx + 1] >> 8) & 0xFF)
                        + ((in[idx - w] >> 8) & 0xFF) + ((in[idx + w] >> 8) & 0xFF)) >> 2;
                int avgB = ((in[idx - 1] & 0xFF) + (in[idx + 1] & 0xFF)
                        + (in[idx - w] & 0xFF) + (in[idx + w] & 0xFF)) >> 2;

                int nr = Math.max(0, Math.min(255, Math.round(r + (r - avgR) * amount)));
                int ng = Math.max(0, Math.min(255, Math.round(g + (g - avgG) * amount)));
                int nb = Math.max(0, Math.min(255, Math.round(b + (b - avgB) * amount)));
                out[idx] = (a << 24) | (nr << 16) | (ng << 8) | nb;
            }
        }
        BufferedImage res = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        res.setRGB(0, 0, w, h, out, 0, w);
        return res;
    }

    private static Object[] loadAnimatedGifStandee(java.io.File gifFile, String key) {
        try (javax.imageio.stream.ImageInputStream iis = ImageIO.createImageInputStream(gifFile)) {
            var readers = ImageIO.getImageReadersByFormatName("gif");
            if (!readers.hasNext()) return null;
            var reader = readers.next();
            try {
                reader.setInput(iis, false);
                int count = Math.min(48, reader.getNumImages(true));
                if (count < 2) return null;
                Texture[] textures = new Texture[count];
                int[] delays = new int[count];
                for (int i = 0; i < count; i++) {
                    BufferedImage frame = reader.read(i);
                    textures[i] = ImageUtils.createTexture("jello_next_gif_" + key + "_" + i, frame);
                    delays[i] = 75;
                    try {
                        var meta = reader.getImageMetadata(i);
                        var root = (javax.imageio.metadata.IIOMetadataNode) meta.getAsTree(meta.getNativeMetadataFormatName());
                        for (int k = 0; k < root.getLength(); k++) {
                            if ("GraphicControlExtension".equals(root.item(k).getNodeName())) {
                                String d = ((javax.imageio.metadata.IIOMetadataNode) root.item(k)).getAttribute("delayTime");
                                if (d != null && !d.isEmpty()) delays[i] = Math.max(30, Integer.parseInt(d) * 10);
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
                return new Object[]{textures, delays};
            } finally {
                reader.dispose();
            }
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to load animated GIF standee {}", gifFile.getName(), e);
            return null;
        }
    }

    private static BufferedImage buildCircularAvatar(BufferedImage trimmed, Character ch, int size) {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

        g.setClip(new Ellipse2D.Float(1.0F, 1.0F, size - 2.0F, size - 2.0F));
        g.setColor(new Color((ch.avatarBackdropRgb >> 16) & 0xFF,
                (ch.avatarBackdropRgb >> 8) & 0xFF,
                ch.avatarBackdropRgb & 0xFF, 235));
        g.fillRect(0, 0, size, size);

        // Crop tightly around the character's head & upper shoulders
        int w = trimmed.getWidth();
        int h = trimmed.getHeight();
        int cropSize = Math.max(64, Math.round(Math.min(w * 0.72F, h * 0.25F)));
        int cx = Math.round(w * ch.faceCenterXRatio);
        int cy = Math.round(h * ch.faceCenterYRatio);
        int sx0 = Math.max(0, Math.min(w - cropSize, cx - cropSize / 2));
        int sy0 = Math.max(0, Math.min(h - cropSize, cy - cropSize / 2));
        int sx1 = Math.min(w, sx0 + cropSize);
        int sy1 = Math.min(h, sy0 + cropSize);

        g.drawImage(trimmed, 0, 0, size, size, sx0, sy0, sx1, sy1, null);
        g.dispose();
        return out;
    }
}
