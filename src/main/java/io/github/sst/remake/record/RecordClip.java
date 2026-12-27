package io.github.sst.remake.record;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import io.github.sst.remake.util.render.image.ImageUtils;
import org.newdawn.slick.opengl.texture.Texture;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

/**
 * Metadata & lazy GL thumbnail holder for a recorded raw video or rendered motion-blur export.
 */
public final class RecordClip {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public final File videoFile;
    public final File metaFile;
    public final File thumbFile;

    public final String name;
    public final boolean rendered;
    public final int width;
    public final int height;
    public final double fps;
    public final double durationSec;
    public final long frameCount;
    public final long createdAtMs;
    public final long fileSizeBytes;
    public final String encoderLabel;
    public final String effectsSummary;

    private Texture cachedThumb;
    private boolean thumbLoadAttempted = false;

    public RecordClip(File videoFile, File metaFile, File thumbFile,
                      boolean rendered, int width, int height, double fps,
                      double durationSec, long frameCount, long createdAtMs,
                      String encoderLabel, String effectsSummary) {
        this.videoFile = videoFile;
        this.metaFile = metaFile;
        this.thumbFile = thumbFile;
        this.name = videoFile.getName();
        this.rendered = rendered;
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.durationSec = durationSec;
        this.frameCount = frameCount;
        this.createdAtMs = createdAtMs;
        this.fileSizeBytes = videoFile.isFile() ? videoFile.length() : 0L;
        this.encoderLabel = encoderLabel == null ? "" : encoderLabel;
        this.effectsSummary = effectsSummary == null ? "" : effectsSummary;
    }

    public void saveMeta() {
        try {
            if (metaFile.getParentFile() != null) metaFile.getParentFile().mkdirs();
            JsonObject obj = new JsonObject();
            obj.addProperty("rendered", rendered);
            obj.addProperty("width", width);
            obj.addProperty("height", height);
            obj.addProperty("fps", fps);
            obj.addProperty("durationSec", durationSec);
            obj.addProperty("frameCount", frameCount);
            obj.addProperty("createdAtMs", createdAtMs);
            obj.addProperty("encoderLabel", encoderLabel);
            obj.addProperty("effectsSummary", effectsSummary);
            Files.writeString(metaFile.toPath(), GSON.toJson(obj), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to write clip metadata for {}", name, e);
        }
    }

    public static RecordClip load(File videoFile, File thumbDir, boolean defaultRendered) {
        File metaFile = new File(videoFile.getParentFile(), stripExt(videoFile.getName()) + ".json");
        File thumbFile = new File(thumbDir, stripExt(videoFile.getName()) + ".png");
        boolean rendered = defaultRendered;
        int width = 1920;
        int height = 1080;
        double fps = defaultRendered ? 60.0 : 120.0;
        double durationSec = 0.0;
        long frameCount = 0L;
        long createdAtMs = videoFile.lastModified();
        String encoder = "";
        String effects = "";

        if (metaFile.isFile()) {
            try {
                JsonObject obj = JsonParser.parseString(Files.readString(metaFile.toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
                if (obj.has("rendered")) rendered = obj.get("rendered").getAsBoolean();
                if (obj.has("width")) width = obj.get("width").getAsInt();
                if (obj.has("height")) height = obj.get("height").getAsInt();
                if (obj.has("fps")) fps = obj.get("fps").getAsDouble();
                if (obj.has("durationSec")) durationSec = obj.get("durationSec").getAsDouble();
                if (obj.has("frameCount")) frameCount = obj.get("frameCount").getAsLong();
                if (obj.has("createdAtMs")) createdAtMs = obj.get("createdAtMs").getAsLong();
                if (obj.has("encoderLabel")) encoder = obj.get("encoderLabel").getAsString();
                if (obj.has("effectsSummary")) effects = obj.get("effectsSummary").getAsString();
            } catch (Exception ignored) {
            }
        }
        return new RecordClip(videoFile, metaFile, thumbFile, rendered, width, height, fps,
                durationSec, frameCount, createdAtMs, encoder, effects);
    }

    public Texture getOrLoadThumb() {
        if (cachedThumb != null) return cachedThumb;
        if (thumbLoadAttempted) return null;
        thumbLoadAttempted = true;
        if (thumbFile != null && thumbFile.isFile() && thumbFile.length() > 0) {
            try {
                BufferedImage img = ImageIO.read(thumbFile);
                if (img != null) {
                    cachedThumb = ImageUtils.createTexture("rec_thumb_" + name, img);
                }
            } catch (Exception ignored) {
            }
        }
        return cachedThumb;
    }

    public void disposeThumb() {
        if (cachedThumb != null) {
            try {
                cachedThumb.release();
            } catch (Exception ignored) {
            }
            cachedThumb = null;
        }
        thumbLoadAttempted = false;
    }

    public String formatResolutionTag() {
        if (height >= 1400 || width >= 2500) return "2K";
        if (height >= 1040 || width >= 1880) return "1080p";
        if (height >= 700 || width >= 1240) return "720p";
        return width + "x" + height;
    }

    public String formatDuration() {
        int totalSec = Math.max(0, (int) Math.round(durationSec));
        int m = totalSec / 60;
        int s = totalSec % 60;
        if (durationSec < 10.0 && durationSec > 0.0) {
            return String.format(Locale.US, "%.1fs", durationSec);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    public String formatFileSize() {
        if (fileSizeBytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.0f KB", Math.max(1.0, fileSizeBytes / 1024.0));
        }
        return String.format(Locale.US, "%.1f MB", fileSizeBytes / (1024.0 * 1024.0));
    }

    public static String stripExt(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }
}
