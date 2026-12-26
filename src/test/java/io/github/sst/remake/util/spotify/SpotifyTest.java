package io.github.sst.remake.util.spotify;

import static io.github.sst.remake.util.spotify.SpotifyRemote.*;

public final class SpotifyTest {
    public static void main(String[] args) throws Exception {
        String id = "01234567890123456789aB";
        for (String type : new String[]{"track", "playlist", "album", "artist", "episode", "show"}) {
            String web = "https://open.spotify.com/" + type + "/" + id;
            String local = "spotify:" + type + ":" + id;
            assert destination(web + "?si=abc", true).toString().equals(local);
            assert destination(local, false).toString().equals(web);
            assert destination(web.replace(".com/", ".com/intl-de/") + "/", false).toString().equals(web);
        }
        assert destination("歌 & pop", true).toString().equals("spotify:search:%E6%AD%8C%20%26%20pop");
        assert destination("", false).getHost().equals("open.spotify.com");
        for (String invalid : new String[]{"https://example.com/track/" + id, "spotify:track:abc", "https://open.spotify.com.evil/artist/" + id}) {
            try { destination(invalid, true); throw new AssertionError(); }
            catch (IllegalArgumentException expected) { }
        }
        Track base = new Track(Status.STARTING);
        var sample = SpotifyDesktop.read("""
            {"status":"connected","title":"中文","artist":"Artist","playing":true,"duration":120000,
            "position":140000,"seekable":true,"cover":"invalid!"}
            """,base);
        assert sample.connected() && sample.playing() && sample.seekable() && sample.title().equals("中文");
        assert sample.position() == 120000 && sample.cover() == null;
        assert SpotifyDesktop.read("{\"status\":\"idle\"}",sample).status() == Status.IDLE;
        assert SpotifyDesktop.read("{\"status\":\"error\"}",sample).status() == Status.ERROR;
        System.out.println("Spotify link, metadata and transport state tests passed.");
        if (args.length == 0) return;
        try (var remote = new SpotifyDesktop()) {
            long end = System.nanoTime() + 15_000_000_000L;
            Track result;
            do {
                result = remote.poll();
                Thread.sleep(100);
            } while (result.status() == Status.STARTING && System.nanoTime() < end);
            System.out.println("Windows read only: " + result.status() + ", title present=" + !result.title().isBlank()
                    + ", duration present=" + (result.duration() > 0) + ", artwork present=" + (result.cover() != null));
            assert result.connected() || result.status() == Status.IDLE;
            Thread.sleep(1050);
            Track refreshed = remote.poll();
            assert refreshed.status() != Status.ERROR;
        }
    }
}
