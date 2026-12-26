package io.github.sst.remake.util.http;

import io.github.sst.remake.util.client.yt.SongData;

public class YoutubePlaylistVerify {
    public static void main(String[] args) {
        boolean ok = true;

        System.out.println("=== Playlist ===");
        SongData[] playlist = YoutubeUtils.getFromPlaylist("PLRBp0Fe2Gpgm_u2w2a2isHw29SugZ34cD");
        System.out.println("Found " + playlist.length + " songs");
        for (int i = 0; i < Math.min(3, playlist.length); i++) {
            System.out.println(" - " + playlist[i].id + " | " + playlist[i].title);
        }
        ok &= playlist.length > 0;

        System.out.println("=== Channel ===");
        SongData[] channel = YoutubeUtils.getFromChannel("NoCopyrightSounds");
        System.out.println("Found " + channel.length + " songs");
        for (int i = 0; i < Math.min(3, channel.length); i++) {
            System.out.println(" - " + channel[i].id + " | " + channel[i].title);
        }
        ok &= channel.length > 0;

        System.out.println("=== Search ===");
        SongData[] search = YoutubeUtils.getFromSearch("ncs cartoon on & on");
        System.out.println("Found " + search.length + " songs");
        for (int i = 0; i < Math.min(3, search.length); i++) {
            System.out.println(" - " + search[i].id + " | " + search[i].title);
        }
        ok &= search.length > 0;

        if (!ok) {
            System.exit(1);
        }
    }
}
