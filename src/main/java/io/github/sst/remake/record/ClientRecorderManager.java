package io.github.sst.remake.record;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.screen.aetheris.AetherisHudRenderer;
import io.github.sst.remake.util.client.ConfigUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Util;
import org.lwjgl.opengl.ARBBufferStorage;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * High-FPS, near-zero-overhead native OpenGL recorder + asynchronous blur.exe export renderer.
 *
 * Ultra-fast Capture Pipeline (< 0.15 ms on Render Thread):
 *  - Single-pass OpenGL 3.3 GPU shader (GpuYuvPacker) scales, vertically flips, and packs RGBA -> BT.709 YUV420p
 *    (2.67x less PCIe DMA & pipe bandwidth than BGRA; zero CPU swscale / zero CPU vflip in FFmpeg!).
 *  - 6-slot Persistent Coherent Client-Storage PBO Ring (GL_ARB_buffer_storage + GL_CLIENT_STORAGE_BIT) with
 *    non-blocking GL32.glFenceSync polling: ZERO per-frame glMapBufferRange/glUnmapBuffer and ZERO byte[] copy
 *    on the Render Thread!
 *  - Background writer streams pinned RAM directly into FFmpeg NVENC/AMF/QSV pipe with wall-clock CFR pacing
 *    alongside pure-Java in-process GameAudioCapture (Minecraft game sound ONLY, zero mic / zero desktop audio).
 */
public final class ClientRecorderManager {
    public static final ClientRecorderManager INSTANCE = new ClientRecorderManager();

    private static final int PBO_RING_SIZE = 8;
    private static final int MAX_INFLIGHT_DMA = 3;
    private static final int TCP_SOCKET_BUFFER_BYTES = 4 * 1024 * 1024;
    private static final int STREAM_CHUNK_BYTES = 262_144;

    private static final class InFlightSlot {
        final int slotIndex;
        final long fence;
        final long timestampNs;

        InFlightSlot(int slotIndex, long fence, long timestampNs) {
            this.slotIndex = slotIndex;
            this.fence = fence;
            this.timestampNs = timestampNs;
        }
    }

    private static final class ReadySlot {
        final int slotIndex; // >= 0 for persistent PBO slot, -1 for fallback heap copy
        final byte[] fallbackBytes;
        final long timestampNs;

        ReadySlot(int slotIndex, byte[] fallbackBytes, long timestampNs) {
            this.slotIndex = slotIndex;
            this.fallbackBytes = fallbackBytes;
            this.timestampNs = timestampNs;
        }
    }

    public final RecordSettings settings = new RecordSettings();

    private File rootDir;
    private File rawDir;
    private File rendersDir;
    private File thumbsDir;
    private File settingsFile;

    private final CopyOnWriteArrayList<RecordClip> clips = new CopyOnWriteArrayList<>();
    private volatile RecordClip selectedClip;

    // --- Live capture state ---
    private final AtomicBoolean recording = new AtomicBoolean(false);
    private volatile boolean capturePendingInit = false;
    private volatile boolean stopRequested = false;
    private volatile boolean glCleanupPending = false;

    private final GpuYuvPacker yuvPacker = new GpuYuvPacker();
    private int[] pboIds = null;
    private ByteBuffer[] pboMapped = null;
    private boolean usePersistentPbo = false;
    private final ArrayDeque<InFlightSlot> inFlightSlots = new ArrayDeque<>(PBO_RING_SIZE);
    private ArrayBlockingQueue<Integer> freeSlots;
    private ArrayBlockingQueue<ReadySlot> readySlots;
    private ArrayBlockingQueue<byte[]> fallbackPool;

    private int capW = 0;
    private int capH = 0;
    private int packW = 0;
    private int packedH = 0;
    private int outW = 0;
    private int outH = 0;
    private int captureTargetFps = 60;
    private int yuvFrameBytes = 0;
    private long recordStartNs = 0L;
    private long nextCaptureNs = 0L;
    private volatile long capturedUniqueFrames = 0L;
    private volatile long writtenVideoFrames = 0L;
    private volatile float liveCaptureFps = 0.0F;
    private volatile float avgCaptureRenderUs = 0.0F;
    private long fpsWindowStartNs = 0L;
    private int fpsWindowFrames = 0;

    private File activeRawFile;
    private File activeVideoTempFile;
    private File activeAudioTempFile;
    private File activeThumbFile;
    private FfmpegLocator.EncoderBackend activeEncoder;
    private volatile boolean thumbCapturedForActive = false;

    private volatile Process captureProcess;
    private volatile ServerSocketChannel captureServerChannel;
    private volatile boolean useTcpLoopback = false;
    private Thread writerThread;
    private volatile String lastStatusMessage = "";
    private volatile long lastStatusUntilMs = 0L;

    // --- Asynchronous blur.exe render state ---
    private final AtomicBoolean rendering = new AtomicBoolean(false);
    private volatile float renderProgress = 0.0F;
    private volatile String renderClipName = "";
    private volatile String renderStatusText = "";
    private volatile Process renderProcess;
    private Thread renderThread;
    private volatile RecordClip lastRenderedClip;
    private volatile long lastRenderDurationMs = 0L;

    public long getLastRenderDurationMs() {
        return lastRenderDurationMs;
    }

    private ClientRecorderManager() {}

    public synchronized void init() {
        rootDir = new File(ConfigUtils.CLIENT_FOLDER, "recordings");
        rawDir = new File(rootDir, "raw");
        rendersDir = new File(rootDir, "renders");
        thumbsDir = new File(rootDir, ".thumbs");
        settingsFile = new File(rootDir, "recorder_settings.json");

        rawDir.mkdirs();
        rendersDir.mkdirs();
        thumbsDir.mkdirs();
        settings.load(settingsFile);
        refreshClips();

        Thread probe = new Thread(() -> {
            FfmpegLocator.getAvailableEncoders();
            FfmpegLocator.getHwDecodeBackend();
        }, "jello-ffmpeg-probe");
        probe.setDaemon(true);
        probe.start();
    }

    public void saveSettings() {
        if (settingsFile != null) {
            settings.save(settingsFile);
        }
    }

    public void shutdown() {
        if (recording.get()) {
            stopRecordingSync();
        }
        cancelRender();
        forceKillProcesses();
        saveSettings();
    }

    /** Non-blocking forcible cleanup of any lingering recorder/render FFmpeg subprocesses during JVM shutdown. */
    public void forceKillProcesses() {
        Process enc = captureProcess;
        captureProcess = null;
        if (enc != null) {
            try { enc.destroyForcibly(); } catch (Throwable ignored) {}
        }
        Process ren = renderProcess;
        renderProcess = null;
        if (ren != null) {
            try { ren.destroyForcibly(); } catch (Throwable ignored) {}
        }
    }

    public File getRootDir() {
        if (rootDir == null) init();
        return rootDir;
    }

    public boolean isRecording() {
        return recording.get();
    }

    public boolean isRendering() {
        return rendering.get();
    }

    public float getRenderProgress() {
        return renderProgress;
    }

    public String getRenderClipName() {
        return renderClipName;
    }

    public String getRenderStatusText() {
        return renderStatusText;
    }

    public RecordClip getLastRenderedClip() {
        return lastRenderedClip;
    }

    public float getRecordingElapsedSec() {
        if (!recording.get() || recordStartNs <= 0L) return 0.0F;
        return Math.max(0.0F, (System.nanoTime() - recordStartNs) / 1_000_000_000.0F);
    }

    public float getLiveCaptureFps() {
        return liveCaptureFps;
    }

    public float getAvgCaptureRenderUs() {
        return avgCaptureRenderUs;
    }

    public boolean isUsingPersistentPbo() {
        return usePersistentPbo;
    }

    public long getWrittenVideoFrames() {
        return writtenVideoFrames;
    }

    public int getActiveCaptureTargetFps() {
        return captureTargetFps;
    }

    public String getActiveResolutionLabel() {
        if (outH >= 1400 || outW >= 2500) return "2K";
        if (outH >= 1040 || outW >= 1880) return "1080p";
        return outW + "x" + outH;
    }

    public String getStatusNotice() {
        if (System.currentTimeMillis() > lastStatusUntilMs) return "";
        return lastStatusMessage;
    }

    public void postStatus(String msg) {
        lastStatusMessage = msg == null ? "" : msg;
        lastStatusUntilMs = System.currentTimeMillis() + 4000L;
    }

    public List<RecordClip> getClips() {
        return clips;
    }

    public RecordClip getSelectedClip() {
        RecordClip sel = selectedClip;
        if (sel != null && sel.videoFile.isFile()) return sel;
        for (RecordClip c : clips) {
            if (!c.rendered && c.videoFile.isFile()) {
                selectedClip = c;
                return c;
            }
        }
        if (!clips.isEmpty()) {
            selectedClip = clips.get(0);
            return selectedClip;
        }
        return null;
    }

    public void setSelectedClip(RecordClip clip) {
        this.selectedClip = clip;
    }

    public synchronized void refreshClips() {
        if (rawDir == null) return;
        List<RecordClip> found = new ArrayList<>();
        collectMp4s(rawDir, false, found);
        collectMp4s(rendersDir, true, found);
        found.sort(Comparator.comparingLong((RecordClip c) -> c.createdAtMs).reversed());

        for (RecordClip old : clips) {
            boolean stillPresent = false;
            for (RecordClip f : found) {
                if (f.videoFile.equals(old.videoFile)) {
                    stillPresent = true;
                    break;
                }
            }
            if (!stillPresent) {
                old.disposeThumb();
            }
        }
        clips.clear();
        clips.addAll(found);
        if (selectedClip != null && !selectedClip.videoFile.isFile()) {
            selectedClip = null;
        }
    }

    private void collectMp4s(File dir, boolean isRender, List<RecordClip> out) {
        if (dir == null || !dir.isDirectory()) return;
        File[] files = dir.listFiles((d, name) -> {
            String low = name.toLowerCase(Locale.ROOT);
            return low.endsWith(".mp4") && !low.endsWith(".tmp.mp4");
        });
        if (files == null) return;
        for (File f : files) {
            if (f.isFile() && f.length() > 0L) {
                out.add(RecordClip.load(f, thumbsDir, isRender));
            }
        }
    }

    // -------------------------------------------------------------------------
    // Recording Lifecycle
    // -------------------------------------------------------------------------
    public boolean toggleRecording() {
        if (recording.get()) {
            stopRecordingAsync();
            return false;
        }
        return startRecording();
    }

    public synchronized boolean startRecording() {
        if (recording.get()) return true;
        if (rootDir == null) init();

        File ffmpeg = FfmpegLocator.resolve();
        if (ffmpeg == null) {
            postStatus("FFmpeg not found (place in jello-remake/tools/ffmpeg.exe)");
            pushToast("Recorder: FFmpeg not found", AetherisHudRenderer.ToastVariant.DISABLED);
            return false;
        }

        saveSettings();
        activeEncoder = FfmpegLocator.selectEncoder(settings.encoderChoice);
        captureTargetFps = Math.max(30, Math.min(480, settings.captureFps));
        stopRequested = false;
        glCleanupPending = false;
        capturePendingInit = true;
        capturedUniqueFrames = 0L;
        writtenVideoFrames = 0L;
        liveCaptureFps = 0.0F;
        avgCaptureRenderUs = 0.0F;
        recordStartNs = 0L;
        nextCaptureNs = 0L;
        fpsWindowStartNs = 0L;
        fpsWindowFrames = 0;
        thumbCapturedForActive = false;

        recording.set(true);
        postStatus("REC " + settings.captureResolution.label + " " + captureTargetFps + " FPS · " + activeEncoder.label);
        pushToast("REC Started · " + settings.captureResolution.label + " " + captureTargetFps + "fps",
                AetherisHudRenderer.ToastVariant.INFO);
        return true;
    }

    public void stopRecordingAsync() {
        if (!recording.get()) return;
        stopRequested = true;
    }

    public synchronized void stopRecordingSync() {
        if (!recording.get()) return;
        stopRequested = false;
        finalizeCapture(true);
    }

    /**
     * Called at the very end of CoreRenderer.renderFrame() on the Render Thread.
     * Captures Main Menu, Loading Screens, ClickGUI, HUD, and World natively via
     * GPU YUV420p shader + Persistent Coherent PBO + non-blocking glFenceSync.
     */
    public void captureFrame(MinecraftClient mc, int colorTexId, int fbWidth, int fbHeight) {
        if (!recording.get()) {
            if (glCleanupPending && (writerThread == null || !writerThread.isAlive())) {
                glCleanupPending = false;
                releaseGlResources();
            }
            return;
        }
        if (stopRequested) {
            stopRequested = false;
            finalizeCapture(false);
            return;
        }
        if (fbWidth < 16 || fbHeight < 16 || colorTexId <= 0) return;

        if (capturePendingInit) {
            capturePendingInit = false;
            if (!initCapturePipeline(fbWidth, fbHeight)) {
                recording.set(false);
                releaseGlResources();
                return;
            }
        }

        long t0Ns = System.nanoTime();
        if (recordStartNs == 0L) {
            recordStartNs = t0Ns;
            nextCaptureNs = t0Ns;
            fpsWindowStartNs = t0Ns;
        }

        // 1) Non-blocking poll of any completed in-flight GPU->RAM DMA fences (0ns wait!)
        pollCompletedFences();

        // 2) Smooth capture pacing: never fire back-to-back captures after a frame hitch
        long intervalNs = 1_000_000_000L / Math.max(1, captureTargetFps);
        if (t0Ns < nextCaptureNs) {
            return;
        }
        nextCaptureNs = t0Ns + intervalNs;

        // 3) GPU Copy-Engine backpressure guard: never queue >3 concurrent DMAs or block Render Thread
        if (inFlightSlots.size() >= MAX_INFLIGHT_DMA) {
            return;
        }
        Integer slotIdx = freeSlots != null ? freeSlots.poll() : null;
        if (slotIdx == null) {
            return;
        }

        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevPbo = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);

        try {
            // Double-FBO 4x-packed RGBA8 BT.709 YUV420p shader: renders current frame into writeFbo
            // while returning the ALREADY-FINISHED prior FBO for zero-stall 32-bit DMA readback!
            int readyReadFbo = yuvPacker.convertAndSwap(colorTexId);
            if (readyReadFbo == 0) {
                freeSlots.offer(slotIdx);
                return;
            }

            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readyReadFbo);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            // 4x-packed RGBA8 (packW * 4 = capW, multiple of 8) is natively 4-byte aligned -> zero glPixelStorei needed!
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
            GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pboIds[slotIdx]);
            GL11.glReadPixels(0, 0, packW, packedH, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);

            long fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            inFlightSlots.addLast(new InFlightSlot(slotIdx, fence, t0Ns));
            capturedUniqueFrames++;

            fpsWindowFrames++;
            long dtFps = t0Ns - fpsWindowStartNs;
            if (dtFps >= 400_000_000L) {
                liveCaptureFps = (float) (fpsWindowFrames * 1_000_000_000.0 / dtFps);
                fpsWindowStartNs = t0Ns;
                fpsWindowFrames = 0;
            }
            float us = (System.nanoTime() - t0Ns) / 1000.0F;
            avgCaptureRenderUs = avgCaptureRenderUs == 0.0F ? us : (avgCaptureRenderUs * 0.90F + us * 0.10F);
        } catch (Exception e) {
            freeSlots.offer(slotIdx);
            Client.LOGGER.error("Recorder GPU YUV PBO capture error", e);
            stopRequested = true;
        } finally {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPbo);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
        }
    }

    private void pollCompletedFences() {
        while (!inFlightSlots.isEmpty()) {
            InFlightSlot head = inFlightSlots.peekFirst();
            int waitStatus = GL32.glClientWaitSync(head.fence, 0, 0L);
            if (waitStatus != GL32.GL_ALREADY_SIGNALED && waitStatus != GL32.GL_CONDITION_SATISFIED) {
                break; // GPU DMA still running asynchronously -> never block!
            }
            inFlightSlots.pollFirst();
            GL32.glDeleteSync(head.fence);

            if (usePersistentPbo) {
                // Zero-copy handoff: background writer reads directly from pinned persistent buffer
                if (!readySlots.offer(new ReadySlot(head.slotIndex, null, head.timestampNs))) {
                    freeSlots.offer(head.slotIndex);
                }
            } else {
                // Fallback for GPUs without GL_ARB_buffer_storage (fence already signaled -> zero stall)
                byte[] dst = fallbackPool.poll();
                if (dst != null && dst.length == yuvFrameBytes) {
                    int prevPbo = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
                    try {
                        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pboIds[head.slotIndex]);
                        ByteBuffer mapped = GL30.glMapBufferRange(
                                GL21.GL_PIXEL_PACK_BUFFER, 0L, yuvFrameBytes, GL30.GL_MAP_READ_BIT);
                        if (mapped != null) {
                            mapped.get(dst, 0, yuvFrameBytes);
                            GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
                            if (!readySlots.offer(new ReadySlot(-1, dst, head.timestampNs))) {
                                fallbackPool.offer(dst);
                            }
                        } else {
                            fallbackPool.offer(dst);
                        }
                    } finally {
                        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPbo);
                    }
                }
                freeSlots.offer(head.slotIndex);
            }
        }
    }

    private boolean initCapturePipeline(int fbWidth, int fbHeight) {
        File ffmpeg = FfmpegLocator.resolve();
        if (ffmpeg == null) return false;

        int targetW;
        int targetH;
        if (settings.captureResolution == RecordSettings.ResolutionPreset.NATIVE) {
            targetW = Math.max(16, fbWidth & ~7);
            targetH = Math.max(16, fbHeight & ~3);
        } else {
            targetW = settings.captureResolution.width;
            targetH = settings.captureResolution.height;
        }

        // Scale & convert directly to exact target resolution on GPU (4x-packed RGBA8 -> zero CPU scale/vflip!)
        int alignedW = Math.max(16, targetW & ~7);
        int alignedH = Math.max(16, targetH & ~3);

        releaseGlResources();
        if (!yuvPacker.ensureReady(alignedW, alignedH)) {
            return false;
        }

        capW = yuvPacker.getOutWidth();
        capH = yuvPacker.getOutHeight();
        packW = yuvPacker.getPackWidth();
        packedH = yuvPacker.getPackedHeight();
        outW = targetW;
        outH = targetH;
        yuvFrameBytes = yuvPacker.getFrameByteSize();

        // Allocate 6-slot Persistent Coherent Client-Storage PBO Ring (pinned system RAM)
        int prevPbo = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            boolean supportsStorage = GL.getCapabilities().GL_ARB_buffer_storage;
            pboIds = new int[PBO_RING_SIZE];
            pboMapped = new ByteBuffer[PBO_RING_SIZE];
            usePersistentPbo = supportsStorage;

            int storageFlags = GL30.GL_MAP_READ_BIT
                    | ARBBufferStorage.GL_MAP_PERSISTENT_BIT
                    | ARBBufferStorage.GL_MAP_COHERENT_BIT
                    | ARBBufferStorage.GL_CLIENT_STORAGE_BIT;
            int mapFlags = GL30.GL_MAP_READ_BIT
                    | ARBBufferStorage.GL_MAP_PERSISTENT_BIT
                    | ARBBufferStorage.GL_MAP_COHERENT_BIT;

            for (int i = 0; i < PBO_RING_SIZE; i++) {
                pboIds[i] = GL15.glGenBuffers();
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pboIds[i]);
                if (usePersistentPbo) {
                    ARBBufferStorage.glBufferStorage(GL21.GL_PIXEL_PACK_BUFFER, yuvFrameBytes, storageFlags);
                    ByteBuffer mapped = GL30.glMapBufferRange(GL21.GL_PIXEL_PACK_BUFFER, 0L, yuvFrameBytes, mapFlags);
                    if (mapped == null) {
                        usePersistentPbo = false;
                        break;
                    }
                    pboMapped[i] = mapped;
                } else {
                    GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, yuvFrameBytes, GL15.GL_STREAM_READ);
                }
            }
            if (!usePersistentPbo && supportsStorage) {
                // Clean fallback re-init if persistent map returned null on a driver
                for (int i = 0; i < PBO_RING_SIZE; i++) {
                    if (pboIds[i] != 0) GL15.glDeleteBuffers(pboIds[i]);
                    pboIds[i] = GL15.glGenBuffers();
                    pboMapped[i] = null;
                    GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pboIds[i]);
                    GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, yuvFrameBytes, GL15.GL_STREAM_READ);
                }
            }
        } finally {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPbo);
        }

        inFlightSlots.clear();
        freeSlots = new ArrayBlockingQueue<>(PBO_RING_SIZE);
        readySlots = new ArrayBlockingQueue<>(PBO_RING_SIZE + 2);
        for (int i = 0; i < PBO_RING_SIZE; i++) {
            freeSlots.offer(i);
        }
        if (!usePersistentPbo) {
            fallbackPool = new ArrayBlockingQueue<>(PBO_RING_SIZE + 2);
            for (int i = 0; i < PBO_RING_SIZE + 2; i++) {
                fallbackPool.offer(new byte[yuvFrameBytes]);
            }
        } else {
            fallbackPool = null;
        }

        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String resTag = outH >= 1400 ? "2K" : (outH >= 1040 ? "1080p" : (outW + "x" + outH));
        String baseName = "REC_" + stamp + "_" + resTag + "_" + captureTargetFps + "fps";
        activeRawFile = new File(rawDir, baseName + ".mp4");
        activeThumbFile = new File(thumbsDir, baseName + ".png");
        if (settings.recordGameAudio) {
            activeVideoTempFile = new File(rawDir, baseName + ".vid.tmp.mp4");
            activeAudioTempFile = new File(rawDir, baseName + ".aud.tmp.wav");
            GameAudioCapture.INSTANCE.startSession(activeAudioTempFile, System.nanoTime());
        } else {
            activeVideoTempFile = null;
            activeAudioTempFile = null;
        }
        File videoTarget = activeVideoTempFile != null ? activeVideoTempFile : activeRawFile;

        // Open local 4 MB TCP loopback socket for zero-copy DirectByteBuffer streaming (~20x fewer syscalls than 4KB Windows pipe!)
        closeCaptureServerChannel();
        useTcpLoopback = false;
        int tcpPort = 0;
        try {
            ServerSocketChannel ssc = ServerSocketChannel.open();
            ssc.setOption(StandardSocketOptions.SO_REUSEADDR, true);
            ssc.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 1);
            tcpPort = ((InetSocketAddress) ssc.getLocalAddress()).getPort();
            captureServerChannel = ssc;
            useTcpLoopback = true;
        } catch (Exception e) {
            Client.LOGGER.warn("Recorder TCP loopback init failed, falling back to stdin pipe: {}", e.getMessage());
            closeCaptureServerChannel();
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpeg.getAbsolutePath());
        cmd.add("-y");
        cmd.add("-hide_banner");
        cmd.add("-loglevel"); cmd.add("warning");
        cmd.add("-threads"); cmd.add("2");
        // Wall-clock timestamps on rawvideo -> Java sends each unique frame ONCE (never duplicates 3.1MB across the wire!)
        cmd.add("-use_wallclock_as_timestamps"); cmd.add("1");
        cmd.add("-f"); cmd.add("rawvideo");
        cmd.add("-pix_fmt"); cmd.add("yuv420p");
        cmd.add("-colorspace"); cmd.add("bt709");
        cmd.add("-color_primaries"); cmd.add("bt709");
        cmd.add("-color_trc"); cmd.add("bt709");
        cmd.add("-color_range"); cmd.add("tv");
        cmd.add("-video_size"); cmd.add(capW + "x" + capH);
        if (useTcpLoopback) {
            cmd.add("-i"); cmd.add("tcp://127.0.0.1:" + tcpPort + "?recv_buffer_size=" + TCP_SOCKET_BUFFER_BYTES + "&tcp_nodelay=1");
        } else {
            cmd.add("-i"); cmd.add("pipe:0");
        }

        // Zero vflip, zero colorspace swscale! Only upscale if target > aligned width.
        if (capW != outW || capH != outH) {
            cmd.add("-vf"); cmd.add("scale=" + outW + ":" + outH + ":flags=fast_bilinear");
        }

        cmd.add("-fps_mode"); cmd.add("cfr");
        cmd.add("-r"); cmd.add(String.valueOf(captureTargetFps));
        FfmpegLocator.appendEncoderArgs(cmd, activeEncoder, settings.captureQuality, true);
        cmd.add("-movflags"); cmd.add("+faststart");
        cmd.add(videoTarget.getAbsolutePath());

        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            captureProcess = pb.start();

            final Process procRef = captureProcess;
            Thread logDrainer = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(procRef.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (!line.isBlank()) {
                            Client.LOGGER.info("[Recorder/FFmpeg] {}", line);
                        }
                    }
                } catch (Exception ignored) {
                }
            }, "jello-rec-ffmpeg-log");
            logDrainer.setDaemon(true);
            logDrainer.setPriority(Thread.MIN_PRIORITY + 1);
            logDrainer.start();

            writerThread = new Thread(this::encoderWriterLoop, "jello-rec-writer");
            writerThread.setDaemon(true);
            writerThread.setPriority(Thread.MIN_PRIORITY + 2);
            writerThread.start();
            return true;
        } catch (Exception e) {
            closeCaptureServerChannel();
            Client.LOGGER.error("Failed to start FFmpeg capture process", e);
            postStatus("Failed to launch FFmpeg encoder");
            return false;
        }
    }

    private void closeCaptureServerChannel() {
        ServerSocketChannel ssc = captureServerChannel;
        captureServerChannel = null;
        if (ssc != null) {
            try {
                ssc.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void encoderWriterLoop() {
        Process proc = captureProcess;
        if (proc == null) return;
        long firstPacketNs = 0L;
        long emitted = 0L;

        if (useTcpLoopback) {
            ServerSocketChannel ssc = captureServerChannel;
            SocketChannel client = null;
            try {
                if (ssc != null) {
                    client = ssc.accept();
                    closeCaptureServerChannel();
                    client.configureBlocking(true);
                    try {
                        client.setOption(StandardSocketOptions.SO_SNDBUF, TCP_SOCKET_BUFFER_BYTES);
                        client.setOption(StandardSocketOptions.TCP_NODELAY, true);
                    } catch (Exception ignored) {
                    }
                }
                if (client == null) return;

                while (recording.get() || !readySlots.isEmpty()) {
                    ReadySlot pkt = readySlots.poll(25, TimeUnit.MILLISECONDS);
                    if (pkt == null) continue;
                    try {
                        if (firstPacketNs == 0L) firstPacketNs = pkt.timestampNs;
                        maybeCaptureThumb(pkt, firstPacketNs, emitted);
                        // Zero-copy DirectByteBuffer write directly into 4 MB loopback socket (1x per unique frame!)
                        writeSlotToChannel(pkt, client);
                        emitted++;
                        writtenVideoFrames = emitted;
                    } finally {
                        releaseReadySlot(pkt);
                    }
                }
            } catch (Exception e) {
                if (recording.get()) {
                    Client.LOGGER.warn("Recorder TCP writer terminated: {}", e.getMessage());
                }
            } finally {
                closeCaptureServerChannel();
                if (client != null) {
                    try {
                        client.close();
                    } catch (Exception ignored) {
                    }
                }
            }
            return;
        }

        byte[] chunk = new byte[STREAM_CHUNK_BYTES];
        try (OutputStream out = new BufferedOutputStream(proc.getOutputStream(), 1 << 20)) {
            while (recording.get() || !readySlots.isEmpty()) {
                ReadySlot pkt = readySlots.poll(25, TimeUnit.MILLISECONDS);
                if (pkt == null) continue;
                try {
                    if (firstPacketNs == 0L) firstPacketNs = pkt.timestampNs;
                    maybeCaptureThumb(pkt, firstPacketNs, emitted);
                    writeSlotToStream(pkt, out, chunk);
                    emitted++;
                    writtenVideoFrames = emitted;
                } finally {
                    releaseReadySlot(pkt);
                }
            }
            out.flush();
        } catch (Exception e) {
            if (recording.get()) {
                Client.LOGGER.warn("Recorder pipe writer terminated: {}", e.getMessage());
            }
        }
    }

    private void maybeCaptureThumb(ReadySlot pkt, long firstPacketNs, long emitted) {
        if (!thumbCapturedForActive && (emitted == 0 || (pkt.timestampNs - firstPacketNs) >= 250_000_000L)) {
            thumbCapturedForActive = true;
            byte[] yuvSnap = copySlotToBytes(pkt);
            if (yuvSnap != null) {
                final int tw = capW;
                final int th = capH;
                final File tf = activeThumbFile;
                Thread thumbTask = new Thread(() -> saveYuv420Thumbnail(yuvSnap, tw, th, tf), "jello-rec-thumb");
                thumbTask.setDaemon(true);
                thumbTask.setPriority(Thread.MIN_PRIORITY);
                thumbTask.start();
            }
        }
    }

    private void releaseReadySlot(ReadySlot pkt) {
        if (pkt.slotIndex >= 0) {
            freeSlots.offer(pkt.slotIndex);
        } else if (pkt.fallbackBytes != null && fallbackPool != null) {
            fallbackPool.offer(pkt.fallbackBytes);
        }
    }

    private void writeSlotToChannel(ReadySlot pkt, SocketChannel ch) throws Exception {
        if (pkt.slotIndex >= 0) {
            ByteBuffer src = pboMapped[pkt.slotIndex];
            if (src == null) return;
            ByteBuffer dup = src.duplicate();
            dup.position(0).limit(yuvFrameBytes);
            while (dup.hasRemaining()) {
                ch.write(dup);
            }
        } else if (pkt.fallbackBytes != null) {
            ByteBuffer wrap = ByteBuffer.wrap(pkt.fallbackBytes);
            while (wrap.hasRemaining()) {
                ch.write(wrap);
            }
        }
    }

    private void writeSlotToStream(ReadySlot pkt, OutputStream out, byte[] chunk) throws Exception {
        if (pkt.slotIndex >= 0) {
            ByteBuffer src = pboMapped[pkt.slotIndex];
            if (src == null) return;
            ByteBuffer dup = src.duplicate();
            dup.position(0).limit(yuvFrameBytes);
            while (dup.hasRemaining()) {
                int n = Math.min(chunk.length, dup.remaining());
                dup.get(chunk, 0, n);
                out.write(chunk, 0, n);
            }
        } else if (pkt.fallbackBytes != null) {
            out.write(pkt.fallbackBytes, 0, pkt.fallbackBytes.length);
        }
    }

    private byte[] copySlotToBytes(ReadySlot pkt) {
        if (pkt.fallbackBytes != null) return pkt.fallbackBytes.clone();
        if (pkt.slotIndex >= 0 && pboMapped != null && pboMapped[pkt.slotIndex] != null) {
            byte[] copy = new byte[yuvFrameBytes];
            ByteBuffer dup = pboMapped[pkt.slotIndex].duplicate();
            dup.position(0).limit(yuvFrameBytes);
            dup.get(copy, 0, yuvFrameBytes);
            return copy;
        }
        return null;
    }

    private synchronized void finalizeCapture(boolean synchronous) {
        if (!recording.compareAndSet(true, false)) return;

        // Flush any already-signaled fences before stopping writer (safe on Render Thread)
        boolean onRenderThread = Thread.currentThread().getName().toLowerCase(Locale.ROOT).contains("render");
        if (onRenderThread) {
            pollCompletedFences();
            while (!inFlightSlots.isEmpty()) {
                InFlightSlot s = inFlightSlots.pollFirst();
                GL32.glDeleteSync(s.fence);
            }
        }

        final Thread wt = writerThread;
        final Process proc = captureProcess;
        final File outFile = activeRawFile;
        final File vidTmp = activeVideoTempFile;
        final File audTmp = activeAudioTempFile;
        final File thumbFile = activeThumbFile;
        final int finalW = outW;
        final int finalH = outH;
        final int finalFps = captureTargetFps;
        final FfmpegLocator.EncoderBackend enc = activeEncoder;
        final long startNs = recordStartNs;

        captureProcess = null;
        activeVideoTempFile = null;
        activeAudioTempFile = null;

        Runnable finalizer = () -> {
            if (audTmp != null) {
                GameAudioCapture.INSTANCE.stopSession();
            }
            closeCaptureServerChannel();
            try {
                if (wt != null) wt.join(4000L);
            } catch (InterruptedException ignored) {
            }
            writerThread = null;
            // Now that writerThread has exited, persistent PBOs can be unmapped & deleted safely on GL thread!
            glCleanupPending = true;

            if (proc != null) {
                try {
                    proc.getOutputStream().close();
                } catch (Exception ignored) {
                }
                try {
                    if (!proc.waitFor(8, TimeUnit.SECONDS)) {
                        proc.destroyForcibly();
                    }
                } catch (InterruptedException ignored) {
                    proc.destroyForcibly();
                }
            }

            boolean hasGameAudio = false;
            if (vidTmp != null && vidTmp.isFile() && vidTmp.length() > 0L) {
                File ffmpeg = FfmpegLocator.resolve();
                if (ffmpeg != null && audTmp != null && audTmp.isFile() && audTmp.length() > 44L) {
                    try {
                        Process mux = new ProcessBuilder(
                                ffmpeg.getAbsolutePath(),
                                "-y", "-hide_banner", "-loglevel", "error",
                                "-i", vidTmp.getAbsolutePath(),
                                "-i", audTmp.getAbsolutePath(),
                                "-map", "0:v:0",
                                "-map", "1:a:0",
                                "-c:v", "copy",
                                "-c:a", "aac",
                                "-b:a", "192k",
                                "-shortest",
                                "-movflags", "+faststart",
                                outFile.getAbsolutePath()
                        ).redirectErrorStream(true).start();
                        if (mux.waitFor(10, TimeUnit.SECONDS) && mux.exitValue() == 0
                                && outFile.isFile() && outFile.length() > 0L) {
                            hasGameAudio = true;
                        }
                    } catch (Exception e) {
                        Client.LOGGER.warn("Game audio mux failed, keeping video-only capture", e);
                    }
                }
                if (!hasGameAudio) {
                    try {
                        Files.move(vidTmp.toPath(), outFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    } catch (Exception ignored) {
                    }
                }
                if (vidTmp.isFile()) vidTmp.delete();
                if (audTmp != null && audTmp.isFile()) audTmp.delete();
            }

            if (outFile != null && outFile.isFile() && outFile.length() > 0L) {
                double wallDur = startNs > 0L ? (System.nanoTime() - startNs) / 1_000_000_000.0 : 0.0;
                double clipDur = Math.max(0.2, wallDur);
                long frames = Math.max(writtenVideoFrames, Math.round(clipDur * Math.max(1, finalFps)));
                File metaFile = new File(outFile.getParentFile(), RecordClip.stripExt(outFile.getName()) + ".json");
                RecordClip clip = new RecordClip(
                        outFile, metaFile, thumbFile,
                        false, finalW, finalH, finalFps,
                        clipDur, frames, System.currentTimeMillis(),
                        enc != null ? enc.label : "FFmpeg",
                        hasGameAudio ? "Native + Game Audio" : "Native Raw"
                );
                clip.saveMeta();
                refreshClips();
                selectedClip = findClipByFile(outFile);
                postStatus("Saved " + outFile.getName() + " (" + clip.formatDuration() + " · " + clip.formatFileSize() + ")");
                pushToast("Saved " + clip.formatResolutionTag() + " " + finalFps + "fps (" + clip.formatDuration() + ")",
                        AetherisHudRenderer.ToastVariant.INFO);
            } else {
                postStatus("Recording stopped (no frames captured)");
            }
        };

        if (synchronous) {
            finalizer.run();
            if (onRenderThread) {
                glCleanupPending = false;
                releaseGlResources();
            }
        } else {
            Thread t = new Thread(finalizer, "jello-rec-finalize");
            t.setDaemon(true);
            t.start();
        }
    }

    private void releaseGlResources() {
        try {
            while (!inFlightSlots.isEmpty()) {
                InFlightSlot s = inFlightSlots.pollFirst();
                GL32.glDeleteSync(s.fence);
            }
            if (pboIds != null) {
                int prevPbo = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
                for (int i = 0; i < pboIds.length; i++) {
                    if (pboIds[i] != 0) {
                        if (usePersistentPbo && pboMapped != null && pboMapped[i] != null) {
                            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pboIds[i]);
                            GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
                        }
                        GL15.glDeleteBuffers(pboIds[i]);
                    }
                }
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPbo);
                pboIds = null;
                pboMapped = null;
            }
            yuvPacker.dispose();
        } catch (Exception ignored) {
        }
    }

    private static void saveYuv420Thumbnail(byte[] yuv, int w, int h, File outFile) {
        try {
            if (outFile == null || w <= 0 || h <= 0) return;
            if (outFile.getParentFile() != null) outFile.getParentFile().mkdirs();
            int tw = 320;
            int th = Math.max(90, Math.round(tw * (h / (float) w)));
            int yPlane = w * h;
            int halfW = w >> 1;
            int uPlane = yPlane;
            int vPlane = yPlane + halfW * (h >> 1);

            BufferedImage img = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
            for (int dy = 0; dy < th; dy++) {
                int sy = (dy * h) / th;
                int uvY = sy >> 1;
                for (int dx = 0; dx < tw; dx++) {
                    int sx = (dx * w) / tw;
                    int uvX = sx >> 1;
                    float y = ((yuv[sy * w + sx] & 0xFF) - 16) * 1.164383F;
                    float u = (yuv[uPlane + uvY * halfW + uvX] & 0xFF) - 128;
                    float v = (yuv[vPlane + uvY * halfW + uvX] & 0xFF) - 128;
                    int r = clampByte(Math.round(y + 1.792741F * v));
                    int g = clampByte(Math.round(y - 0.213249F * u - 0.532909F * v));
                    int b = clampByte(Math.round(y + 2.112402F * u));
                    img.setRGB(dx, dy, (r << 16) | (g << 8) | b);
                }
            }
            ImageIO.write(img, "png", outFile);
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to write YUV recording thumbnail", e);
        }
    }

    private static int clampByte(int v) {
        return v < 0 ? 0 : (Math.min(v, 255));
    }

    // -------------------------------------------------------------------------
    // blur.exe Motion Blur + Stackable Filters Asynchronous Export Engine
    // -------------------------------------------------------------------------
    public boolean startRender(RecordClip sourceClip) {
        if (sourceClip == null || !sourceClip.videoFile.isFile()) {
            postStatus("Select a recorded clip first");
            return false;
        }
        if (!rendering.compareAndSet(false, true)) {
            postStatus("A render job is already in progress");
            return false;
        }
        File ffmpeg = FfmpegLocator.resolve();
        if (ffmpeg == null) {
            rendering.set(false);
            postStatus("FFmpeg not found");
            return false;
        }

        saveSettings();
        renderProgress = 0.0F;
        renderClipName = sourceClip.name;
        renderStatusText = "Preparing " + settings.describePostEffects() + "...";
        lastRenderedClip = null;

        final RecordSettings snap = snapshotSettings();
        final RecordSettings.EncoderChoice exportEncChoice = snap.exportPreferHevc && snap.encoderChoice == RecordSettings.EncoderChoice.AUTO
                ? RecordSettings.EncoderChoice.NVENC_HEVC : snap.encoderChoice;
        final FfmpegLocator.EncoderBackend encoder = FfmpegLocator.selectEncoder(exportEncChoice);
        final FfmpegLocator.HwDecodeBackend hwDecode = snap.gpuDecode
                ? FfmpegLocator.getHwDecodeBackend() : FfmpegLocator.HwDecodeBackend.CPU;
        final int finalW = snap.exportResolution == RecordSettings.ResolutionPreset.NATIVE
                ? sourceClip.width : snap.exportResolution.width;
        final int finalH = snap.exportResolution == RecordSettings.ResolutionPreset.NATIVE
                ? sourceClip.height : snap.exportResolution.height;
        final boolean needScale = snap.exportResolution != RecordSettings.ResolutionPreset.NATIVE
                && finalW > 0 && finalH > 0 && (finalW != sourceClip.width || finalH != sourceClip.height);
        final boolean pureCudaZeroCopy = hwDecode.supportsCudaScale && encoder.hardware
                && BlurMath.canUsePureCudaZeroCopy(snap, sourceClip.fps);
        final boolean useCudaScale = hwDecode.supportsCudaScale && (needScale || pureCudaZeroCopy);
        final String filterComplex = BlurMath.buildFilterComplex(
                snap, sourceClip.fps, sourceClip.width, sourceClip.height, useCudaScale, encoder.hardware);
        final int finalOutFps = Math.max(24, Math.min(240, snap.exportOutputFps));
        final int exportQual = snap.activeBlurPreset != RecordSettings.BlurPreset.CUSTOM
                ? snap.exportQuality : Math.max(1, snap.captureQuality);
        final String hwTag = hwDecode != FfmpegLocator.HwDecodeBackend.CPU
                ? (hwDecode.label + " + " + encoder.label) : encoder.label;
        final String resTag = finalH >= 1400 ? "2K" : (finalH >= 1040 ? "1080p" : (finalW + "x" + finalH));
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        final String baseName = (snap.blurEnabled ? "BLUR_" : "EXPORT_") + stamp + "_" + resTag + "_" + finalOutFps + "fps";
        final File outFile = new File(rendersDir, baseName + ".mp4");
        final File outThumb = new File(thumbsDir, baseName + ".png");

        final int filterThreads = Math.min(12, Math.max(4, Runtime.getRuntime().availableProcessors()));
        final long renderStartMs = System.currentTimeMillis();
        renderThread = new Thread(() -> {
            try {
                List<String> cmd = new ArrayList<>();
                cmd.add(ffmpeg.getAbsolutePath());
                cmd.add("-y");
                cmd.add("-hide_banner");
                cmd.add("-loglevel"); cmd.add("error");
                cmd.add("-threads"); cmd.add("0");
                cmd.add("-filter_complex_threads"); cmd.add(String.valueOf(filterThreads));
                if (hwDecode != FfmpegLocator.HwDecodeBackend.CPU) {
                    cmd.add("-hwaccel"); cmd.add(hwDecode.hwaccelName);
                    cmd.add("-extra_hw_frames"); cmd.add("8");
                    if (useCudaScale) {
                        cmd.add("-hwaccel_output_format"); cmd.add("cuda");
                    }
                }
                cmd.add("-i"); cmd.add(sourceClip.videoFile.getAbsolutePath());
                cmd.add("-filter_complex"); cmd.add(filterComplex);
                cmd.add("-map"); cmd.add("[vout]");
                cmd.add("-map"); cmd.add("0:a?");
                FfmpegLocator.appendEncoderArgs(cmd, encoder, exportQual, false);
                cmd.add("-c:a"); cmd.add("copy");
                cmd.add("-movflags"); cmd.add("+faststart");
                cmd.add("-progress"); cmd.add("pipe:1");
                cmd.add(outFile.getAbsolutePath());

                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.redirectErrorStream(false);
                Process proc = pb.start();
                renderProcess = proc;

                StringBuilder errBuf = new StringBuilder();
                Thread errReader = new Thread(() -> {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getErrorStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) {
                            errBuf.append(line).append('\n');
                        }
                    } catch (Exception ignored) {
                    }
                }, "jello-blur-err");
                errReader.setDaemon(true);
                errReader.start();

                long totalUs = Math.max(100_000L, (long) (Math.max(0.2, sourceClip.durationSec) * 1_000_000.0));
                String liveSpeed = "";
                try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.startsWith("speed=")) {
                            String sp = line.substring("speed=".length()).trim();
                            if (!sp.isEmpty() && !"N/A".equalsIgnoreCase(sp)) {
                                liveSpeed = " · " + sp;
                            }
                        } else if (line.startsWith("out_time_us=")) {
                            try {
                                long us = Long.parseLong(line.substring("out_time_us=".length()).trim());
                                if (us > 0) {
                                    float p = Math.min(0.99F, (float) (us / (double) totalUs));
                                    renderProgress = p;
                                    renderStatusText = String.format(Locale.US, "Rendering %d%%%s · %s",
                                            Math.round(p * 100.0F), liveSpeed, hwTag);
                                }
                            } catch (NumberFormatException ignored) {
                            }
                        } else if (line.equals("progress=end")) {
                            renderProgress = 1.0F;
                        }
                    }
                }

                int exit = proc.waitFor();
                errReader.join(1000L);
                lastRenderDurationMs = Math.max(1L, System.currentTimeMillis() - renderStartMs);

                if (exit == 0 && outFile.isFile() && outFile.length() > 0L) {
                    extractRenderedThumb(ffmpeg, outFile, outThumb, sourceClip.thumbFile);
                    File metaFile = new File(outFile.getParentFile(), RecordClip.stripExt(outFile.getName()) + ".json");
                    RecordClip rendered = new RecordClip(
                            outFile, metaFile, outThumb,
                            true, finalW, finalH, finalOutFps,
                            sourceClip.durationSec,
                            Math.max(1L, Math.round(sourceClip.durationSec * finalOutFps)),
                            System.currentTimeMillis(),
                            hwTag,
                            snap.describePostEffects()
                    );
                    rendered.saveMeta();
                    lastRenderedClip = rendered;
                    refreshClips();
                    renderProgress = 1.0F;
                    renderStatusText = "Exported " + outFile.getName();
                    postStatus("Rendered " + outFile.getName() + " (" + rendered.formatFileSize() + ")");
                    pushToast("Render Complete · " + resTag + " " + finalOutFps + "fps",
                            AetherisHudRenderer.ToastVariant.INFO);
                } else {
                    if (outFile.isFile()) outFile.delete();
                    String err = errBuf.toString().trim();
                    Client.LOGGER.error("Blur render failed (exit={}): {}", exit, err);
                    renderStatusText = "Render failed (exit " + exit + ")";
                    postStatus("Render failed: check latest.log");
                    pushToast("Render Failed", AetherisHudRenderer.ToastVariant.DISABLED);
                }
            } catch (Exception e) {
                Client.LOGGER.error("Blur render exception", e);
                renderStatusText = "Render cancelled";
            } finally {
                renderProcess = null;
                rendering.set(false);
            }
        }, "jello-blur-render");
        renderThread.setDaemon(true);
        renderThread.start();
        return true;
    }

    public boolean waitForRenderCompletion(long timeoutMs) {
        Thread t = renderThread;
        if (t == null) return !rendering.get();
        try {
            t.join(timeoutMs);
        } catch (InterruptedException ignored) {
        }
        return !rendering.get();
    }

    public void cancelRender() {
        Process p = renderProcess;
        if (p != null) {
            try {
                p.destroyForcibly();
            } catch (Exception ignored) {
            }
        }
        rendering.set(false);
        renderProgress = 0.0F;
        renderStatusText = "Cancelled";
    }

    public void deleteClip(RecordClip clip) {
        if (clip == null) return;
        clip.disposeThumb();
        if (clip.videoFile.isFile()) clip.videoFile.delete();
        if (clip.metaFile.isFile()) clip.metaFile.delete();
        if (clip.thumbFile.isFile()) clip.thumbFile.delete();
        if (selectedClip == clip) selectedClip = null;
        refreshClips();
        postStatus("Deleted " + clip.name);
    }

    public void openClip(RecordClip clip) {
        if (clip == null || !clip.videoFile.isFile()) return;
        try {
            Util.getOperatingSystem().open(clip.videoFile);
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to open clip {}", clip.name, e);
        }
    }

    public void openRecordingsFolder() {
        if (rootDir == null) init();
        if (rootDir != null && !rootDir.exists()) rootDir.mkdirs();
        openDirectoryNative(rootDir);
    }

    public void revealClipInFolder(RecordClip clip) {
        if (clip == null || clip.videoFile == null) {
            openRecordingsFolder();
            return;
        }
        File targetFile = clip.videoFile;
        File parentDir = targetFile.getParentFile();
        if (parentDir == null || !parentDir.isDirectory()) {
            openRecordingsFolder();
            return;
        }
        try {
            boolean win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
            if (win) {
                if (targetFile.isFile()) {
                    // Pass "/select," and canonicalPath as SEPARATE args so Windows explorer.exe handles spaces
                    // (e.g. "C:\Users\liu ty\...") cleanly and jumps straight to the output folder with file selected!
                    String canonical = targetFile.getCanonicalPath();
                    new ProcessBuilder("explorer.exe", "/select,", canonical).start();
                } else {
                    openDirectoryNative(parentDir);
                }
            } else {
                Util.getOperatingSystem().open(parentDir);
            }
            postStatus("Opened " + parentDir.getName() + "/");
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to reveal clip in folder, opening parent directory", e);
            openDirectoryNative(parentDir);
        }
    }

    private void openDirectoryNative(File dir) {
        if (dir == null) return;
        try {
            boolean win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
            if (win) {
                new ProcessBuilder("explorer.exe", dir.getCanonicalPath()).start();
            } else {
                Util.getOperatingSystem().open(dir);
            }
        } catch (Exception e) {
            try {
                Util.getOperatingSystem().open(dir);
            } catch (Exception e2) {
                Client.LOGGER.warn("Failed to open directory {}", dir, e2);
            }
        }
    }

    private RecordClip findClipByFile(File file) {
        for (RecordClip c : clips) {
            if (c.videoFile.equals(file)) return c;
        }
        return null;
    }

    private static void extractRenderedThumb(File ffmpeg, File renderedMp4, File outThumb, File fallbackThumb) {
        try {
            Process p = new ProcessBuilder(
                    ffmpeg.getAbsolutePath(),
                    "-y", "-hide_banner", "-loglevel", "error",
                    "-i", renderedMp4.getAbsolutePath(),
                    "-frames:v", "1",
                    "-vf", "scale=320:-2",
                    outThumb.getAbsolutePath()
            ).start();
            p.waitFor(4, TimeUnit.SECONDS);
            if (!outThumb.isFile() || outThumb.length() == 0L) {
                if (fallbackThumb != null && fallbackThumb.isFile()) {
                    Files.copy(fallbackThumb.toPath(), outThumb.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (Exception ignored) {
            try {
                if (fallbackThumb != null && fallbackThumb.isFile()) {
                    Files.copy(fallbackThumb.toPath(), outThumb.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception ignored2) {
            }
        }
    }

    private RecordSettings snapshotSettings() {
        RecordSettings s = new RecordSettings();
        s.captureResolution = settings.captureResolution;
        s.captureFps = settings.captureFps;
        s.captureQuality = settings.captureQuality;
        s.encoderChoice = settings.encoderChoice;
        s.recordGameAudio = settings.recordGameAudio;
        s.toggleKeyCode = settings.toggleKeyCode;
        s.activeBlurPreset = settings.activeBlurPreset;
        s.blurEnabled = settings.blurEnabled;
        s.exportOutputFps = settings.exportOutputFps;
        s.exportResolution = settings.exportResolution;
        s.blurAmount = settings.blurAmount;
        s.blurWeighting = settings.blurWeighting;
        s.gaussianStdDev = settings.gaussianStdDev;
        s.linearLight = settings.linearLight;
        s.interpMode = settings.interpMode;
        s.interpMultiplier = settings.interpMultiplier;
        s.exportQuality = settings.exportQuality;
        s.exportPreferHevc = settings.exportPreferHevc;
        s.gpuDecode = settings.gpuDecode;
        s.colorPreset = settings.colorPreset;
        s.brightness = settings.brightness;
        s.contrast = settings.contrast;
        s.saturation = settings.saturation;
        s.glowEnabled = settings.glowEnabled;
        s.glowStrength = settings.glowStrength;
        s.casSharpen = settings.casSharpen;
        s.vignette = settings.vignette;
        s.filmGrain = settings.filmGrain;
        return s;
    }

    private static void pushToast(String msg, AetherisHudRenderer.ToastVariant variant) {
        if (Client.INSTANCE.hudProcessor != null && Client.INSTANCE.hudProcessor.aetherisHud != null) {
            Client.INSTANCE.hudProcessor.aetherisHud.pushToast(msg, variant);
        }
    }
}
