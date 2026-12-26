package io.github.sst.remake.processor.impl;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.render.RenderHudEvent;
import io.github.sst.remake.event.impl.game.render.Render2DEvent;
import io.github.sst.remake.gui.screen.notifications.Notification;
import io.github.sst.remake.processor.Processor;
import io.github.sst.remake.storage.impl.MusicStorage;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.client.yt.PlaylistData;
import io.github.sst.remake.util.client.yt.SongData;
import io.github.sst.remake.util.client.yt.YtDlpUtils;
import io.github.sst.remake.util.http.NetUtils;
import io.github.sst.remake.util.http.YoutubeUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.ImageUtils;
import io.github.sst.remake.util.render.image.Resources;
import io.github.sst.remake.util.render.shader.StencilUtils;
import io.github.sst.remake.util.system.VersionUtils;
import io.github.sst.remake.util.system.io.audio.FFmpegUtils;
import io.github.sst.remake.util.system.io.audio.stream.MusicStream;
import net.minecraft.client.MinecraftClient;
import net.sourceforge.jaad.aac.Decoder;
import net.sourceforge.jaad.aac.SampleBuffer;
import net.sourceforge.jaad.mp4.MP4Container;
import net.sourceforge.jaad.mp4.api.AudioTrack;
import net.sourceforge.jaad.mp4.api.Frame;
import net.sourceforge.jaad.mp4.api.Movie;

import javax.imageio.ImageIO;
import javax.sound.sampled.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.List;
import io.github.sst.remake.util.spotify.SpotifyRemote;
import org.newdawn.slick.opengl.texture.Texture;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class MusicProcessor extends Processor implements IMinecraft {
    private static final int DEFAULT_THUMBNAIL_SIZE = 180;
    private static final int BLURRED_BANNER_WIDTH = 512;
    private static final int BLURRED_BANNER_HEIGHT = 32;

    private final MusicStorage storage;
    private final SpotifyVisuals spotify = new SpotifyVisuals();
    private SpotifyRemote remote;

    private BufferedImage youtubeArtwork;
    private SongData artworkSong;

    /** True only when Spotify or built-in YouTube music is actively playing (false when paused/stopped/idle). */
    public boolean isActivelyPlaying() {
        if (remote != null) {
            var track = remote.poll();
            return track.connected() && track.playing();
        }
        return storage.playing && storage.currentPlayingSongData != null;
    }

    /** Returns album artwork ONLY while a song is actively playing; null when paused, stopped, or idle. */
    public BufferedImage currentPlayingArtwork() {
        if (remote != null) {
            var track = remote.poll();
            return (track.connected() && track.playing()) ? track.cover() : null;
        }
        return (storage.playing && artworkSong != null && isSameSong(artworkSong, storage.currentPlayingSongData))
                ? youtubeArtwork : null;
    }

    /** Keep artwork separate from HUD/spectrum state so F1 and pausing do not change the sky. */
    public BufferedImage currentArtwork() {
        if (remote != null) {
            var track = remote.poll();
            return track.connected() ? track.cover() : null;
        }
        return artworkSong != null && isSameSong(artworkSong, storage.currentPlayingSongData) ? youtubeArtwork : null;
    }

    public SpotifyRemote spotifySource() { return remote; }

    public void selectSpotify(SpotifyRemote source) {
        if (remote == source) return;
        if (remote != null) remote.stopSpectrum();
        spotify.clear();
        remote = source;
        if (remote != null && storage.playing) setPlaying(false);
    }

    public List<Double> visualAmplitudes() {
        if (remote != null) return spotify.amplitudes;
        return storage.playing && !storage.visualizer.isEmpty() ? storage.amplitudes : List.of();
    }


    private double seekTime = 0;

    private volatile boolean seekRequested = false;
    private volatile boolean processing = false;

    private SourceDataLine dataLine;
    private transient volatile Thread audioThread;
    private final AtomicInteger playbackSession = new AtomicInteger(0);
    private final AtomicInteger thumbnailProcessGeneration = new AtomicInteger(0);

    private PlaylistData playlist;
    private volatile SongData thumbnailProcessingSongData;
    private volatile SongData thumbnailPreparedForSong;

    private int startVideoIndex;
    private int currentlyPlayingVideoIndex;

    private volatile BufferedImage thumbnailImage, scaledThumbnailImage;
    private volatile boolean thumbnailFailed = false;

    public MusicProcessor(MusicStorage storage) {
        this.storage = storage;
    }

    @Override
    public void init() {
        if (!Boolean.getBoolean("jello.disableMusicDownload")) {
            Thread.ofPlatform().daemon().name("Jello-music-setup").start(YtDlpUtils::prepareExecutable);
        }

        if (Boolean.getBoolean("jello.monetGarden")) {
            selectSpotify(io.github.sst.remake.util.spotify.SpotifyDesktop.INSTANCE);
        }

        boolean hasPy = VersionUtils.hasPython3_11();
        boolean hasFF = VersionUtils.hasFFMPEG();

        if (!hasPy || !hasFF) {
            Client.LOGGER.warn("YouTube playback needs Python 3.11+ and FFmpeg. Spotify desktop controls are independent.");
        }

        super.init();
    }

    @Override
    public void shutdown() {
        artworkSong = null;
        youtubeArtwork = null;
        selectSpotify(null);
        io.github.sst.remake.util.spotify.SpotifyDesktop.INSTANCE.close();
        io.github.sst.remake.util.netease.NeteaseDesktop.INSTANCE.close();
        playbackSession.incrementAndGet();
        Thread thread = audioThread;
        if (thread != null && thread.isAlive()) {
            thread.interrupt();
        }
        audioThread = null;
        if (dataLine != null) {
            try {
                dataLine.stop();
                dataLine.flush();
                dataLine.close();
            } catch (Exception ignored) {
            }
        }

        dataLine = null;

        thumbnailImage = null;
        scaledThumbnailImage = null;
        thumbnailFailed = false;
        thumbnailPreparedForSong = null;

        playlist = null;
        thumbnailProcessingSongData = null;

        super.shutdown();
    }

    @Subscribe
    public void onFrame(Render2DEvent event) {
        if (remote != null && spotify.playing() && (client.player == null || client.world == null || client.options.hudHidden)) {
            remote.stopSpectrum();
            spotify.clear();
        }
    }

    @Subscribe
    public void onRender(RenderHudEvent ignoredEvent) {
        if (io.github.sst.remake.module.impl.gui.VisualThemeModule.isAetheris()) return;
        if (!storage.spectrum) return;
        if (remote != null) {
            if (!spotify.playing()) return;
            if (!spotify.amplitudes.isEmpty()) renderBars(spotify.amplitudes, spotify.banner);
            renderThumbnail(spotify.amplitudes, spotify.cover());
            spotify.drawTitle(
                io.github.sst.remake.processor.impl.HudProcessor.hudHeight(),
                io.github.sst.remake.processor.impl.HudProcessor.hudWidth()
        );
        } else {
            if (!storage.playing || storage.notification == null || storage.visualizer.isEmpty()
                    || storage.amplitudes.isEmpty()) return;
            renderBars(storage.amplitudes, storage.songThumbnail);
            renderThumbnail(storage.amplitudes, storage.notification);
            renderSongTitle();
        }
        RenderUtils.resetHudGlState();
    }

    @Subscribe
    public void onRender2D(RenderClient2DEvent ignoredEvent) {
        if (remote != null) {
            double[] bands = spotify.update(remote, storage.spectrum);
            if (bands == null) spotify.amplitudes.clear();
            else smooth(spotify.amplitudes, bands);
        } else if (storage.playing && !storage.visualizer.isEmpty()) {
            smooth(storage.amplitudes, storage.visualizer.get(0));
        }
    }

    private void smooth(List<Double> amplitudes, double[] visualize) {
        if (amplitudes.size() < visualize.length) {
            for (int i = amplitudes.size(); i < visualize.length; i++) {
                amplitudes.add(visualize[i]);
            }
        }

        int currentFps = Math.max(1, MinecraftClient.getInstance().getCurrentFps());
        float fps = 60.0F / (float) currentFps;

        for (int i = 0; i < visualize.length; i++) {
            double amplitudeDelta = amplitudes.get(i) - visualize[i];
            boolean over = !(amplitudes.get(i) < Double.MAX_VALUE);
            amplitudes.set(i, Math.min(2.256E7, Math.max(0.0, amplitudes.get(i) - amplitudeDelta * (double) Math.min(0.335F * fps, 1.0F))));
            if (over) {
                amplitudes.set(i, 0.0);
            }
        }
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent ignoredEvent) throws IOException {
        if (!storage.playing) {
            storage.visualizer.clear();
            storage.amplitudes.clear();
        }

        if (processing) {
            if (thumbnailImage != null
                    && scaledThumbnailImage != null
                    && thumbnailPreparedForSong != null
                    && isSameSong(storage.currentPlayingSongData, thumbnailPreparedForSong)
                    && !client.isPaused()) {
                if (storage.songThumbnail != null && storage.songThumbnail != Resources.ARTWORK) {
                    storage.songThumbnail.release();
                }

                if (storage.notification != null && storage.notification != Resources.ARTWORK) {
                    storage.notification.release();
                }

                thumbnailImage = ImageUtils.toCompatibleImageType(thumbnailImage);
                scaledThumbnailImage = ImageUtils.toCompatibleImageType(scaledThumbnailImage);
                RenderUtils.resetGlUnpackState();

                String textureKey = "music-" + storage.currentPlayingSongData.id + "-" + System.nanoTime();
                storage.songThumbnail = ImageUtils.createTexture(textureKey + "-bg", thumbnailImage);
                storage.notification = ImageUtils.createTexture(textureKey + "-cover", scaledThumbnailImage);
                youtubeArtwork = scaledThumbnailImage;
                artworkSong = thumbnailPreparedForSong;
                thumbnailFailed = false;
                Client.INSTANCE.notificationProcessor
                        .send(new Notification("Now Playing", storage.currentPlayingSongData.title, 7000, storage.notification));
                thumbnailProcessingSongData = null;
                processing = false;
            } else if (thumbnailFailed
                    && thumbnailPreparedForSong != null
                    && isSameSong(storage.currentPlayingSongData, thumbnailPreparedForSong)
                    && !client.isPaused()) {
                if (storage.songThumbnail != null && storage.songThumbnail != Resources.ARTWORK) {
                    storage.songThumbnail.release();
                }
                if (storage.notification != null && storage.notification != Resources.ARTWORK) {
                    storage.notification.release();
                }
                storage.songThumbnail = Resources.ARTWORK;
                storage.notification = Resources.ARTWORK;
                youtubeArtwork = null;
                artworkSong = null;
                thumbnailProcessingSongData = null;
                processing = false;
            } else if (thumbnailPreparedForSong != null
                    && storage.currentPlayingSongData != null
                    && !isSameSong(storage.currentPlayingSongData, thumbnailPreparedForSong)) {
                // Drop stale processed thumbnails if playback switched songs before upload.
                thumbnailImage = null;
                scaledThumbnailImage = null;
                thumbnailFailed = false;
                processing = false;
                thumbnailPreparedForSong = null;
            }
        }

        if (thumbnailProcessingSongData != null) {
            SongData songData = thumbnailProcessingSongData;
            thumbnailProcessingSongData = null;
            storage.visualizer.clear();
            int generation = thumbnailProcessGeneration.incrementAndGet();
            new Thread(() -> {
                try {
                    processThumbnail(songData, generation);
                } catch (Exception e) {
                    if (generation != thumbnailProcessGeneration.get()) {
                        return;
                    }
                    thumbnailFailed = true;
                    processing = false;
                    thumbnailProcessingSongData = null;
                }
            }).start();
        }
    }

    public void setPlaying(boolean playing) {
        if (!playing && dataLine != null) {
            dataLine.flush();
        }

        storage.playing = playing;
    }

    public void play(PlaylistData playlist, SongData song) {
        if (playlist == null) {
            playlist = new PlaylistData("temp");
            playlist.songs.add(song);
        }

        this.playlist = playlist;
        storage.playing = true;
        storage.resetPlaybackTimers();

        for (int i = 0; i < playlist.songs.size(); i++) {
            if (playlist.songs.get(i) == song) {
                startVideoIndex = i;
            }
        }

        initPlaybackLoop();
    }

    public void playNext() {
        if (playlist != null) {
            startVideoIndex = currentlyPlayingVideoIndex + 1;
            storage.resetPlaybackTimers();
            initPlaybackLoop();
        }
    }

    public void playPrevious() {
        if (playlist != null) {
            startVideoIndex = currentlyPlayingVideoIndex - 1;
            storage.resetPlaybackTimers();
            initPlaybackLoop();
        }
    }

    public void seekTo(double seekTime) {
        this.seekTime = seekTime;
        storage.totalDuration = (long) seekTime;
        seekRequested = true;
    }

    private void initPlaybackLoop() {
        storage.visualizer.clear();
        if (playlist != null) {
            int sessionId = playbackSession.incrementAndGet();
            Thread previous = audioThread;
            if (previous != null && previous.isAlive()) {
                previous.interrupt();
            }
            if (dataLine != null) {
                dataLine.stop();
                dataLine.flush();
                dataLine.close();
                dataLine = null;
            }
            audioThread = new Thread(() -> playbackLoop(sessionId), "Sigma-Music-" + sessionId);
            audioThread.setDaemon(true);
            audioThread.start();
        }
    }

    private boolean shouldStopPlayback(int sessionId) {
        return Thread.currentThread().isInterrupted() || sessionId != playbackSession.get();
    }

    private void playbackLoop(int sessionId) {
        if (startVideoIndex < 0 || (playlist != null && startVideoIndex >= playlist.songs.size())) {
            startVideoIndex = 0;
        }

        currentlyPlayingVideoIndex = startVideoIndex;

        while (currentlyPlayingVideoIndex < playlist.songs.size()) {
            try {
                if (shouldStopPlayback(sessionId)) {
                    return;
                }

                storage.currentPlayingSongData = playlist.songs.get(currentlyPlayingVideoIndex);
                storage.visualizer.clear();

                while (!storage.playing) {
                    if (shouldStopPlayback(sessionId)) {
                        if (dataLine != null) {
                            dataLine.close();
                        }
                        return;
                    }
                    Thread.sleep(300);

                    storage.visualizer.clear();
                }

                playTrack(storage.currentPlayingSongData, sessionId);

                if (shouldStopPlayback(sessionId)) {
                    return;
                }

                switch (storage.repeat) {
                    case 2:
                        break;
                    case 1:
                        currentlyPlayingVideoIndex++;
                        if (currentlyPlayingVideoIndex >= playlist.songs.size()) {
                            currentlyPlayingVideoIndex = 0;
                        }
                        break;
                    case 0:
                        currentlyPlayingVideoIndex++;
                        if (currentlyPlayingVideoIndex >= playlist.songs.size()) {
                            if (!shouldStopPlayback(sessionId)) {
                                storage.playing = false;
                            }
                            return;
                        }
                        break;
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                String error = e.getMessage();
                boolean cookieError = YtDlpUtils.isCookieError(error);
                Client.LOGGER.error("Failed to play track", e);
                Client.INSTANCE.notificationProcessor.send(new Notification(
                        cookieError ? "Error playing" : "Failed to play",
                        cookieError ? "Check game output/console" : describePlaybackError(error),
                        6000,
                        Resources.ALERT_ICON
                ));
                if (isRetryLaterError(error)) {
                    if (!shouldStopPlayback(sessionId)) {
                        storage.playing = false;
                    }
                    return;
                }
                currentlyPlayingVideoIndex++;
            }
        }

        if (!shouldStopPlayback(sessionId)) {
            storage.playing = false;
        }
    }

    private void playTrack(SongData data, int sessionId) throws IOException, LineUnavailableException, InterruptedException {
        if (shouldStopPlayback(sessionId)) {
            return;
        }
        thumbnailProcessGeneration.incrementAndGet();
        thumbnailProcessingSongData = data;
        thumbnailPreparedForSong = data;
        thumbnailFailed = false;

        URL videoStreamUrl = YoutubeUtils.buildYouTubeWatchUrl(data.id);
        YtDlpUtils.StreamResult streamResult = YtDlpUtils.resolveStreamResult(videoStreamUrl.toString());
        URL audioStreamUrl = streamResult.url;

        if (audioStreamUrl == null) {
            Client.LOGGER.error("Failed to resolve audio stream for song '{}' (id={})", safeSongTitle(data), safeSongId(data));
            throw new IOException(streamResult.error == null ? "Failed to resolve audio stream" : streamResult.error);
        }

        if (shouldStopPlayback(sessionId)) {
            return;
        }

        if (VersionUtils.hasFFMPEG()) {
            AudioFormat ffmpegFormat = new AudioFormat(44100.0F, 16, 2, true, true);
            streamAudioDataWithFfmpeg(audioStreamUrl, streamResult.userAgent, data, ffmpegFormat, sessionId);
            return;
        }

        MusicStream mS = new MusicStream(NetUtils.getConnection(audioStreamUrl).getInputStream());

        MP4Container container = new MP4Container(mS);

        Movie movie = container.getMovie();
        AudioTrack track = selectAudioTrack(movie, data);
        AudioFormat audioFormat = new AudioFormat((float) track.getSampleRate(), 16, track.getChannelCount(), true, true);

        if (!track.hasMoreFrames()) {
            mS.close();
            throw new IOException("No readable audio frames found for song '" + safeSongTitle(data) + "' (id=" + safeSongId(data) + ")");
        }

        dataLine = AudioSystem.getSourceDataLine(audioFormat);
        dataLine.open();
        dataLine.start();
        storage.duration = (long) movie.getDuration();

        if (storage.duration > 1300) {
            mS.close();
            Client.INSTANCE.notificationProcessor.send(new Notification("Song skipped", "Music is too long.", Resources.ALERT_ICON));
        }

        try {
            streamAudioData(track, mS, audioFormat, sessionId);
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                throw (InterruptedException) e;
            }

            if (isAacDecodeFailure(e) && !shouldStopPlayback(sessionId)) {
                if (VersionUtils.hasFFMPEG()) {
                    try {
                        mS.close();
                    } catch (IOException ignored) {
                    }
                    if (dataLine != null) {
                        dataLine.close();
                    }
                    streamAudioDataWithFfmpeg(audioStreamUrl, streamResult.userAgent, data, audioFormat, sessionId);
                    return;
                }
            }

            if (e instanceof IOException) {
                throw (IOException) e;
            }
            if (e instanceof RuntimeException) {
                throw (RuntimeException) e;
            }
            throw new IOException("Unexpected playback failure", e);
        }
    }

    private void streamAudioData(AudioTrack track, MusicStream mS, AudioFormat audioFormat, int sessionId) throws InterruptedException, IOException {
        Decoder aacDecoder = new Decoder(track.getDecoderSpecificInfo());
        SampleBuffer sampleBuffer = new SampleBuffer();

        while (track.hasMoreFrames()) {
            while (!storage.playing) {
                if (shouldStopPlayback(sessionId)) {
                    if (dataLine != null) {
                        dataLine.close();
                    }
                    return;
                }
                Thread.sleep(300);
                storage.visualizer.clear();
            }

            if (shouldStopPlayback(sessionId)) {
                if (dataLine != null) {
                    dataLine.close();
                }
                return;
            }

            Frame frame = track.readNextFrame();
            byte[] frameData = frame.getData();
            aacDecoder.decodeFrame(frameData, sampleBuffer);

            byte[] pcmBufferData = sampleBuffer.getData();
            dataLine.write(pcmBufferData, 0, pcmBufferData.length);

            FFmpegUtils.updateVisualizer(storage.visualizer, pcmBufferData, audioFormat);
            adjustVolume(dataLine, storage.volume);

            if (!Thread.interrupted()) {
                storage.totalDuration = Math.round(track.getNextTimeStamp());
                storage.playbackProgress = track.getAvailableEndTime();
                if (seekRequested) {
                    track.seek(seekTime);
                    storage.totalDuration = (long) seekTime;
                    seekRequested = false;
                }
            }

            if (!track.hasMoreFrames()
                    && (storage.repeat == 2
                    || storage.repeat == 1)
                    && playlist.songs.size() == 1
            ) {
                track.seek(0);
                storage.totalDuration = 0;
            }

            if (shouldStopPlayback(sessionId)) {
                dataLine.close();
                return;
            }
        }

        dataLine.close();
        mS.close();
    }

    private void streamAudioDataWithFfmpeg(URL audioStreamUrl, String userAgent, SongData data, AudioFormat audioFormat, int sessionId) throws IOException, InterruptedException, LineUnavailableException {
        Process process = FFmpegUtils.startPcmProcess(audioFormat, "Sigma-Music-ffmpeg-err-" + sessionId);

        AtomicReference<IOException> streamError = new AtomicReference<>();
        String watchUrl = YoutubeUtils.buildYouTubeWatchUrl(data.id).toString();
        Thread feedThread = new Thread(() -> {
            try {
                FFmpegUtils.feedAudioStream(process, audioStreamUrl, userAgent, watchUrl, () -> shouldStopPlayback(sessionId));
            } catch (IOException e) {
                if (!shouldStopPlayback(sessionId)) {
                    streamError.set(e);
                    Client.LOGGER.warn("Failed to download audio stream", e);
                }
            } finally {
                try {
                    process.getOutputStream().close();
                } catch (IOException ignored) {
                }
            }
        }, "Sigma-Music-feed-" + sessionId);
        feedThread.setDaemon(true);
        feedThread.start();

        dataLine = AudioSystem.getSourceDataLine(audioFormat);
        dataLine.open();
        dataLine.start();

        try (InputStream pcmStream = process.getInputStream()) {
            byte[] pcmBuffer = new byte[FFmpegUtils.PCM_BUFFER_SIZE];
            double playedSeconds = 0.0D;
            while (true) {
                while (!storage.playing) {
                    if (shouldStopPlayback(sessionId)) {
                        process.destroyForcibly();
                        return;
                    }
                    Thread.sleep(300);
                    storage.visualizer.clear();
                }

                if (shouldStopPlayback(sessionId)) {
                    process.destroyForcibly();
                    return;
                }

                int bytesRead = pcmStream.read(pcmBuffer);
                if (bytesRead <= 0) {
                    break;
                }

                dataLine.write(pcmBuffer, 0, bytesRead);
                FFmpegUtils.updateVisualizer(storage.visualizer, pcmBuffer, bytesRead, audioFormat);
                adjustVolume(dataLine, storage.volume);

                double frameRate = audioFormat.getFrameRate();
                int frameSize = audioFormat.getFrameSize();
                if (frameRate > 0 && frameSize > 0) {
                    playedSeconds += bytesRead / (frameRate * frameSize);
                    storage.totalDuration = Math.round(playedSeconds);
                    storage.playbackProgress = playedSeconds;
                }
            }
        } catch (IOException e) {
            if (!shouldStopPlayback(sessionId)) {
                Client.LOGGER.warn("FFmpeg audio stream failed", e);
            }
        } finally {
            if (dataLine != null) {
                dataLine.close();
            }
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
            feedThread.interrupt();
        }

        IOException error = streamError.get();
        if (error != null && !shouldStopPlayback(sessionId)) {
            throw error;
        }
    }

    private static String describePlaybackError(String error) {
        String lower = error == null ? "" : error.toLowerCase(Locale.ROOT);

        if (lower.contains("confirm your age")
                || lower.contains("age-restricted")
                || lower.contains("age restricted")
                || lower.contains("inappropriate for some users")) {
            return "Song requires age verification";
        }
        if (lower.contains("too many requests")
                || lower.contains("http error 429")
                || lower.contains("http 403")
                || lower.contains("forbidden")) {
            return "Too many requests, try again later";
        }
        if (lower.contains("not a bot") || lower.contains("sign in") || lower.contains("login_required")) {
            return "YouTube blocked this song, try again later";
        }
        if (lower.contains("private video") || lower.contains("this video is private")) {
            return "This song is private";
        }
        if (lower.contains("video unavailable")
                || lower.contains("has been removed")
                || lower.contains("copyright")) {
            return "This song is unavailable";
        }
        if (lower.contains("no stream url") || lower.contains("requested format is not available")) {
            return "No playable audio found";
        }
        return "Could not load this song";
    }

    private static boolean isRetryLaterError(String error) {
        String lower = error == null ? "" : error.toLowerCase(Locale.ROOT);
        return lower.contains("too many requests")
                || lower.contains("http error 429")
                || lower.contains("http 403")
                || lower.contains("forbidden")
                || lower.contains("not a bot")
                || lower.contains("sign in")
                || lower.contains("login_required");
    }

    private boolean isAacDecodeFailure(Throwable error) {
        Throwable current = error;
        while (current != null) {
            String className = current.getClass().getName();
            if ("net.sourceforge.jaad.aac.AACException".equals(className)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private AudioTrack selectAudioTrack(Movie movie, SongData data) throws IOException {
        AudioTrack bestTrack = null;
        int bestTrackSampleRate = -1;

        List<?> tracks = movie.getTracks();
        for (Object track : tracks) {
            boolean isAudioTrack = track instanceof AudioTrack;

            if (!isAudioTrack) {
                continue;
            }

            AudioTrack audioTrack = (AudioTrack) track;
            int sampleRate = audioTrack.getSampleRate();

            if (bestTrack == null || sampleRate > bestTrackSampleRate) {
                bestTrack = audioTrack;
                bestTrackSampleRate = sampleRate;
            }
        }

        if (bestTrack == null) {
            throw new IOException("No audio tracks found for song '" + safeSongTitle(data) + "' (id=" + safeSongId(data) + ")");
        }
        return bestTrack;
    }

    private static String safeSongId(SongData song) {
        return song == null || song.id == null ? "unknown" : song.id;
    }

    private static String safeSongTitle(SongData song) {
        return song == null || song.title == null ? "unknown" : song.title;
    }

    private void adjustVolume(SourceDataLine source, int volume) {
        try {
            FloatControl gain = (FloatControl) source.getControl(FloatControl.Type.MASTER_GAIN);
            BooleanControl muteControl = (BooleanControl) source.getControl(javax.sound.sampled.BooleanControl.Type.MUTE);

            if (volume == 0) {
                muteControl.setValue(true);
            } else {
                muteControl.setValue(false);
                gain.setValue((float) (Math.log((double) volume / 100.0) / Math.log(10.0) * 20.0));
            }
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to adjust volume to {}", volume, e);
        }
    }

    private void processThumbnail(SongData data, int generation) throws IOException {
        if (generation != thumbnailProcessGeneration.get()) {
            return;
        }
        processing = true;
        thumbnailFailed = false;
        thumbnailImage = null;
        scaledThumbnailImage = null;
        String thumbnailUrl = resolveThumbnailUrl(data);
        BufferedImage buffImage = ImageIO.read(new URL(thumbnailUrl));
        if (buffImage == null) {
            thumbnailFailed = true;
            processing = false;
            return;
        }

        BufferedImage source = ImageUtils.toCompatibleImageType(buffImage);
        BufferedImage blurred = ImageUtils.applyBlur(source, 15);
        if (blurred == null) {
            thumbnailFailed = true;
            processing = false;
            return;
        }

        int startY = (int) (blurred.getHeight() * 0.75F);
        int cropHeight = Math.max(1, (int) (blurred.getHeight() * 0.2F));
        BufferedImage blurredStrip = ImageUtils.copySubImageSafe(blurred, 0, startY, blurred.getWidth(), cropHeight);
        if (blurredStrip == null) {
            thumbnailFailed = true;
            processing = false;
            return;
        }
        BufferedImage bannerTexture = ImageUtils.toCompatibleImageType(
                ImageUtils.scaleImage(
                        blurredStrip,
                        (double) BLURRED_BANNER_WIDTH / (double) blurredStrip.getWidth(),
                        (double) BLURRED_BANNER_HEIGHT / (double) blurredStrip.getHeight()
                )
        );
        if (bannerTexture == null) {
            thumbnailFailed = true;
            processing = false;
            return;
        }

        BufferedImage squareThumbnail = ImageUtils.createSquareThumbnail(source, DEFAULT_THUMBNAIL_SIZE);
        if (squareThumbnail == null) {
            thumbnailFailed = true;
            processing = false;
            return;
        }

        thumbnailImage = bannerTexture;
        scaledThumbnailImage = squareThumbnail;
        thumbnailPreparedForSong = data;
        if (generation != thumbnailProcessGeneration.get()) {
            return;
        }
        thumbnailProcessingSongData = null;
    }

    private boolean isSameSong(SongData first, SongData second) {
        return first != null
                && second != null
                && first.id != null
                && first.id.equals(second.id);
    }

    private String resolveThumbnailUrl(SongData data) {
        if (data != null && data.url != null && !data.url.trim().isEmpty()) {
            return data.url;
        }
        return data != null ? data.getThumbnailUrl() : "";
    }

    private void renderBars(List<Double> amplitudes, Texture banner) {
        int hudW = io.github.sst.remake.processor.impl.HudProcessor.hudWidth();
        int hudH = io.github.sst.remake.processor.impl.HudProcessor.hudHeight();
        float maxWidth = 114.0F;
        float width = (float) Math.ceil((float) hudW / maxWidth);
        int barCount = Math.min((int) maxWidth, amplitudes.size());

        if (barCount == 0) {
            return;
        }

        for (int i = 0; i < barCount; i++) {
            float alpha = 1.0F - (float) (i + 1) / maxWidth;
            float heightRatio = (float) hudH / 1080.0F;
            float height = Math.max(0, (float) (Math.sqrt(amplitudes.get(i)) / 12.0) - 5.0F) * heightRatio;
            RenderUtils.drawRoundedRect2(
                    (float) i * width,
                    (float) hudH - height,
                    width,
                    height,
                    ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY_2, 0.2F * alpha)
            );
        }

        StencilUtils.beginStencilWrite();
        try {
            for (int i = 0; i < barCount; i++) {
                float heightRatio = (float) hudH / 1080.0F;
                float height = Math.max(0, (float) (Math.sqrt(amplitudes.get(i)) / 12.0) - 5.0F) * heightRatio;
                RenderUtils.drawRoundedRect2((float) i * width, (float) hudH - height, width, height, ClientColors.LIGHT_GRAY);
            }
            StencilUtils.configureStencilTest();
            if (banner != null) {
                // Use linear filtering on the fullscreen blurred strip to avoid nearest-neighbor artifacts.
                RenderUtils.drawImage(
                        0.0F,
                        0.0F,
                        (float) hudW,
                        (float) hudH,
                        banner,
                        ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.4F),
                        false
                );
            }
        } finally {
            StencilUtils.endStencil();
        }
    }

    private void renderThumbnail(List<Double> amplitudes, Texture cover) {
        int hudH = io.github.sst.remake.processor.impl.HudProcessor.hudHeight();
        double maxAmplitudeOffset = 0.0;
        float maxAmplitudeReference = 4750;

        for (int i = 0; i < Math.min(3, amplitudes.size()); i++) {
            maxAmplitudeOffset = Math.max(maxAmplitudeOffset, Math.sqrt(amplitudes.get(i)) - 1000.0);
        }

        float scale = 1.0F + (float) Math.round((float) (maxAmplitudeOffset / (double) (maxAmplitudeReference - 1000)) * 0.14F * 75.0F) / 75.0F;
        StateManager.pushMatrix();
        StateManager.translated(60.0, hudH - 55, 0.0);
        StateManager.scalef(scale, scale, 0.0F);
        StateManager.translated(-60.0, -(hudH - 55), 0.0);
        RenderUtils.drawImage(10.0F, (float) (hudH - 110), 100.0F, 100.0F, cover);
        RenderUtils.drawRoundedRect(10.0F, (float) (hudH - 110), 100.0F, 100.0F, 14.0F, 0.3F);
        StateManager.popMatrix();
    }

    private void renderSongTitle() {
        if (storage.currentPlayingSongData == null) return;
        int hudH = io.github.sst.remake.processor.impl.HudProcessor.hudHeight();
        String[] titleParts = storage.currentPlayingSongData.title.split(" - ");
        if (titleParts.length <= 1) {
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18_BASIC, 130.0F, (float) (hudH - 70), titleParts[0], ColorHelper.applyAlpha(ClientColors.BLACK, 0.5F));
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, 130.0F, (float) (hudH - 70), titleParts[0], ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.7F));
        } else {
            RenderUtils.drawString(FontUtils.HELVETICA_MEDIUM_20_BASIC, 130.0F, (float) (hudH - 81), titleParts[0], ColorHelper.applyAlpha(ClientColors.BLACK, 0.4F));
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18_BASIC, 130.0F, (float) (hudH - 56), titleParts[1], ColorHelper.applyAlpha(ClientColors.BLACK, 0.5F));
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, 130.0F, (float) (hudH - 56), titleParts[1], ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.7F));
            RenderUtils.drawString(FontUtils.HELVETICA_MEDIUM_20, 130.0F, (float) (hudH - 81), titleParts[0], ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.6F));
        }
    }
}
