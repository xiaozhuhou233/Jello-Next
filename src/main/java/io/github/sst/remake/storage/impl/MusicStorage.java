package io.github.sst.remake.storage.impl;

import io.github.sst.remake.storage.Storage;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.client.yt.PlaylistData;
import io.github.sst.remake.util.client.yt.SongData;
import org.newdawn.slick.opengl.texture.Texture;

import java.util.ArrayList;
import java.util.List;

public final class MusicStorage extends Storage {
    public long totalDuration = 0;
    public long duration = -1;

    public double playbackProgress = 0;

    public int volume = 50;
    public boolean spectrum = true;
    public int repeat = 0; //0 - NO REPEAT, 1 - REPEAT, 2 - LOOP

    public volatile boolean playing = false;
    public volatile SongData currentPlayingSongData;

    public Texture notification, songThumbnail;

    public List<PlaylistData> playlists;
    public List<double[]> visualizer;
    public List<Double> amplitudes;

    @Override
    public void init() {
        playlists = new ArrayList<>();
        visualizer = new ArrayList<>();
        amplitudes = new ArrayList<>();

        if (!ConfigUtils.MUSIC_FOLDER.exists()) {
            ConfigUtils.MUSIC_FOLDER.mkdirs();
        }

        playlists.add(new PlaylistData("Trap Nation", "PLC1og_v3eb4hrv4wsqG1G5dsNZh9bIscJ"));
        playlists.add(new PlaylistData("Chill Nation", "PL3EfCK9aCbkptFjtgWYJ8wiXgJQw5k3M3"));
        playlists.add(new PlaylistData("VEVO", "PL9tY0BWXOZFu8MzzbNVtUvHs0cQ_gZ03m"));
        playlists.add(new PlaylistData("Rap Nation", "PLjzIOZn1UlcBc1ZNX3y_AIwPTjmj8hbBH"));
        playlists.add(new PlaylistData("MrSuicideSheep", "PLyqoPTKp-zlrI_PEqytQ7J9FgPhptcC64"));
        playlists.add(new PlaylistData("Trap City", "PLU_bQfSFrM2PemIeyVUSjZjJhm6G7auOY"));
        playlists.add(new PlaylistData("CloudKid", "PLejelFTZDTZM1yOroUyveJkjE7IY9Zj73"));
        playlists.add(new PlaylistData("NCS", "PLRBp0Fe2Gpgm_u2w2a2isHw29SugZ34cD"));
    }

    @Override
    public void shutdown() {
        notification = null;
        songThumbnail = null;

        playing = false;
        currentPlayingSongData = null;

        visualizer.clear();
        amplitudes.clear();
        playlists.clear();
    }

    public SongData getSongProcessed() {
        return currentPlayingSongData;
    }

    public int getDuration() {
        return (int) this.duration;
    }

    public int getTotalDuration() {
        return (int) this.totalDuration;
    }

    public void resetPlaybackTimers() {
        totalDuration = 0;
        duration = -1;
        playbackProgress = 0;
    }
}
