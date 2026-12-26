package io.github.sst.remake.util.http;

public class YoutubeUtilsTest {

    public static void main(String[] args) {
        testExtractVideoIdFromUrl();
        testExtractIdFromUrl();
        testIsYouTubeUrl();
        testExtractSearch();
        testExtractYouTubeVideoId();
        System.out.println("All tests passed!");
    }

    public static void testExtractVideoIdFromUrl() {
        String url1 = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
        String result1 = YoutubeUtils.extractVideoIdFromUrl(url1);
        assert "dQw4w9WgXcQ".equals(result1) : "Expected dQw4w9WgXcQ, got " + result1;

        String url2 = "https://youtu.be/dQw4w9WgXcQ";
        String result2 = YoutubeUtils.extractVideoIdFromUrl(url2);
        assert "dQw4w9WgXcQ".equals(result2) : "Expected dQw4w9WgXcQ, got " + result2;

        System.out.println("testExtractVideoIdFromUrl passed");
    }

    public static void testExtractIdFromUrl() {
        String url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
        String result = YoutubeUtils.extractIdFromUrl(url);
        assert "dQw4w9WgXcQ".equals(result) : "Expected dQw4w9WgXcQ, got " + result;

        System.out.println("testExtractIdFromUrl passed");
    }

    public static void testIsYouTubeUrl() {
        assert YoutubeUtils.isYouTubeUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ") == true;
        assert YoutubeUtils.isYouTubeUrl("https://youtu.be/dQw4w9WgXcQ") == true;
        assert YoutubeUtils.isYouTubeUrl("https://example.com") == false;

        System.out.println("testIsYouTubeUrl passed");
    }

    public static void testExtractSearch() {
        String query = "test search";
        String result = YoutubeUtils.extractSearch(query);
        assert result != null : "Result should not be null";
        assert result.contains("test%20search") || result.contains("test+search") : "Expected encoded search, got " + result;

        System.out.println("testExtractSearch passed");
    }

    public static void testExtractYouTubeVideoId() {
        String url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
        String result = YoutubeUtils.extractYouTubeVideoId(url);
        assert "dQw4w9WgXcQ".equals(result) : "Expected dQw4w9WgXcQ, got " + result;

        System.out.println("testExtractYouTubeVideoId passed");
    }
}
