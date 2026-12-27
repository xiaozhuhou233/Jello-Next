package io.github.sst.remake.util.client;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen;
import io.github.sst.remake.gui.screen.bird.BirdGameScreen;
import io.github.sst.remake.gui.screen.clickgui.ClickGuiScreen;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.gui.screen.cosmetics.CosmeticsScreen;
import io.github.sst.remake.gui.screen.holder.*;
import io.github.sst.remake.gui.screen.keyboard.KeyboardScreen;
import io.github.sst.remake.gui.screen.mainmenu.MainMenuScreen;
import io.github.sst.remake.gui.screen.mainmenu.ModeSelectScreen;
import io.github.sst.remake.gui.screen.mainmenu.VisualSelectScreen;
import io.github.sst.remake.gui.screen.maps.MapsScreen;
import io.github.sst.remake.gui.screen.options.CreditsScreen;
import io.github.sst.remake.gui.screen.playermotion.PlayerMotionScreen;
import io.github.sst.remake.gui.screen.options.InGameOptionsScreen;
import io.github.sst.remake.gui.screen.options.OptionsScreen;
import io.github.sst.remake.gui.screen.snake.SnakeGameScreen;
import io.github.sst.remake.gui.screen.spotlight.SpotlightScreen;
import io.github.sst.remake.util.IMinecraft;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.TitleScreen;

import java.lang.reflect.InvocationTargetException;
import java.util.HashMap;
import java.util.Map;

public class ScreenUtils implements IMinecraft {
    public static final Map<Class<? extends net.minecraft.client.gui.screen.Screen>, Class<? extends Screen>> replacementScreens = new HashMap<>();
    public static final Map<Class<? extends net.minecraft.client.gui.screen.Screen>, String> screenToScreenName = new HashMap<>();

    static {
        // Minecraft Screen (Holder) -> Sigma Screen
        replacementScreens.put(JelloMainMenuHolder.class, MainMenuScreen.class);
        replacementScreens.put(TitleScreen.class, MainMenuScreen.class);
        replacementScreens.put(KeybindsHolder.class, KeyboardScreen.class);
        replacementScreens.put(OptionsHolder.class, OptionsScreen.class);
        replacementScreens.put(CreditsHolder.class, CreditsScreen.class);
        replacementScreens.put(SpotlightHolder.class, SpotlightScreen.class);
        replacementScreens.put(ClickGuiHolder.class, ClickGuiScreen.class);
        replacementScreens.put(MapsHolder.class, MapsScreen.class);
        replacementScreens.put(SnakeGameHolder.class, SnakeGameScreen.class);
        replacementScreens.put(BirdGameHolder.class, BirdGameScreen.class);
        replacementScreens.put(PlayerMotionHolder.class, PlayerMotionScreen.class);
        replacementScreens.put(CosmeticsHolder.class, CosmeticsScreen.class);

        // Sigma Screen -> Screen Name
        screenToScreenName.put(KeybindsHolder.class, "Keybind Manager");
        screenToScreenName.put(SpotlightHolder.class, "Spotlight");
        screenToScreenName.put(ClickGuiHolder.class, "Click GUI");
        screenToScreenName.put(MapsHolder.class, "Maps");
        screenToScreenName.put(SnakeGameHolder.class, "Snake");
        screenToScreenName.put(BirdGameHolder.class, "Flappy Bird");
    }

    public static Screen mcToSigma(net.minecraft.client.gui.screen.Screen screen) {
        if (screen == null) {
            return null;
        } else if (isValid(screen)) {
            return null;
        } else if (!replacementScreens.containsKey(screen.getClass())) {
            return null;
        } else {
            boolean isMainMenu = (screen instanceof JelloMainMenuHolder || screen instanceof TitleScreen);
            if (isMainMenu
                    && Client.INSTANCE.moduleManager != null
                    && !Client.INSTANCE.moduleManager.isModeSelected()
                    && !isAutomatedSmokeRun()) {
                return new VisualSelectScreen();
            }
            if (isMainMenu && VisualThemeModule.isAetheris()) {
                return new io.github.sst.remake.gui.screen.aetheris.AetherisMainMenuScreen();
            }
            if (screen instanceof ClickGuiHolder && VisualThemeModule.isAetheris()) {
                return new AetherisClickGuiScreen();
            }
            try {
                return replacementScreens.get(screen.getClass()).getConstructor().newInstance();
            } catch (InstantiationException | IllegalAccessException | InvocationTargetException |
                     NoSuchMethodException e) {
                Client.LOGGER.error("Error creating replacement screen", e);
            }

            return null;
        }
    }

    private static boolean isAutomatedSmokeRun() {
        return Boolean.getBoolean("jello.menuSmoke")
                || Boolean.getBoolean("jello.monetSmoke")
                || Boolean.getBoolean("jello.playerMotionSmoke")
                || Boolean.getBoolean("jello.mvpSmoke");
    }

    public static Class<? extends net.minecraft.client.gui.screen.Screen> getScreenByName(String name) {
        for (Map.Entry<Class<? extends net.minecraft.client.gui.screen.Screen>, String> screenEntry : screenToScreenName.entrySet()) {
            if (name.equals(screenEntry.getValue())) {
                return screenEntry.getKey();
            }
        }

        return null;
    }

    public static String getNameForTarget(Class<? extends net.minecraft.client.gui.screen.Screen> screen) {
        if (screen != null) {
            for (Map.Entry<Class<? extends net.minecraft.client.gui.screen.Screen>, String> entry : screenToScreenName.entrySet()) {
                if (screen == entry.getKey()) {
                    return entry.getValue();
                }
            }
        }

        return "";
    }

    public static boolean hasReplacement(net.minecraft.client.gui.screen.Screen screen) {
        return replacementScreens.containsKey(screen.getClass());
    }

    public static boolean isValid(net.minecraft.client.gui.screen.Screen screen) {
        if (screen instanceof GameMenuScreen && !(screen instanceof InGameOptionsScreen)) {
            client.setScreen(new InGameOptionsScreen());
            return true;
        } else {
            return false;
        }
    }
}