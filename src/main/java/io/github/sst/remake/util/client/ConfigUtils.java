package io.github.sst.remake.util.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import io.github.sst.remake.data.profile.Profile;
import io.github.sst.remake.module.ClientPlayMode;
import io.github.sst.remake.util.system.io.FileUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class ConfigUtils {
    public static final File CLIENT_FOLDER = new File("jello-remake");

    public static final File PROFILES_FOLDER = new File(CLIENT_FOLDER, "profiles");
    public static final File BYPASS_PROFILES_FOLDER = new File(CLIENT_FOLDER, "profiles-bypass");
    public static final File WAYPOINTS_FOLDER = new File(CLIENT_FOLDER, "waypoints");
    public static final File MUSIC_FOLDER = new File(CLIENT_FOLDER, "music");
    public static final File BACKGROUNDS_FOLDER = new File(CLIENT_FOLDER, "backgrounds");
    public static final String EXTENSION = ".json";
    public static final String WAYPOINT_EXTENSION = ".jmap";

    public static final String ALTS_FILE = CLIENT_FOLDER + "/alts" + EXTENSION;
    public static final File CONFIG_FILE = new File(CLIENT_FOLDER, "config" + EXTENSION);
    public static final File SCREENS_FILE = new File(CLIENT_FOLDER, "screens" + EXTENSION);
    public static final File WAYPOINTS_FILE = new File(CLIENT_FOLDER, "waypoints" + EXTENSION);

    public static File profilesFolderFor(ClientPlayMode mode) {
        return mode == ClientPlayMode.BYPASS ? BYPASS_PROFILES_FOLDER : PROFILES_FOLDER;
    }

    public static List<Profile> listAllProfiles() {
        return listProfilesForMode(ClientPlayMode.HVH);
    }

    public static List<Profile> listProfilesForMode(ClientPlayMode mode) {
        ClientPlayMode resolvedMode = mode != null ? mode : ClientPlayMode.HVH;
        File folder = profilesFolderFor(resolvedMode);
        List<Profile> profiles = new ArrayList<>();

        if (!folder.exists()) {
            folder.mkdirs();
        }

        File[] files = folder.listFiles();

        if (files == null) {
            Client.LOGGER.error("Failed to read profiles directory: {}", folder.getAbsolutePath());
            return profiles;
        }

        for (File file : files) {
            if (file.isFile() && file.getName().endsWith(EXTENSION)) {
                String name = file.getName().substring(0, file.getName().length() - EXTENSION.length());
                try {
                    JsonObject content = new JsonParser()
                            .parse(FileUtils.readFile(file))
                            .getAsJsonObject();
                    // Reject any profile file tagged for a different mode placed in this folder
                    if (content.has("playMode")
                            && !content.get("playMode").getAsString().equalsIgnoreCase(resolvedMode.name())) {
                        Client.LOGGER.warn("Skipping cross-mode profile '{}' (tagged {}, expected {})",
                                name, content.get("playMode").getAsString(), resolvedMode.name());
                        continue;
                    }
                    profiles.add(new Profile(name, content, resolvedMode));
                } catch (Exception e) {
                    Client.LOGGER.error("Failed to parse profile '{}': {}", file.getName(), e.getMessage());
                }
            }
        }

        return profiles;
    }

    public static boolean deleteProfile(Profile profile) {
        if (profile == null) {
            return false;
        }

        File file = new File(profilesFolderFor(profile.mode), profile.name + EXTENSION);

        if (!file.exists() || !file.isFile()) {
            Client.LOGGER.error("Profile file not found: {}", file.getAbsolutePath());
            return false;
        }

        boolean deleted = file.delete();

        if (!deleted) {
            Client.LOGGER.error("Failed to delete profile: {}", profile.name);
        }

        return deleted;
    }

    public static boolean renameProfile(Profile profile, String newName) {
        if (profile == null || newName == null) {
            return false;
        }

        File folder = profilesFolderFor(profile.mode);
        File oldFile = new File(folder, profile.name + EXTENSION);
        File newFile = new File(folder, newName + EXTENSION);

        if (!oldFile.exists() || !oldFile.isFile()) {
            Client.LOGGER.error("Profile file not found: {}", oldFile.getAbsolutePath());
            return false;
        }

        if (newFile.exists()) {
            Client.LOGGER.error("Profile with name already exists: {}", newName);
            return false;
        }

        boolean renamed = oldFile.renameTo(newFile);

        if (!renamed) {
            Client.LOGGER.error("Failed to rename profile from '{}' to '{}'", profile.name, newName);
        } else {
            profile.name = newName;
        }

        return renamed;
    }
}