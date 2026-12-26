package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.porting.StateManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Unified video / animated-frame background player for Jello Next Main Menu.
 * Supports three live playback backends seamlessly:
 * 1) FFmpeg raw RGBA pipe streaming (.mp4, .webm, .mov, .mkv, .avi) with zero per-frame GL reallocation.
 *    Auto-discovers ffmpeg from jello-remake/tools/ffmpeg.exe, JELLO_FFMPEG env var, or system PATH.
 * 2) Pure-Java animated GIF decoder (.gif) working out of the box with zero external dependencies.
 * 3) Pre-extracted image frame sequence folders (frame_*.png / *.jpg inside jello-remake/backgrounds/<name>/).
 */
public final class VideoBackgroundPlayer {
    public static final int DEFAULT_MAX_WIDTH = 1280;
    public static final int DEFAULT_MAX_HEIGHT = 720;
    public static final int DEFAULT_FPS = 30;

    private static volatile VideoBackgroundPlayer activeSingleton;
    private static boolean shutdownHookInstalled = false;

    private final File sourceFile;
    private final boolean isFrameDir;
    private final boolean isGif;

    private volatile int frameWidth = DEFAULT_MAX_WIDTH;
    private volatile int frameHeight = DEFAULT_MAX_HEIGHT;
    private volatile boolean running = false;
    private volatile boolean failed = false;
    private volatile String failureReason = null;

    // Lock-free double-buffered RGBA transfer from decoder thread -> GL thread
    private final Object frameLock = new Object();
    private byte[] readyRgba;
    private int readyW;
    private int readyH;
    private boolean hasNewFrame = false;

    // Persistent GL texture updated in-place via glTexSubImage2D
    private int glTexId = 0;
    private int glTexW = 0;
    private int glTexH = 0;
    private ByteBuffer uploadBuffer;

    // Live dynamic color extraction throttled to ~1.2s per sample
    private volatile MenuBackgroundManager.DynamicThemeColors liveColors;
    private long lastColorSampleNs = 0L;

    private Thread decoderThread;
    private volatile Process ffmpegProcess;

    public VideoBackgroundPlayer(File sourceFile) {
        this.sourceFile = sourceFile;
        this.isFrameDir = sourceFile != null && sourceFile.isDirectory();
        String lower = sourceFile != null ? sourceFile.getName().toLowerCase(Locale.ROOT) : "";
        this.isGif = !isFrameDir && lower.endsWith(".gif");
        installShutdownHook();
    }

    private static synchronized void installShutdownHook() {
        if (shutdownHookInstalled) return;
        shutdownHookInstalled = true;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            VideoBackgroundPlayer active = activeSingleton;
            if (active != null) {
                active.stop();
            }
        }, "jello-video-cleanup"));
    }

    public static boolean isVideoExtension(String fileName) {
        if (fileName == null) return false;
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith(".mp4")
                || lower.endsWith(".webm")
                || lower.endsWith(".mov")
                || lower.endsWith(".mkv")
                || lower.endsWith(".avi")
                || lower.endsWith(".gif");
    }

    public static File resolveFfmpegExecutable() {
        // 1) Bundled/local tool path inside client folder
        File localWin = new File(new File(ConfigUtils.CLIENT_FOLDER, "tools"), "ffmpeg.exe");
        if (localWin.isFile()) return localWin;
        File localUnix = new File(new File(ConfigUtils.CLIENT_FOLDER, "tools"), "ffmpeg");
        if (localUnix.isFile()) return localUnix;

        // 2) Explicit environment variable
        String env = System.getenv("JELLO_FFMPEG");
        if (env != null && !env.isBlank()) {
            File envFile = new File(env.trim());
            if (envFile.isFile()) return envFile;
        }

        // 3) System PATH lookup
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            boolean win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
            String exeName = win ? "ffmpeg.exe" : "ffmpeg";
            for (String dir : pathEnv.split(File.pathSeparator)) {
                if (dir == null || dir.isBlank()) continue;
                File candidate = new File(dir.trim(), exeName);
                if (candidate.isFile()) return candidate;
            }
        }
        return null;
    }

    public static boolean isFfmpegAvailable() {
        return resolveFfmpegExecutable() != null;
    }

    /**
     * Extracts a cover thumbnail (first frame) for the Presets drawer using FFmpeg, GIF reader, or frame dir.
     */
    public static BufferedImage extractFirstFrame(File source) {
        if (source == null || !source.exists()) return null;
        try {
            if (source.isDirectory()) {
                File[] imgs = listImageFrames(source);
                return imgs.length > 0 ? ImageIO.read(imgs[0]) : null;
            }
            String lower = source.getName().toLowerCase(Locale.ROOT);
            if (lower.endsWith(".gif")) {
                return ImageIO.read(source);
            }
            File ffmpeg = resolveFfmpegExecutable();
            if (ffmpeg == null) return null;

            File tmp = File.createTempFile("jello_vid_thumb_", ".png");
            tmp.deleteOnExit();
            ProcessBuilder pb = new ProcessBuilder(
                    ffmpeg.getAbsolutePath(),
                    "-y", "-hide_banner", "-loglevel", "error",
                    "-ss", "00:00:00.2",
                    "-i", source.getAbsolutePath(),
                    "-frames:v", "1",
                    "-vf", "scale='min(480,iw)':-2",
                    tmp.getAbsolutePath()
            );
            Process p = pb.start();
            p.waitFor();
            BufferedImage img = tmp.isFile() && tmp.length() > 0 ? ImageIO.read(tmp) : null;
            tmp.delete();
            return img;
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to extract video thumbnail for {}", source.getName(), e);
            return null;
        }
    }

    public synchronized void start() {
        if (running || sourceFile == null || !sourceFile.exists()) return;
        running = true;
        failed = false;
        failureReason = null;
        activeSingleton = this;

        decoderThread = new Thread(this::decodeLoop, "jello-video-decoder");
        decoderThread.setDaemon(true);
        decoderThread.start();
    }

    public static void stopActive() {
        VideoBackgroundPlayer active = activeSingleton;
        if (active != null) {
            active.stop();
        }
    }

    public synchronized void stop() {
        running = false;
        Process proc = ffmpegProcess;
        ffmpegProcess = null;
        if (proc != null) {
            try {
                proc.destroyForcibly();
            } catch (Exception ignored) {
            }
        }
        Thread t = decoderThread;
        decoderThread = null;
        if (t != null) {
            t.interrupt();
        }
        if (activeSingleton == this) {
            activeSingleton = null;
        }
    }

    public void disposeGl() {
        stop();
        if (glTexId != 0) {
            try {
                GL11.glDeleteTextures(glTexId);
            } catch (Exception ignored) {
            }
            glTexId = 0;
            glTexW = 0;
            glTexH = 0;
        }
        uploadBuffer = null;
    }

    public int width() {
        return glTexW > 0 ? glTexW : frameWidth;
    }

    public int height() {
        return glTexH > 0 ? glTexH : frameHeight;
    }

    public boolean isRunning() {
        return running && !failed;
    }

    public boolean hasFailed() {
        return failed;
    }

    public String failureReason() {
        return failureReason;
    }

    public MenuBackgroundManager.DynamicThemeColors liveColors() {
        return liveColors;
    }

    /**
     * Uploads any newly decoded RGBA frame on the OpenGL render thread and draws it with cover scaling.
     * Returns true if a video frame was rendered.
     */
    public boolean renderFrame(float x, float y, float w, float h, float alpha) {
        uploadPendingFrameOnGlThread();
        if (glTexId == 0 || alpha <= 0.004F) return false;

        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.enableTexture();
        StateManager.bindTexture(GL11.GL_TEXTURE_2D, glTexId);
        StateManager.color4f(1.0F, 1.0F, 1.0F, alpha);

        StateManager.begin(GL11.GL_QUADS);
        StateManager.texCoord2f(0.0F, 0.0F);
        StateManager.vertex2f(x, y);
        StateManager.texCoord2f(0.0F, 1.0F);
        StateManager.vertex2f(x, y + h);
        StateManager.texCoord2f(1.0F, 1.0F);
        StateManager.vertex2f(x + w, y + h);
        StateManager.texCoord2f(1.0F, 0.0F);
        StateManager.vertex2f(x + w, y);
        StateManager.end();

        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        StateManager.disableBlend();
        return true;
    }

    private void uploadPendingFrameOnGlThread() {
        byte[] frameBytes;
        int w, h;
        synchronized (frameLock) {
            if (!hasNewFrame || readyRgba == null) return;
            frameBytes = readyRgba;
            w = readyW;
            h = readyH;
            hasNewFrame = false;
        }

        int expectedSize = w * h * 4;
        if (frameBytes.length < expectedSize || w <= 0 || h <= 0) return;

        if (uploadBuffer == null || uploadBuffer.capacity() < expectedSize) {
            uploadBuffer = BufferUtils.createByteBuffer(expectedSize);
        }
        uploadBuffer.clear();
        uploadBuffer.put(frameBytes, 0, expectedSize);
        uploadBuffer.flip();

        int prevBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);

        if (glTexId == 0) {
            glTexId = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTexId);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        } else {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTexId);
        }

        if (glTexW != w || glTexH != h) {
            glTexW = w;
            glTexH = h;
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, uploadBuffer);
        } else {
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, w, h,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, uploadBuffer);
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevBinding);
    }

    private void publishRgbaFrame(byte[] rgba, int w, int h) {
        long now = System.nanoTime();
        if (liveColors == null || now - lastColorSampleNs > 1_200_000_000L) {
            lastColorSampleNs = now;
            liveColors = MenuBackgroundManager.extractDynamicColorsFromRgba(rgba, w, h);
        }
        synchronized (frameLock) {
            if (readyRgba == null || readyRgba.length != rgba.length) {
                readyRgba = new byte[rgba.length];
            }
            System.arraycopy(rgba, 0, readyRgba, 0, rgba.length);
            readyW = w;
            readyH = h;
            hasNewFrame = true;
        }
    }

    private void decodeLoop() {
        try {
            if (isFrameDir) {
                runFrameSequenceLoop();
            } else if (isGif) {
                runGifLoop();
            } else {
                runFfmpegLoop();
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            failed = true;
            failureReason = t.getMessage();
            Client.LOGGER.warn("VideoBackgroundPlayer error for {}", sourceFile.getName(), t);
        }
    }

    private void runFfmpegLoop() throws Exception {
        File ffmpeg = resolveFfmpegExecutable();
        if (ffmpeg == null) {
            failed = true;
            failureReason = "FFmpeg not found (place ffmpeg.exe in jello-remake/tools/ or PATH)";
            MenuBackgroundManager.INSTANCE.setStatusNotice("Install FFmpeg to jello-remake/tools/ffmpeg.exe for MP4 video");
            return;
        }

        int[] dims = probeScaledDimensions(ffmpeg, sourceFile);
        frameWidth = dims[0];
        frameHeight = dims[1];

        ProcessBuilder pb = new ProcessBuilder(
                ffmpeg.getAbsolutePath(),
                "-hide_banner", "-loglevel", "error",
                "-stream_loop", "-1",
                "-re",
                "-i", sourceFile.getAbsolutePath(),
                "-an", "-sn",
                "-vf", "fps=" + DEFAULT_FPS + ",scale=" + frameWidth + ":" + frameHeight + ":flags=lanczos",
                "-f", "rawvideo",
                "-pix_fmt", "rgba",
                "pipe:1"
        );
        pb.redirectErrorStream(false);
        Process proc = pb.start();
        ffmpegProcess = proc;

        int frameBytes = frameWidth * frameHeight * 4;
        byte[] staging = new byte[frameBytes];
        try (InputStream in = proc.getInputStream()) {
            while (running && proc.isAlive()) {
                int offset = 0;
                while (offset < frameBytes && running) {
                    int n = in.read(staging, offset, frameBytes - offset);
                    if (n < 0) break;
                    offset += n;
                }
                if (offset < frameBytes) break;
                publishRgbaFrame(staging, frameWidth, frameHeight);
            }
        } finally {
            proc.destroyForcibly();
            if (ffmpegProcess == proc) ffmpegProcess = null;
        }
    }

    private static int[] probeScaledDimensions(File ffmpeg, File video) {
        int w = DEFAULT_MAX_WIDTH;
        int h = DEFAULT_MAX_HEIGHT;
        try {
            File ffprobe = new File(ffmpeg.getParentFile(),
                    ffmpeg.getName().toLowerCase(Locale.ROOT).endsWith(".exe") ? "ffprobe.exe" : "ffprobe");
            if (ffprobe.isFile()) {
                ProcessBuilder pb = new ProcessBuilder(
                        ffprobe.getAbsolutePath(),
                        "-v", "error",
                        "-select_streams", "v:0",
                        "-show_entries", "stream=width,height",
                        "-of", "csv=s=x:p=0",
                        video.getAbsolutePath()
                );
                Process p = pb.start();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line = br.readLine();
                    if (line != null && line.contains("x")) {
                        String[] parts = line.trim().split("x");
                        int srcW = Integer.parseInt(parts[0].trim());
                        int srcH = Integer.parseInt(parts[1].trim());
                        if (srcW > 0 && srcH > 0) {
                            double scale = Math.min(1.0D, Math.min((double) DEFAULT_MAX_WIDTH / srcW, (double) DEFAULT_MAX_HEIGHT / srcH));
                            w = Math.max(64, ((int) Math.round(srcW * scale)) & ~1);
                            h = Math.max(64, ((int) Math.round(srcH * scale)) & ~1);
                        }
                    }
                }
                p.waitFor();
            }
        } catch (Exception ignored) {
        }
        return new int[]{w, h};
    }

    private void runGifLoop() throws Exception {
        List<byte[]> frames = new ArrayList<>();
        List<Integer> delaysMs = new ArrayList<>();
        int canvasW = 0;
        int canvasH = 0;

        try (ImageInputStream iis = ImageIO.createImageInputStream(sourceFile)) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
            if (!readers.hasNext()) {
                failed = true;
                failureReason = "No GIF ImageReader available";
                return;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, false);
                int count = reader.getNumImages(true);
                if (count <= 0) return;

                BufferedImage first = reader.read(0);
                canvasW = Math.min(DEFAULT_MAX_WIDTH, first.getWidth());
                canvasH = Math.min(DEFAULT_MAX_HEIGHT, first.getHeight());
                double scale = Math.min(1.0D, Math.min((double) DEFAULT_MAX_WIDTH / first.getWidth(),
                        (double) DEFAULT_MAX_HEIGHT / first.getHeight()));
                canvasW = Math.max(16, (int) Math.round(first.getWidth() * scale));
                canvasH = Math.max(16, (int) Math.round(first.getHeight() * scale));
                frameWidth = canvasW;
                frameHeight = canvasH;

                BufferedImage canvas = new BufferedImage(first.getWidth(), first.getHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D cg = canvas.createGraphics();
                cg.setColor(new Color(0, 0, 0, 255));
                cg.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());

                for (int i = 0; i < count && running; i++) {
                    BufferedImage raw = reader.read(i);
                    int delayMs = readGifDelayMs(reader.getImageMetadata(i));
                    cg.drawImage(raw, 0, 0, null);
                    frames.add(bufferedImageToRgba(canvas, canvasW, canvasH));
                    delaysMs.add(Math.max(25, delayMs));
                }
                cg.dispose();
            } finally {
                reader.dispose();
            }
        }

        if (frames.isEmpty()) return;
        int idx = 0;
        while (running) {
            publishRgbaFrame(frames.get(idx), canvasW, canvasH);
            Thread.sleep(delaysMs.get(idx));
            idx = (idx + 1) % frames.size();
        }
    }

    private void runFrameSequenceLoop() throws Exception {
        File[] files = listImageFrames(sourceFile);
        if (files.length == 0) {
            failed = true;
            failureReason = "No image frames found in " + sourceFile.getName();
            return;
        }
        BufferedImage probe = ImageIO.read(files[0]);
        if (probe == null) return;
        double scale = Math.min(1.0D, Math.min((double) DEFAULT_MAX_WIDTH / probe.getWidth(),
                (double) DEFAULT_MAX_HEIGHT / probe.getHeight()));
        frameWidth = Math.max(16, (int) Math.round(probe.getWidth() * scale));
        frameHeight = Math.max(16, (int) Math.round(probe.getHeight() * scale));

        long frameIntervalMs = Math.max(16L, 1000L / DEFAULT_FPS);
        int idx = 0;
        while (running) {
            long start = System.currentTimeMillis();
            BufferedImage img = ImageIO.read(files[idx]);
            if (img != null) {
                publishRgbaFrame(bufferedImageToRgba(img, frameWidth, frameHeight), frameWidth, frameHeight);
            }
            idx = (idx + 1) % files.length;
            long elapsed = System.currentTimeMillis() - start;
            if (elapsed < frameIntervalMs) {
                Thread.sleep(frameIntervalMs - elapsed);
            }
        }
    }

    private static File[] listImageFrames(File dir) {
        File[] files = dir.listFiles(f -> {
            if (!f.isFile()) return false;
            String n = f.getName().toLowerCase(Locale.ROOT);
            return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg");
        });
        if (files == null) return new File[0];
        Arrays.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        return files;
    }

    private static int readGifDelayMs(IIOMetadata metadata) {
        try {
            if (metadata == null) return 50;
            IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree(metadata.getNativeMetadataFormatName());
            for (int i = 0; i < root.getLength(); i++) {
                if ("GraphicControlExtension".equals(root.item(i).getNodeName())) {
                    IIOMetadataNode node = (IIOMetadataNode) root.item(i);
                    String val = node.getAttribute("delayTime");
                    if (val != null && !val.isEmpty()) {
                        int cs = Integer.parseInt(val);
                        return Math.max(25, cs * 10);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return 50;
    }

    private static byte[] bufferedImageToRgba(BufferedImage src, int w, int h) {
        BufferedImage img = src;
        if (src.getWidth() != w || src.getHeight() != h) {
            BufferedImage scaled = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = scaled.createGraphics();
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();
            img = scaled;
        }
        int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
        byte[] rgba = new byte[w * h * 4];
        for (int i = 0; i < argb.length; i++) {
            int p = argb[i];
            int o = i * 4;
            rgba[o] = (byte) ((p >> 16) & 0xFF);
            rgba[o + 1] = (byte) ((p >> 8) & 0xFF);
            rgba[o + 2] = (byte) (p & 0xFF);
            rgba[o + 3] = (byte) ((p >>> 24) & 0xFF);
        }
        return rgba;
    }
}
