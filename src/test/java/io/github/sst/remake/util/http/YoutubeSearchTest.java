package io.github.sst.remake.util.http;

public class YoutubeSearchTest {

    public static void main(String[] args) {
        testBasicSearch();
        testSearchWithSpecialChars();
        testEmptySearch();
        System.out.println("All search tests passed!");
    }

    public static void testBasicSearch() {
        String query = "minecraft music";
        String result = YoutubeUtils.extractSearch(query);
        assert result != null : "Result should not be null";
        assert result.contains("minecraft") : "Expected minecraft in result, got " + result;
        System.out.println("testBasicSearch passed: " + result);
    }

    public static void testSearchWithSpecialChars() {
        String query = "test & special chars";
        String result = YoutubeUtils.extractSearch(query);
        assert result != null : "Result should not be null";
        System.out.println("testSearchWithSpecialChars passed: " + result);
    }

    public static void testEmptySearch() {
        String query = "";
        String result = YoutubeUtils.extractSearch(query);
        assert result != null : "Result should not be null";
        System.out.println("testEmptySearch passed: " + result);
    }
}
