package io.github.sst.remake.manager.impl;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.sst.remake.Client;
import io.github.sst.remake.manager.Manager;
import io.github.sst.remake.module.ClientPlayMode;
import io.github.sst.remake.module.ModuleScope;
import io.github.sst.remake.module.impl.movement.KeepSprintModule;
import io.github.sst.remake.module.impl.movement.NoSlowDownModule;
import io.github.sst.remake.module.impl.movement.FlyModule;
import io.github.sst.remake.module.impl.movement.SprintModule;
import io.github.sst.remake.module.impl.render.AnimationModule;
import io.github.sst.remake.module.impl.render.MvpOutroModule;
import io.github.sst.remake.module.impl.render.PlayerMotionModule;
import io.github.sst.remake.module.impl.render.MonetModule;
import io.github.sst.remake.module.impl.render.WorldEffectModule;
import io.github.sst.remake.module.impl.item.AutoArmorModule;
import io.github.sst.remake.module.impl.item.InvManagerModule;
import io.github.sst.remake.module.impl.combat.VelocityModule;
import io.github.sst.remake.module.impl.combat.CriticalsModule;
import io.github.sst.remake.module.impl.combat.TargetStrafeModule;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.combat.AimbotModule;
import io.github.sst.remake.module.impl.combat.AntiBotModule;
import io.github.sst.remake.module.impl.combat.AutoPotModule;
import io.github.sst.remake.module.impl.combat.FastBowModule;
import io.github.sst.remake.module.impl.combat.KillAuraModule;
import io.github.sst.remake.module.impl.gui.*;
import io.github.sst.remake.module.impl.item.ChestStealerModule;
import io.github.sst.remake.module.impl.misc.AntiLevitationModule;
import io.github.sst.remake.module.impl.misc.NickDetectorModule;
import io.github.sst.remake.module.impl.misc.TestModule;
import io.github.sst.remake.module.impl.movement.BlockFlyModule;
import io.github.sst.remake.module.impl.movement.CorrectMovementModule;
import io.github.sst.remake.module.impl.movement.SafeWalkModule;
import io.github.sst.remake.module.impl.movement.SpeedModule;
import io.github.sst.remake.module.impl.player.AntiVoidModule;
import io.github.sst.remake.module.impl.player.AutoPlayModule;
import io.github.sst.remake.module.impl.player.AutoToolModule;
import io.github.sst.remake.module.impl.player.TeamsModule;
import io.github.sst.remake.module.impl.player.NoFallModule;
import io.github.sst.remake.module.impl.render.ESPModule;
import io.github.sst.remake.module.impl.render.FullBrightModule;
import io.github.sst.remake.module.impl.render.NametagsModule;
import io.github.sst.remake.module.impl.render.WaypointsModule;
import io.github.sst.remake.module.impl.world.AutoFishModule;
import io.github.sst.remake.module.impl.world.AutoMinerModule;
import io.github.sst.remake.module.impl.world.TimerModule;
import io.github.sst.remake.module.impl.world.WeatherModule;
import io.github.sst.remake.setting.Setting;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public final class ModuleManager extends Manager {
    /** All registered modules across SHARED, HVH, and BYPASS scopes. */
    public List<Module> allModules = new ArrayList<>();
    /** Modules active in the currently selected {@link ClientPlayMode}. */
    public List<Module> modules = new ArrayList<>();

    private ClientPlayMode activeMode = ClientPlayMode.HVH;
    private boolean modeSelected = false;
    private int toggleSoundSuppressDepth = 0;

    @Override
    public void init() {
        allModules = new ArrayList<>();
        modules = new ArrayList<>();

        // Shared Visual Modules (Render / World Render / GUI) + HVH Modules
        allModules.add(new FullBrightModule());
        allModules.add(new ActiveModsModule());
        allModules.add(new FadeModule());
        allModules.add(new VisualThemeModule());
        allModules.add(new BrainFreezeModule());
        allModules.add(new WaypointsModule());
        allModules.add(new CoordsModule());
        allModules.add(new CompassModule());
        allModules.add(new MiniMapModule());
        allModules.add(new KeyStrokesModule());
        allModules.add(new TargetHudModule());
        allModules.add(new ShulkerInfoModule());
        allModules.add(new TestModule());
        allModules.add(new KillAuraModule());
        allModules.add(new SprintModule());
        allModules.add(new KeepSprintModule());
        allModules.add(new AnimationModule());
        allModules.add(new PlayerMotionModule());
        allModules.add(new MvpOutroModule());
        allModules.add(new NoSlowDownModule());
        allModules.add(new FlyModule());
        allModules.add(new AutoArmorModule());
        allModules.add(new InvManagerModule());
        allModules.add(new VelocityModule());
        allModules.add(new CriticalsModule());
        allModules.add(new TargetStrafeModule());
        allModules.add(new CorrectMovementModule());
        allModules.add(new BlockFlyModule());
        allModules.add(new SafeWalkModule());
        allModules.add(new SpeedModule());
        allModules.add(new AntiVoidModule());
        allModules.add(new AutoPlayModule());
        allModules.add(new AutoToolModule());
        allModules.add(new TeamsModule());
        allModules.add(new NoFallModule());
        allModules.add(new AntiLevitationModule());
        allModules.add(new MusicParticlesModule());
        allModules.add(new NickDetectorModule());
        allModules.add(new TabGuiModule());
        allModules.add(new RearViewModule());
        allModules.add(new ChestStealerModule());
        allModules.add(new FastBowModule());
        allModules.add(new ESPModule());
        allModules.add(new NametagsModule());
        allModules.add(new MonetModule());
        allModules.add(new WorldEffectModule());
        allModules.add(new WeatherModule());
        allModules.add(new TimerModule());
        allModules.add(new AntiBotModule());
        allModules.add(new AutoPotModule());
        allModules.add(new AimbotModule());
        allModules.add(new AutoFishModule());
        allModules.add(new AutoMinerModule());

        registerBypassModules();

        rebuildActiveModuleList();
        allModules.forEach(Module::onInit);
        // Old profiles have no Monet entry. Only the selected Jello music source supplies a cover.
        toggleSoundSuppressDepth++;
        try {
            getModule(MonetModule.class).setEnabled(true);
        }
        finally { toggleSoundSuppressDepth--; }
        super.init();
    }

    /**
     * Dedicated registration hook for Bypass-only modules ({@link ModuleScope#BYPASS}).
     * Add future Bypass gameplay modules here so they stay strictly isolated from HVH.
     */
    private void registerBypassModules() {
        // Private Bypass gameplay modules are excluded from public releases.
    }

    public ClientPlayMode getActiveMode() {
        return activeMode;
    }

    public boolean isModeSelected() {
        return modeSelected;
    }

    public void setModeSelected(boolean selected) {
        this.modeSelected = selected;
    }

    public boolean isActiveInCurrentMode(Module module) {
        return module != null && module.scope.matches(activeMode);
    }

    public int countModulesForMode(ClientPlayMode mode) {
        int count = 0;
        for (Module m : allModules) {
            if (m.scope.matches(mode)) count++;
        }
        return count;
    }

    public int countDedicatedModulesForMode(ClientPlayMode mode) {
        int count = 0;
        for (Module m : allModules) {
            if ((mode == ClientPlayMode.HVH && m.scope == ModuleScope.HVH)
                    || (mode == ClientPlayMode.BYPASS && m.scope == ModuleScope.BYPASS)) {
                count++;
            }
        }
        return count;
    }

    public int countSharedVisualModules() {
        int count = 0;
        for (Module m : allModules) {
            if (m.scope == ModuleScope.SHARED) count++;
        }
        return count;
    }

    public void switchPlayMode(ClientPlayMode targetMode) {
        if (targetMode == null) return;
        boolean changed = targetMode != this.activeMode;

        // Save the outgoing mode's profile before disabling its modules.
        if (changed && Client.INSTANCE.started && Client.INSTANCE.configManager != null
                && Client.INSTANCE.configManager.currentProfile != null
                && Client.INSTANCE.configManager.currentProfile.mode == this.activeMode) {
            Client.INSTANCE.configManager.saveProfile(Client.INSTANCE.configManager.currentProfile, false);
        }

        toggleSoundSuppressDepth++;
        try {
            if (changed) {
                for (Module mod : allModules) {
                    if (!mod.scope.matches(targetMode) && mod.enabled) {
                        mod.setEnabled(false);
                    }
                }
            }
            this.activeMode = targetMode;
            this.modeSelected = true;
            rebuildActiveModuleList();
        } finally {
            toggleSoundSuppressDepth--;
        }

        ActiveModsModule activeMods = getModule(ActiveModsModule.class);
        if (activeMods != null) {
            activeMods.refreshModules();
        }
        TabGuiModule tabGui = getModule(TabGuiModule.class);
        if (tabGui != null) {
            tabGui.refreshCategories();
        }

        if (changed && Client.INSTANCE.started && Client.INSTANCE.configManager != null) {
            Client.INSTANCE.configManager.loadModeDefaultProfile(targetMode);
        }
        Client.LOGGER.info("Switched client play mode to {} ({} active modules)",
                targetMode.displayName, modules.size());
    }

    private void rebuildActiveModuleList() {
        List<Module> active = new ArrayList<>();
        for (Module mod : allModules) {
            if (mod.scope.matches(activeMode)) {
                active.add(mod);
            }
        }
        this.modules = active;
    }

    public Module getModule(String input) {
        return this.modules.stream().filter(m -> m.name.equalsIgnoreCase(input)).findFirst().orElse(null);
    }

    public Module getAnyModule(String input) {
        return this.allModules.stream().filter(m -> m.name.equalsIgnoreCase(input)).findFirst().orElse(null);
    }

    /** True while any scaffold/bridge module (Scaffold, LegitScaffold, or BlockFly) is enabled. */
    public boolean isBridgeActive() {
        for (Module module : this.modules) {
            if (module.enabled && (module.name.equalsIgnoreCase("Scaffold")
                    || module.name.equalsIgnoreCase("LegitScaffold")
                    || module.name.equalsIgnoreCase("BlockFly"))) {
                return true;
            }
        }
        return false;
    }

    /** True only while an active auto-bridging module (Scaffold or BlockFly) is enabled; passive LegitScaffold does not block inventory actions. */
    public boolean isAutoBridgeActive() {
        for (Module module : this.modules) {
            if (module.enabled && (module.name.equalsIgnoreCase("Scaffold")
                    || module.name.equalsIgnoreCase("BlockFly"))) {
                return true;
            }
        }
        return false;
    }

    public <V extends Module> V getModule(final Class<V> clazz) {
        final Module active = this.modules.stream().filter(ob -> ob.getClass().equals(clazz)).findFirst().orElse(null);
        if (active != null)
            return clazz.cast(active);

        final Module obj = allModules.stream().filter(ob -> ob.getClass().equals(clazz)).findFirst().orElse(null);

        if (obj == null)
            return null;

        return clazz.cast(obj);
    }

    public List<Module> getModulesByCategory(Category input) {
        return this.modules.stream().filter(mod ->
                mod.category.equals(input)).collect(Collectors.toList()
        );
    }

    public JsonObject getJson() {
        JsonObject profileObject = new JsonObject();
        profileObject.addProperty("playMode", activeMode.name());
        JsonArray modsArray = new JsonArray();

        for (Module mod : modules) {
            JsonObject moduleObject = new JsonObject();
            JsonArray optionsArray = new JsonArray();

            for (Setting<?> setting : mod.settings) {
                JsonObject settingJson = new JsonObject();
                optionsArray.add(setting.fromJson(settingJson));
            }

            moduleObject.addProperty("name", mod.name);
            moduleObject.add("options", optionsArray);
            moduleObject.addProperty("enabled", mod.enabled);

            modsArray.add(moduleObject);
        }

        profileObject.add("mods", modsArray);
        return profileObject;
    }

    public void loadJson(JsonObject profileObject) {
        if (profileObject == null || !profileObject.has("mods")) {
            return;
        }
        // Strict non-interchangeability guard: refuse to load configs tagged for the other mode!
        if (profileObject.has("playMode")
                && !profileObject.get("playMode").getAsString().equalsIgnoreCase(activeMode.name())) {
            Client.LOGGER.warn("Blocked cross-mode config load: profile tagged {}, active mode is {}",
                    profileObject.get("playMode").getAsString(), activeMode.name());
            return;
        }

        toggleSoundSuppressDepth++;
        try {
            // Reset currently enabled mode-specific modules so switching profiles within a mode is clean
            for (Module mod : modules) {
                if (mod.scope != ModuleScope.SHARED && mod.enabled) {
                    mod.setEnabled(false);
                }
            }
            JsonArray modsArray = profileObject.getAsJsonArray("mods");

            for (JsonElement modElement : modsArray) {
                JsonObject modObject = modElement.getAsJsonObject();
                String modName = modObject.get("name").getAsString();

                Module mod = null;
                for (Module m : modules) {
                    if (m.name.equalsIgnoreCase(modName)) {
                        mod = m;
                        break;
                    }
                }

                if (mod == null) {
                    continue;
                }

                mod.setEnabled(false);

                if (!modObject.has("options")) {
                    continue;
                }

                JsonArray optionsArray = modObject.getAsJsonArray("options");

                for (JsonElement optionElement : optionsArray) {
                    JsonObject optionObject = optionElement.getAsJsonObject();
                    String settingName = optionObject.get("name").getAsString();

                    for (Setting<?> setting : mod.settings) {
                        if (!setting.name.equalsIgnoreCase(settingName)) {
                            continue;
                        }

                        if (!optionObject.has("value")) {
                            break;
                        }

                        setting.loadFromJson(optionObject.get("value"));
                        break;
                    }
                }

                if (modObject.has("enabled")) {
                    mod.setEnabled(modObject.get("enabled").getAsBoolean());
                }
            }
        } finally {
            toggleSoundSuppressDepth = Math.max(0, toggleSoundSuppressDepth - 1);
        }
    }

    public boolean isToggleSoundSuppressed() {
        return toggleSoundSuppressDepth > 0;
    }
}
