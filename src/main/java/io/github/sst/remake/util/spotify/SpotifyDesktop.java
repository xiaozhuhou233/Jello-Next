package io.github.sst.remake.util.spotify;

import com.google.gson.Gson;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.*;

/** The panel and the active HUD share one metadata worker. Commands never contain text from the search box. */
public final class SpotifyDesktop implements SpotifyRemote, AutoCloseable {
    public static final SpotifyDesktop INSTANCE = new SpotifyDesktop();
    public static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");
    private final SpotifySpectrum spectrum = new SpotifySpectrum();

    @Override public double[] spectrum() { return WINDOWS && !closed ? spectrum.sample() : null; }
    @Override public void stopSpectrum() { spectrum.close(); }

    private final BlockingQueue<String> commands = new ArrayBlockingQueue<>(8);
    private volatile Track track = new Track(Status.STARTING);
    private volatile long lastPoll;
    private volatile Process process;
    private Thread worker;
    private long retryAfter;
    private volatile boolean closed;

    @Override
    public synchronized Track poll() {
        if (!WINDOWS) return new Track(Status.UNSUPPORTED);
        lastPoll = System.nanoTime();
        if (!closed && (worker == null || !worker.isAlive()) && lastPoll >= retryAfter) {
            track = new Track(Status.STARTING);
            worker = Thread.ofPlatform().name("Jello Spotify").daemon().start(this::run);
        }
        return track;
    }

    @Override
    public void send(Action action) {
        if (track.connected()) commands.offer(action.name().toLowerCase(Locale.ROOT));
    }

    @Override
    public void seek(long milliseconds) {
        Track now = track;
        if (now.connected() && now.seekable() && now.duration() > 0)
            commands.offer("seek:" + Math.clamp(milliseconds, 0, now.duration()));
    }

    private void run() {
        try (var script = SpotifyDesktop.class.getResourceAsStream("/jello/spotify.ps1")) {
            if (script == null) throw new IOException("Missing Spotify bridge");
            var shell = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            Process child = new ProcessBuilder(shell.toString(), "-NoProfile", "-NonInteractive", "-Command",
                    new String(script.readAllBytes(), StandardCharsets.UTF_8))
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            process = child;
            try (var reader = child.inputReader(StandardCharsets.UTF_8);
                 var writer = child.outputWriter(StandardCharsets.UTF_8)) {
                String command = "status";
                while (!closed && System.nanoTime() - lastPoll < TimeUnit.SECONDS.toNanos(3)) {
                    writer.write(command);
                    writer.newLine();
                    writer.flush();
                    // Contain a stuck system media provider without blocking Minecraft's render thread.
                    var timeout = CompletableFuture.runAsync(child::destroyForcibly,
                            CompletableFuture.delayedExecutor(12, TimeUnit.SECONDS));
                    String line;
                    try { line = reader.readLine(); } finally { timeout.cancel(false); }
                    if (line == null) throw new EOFException();
                    track = read(line, track);
                    command = commands.poll(track.connected() ? 850 : 1800, TimeUnit.MILLISECONDS);
                    if (command == null) command = "status";
                }
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            track = new Track(Status.ERROR);
            retryAfter = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        } finally {
            if (process != null) process.destroyForcibly();
            process = null;
            commands.clear();
            if (track.status() != Status.ERROR) track = new Track(Status.IDLE);
        }
    }

    private record Reply(String status, String title, String artist, String album, boolean playing,
                         long position, long duration, boolean seekable, boolean rejected, String cover) {}
    private static final Gson JSON = new Gson();

    static Track read(String line, Track previous) {
        Reply data = JSON.fromJson(line, Reply.class);
        if ("idle".equals(data.status)) return new Track(Status.IDLE);
        if (!"connected".equals(data.status)) return new Track(Status.ERROR);
        BufferedImage image = previous.cover();
        if (data.cover != null) {
            image = null;
            if (!data.cover.isBlank() && data.cover.length() < 2800000) {
                try (var input = new ByteArrayInputStream(Base64.getDecoder().decode(data.cover))) {
                    image = ImageIO.read(input);
                } catch (IOException | IllegalArgumentException ignored) {
                    // A thumbnail is optional. Keep the transport controls available.
                }
            }
        }
        long duration = Math.max(0, data.duration);
        return new Track(Status.CONNECTED, clean(data.title), clean(data.artist), clean(data.album), data.playing,
                Math.clamp(data.position, 0, duration), duration, data.seekable, data.rejected, image);
    }

    private static String clean(String text) {
        if (text == null) return "";
        return text.substring(0, Math.min(text.length(), 300)).replace('\r', ' ').replace('\n', ' ');
    }

    @Override
    public synchronized void close() {
        stopSpectrum();
        closed = true;
        if (worker != null) worker.interrupt();
        Process child = process;
        if (child != null) child.destroyForcibly();
    }
}
