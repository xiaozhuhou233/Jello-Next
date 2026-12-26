package io.github.sst.remake.util.system.io.audio;

import io.github.sst.remake.Client;
import io.github.sst.remake.util.client.yt.YtDlpUtils;
import io.github.sst.remake.util.http.NetUtils;
import io.github.sst.remake.util.math.fft.JavaFFT;

import javax.sound.sampled.AudioFormat;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

public class FFmpegUtils {
    public static final int PCM_BUFFER_SIZE = 4096;
    private static final int STREAM_CHUNK_SIZE = 512 * 1024;
    private static final int STREAM_MAX_REFRESH_ATTEMPTS = 4;

    public static Process startPcmProcess(AudioFormat audioFormat, String errorThreadName) throws IOException {
        Process process = new ProcessBuilder(
                "ffmpeg",
                "-hide_banner",
                "-loglevel", "error",
                "-i", "pipe:0",
                "-f", "s16be",
                "-acodec", "pcm_s16be",
                "-ac", Integer.toString(audioFormat.getChannels()),
                "-ar", Integer.toString((int) audioFormat.getSampleRate()),
                "-"
        ).start();

        Thread errReader = new Thread(() -> drainErrors(process.getErrorStream()), errorThreadName);
        errReader.setDaemon(true);
        errReader.start();

        return process;
    }

    public static void feedAudioStream(Process process, URL audioStreamUrl, String userAgent, String watchUrl, BooleanSupplier shouldStop) throws IOException {
        OutputStream output = process.getOutputStream();
        URL streamUrl = audioStreamUrl;
        String streamUserAgent = userAgent;
        long offset = 0L;
        long totalLength = -1L;
        int refreshAttempts = 0;
        byte[] buffer = new byte[8192];

        while (!shouldStop.getAsBoolean()) {
            long end = offset + STREAM_CHUNK_SIZE - 1L;
            HttpURLConnection connection = (HttpURLConnection) NetUtils.getConnection(streamUrl);
            if (streamUserAgent != null && !streamUserAgent.isEmpty()) {
                connection.setRequestProperty("User-Agent", streamUserAgent);
            }
            connection.setRequestProperty("Range", "bytes=" + offset + "-" + end);
            connection.setRequestProperty("Accept-Encoding", "identity");

            try {
                int responseCode = connection.getResponseCode();
                if (responseCode == HttpURLConnection.HTTP_OK || responseCode == HttpURLConnection.HTTP_PARTIAL) {
                    long contentLength = parseContentRangeTotal(connection.getHeaderField("Content-Range"));
                    if (contentLength > 0) {
                        totalLength = contentLength;
                    }

                    long chunkBytes = 0L;
                    try (InputStream input = connection.getInputStream()) {
                        int read;
                        while (!shouldStop.getAsBoolean()
                                && (read = input.read(buffer)) > 0) {
                            output.write(buffer, 0, read);
                            offset += read;
                            chunkBytes += read;
                        }
                    }
                    output.flush();

                    if (shouldStop.getAsBoolean()) {
                        return;
                    }
                    if (chunkBytes <= 0) {
                        return;
                    }
                    if (responseCode == HttpURLConnection.HTTP_OK) {
                        return;
                    }
                    if (totalLength > 0 && offset >= totalLength) {
                        return;
                    }
                    refreshAttempts = 0;
                    continue;
                }

                if (responseCode == 416) {
                    return;
                }

                if (responseCode == 403 || responseCode == 401 || responseCode == 410) {
                    refreshAttempts++;
                    if (refreshAttempts > STREAM_MAX_REFRESH_ATTEMPTS) {
                        throw new IOException("YouTube returned HTTP " + responseCode + " for audio stream");
                    }

                    Client.LOGGER.warn("Audio stream request returned HTTP {}, refreshing stream URL (attempt {})", responseCode, refreshAttempts);
                    YtDlpUtils.StreamResult result = YtDlpUtils.resolveStreamResult(watchUrl);
                    if (result.url == null) {
                        throw new IOException(result.error == null ? "Failed to refresh audio stream URL" : result.error);
                    }
                    streamUrl = result.url;
                    if (result.userAgent != null && !result.userAgent.isEmpty()) {
                        streamUserAgent = result.userAgent;
                    }
                    continue;
                }

                throw new IOException("Audio stream request failed with HTTP " + responseCode);
            } finally {
                connection.disconnect();
            }
        }
    }

    public static void updateVisualizer(List<double[]> visualizer, byte[] pcmBuffer, int bytesRead, AudioFormat audioFormat) {
        byte[] pcmData = bytesRead == pcmBuffer.length ? pcmBuffer : Arrays.copyOf(pcmBuffer, bytesRead);
        updateVisualizer(visualizer, pcmData, audioFormat);
    }

    public static void updateVisualizer(List<double[]> visualizer, byte[] pcmData, AudioFormat audioFormat) {
        float[] pcmSamples = JavaFFT.convertToPCMFloatArray(pcmData, audioFormat);
        int fftSize = largestPowerOfTwo(pcmSamples.length);
        if (fftSize < 2) {
            return;
        }

        float[] fftSamples = pcmSamples.length == fftSize ? pcmSamples : Arrays.copyOf(pcmSamples, fftSize);
        JavaFFT fftProcessor = new JavaFFT(fftSize);
        float[][] fftResult = fftProcessor.transform(fftSamples);

        visualizer.add(JavaFFT.calculateAmplitudes(fftResult[0], fftResult[1]));
        if (visualizer.size() > 18) {
            visualizer.remove(0);
        }
    }

    private static long parseContentRangeTotal(String contentRange) {
        if (contentRange == null) {
            return -1L;
        }

        int slash = contentRange.lastIndexOf('/');
        if (slash < 0 || slash + 1 >= contentRange.length()) {
            return -1L;
        }

        String total = contentRange.substring(slash + 1).trim();
        if ("*".equals(total)) {
            return -1L;
        }

        try {
            return Long.parseLong(total);
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static void drainErrors(InputStream errStream) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(errStream))) {
            String line;
            while (!Thread.currentThread().isInterrupted() && (line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    Client.LOGGER.warn("FFmpeg: {}", line);
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static int largestPowerOfTwo(int value) {
        if (value <= 0) {
            return 0;
        }
        int result = 1;
        while ((result << 1) > 0 && (result << 1) <= value) {
            result <<= 1;
        }
        return result;
    }
}
