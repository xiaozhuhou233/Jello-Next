package io.github.sst.remake.util.netease;

import com.google.gson.Gson;
import io.github.sst.remake.util.spotify.SpotifyRemote;
import io.github.sst.remake.util.spotify.SpotifySpectrum;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Windows NetEase Cloud Music (网易云音乐) desktop playback hook implementing {@link SpotifyRemote}:
 * - Connects to local cloudmusic.exe via WinRT SMTC (with automatic fallback to window title + local webdata history).
 * - Extrapolates sub-frame live playback position via {@link #livePositionMs()} so NetEase word-by-word (YRC)
 *   lyrics animate smoothly at full display refresh rate (60..240+ FPS) with zero 500ms stepping!
 * - Feeds album artwork directly into NG Monet, Dynamic Island persistent cover, and ClickGUI Music Studio.
 */
public final class NeteaseDesktop implements SpotifyRemote, AutoCloseable {
    public static final NeteaseDesktop INSTANCE = new NeteaseDesktop();
    public static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");

    private final SpotifySpectrum spectrum = new SpotifySpectrum();
    private final BlockingQueue<String> commands = new ArrayBlockingQueue<>(8);
    private final HttpClient coverHttp = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private volatile Track track = new Track(Status.STARTING);
    private volatile long snapshotNanoTime = System.nanoTime();
    private volatile long currentSongId = 0L;
    private volatile String lastCoverUrl = "";
    private volatile long lastPoll;
    private volatile Process process;
    private Thread worker;
    private long retryAfter;
    private volatile boolean closed;

    private NeteaseDesktop() {}

    @Override
    public String sourceId() {
        return "netease";
    }

    @Override
    public long neteaseSongId() {
        return currentSongId;
    }

    @Override
    public double[] spectrum() {
        return WINDOWS && !closed ? spectrum.sample() : null;
    }

    @Override
    public void stopSpectrum() {
        spectrum.close();
    }

    @Override
    public synchronized Track poll() {
        if (!WINDOWS) return new Track(Status.UNSUPPORTED);
        lastPoll = System.nanoTime();
        if (!closed && (worker == null || !worker.isAlive()) && lastPoll >= retryAfter) {
            track = new Track(Status.STARTING);
            worker = Thread.ofPlatform().name("Jello NetEase").daemon().start(this::run);
        }
        return track;
    }

    /**
     * Sub-frame smooth live playback position in milliseconds for fluid word-by-word YRC lyric animation.
     */
    @Override
    public long livePositionMs() {
        Track now = poll();
        if (now == null || !now.connected()) return 0L;
        long pos = now.position();
        if (now.playing()) {
            long elapsedMs = Math.max(0L, (System.nanoTime() - snapshotNanoTime) / 1_000_000L);
            // Cap extrapolation so a stalled bridge never drifts wildly past the track
            pos += Math.min(elapsedMs, 2500L);
        }
        long dur = now.duration();
        return dur > 0 ? Math.clamp(pos, 0L, dur) : Math.max(0L, pos);
    }

    @Override
    public void send(Action action) {
        if (track.connected()) commands.offer(action.name().toLowerCase(Locale.ROOT));
    }

    @Override
    public void seek(long milliseconds) {
        Track now = track;
        if (now.connected() && now.seekable() && now.duration() > 0) {
            commands.offer("seek:" + Math.clamp(milliseconds, 0L, now.duration()));
        }
    }

    public static URI destination(String query) {
        String text = query == null ? "" : query.strip();
        if (text.isEmpty()) {
            return URI.create(WINDOWS ? "orpheus://" : "https://music.163.com/");
        }
        String enc = URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
        return URI.create("https://music.163.com/#/search/m/?s=" + enc);
    }

    private void run() {
        Path tempScript = null;
        try (var script = NeteaseDesktop.class.getResourceAsStream("/jello/netease.ps1")) {
            if (script == null) throw new IOException("Missing NetEase Cloud Music bridge");
            byte[] scriptBytes = script.readAllBytes();
            tempScript = java.nio.file.Files.createTempFile("jello-netease-", ".ps1");
            // Write UTF-8 with BOM so Windows PowerShell 5.1 parses all Unicode cleanly regardless of system codepage
            byte[] withBom = new byte[scriptBytes.length + 3];
            withBom[0] = (byte) 0xEF;
            withBom[1] = (byte) 0xBB;
            withBom[2] = (byte) 0xBF;
            System.arraycopy(scriptBytes, 0, withBom, 3, scriptBytes.length);
            java.nio.file.Files.write(tempScript, withBom);
            tempScript.toFile().deleteOnExit();

            var shell = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            Process child = new ProcessBuilder(
                    shell.toString(), "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                    "-File", tempScript.toAbsolutePath().toString())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            process = child;
            try (var reader = child.inputReader(StandardCharsets.UTF_8);
                 var writer = child.outputWriter(StandardCharsets.UTF_8)) {
                String command = "status";
                while (!closed && System.nanoTime() - lastPoll < TimeUnit.SECONDS.toNanos(4)) {
                    writer.write(command);
                    writer.newLine();
                    writer.flush();
                    var timeout = CompletableFuture.runAsync(child::destroyForcibly,
                            CompletableFuture.delayedExecutor(12, TimeUnit.SECONDS));
                    String line;
                    try {
                        line = reader.readLine();
                    } finally {
                        timeout.cancel(false);
                    }
                    if (line == null) throw new EOFException();
                    Track updated = read(line, track);
                    snapshotNanoTime = System.nanoTime();
                    track = updated;
                    // Poll briskly (450ms) when playing so seek/skip/YRC sync stays razor sharp
                    long waitMs = updated.connected() ? (updated.playing() ? 450L : 900L) : 1600L;
                    command = commands.poll(waitMs, TimeUnit.MILLISECONDS);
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
            if (tempScript != null) {
                try { java.nio.file.Files.deleteIfExists(tempScript); } catch (IOException ignored) {}
            }
            commands.clear();
            currentSongId = 0L;
            if (track.status() != Status.ERROR) track = new Track(Status.IDLE);
        }
    }

    private record Reply(String status, String title, String artist, String album, boolean playing,
                         long position, long duration, long songId, String coverUrl,
                         boolean seekable, boolean rejected, String cover) {}

    private static final Gson JSON = new Gson();

    private Track read(String line, Track previous) {
        Reply data = JSON.fromJson(line, Reply.class);
        if (data == null || "idle".equals(data.status)) {
            currentSongId = 0L;
            lastCoverUrl = "";
            return new Track(Status.IDLE);
        }
        if (!"connected".equals(data.status)) return new Track(Status.ERROR);

        currentSongId = Math.max(0L, data.songId);
        BufferedImage image = previous.cover();
        String nextTitle = clean(data.title);
        String nextArtist = clean(data.artist);
        boolean trackChanged = !nextTitle.equals(previous.title()) || !nextArtist.equals(previous.artist());

        if (data.cover != null) {
            image = null;
            if (!data.cover.isBlank() && data.cover.length() < 2_800_000) {
                try (var input = new ByteArrayInputStream(Base64.getDecoder().decode(data.cover))) {
                    image = ImageIO.read(input);
                } catch (IOException | IllegalArgumentException ignored) {
                }
            }
        } else if (trackChanged) {
            image = null;
        }

        // Fallback cover download from NetEase album picUrl if SMTC thumbnail was empty
        if (image == null && data.coverUrl != null && !data.coverUrl.isBlank()
                && (trackChanged || !data.coverUrl.equals(lastCoverUrl))) {
            lastCoverUrl = data.coverUrl;
            image = downloadCoverUrl(data.coverUrl);
        }

        long duration = Math.max(0L, data.duration);
        return new Track(Status.CONNECTED, nextTitle, nextArtist, clean(data.album), data.playing,
                Math.clamp(data.position, 0L, duration), duration, data.seekable, data.rejected, image);
    }

    private BufferedImage downloadCoverUrl(String url) {
        try {
            String safeUrl = url.startsWith("http://") ? ("https://" + url.substring(7)) : url;
            if (!safeUrl.contains("param=")) {
                safeUrl += (safeUrl.contains("?") ? "&" : "?") + "param=240y240";
            }
            HttpRequest req = HttpRequest.newBuilder(URI.create(safeUrl))
                    .header("User-Agent", "Mozilla/5.0")
                    .header("Referer", "https://music.163.com/")
                    .timeout(Duration.ofSeconds(4))
                    .GET().build();
            HttpResponse<byte[]> resp = coverHttp.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() == 200 && resp.body() != null && resp.body().length > 64) {
                return ImageIO.read(new ByteArrayInputStream(resp.body()));
            }
        } catch (Exception ignored) {
        }
        return null;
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
