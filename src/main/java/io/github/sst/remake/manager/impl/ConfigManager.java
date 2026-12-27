package io.github.sst.remake.manager.impl;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import io.github.sst.remake.data.profile.Profile;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.manager.Manager;
import io.github.sst.remake.module.ClientPlayMode;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.client.ClientVisualTheme;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.system.io.FileUtils;
import io.github.sst.remake.util.system.io.GsonUtils;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

public final class ConfigManager extends Manager implements IMinecraft {
    private List<Profile> hvhProfiles;
    private List<Profile> bypassProfiles;
    public List<Profile> profiles;
    public Profile currentProfile;

    public boolean guiBlur = true;
    public boolean hqBlur = true;
    public ClientVisualTheme visualTheme = ClientVisualTheme.JELLO;
    public io.github.sst.remake.gui.screen.aetheris.ClientColorPalette colorPalette =
            io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.MIST_SLATE;
    public String nextMenuBackground = "preset:bocchi_pink";

    public JsonObject screenConfig;
    private boolean hasLoadedScreens = false;

    @Override
    public void init() {
        screenConfig = new JsonObject();

        if (!ConfigUtils.CLIENT_FOLDER.exists()) {
            ConfigUtils.CLIENT_FOLDER.mkdirs();
        }

        if (!ConfigUtils.PROFILES_FOLDER.exists()) {
            ConfigUtils.PROFILES_FOLDER.mkdirs();
        }

        if (!ConfigUtils.BYPASS_PROFILES_FOLDER.exists()) {
            ConfigUtils.BYPASS_PROFILES_FOLDER.mkdirs();
        }

        hvhProfiles = ConfigUtils.listProfilesForMode(ClientPlayMode.HVH);
        bypassProfiles = ConfigUtils.listProfilesForMode(ClientPlayMode.BYPASS);
        profiles = profilesForMode(Client.INSTANCE.moduleManager.getActiveMode());
        loadClientConfig();
        Client.INSTANCE.accountStorage.loadAlts();
        loadProfile(Boolean.getBoolean("jello.monetGarden") && doesProfileExist("Monet Garden")
                ? "Monet Garden" : Client.INSTANCE.moduleManager.getActiveMode().defaultProfileName);
        loadScreenConfig();
    }

    @Override
    public void shutdown() {
        saveClientConfig();

        ClientPlayMode activeMode = Client.INSTANCE.moduleManager.getActiveMode();
        if (currentProfile != null && currentProfile.mode == activeMode) {
            saveProfile(currentProfile, false);
        } else {
            saveProfile(new Profile(activeMode.defaultProfileName, Client.INSTANCE.moduleManager.getJson(), activeMode), false);
        }

        Client.INSTANCE.accountStorage.saveAlts();
        saveScreenConfig(true);
    }

    private List<Profile> profilesForMode(ClientPlayMode mode) {
        return mode == ClientPlayMode.BYPASS ? bypassProfiles : hvhProfiles;
    }

    public void renameProfile(Profile from, String to) {
        String oldName = from.name;
        if (ConfigUtils.renameProfile(from, to)) {
            Client.LOGGER.info("Renamed profile '{}' to '{}'", oldName, to);
        }
    }

    public void deleteProfile(Profile profile) {
        if (profile == null) return;
        List<Profile> bucket = profilesForMode(profile.mode);
        if (bucket.contains(profile)) {
            bucket.remove(profile);
            if (ConfigUtils.deleteProfile(profile)) {
                if (currentProfile == profile) {
                    currentProfile = null;
                }
                loadProfile(Client.INSTANCE.moduleManager.getActiveMode().defaultProfileName);
            }
            Client.LOGGER.info("Removed & deleted {} profile '{}'", profile.mode.displayName, profile.name);
        } else {
            Client.LOGGER.info("Profile '{}' doesn't exist anymore", profile.name);
        }
    }

    public void loadModeDefaultProfile(ClientPlayMode mode) {
        ClientPlayMode targetMode = mode != null ? mode : ClientPlayMode.HVH;
        this.profiles = profilesForMode(targetMode);
        String profileName = targetMode.defaultProfileName;
        Profile existing = this.profiles.stream()
                .filter(prof -> prof.name.equals(profileName))
                .findFirst()
                .orElse(null);
        if (existing != null) {
            currentProfile = null;
            loadProfile(existing);
            return;
        }
        Profile created = new Profile(profileName, Client.INSTANCE.moduleManager.getJson(), targetMode);
        this.currentProfile = created;
        saveProfile(created, true);
        Client.LOGGER.info("Initialized fresh profile '{}' for {} mode", profileName, targetMode.displayName);
    }

    public void loadProfile(String name) {
        Profile byName = getProfileByName(name);
        if (byName != null) {
            loadProfile(byName);
            return;
        }

        Client.LOGGER.info("Profile by the name '{}' not found in {} mode",
                name, Client.INSTANCE.moduleManager.getActiveMode().displayName);
    }

    public void loadProfile(Profile profile) {
        if (profile == null || profile == currentProfile) {
            return;
        }

        ClientPlayMode activeMode = Client.INSTANCE.moduleManager.getActiveMode();
        if (profile.mode != activeMode) {
            Client.LOGGER.warn("Blocked cross-mode profile load: '{}' belongs to {} mode, active mode is {}",
                    profile.name, profile.mode.displayName, activeMode.displayName);
            return;
        }
        if (profile.content != null && profile.content.has("playMode")
                && !profile.content.get("playMode").getAsString().equalsIgnoreCase(activeMode.name())) {
            Client.LOGGER.warn("Blocked cross-mode profile content load: '{}' tagged {}, active mode is {}",
                    profile.name, profile.content.get("playMode").getAsString(), activeMode.name());
            return;
        }

        if (currentProfile != null && currentProfile.mode == activeMode) {
            saveProfile(currentProfile, false);
        }

        Client.INSTANCE.moduleManager.loadJson(profile.content);
        currentProfile = profile;
        Client.LOGGER.info("Loaded {} profile '{}'", activeMode.displayName, profile.name);
    }

    public void saveProfile(String name, JsonObject content, boolean add) {
        saveProfile(new Profile(name, content, Client.INSTANCE.moduleManager.getActiveMode()), add);
    }

    public void saveProfile(Profile profile, boolean add) {
        if (profile == null) {
            Client.LOGGER.error("No loaded profile found.");
            return;
        }

        ClientPlayMode activeMode = Client.INSTANCE.moduleManager.getActiveMode();
        if (profile == currentProfile) {
            if (profile.mode != activeMode) {
                Client.LOGGER.warn("Refusing to overwrite {} profile '{}' while in {} mode",
                        profile.mode.displayName, profile.name, activeMode.displayName);
                return;
            }
            profile.content = Client.INSTANCE.moduleManager.getJson();
        } else if (profile.mode == null) {
            profile.mode = activeMode;
        }

        if (profile.content != null && !profile.content.has("playMode")) {
            profile.content.addProperty("playMode", profile.mode.name());
        }

        try {
            File folder = ConfigUtils.profilesFolderFor(profile.mode);
            if (!folder.exists()) {
                folder.mkdirs();
            }
            String fullName = profile.name.endsWith(ConfigUtils.EXTENSION) ? profile.name : profile.name + ConfigUtils.EXTENSION;
            GsonUtils.save(profile.content, new File(folder, fullName));

            if (add) {
                List<Profile> bucket = profilesForMode(profile.mode);
                if (!bucket.contains(profile)) {
                    bucket.add(profile);
                }
            }

            Client.LOGGER.info("{} {} profile '{}'", add ? "Adding" : "Saving", profile.mode.displayName, profile.name);
        } catch (Exception e) {
            Client.LOGGER.error("Failed to save profile", e);
        }
    }

    public void saveClientConfig() {
        JsonObject object = new JsonObject();
        object.addProperty("GUI Blur", guiBlur);
        object.addProperty("GPU Acceleration", hqBlur);
        object.addProperty("VisualTheme", visualTheme.displayName);
        object.addProperty("VisualPalette", colorPalette.displayName);
        object.addProperty("NextMenuBackground", nextMenuBackground != null ? nextMenuBackground : "preset:bocchi_pink");

        JsonObject bindsObject = new JsonObject();
        Client.INSTANCE.bindProcessor.save(bindsObject);
        object.add("Binds", bindsObject);
        object.add("HudLayout", Client.INSTANCE.hudProcessor.hudLayoutManager.save());

        try {
            GsonUtils.save(object, ConfigUtils.CONFIG_FILE);
            Client.LOGGER.info("Saved client configuration");
        } catch (IOException e) {
            Client.LOGGER.error("Failed to save client configuration", e);
        }
    }

    public void loadClientConfig() {
        if (!ConfigUtils.CONFIG_FILE.exists()) {
            Client.LOGGER.warn("Client configuration file doesn't exist");
            return;
        }

        JsonObject object = new JsonParser().parse(FileUtils.readFile(ConfigUtils.CONFIG_FILE)).getAsJsonObject();

        if (object.size() == 0) {
            Client.LOGGER.warn("Client configuration file is empty");
            return;
        }

        if (object.has("GUI Blur")) {
            guiBlur = object.get("GUI Blur").getAsBoolean();
        }

        if (object.has("GPU Acceleration")) {
            guiBlur = object.get("GPU Acceleration").getAsBoolean();
        }

        if (object.has("VisualTheme")) {
            visualTheme = ClientVisualTheme.fromName(object.get("VisualTheme").getAsString());
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyTheme(visualTheme, false);
        }

        if (object.has("VisualPalette")) {
            colorPalette = io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.fromName(
                    object.get("VisualPalette").getAsString());
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyPalette(colorPalette, false);
        }

        if (object.has("NextMenuBackground")) {
            String bgId = object.get("NextMenuBackground").getAsString();
            if (bgId != null && !bgId.isBlank()) {
                nextMenuBackground = bgId;
            }
        }

        if (object.has("Binds")) {
            Client.INSTANCE.bindProcessor.load(object.get("Binds").getAsJsonObject());
        }

        if (object.has("HudLayout") && object.get("HudLayout").isJsonObject()) {
            Client.INSTANCE.hudProcessor.hudLayoutManager.load(object.get("HudLayout").getAsJsonObject());
        }

        Client.LOGGER.info("Loaded client configuration");
    }

    public void saveScreenConfig(boolean hard) {
        Screen currentScreen = Client.INSTANCE.screenProcessor.currentScreen;
        if (currentScreen != null) {
            JsonObject currentScreenConfig = currentScreen.toPersistedConfig(new JsonObject());
            if (currentScreenConfig.size() != 0) {
                this.screenConfig.add(currentScreen.getName(), currentScreenConfig);
            }
        }

        if (hard) {
            try {
                GsonUtils.save(this.screenConfig, ConfigUtils.SCREENS_FILE);
            } catch (IOException e) {
                Client.LOGGER.error("Failed to save screen configuration", e);
            }
        }
    }

    public void loadScreenConfig() {
        if (!hasLoadedScreens) {
            if (ConfigUtils.SCREENS_FILE.exists()) {
                try {
                    String fileContent = FileUtils.readFile(ConfigUtils.SCREENS_FILE);
                    if (!fileContent.trim().isEmpty()) {
                        this.screenConfig = new JsonParser().parse(fileContent).getAsJsonObject();
                        Client.LOGGER.info("Loaded screen configuration");
                    }
                } catch (Exception e) {
                    Client.LOGGER.error("Failed to parse screen configuration", e);
                    this.screenConfig = new JsonObject();
                }
            }
            hasLoadedScreens = true;
        }

        Screen currentScreen = Client.INSTANCE.screenProcessor.currentScreen;
        if (currentScreen != null) {
            JsonObject configForScreen = null;

            if (this.screenConfig.has(currentScreen.getName())) {
                JsonElement element = this.screenConfig.get(currentScreen.getName());
                if (element != null && element.isJsonObject()) {
                    configForScreen = element.getAsJsonObject();
                }
            }

            currentScreen.loadPersistedConfig(configForScreen != null ? configForScreen : new JsonObject());
        }
    }

    public Profile getProfileByName(String name) {
        ClientPlayMode activeMode = Client.INSTANCE.moduleManager.getActiveMode();
        List<Profile> bucket = profilesForMode(activeMode);
        return bucket.stream()
                .filter(prof -> prof.name.equals(name))
                .findFirst()
                .orElseGet(() -> {
                    if (name.trim().equals(activeMode.defaultProfileName)) {
                        return new Profile(name, new JsonObject(), activeMode);
                    }
                    return null;
                });
    }

    public boolean doesProfileExist(String name) {
        for (Profile config : this.profiles) {
            if (config.name.equalsIgnoreCase(name)) {
                return true;
            }
        }

        return false;
    }

    public List<String> getProfileNames() {
        return this.profiles
                .stream()
                .map(prof -> prof.name)
                .collect(Collectors.toList());
    }
}
