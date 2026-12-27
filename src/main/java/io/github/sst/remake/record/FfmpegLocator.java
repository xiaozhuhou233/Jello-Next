package io.github.sst.remake.record;

import io.github.sst.remake.Client;
import io.github.sst.remake.util.client.ConfigUtils;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Shared FFmpeg binary discovery & hardware encoder probe for Jello Next
 * (used by both the in-client high-FPS recorder/blur renderer and main-menu video backgrounds).
 */
public final class FfmpegLocator {

    public enum EncoderBackend {
        H264_NVENC("h264_nvenc", "NVENC H.264", true),
        HEVC_NVENC("hevc_nvenc", "NVENC HEVC", true),
        AV1_NVENC("av1_nvenc", "NVENC AV1", true),
        H264_AMF("h264_amf", "AMF H.264", true),
        H264_QSV("h264_qsv", "QSV H.264", true),
        LIBX264("libx264", "x264 CPU", false),
        LIBOPENH264("libopenh264", "OpenH264 CPU", false),
        MPEG4("mpeg4", "MPEG-4 CPU", false);

        public final String codec;
        public final String label;
        public final boolean hardware;

        EncoderBackend(String codec, String label, boolean hardware) {
            this.codec = codec;
            this.label = label;
            this.hardware = hardware;
        }
    }

    public enum HwDecodeBackend {
        CUDA("cuda", "NVDEC", true),
        D3D11VA("d3d11va", "D3D11", false),
        CPU("", "CPU", false);

        public final String hwaccelName;
        public final String label;
        public final boolean supportsCudaScale;

        HwDecodeBackend(String hwaccelName, String label, boolean supportsCudaScale) {
            this.hwaccelName = hwaccelName;
            this.label = label;
            this.supportsCudaScale = supportsCudaScale;
        }
    }

    private static volatile File cachedFfmpeg;
    private static volatile boolean resolvedOnce = false;
    private static volatile List<EncoderBackend> cachedWorkingEncoders;
    private static volatile HwDecodeBackend cachedHwDecode;

    private FfmpegLocator() {}

    public static synchronized File resolve() {
        if (resolvedOnce && cachedFfmpeg != null && cachedFfmpeg.isFile()) {
            return cachedFfmpeg;
        }
        resolvedOnce = true;

        boolean win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String exeName = win ? "ffmpeg.exe" : "ffmpeg";

        // 1) Bundled/local client tools folder
        File localTools = new File(new File(ConfigUtils.CLIENT_FOLDER, "tools"), exeName);
        if (localTools.isFile()) {
            cachedFfmpeg = localTools;
            return cachedFfmpeg;
        }

        // 2) Explicit environment variable
        String env = System.getenv("JELLO_FFMPEG");
        if (env != null && !env.isBlank()) {
            File envFile = new File(env.trim());
            if (envFile.isFile()) {
                cachedFfmpeg = envFile;
                return cachedFfmpeg;
            }
        }

        // 3) System PATH lookup
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            for (String dir : pathEnv.split(File.pathSeparator)) {
                if (dir == null || dir.isBlank()) continue;
                File candidate = new File(dir.trim(), exeName);
                if (candidate.isFile()) {
                    cachedFfmpeg = candidate;
                    return cachedFfmpeg;
                }
            }
        }

        // 4) Common Windows tool/recorder install paths
        if (win) {
            String localAppData = System.getenv("LOCALAPPDATA");
            String userProfile = System.getenv("USERPROFILE");
            List<String> known = new ArrayList<>();
            known.add("C:\\Program Files (x86)\\ACLOS\\Cross\\recorder-release\\ffmpeg.exe");
            known.add("C:\\ffmpeg\\bin\\ffmpeg.exe");
            known.add("C:\\Program Files\\ffmpeg\\bin\\ffmpeg.exe");
            known.add("C:\\Program Files\\FFmpeg\\bin\\ffmpeg.exe");
            known.add("C:\\ProgramData\\chocolatey\\bin\\ffmpeg.exe");
            if (localAppData != null && !localAppData.isBlank()) {
                known.add(localAppData + "\\Microsoft\\WinGet\\Links\\ffmpeg.exe");
                known.add(localAppData + "\\Programs\\ffmpeg\\bin\\ffmpeg.exe");
            }
            if (userProfile != null && !userProfile.isBlank()) {
                known.add(userProfile + "\\scoop\\shims\\ffmpeg.exe");
                known.add(userProfile + "\\ffmpeg\\bin\\ffmpeg.exe");
            }
            for (String path : known) {
                File f = new File(path);
                if (f.isFile()) {
                    cachedFfmpeg = f;
                    return cachedFfmpeg;
                }
            }
        }

        cachedFfmpeg = null;
        return null;
    }

    public static boolean isAvailable() {
        return resolve() != null;
    }

    public static synchronized List<EncoderBackend> getAvailableEncoders() {
        if (cachedWorkingEncoders != null) {
            return cachedWorkingEncoders;
        }
        File ffmpeg = resolve();
        List<EncoderBackend> working = new ArrayList<>();
        if (ffmpeg == null) {
            cachedWorkingEncoders = working;
            return working;
        }

        Set<String> listed = listEncoderNames(ffmpeg);
        for (EncoderBackend backend : EncoderBackend.values()) {
            if (!listed.contains(backend.codec)) continue;
            if (backend.hardware) {
                if (probeHardwareEncoder(ffmpeg, backend.codec)) {
                    working.add(backend);
                }
            } else {
                working.add(backend);
            }
        }
        if (working.isEmpty()) {
            working.add(EncoderBackend.MPEG4);
        }
        cachedWorkingEncoders = working;
        Client.LOGGER.info("Recorder FFmpeg resolved: {} | active encoders: {}", ffmpeg.getAbsolutePath(), working);
        return working;
    }

    public static synchronized HwDecodeBackend getHwDecodeBackend() {
        if (cachedHwDecode != null) {
            return cachedHwDecode;
        }
        File ffmpeg = resolve();
        if (ffmpeg == null) {
            cachedHwDecode = HwDecodeBackend.CPU;
            return cachedHwDecode;
        }
        List<EncoderBackend> encs = getAvailableEncoders();
        boolean hasNvidia = encs.contains(EncoderBackend.H264_NVENC) || encs.contains(EncoderBackend.HEVC_NVENC);
        if (hasNvidia && probeHwAccel(ffmpeg, "cuda")) {
            cachedHwDecode = HwDecodeBackend.CUDA;
        } else if (probeHwAccel(ffmpeg, "d3d11va")) {
            cachedHwDecode = HwDecodeBackend.D3D11VA;
        } else {
            cachedHwDecode = HwDecodeBackend.CPU;
        }
        Client.LOGGER.info("Recorder GPU decode backend: {}", cachedHwDecode.label);
        return cachedHwDecode;
    }

    private static boolean probeHwAccel(File ffmpeg, String accelName) {
        try {
            Process p = new ProcessBuilder(
                    ffmpeg.getAbsolutePath(),
                    "-hide_banner", "-hwaccels"
            ).redirectErrorStream(true).start();
            boolean listed = false;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.trim().equalsIgnoreCase(accelName)) {
                        listed = true;
                    }
                }
            }
            p.waitFor(3, TimeUnit.SECONDS);
            p.destroyForcibly();
            return listed;
        } catch (Exception e) {
            return false;
        }
    }

    public static EncoderBackend selectEncoder(RecordSettings.EncoderChoice choice) {
        List<EncoderBackend> available = getAvailableEncoders();
        if (available.isEmpty()) return EncoderBackend.MPEG4;
        if (choice == null || choice == RecordSettings.EncoderChoice.AUTO) {
            return available.get(0);
        }
        return switch (choice) {
            case NVENC_H264 -> findOrFallback(available, EncoderBackend.H264_NVENC);
            case NVENC_HEVC -> findOrFallback(available, EncoderBackend.HEVC_NVENC);
            case NVENC_AV1 -> findOrFallback(available, EncoderBackend.AV1_NVENC);
            case AMF_H264 -> findOrFallback(available, EncoderBackend.H264_AMF);
            case CPU_FALLBACK -> {
                for (EncoderBackend e : available) {
                    if (!e.hardware) yield e;
                }
                yield available.get(0);
            }
            default -> available.get(0);
        };
    }

    private static EncoderBackend findOrFallback(List<EncoderBackend> list, EncoderBackend preferred) {
        if (list.contains(preferred)) return preferred;
        return list.get(0);
    }

    /**
     * Appends tuned codec arguments for either ultra-low-latency live capture or high-quality export render.
     */
    public static void appendEncoderArgs(List<String> cmd, EncoderBackend backend, int qualityLevel, boolean liveCapture) {
        // qualityLevel: 0 = Balanced, 1 = High, 2 = Ultra
        int cq = switch (qualityLevel) {
            case 2 -> 14;
            case 0 -> 22;
            default -> 17;
        };
        switch (backend) {
            case H264_NVENC -> {
                cmd.add("-c:v"); cmd.add("h264_nvenc");
                cmd.add("-preset"); cmd.add(liveCapture ? "p1" : (qualityLevel == 2 ? "p4" : "p3"));
                if (liveCapture) {
                    // Single-pass stateless constqp: zero lookahead/VBV GPU contention during live gameplay
                    cmd.add("-tune"); cmd.add("ll");
                    cmd.add("-rc"); cmd.add("constqp");
                    cmd.add("-qp"); cmd.add(String.valueOf(cq));
                    cmd.add("-bf"); cmd.add("0");
                    cmd.add("-zerolatency"); cmd.add("1");
                    cmd.add("-surfaces"); cmd.add("16");
                    cmd.add("-pix_fmt"); cmd.add("yuv420p");
                } else {
                    // Single-pass high-throughput NVENC VBR accepting native nv12 / cuda VRAM frames directly (zero CPU swscale!)
                    cmd.add("-rc"); cmd.add("vbr");
                    cmd.add("-cq"); cmd.add(String.valueOf(cq));
                    cmd.add("-b:v"); cmd.add("0");
                }
            }
            case HEVC_NVENC -> {
                cmd.add("-c:v"); cmd.add("hevc_nvenc");
                cmd.add("-preset"); cmd.add(liveCapture ? "p1" : (qualityLevel == 2 ? "p4" : "p3"));
                if (liveCapture) {
                    cmd.add("-tune"); cmd.add("ll");
                    cmd.add("-rc"); cmd.add("constqp");
                    cmd.add("-qp"); cmd.add(String.valueOf(cq + 2));
                    cmd.add("-bf"); cmd.add("0");
                    cmd.add("-zerolatency"); cmd.add("1");
                    cmd.add("-surfaces"); cmd.add("16");
                    cmd.add("-pix_fmt"); cmd.add("yuv420p");
                } else {
                    cmd.add("-rc"); cmd.add("vbr");
                    cmd.add("-cq"); cmd.add(String.valueOf(cq + 2));
                    cmd.add("-b:v"); cmd.add("0");
                }
                cmd.add("-tag:v"); cmd.add("hvc1");
            }
            case AV1_NVENC -> {
                cmd.add("-c:v"); cmd.add("av1_nvenc");
                cmd.add("-preset"); cmd.add(liveCapture ? "p1" : (qualityLevel == 2 ? "p4" : "p3"));
                if (liveCapture) {
                    cmd.add("-tune"); cmd.add("ll");
                    cmd.add("-rc"); cmd.add("constqp");
                    cmd.add("-qp"); cmd.add(String.valueOf(cq + 3));
                    cmd.add("-bf"); cmd.add("0");
                    cmd.add("-zerolatency"); cmd.add("1");
                    cmd.add("-surfaces"); cmd.add("16");
                    cmd.add("-pix_fmt"); cmd.add("yuv420p");
                } else {
                    cmd.add("-rc"); cmd.add("vbr");
                    cmd.add("-cq"); cmd.add(String.valueOf(cq + 4));
                    cmd.add("-b:v"); cmd.add("0");
                }
            }
            case H264_AMF -> {
                cmd.add("-c:v"); cmd.add("h264_amf");
                cmd.add("-usage"); cmd.add(liveCapture ? "ultralowlatency" : "transcoding");
                cmd.add("-quality"); cmd.add(liveCapture ? "speed" : "balanced");
                cmd.add("-rc"); cmd.add("cqp");
                cmd.add("-qp_i"); cmd.add(String.valueOf(cq));
                cmd.add("-qp_p"); cmd.add(String.valueOf(cq + 1));
                if (liveCapture) {
                    cmd.add("-pix_fmt"); cmd.add("yuv420p");
                }
            }
            case H264_QSV -> {
                cmd.add("-c:v"); cmd.add("h264_qsv");
                cmd.add("-preset"); cmd.add(liveCapture ? "veryfast" : "fast");
                cmd.add("-global_quality"); cmd.add(String.valueOf(cq + 2));
                if (liveCapture) {
                    cmd.add("-pix_fmt"); cmd.add("yuv420p");
                }
            }
            case LIBX264 -> {
                cmd.add("-c:v"); cmd.add("libx264");
                cmd.add("-preset"); cmd.add(liveCapture ? "ultrafast" : "medium");
                cmd.add("-crf"); cmd.add(String.valueOf(cq));
                cmd.add("-pix_fmt"); cmd.add("yuv420p");
            }
            case LIBOPENH264 -> {
                cmd.add("-c:v"); cmd.add("libopenh264");
                cmd.add("-b:v"); cmd.add(qualityLevel == 2 ? "32M" : (qualityLevel == 1 ? "20M" : "12M"));
                cmd.add("-pix_fmt"); cmd.add("yuv420p");
            }
            default -> {
                cmd.add("-c:v"); cmd.add("mpeg4");
                cmd.add("-q:v"); cmd.add(qualityLevel == 2 ? "2" : (qualityLevel == 1 ? "4" : "6"));
                cmd.add("-pix_fmt"); cmd.add("yuv420p");
            }
        }
    }

    private static Set<String> listEncoderNames(File ffmpeg) {
        Set<String> names = new LinkedHashSet<>();
        try {
            Process p = new ProcessBuilder(ffmpeg.getAbsolutePath(), "-hide_banner", "-encoders")
                    .redirectErrorStream(true)
                    .start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String trimmed = line.trim();
                    if (trimmed.length() > 8 && trimmed.charAt(0) == 'V') {
                        String[] parts = trimmed.split("\\s+");
                        if (parts.length >= 2) {
                            names.add(parts[1].trim());
                        }
                    }
                }
            }
            p.waitFor(4, TimeUnit.SECONDS);
            p.destroyForcibly();
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to list FFmpeg encoders", e);
        }
        return names;
    }

    private static boolean probeHardwareEncoder(File ffmpeg, String codec) {
        try {
            Process p = new ProcessBuilder(
                    ffmpeg.getAbsolutePath(),
                    "-hide_banner", "-loglevel", "error", "-y",
                    "-f", "lavfi", "-i", "color=c=black:s=256x144:r=30:d=0.05",
                    "-frames:v", "1",
                    "-c:v", codec,
                    "-pix_fmt", "yuv420p",
                    "-f", "null", "-"
            ).redirectErrorStream(true).start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                while (br.readLine() != null) {
                    // drain output
                }
            }
            boolean done = p.waitFor(4, TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }
}
