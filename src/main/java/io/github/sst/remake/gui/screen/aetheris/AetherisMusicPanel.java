package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.render.MonetModule;
import io.github.sst.remake.processor.impl.MusicProcessor;
import io.github.sst.remake.storage.impl.MusicStorage;
import io.github.sst.remake.util.client.yt.PlaylistData;
import io.github.sst.remake.util.client.yt.SongData;
import io.github.sst.remake.util.http.YoutubeUtils;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.image.ImageUtils;
import io.github.sst.remake.util.render.image.Resources;
import io.github.sst.remake.util.netease.NeteaseDesktop;
import io.github.sst.remake.util.spotify.SpotifyDesktop;
import io.github.sst.remake.util.spotify.SpotifyRemote;
import io.github.sst.remake.util.system.io.audio.SoundUtils;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import org.newdawn.slick.opengl.font.TrueTypeFont;
import org.newdawn.slick.opengl.texture.Texture;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Jello Next (NG) Frosted Acrylic Music Studio tab inside ClickGUI.
 * Wraps the full original Jello Music engine (YouTube playlists, YouTube search, Spotify Desktop remote,
 * spectrum visualizer, volume, repeat, seeking, album artwork) + live NG Monet swatches & synced lyrics.
 */
public final class AetherisMusicPanel {

    public interface HitRegistrar {
        void addClick(float x, float y, float w, float h, Runnable onClick);
        void addDrag(float x, float y, float w, float h, String dragId, float trackX, float trackW);
    }

    private enum SourceTab { YOUTUBE, SPOTIFY, NETEASE }

    private static SourceTab activeSource = SourceTab.YOUTUBE;
    private static int selectedPlaylistIdx = -1; // -1 = Search / Default Playlist
    private static final List<SongData> searchResults = new ArrayList<>();
    private static volatile boolean searching = false;
    private static volatile boolean loadingPlaylist = false;
    private static String lastSearchTerm = "";
    private static String statusNotice = "";
    private static long statusNoticeUntilMs = 0L;

    private static BufferedImage cachedSpotifyImg = null;
    private static Texture cachedSpotifyTex = null;

    // Optional smoke-test preview track (offline live showcase verification)
    private static String smokeTitle = null;
    private static String smokeArtist = null;
    private static BufferedImage smokeCoverImg = null;
    private static Texture smokeCoverTex = null;
    private static long smokeElapsedSec = 0;
    private static long smokeDurationSec = 0;

    private static final String[] REPEAT_LABELS = {"No Repeat", "Repeat All", "Loop Track"};

    private AetherisMusicPanel() {}

    public static void setSmokePreviewTrack(String title, String artist, BufferedImage cover, long elapsedSec, long durationSec) {
        smokeTitle = title;
        smokeArtist = artist;
        smokeElapsedSec = elapsedSec;
        smokeDurationSec = durationSec;
        if (smokeCoverImg != cover) {
            smokeCoverImg = cover;
            if (smokeCoverTex != null) {
                try { smokeCoverTex.release(); } catch (Exception ignored) {}
                smokeCoverTex = null;
            }
        }
    }

    public static void clearSmokePreviewTrack() {
        smokeTitle = null;
        smokeArtist = null;
        smokeCoverImg = null;
        if (smokeCoverTex != null) {
            try { smokeCoverTex.release(); } catch (Exception ignored) {}
            smokeCoverTex = null;
        }
    }

    public static void onSearchSubmit(String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return;
        if (activeSource == SourceTab.SPOTIFY) {
            try {
                Util.getOperatingSystem().open(SpotifyRemote.destination(q, SpotifyDesktop.WINDOWS));
                postNotice("Opened in Spotify");
            } catch (IllegalArgumentException e) {
                postNotice("Invalid Spotify query or link");
            }
            return;
        }
        if (activeSource == SourceTab.NETEASE) {
            try {
                Util.getOperatingSystem().open(NeteaseDesktop.destination(q));
                postNotice("Opened in NetEase Cloud Music");
            } catch (IllegalArgumentException e) {
                postNotice("Invalid NetEase query");
            }
            return;
        }
        selectedPlaylistIdx = -1;
        lastSearchTerm = q;
        searching = true;
        Thread t = new Thread(() -> {
            try {
                SongData[] found = YoutubeUtils.getFromSearch(q);
                synchronized (searchResults) {
                    searchResults.clear();
                    if (found != null) {
                        for (SongData s : found) {
                            if (s != null) searchResults.add(s);
                        }
                    }
                }
            } catch (Exception e) {
                postNotice("YouTube search failed");
            } finally {
                searching = false;
            }
        }, "Jello-NG-YT-Search");
        t.setDaemon(true);
        t.start();
    }

    public static void handleDrag(String dragId, float ratio) {
        float r = MathHelper.clamp(ratio, 0.0F, 1.0F);
        MusicStorage storage = Client.INSTANCE.musicStorage;
        MusicProcessor processor = Client.INSTANCE.musicProcessor;
        if (storage == null || processor == null) return;

        if ("music_volume".equals(dragId)) {
            storage.volume = Math.round(r * 100.0F);
        } else if ("music_seek".equals(dragId)) {
            if ((activeSource == SourceTab.SPOTIFY || activeSource == SourceTab.NETEASE) && processor.spotifySource() != null) {
                SpotifyRemote.Track tr = processor.spotifySource().poll();
                if (tr != null && tr.connected() && tr.seekable() && tr.duration() > 0) {
                    processor.spotifySource().seek(Math.round(r * tr.duration()));
                }
            } else if (storage.duration > 0) {
                processor.seekTo(r * storage.duration);
            }
        }
    }

    public static float render(float x, float y, float fullW, int mx, int my, float alpha, float dt,
                               String searchQuery, HitRegistrar hits) {
        MusicStorage storage = Client.INSTANCE.musicStorage;
        MusicProcessor processor = Client.INSTANCE.musicProcessor;
        if (storage == null || processor == null) return 120.0F;

        if (processor.spotifySource() != null && smokeTitle == null) {
            SourceTab remoteTab = "netease".equals(processor.spotifySource().sourceId())
                    ? SourceTab.NETEASE : SourceTab.SPOTIFY;
            if (activeSource != remoteTab) {
                activeSource = remoteTab;
            }
        }

        LyricsManager.INSTANCE.tick();
        float curY = y;

        // ---------------------------------------------------------------------
        // 1. Top Mode & Status Bar: [YouTube | Spotify | NetEase]   [Spectrum]  [Monet + Swatches]
        // ---------------------------------------------------------------------
        float barH = 34.0F;
        AetherisPalette.drawAcrylicPanel(x, curY, fullW, barH, AetherisPalette.RADIUS_CARD,
                AetherisPalette.surfaceContainer(), 0.72F * alpha, 0, 0.0F, 0.0F, 0.24F * alpha, false);

        float pillX = x + 6.0F;
        float pillY = curY + 5.0F;
        float pillH = 24.0F;

        // Source segmented buttons
        pillX += drawActionPill(pillX, pillY, 68.0F, pillH, "YouTube", activeSource == SourceTab.YOUTUBE, mx, my, alpha, hits, () -> {
            activeSource = SourceTab.YOUTUBE;
            processor.selectSpotify(null);
            SoundUtils.play("clicksound");
        }) + 5.0F;

        pillX += drawActionPill(pillX, pillY, 64.0F, pillH, "Spotify", activeSource == SourceTab.SPOTIFY, mx, my, alpha, hits, () -> {
            activeSource = SourceTab.SPOTIFY;
            processor.selectSpotify(SpotifyDesktop.INSTANCE);
            SoundUtils.play("clicksound");
        }) + 5.0F;

        pillX += drawActionPill(pillX, pillY, 68.0F, pillH, "NetEase", activeSource == SourceTab.NETEASE, mx, my, alpha, hits, () -> {
            activeSource = SourceTab.NETEASE;
            processor.selectSpotify(NeteaseDesktop.INSTANCE);
            SoundUtils.play("clicksound");
        }) + 8.0F;

        // Spectrum toggle pill
        pillX += drawActionPill(pillX, pillY, 70.0F, pillH, "Spectrum", storage.spectrum, mx, my, alpha, hits, () -> {
            storage.spectrum = !storage.spectrum;
            SoundUtils.play("clicksound");
        }) + 6.0F;

        // Monet quick toggle + live NG Monet swatches on the right
        MonetModule monetMod = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(MonetModule.class) : null;
        boolean monetOn = monetMod != null && monetMod.enabled;
        boolean monetLive = MonetModule.isNgMonetActive();
        float monetW = monetLive ? 148.0F : 76.0F;
        float monetX = x + fullW - 6.0F - monetW;

        boolean mHov = mx >= monetX && mx <= monetX + monetW && my >= pillY && my <= pillY + pillH;
        RenderUtils.drawSmoothRoundedRect(monetX, pillY, monetW, pillH, pillH * 0.5F,
                AetherisPalette.lerpRgba(AetherisPalette.surfaceLowest(), AetherisPalette.primary(),
                        monetOn ? 0.24F : (mHov ? 0.10F : 0.0F), (monetOn ? 0.86F : 0.62F) * alpha));
        RenderUtils.drawString(AetherisPalette.labelSm(), monetX + 12.0F, pillY + pillH * 0.5F,
                monetOn ? "Monet" : "Monet Off",
                AetherisPalette.rgba(monetOn ? AetherisPalette.ON_SURFACE : AetherisPalette.ON_SURFACE_VARIANT, alpha),
                FontAlignment.LEFT, FontAlignment.CENTER);
        if (monetLive) {
            int[] sw = AetherisPalette.presetSwatches();
            float sx = monetX + 62.0F;
            for (int i = 0; i < Math.min(5, sw.length); i++) {
                RenderUtils.drawSmoothRoundedRect(sx + i * 15.0F, pillY + 6.0F, 12.0F, 12.0F, 6.0F,
                        AetherisPalette.rgba(sw[i], alpha));
            }
        }
        if (monetMod != null) {
            hits.addClick(monetX, pillY, monetW, pillH, () -> {
                monetMod.toggle();
                SoundUtils.play("clicksound");
            });
        }

        curY += barH + 14.0F;

        // ---------------------------------------------------------------------
        // 2. Hero Now Playing Card (Artwork + Title/Lyrics + Smoke Progress + Transport + Volume)
        // ---------------------------------------------------------------------
        float heroH = 148.0F;
        AetherisPalette.drawAcrylicPanel(x, curY, fullW, heroH, AetherisPalette.RADIUS_CARD,
                AetherisPalette.surfaceContainer(), 0.78F * alpha, 0, 0.0F, 0.0F, 0.30F * alpha, false);

        // Resolve live track info across YouTube / Spotify / NetEase / Smoke preview
        SpotifyRemote remote = processor.spotifySource();
        boolean isRemoteTab = (activeSource == SourceTab.SPOTIFY || activeSource == SourceTab.NETEASE);
        SpotifyRemote.Track spTrack = (isRemoteTab && remote != null) ? remote.poll() : null;
        String remoteAppName = (activeSource == SourceTab.NETEASE) ? "NetEase Cloud Music" : "Spotify Desktop";

        String title;
        String subtitle;
        boolean playing;
        long elapsedSec;
        long totalSec;
        Texture coverTex = null;

        if (smokeTitle != null) {
            title = smokeTitle;
            subtitle = smokeArtist != null ? smokeArtist : "Kessoku Band · Monet Sync";
            playing = true;
            elapsedSec = smokeElapsedSec;
            totalSec = Math.max(1L, smokeDurationSec);
            coverTex = ensureSmokeCoverTex();
        } else if (isRemoteTab && spTrack != null) {
            if (spTrack.connected() && spTrack.title() != null && !spTrack.title().isBlank()) {
                title = spTrack.title();
                subtitle = (spTrack.artist() != null && !spTrack.artist().isBlank())
                        ? spTrack.artist() + (spTrack.album() != null && !spTrack.album().isBlank() ? " · " + spTrack.album() : "")
                        : remoteAppName;
                playing = spTrack.playing();
                elapsedSec = Math.max(0L, remote.livePositionMs() / 1000L);
                totalSec = Math.max(0L, spTrack.duration() / 1000L);
                coverTex = resolveSpotifyCoverTexture(spTrack.cover());
            } else {
                title = remoteAppName;
                subtitle = switch (spTrack.status()) {
                    case STARTING -> "Connecting to " + remoteAppName + "…";
                    case IDLE -> (activeSource == SourceTab.NETEASE)
                            ? "Open NetEase Cloud Music (网易云音乐) and play a track to sync"
                            : "Open Spotify and play a track to sync";
                    case UNSUPPORTED -> "Desktop media sync unavailable on this OS";
                    default -> "Waiting for " + remoteAppName + " playback…";
                };
                playing = false;
                elapsedSec = 0;
                totalSec = 0;
            }
        } else {
            SongData song = storage.currentPlayingSongData;
            if (song != null && song.title != null && !song.title.isBlank()) {
                title = song.title;
                subtitle = storage.playing ? "YouTube Audio · Playing" : "YouTube Audio · Paused";
                playing = storage.playing;
                elapsedSec = Math.max(0L, storage.totalDuration);
                totalSec = Math.max(0L, storage.duration);
                coverTex = storage.notification != null ? storage.notification : Resources.ARTWORK;
            } else {
                title = "Nothing Playing";
                subtitle = "Pick a playlist below or search YouTube above";
                playing = false;
                elapsedSec = 0;
                totalSec = 0;
                coverTex = Resources.ARTWORK;
            }
        }

        // Left: 112x112 rounded album cover with soft Monet glow
        float coverSize = 112.0F;
        float coverX = x + 18.0F;
        float coverY = curY + (heroH - coverSize) * 0.5F;
        AetherisDynamicIsland.drawStandaloneRadialGlow(
                coverX + coverSize * 0.5F, coverY + coverSize * 0.5F, 72.0F, 72.0F,
                ((AetherisPalette.primary() >> 16) & 0xFF) / 255.0F,
                ((AetherisPalette.primary() >> 8) & 0xFF) / 255.0F,
                (AetherisPalette.primary() & 0xFF) / 255.0F,
                0.24F * alpha
        );
        if (coverTex != null) {
            RenderUtils.beginRoundedStencil(coverX, coverY, coverSize, coverSize, AetherisPalette.RADIUS_CARD);
            try {
                RenderUtils.drawImage(coverX, coverY, coverSize, coverSize, coverTex,
                        AetherisPalette.rgba(0xFFFFFF, alpha), false);
            } finally {
                RenderUtils.endRoundedStencil();
            }
        } else {
            AetherisPalette.drawSmokePill(coverX, coverY, coverSize, coverSize, AetherisPalette.RADIUS_CARD, 0, 0.85F * alpha, 1.4F);
        }

        // Right column of Hero card
        float infoX = coverX + coverSize + 18.0F;
        float infoW = (x + fullW - 18.0F) - infoX;

        // Track title (hybrid ASCII+CJK bold)
        String trimmedTitle = ellipsizeHybrid(AetherisPalette.headlineMd(), title, infoW - 6.0F);
        AetherisCustomHudExtras.drawHybrid(AetherisPalette.headlineMd(), infoX, curY + 28.0F, trimmedTitle, AetherisPalette.ON_SURFACE, alpha);

        // Artist / status subtitle
        String trimmedSub = ellipsizeHybrid(AetherisPalette.labelSm(), subtitle, infoW - 6.0F);
        AetherisCustomHudExtras.drawHybrid(AetherisPalette.labelSm(), infoX, curY + 47.0F, trimmedSub, AetherisPalette.ON_SURFACE_VARIANT, 0.88F * alpha);

        // Live synced lyric line preview (when available) — crisp vector note icon (never missing-glyph box!)
        String lyricNow = LyricsManager.INSTANCE.currentLyricLine();
        if (!lyricNow.isBlank()) {
            int noteCol = AetherisPalette.rgba(AetherisPalette.primary(), alpha);
            drawMiniMusicNote(infoX + 5.0F, curY + 67.0F, noteCol);
            String trimmedLyric = ellipsizeHybrid(AetherisPalette.chatBold(), lyricNow, infoW - 22.0F);
            AetherisCustomHudExtras.drawHybrid(AetherisPalette.chatBold(), infoX + 16.0F, curY + 67.0F, trimmedLyric, AetherisPalette.primary(), alpha);
        } else if (System.currentTimeMillis() < statusNoticeUntilMs && !statusNotice.isEmpty()) {
            RenderUtils.drawString(AetherisPalette.labelSm(), infoX, curY + 67.0F, statusNotice,
                    AetherisPalette.rgba(AetherisPalette.primary(), alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        }

        // Dynamic Smoke Progress Scrubber Bar
        float progY = curY + 88.0F;
        float progH = 7.0F;
        float progress = totalSec > 0 ? MathHelper.clamp((float) elapsedSec / (float) totalSec, 0.0F, 1.0F) : 0.0F;
        RenderUtils.drawSmoothRoundedRect(infoX, progY, infoW, progH, progH * 0.5F,
                AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.78F * alpha));
        if (progress > 0.005F) {
            float fillW = Math.max(progH, infoW * progress);
            AetherisPalette.drawSmokePill(infoX, progY, fillW, progH, progH * 0.5F, 0, 0.96F * alpha, 1.9F);
        }
        hits.addDrag(infoX - 4.0F, progY - 7.0F, infoW + 8.0F, progH + 14.0F, "music_seek", infoX, infoW);

        // Elapsed / Total timestamps
        RenderUtils.drawString(AetherisPalette.monoSm(), infoX, progY + 15.0F, formatTime(elapsedSec),
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.84F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.monoSm(), infoX + infoW, progY + 15.0F, formatTime(totalSec),
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.84F * alpha), FontAlignment.RIGHT, FontAlignment.CENTER);

        // Transport Controls Row: [Repeat]   [Prev] [Play/Pause Smoke] [Next]   [Volume Slider]
        float ctrlY = curY + 114.0F;
        float ctrlH = 26.0F;
        float ctrlMidY = ctrlY + ctrlH * 0.5F;

        if (activeSource == SourceTab.YOUTUBE) {
            String repLabel = REPEAT_LABELS[MathHelper.clamp(storage.repeat, 0, 2)];
            drawActionPill(infoX, ctrlY + 2.0F, 76.0F, 22.0F, repLabel, storage.repeat != 0, mx, my, alpha, hits, () -> {
                storage.repeat = (storage.repeat + 1) % 3;
                SoundUtils.play("clicksound");
            });
        }

        float centerCtrlX = infoX + infoW * 0.44F;
        // Prev button
        drawTransportCircle(centerCtrlX - 38.0F, ctrlMidY, 24.0F, false, mx, my, alpha, hits, () -> {
            if (isRemoteTab && remote != null) remote.send(SpotifyRemote.Action.PREVIOUS);
            else processor.playPrevious();
            SoundUtils.play("clicksound");
        });
        drawPrevIcon(centerCtrlX - 38.0F, ctrlMidY, AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha));

        // Main Play/Pause dynamic smoke circle
        drawTransportCircle(centerCtrlX, ctrlMidY, 28.0F, true, mx, my, alpha, hits, () -> {
            if (isRemoteTab && remote != null) {
                if (!playing && storage.playing) processor.setPlaying(false);
                remote.send(playing ? SpotifyRemote.Action.PAUSE : SpotifyRemote.Action.PLAY);
            } else {
                processor.setPlaying(!storage.playing);
            }
            SoundUtils.play("clicksound");
        });
        if (playing) {
            drawPauseIcon(centerCtrlX, ctrlMidY, AetherisPalette.rgba(0xFFFFFF, alpha));
        } else {
            drawPlayIcon(centerCtrlX + 1.0F, ctrlMidY, AetherisPalette.rgba(0xFFFFFF, alpha));
        }

        // Next button
        drawTransportCircle(centerCtrlX + 38.0F, ctrlMidY, 24.0F, false, mx, my, alpha, hits, () -> {
            if (isRemoteTab && remote != null) remote.send(SpotifyRemote.Action.NEXT);
            else processor.playNext();
            SoundUtils.play("clicksound");
        });
        drawNextIcon(centerCtrlX + 38.0F, ctrlMidY, AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha));

        // Right side: Volume slider (YouTube) or mini spectrum bars
        float rightAreaX = centerCtrlX + 68.0F;
        float rightAreaW = (infoX + infoW) - rightAreaX;
        if (activeSource == SourceTab.YOUTUBE && rightAreaW >= 82.0F) {
            RenderUtils.drawString(AetherisPalette.monoSm(), rightAreaX, ctrlMidY, "Vol " + storage.volume + "%",
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.86F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);
            float volX = rightAreaX + 54.0F;
            float volW = Math.max(40.0F, (infoX + infoW) - volX);
            float volRatio = MathHelper.clamp(storage.volume / 100.0F, 0.0F, 1.0F);
            RenderUtils.drawSmoothRoundedRect(volX, ctrlMidY - 2.5F, volW, 5.0F, 2.5F,
                    AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.78F * alpha));
            if (volRatio > 0.01F) {
                AetherisPalette.drawSmokePill(volX, ctrlMidY - 2.5F, Math.max(5.0F, volW * volRatio), 5.0F, 2.5F, 0, 0.94F * alpha, 2.7F);
            }
            hits.addDrag(volX - 4.0F, ctrlMidY - 10.0F, volW + 8.0F, 20.0F, "music_volume", volX, volW);
        } else {
            // Subtle live spectrum equalizer preview
            List<Double> amps = processor.visualAmplitudes();
            int bars = 12;
            float bGap = 3.0F;
            float bw = Math.min(5.0F, (rightAreaW - bGap * (bars - 1)) / bars);
            float startBx = infoX + infoW - bars * (bw + bGap);
            float time = (System.nanoTime() % 1_000_000_000_000L) / 1_000_000_000.0F;
            for (int i = 0; i < bars; i++) {
                float hNorm = 0.20F;
                if (amps != null && i < amps.size()) {
                    hNorm = MathHelper.clamp((float) (amps.get(i) / 45.0), 0.14F, 1.0F);
                } else if (playing) {
                    hNorm = 0.25F + 0.55F * (0.5F + 0.5F * (float) Math.sin(time * 5.2F + i * 0.75F));
                }
                float bh = 4.0F + 16.0F * hNorm;
                RenderUtils.drawSmoothRoundedRect(startBx + i * (bw + bGap), ctrlMidY + 10.0F - bh, bw, bh, bw * 0.5F,
                        AetherisPalette.rgba(AetherisPalette.primary(), 0.78F * alpha));
            }
        }

        curY += heroH + 14.0F;

        // ---------------------------------------------------------------------
        // 3. Playlists & Track Browser (YouTube) OR Spotify / NetEase Controls Card
        // ---------------------------------------------------------------------
        if (activeSource == SourceTab.NETEASE) {
            float cardH = 126.0F;
            AetherisPalette.drawAcrylicPanel(x, curY, fullW, cardH, AetherisPalette.RADIUS_CARD,
                    AetherisPalette.surfaceContainer(), 0.74F * alpha, 0, 0.0F, 0.0F, 0.24F * alpha, false);
            RenderUtils.drawString(AetherisPalette.titleSm(), x + 18.0F, curY + 24.0F, "NetEase Cloud Music Hook",
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
            RenderUtils.drawString(AetherisPalette.bodyMd(), x + 18.0F, curY + 48.0F,
                    "Auto-hooks cloudmusic.exe via Windows SMTC + local history for live cover art & word-by-word (YRC) lyrics.",
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.86F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);
            RenderUtils.drawString(AetherisPalette.labelSm(), x + 18.0F, curY + 70.0F,
                    "Word-by-word luminance + subtle wave lift & NG Monet album-color sync activate automatically while playing.",
                    AetherisPalette.rgba(AetherisPalette.primary(), 0.90F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);

            String btnLabel = (searchQuery != null && !searchQuery.isBlank()) ? "Search \"" + searchQuery.trim() + "\" on NetEase" : "Launch NetEase Cloud Music";
            float openW = Math.min(248.0F, AetherisPalette.labelLg().getWidth(btnLabel) + 32.0F);
            drawActionPill(x + 18.0F, curY + 88.0F, openW, 26.0F, btnLabel, true, mx, my, alpha, hits, () -> {
                onSearchSubmit(searchQuery == null || searchQuery.isBlank() ? "" : searchQuery);
                if (searchQuery == null || searchQuery.isBlank()) {
                    try {
                        Util.getOperatingSystem().open(NeteaseDesktop.destination(""));
                    } catch (Exception ignored) {}
                }
                SoundUtils.play("clicksound");
            });
            return (curY + cardH) - y;
        }

        if (activeSource == SourceTab.SPOTIFY) {
            float cardH = 126.0F;
            AetherisPalette.drawAcrylicPanel(x, curY, fullW, cardH, AetherisPalette.RADIUS_CARD,
                    AetherisPalette.surfaceContainer(), 0.74F * alpha, 0, 0.0F, 0.0F, 0.24F * alpha, false);
            RenderUtils.drawString(AetherisPalette.titleSm(), x + 18.0F, curY + 24.0F, "Spotify Desktop Sync",
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
            RenderUtils.drawString(AetherisPalette.bodyMd(), x + 18.0F, curY + 48.0F,
                    "Type a track, artist, or Spotify link into the top search bar and press Enter to open it in Spotify.",
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.86F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);
            RenderUtils.drawString(AetherisPalette.labelSm(), x + 18.0F, curY + 70.0F,
                    "Album art automatically drives NG Monet smoke bars, ClickGUI surfaces, Dynamic Island & World Render.",
                    AetherisPalette.rgba(AetherisPalette.primary(), 0.90F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);

            String btnLabel = (searchQuery != null && !searchQuery.isBlank()) ? "Open \"" + searchQuery.trim() + "\" in Spotify" : "Launch Spotify Desktop";
            float openW = Math.min(240.0F, AetherisPalette.labelLg().getWidth(btnLabel) + 32.0F);
            drawActionPill(x + 18.0F, curY + 88.0F, openW, 26.0F, btnLabel, true, mx, my, alpha, hits, () -> {
                onSearchSubmit(searchQuery == null || searchQuery.isBlank() ? "" : searchQuery);
                if (searchQuery == null || searchQuery.isBlank()) {
                    try {
                        Util.getOperatingSystem().open(SpotifyRemote.destination("", SpotifyDesktop.WINDOWS));
                    } catch (Exception ignored) {}
                }
                SoundUtils.play("clicksound");
            });
            return (curY + cardH) - y;
        }

        // YouTube Playlists pill wrap row
        List<PlaylistData> playlists = storage.playlists != null ? storage.playlists : List.of();
        float plCardPad = 14.0F;
        float px = x + plCardPad;
        float py = curY + plCardPad;
        float chipH = 24.0F;
        float chipGap = 6.0F;

        // First compute total height of playlist chips
        float chipCursorX = px;
        float chipCursorY = py;
        int totalChips = 1 + playlists.size();
        for (int i = 0; i < totalChips; i++) {
            String name = (i == 0) ? "Search" : playlists.get(i - 1).name;
            float cw = Math.max(58.0F, AetherisPalette.labelSm().getWidth(name) + 22.0F);
            if (chipCursorX + cw > x + fullW - plCardPad && chipCursorX > px) {
                chipCursorX = px;
                chipCursorY += chipH + chipGap;
            }
            chipCursorX += cw + chipGap;
        }
        float playlistBarH = (chipCursorY + chipH + plCardPad) - curY;

        AetherisPalette.drawAcrylicPanel(x, curY, fullW, playlistBarH, AetherisPalette.RADIUS_CARD,
                AetherisPalette.surfaceContainer(), 0.72F * alpha, 0, 0.0F, 0.0F, 0.22F * alpha, false);

        chipCursorX = px;
        chipCursorY = py;
        for (int i = 0; i < totalChips; i++) {
            final int plIdx = i - 1;
            String name = (i == 0) ? "Search" : playlists.get(plIdx).name;
            float cw = Math.max(58.0F, AetherisPalette.labelSm().getWidth(name) + 22.0F);
            if (chipCursorX + cw > x + fullW - plCardPad && chipCursorX > px) {
                chipCursorX = px;
                chipCursorY += chipH + chipGap;
            }
            boolean sel = (selectedPlaylistIdx == plIdx);
            drawActionPill(chipCursorX, chipCursorY, cw, chipH, name, sel, mx, my, alpha, hits, () -> {
                selectedPlaylistIdx = plIdx;
                if (plIdx >= 0 && plIdx < playlists.size()) {
                    PlaylistData pl = playlists.get(plIdx);
                    if (!pl.updated && pl.songs.isEmpty()) {
                        loadingPlaylist = true;
                        Thread t = new Thread(() -> {
                            try {
                                pl.refresh();
                                pl.updated = true;
                            } catch (Exception ignored) {
                            } finally {
                                loadingPlaylist = false;
                            }
                        }, "Jello-NG-Playlist-" + pl.name);
                        t.setDaemon(true);
                        t.start();
                    }
                }
                SoundUtils.play("clicksound");
            });
            chipCursorX += cw + chipGap;
        }
        curY += playlistBarH + 14.0F;

        // Track list card
        List<SongData> displayedSongs;
        PlaylistData playSourcePlaylist;
        String listHeader;
        if (selectedPlaylistIdx >= 0 && selectedPlaylistIdx < playlists.size()) {
            PlaylistData pl = playlists.get(selectedPlaylistIdx);
            displayedSongs = new ArrayList<>(pl.songs);
            playSourcePlaylist = pl;
            listHeader = pl.name + (loadingPlaylist && displayedSongs.isEmpty() ? "  ·  Loading…" : "  ·  " + displayedSongs.size() + " tracks");
        } else {
            synchronized (searchResults) {
                displayedSongs = new ArrayList<>(searchResults);
            }
            playSourcePlaylist = null;
            if (searching) {
                listHeader = "Searching YouTube for \"" + lastSearchTerm + "\"…";
            } else if (!displayedSongs.isEmpty()) {
                listHeader = "Search Results  ·  " + displayedSongs.size() + " tracks";
            } else {
                listHeader = "YouTube Search  ·  Type in top search bar & press Enter, or pick a playlist above";
            }
        }

        float rowH = 34.0F;
        float rowGap = 6.0F;
        int visibleCount = Math.min(20, displayedSongs.size());
        float listH = 44.0F + Math.max(1, visibleCount) * (rowH + rowGap) + 12.0F;

        AetherisPalette.drawAcrylicPanel(x, curY, fullW, listH, AetherisPalette.RADIUS_CARD,
                AetherisPalette.surfaceContainer(), 0.72F * alpha, 0, 0.0F, 0.0F, 0.22F * alpha, false);
        RenderUtils.drawString(AetherisPalette.labelLg(), x + 16.0F, curY + 22.0F, listHeader,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, 0.94F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        float ry = curY + 40.0F;
        if (displayedSongs.isEmpty()) {
            String emptyHint = (selectedPlaylistIdx >= 0)
                    ? (loadingPlaylist ? "Fetching playlist tracks from YouTube…" : "No tracks found in this playlist.")
                    : "Click a channel playlist above (e.g. Trap Nation / NCS) or search any song above.";
            RenderUtils.drawString(AetherisPalette.bodyMd(), x + 16.0F, ry + 14.0F, emptyHint,
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.78F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        } else {
            SongData playingSong = storage.currentPlayingSongData;
            for (int i = 0; i < visibleCount; i++) {
                SongData song = displayedSongs.get(i);
                float rx = x + 12.0F;
                float rw = fullW - 24.0F;
                boolean isNow = playingSong != null && song.id != null && song.id.equals(playingSong.id);
                boolean hov = mx >= rx && mx <= rx + rw && my >= ry && my <= ry + rowH;

                int rowBg = isNow
                        ? AetherisPalette.lerpRgba(AetherisPalette.surfaceLowest(), AetherisPalette.primary(), 0.22F, 0.82F * alpha)
                        : AetherisPalette.rgba(AetherisPalette.surfaceLowest(), (hov ? 0.68F : 0.44F) * alpha);
                RenderUtils.drawSmoothRoundedRect(rx, ry, rw, rowH, AetherisPalette.RADIUS_SM, rowBg);

                if (isNow) {
                    AetherisPalette.drawSmokePill(rx + 8.0F, ry + 11.0F, 12.0F, 12.0F, 6.0F, 0, 0.96F * alpha, 1.2F + i);
                } else {
                    RenderUtils.drawString(AetherisPalette.monoSm(), rx + 14.0F, ry + rowH * 0.5F,
                            String.format(Locale.US, "%02d", i + 1),
                            AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.72F * alpha),
                            FontAlignment.CENTER, FontAlignment.CENTER);
                }

                String st = ellipsizeHybrid(AetherisPalette.bodyMd(), song.title == null ? "Untitled" : song.title, rw - 48.0F);
                AetherisCustomHudExtras.drawHybrid(AetherisPalette.bodyMd(), rx + 30.0F, ry + rowH * 0.5F,
                        st, isNow ? AetherisPalette.ON_SURFACE : 0xDCE1EB, alpha);

                final PlaylistData targetPl = playSourcePlaylist;
                final SongData targetSong = song;
                hits.addClick(rx, ry, rw, rowH, () -> {
                    processor.selectSpotify(null);
                    processor.play(targetPl, targetSong);
                    SoundUtils.play("clicksound");
                });

                ry += rowH + rowGap;
            }
        }

        return (curY + listH) - y;
    }

    private static float drawActionPill(float x, float y, float w, float h, String label, boolean active,
                                        int mx, int my, float alpha, HitRegistrar hits, Runnable onClick) {
        boolean hov = mx >= x && mx <= x + w && my >= y && my <= y + h;
        if (active) {
            RenderUtils.drawSmoothRoundedRect(x, y, w, h, h * 0.5F,
                    AetherisPalette.lerpRgba(AetherisPalette.surfaceLowest(), AetherisPalette.primary(), 0.28F, 0.88F * alpha));
        } else {
            RenderUtils.drawSmoothRoundedRect(x, y, w, h, h * 0.5F,
                    AetherisPalette.rgba(AetherisPalette.surfaceLowest(), (hov ? 0.74F : 0.52F) * alpha));
        }
        RenderUtils.drawString(AetherisPalette.labelSm(), x + w * 0.5F, y + h * 0.5F, label,
                AetherisPalette.rgba(active ? AetherisPalette.ON_SURFACE : AetherisPalette.ON_SURFACE_VARIANT, alpha),
                FontAlignment.CENTER, FontAlignment.CENTER);
        hits.addClick(x, y, w, h, onClick);
        return w;
    }

    private static void drawTransportCircle(float cx, float cy, float size, boolean primarySmoke,
                                            int mx, int my, float alpha, HitRegistrar hits, Runnable onClick) {
        float x = cx - size * 0.5F;
        float y = cy - size * 0.5F;
        boolean hov = mx >= x && mx <= x + size && my >= y && my <= y + size;
        if (primarySmoke) {
            AetherisPalette.drawSmokePill(x, y, size, size, size * 0.5F, 0, (hov ? 1.0F : 0.92F) * alpha, 2.2F);
        } else {
            RenderUtils.drawSmoothRoundedRect(x, y, size, size, size * 0.5F,
                    AetherisPalette.rgba(AetherisPalette.surfaceLowest(), (hov ? 0.82F : 0.56F) * alpha));
        }
        hits.addClick(x, y, size, size, onClick);
    }

    private static void drawPlayIcon(float cx, float cy, int color) {
        AetherisPalette.drawVectorStroke(new float[]{cx - 3.5F, cy - 4.8F, cx + 4.5F, cy, cx - 3.5F, cy + 4.8F}, true, 1.8F, color);
    }

    private static void drawPauseIcon(float cx, float cy, int color) {
        RenderUtils.drawSmoothRoundedRect(cx - 4.2F, cy - 4.8F, 3.0F, 9.6F, 1.2F, color);
        RenderUtils.drawSmoothRoundedRect(cx + 1.2F, cy - 4.8F, 3.0F, 9.6F, 1.2F, color);
    }

    private static void drawPrevIcon(float cx, float cy, int color) {
        RenderUtils.drawRect(cx - 4.5F, cy - 4.2F, 1.6F, 8.4F, color);
        AetherisPalette.drawVectorStroke(new float[]{cx + 3.5F, cy - 4.2F, cx - 2.0F, cy, cx + 3.5F, cy + 4.2F}, false, 1.5F, color);
    }

    private static void drawNextIcon(float cx, float cy, int color) {
        RenderUtils.drawRect(cx + 2.9F, cy - 4.2F, 1.6F, 8.4F, color);
        AetherisPalette.drawVectorStroke(new float[]{cx - 3.5F, cy - 4.2F, cx + 2.0F, cy, cx - 3.5F, cy + 4.2F}, false, 1.5F, color);
    }

    private static void drawMiniMusicNote(float cx, float cy, int color) {
        RenderUtils.drawSmoothRoundedRect(cx - 4.0F, cy + 1.5F, 3.6F, 2.8F, 1.4F, color);
        RenderUtils.drawSmoothRoundedRect(cx + 0.8F, cy + 0.4F, 3.6F, 2.8F, 1.4F, color);
        RenderUtils.drawRect(cx - 1.2F, cy - 4.6F, 1.3F, 6.8F, color);
        RenderUtils.drawRect(cx + 3.4F, cy - 5.6F, 1.3F, 6.8F, color);
        RenderUtils.drawRect(cx - 1.2F, cy - 5.4F, 5.9F, 1.7F, color);
    }

    private static Texture resolveSpotifyCoverTexture(BufferedImage img) {
        if (img == cachedSpotifyImg && cachedSpotifyTex != null) return cachedSpotifyTex;
        cachedSpotifyImg = img;
        if (cachedSpotifyTex != null) {
            try { cachedSpotifyTex.release(); } catch (Exception ignored) {}
            cachedSpotifyTex = null;
        }
        if (img != null) {
            try {
                RenderUtils.resetGlUnpackState();
                cachedSpotifyTex = ImageUtils.createTexture("ng-spotify-cover-" + System.nanoTime(), ImageUtils.toCompatibleImageType(img));
            } catch (Exception ignored) {}
        }
        return cachedSpotifyTex;
    }

    private static Texture ensureSmokeCoverTex() {
        if (smokeCoverTex != null) return smokeCoverTex;
        if (smokeCoverImg != null) {
            try {
                RenderUtils.resetGlUnpackState();
                smokeCoverTex = ImageUtils.createTexture("ng-smoke-cover-" + System.nanoTime(), ImageUtils.toCompatibleImageType(smokeCoverImg));
            } catch (Exception ignored) {}
        }
        return smokeCoverTex;
    }

    private static String formatTime(long totalSec) {
        long s = Math.max(0L, totalSec);
        return String.format(Locale.US, "%d:%02d", s / 60L, s % 60L);
    }

    private static void postNotice(String text) {
        statusNotice = text;
        statusNoticeUntilMs = System.currentTimeMillis() + 3500L;
    }

    private static String ellipsizeHybrid(TrueTypeFont font, String text, float maxW) {
        if (text == null || text.isEmpty()) return "";
        if (AetherisCustomHudExtras.measureHybrid(font, text) <= maxW) return text;
        String ell = "…";
        float ellW = AetherisCustomHudExtras.measureHybrid(font, ell);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int cc = Character.charCount(cp);
            String cand = sb + new String(Character.toChars(cp));
            if (AetherisCustomHudExtras.measureHybrid(font, cand) + ellW > maxW) break;
            sb.appendCodePoint(cp);
            i += cc;
        }
        return sb.toString().trim() + ell;
    }
}
