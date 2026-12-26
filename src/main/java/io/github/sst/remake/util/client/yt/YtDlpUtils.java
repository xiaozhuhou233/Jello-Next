package io.github.sst.remake.util.client.yt;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jfposton.ytdlp.YtDlp;
import com.jfposton.ytdlp.YtDlpException;
import com.jfposton.ytdlp.YtDlpRequest;
import com.jfposton.ytdlp.YtDlpResponse;
import io.github.sst.remake.Client;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.http.NetUtils;
import io.github.sst.remake.util.java.RandomUtils;
import io.github.sst.remake.util.java.StringUtils;
import io.github.sst.remake.util.system.io.FileUtils;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpHead;
import org.apache.http.impl.client.CloseableHttpClient;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Locale;

public class YtDlpUtils {
    private static final String PRINT_DELIMITER = "|||";

    private static volatile boolean prepared = false;
    private static volatile String prepareError = null;

    public static boolean isPrepared() {
        return prepared;
    }

    public static String getPrepareError() {
        return prepareError;
    }

    public static URL resolveStream(String songUrl) {
        return resolveStreamResult(songUrl).url;
    }

    public static StreamResult resolveStreamResult(String songUrl) {
        if (songUrl == null) {
            Client.LOGGER.error("Failed to play song, url is null");
            return new StreamResult(null, "url is null", null);
        }

        String format = "140/bestaudio[ext=m4a][acodec^=mp4a]/18/bestaudio/best";
        try {
            return tryResolveStream(songUrl, format);
        } catch (YtDlpException | MalformedURLException e) {
            String error = e.getMessage();

            Client.LOGGER.warn("Failed to resolve audio stream for {}: {}", songUrl, error);
            return new StreamResult(null, error, null);
        }
    }

    private static StreamResult tryResolveStream(String songUrl, String format) throws YtDlpException, MalformedURLException {
        YtDlpRequest request = new YtDlpRequest(songUrl, ConfigUtils.MUSIC_FOLDER.getAbsolutePath());
        request.addOption("retries", 10);
        request.addOption("format", format);
        request.addOption("print", "%(url)s" + PRINT_DELIMITER + "%(http_headers)j");

        String jsRuntime = DenoUtils.getRuntimeSpec();
        if (jsRuntime != null) {
            request.addOption("js-runtimes", jsRuntime);
        }


        YtDlpResponse response = YtDlp.execute(request);
        String output = response.getOut();
        if (output == null || output.trim().isEmpty()) {
            throw new YtDlpException("yt-dlp returned no stream URL");
        }

        URL streamUrl = null;
        String userAgent = null;
        for (String line : output.split("\\R")) {
            if (line == null || line.trim().isEmpty()) {
                continue;
            }
            String trimmed = line.trim();
            int separator = trimmed.indexOf(PRINT_DELIMITER);
            if (separator < 0) {
                if (streamUrl == null) {
                    streamUrl = new URL(trimmed);
                }
                continue;
            }

            if (streamUrl == null) {
                streamUrl = new URL(trimmed.substring(0, separator).trim());
            }
            if (userAgent == null) {
                userAgent = parseUserAgent(trimmed.substring(separator + 1));
            }
            break;
        }

        if (streamUrl == null) {
            throw new YtDlpException("yt-dlp returned no stream URL");
        }

        return new StreamResult(streamUrl, null, userAgent);
    }

    private static String parseUserAgent(String headersJson) {
        try {
            JsonObject headers = new JsonParser().parse(headersJson).getAsJsonObject();
            JsonElement userAgent = headers.get("User-Agent");
            if (userAgent != null && !userAgent.isJsonNull()) {
                return userAgent.getAsString();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static void prepareExecutable() {
        prepared = false;
        prepareError = null;

        boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");
        String assetName = isWindows ? "yt-dlp.exe" : "yt-dlp";

        File targetFile = new File(ConfigUtils.MUSIC_FOLDER, assetName);
        File versionFile = new File(ConfigUtils.MUSIC_FOLDER, "yt-dlp.version");

        if (targetFile.getParentFile() != null) {
            targetFile.getParentFile().mkdirs();
        }

        DenoUtils.prepare();

        String latestBaseUrl = null;
        CloseableHttpClient httpClient = null;
        try {
            httpClient = NetUtils.getHttpClient();
            latestBaseUrl = resolveLatestAssetBaseUrl(httpClient, assetName);
        } catch (IOException e) {
            Client.LOGGER.warn("Failed to resolve latest YT-DLP asset URL (will fallback to current file if present)", e);
        } finally {
            RandomUtils.closeQuietly(httpClient);
        }

        boolean needsDownload = !targetFile.exists();

        if (!needsDownload && latestBaseUrl != null) {
            String saved = null;
            if (versionFile.exists()) {
                String content = FileUtils.readFile(versionFile).trim();
                if (!content.isEmpty()) {
                    saved = content;
                }
            }

            if (saved == null || !saved.equals(latestBaseUrl)) {
                Client.LOGGER.info("YT-DLP appears outdated (saved={}, latest={}), downloading...", saved, latestBaseUrl);
                needsDownload = true;
            }
        }

        if (needsDownload) {
            Client.LOGGER.info("Downloading YT-DLP...");
            boolean downloaded = downloadYtDlp(targetFile, assetName);
            if (downloaded && latestBaseUrl != null) {
                FileUtils.writeFile(versionFile, latestBaseUrl);
            } else if (!downloaded && !targetFile.exists()) {
                prepareError = "download_failed";
            }
        }

        if (!isWindows && targetFile.exists()) {
            targetFile.setExecutable(true);
        }

        boolean ready = targetFile.exists() && targetFile.length() > 0;
        if (!isWindows && ready) {
            ready = targetFile.canExecute() || targetFile.setExecutable(true);
        }

        prepared = ready;

        if (prepared) {
            YtDlp.setExecutablePath(targetFile.getAbsolutePath());
        } else {
            if (prepareError == null) {
                prepareError = "missing_executable";
            }
            Client.LOGGER.warn("YT-DLP executable not available; music playback will not work.");
        }
    }

    public static boolean isCookieError(String error) {
        if (error == null) {
            return false;
        }
        String lower = error.toLowerCase(Locale.ROOT);
        return lower.contains("not a bot")
                || lower.contains("sign in")
                || lower.contains("login_required");
    }

    private static boolean downloadYtDlp(File targetFile, String assetName) {
        String downloadUrl = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/" + assetName;

        CloseableHttpClient client = null;
        CloseableHttpResponse response = null;
        try {
            client = NetUtils.getHttpClient();
            HttpGet request = new HttpGet(downloadUrl);
            response = client.execute(request);

            HttpEntity entity = response.getEntity();
            if (entity == null) {
                Client.LOGGER.error("Failed to download YT-DLP: empty response entity");
                return false;
            }

            FileOutputStream outputStream = null;
            try {
                outputStream = new FileOutputStream(targetFile);
                entity.writeTo(outputStream);
            } finally {
                RandomUtils.closeQuietly(outputStream);
            }
            return true;
        } catch (IOException e) {
            Client.LOGGER.error("Failed to download YT-DLP", e);
            return false;
        } finally {
            RandomUtils.closeQuietly(response);
            RandomUtils.closeQuietly(client);
        }
    }

    private static String resolveLatestAssetBaseUrl(CloseableHttpClient client, String assetName) throws IOException {
        String url = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/" + assetName;

        RequestConfig noRedirects = RequestConfig.custom()
                .setRedirectsEnabled(false)
                .build();

        for (int i = 0; i < 10; i++) {
            HttpHead head = new HttpHead(url);
            head.setConfig(noRedirects);

            CloseableHttpResponse response = null;
            try {
                response = client.execute(head);
                int code = response.getStatusLine().getStatusCode();

                if (code >= 300 && code < 400) {
                    Header location = response.getFirstHeader("Location");
                    if (location == null) {
                        break;
                    }
                    url = location.getValue();
                    continue;
                }

                return StringUtils.stripQuery(url);
            } finally {
                RandomUtils.closeQuietly(response);
            }
        }

        return StringUtils.stripQuery(url);
    }

    public static final class StreamResult {
        public final URL url;
        public final String error;
        public final String userAgent;

        private StreamResult(URL url, String error, String userAgent) {
            this.url = url;
            this.error = error;
            this.userAgent = userAgent;
        }
    }
}
