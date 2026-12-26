package io.github.sst.remake.util.spotify;

import io.github.sst.remake.util.math.fft.JavaFFT;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Process-scoped loopback. PCM stays in the reader thread, only complete FFT frames are published. */
public final class SpotifySpectrum implements AutoCloseable {
    static final int SIZE = 2048;
    static final int BANDS = 114;
    private volatile double[] frame;
    private volatile Process process;
    private volatile Thread worker;
    private volatile long lastFrame, lastRequest;
    private long retryAfter;

    public synchronized double[] sample() {
        long now = System.nanoTime();
        lastRequest = now;
        if (worker == null && now >= retryAfter) {
            worker = Thread.ofPlatform().daemon().name("Jello Spotify FFT").unstarted(this::read);
            worker.start();
        }
        return now - lastFrame < 350_000_000L ? frame : null;
    }

    @Override
    public synchronized void close() {
        worker = null;
        frame = null;
        retryAfter = 0;
        if (process != null) process.destroyForcibly();
        process = null;
    }

    private void read() {
        Process child = null;
        Thread current = Thread.currentThread();
        try (var source = getClass().getResourceAsStream("/jello/SpotifyLoopback.cs")) {
            if (source == null) throw new IOException("Missing loopback helper");
            var shell = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            child = new ProcessBuilder(shell.toString(), "-Mta", "-NoProfile", "-NonInteractive", "-Command",
                    "$ErrorActionPreference='Stop'; Add-Type -TypeDefinition ([Console]::In.ReadToEnd()); "
                    + "[Jello.SpotifyLoopback]::Run(-1," + ProcessHandle.current().pid() + ")")
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            synchronized (this) {
                if (worker != current) return;
                process = child;
            }
            try (var out = child.getOutputStream()) { source.transferTo(out); }
            try (var in = child.getInputStream()) {
                Analyzer analyzer = new Analyzer();
                byte[] pcm = new byte[SIZE * 4];
                while (worker == current && in.readNBytes(pcm, 0, pcm.length) == pcm.length) {
                    if (System.nanoTime() - lastRequest > TimeUnit.SECONDS.toNanos(4)) break;
                    double[] next = analyzer.analyze(pcm);
                    synchronized (this) {
                        if (worker != current) return;
                        frame = next;
                        lastFrame = System.nanoTime();
                    }
                }
            }
        } catch (IOException | RuntimeException unavailable) {
            // Metadata and artwork still work without Windows process loopback.
        } finally {
            if (child != null) child.destroyForcibly();
            synchronized (this) {
                if (worker == current) {
                    worker = null;
                    process = null;
                    frame = null;
                    retryAfter = System.nanoTime() - lastRequest > TimeUnit.SECONDS.toNanos(4) ? 0
                            : System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                }
            }
        }
    }

    public static final class Analyzer {
        private final JavaFFT fft = new JavaFFT(SIZE);
        private final float[] window = new float[SIZE], samples = new float[SIZE];
        private double peak = 1;

        public Analyzer() {
            for (int i = 0; i < SIZE; i++)
                window[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (SIZE - 1)));
        }

        public double[] analyze(byte[] stereo) {
            for (int i = 0; i < SIZE; i++) {
                int p = 4 * i;
                int left = (stereo[p] & 255) | (stereo[p + 1] << 8);
                int right = (stereo[p + 2] & 255) | (stereo[p + 3] << 8);
                samples[i] = (left + right) * window[i] / 65536f;
            }
            float[][] spectrum = fft.transform(samples);
            double[] bands = new double[BANDS];
            // First three bands span bins 1..6 (23-141 Hz), driving Jello's bass effects.
            int bin = 1;
            peak = Math.max(0.2, peak * 0.976);
            for (int i = 0; i < BANDS; i++) {
                int end = 1 + 2 * (i + 1) + (int) (590 * Math.pow((i + 1.0) / BANDS, 2.5));
                for (; bin < end; bin++) {
                    double energy = Math.hypot(spectrum[0][bin], spectrum[1][bin]);
                    bands[i] = Math.max(bands[i], energy);
                }
                peak = Math.max(peak, bands[i]);
            }
            // Jello uses sqrt(amplitude) as a pixel scale. Keep quiet passages quiet.
            for (int i = 0; i < BANDS; i++)
                bands[i] = 2.256E7 * Math.pow(Math.max(0, bands[i] - 0.003) / peak, 1.35);
            return bands;
        }
    }
}
