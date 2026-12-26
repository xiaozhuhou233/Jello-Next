package io.github.sst.remake.gui.screen.aetheris;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import io.github.sst.remake.util.client.yt.SongData;
import io.github.sst.remake.util.spotify.SpotifyRemote;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asynchronous synced LRC / plain lyrics provider for Jello Next.
 * - Fetches synced lyrics cleanly via lrclib.net (no API key required) on a daemon thread.
 * - Supports both Jello YouTube playback and Spotify desktop (if Spotify track has no lyrics, hides silently).
 * - Exposes current active lyric line for the pinned bold Chat header bar and Music UI.
 */
public final class LyricsManager {
    public static final LyricsManager INSTANCE = new LyricsManager();

    public static final class LyricWord {
        public final long startMs;
        public final long durationMs;
        public final String text;

        public LyricWord(long startMs, long durationMs, String text) {
            this.startMs = startMs;
            this.durationMs = Math.max(40L, durationMs);
            this.text = text == null ? "" : text;
        }

        public long endMs() {
            return startMs + durationMs;
        }
    }

    public static final class LyricLine {
        public final long timeMs;
        public final long endMs;
        public final String text;
        public final List<LyricWord> words;

        public LyricLine(long timeMs, String text) {
            this(timeMs, timeMs + 4000L, text, List.of());
        }

        public LyricLine(long timeMs, long endMs, String text, List<LyricWord> words) {
            this.timeMs = timeMs;
            this.endMs = Math.max(timeMs + 200L, endMs);
            this.text = text == null ? "" : text;
            this.words = words == null ? List.of() : words;
        }

        public boolean hasWordTimings() {
            return words != null && !words.isEmpty();
        }
    }

    private static final class LyricSheet {
        final boolean synced;
        final List<LyricLine> lines;

        LyricSheet(boolean synced, List<LyricLine> lines) {
            this.synced = synced;
            this.lines = lines;
        }

        boolean isEmpty() {
            return lines == null || lines.isEmpty();
        }
    }

    private static final LyricSheet EMPTY_SHEET = new LyricSheet(false, List.of());
    private static final Pattern LRC_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:\\.(\\d{1,3}))?]");
    private static final Pattern YRC_LINE = Pattern.compile("^\\[(\\d+),(\\d+)](.+)$");
    private static final Pattern YRC_WORD = Pattern.compile("\\((\\d+),(\\d+),\\d+\\)([^(]*)");
    private static final Pattern TITLE_NOISE = Pattern.compile(
            "(?i)(\\[[^\\]]*]|\\([^)]*(?:official|video|audio|lyric|mv|hq|hd|remaster|feat\\.|ft\\.|live|ver\\.)[^)]*\\)|【[^】]*】)");

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final Map<String, LyricSheet> cache = new ConcurrentHashMap<>();
    private final Map<String, Boolean> inFlight = new ConcurrentHashMap<>();

    private volatile String activeTrackKey = "";
    private volatile String currentLine = "";
    private volatile String nextLine = "";
    private volatile LyricLine currentLineData = null;
    private volatile long currentPositionMs = 0L;
    private volatile long lastLineChangeNs = 0L;

    // Optional smoke-test preview override so live verification never depends on external internet access
    private volatile String smokePreviewLine = null;
    private volatile String smokePreviewNext = null;
    private volatile LyricLine smokePreviewWordLine = null;
    private volatile long smokeWordStartPosMs = 0L;
    private volatile long smokeWordStartedNs = 0L;

    private LyricsManager() {}

    public void setSmokePreviewLyrics(String current, String next) {
        this.smokePreviewWordLine = null;
        this.smokePreviewLine = (current == null || current.isBlank()) ? null : current.trim();
        this.smokePreviewNext = (next == null || next.isBlank()) ? null : next.trim();
        this.currentLineData = null;
        this.lastLineChangeNs = System.nanoTime();
    }

    public void setSmokePreviewWordLyrics(LyricLine wordLine, long startPosMs) {
        this.smokePreviewWordLine = wordLine;
        this.smokeWordStartPosMs = startPosMs;
        this.smokeWordStartedNs = System.nanoTime();
        this.smokePreviewLine = (wordLine != null && !wordLine.text.isBlank()) ? wordLine.text : null;
        this.smokePreviewNext = null;
        this.currentLineData = wordLine;
        this.currentPositionMs = startPosMs;
        this.lastLineChangeNs = System.nanoTime();
    }

    public void clearSmokePreviewLyrics() {
        this.smokePreviewLine = null;
        this.smokePreviewNext = null;
        this.smokePreviewWordLine = null;
        this.currentLineData = null;
    }

    /** Called every frame from AetherisHudRenderer / Chat to keep lyric timing in sync with playback. */
    public void tick() {
        if (smokePreviewWordLine != null) {
            LyricLine wl = smokePreviewWordLine;
            currentLine = wl.text;
            currentLineData = wl;
            long elapsedMs = Math.max(0L, (System.nanoTime() - smokeWordStartedNs) / 1_000_000L);
            currentPositionMs = smokeWordStartPosMs + elapsedMs;
            nextLine = "";
            return;
        }
        if (smokePreviewLine != null) {
            currentLine = smokePreviewLine;
            currentLineData = null;
            nextLine = smokePreviewNext == null ? "" : smokePreviewNext;
            return;
        }
        if (Client.INSTANCE == null || Client.INSTANCE.musicProcessor == null || Client.INSTANCE.musicStorage == null) {
            clearActive();
            return;
        }

        String trackKey = "";
        String rawTitle = "";
        String rawArtist = "";
        long positionMs = 0L;
        long durationMs = 0L;
        long neteaseSongId = 0L;
        boolean preferNetease = false;
        boolean playing = false;

        SpotifyRemote remote = Client.INSTANCE.musicProcessor.spotifySource();
        if (remote != null) {
            SpotifyRemote.Track tr = remote.poll();
            if (tr != null && tr.connected() && tr.playing() && tr.title() != null && !tr.title().isBlank()) {
                playing = true;
                rawTitle = tr.title();
                rawArtist = tr.artist() == null ? "" : tr.artist();
                positionMs = Math.max(0L, remote.livePositionMs());
                durationMs = Math.max(0L, tr.duration());
                String src = remote.sourceId();
                preferNetease = "netease".equals(src);
                neteaseSongId = remote.neteaseSongId();
                trackKey = src + ":" + (neteaseSongId > 0L ? (neteaseSongId + "|") : "") + rawArtist.trim() + "|" + rawTitle.trim();
            }
        } else if (Client.INSTANCE.musicStorage.playing && Client.INSTANCE.musicStorage.currentPlayingSongData != null) {
            SongData song = Client.INSTANCE.musicStorage.currentPlayingSongData;
            if (song.title != null && !song.title.isBlank()) {
                playing = true;
                rawTitle = song.title;
                rawArtist = "";
                positionMs = Math.max(0L, Client.INSTANCE.musicStorage.totalDuration * 1000L);
                durationMs = Math.max(0L, Client.INSTANCE.musicStorage.duration * 1000L);
                trackKey = "yt:" + (song.id != null ? song.id : song.title);
            }
        }

        if (!playing || trackKey.isEmpty()) {
            clearActive();
            return;
        }

        currentPositionMs = positionMs;
        if (!trackKey.equals(activeTrackKey)) {
            activeTrackKey = trackKey;
            currentLine = "";
            currentLineData = null;
            nextLine = "";
        }

        LyricSheet sheet = cache.get(trackKey);
        if (sheet == null) {
            requestFetchAsync(trackKey, rawTitle, rawArtist, durationMs, preferNetease, neteaseSongId);
            return;
        }
        if (sheet.isEmpty()) {
            currentLine = "";
            currentLineData = null;
            nextLine = "";
            return;
        }

        LyricLine resolvedLine = null;
        String resolved = "";
        String resolvedNext = "";
        if (sheet.synced) {
            int idx = -1;
            long leadMs = 80L; // Tighter lead for authentic word-by-word YRC sync
            for (int i = 0; i < sheet.lines.size(); i++) {
                if (sheet.lines.get(i).timeMs <= positionMs + leadMs) {
                    idx = i;
                } else {
                    break;
                }
            }
            if (idx >= 0) {
                resolvedLine = sheet.lines.get(idx);
                resolved = resolvedLine.text;
                if (idx + 1 < sheet.lines.size()) {
                    resolvedNext = sheet.lines.get(idx + 1).text;
                }
            } else if (!sheet.lines.isEmpty()) {
                resolvedLine = sheet.lines.get(0);
                resolved = resolvedLine.text;
            }
        } else if (durationMs > 0 && !sheet.lines.isEmpty()) {
            float frac = Math.min(0.999F, Math.max(0.0F, (float) positionMs / (float) durationMs));
            int idx = Math.min(sheet.lines.size() - 1, (int) (frac * sheet.lines.size()));
            resolvedLine = sheet.lines.get(idx);
            resolved = resolvedLine.text;
            if (idx + 1 < sheet.lines.size()) {
                resolvedNext = sheet.lines.get(idx + 1).text;
            }
        }

        currentLineData = resolvedLine;
        if (!resolved.equals(currentLine)) {
            currentLine = resolved;
            nextLine = resolvedNext;
            lastLineChangeNs = System.nanoTime();
        } else {
            nextLine = resolvedNext;
        }
    }

    public boolean hasActiveLyrics() {
        String line = currentLine;
        return line != null && !line.isBlank();
    }

    public String currentLyricLine() {
        return currentLine == null ? "" : currentLine;
    }

    public LyricLine currentLyricLineData() {
        return currentLineData;
    }

    public long currentPlaybackPositionMs() {
        return currentPositionMs;
    }

    public String nextLyricLine() {
        return nextLine == null ? "" : nextLine;
    }

    public float lineFreshness01() {
        long elapsed = System.nanoTime() - lastLineChangeNs;
        if (elapsed <= 0L) return 0.0F;
        return Math.min(1.0F, elapsed / 260_000_000.0F);
    }

    private void clearActive() {
        activeTrackKey = "";
        currentLine = "";
        currentLineData = null;
        nextLine = "";
        currentPositionMs = 0L;
    }

    private void requestFetchAsync(String key, String rawTitle, String rawArtist, long durationMs,
                                   boolean preferNetease, long neteaseSongId) {
        if (inFlight.putIfAbsent(key, Boolean.TRUE) != null) return;
        Thread t = new Thread(() -> {
            try {
                LyricSheet fetched = null;
                if (preferNetease) {
                    fetched = fetchFromNetease(neteaseSongId, rawTitle, rawArtist);
                }
                if (fetched == null || fetched.isEmpty()) {
                    fetched = fetchFromLrcLib(rawTitle, rawArtist, durationMs);
                }
                cache.put(key, fetched != null ? fetched : EMPTY_SHEET);
            } catch (Exception ignored) {
                cache.put(key, EMPTY_SHEET);
            } finally {
                inFlight.remove(key);
            }
        }, "Jello-Lyrics-Fetch");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Fetches authentic NetEase Cloud Music word-by-word (YRC) lyrics when available,
     * falling back cleanly to synced NetEase LRC.
     */
    private LyricSheet fetchFromNetease(long knownSongId, String rawTitle, String rawArtist) {
        long songId = knownSongId;
        if (songId <= 0L) {
            songId = searchNeteaseSongId(rawTitle, rawArtist);
        }
        if (songId <= 0L) return null;
        try {
            String url = "https://music.163.com/api/song/lyric?id=" + songId + "&lv=1&kv=1&tv=-1&yv=1";
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                    .header("Referer", "https://music.163.com/")
                    .timeout(Duration.ofSeconds(4))
                    .GET().build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) return null;
            JsonElement el = JsonParser.parseString(resp.body());
            if (!el.isJsonObject()) return null;
            JsonObject root = el.getAsJsonObject();

            // 1) Prefer authentic word-by-word YRC lyrics
            if (root.has("yrc") && root.get("yrc").isJsonObject()) {
                JsonObject yrcObj = root.getAsJsonObject("yrc");
                if (yrcObj.has("lyric") && !yrcObj.get("lyric").isJsonNull()) {
                    String yrc = yrcObj.get("lyric").getAsString();
                    if (yrc != null && !yrc.isBlank()) {
                        List<LyricLine> yrcLines = parseYrc(yrc);
                        if (!yrcLines.isEmpty()) return new LyricSheet(true, yrcLines);
                    }
                }
            }
            // 2) Fallback to standard synced NetEase LRC
            if (root.has("lrc") && root.get("lrc").isJsonObject()) {
                JsonObject lrcObj = root.getAsJsonObject("lrc");
                if (lrcObj.has("lyric") && !lrcObj.get("lyric").isJsonNull()) {
                    String lrc = lrcObj.get("lyric").getAsString();
                    if (lrc != null && !lrc.isBlank()) {
                        List<LyricLine> lrcLines = parseLrc(lrc);
                        if (!lrcLines.isEmpty()) return new LyricSheet(true, lrcLines);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private long searchNeteaseSongId(String rawTitle, String rawArtist) {
        String cleaned = TITLE_NOISE.matcher(rawTitle == null ? "" : rawTitle).replaceAll(" ").replaceAll("\\s+", " ").trim();
        String artist = rawArtist == null ? "" : rawArtist.trim();
        String q = (artist.isEmpty() ? cleaned : (cleaned + " " + artist)).trim();
        if (q.isEmpty()) return 0L;
        try {
            String url = "https://music.163.com/api/search/get/web?s=" + enc(q) + "&type=1&limit=5";
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                    .header("Referer", "https://music.163.com/")
                    .timeout(Duration.ofSeconds(4))
                    .GET().build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) return 0L;
            JsonElement el = JsonParser.parseString(resp.body());
            if (!el.isJsonObject()) return 0L;
            JsonObject root = el.getAsJsonObject();
            if (!root.has("result") || !root.get("result").isJsonObject()) return 0L;
            JsonObject result = root.getAsJsonObject("result");
            if (!result.has("songs") || !result.get("songs").isJsonArray()) return 0L;
            JsonArray songs = result.getAsJsonArray("songs");
            String normTitle = cleaned.toLowerCase(java.util.Locale.ROOT);
            long fallbackId = 0L;
            for (JsonElement item : songs) {
                if (!item.isJsonObject()) continue;
                JsonObject s = item.getAsJsonObject();
                long id = s.has("id") ? s.get("id").getAsLong() : 0L;
                if (id <= 0L) continue;
                if (fallbackId == 0L) fallbackId = id;
                String name = s.has("name") && !s.get("name").isJsonNull() ? s.get("name").getAsString().trim() : "";
                if (name.toLowerCase(java.util.Locale.ROOT).equals(normTitle)) {
                    return id;
                }
            }
            return fallbackId;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    /**
     * Parses NetEase Cloud Music word-by-word YRC format:
     * {@code [lineStartMs,lineDurMs](wordStartMs,wordDurMs,0)word...}
     */
    public static List<LyricLine> parseYrc(String yrc) {
        List<LyricLine> result = new ArrayList<>();
        if (yrc == null || yrc.isBlank()) return result;
        for (String rawLine : yrc.split("\\r?\\n")) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("{")) continue;
            Matcher lm = YRC_LINE.matcher(trimmed);
            if (!lm.matches()) continue;
            long lineStart = Long.parseLong(lm.group(1));
            long lineDur = Long.parseLong(lm.group(2));
            String body = lm.group(3);
            Matcher wm = YRC_WORD.matcher(body);
            List<LyricWord> words = new ArrayList<>();
            StringBuilder fullText = new StringBuilder();
            while (wm.find()) {
                long ws = Long.parseLong(wm.group(1));
                long wd = Long.parseLong(wm.group(2));
                String wt = wm.group(3);
                if (wt == null || wt.isEmpty()) continue;
                words.add(new LyricWord(ws, wd, wt));
                fullText.append(wt);
            }
            String lineText = fullText.toString().trim();
            if (!lineText.isEmpty() && !words.isEmpty()) {
                result.add(new LyricLine(lineStart, lineStart + Math.max(200L, lineDur), lineText, words));
            }
        }
        result.sort(Comparator.comparingLong(l -> l.timeMs));
        return result;
    }

    private LyricSheet fetchFromLrcLib(String rawTitle, String rawArtist, long durationMs) {
        String cleaned = TITLE_NOISE.matcher(rawTitle).replaceAll(" ").replaceAll("\\s+", " ").trim();
        String artist = rawArtist == null ? "" : rawArtist.trim();
        String track = cleaned;

        if (artist.isEmpty()) {
            String[] split = cleaned.split("\\s+[-–—|]\\s+", 2);
            if (split.length == 2 && !split[0].isBlank() && !split[1].isBlank()) {
                artist = split[0].trim();
                track = split[1].trim();
            }
        }

        // 1) Exact match endpoint when both artist & track are known
        if (!artist.isEmpty() && !track.isEmpty()) {
            StringBuilder url = new StringBuilder("https://lrclib.net/api/get?track_name=")
                    .append(enc(track))
                    .append("&artist_name=").append(enc(artist));
            if (durationMs >= 10_000L) {
                url.append("&duration=").append(Math.round(durationMs / 1000.0));
            }
            LyricSheet exact = queryJsonObject(url.toString());
            if (exact != null && !exact.isEmpty()) return exact;
        }

        // 2) Fuzzy search endpoint fallback
        String q = (artist.isEmpty() ? track : (artist + " " + track)).trim();
        if (q.isEmpty()) return EMPTY_SHEET;
        return querySearchArray("https://lrclib.net/api/search?q=" + enc(q));
    }

    private LyricSheet queryJsonObject(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .header("User-Agent", "JelloClient/1.21.11")
                    .timeout(Duration.ofSeconds(4))
                    .GET().build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) return null;
            JsonElement el = JsonParser.parseString(resp.body());
            if (el.isJsonObject()) {
                return parseLrcLibObject(el.getAsJsonObject());
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private LyricSheet querySearchArray(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .header("User-Agent", "JelloClient/1.21.11")
                    .timeout(Duration.ofSeconds(4))
                    .GET().build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) return EMPTY_SHEET;
            JsonElement el = JsonParser.parseString(resp.body());
            if (!el.isJsonArray()) return EMPTY_SHEET;
            JsonArray arr = el.getAsJsonArray();
            LyricSheet plainFallback = null;
            for (JsonElement item : arr) {
                if (!item.isJsonObject()) continue;
                LyricSheet sheet = parseLrcLibObject(item.getAsJsonObject());
                if (sheet != null && !sheet.isEmpty()) {
                    if (sheet.synced) return sheet;
                    if (plainFallback == null) plainFallback = sheet;
                }
            }
            return plainFallback != null ? plainFallback : EMPTY_SHEET;
        } catch (Exception ignored) {
            return EMPTY_SHEET;
        }
    }

    private static LyricSheet parseLrcLibObject(JsonObject obj) {
        if (obj.has("syncedLyrics") && !obj.get("syncedLyrics").isJsonNull()) {
            String synced = obj.get("syncedLyrics").getAsString();
            if (synced != null && !synced.isBlank()) {
                List<LyricLine> parsed = parseLrc(synced);
                if (!parsed.isEmpty()) return new LyricSheet(true, parsed);
            }
        }
        if (obj.has("plainLyrics") && !obj.get("plainLyrics").isJsonNull()) {
            String plain = obj.get("plainLyrics").getAsString();
            if (plain != null && !plain.isBlank()) {
                List<LyricLine> lines = new ArrayList<>();
                for (String raw : plain.split("\\r?\\n")) {
                    String s = raw.trim();
                    if (!s.isEmpty()) lines.add(new LyricLine(0L, s));
                }
                if (!lines.isEmpty()) return new LyricSheet(false, lines);
            }
        }
        return null;
    }

    public static List<LyricLine> parseLrc(String lrc) {
        List<LyricLine> result = new ArrayList<>();
        for (String rawLine : lrc.split("\\r?\\n")) {
            Matcher m = LRC_TAG.matcher(rawLine);
            List<Long> stamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                String fracStr = m.group(3);
                long ms = 0L;
                if (fracStr != null) {
                    if (fracStr.length() == 1) ms = Long.parseLong(fracStr) * 100L;
                    else if (fracStr.length() == 2) ms = Long.parseLong(fracStr) * 10L;
                    else ms = Long.parseLong(fracStr.substring(0, 3));
                }
                stamps.add(min * 60_000L + sec * 1000L + ms);
                lastEnd = m.end();
            }
            if (stamps.isEmpty()) continue;
            String text = rawLine.substring(lastEnd).trim();
            if (text.isEmpty()) continue;
            for (long st : stamps) {
                result.add(new LyricLine(st, text));
            }
        }
        result.sort(Comparator.comparingLong(l -> l.timeMs));
        return result;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
