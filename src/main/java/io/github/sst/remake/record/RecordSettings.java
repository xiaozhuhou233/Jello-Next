package io.github.sst.remake.record;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Persistent configuration for the Jello Next In-Client Recorder, blur.exe Motion Blur engine,
 * and stackable Post-Processing Filters.
 */
public final class RecordSettings {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public enum ResolutionPreset {
        NATIVE("Native", 0, 0),
        P1080("1080p", 1920, 1080),
        P1440("2K", 2560, 1440);

        public final String label;
        public final int width;
        public final int height;

        ResolutionPreset(String label, int width, int height) {
            this.label = label;
            this.width = width;
            this.height = height;
        }
    }

    public enum EncoderChoice {
        AUTO("Auto GPU"),
        NVENC_H264("NVENC 264"),
        NVENC_HEVC("NVENC HEVC"),
        NVENC_AV1("NVENC AV1"),
        AMF_H264("AMF 264"),
        CPU_FALLBACK("CPU");

        public final String label;

        EncoderChoice(String label) {
            this.label = label;
        }
    }

    public enum InterpMode {
        AUTO("Auto"),
        OFF("Off"),
        OPTICAL_FLOW("Optical Flow"),
        FAST_BLEND("Fast Blend");

        public final String label;

        InterpMode(String label) {
            this.label = label;
        }
    }

    public enum BlurPreset {
        CUSTOM("Custom", ""),
        VEGAS_60("Vegas 60", "vegas · 1.15x · 60fps · H.265"),
        LOW_FPS_31("Low FPS 31", "gauss · 1.70x · 31fps · 10x"),
        HIGH_FPS_31("High FPS 31", "gauss · 1.50x · 31fps · 5x");

        public final String label;
        public final String specHint;

        BlurPreset(String label, String specHint) {
            this.label = label;
            this.specHint = specHint;
        }
    }

    public enum ColorGradePreset {
        NONE("None"),
        ANIME_VIBRANT("Anime"),
        CINEMA_WARM("Cinema"),
        COLD_NIGHT("Cold Night"),
        PASTEL_SOFT("Pastel"),
        BW_FILM("B&W");

        public final String label;

        ColorGradePreset(String label) {
            this.label = label;
        }
    }

    // --- Capture settings ---
    public ResolutionPreset captureResolution = ResolutionPreset.P1080;
    public int captureFps = 60; // 60, 90, 120, 180, 240 (60 default keeps game FPS rock-solid; Blur presets interpolate cleanly)
    public int captureQuality = 1; // 0=Balanced, 1=High, 2=Ultra
    public EncoderChoice encoderChoice = EncoderChoice.AUTO;
    public boolean recordGameAudio = true; // Game-only audio (zero mic / zero desktop audio)
    public int toggleKeyCode = GLFW.GLFW_KEY_F9;

    // --- blur.exe Motion Blur settings ---
    public BlurPreset activeBlurPreset = BlurPreset.CUSTOM;
    public boolean blurEnabled = true;
    public int exportOutputFps = 60; // 31, 60, or 120
    public ResolutionPreset exportResolution = ResolutionPreset.NATIVE; // NATIVE = Keep Source
    public float blurAmount = 1.0F; // 0.20 .. 2.00 (shutter ratio)
    public BlurMath.Weighting blurWeighting = BlurMath.Weighting.GAUSSIAN_SYM;
    public float gaussianStdDev = 1.0F; // 0.40 .. 2.50
    public boolean linearLight = false; // gamma-aware blend (blur gamma: 1 => false)
    public InterpMode interpMode = InterpMode.AUTO;
    public int interpMultiplier = 0; // 0 = auto, 5 = 5x (High FPS), 10 = 10x (Low FPS)
    public int exportQuality = 1; // 0=Balanced (CQ~22), 1=High (CQ~17), 2=Ultra (CQ~14)
    public boolean exportPreferHevc = false; // true for H.265/HEVC Vegas 60 preset
    public boolean gpuDecode = true; // Hardware GPU video decoding (NVDEC CUDA / D3D11VA) + CUDA scaling during Blur export

    // --- Stackable Post-Processing Filters ---
    public ColorGradePreset colorPreset = ColorGradePreset.NONE;
    public float brightness = 0.0F; // -0.25 .. +0.25
    public float contrast = 1.0F;   //  0.75 ..  1.45
    public float saturation = 1.0F; //  0.00 ..  1.80
    public boolean glowEnabled = false;
    public float glowStrength = 0.36F; // 0.15 .. 0.85
    public boolean casSharpen = false;
    public boolean vignette = false;
    public boolean filmGrain = false;

    public static final int[] CAPTURE_FPS_OPTIONS = {60, 90, 120, 180, 240};
    public static final int[] EXPORT_FPS_OPTIONS = {31, 60, 120};

    /**
     * Applies one of the 3 bundled blur.exe v2.42 motion-blur presets faithfully.
     */
    public void applyBlurPreset(BlurPreset preset) {
        if (preset == null || preset == BlurPreset.CUSTOM) {
            activeBlurPreset = BlurPreset.CUSTOM;
            return;
        }
        activeBlurPreset = preset;
        blurEnabled = true;
        gaussianStdDev = 1.0F;
        linearLight = false; // All 3 v2.42 configs specify blur gamma: 1
        switch (preset) {
            case VEGAS_60 -> {
                // Inline [blur v2.42]: vegas, amount 1.15, 60fps, interp 1000, h265 quality 23 GPU
                blurAmount = 1.15F;
                exportOutputFps = 60;
                blurWeighting = BlurMath.Weighting.VEGAS;
                interpMode = InterpMode.FAST_BLEND;
                interpMultiplier = 5;
                exportQuality = 0; // CQ ~22-23
                exportPreferHevc = true;
            }
            case LOW_FPS_31 -> {
                // 低帧配置.zip (.blur-config.cfg): gaussian_sym, amount 1.7, 31fps, 10x interp, h264 quality 8
                blurAmount = 1.70F;
                exportOutputFps = 31;
                blurWeighting = BlurMath.Weighting.GAUSSIAN_SYM;
                interpMode = InterpMode.FAST_BLEND;
                interpMultiplier = 10;
                exportQuality = 2; // Ultra
                exportPreferHevc = false;
            }
            case HIGH_FPS_31 -> {
                // 高帧配置.zip (.blur-config.cfg): gaussian_sym, amount 1.5, 31fps, 5x interp, h264 quality 8
                blurAmount = 1.50F;
                exportOutputFps = 31;
                blurWeighting = BlurMath.Weighting.GAUSSIAN_SYM;
                interpMode = InterpMode.AUTO;
                interpMultiplier = 5;
                exportQuality = 2; // Ultra
                exportPreferHevc = false;
            }
            default -> {}
        }
    }

    public void markBlurCustom() {
        activeBlurPreset = BlurPreset.CUSTOM;
        interpMultiplier = 0;
        exportPreferHevc = false;
    }

    public void save(File file) {
        try {
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            JsonObject obj = new JsonObject();
            obj.addProperty("captureResolution", captureResolution.name());
            obj.addProperty("captureFps", captureFps);
            obj.addProperty("captureQuality", captureQuality);
            obj.addProperty("encoderChoice", encoderChoice.name());
            obj.addProperty("recordGameAudio", recordGameAudio);
            obj.addProperty("toggleKeyCode", toggleKeyCode);

            obj.addProperty("activeBlurPreset", activeBlurPreset.name());
            obj.addProperty("blurEnabled", blurEnabled);
            obj.addProperty("exportOutputFps", exportOutputFps);
            obj.addProperty("exportResolution", exportResolution.name());
            obj.addProperty("blurAmount", blurAmount);
            obj.addProperty("blurWeighting", blurWeighting.name());
            obj.addProperty("gaussianStdDev", gaussianStdDev);
            obj.addProperty("linearLight", linearLight);
            obj.addProperty("interpMode", interpMode.name());
            obj.addProperty("interpMultiplier", interpMultiplier);
            obj.addProperty("exportQuality", exportQuality);
            obj.addProperty("exportPreferHevc", exportPreferHevc);
            obj.addProperty("gpuDecode", gpuDecode);

            obj.addProperty("colorPreset", colorPreset.name());
            obj.addProperty("brightness", brightness);
            obj.addProperty("contrast", contrast);
            obj.addProperty("saturation", saturation);
            obj.addProperty("glowEnabled", glowEnabled);
            obj.addProperty("glowStrength", glowStrength);
            obj.addProperty("casSharpen", casSharpen);
            obj.addProperty("vignette", vignette);
            obj.addProperty("filmGrain", filmGrain);

            Files.writeString(file.toPath(), GSON.toJson(obj), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to save recorder settings", e);
        }
    }

    public void load(File file) {
        if (file == null || !file.isFile()) return;
        try {
            JsonObject obj = JsonParser.parseString(Files.readString(file.toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
            captureResolution = parseEnum(obj, "captureResolution", ResolutionPreset.class, captureResolution);
            captureFps = clampInt(getInt(obj, "captureFps", captureFps), 30, 480);
            captureQuality = clampInt(getInt(obj, "captureQuality", captureQuality), 0, 2);
            encoderChoice = parseEnum(obj, "encoderChoice", EncoderChoice.class, encoderChoice);
            recordGameAudio = getBool(obj, "recordGameAudio", recordGameAudio);
            toggleKeyCode = getInt(obj, "toggleKeyCode", toggleKeyCode);

            activeBlurPreset = parseEnum(obj, "activeBlurPreset", BlurPreset.class, activeBlurPreset);
            blurEnabled = getBool(obj, "blurEnabled", blurEnabled);
            exportOutputFps = clampInt(getInt(obj, "exportOutputFps", exportOutputFps), 24, 240);
            exportResolution = parseEnum(obj, "exportResolution", ResolutionPreset.class, exportResolution);
            blurAmount = clampFloat(getFloat(obj, "blurAmount", blurAmount), 0.20F, 2.00F);
            blurWeighting = parseEnum(obj, "blurWeighting", BlurMath.Weighting.class, blurWeighting);
            gaussianStdDev = clampFloat(getFloat(obj, "gaussianStdDev", gaussianStdDev), 0.40F, 2.50F);
            linearLight = getBool(obj, "linearLight", linearLight);
            interpMode = parseEnum(obj, "interpMode", InterpMode.class, interpMode);
            interpMultiplier = clampInt(getInt(obj, "interpMultiplier", interpMultiplier), 0, 16);
            exportQuality = clampInt(getInt(obj, "exportQuality", exportQuality), 0, 2);
            exportPreferHevc = getBool(obj, "exportPreferHevc", exportPreferHevc);
            gpuDecode = getBool(obj, "gpuDecode", gpuDecode);

            colorPreset = parseEnum(obj, "colorPreset", ColorGradePreset.class, colorPreset);
            brightness = clampFloat(getFloat(obj, "brightness", brightness), -0.25F, 0.25F);
            contrast = clampFloat(getFloat(obj, "contrast", contrast), 0.75F, 1.45F);
            saturation = clampFloat(getFloat(obj, "saturation", saturation), 0.00F, 1.80F);
            glowEnabled = getBool(obj, "glowEnabled", glowEnabled);
            glowStrength = clampFloat(getFloat(obj, "glowStrength", glowStrength), 0.15F, 0.85F);
            casSharpen = getBool(obj, "casSharpen", casSharpen);
            vignette = getBool(obj, "vignette", vignette);
            filmGrain = getBool(obj, "filmGrain", filmGrain);
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to load recorder settings", e);
        }
    }

    public String describePostEffects() {
        StringBuilder sb = new StringBuilder();
        if (blurEnabled) {
            if (activeBlurPreset != BlurPreset.CUSTOM) {
                sb.append(activeBlurPreset.label).append(' ');
            } else {
                sb.append("Blur ");
            }
            sb.append(String.format(java.util.Locale.US, "%.2fx ", blurAmount))
                    .append(blurWeighting.label);
        }
        if (colorPreset != ColorGradePreset.NONE) {
            appendSep(sb).append(colorPreset.label);
        }
        if (glowEnabled) appendSep(sb).append("Glow");
        if (casSharpen) appendSep(sb).append("CAS");
        if (vignette) appendSep(sb).append("Vignette");
        if (filmGrain) appendSep(sb).append("Grain");
        if (Math.abs(brightness) > 0.015F || Math.abs(contrast - 1.0F) > 0.02F || Math.abs(saturation - 1.0F) > 0.02F) {
            appendSep(sb).append("Grade");
        }
        return sb.length() == 0 ? "Clean Export" : sb.toString();
    }

    private static StringBuilder appendSep(StringBuilder sb) {
        if (sb.length() > 0) sb.append(" + ");
        return sb;
    }

    private static <E extends Enum<E>> E parseEnum(JsonObject o, String key, Class<E> cls, E fallback) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) return fallback;
        try {
            return Enum.valueOf(cls, o.get(key).getAsString());
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static int getInt(JsonObject o, String key, int def) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsInt() : def;
    }

    private static float getFloat(JsonObject o, String key, float def) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsFloat() : def;
    }

    private static boolean getBool(JsonObject o, String key, boolean def) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsBoolean() : def;
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static float clampFloat(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
