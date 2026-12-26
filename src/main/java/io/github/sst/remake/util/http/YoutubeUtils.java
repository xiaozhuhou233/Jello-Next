package io.github.sst.remake.util.http;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import io.github.sst.remake.util.client.yt.SongData;
import io.github.sst.remake.util.java.StringUtils;
import org.apache.commons.lang3.StringEscapeUtils;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class YoutubeUtils {
    private static final String YOUTUBE_SEARCH_BASE_URL = "https://www.youtube.com/results?search_query=";
    private static final String YOUTUBE_DEFAULT_FALLBACK_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";

    private static final Pattern YOUTUBE_VIDEO_ID_PATTERN = Pattern.compile(
            "(?:youtube\\.com/watch\\?v=|youtu\\.be/)([A-Za-z0-9_-]{11})"
    );

    public static String formatSecondsAsTimestamp(int totalSeconds) {
        if (totalSeconds < 0) {
            totalSeconds = 0;
        }

        int seconds = totalSeconds % 60;
        int minutes = (totalSeconds / 60) % 60;
        int hours = totalSeconds / 3600;

        if (hours > 0) {
            return hours + ":"
                    + (minutes >= 10 ? "" : "0") + minutes + ":"
                    + (seconds >= 10 ? "" : "0") + seconds;
        }

        return minutes + ":"
                + (seconds >= 10 ? "" : "0") + seconds;
    }

    public static URL buildYouTubeWatchUrl(String videoId) {
        try {
            return new URL("https://www.youtube.com/watch?v=" + videoId);
        } catch (IOException e) {
            Client.LOGGER.error("Failed to build youtube url for {}", videoId, e);
            return null;
        }
    }

    public static String extractVideoIdFromUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            return null;
        }

        Matcher matcher = YOUTUBE_VIDEO_ID_PATTERN.matcher(url);
        return matcher.find() ? matcher.group(1) : null;
    }

    public static String extractYouTubeVideoId(String url) {
        return extractVideoIdFromUrl(url);
    }

    public static String extractIdFromUrl(String url) {
        return extractVideoIdFromUrl(url);
    }

    public static boolean isYouTubeUrl(String url) {
        return url != null && (url.contains("youtube.com/") || url.contains("youtu.be/"));
    }

    public static String extractSearch(String search) {
        String query = StringUtils.encode(search);
        // "sp=EgIQAQ%3D%3D" filters to videos and avoids channel/playlist-only results.
        return YOUTUBE_SEARCH_BASE_URL + query + "&sp=EgIQAQ%253D%253D";
    }

    public static SongData[] getFromChannel(String id) {
        return extractYoutubeThumbnails(NetUtils.getStringFromURL("https://www.youtube.com/@" + id + "/videos"));
    }

    public static SongData[] getFromPlaylist(String id) {
        return extractYoutubeThumbnails(NetUtils.getStringFromURL("https://www.youtube.com/playlist?list=" + id));
    }

    public static SongData[] getFromSearch(String search) {
        return extractSearchYoutubeThumbnails(NetUtils.getStringFromURL(extractSearch(search)));
    }

    public static SongData[] extractYoutubeThumbnails(String htmlContent) {
        JsonObject ytData = extractYtInitialData(htmlContent);
        if (ytData == null) {
            return new SongData[0];
        }

        List<SongData> videos = new ArrayList<>();
        collectVideos(ytData, videos);
        return videos.toArray(new SongData[0]);
    }

    public static SongData[] extractSearchYoutubeThumbnails(String htmlContent) {
        return extractYoutubeThumbnails(htmlContent);
    }

    public static boolean containsVideo(List<SongData> videos, String id) {
        return videos.stream().anyMatch(p -> p != null && p.id.equals(id));
    }

    private static JsonObject extractYtInitialData(String htmlContent) {
        if (htmlContent == null || htmlContent.isEmpty()) {
            return null;
        }

        htmlContent = StringUtils.normalizeHtmlContent(htmlContent);

        // Some responses are JSON directly.
        if (htmlContent.startsWith("{")) {
            try {
                return new JsonParser().parse(htmlContent).getAsJsonObject();
            } catch (Exception ignored) {
            }
        }

        String marker = "var ytInitialData = ";
        int start = htmlContent.indexOf(marker);
        if (start == -1) {
            return null;
        }
        start += marker.length();

        int end = htmlContent.indexOf(";</script>", start);
        if (end == -1) {
            return null;
        }

        try {
            return new JsonParser().parse(htmlContent.substring(start, end)).getAsJsonObject();
        } catch (Exception e) {
            Client.LOGGER.error("Failed to parse ytInitialData", e);
            return null;
        }
    }

    private static void collectVideos(JsonElement element, List<SongData> videos) {
        if (element == null || element.isJsonNull()) {
            return;
        }

        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (JsonElement child : array) {
                collectVideos(child, videos);
            }
            return;
        }

        if (!element.isJsonObject()) {
            return;
        }

        JsonObject object = element.getAsJsonObject();

        SongData song = extractSongFromRenderer(object);
        if (song != null && !containsVideo(videos, song.id)) {
            videos.add(song);
            return;
        }

        for (java.util.Map.Entry<String, JsonElement> entry : object.entrySet()) {
            collectVideos(entry.getValue(), videos);
        }
    }

    private static SongData extractSongFromRenderer(JsonObject object) {
        if (object.has("lockupViewModel")) {
            return extractSongFromLockupViewModel(object.getAsJsonObject("lockupViewModel"));
        }

        JsonObject renderer = null;
        if (object.has("videoRenderer")) {
            renderer = object.getAsJsonObject("videoRenderer");
        } else if (object.has("playlistVideoRenderer")) {
            renderer = object.getAsJsonObject("playlistVideoRenderer");
        }

        if (renderer == null || !renderer.has("videoId")) {
            return null;
        }

        JsonElement idElement = renderer.get("videoId");
        if (!idElement.isJsonPrimitive()) {
            return null;
        }

        String id = idElement.getAsString();
        if (id == null || id.isEmpty()) {
            return null;
        }

        String title = extractRendererTitle(renderer);
        if (title == null || title.trim().isEmpty()) {
            return null;
        }

        String fullUrl = "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
        return new SongData(id, title, fullUrl);
    }

    private static SongData extractSongFromLockupViewModel(JsonObject lockup) {
        if (lockup == null || !lockup.has("contentId")) {
            return null;
        }

        JsonElement idElement = lockup.get("contentId");
        if (!idElement.isJsonPrimitive()) {
            return null;
        }

        String id = idElement.getAsString();
        if (id == null || id.isEmpty()) {
            return null;
        }

        String title = extractLockupTitle(lockup);
        if (title == null || title.trim().isEmpty()) {
            return null;
        }

        String fullUrl = "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
        return new SongData(id, title, fullUrl);
    }

    private static String extractLockupTitle(JsonObject lockup) {
        JsonElement metadataElement = lockup.get("metadata");
        if (metadataElement == null || !metadataElement.isJsonObject()) {
            return null;
        }

        JsonObject metadata = metadataElement.getAsJsonObject();
        JsonElement lockupMetadataElement = metadata.get("lockupMetadataViewModel");
        if (lockupMetadataElement == null || !lockupMetadataElement.isJsonObject()) {
            return null;
        }

        JsonObject lockupMetadata = lockupMetadataElement.getAsJsonObject();
        JsonElement titleElement = lockupMetadata.get("title");
        if (titleElement == null || !titleElement.isJsonObject()) {
            return null;
        }

        JsonObject titleObj = titleElement.getAsJsonObject();
        if (titleObj.has("content")) {
            JsonElement contentElement = titleObj.get("content");
            if (contentElement.isJsonPrimitive()) {
                String text = contentElement.getAsString();
                return StringUtils.decode(StringEscapeUtils.unescapeJava(text));
            }
        }

        if (titleObj.has("runs")) {
            JsonElement runsElement = titleObj.get("runs");
            if (runsElement.isJsonArray()) {
                JsonArray runs = runsElement.getAsJsonArray();
                if (runs.size() > 0) {
                    JsonElement firstRunElement = runs.get(0);
                    if (firstRunElement.isJsonObject()) {
                        JsonObject firstRun = firstRunElement.getAsJsonObject();
                        if (firstRun.has("text")) {
                            JsonElement textElement = firstRun.get("text");
                            if (textElement.isJsonPrimitive()) {
                                String text = textElement.getAsString();
                                return StringUtils.decode(StringEscapeUtils.unescapeJava(text));
                            }
                        }
                    }
                }
            }
        }

        if (titleObj.has("simpleText")) {
            JsonElement textElement = titleObj.get("simpleText");
            if (textElement.isJsonPrimitive()) {
                String text = textElement.getAsString();
                return StringUtils.decode(StringEscapeUtils.unescapeJava(text));
            }
        }

        return null;
    }

    private static String extractRendererTitle(JsonObject renderer) {
        JsonElement titleElement = renderer.get("title");
        if (titleElement == null || titleElement.isJsonNull() || !titleElement.isJsonObject()) {
            return null;
        }

        JsonObject titleObj = titleElement.getAsJsonObject();
        if (titleObj.has("runs")) {
            JsonElement runsElement = titleObj.get("runs");
            if (runsElement.isJsonArray()) {
                JsonArray runs = runsElement.getAsJsonArray();
                if (runs.size() > 0) {
                    JsonElement firstRunElement = runs.get(0);
                    if (firstRunElement.isJsonObject()) {
                        JsonObject firstRun = firstRunElement.getAsJsonObject();
                        if (firstRun.has("text")) {
                            JsonElement textElement = firstRun.get("text");
                            if (textElement.isJsonPrimitive()) {
                                String text = textElement.getAsString();
                                return StringUtils.decode(StringEscapeUtils.unescapeJava(text));
                            }
                        }
                    }
                }
            }
        }

        if (titleObj.has("simpleText")) {
            JsonElement textElement = titleObj.get("simpleText");
            if (textElement.isJsonPrimitive()) {
                String text = textElement.getAsString();
                return StringUtils.decode(StringEscapeUtils.unescapeJava(text));
            }
        }

        return null;
    }
}
