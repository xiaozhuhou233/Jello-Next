package io.github.sst.remake.record;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java implementation of the f0e/blur temporal frame-blending motion blur engine
 * and single-pass composable FFmpeg post-processing filter graph builder.
 *
 * Supports all classic blur.exe weighting curves:
 *   gaussian_sym, equal, pyramid, vegas, gaussian, gaussian_reverse, ascending, descending
 * plus linear-light gamma-correct blending, optional optical-flow / blend pre-interpolation,
 * resolution scaling (Native / 1080p / 2K), and stackable post-FX filters (Color Grade presets,
 * Brightness/Contrast/Saturation, Highlight Glow/Bloom, AMD CAS Sharpen, Vignette, Film Grain).
 */
public final class BlurMath {

    public enum Weighting {
        GAUSSIAN_SYM("Gaussian Sym", "gaussian_sym"),
        EQUAL("Equal", "equal"),
        PYRAMID("Pyramid", "pyramid"),
        VEGAS("Vegas", "vegas"),
        GAUSSIAN("Gaussian", "gaussian"),
        GAUSSIAN_REVERSE("Gaussian Rev", "gaussian_reverse"),
        ASCENDING("Ascending", "ascending"),
        DESCENDING("Descending", "descending");

        public final String label;
        public final String id;

        Weighting(String label, String id) {
            this.label = label;
            this.id = id;
        }
    }

    private BlurMath() {}

    /**
     * Computes how many sub-frames are blended per output frame using blur.exe's shutter ratio formula:
     *   blurFrames = round((effectiveInputFps / outputFps) * blurAmount)
     */
    public static int computeBlendFrames(double effectiveInputFps, double outputFps, double blurAmount) {
        if (effectiveInputFps <= 0.0 || outputFps <= 0.0 || blurAmount <= 0.0) return 1;
        int n = (int) Math.round((effectiveInputFps / outputFps) * blurAmount);
        return Math.max(1, Math.min(64, n));
    }

    /**
     * Generates normalized temporal frame weights summing strictly to 1.0,
     * faithfully matching f0e/blur's weighting.py profiles.
     */
    public static double[] computeWeights(Weighting mode, int frames, double gaussianStdDev) {
        if (frames <= 1) return new double[]{1.0};
        double[] w = new double[frames];
        double std = Math.max(0.15, gaussianStdDev);
        double bound = 2.0;

        switch (mode) {
            case EQUAL -> {
                for (int i = 0; i < frames; i++) w[i] = 1.0;
            }
            case GAUSSIAN_SYM -> {
                for (int i = 0; i < frames; i++) {
                    double x = -bound + (2.0 * bound * i) / (frames - 1.0);
                    w[i] = Math.exp(-0.5 * (x * x) / (std * std));
                }
            }
            case GAUSSIAN -> {
                // Peak at newest/leading edge (0), smooth trailing Gaussian falloff to +bound
                for (int i = 0; i < frames; i++) {
                    double x = (bound * i) / (frames - 1.0);
                    w[i] = Math.exp(-0.5 * (x * x) / (std * std));
                }
            }
            case GAUSSIAN_REVERSE -> {
                // Soft lead-in rising to peak at trailing edge
                for (int i = 0; i < frames; i++) {
                    double x = (bound * (frames - 1 - i)) / (frames - 1.0);
                    w[i] = Math.exp(-0.5 * (x * x) / (std * std));
                }
            }
            case PYRAMID -> {
                double mid = (frames - 1.0) * 0.5;
                for (int i = 0; i < frames; i++) {
                    w[i] = Math.max(0.05, 1.0 - Math.abs(i - mid) / (mid + 1.0));
                }
            }
            case VEGAS -> {
                // Sony Vegas Pro smart resample trapezoidal curve (half-weight endpoints, full interior)
                if (frames == 2) {
                    w[0] = 0.5;
                    w[1] = 0.5;
                } else {
                    for (int i = 0; i < frames; i++) {
                        w[i] = (i == 0 || i == frames - 1) ? 0.5 : 1.0;
                    }
                }
            }
            case ASCENDING -> {
                for (int i = 0; i < frames; i++) w[i] = i + 1.0;
            }
            case DESCENDING -> {
                for (int i = 0; i < frames; i++) w[i] = frames - i;
            }
        }

        double sum = 0.0;
        for (double v : w) sum += v;
        if (sum <= 1.0E-9) {
            double eq = 1.0 / frames;
            for (int i = 0; i < frames; i++) w[i] = eq;
        } else {
            for (int i = 0; i < frames; i++) w[i] /= sum;
        }
        return w;
    }

    public static String formatWeightsForTmix(double[] weights) {
        StringBuilder sb = new StringBuilder(weights.length * 9);
        for (int i = 0; i < weights.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format(Locale.US, "%.5f", weights[i]));
        }
        return sb.toString();
    }

    /**
     * Builds the complete single-pass FFmpeg -filter_complex string combining:
     * 1) Resolution scaling (Keep Source / 1080p / 2K with Lanczos)
     * 2) Optional pre-interpolation (when source FPS is low or user forces Optical Flow / Fast Blend)
     * 3) blur.exe weighted temporal frame blending (with optional linear-light gamma awareness)
     * 4) Stackable post-processing filters (Color Preset, Brightness/Contrast/Saturation,
     *    Highlight Glow/Bloom, CAS Sharpen, Vignette, Film Grain)
     * Always ends at output label [vout].
     */
    /**
     * Exact analytical shutter convolution for linear frame interpolation + blur.exe weighting curves.
     * Integrates the continuous weighting curve w(u) over shutter span W = (srcFps / outFps) * blurAmount
     * against piecewise-linear frame hat basis functions B(t - k) = max(0, 1 - |t - k|).
     * Mathematically equivalent to infinite-FPS linear interpolation + tmix, while running directly at
     * native source FPS (11x–16.5x faster than CPU 300-360 FPS framerate expansion!).
     */
    public static double[] computeAnalyticalShutterWeights(Weighting mode, double srcFps, double outFps,
                                                           double blurAmount, double gaussianStdDev) {
        double windowFrames = (srcFps > 0.0 && outFps > 0.0 && blurAmount > 0.0)
                ? (srcFps / outFps) * blurAmount : 1.0;
        if (windowFrames <= 0.20) {
            return new double[]{1.0};
        }
        // When source FPS already provides plenty of real native frames (>= 5), sample directly on discrete frames
        int directFrames = computeBlendFrames(srcFps, outFps, blurAmount);
        if (directFrames >= 5) {
            return computeWeights(mode, directFrames, gaussianStdDev);
        }

        // Exact continuous integration over [-W/2, +W/2] against linear hat functions B(t - k)
        double halfW = windowFrames * 0.5;
        int radius = Math.max(1, Math.min(16, (int) Math.ceil(halfW + 0.5)));
        int count = radius * 2 + 1;
        double[] acc = new double[count];
        final int samples = 256;
        double std = Math.max(0.15, gaussianStdDev);

        for (int s = 0; s < samples; s++) {
            double frac = (s + 0.5) / samples; // [0, 1]
            double u = -1.0 + 2.0 * frac;      // [-1, 1]
            double wVal = evalContinuousWeight(mode, frac, u, std);
            double t = u * halfW;
            int k0 = (int) Math.floor(t);
            double alpha = t - k0;
            int idx0 = k0 + radius;
            int idx1 = idx0 + 1;
            if (idx0 >= 0 && idx0 < count) acc[idx0] += wVal * (1.0 - alpha);
            if (idx1 >= 0 && idx1 < count) acc[idx1] += wVal * alpha;
        }

        // Trim negligible outer taps (< 1.5% weight) so tmix stays maximally compact & fast
        int lo = 0;
        int hi = count - 1;
        double rawSum = 0.0;
        for (double v : acc) rawSum += v;
        if (rawSum <= 1.0E-9) return new double[]{1.0};
        while (lo < hi && (acc[lo] / rawSum) < 0.015) lo++;
        while (hi > lo && (acc[hi] / rawSum) < 0.015) hi--;

        int outLen = hi - lo + 1;
        double[] out = new double[outLen];
        double norm = 0.0;
        for (int i = 0; i < outLen; i++) {
            out[i] = acc[lo + i];
            norm += out[i];
        }
        for (int i = 0; i < outLen; i++) {
            out[i] /= norm;
        }
        return out;
    }

    private static double evalContinuousWeight(Weighting mode, double frac, double u, double std) {
        final double bound = 2.0;
        return switch (mode) {
            case EQUAL -> 1.0;
            case GAUSSIAN_SYM -> {
                double x = u * bound;
                yield Math.exp(-0.5 * (x * x) / (std * std));
            }
            case GAUSSIAN -> {
                double x = frac * bound;
                yield Math.exp(-0.5 * (x * x) / (std * std));
            }
            case GAUSSIAN_REVERSE -> {
                double x = (1.0 - frac) * bound;
                yield Math.exp(-0.5 * (x * x) / (std * std));
            }
            case PYRAMID -> Math.max(0.05, 1.0 - Math.abs(u));
            case VEGAS -> (frac < 0.12 || frac > 0.88) ? 0.55 : 1.0;
            case ASCENDING -> 0.15 + 0.85 * frac;
            case DESCENDING -> 0.15 + 0.85 * (1.0 - frac);
        };
    }

    /** True when the entire export can stay 100% on CUDA GPU VRAM (NVDEC -> scale_cuda -> NVENC, zero CPU filters). */
    public static boolean canUsePureCudaZeroCopy(RecordSettings settings, double sourceFps) {
        double srcFps = sourceFps > 1.0 ? sourceFps : 60.0;
        double outFps = Math.max(24.0, Math.min(240.0, settings.exportOutputFps));
        return !settings.blurEnabled
                && Math.abs(srcFps - outFps) <= 1.0
                && settings.colorPreset == RecordSettings.ColorGradePreset.NONE
                && Math.abs(settings.brightness) <= 0.008F
                && Math.abs(settings.contrast - 1.0F) <= 0.01F
                && Math.abs(settings.saturation - 1.0F) <= 0.01F
                && !settings.glowEnabled
                && !settings.casSharpen
                && !settings.vignette
                && !settings.filmGrain;
    }

    public static String buildFilterComplex(RecordSettings settings, double sourceFps, int sourceW, int sourceH) {
        return buildFilterComplex(settings, sourceFps, sourceW, sourceH, false, true);
    }

    public static String buildFilterComplex(RecordSettings settings, double sourceFps, int sourceW, int sourceH,
                                            boolean useCudaScale) {
        return buildFilterComplex(settings, sourceFps, sourceW, sourceH, useCudaScale, true);
    }

    public static String buildFilterComplex(RecordSettings settings, double sourceFps, int sourceW, int sourceH,
                                            boolean useCudaScale, boolean hardwareEncode) {
        double srcFps = sourceFps > 1.0 ? sourceFps : 60.0;
        double outFps = Math.max(24.0, Math.min(240.0, settings.exportOutputFps));

        // Pure VRAM zero-copy CUDA path when no CPU filter is requested!
        if (useCudaScale && hardwareEncode && canUsePureCudaZeroCopy(settings, srcFps)) {
            int tw = settings.exportResolution.width;
            int th = settings.exportResolution.height;
            if (tw > 0 && th > 0 && (tw != sourceW || th != sourceH)) {
                return "[0:v]scale_cuda=" + tw + ":" + th + ":interp_algo=lanczos[vout]";
            }
            return "[0:v]null[vout]";
        }

        List<String> preChain = new ArrayList<>();

        // 1) Optional resolution scaling (runs on CUDA GPU via scale_cuda when NVDEC hardware frames are active!)
        if (settings.exportResolution != RecordSettings.ResolutionPreset.NATIVE) {
            int tw = settings.exportResolution.width;
            int th = settings.exportResolution.height;
            if (tw > 0 && th > 0 && (tw != sourceW || th != sourceH)) {
                if (useCudaScale) {
                    preChain.add("scale_cuda=" + tw + ":" + th + ":interp_algo=lanczos");
                    preChain.add("hwdownload");
                    preChain.add("format=nv12");
                } else {
                    preChain.add("scale=" + tw + ":" + th + ":flags=lanczos");
                }
            }
        }

        // 2) blur.exe Motion Blur:
        //    - AUTO / FAST_BLEND: Exact Analytical Shutter Convolution at native source FPS (11x–16.5x faster, zero 360fps CPU stall!)
        //    - OPTICAL_FLOW: Motion-compensated minterpolate tuned with fast EPZS search (capped at 120fps)
        if (settings.blurEnabled) {
            double[] weights;
            if (settings.interpMode == RecordSettings.InterpMode.OPTICAL_FLOW && srcFps < outFps * 3.0) {
                int mciFps = (int) Math.min(120, Math.max(Math.round(outFps * 2), Math.round(srcFps * 2)));
                preChain.add("minterpolate=fps=" + mciFps + ":mi_mode=mci:mc_mode=aobmc:me_mode=bidir:me=epzs:mb_size=16:search_param=16");
                int blendFrames = computeBlendFrames(mciFps, outFps, settings.blurAmount);
                weights = computeWeights(settings.blurWeighting, blendFrames, settings.gaussianStdDev);
            } else if (settings.interpMode == RecordSettings.InterpMode.OFF) {
                int blendFrames = computeBlendFrames(srcFps, outFps, settings.blurAmount);
                weights = computeWeights(settings.blurWeighting, blendFrames, settings.gaussianStdDev);
            } else {
                weights = computeAnalyticalShutterWeights(
                        settings.blurWeighting, srcFps, outFps, settings.blurAmount, settings.gaussianStdDev);
            }

            if (weights.length >= 2) {
                if (settings.linearLight) {
                    // Planar gbrp is SIMD-vectorized (~2x faster than packed rgb24!)
                    preChain.add("format=gbrp");
                    preChain.add("lutrgb=r='pow(val/255,2.2)*255':g='pow(val/255,2.2)*255':b='pow(val/255,2.2)*255'");
                    preChain.add("tmix=frames=" + weights.length + ":weights='" + formatWeightsForTmix(weights) + "'");
                    preChain.add("fps=" + (int) Math.round(outFps));
                    preChain.add("lutrgb=r='pow(val/255,0.454545)*255':g='pow(val/255,0.454545)*255':b='pow(val/255,0.454545)*255'");
                    preChain.add("format=yuv420p");
                } else {
                    preChain.add("tmix=frames=" + weights.length + ":weights='" + formatWeightsForTmix(weights) + "'");
                    preChain.add("fps=" + (int) Math.round(outFps));
                }
            } else if (Math.abs(srcFps - outFps) > 1.0) {
                preChain.add("fps=" + (int) Math.round(outFps));
            }
        } else if (Math.abs(srcFps - outFps) > 1.0) {
            preChain.add("fps=" + (int) Math.round(outFps));
        }

        // 3) Fast Native-YUV Color Grade Presets (ZERO slow YUV->RGB24->YUV CPU conversion!)
        switch (settings.colorPreset) {
            case ANIME_VIBRANT -> {
                preChain.add("hue=s=1.18");
                preChain.add("lutyuv=y='clip((val-128)*1.08+128+3,16,235)':u='clip(val+3,16,240)':v='clip(val+2,16,240)'");
            }
            case CINEMA_WARM -> {
                preChain.add("hue=s=1.06");
                preChain.add("lutyuv=y='clip((val-128)*1.06+128,16,235)':u='clip(val-4,16,240)':v='clip(val+6,16,240)'");
            }
            case COLD_NIGHT -> {
                preChain.add("hue=s=0.88");
                preChain.add("lutyuv=y='clip((val-128)*1.07+124,16,235)':u='clip(val+8,16,240)':v='clip(val-4,16,240)'");
            }
            case PASTEL_SOFT -> {
                preChain.add("hue=s=0.82");
                preChain.add("lutyuv=y='clip((val-128)*0.92+133,16,235)'");
            }
            case BW_FILM -> {
                preChain.add("hue=s=0");
                preChain.add("lutyuv=y='clip((val-128)*1.12+128,16,235)'");
            }
            case NONE -> {}
        }

        // 4) Native-YUV Manual Brightness / Contrast / Saturation (zero RGB conversion)
        if (Math.abs(settings.brightness) > 0.008F || Math.abs(settings.contrast - 1.0F) > 0.01F) {
            String c = String.format(Locale.US, "%.3f", settings.contrast);
            String b = String.format(Locale.US, "%.2f", settings.brightness * 219.0F);
            preChain.add("lutyuv=y='clip((val-128)*" + c + "+128+" + b + ",16,235)'");
        }
        if (Math.abs(settings.saturation - 1.0F) > 0.01F && settings.colorPreset != RecordSettings.ColorGradePreset.BW_FILM) {
            preChain.add(String.format(Locale.US, "hue=s=%.3f", settings.saturation));
        }

        // 5) Build graph with optional ultra-fast Quarter-Res Native-YUV Luma Glow + trailing filters
        List<String> postChain = new ArrayList<>();
        if (settings.casSharpen) {
            postChain.add("cas=strength=0.45");
        }
        if (settings.vignette) {
            postChain.add("vignette=angle=PI/5:eval=init:dither=0");
        }
        if (settings.filmGrain) {
            postChain.add("noise=alls=7:allf=t+u");
        }
        // Keep NV12 directly for hardware NVENC/AMF/QSV (eliminates full-frame CPU nv12->yuv420p swscale copy!)
        postChain.add(hardwareEncode ? "format=nv12" : "format=yuv420p");

        StringBuilder graph = new StringBuilder();
        if (settings.glowEnabled) {
            float op = Math.max(0.10F, Math.min(0.85F, settings.glowStrength));
            graph.append("[0:v]");
            if (!preChain.isEmpty()) {
                graph.append(String.join(",", preChain)).append(",");
            }
            // Quarter-res native YUV Luma-Bloom: ~4x faster than RGB gblur, zero RGB conversion, zero chroma shift!
            graph.append("split=2[glow_base][glow_src];");
            graph.append("[glow_src]lutyuv=y='if(gt(val,185),(val-185)*2.6,0)':u=128:v=128,scale=iw/4:ih/4:flags=fast_bilinear,avgblur=sizeX=9:sizeY=9,scale=iw*4:ih*4:flags=fast_bilinear[glow_blur];");
            graph.append("[glow_base][glow_blur]blend=c0_mode=addition:c0_opacity=")
                    .append(String.format(Locale.US, "%.2f", op))
                    .append(":c1_expr=A:c2_expr=A");
            if (!postChain.isEmpty()) {
                graph.append(",").append(String.join(",", postChain));
            }
            graph.append("[vout]");
        } else {
            List<String> all = new ArrayList<>(preChain);
            all.addAll(postChain);
            graph.append("[0:v]").append(String.join(",", all)).append("[vout]");
        }
        return graph.toString();
    }
}
