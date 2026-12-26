package io.github.sst.remake.util.client.yt;

import io.github.sst.remake.Client;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.http.NetUtils;
import io.github.sst.remake.util.java.RandomUtils;
import org.apache.http.HttpEntity;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class DenoUtils {
    private static volatile String runtimeSpec = null;

    public static String getRuntimeSpec() {
        return runtimeSpec;
    }

    public static void prepare() {
        runtimeSpec = null;

        boolean isWindows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        File localDeno = new File(ConfigUtils.MUSIC_FOLDER, isWindows ? "deno.exe" : "deno");

        if (localDeno.isFile() && localDeno.length() > 0) {
            if (!isWindows) {
                localDeno.setExecutable(true);
            }
            if (isRuntimeSupported(localDeno.getAbsolutePath(), 2, 3)) {
                runtimeSpec = "deno:" + localDeno.getAbsolutePath();
                return;
            }
        }

        if (isRuntimeSupported("deno", 2, 3)) {
            runtimeSpec = "deno";
            return;
        }

        if (isRuntimeSupported("node", 22, 0)) {
            runtimeSpec = "node";
            return;
        }

        String assetName = getDenoAssetName();
        if (assetName == null) {
            Client.LOGGER.warn("Unsupported platform for downloading Deno; some YouTube songs may not play");
            return;
        }

        Client.LOGGER.info("No supported JavaScript runtime found, downloading Deno...");
        if (downloadDeno(localDeno, assetName)) {
            runtimeSpec = "deno:" + localDeno.getAbsolutePath();
            Client.LOGGER.info("Deno JavaScript runtime is ready");
        } else {
            Client.LOGGER.warn("Failed to prepare JavaScript runtime; some YouTube songs may not play");
        }
    }

    private static boolean isRuntimeSupported(String command, int minMajor, int minMinor) {
        try {
            Process process = new ProcessBuilder(command, "--version").redirectErrorStream(true).start();
            String line;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                line = reader.readLine();
            }
            process.waitFor();
            if (line == null) {
                return false;
            }

            Matcher matcher = Pattern.compile("(\\d+)\\.(\\d+)").matcher(line);
            if (!matcher.find()) {
                return false;
            }

            int major = Integer.parseInt(matcher.group(1));
            int minor = Integer.parseInt(matcher.group(2));
            return major > minMajor || (major == minMajor && minor >= minMinor);
        } catch (Exception e) {
            return false;
        }
    }

    private static String getDenoAssetName() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        boolean x86 = arch.contains("amd64") || arch.contains("x86_64") || arch.contains("x64");
        boolean arm64 = arch.contains("aarch64") || arch.contains("arm64");

        if (os.contains("win")) {
            if (x86) return "deno-x86_64-pc-windows-msvc.zip";
            if (arm64) return "deno-aarch64-pc-windows-msvc.zip";
        } else if (os.contains("mac") || os.contains("darwin")) {
            if (x86) return "deno-x86_64-apple-darwin.zip";
            if (arm64) return "deno-aarch64-apple-darwin.zip";
        } else if (os.contains("linux")) {
            if (x86) return "deno-x86_64-unknown-linux-gnu.zip";
            if (arm64) return "deno-aarch64-unknown-linux-gnu.zip";
        }
        return null;
    }

    private static boolean downloadDeno(File targetFile, String assetName) {
        String downloadUrl = "https://github.com/denoland/deno/releases/latest/download/" + assetName;
        File zipFile = new File(ConfigUtils.MUSIC_FOLDER, assetName + ".tmp");
        File tempFile = new File(ConfigUtils.MUSIC_FOLDER, targetFile.getName() + ".tmp");

        CloseableHttpClient client = null;
        CloseableHttpResponse response = null;
        try {
            client = NetUtils.getHttpClient();
            response = client.execute(new HttpGet(downloadUrl));
            int statusCode = response.getStatusLine().getStatusCode();
            if (statusCode < 200 || statusCode >= 300) {
                Client.LOGGER.warn("Failed to download Deno: HTTP {}", statusCode);
                return false;
            }

            HttpEntity entity = response.getEntity();
            if (entity == null) {
                Client.LOGGER.warn("Failed to download Deno: empty response");
                return false;
            }

            try (FileOutputStream outputStream = new FileOutputStream(zipFile)) {
                entity.writeTo(outputStream);
            }

            try (ZipInputStream zip = new ZipInputStream(new FileInputStream(zipFile))) {
                ZipEntry entry;
                boolean extracted = false;
                while ((entry = zip.getNextEntry()) != null) {
                    if (entry.isDirectory() || !entry.getName().endsWith(targetFile.getName())) {
                        continue;
                    }

                    try (FileOutputStream outputStream = new FileOutputStream(tempFile)) {
                        byte[] buffer = new byte[8192];
                        int read;
                        while ((read = zip.read(buffer)) > 0) {
                            outputStream.write(buffer, 0, read);
                        }
                    }
                    extracted = true;
                    break;
                }

                if (!extracted) {
                    Client.LOGGER.warn("Failed to extract Deno from archive");
                    return false;
                }
            }

            if (targetFile.exists()) {
                targetFile.delete();
            }
            if (!tempFile.renameTo(targetFile)) {
                Client.LOGGER.warn("Failed to move Deno runtime into place");
                return false;
            }
            if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
                targetFile.setExecutable(true);
            }
            return true;
        } catch (IOException e) {
            Client.LOGGER.error("Failed to download Deno JavaScript runtime", e);
            return false;
        } finally {
            RandomUtils.closeQuietly(response);
            RandomUtils.closeQuietly(client);
            zipFile.delete();
            tempFile.delete();
        }
    }
}
