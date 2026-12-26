package io.github.sst.remake.gui.screen.musicplayer;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.GuiComponent;
import io.github.sst.remake.gui.framework.core.Widget;
import io.github.sst.remake.gui.framework.widget.Button;
import io.github.sst.remake.gui.framework.widget.Image;
import io.github.sst.remake.gui.framework.widget.TextField;
import io.github.sst.remake.util.http.YoutubeUtils;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.ImageUtils;
import io.github.sst.remake.util.render.image.Resources;
import io.github.sst.remake.util.spotify.SpotifyDesktop;
import io.github.sst.remake.util.spotify.SpotifyRemote;
import io.github.sst.remake.util.spotify.SpotifyRemote.*;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;
import org.newdawn.slick.opengl.font.TrueTypeFont;
import org.newdawn.slick.opengl.texture.Texture;

import java.awt.image.BufferedImage;
import java.io.IOException;

public final class SpotifyPanel extends Widget {
    static final int GREEN = 0xff44e486;
    private final TextField query;
    private final Image previous, toggle, next;
    private final GuiComponent timeline;
    private SpotifyRemote remote = SpotifyDesktop.INSTANCE;
    private Track track = new Track(Status.STARTING);
    private BufferedImage artwork;
    private Texture texture;
    private long invalidUntil;
    private final MusicText input = new MusicText(20);
    private final java.util.Map<Integer, MusicText> labels = new java.util.HashMap<>();

    SpotifyPanel(MusicPlayer parent, int x) {
        super(parent, "spotifyPanel", x, 0, parent.getWidth() - x, parent.getHeight(), false);
        setListening(false);
        addToList(query = new TextField(this, "query", 32, 83, 364, 52,
                TextField.INVERTED_COLORS, "", "Search or paste Spotify link") {
            @Override
            protected int measureText(String value) {
                return input.width(value);
            }

            @Override
            protected int caretAt(String value, int mouseX, float offset) {
                float x = mouseX - getAbsoluteX() - offset - 4;
                int lo = 0, hi = value.length();
                while (lo < hi) {
                    int mid = (lo + hi) >>> 1;
                    if (input.width(value.substring(0, mid + 1)) <= x) lo = mid + 1;
                    else hi = mid;
                }
                return lo;
            }

            @Override
            protected void drawFieldText(String value, float x, float centerY, int color) {
                int tint = getText().isEmpty() ? 0xff9ca9a1 : 0xfff5f7f6;
                input.draw(value, x, centerY - input.height() / 2f, 4096, tint);
            }
        });
        query.setFont(FontUtils.HELVETICA_LIGHT_20);
        Button open = new Button(this, "open", 412, 90, 106, 38,
                new ColorHelper(GREEN, 0xff77eea5, 0xff101513), "Open", FontUtils.HELVETICA_MEDIUM_20);
        open.cornerRadius = 18;
        open.onClick((button, mouse) -> openSpotify());
        addToList(open);

        addToList(previous = new Image(this, "previous", 149, 504, 46, 46, Resources.BACKWARDS));
        addToList(toggle = new Image(this, "toggle", 254, 506, 42, 42, Resources.PLAY));
        addToList(next = new Image(this, "next", 355, 504, 46, 46, Resources.FORWARDS));
        previous.onClick((button, mouse) -> remote.send(Action.PREVIOUS));
        next.onClick((button, mouse) -> remote.send(Action.NEXT));
        toggle.onClick((button, mouse) -> {
            if (!track.playing() && Client.INSTANCE.musicStorage.playing) Client.INSTANCE.musicProcessor.setPlaying(false);
            remote.send(track.playing() ? Action.PAUSE : Action.PLAY);
        });
        previous.setTextColor(new ColorHelper(0xffdce3df, 0xffdce3df));
        toggle.setTextColor(new ColorHelper(GREEN, GREEN));
        next.setTextColor(new ColorHelper(0xffdce3df, 0xffdce3df));
        addToList(timeline = new GuiComponent(this, "timeline", 32, 421, 486, 28));
        timeline.onClick((button, mouse) -> {
            double fraction = (getMouseX() - timeline.getAbsoluteX()) / (double) timeline.getWidth();
            if (track.seekable()) remote.seek(Math.round(Math.clamp(fraction, 0, 1) * track.duration()));
        });
    }

    void connect(SpotifyRemote remote) {
        this.remote = remote;
        setSelfVisible(true);
    }

    public void releaseArtwork() {
        input.release();
        labels.values().forEach(MusicText::release);
        if (texture != null) texture.release();
        texture = null;
        artwork = null;
    }

    private void openSpotify() {
        try {
            Util.getOperatingSystem().open(SpotifyRemote.destination(query.getText(), SpotifyDesktop.WINDOWS));
            query.setFocused(false);
            invalidUntil = 0;
        } catch (IllegalArgumentException e) {
            invalidUntil = System.currentTimeMillis() + 4000;
        }
    }

    @Override
    public void keyPressed(int key) {
        if (query.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) openSpotify();
        else super.keyPressed(key);
    }

    @Override
    public void draw(float alpha) {
        track = remote.poll();
        if (artwork != track.cover()) {
            releaseArtwork();
            artwork = track.cover();
            if (artwork != null) {
                try { texture = ImageUtils.createTexture("spotify-" + System.nanoTime(), ImageUtils.toCompatibleImageType(artwork)); }
                catch (IOException e) { Client.LOGGER.warn("Spotify cover unavailable"); }
            }
        }
        previous.setSelfVisible(track.connected());
        next.setSelfVisible(track.connected());
        toggle.setSelfVisible(track.connected());
        toggle.setTexture(track.playing() ? Resources.PAUSE : Resources.PLAY);
        timeline.setSelfVisible(track.connected() && track.seekable() && track.duration() > 0);

        StateManager.pushMatrix();
        StateManager.translatef(getX(), getY(), 0);
        int white = ColorHelper.applyAlpha(0xffffffff, alpha);
        int muted = ColorHelper.applyAlpha(0xffbdc7c1, alpha);
        int green = ColorHelper.applyAlpha(GREEN, alpha);
        RenderUtils.drawRoundedRect(0, 0, width, height, ColorHelper.applyAlpha(0xff151a18, alpha * 0.96f));
        RenderUtils.drawString(FontUtils.HELVETICA_MEDIUM_25, 32, 30, "Spotify", white);
        String state = switch (track.status()) {
            case STARTING -> "Connecting...";
            case IDLE -> "Waiting for Spotify";
            case UNSUPPORTED -> "Web player";
            case ERROR -> "Desktop unavailable";
            case CONNECTED -> track.playing() ? "Playing" : "Paused";
        };
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, 518 - FontUtils.HELVETICA_LIGHT_18.getWidth(state),
                34, state, track.connected() ? green : muted);
        String hint = System.currentTimeMillis() < invalidUntil ? "Enter a search or a full open.spotify.com link."
                : "Opens in Spotify. Supports tracks, albums and playlists.";
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, 32, 150, hint, muted);

        var levels = Client.INSTANCE.musicProcessor.visualAmplitudes();
        float bass = 0;
        if (track.playing() && Client.INSTANCE.musicStorage.spectrum && !levels.isEmpty()) {
            for (int band = 0; band < Math.min(3, levels.size()); band++)
                bass = Math.max(bass, (float) Math.sqrt(levels.get(band)) / 4750f);
            // Compact preview uses the exact same smoothed samples as the in-game HUD.
            for (int x = 0; x < 54; x++) {
                double peak = 0;
                for (int bin = x * levels.size() / 54; bin < (x + 1) * levels.size() / 54; bin++)
                    peak = Math.max(peak, levels.get(bin));
                float height = (float) Math.sqrt(peak) * (30f / 4750);
                if (height > .5f) RenderUtils.drawRoundedRect2(32 + x * 9, 420 - height, 6, height,
                        ColorHelper.applyAlpha(GREEN, .75f * alpha));
            }
        }
        float pulse = 7 * bass;
        RenderUtils.drawImage(32 - pulse, 213 - pulse, 166 + 2 * pulse, 166 + 2 * pulse,
                texture == null ? Resources.ARTWORK : texture, white);
        if (track.connected()) {
            RenderUtils.drawString(FontUtils.HELVETICA_MEDIUM_20, 222, 222, "Now playing", green);
            label(track.title().isBlank() ? "Spotify" : track.title(), 266, true, white);
            label(track.artist(), 308, false, white);
            label(track.album(), 340, false, muted);
            RenderUtils.drawRoundedRect(32, 433, 518, 437, ColorHelper.applyAlpha(0xff47514b, alpha));
            if (track.duration() > 0) {
                float progress = (float) track.position() / track.duration();
                RenderUtils.drawRoundedRect(32, 433, 32 + 486 * progress, 437, green);
                String time = YoutubeUtils.formatSecondsAsTimestamp((int) (track.duration() / 1000));
                RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, 32, 448,
                        YoutubeUtils.formatSecondsAsTimestamp((int) (track.position() / 1000)), muted);
                RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14,
                        518 - FontUtils.HELVETICA_LIGHT_14.getWidth(time), 448, time, muted);
            }
            if (track.rejected()) RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, 32, 570,
                    "Spotify did not accept that control.", muted);
        } else {
            label(SpotifyDesktop.WINDOWS ? "Spotify Desktop" : "Spotify Web", 240, true, white);
            label(SpotifyDesktop.WINDOWS ? "Start a song in the app" : "Search or paste a link", 291, false, muted);
            label(SpotifyDesktop.WINDOWS ? "to enable playback controls." : "to open the web player.", 320, false, muted);
            if (track.status() == Status.ERROR) RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, 32, 445,
                    "Check Windows media controls and PowerShell. Retrying...", muted);
        }
        StateManager.popMatrix();
        super.draw(alpha);
    }

    private void label(String value, int y, boolean large, int color) {
        if (value.chars().anyMatch(c -> c > 255)) {
            MusicText label = labels.computeIfAbsent(y, key -> new MusicText(large ? 25 : 20));
            label.draw(value, 222, y, 296, color);
            return;
        }
        TrueTypeFont font = large ? FontUtils.HELVETICA_MEDIUM_25 : FontUtils.HELVETICA_LIGHT_20;
        if (font.getWidth(value) > 296) {
            int end = value.length();
            while (end > 0 && font.getWidth(value.substring(0, end)) > 274) end--;
            value = value.substring(0, end) + "...";
        }
        RenderUtils.drawString(font, 222, y, value, color);
    }
}
