package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.render.image.ImageUtils;
import io.github.sst.remake.util.render.image.Resources;
import org.newdawn.slick.opengl.texture.Texture;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Manages built-in anime wallpaper presets, user-imported custom backgrounds
 * (stored in jello-remake/backgrounds/), and real-time dynamic color extraction
 * for harmonious masks, accent lines, and frosted-glass capsules on the Jello Next
 * Main Menu.
 */
public final class MenuBackgroundManager {
    public static final class DynamicThemeColors {
        public final int accentRgb;
        public final int secondaryAccentRgb;
        public final int hoverMaskRgb;
        public final int dimMaskRgb;
        public final int leftTintRgb;
        public final int rightTintRgb;
        public final int capsuleTintRgb;
        public final int lineGlowRgb;
        public final float avgLuminance;

        public DynamicThemeColors(int accentRgb, int secondaryAccentRgb,
                                  int hoverMaskRgb, int dimMaskRgb,
                                  int leftTintRgb, int rightTintRgb,
                                  int capsuleTintRgb, int lineGlowRgb,
                                  float avgLuminance) {
            this.accentRgb = accentRgb & 0x00FFFFFF;
            this.secondaryAccentRgb = secondaryAccentRgb & 0x00FFFFFF;
            this.hoverMaskRgb = hoverMaskRgb & 0x00FFFFFF;
            this.dimMaskRgb = dimMaskRgb & 0x00FFFFFF;
            this.leftTintRgb = leftTintRgb & 0x00FFFFFF;
            this.rightTintRgb = rightTintRgb & 0x00FFFFFF;
            this.capsuleTintRgb = capsuleTintRgb & 0x00FFFFFF;
            this.lineGlowRgb = lineGlowRgb & 0x00FFFFFF;
            this.avgLuminance = avgLuminance;
        }

        public static DynamicThemeColors fallback() {
            return new DynamicThemeColors(
                    0xF2A6B8, 0x8EB8E5,
                    0xF4B6C5, 0x1A1216,
                    0xE8A2B3, 0x99B4D4,
                    0x191418, 0xFFD9E3,
                    0.45F
            );
        }
    }

    public static final class BackgroundPreset {
        public final String id;
        public final String displayName;
        public final String subtitle;
        public final String resourcePath;
        public final File customFile;
        public final boolean builtin;
        public final boolean video;

        private Texture fullTexture;
        private Texture thumbTexture;
        private Texture cornerGhostTexture;
        private VideoBackgroundPlayer videoPlayer;
        private int width = 1920;
        private int height = 1080;
        private DynamicThemeColors colors;
        private boolean loadAttempted;

        BackgroundPreset(String id, String displayName, String subtitle,
                         String resourcePath, File customFile, boolean builtin, boolean video) {
            this.id = id;
            this.displayName = displayName;
            this.subtitle = subtitle;
            this.resourcePath = resourcePath;
            this.customFile = customFile;
            this.builtin = builtin;
            this.video = video;
        }

        public int width() {
            if (video && videoPlayer != null && videoPlayer.width() > 0) {
                return videoPlayer.width();
            }
            return width;
        }

        public int height() {
            if (video && videoPlayer != null && videoPlayer.height() > 0) {
                return videoPlayer.height();
            }
            return height;
        }

        public DynamicThemeColors colors() {
            if (video && videoPlayer != null && videoPlayer.liveColors() != null) {
                colors = videoPlayer.liveColors();
                return colors;
            }
            if (colors == null) {
                ensureLoaded();
            }
            return colors != null ? colors : DynamicThemeColors.fallback();
        }

        public VideoBackgroundPlayer videoPlayer() {
            if (!video || customFile == null) return null;
            if (videoPlayer == null) {
                videoPlayer = new VideoBackgroundPlayer(customFile);
            }
            return videoPlayer;
        }

        public Texture fullTexture() {
            ensureLoaded();
            return fullTexture;
        }

        public Texture thumbTexture() {
            ensureLoaded();
            return thumbTexture != null ? thumbTexture : fullTexture;
        }

        /** Monochrome radially-feathered corner ghost extracted from the real wallpaper artwork. */
        public Texture cornerGhostTexture() {
            ensureLoaded();
            return cornerGhostTexture;
        }

        void ensureLoaded() {
            if (loadAttempted) return;
            loadAttempted = true;
            try {
                BufferedImage img = video ? VideoBackgroundPlayer.extractFirstFrame(customFile) : readImage();
                if (img == null) {
                    colors = DynamicThemeColors.fallback();
                    return;
                }
                width = Math.max(1, img.getWidth());
                height = Math.max(1, img.getHeight());
                colors = extractDynamicColors(img);

                // Clamp massive user wallpapers to 2560px max edge for crisp quality + fast GPU upload
                BufferedImage uploadImg = downscaleIfHuge(img, 2560);
                fullTexture = ImageUtils.createTexture("next_menu_bg_" + safeKey(id), uploadImg);

                // Small 240x135 cover-cropped thumbnail for the Presets drawer
                BufferedImage thumb = createCoverThumbnail(uploadImg, 240, 135);
                thumbTexture = ImageUtils.createTexture("next_menu_thumb_" + safeKey(id), thumb);

                // Subtle monochrome feathered corner cutout for ClickGUI glass backdrop ghost
                BufferedImage ghost = createMonochromeCornerGhost(uploadImg, 320, 220);
                cornerGhostTexture = ImageUtils.createTexture("next_menu_ghost_" + safeKey(id), ghost);
            } catch (Exception e) {
                Client.LOGGER.warn("Failed to load Jello Next background preset '{}'", id, e);
                colors = DynamicThemeColors.fallback();
            }
        }

        private BufferedImage readImage() throws Exception {
            if (builtin && resourcePath != null) {
                try (InputStream stream = Resources.readInputStream(resourcePath)) {
                    return ImageIO.read(stream);
                }
            }
            if (customFile != null && customFile.isFile()) {
                return ImageIO.read(customFile);
            }
            return null;
        }

        void stopVideo() {
            if (videoPlayer != null) {
                videoPlayer.stop();
            }
        }

        void dispose() {
            if (videoPlayer != null) {
                videoPlayer.disposeGl();
                videoPlayer = null;
            }
            if (fullTexture != null) {
                try {
                    fullTexture.release();
                } catch (Exception ignored) {
                }
                fullTexture = null;
            }
            if (thumbTexture != null) {
                try {
                    thumbTexture.release();
                } catch (Exception ignored) {
                }
                thumbTexture = null;
            }
            if (cornerGhostTexture != null) {
                try {
                    cornerGhostTexture.release();
                } catch (Exception ignored) {
                }
                cornerGhostTexture = null;
            }
            loadAttempted = false;
        }
    }

    public static final MenuBackgroundManager INSTANCE = new MenuBackgroundManager();

    private final Map<String, BackgroundPreset> presets = new LinkedHashMap<>();
    private String activeId = "preset:bocchi_pink";
    private boolean initialized = false;
    private final AtomicBoolean pickerOpen = new AtomicBoolean(false);
    private final AtomicReference<File> pendingImportedFile = new AtomicReference<>(null);
    private volatile String statusNotice = null;
    private volatile long statusNoticeNs = 0L;

    private MenuBackgroundManager() {
    }

    public synchronized void ensureInitialized() {
        if (!initialized) {
            initialized = true;
            registerBuiltins();
            scanCustomFolder();
            if (Client.INSTANCE != null && Client.INSTANCE.configManager != null) {
                String saved = Client.INSTANCE.configManager.nextMenuBackground;
                if (saved != null && presets.containsKey(saved)) {
                    activeId = saved;
                }
            }
        }
    }

    private void registerBuiltins() {
        addBuiltin("preset:bocchi_pink", "Bocchi Pink", "Bocchi the Rock!", "jello/menu/presets/bocchi_pink.jpg");
        addBuiltin("preset:nijika_vending", "Nijika Night", "Vending Glow", "jello/menu/presets/nijika_vending.jpg");
        addBuiltin("preset:ryo_balcony", "Ryo City", "Midnight Balcony", "jello/menu/presets/ryo_balcony.jpg");
        addBuiltin("preset:kessoku_band", "Kessoku Band", "Spotlight Live", "jello/menu/presets/kessoku_band.jpg");
    }

    private void addBuiltin(String id, String name, String subtitle, String resourcePath) {
        presets.put(id, new BackgroundPreset(id, name, subtitle, resourcePath, null, true, false));
    }

    public synchronized void scanCustomFolder() {
        File folder = ConfigUtils.BACKGROUNDS_FOLDER;
        if (!folder.exists()) {
            folder.mkdirs();
        }
        File[] files = folder.listFiles();
        if (files == null) return;
        Arrays.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File f : files) {
            if (f.isDirectory()) {
                // Frame-sequence video preset folder (contains PNG/JPG frames)
                File[] frames = f.listFiles(ff -> ff.isFile() && isStaticImageFile(ff.getName()));
                if (frames != null && frames.length >= 2) {
                    String id = "video_dir:" + f.getName();
                    if (!presets.containsKey(id)) {
                        String cleanName = sanitizeDisplayName(f.getName());
                        presets.put(id, new BackgroundPreset(id, cleanName, "Frame Sequence", null, f, false, true));
                    }
                }
                continue;
            }
            if (!f.isFile()) continue;
            boolean isImg = isStaticImageFile(f.getName());
            boolean isVid = VideoBackgroundPlayer.isVideoExtension(f.getName());
            if (!isImg && !isVid) continue;
            String id = (isVid ? "video:" : "custom:") + f.getName();
            if (!presets.containsKey(id)) {
                String cleanName = sanitizeDisplayName(f.getName());
                presets.put(id, new BackgroundPreset(id, cleanName, isVid ? "Live Video" : "Custom Image", null, f, false, isVid));
            }
        }
    }

    private static boolean isStaticImageFile(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg");
    }

    private static String sanitizeDisplayName(String fileName) {
        int dot = fileName.lastIndexOf('.');
        String cleanName = dot > 0 ? fileName.substring(0, dot) : fileName;
        cleanName = cleanName.replace('_', ' ').replace('-', ' ');
        return cleanName.length() > 18 ? cleanName.substring(0, 18) : cleanName;
    }

    public synchronized void stopAllVideos() {
        for (BackgroundPreset p : presets.values()) {
            p.stopVideo();
        }
    }

    public synchronized List<BackgroundPreset> allPresets() {
        ensureInitialized();
        return new ArrayList<>(presets.values());
    }

    public synchronized BackgroundPreset activePreset() {
        ensureInitialized();
        pollPendingImport();
        BackgroundPreset preset = presets.get(activeId);
        if (preset == null && !presets.isEmpty()) {
            preset = presets.values().iterator().next();
            activeId = preset.id;
        }
        return preset;
    }

    public synchronized float activeAccentHue() {
        BackgroundPreset p = activePreset();
        int rgb = (p != null ? p.colors() : DynamicThemeColors.fallback()).accentRgb;
        float[] hsb = Color.RGBtoHSB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, null);
        return hsb[0];
    }

    public synchronized String activePresetDisplayName() {
        BackgroundPreset p = activePreset();
        return p != null ? p.displayName : "Default";
    }

    public synchronized Texture activeCornerGhostTexture() {
        BackgroundPreset p = activePreset();
        return p != null ? p.cornerGhostTexture() : null;
    }

    public synchronized boolean selectPreset(String id) {
        ensureInitialized();
        if (id == null || !presets.containsKey(id)) return false;
        if (!id.equals(activeId)) {
            BackgroundPreset old = presets.get(activeId);
            if (old != null) old.stopVideo();
        }
        activeId = id;
        BackgroundPreset p = presets.get(id);
        if (p != null) {
            p.ensureLoaded();
            if (p.video) {
                VideoBackgroundPlayer vp = p.videoPlayer();
                if (vp != null) vp.start();
            }
        }
        if (Client.INSTANCE != null && Client.INSTANCE.configManager != null) {
            Client.INSTANCE.configManager.nextMenuBackground = activeId;
            Client.INSTANCE.configManager.saveClientConfig();
        }
        return true;
    }

    public synchronized void cyclePreset() {
        ensureInitialized();
        List<String> keys = new ArrayList<>(presets.keySet());
        if (keys.isEmpty()) return;
        int idx = keys.indexOf(activeId);
        String next = keys.get((idx + 1) % keys.size());
        selectPreset(next);
    }

    public synchronized boolean importCustomFile(File sourceFile) {
        ensureInitialized();
        if (sourceFile == null || !sourceFile.isFile()) return false;
        boolean isImg = isStaticImageFile(sourceFile.getName());
        boolean isVid = VideoBackgroundPlayer.isVideoExtension(sourceFile.getName());
        if (!isImg && !isVid) {
            setStatusNotice("Supported: PNG, JPG, MP4, WEBM, MOV, MKV, GIF");
            return false;
        }
        try {
            File folder = ConfigUtils.BACKGROUNDS_FOLDER;
            if (!folder.exists()) folder.mkdirs();

            String safeName = sourceFile.getName().replaceAll("[^a-zA-Z0-9._-]", "_");
            File target = new File(folder, safeName);
            if (!sourceFile.getCanonicalFile().equals(target.getCanonicalFile())) {
                Files.copy(sourceFile.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }

            String id = (isVid ? "video:" : "custom:") + target.getName();
            BackgroundPreset prev = presets.get(id);
            if (prev != null) prev.dispose();

            String cleanName = sanitizeDisplayName(target.getName());
            BackgroundPreset preset = new BackgroundPreset(id, cleanName, isVid ? "Live Video" : "Custom Image", null, target, false, isVid);
            presets.put(id, preset);
            selectPreset(id);
            setStatusNotice((isVid ? "Loaded video: " : "Loaded background: ") + cleanName);
            return true;
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to import custom menu background {}", sourceFile, e);
            setStatusNotice("Failed to import media");
            return false;
        }
    }

    /**
     * Opens a non-blocking native Windows file picker on a background daemon thread so the
     * OpenGL render thread never stalls. The chosen image is applied on the next render frame.
     */
    public void openReplaceBackgroundDialog() {
        if (!pickerOpen.compareAndSet(false, true)) {
            return;
        }
        Thread t = new Thread(() -> {
            try {
                File picked = showNativeImageChooser();
                if (picked != null && picked.isFile()) {
                    pendingImportedFile.set(picked);
                }
            } catch (Exception e) {
                Client.LOGGER.warn("Background image picker failed", e);
                setStatusNotice("Unable to open file dialog");
            } finally {
                pickerOpen.set(false);
            }
        }, "jello-bg-picker");
        t.setDaemon(true);
        t.start();
    }

    public boolean isPickerOpen() {
        return pickerOpen.get();
    }

    public synchronized BackgroundPreset pollPendingImport() {
        File f = pendingImportedFile.getAndSet(null);
        if (f != null) {
            importCustomFile(f);
            return presets.get(activeId);
        }
        return null;
    }

    public String activeStatusNotice() {
        String msg = statusNotice;
        if (msg == null) return null;
        if (System.nanoTime() - statusNoticeNs > 3_500_000_000L) {
            statusNotice = null;
            return null;
        }
        return msg;
    }

    public void setStatusNotice(String msg) {
        this.statusNotice = msg;
        this.statusNoticeNs = System.nanoTime();
    }

    private static File showNativeImageChooser() throws Exception {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            String psScript =
                    "Add-Type -AssemblyName System.Windows.Forms; " +
                    "$d = New-Object System.Windows.Forms.OpenFileDialog; " +
                    "$d.Title = 'Select Jello Next Background (Image or Video)'; " +
                    "$d.Filter = 'Media Files (*.png;*.jpg;*.jpeg;*.mp4;*.webm;*.mov;*.mkv;*.gif)|*.png;*.jpg;*.jpeg;*.mp4;*.webm;*.mov;*.mkv;*.gif|All Files (*.*)|*.*'; " +
                    "$d.Multiselect = $false; " +
                    "if ($d.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) { Write-Output $d.FileName }";
            ProcessBuilder pb = new ProcessBuilder(
                    "powershell.exe", "-NoProfile", "-STA", "-Command", psScript
            );
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            String selected = null;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty() && new File(trimmed).isFile()) {
                        selected = trimmed;
                    }
                }
            }
            proc.waitFor();
            return selected != null ? new File(selected) : null;
        }
        return null;
    }

    /**
     * Dynamically analyzes the background image via hue-saturation-luminance histogram
     * quantization to derive cohesive accent, hover glow veil, non-hovered dim veil,
     * split-half localized tints, and acrylic capsule tint.
     */
    public static DynamicThemeColors extractDynamicColorsFromRgba(byte[] rgba, int w, int h) {
        if (rgba == null || w <= 0 || h <= 0 || rgba.length < w * h * 4) return DynamicThemeColors.fallback();
        return extractFromSampler(w, h, (px, py) -> {
            int o = (py * w + px) * 4;
            int r = rgba[o] & 0xFF;
            int g = rgba[o + 1] & 0xFF;
            int b = rgba[o + 2] & 0xFF;
            return (r << 16) | (g << 8) | b;
        });
    }

    @FunctionalInterface
    private interface PixelSampler {
        int rgbAt(int x, int y);
    }

    public static DynamicThemeColors extractDynamicColors(BufferedImage img) {
        if (img == null) return DynamicThemeColors.fallback();
        return extractFromSampler(img.getWidth(), img.getHeight(), img::getRGB);
    }

    private static DynamicThemeColors extractFromSampler(int w, int h, PixelSampler sampler) {
        int cols = Math.min(56, Math.max(8, w));
        int rows = Math.min(32, Math.max(8, h));

        final int BINS = 24;
        double[] binWeight = new double[BINS];
        double[] binSin = new double[BINS];
        double[] binCos = new double[BINS];
        double[] binSat = new double[BINS];
        double[] binVal = new double[BINS];

        double[] leftRgb = new double[3];
        double[] rightRgb = new double[3];
        double leftCount = 0.0D, rightCount = 0.0D;
        double totalLuma = 0.0D;
        int totalSamples = 0;

        float[] hsb = new float[3];
        for (int r = 0; r < rows; r++) {
            int py = Math.min(h - 1, (int) ((r + 0.5D) * h / rows));
            for (int c = 0; c < cols; c++) {
                int px = Math.min(w - 1, (int) ((c + 0.5D) * w / cols));
                int rgb = sampler.rgbAt(px, py);
                int red = (rgb >> 16) & 0xFF;
                int green = (rgb >> 8) & 0xFF;
                int blue = rgb & 0xFF;

                float luma = (0.2126F * red + 0.7152F * green + 0.0722F * blue) / 255.0F;
                totalLuma += luma;
                totalSamples++;

                if (c < cols / 2) {
                    leftRgb[0] += red;
                    leftRgb[1] += green;
                    leftRgb[2] += blue;
                    leftCount++;
                } else {
                    rightRgb[0] += red;
                    rightRgb[1] += green;
                    rightRgb[2] += blue;
                    rightCount++;
                }

                Color.RGBtoHSB(red, green, blue, hsb);
                float hue = hsb[0];
                float sat = hsb[1];
                float val = hsb[2];

                if (sat >= 0.14F && val >= 0.14F && val <= 0.98F) {
                    int bin = Math.min(BINS - 1, (int) (hue * BINS));
                    double wgt = Math.pow(sat, 1.35D) * (0.30D + 0.70D * val);
                    // Emphasize center-weighted focal elements slightly
                    double dx = (c + 0.5D) / cols - 0.5D;
                    double dy = (r + 0.5D) / rows - 0.5D;
                    double centerBoost = 1.25D - Math.min(0.45D, Math.hypot(dx, dy));
                    wgt *= centerBoost;

                    double rad = hue * Math.PI * 2.0D;
                    binWeight[bin] += wgt;
                    binSin[bin] += Math.sin(rad) * wgt;
                    binCos[bin] += Math.cos(rad) * wgt;
                    binSat[bin] += sat * wgt;
                    binVal[bin] += val * wgt;
                }
            }
        }

        float avgLuma = totalSamples > 0 ? (float) (totalLuma / totalSamples) : 0.45F;

        int bestBin = -1;
        double bestWeight = 0.0D;
        for (int i = 0; i < BINS; i++) {
            if (binWeight[i] > bestWeight) {
                bestWeight = binWeight[i];
                bestBin = i;
            }
        }

        float primaryHue;
        float primarySat;
        if (bestBin >= 0 && bestWeight > 0.5D) {
            double ang = Math.atan2(binSin[bestBin], binCos[bestBin]);
            if (ang < 0.0D) ang += Math.PI * 2.0D;
            primaryHue = (float) (ang / (Math.PI * 2.0D));
            primarySat = (float) (binSat[bestBin] / binWeight[bestBin]);
        } else {
            // Nearly monochrome image -> cool silver-slate accent
            primaryHue = 0.58F;
            primarySat = 0.18F;
        }

        // Find secondary harmonious hue at least 3 bins (~45 deg) away
        int secondBin = -1;
        double secondWeight = 0.0D;
        for (int i = 0; i < BINS; i++) {
            int dist = Math.min(Math.abs(i - bestBin), BINS - Math.abs(i - bestBin));
            if (bestBin >= 0 && dist < 3) continue;
            if (binWeight[i] > secondWeight) {
                secondWeight = binWeight[i];
                secondBin = i;
            }
        }
        float secondaryHue = primaryHue;
        if (secondBin >= 0 && secondWeight > bestWeight * 0.18D) {
            double ang = Math.atan2(binSin[secondBin], binCos[secondBin]);
            if (ang < 0.0D) ang += Math.PI * 2.0D;
            secondaryHue = (float) (ang / (Math.PI * 2.0D));
        } else {
            secondaryHue = (primaryHue + 0.08F) % 1.0F;
        }

        // Calibrate accent, mask, and acrylic capsule colors strictly to calm low-saturation Morandi harmony
        float calibratedAccentSat = clamp(primarySat * 0.62F, 0.14F, 0.34F);
        float calibratedAccentVal = avgLuma > 0.58F ? 0.88F : 0.86F;
        int accentRgb = Color.HSBtoRGB(primaryHue, calibratedAccentSat, calibratedAccentVal) & 0x00FFFFFF;

        float secSat = clamp(primarySat * 0.55F, 0.12F, 0.30F);
        int secondaryRgb = Color.HSBtoRGB(secondaryHue, secSat, 0.84F) & 0x00FFFFFF;

        // Luminous hover veil (subtle desaturated artwork-matched wash)
        int hoverMaskRgb = Color.HSBtoRGB(primaryHue, clamp(primarySat * 0.36F, 0.08F, 0.24F), 0.88F) & 0x00FFFFFF;

        // Deep chromatic shadow veil for non-hovered side (calm low-saturation shadow tone)
        int dimMaskRgb = Color.HSBtoRGB(primaryHue, clamp(primarySat * 0.34F, 0.08F, 0.22F), 0.085F) & 0x00FFFFFF;

        // Acrylic capsule dark glass tint harmonizing subtly with wallpaper hue
        int capsuleTintRgb = Color.HSBtoRGB(primaryHue, clamp(primarySat * 0.26F, 0.06F, 0.16F), 0.095F) & 0x00FFFFFF;

        // Soft neutral-tinted hairline glow
        int lineGlowRgb = Color.HSBtoRGB(primaryHue, clamp(primarySat * 0.22F, 0.05F, 0.18F), 0.96F) & 0x00FFFFFF;

        // Localized left/right tints (restrained low-saturation wash)
        int leftTintRgb = localizeSideTint(leftRgb, leftCount, primaryHue, primarySat * 0.55F);
        int rightTintRgb = localizeSideTint(rightRgb, rightCount, secondaryHue, primarySat * 0.55F);

        return new DynamicThemeColors(
                accentRgb, secondaryRgb,
                hoverMaskRgb, dimMaskRgb,
                leftTintRgb, rightTintRgb,
                capsuleTintRgb, lineGlowRgb,
                avgLuma
        );
    }

    private static int localizeSideTint(double[] sumRgb, double count, float fallbackHue, float fallbackSat) {
        if (count <= 0.0D) {
            return Color.HSBtoRGB(fallbackHue, clamp(fallbackSat * 0.50F, 0.12F, 0.40F), 0.88F) & 0x00FFFFFF;
        }
        int r = (int) Math.round(sumRgb[0] / count);
        int g = (int) Math.round(sumRgb[1] / count);
        int b = (int) Math.round(sumRgb[2] / count);
        float[] hsb = Color.RGBtoHSB(r, g, b, null);
        float h = hsb[1] > 0.10F ? hsb[0] : fallbackHue;
        float s = clamp(Math.max(hsb[1], fallbackSat * 0.45F), 0.12F, 0.45F);
        return Color.HSBtoRGB(h, s, 0.90F) & 0x00FFFFFF;
    }

    private static BufferedImage downscaleIfHuge(BufferedImage src, int maxEdge) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= maxEdge && h <= maxEdge) return src;
        double scale = Math.min((double) maxEdge / w, (double) maxEdge / h);
        int nw = Math.max(1, (int) Math.round(w * scale));
        int nh = Math.max(1, (int) Math.round(h * scale));
        BufferedImage dst = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = dst.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, nw, nh, null);
        g.dispose();
        return dst;
    }

    private static BufferedImage createCoverThumbnail(BufferedImage src, int tw, int th) {
        BufferedImage dst = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = dst.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        double srcRatio = (double) src.getWidth() / Math.max(1, src.getHeight());
        double dstRatio = (double) tw / Math.max(1, th);
        int dw, dh, dx, dy;
        if (srcRatio > dstRatio) {
            dh = th;
            dw = (int) Math.round(th * srcRatio);
            dx = (tw - dw) / 2;
            dy = 0;
        } else {
            dw = tw;
            dh = (int) Math.round(tw / srcRatio);
            dx = 0;
            dy = (th - dh) / 2;
        }
        g.drawImage(src, dx, dy, dw, dh, null);
        g.dispose();
        return dst;
    }

    /**
     * Generates an ultra-subtle monochrome high-key corner ghost from the real anime artwork,
     * smoothly feathered to zero alpha along the top and left edges so it dissolves into frosted glass.
     */
    private static BufferedImage createMonochromeCornerGhost(BufferedImage src, int tw, int th) {
        BufferedImage cover = createCoverThumbnail(src, tw, th);
        BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < th; y++) {
            float ny = (float) y / Math.max(1, th - 1); // 0 at top -> 1 at bottom
            float fadeY = smoothstep(0.05F, 0.82F, ny);
            for (int x = 0; x < tw; x++) {
                float nx = (float) x / Math.max(1, tw - 1); // 0 at left -> 1 at right
                float fadeX = smoothstep(0.05F, 0.78F, nx);
                int rgb = cover.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                // Soft lifted monochrome luminance (editorial print tone)
                int luma = Math.round(0.299F * r + 0.587F * g + 0.114F * b);
                int lifted = Math.min(255, Math.round(135.0F + luma * 0.47F));
                float mask = fadeX * fadeY;
                int alpha = Math.max(0, Math.min(255, Math.round(mask * 255.0F)));
                out.setRGB(x, y, (alpha << 24) | (lifted << 16) | (lifted << 8) | lifted);
            }
        }
        return out;
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = clamp((x - edge0) / Math.max(1.0E-5F, edge1 - edge0), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static String safeKey(String raw) {
        return raw.replaceAll("[^a-zA-Z0-9_]", "_");
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
