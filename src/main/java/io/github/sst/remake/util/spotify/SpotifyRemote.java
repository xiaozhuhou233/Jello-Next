package io.github.sst.remake.util.spotify;

import java.awt.image.BufferedImage;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

public interface SpotifyRemote {
    enum Action { PLAY, PAUSE, NEXT, PREVIOUS }
    enum Status { STARTING, IDLE, CONNECTED, ERROR, UNSUPPORTED }

    record Track(Status status, String title, String artist, String album, boolean playing,
                 long position, long duration, boolean seekable, boolean rejected, BufferedImage cover) {
        public Track(Status status) {
            this(status, "", "", "", false, 0, 0, false, false, null);
        }
        public boolean connected() { return status == Status.CONNECTED; }
    }

    Track poll();
    default long livePositionMs() {
        Track t = poll();
        return t != null ? t.position() : 0L;
    }
    default String sourceId() { return "spotify"; }
    default long neteaseSongId() { return 0L; }
    default double[] spectrum() { return null; }
    default void stopSpectrum() {}
    void send(Action action);
    void seek(long milliseconds);

    Pattern ITEM = Pattern.compile("(track|artist|album|playlist|episode|show)[/:]([0-9A-Za-z]{22})");
    Pattern SHARE = Pattern.compile("https://open\\.spotify\\.com/(?:intl-[a-zA-Z-]+/)?(?:embed/)?([^?#]+?)/?(?:[?#].*)?");

    /** Rebuild links from known Spotify item types. Never launch a URI supplied by the text field. */
    static URI destination(String input, boolean desktop) {
        String text = input.strip();
        if (text.isEmpty()) return URI.create(desktop ? "spotify:" + "home" : "https://open.spotify.com/");
        if (text.length() > 500) throw new IllegalArgumentException("Input too long");
        var share = SHARE.matcher(text);
        String item = share.matches() ? share.group(1) : text.startsWith("spotify:") ? text.substring(8) : "";
        var match = ITEM.matcher(item);
        String type, value;
        if (match.matches()) {
            type = match.group(1);
            value = match.group(2);
        } else {
            if (text.contains("://") || text.startsWith("spotify:"))
                throw new IllegalArgumentException("Invalid Spotify link");
            type = "search";
            value = URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
        }
        return URI.create(desktop ? "spotify:" + type + ":" + value : "https://open.spotify.com/" + type + "/" + value);
    }
}
