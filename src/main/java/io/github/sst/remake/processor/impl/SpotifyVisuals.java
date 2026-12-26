package io.github.sst.remake.processor.impl;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.screen.musicplayer.MusicText;
import io.github.sst.remake.gui.screen.notifications.Notification;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.image.ImageUtils;
import io.github.sst.remake.util.render.image.Resources;
import io.github.sst.remake.util.spotify.SpotifyRemote;
import org.newdawn.slick.opengl.texture.Texture;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** All GL uploads, state changes and releases run on Minecraft's render thread. */
final class SpotifyVisuals {
    final List<Double> amplitudes = new ArrayList<>();
    private final MusicText title = new MusicText(21), artist = new MusicText(18);
    private SpotifyRemote.Track track;
    private Notification nowPlaying;
    private final MusicText notificationText = new MusicText(15);
    private BufferedImage source;
    private CompletableFuture<Artwork> pending;
    private Texture cover;
    Texture banner;
    private record Artwork(BufferedImage cover, BufferedImage strip) {}

    Texture cover() { return cover == null ? Resources.ARTWORK : cover; }

    boolean playing() { return track != null && track.connected() && track.playing(); }

    double[] update(SpotifyRemote remote, boolean enabled) {
        var next = enabled ? remote.poll() : null;
        if (next == null || !next.connected() || !next.playing()) {
            if (track != null) {
                remote.stopSpectrum();
                clear();
            }
            return null;
        }
        boolean changed = track == null || !next.title().equals(track.title()) || !next.artist().equals(track.artist());
        if (changed) {
            amplitudes.clear();
            dismiss();
        }
        track = next;
        if (source != next.cover()) {
            releaseArt();
            source = next.cover();
            if (source != null) pending = CompletableFuture.supplyAsync(() -> prepare(next.cover()));
        }
        if (pending != null && pending.isDone()) {
            try {
                Artwork art = pending.join();
                RenderUtils.resetGlUnpackState();
                String key = "spotify-hud-" + System.nanoTime();
                cover = ImageUtils.createTexture(key, art.cover());
                banner = ImageUtils.createTexture(key + "-strip", art.strip());
            } catch (IOException | RuntimeException unavailable) {
                releaseArt();
            } finally { pending = null; }
        }
        if (changed && !next.title().isBlank()) {
            String label = next.artist().isBlank() ? next.title() : next.title() + " - " + next.artist();
            nowPlaying = new Notification("Now Playing", label, 7000, cover());
            nowPlaying.label = notificationText;
            Client.INSTANCE.notificationProcessor.send(nowPlaying);
        }
        if (nowPlaying != null) nowPlaying.icon = cover();
        return remote.spectrum();
    }

    private static Artwork prepare(BufferedImage image) {
        var square = ImageUtils.createSquareThumbnail(image, 180);
        var blurred = ImageUtils.applyBlur(square, 15);
        var strip = ImageUtils.copySubImageSafe(blurred, 0, 135, 180, 36);
        return new Artwork(ImageUtils.toCompatibleImageType(square),
                ImageUtils.toCompatibleImageType(ImageUtils.scaleImage(strip, 512.0/180, 32.0/36)));
    }

    void drawTitle(int height, int width) {
        int max = Math.max(1, Math.min(640, width - 150));
        title.draw(track.title(), 131, height - 82, max, 0xaa000000);
        title.draw(track.title(), 130, height - 83, max, 0xeeffffff);
        artist.draw(track.artist(), 131, height - 54, max, 0xaa000000);
        artist.draw(track.artist(), 130, height - 55, max, 0xddffffff);
    }

    private void releaseArt() {
        if (pending != null) pending.cancel(false);
        pending = null;
        if (cover != null) cover.release();
        if (banner != null) banner.release();
        cover = banner = null;
    }

    private void dismiss() {
        if (nowPlaying != null) Client.INSTANCE.notificationProcessor.dismiss(nowPlaying);
        nowPlaying = null;
        notificationText.release();
    }

    void clear() {
        dismiss();
        releaseArt();
        title.release();
        artist.release();
        track = null;
        source = null;
        amplitudes.clear();
    }
}
