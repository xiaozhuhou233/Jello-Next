package io.github.sst.remake.util.http;

public class YoutubeVideoIdTest {

    public static void main(String[] args) {
        testStandardVideoUrl();
        testShortenedVideoUrl();
        testInvalidVideoUrl();
        testEmptyVideoUrl();
        System.out.println("All video ID tests passed!");
    }

    public static void testStandardVideoUrl() {
        String url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
        String videoId = YoutubeUtils.extractVideoIdFromUrl(url);
        assert videoId != null : "Video ID should not be null";
        assert "dQw4w9WgXcQ".equals(videoId) : "Expected dQw4w9WgXcQ, got " + videoId;
        System.out.println("testStandardVideoUrl passed: " + videoId);
    }

    public static void testShortenedVideoUrl() {
        String url = "https://youtu.be/dQw4w9WgXcQ";
        String videoId = YoutubeUtils.extractVideoIdFromUrl(url);
        assert videoId != null : "Video ID should not be null";
        assert "dQw4w9WgXcQ".equals(videoId) : "Expected dQw4w9WgXcQ, got " + videoId;
        System.out.println("testShortenedVideoUrl passed: " + videoId);
    }

    public static void testInvalidVideoUrl() {
        String url = "https://example.com/no-video";
        String videoId = YoutubeUtils.extractVideoIdFromUrl(url);
        assert videoId == null : "Video ID should be null for invalid URL";
        System.out.println("testInvalidVideoUrl passed: returned null");
    }

    public static void testEmptyVideoUrl() {
        String url = "";
        String videoId = YoutubeUtils.extractVideoIdFromUrl(url);
        assert videoId == null : "Video ID should be null for empty URL";
        System.out.println("testEmptyVideoUrl passed: returned null");
    }
}
