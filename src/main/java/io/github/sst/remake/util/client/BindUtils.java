package io.github.sst.remake.util.client;

import io.github.sst.remake.gui.screen.holder.ClickGuiHolder;
import io.github.sst.remake.gui.screen.holder.SpotlightHolder;
import io.github.sst.remake.util.client.bind.Keys;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.InputUtil;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class BindUtils {
    public static final Map<Class<? extends Screen> , Integer> SCREEN_BINDINGS = new HashMap<>();

    static {
        SCREEN_BINDINGS.put(SpotlightHolder.class, Keys.RIGHT_CONTROL.keycode);
        SCREEN_BINDINGS.put(ClickGuiHolder.class, Keys.RIGHT_SHIFT.keycode);
    }

    public static String getKeyName(int keycode) {
        for (Keys key : Keys.values()) {
            if (key.keycode == keycode) {
                return key.name;
            }
        }

        InputUtil.Key input = InputUtil.fromKeyCode(new net.minecraft.client.input.KeyInput(keycode, 0, 0));
        String[] translationKeyParts = input.getTranslationKey().split("\\.");

        if (translationKeyParts.length > 0) {
            String keyName = translationKeyParts[translationKeyParts.length - 1];

            if (!keyName.isEmpty()) {
                String prefix = keycode <= 4 ? "Mouse " : "";
                return prefix + keyName.substring(0, 1).toUpperCase() + keyName.substring(1);
            }
        }

        return "Unknown";
    }

    public static int parseKeycode(String input) {
        if (input.equalsIgnoreCase("none") || input.equalsIgnoreCase("clear") || input.equals("0")) {
            return 0;
        }

        try {
            return Integer.parseInt(input);
        } catch (NumberFormatException ignored) {}

        for (Keys k : Keys.values()) {
            if (k.name().equalsIgnoreCase(input) || k.name.equalsIgnoreCase(input)) {
                return k.keycode;
            }
        }

        switch (input.toLowerCase(Locale.ROOT)) {
            case "rshift":
                return Keys.RIGHT_SHIFT.keycode;
            case "lshift":
                return Keys.LEFT_SHIFT.keycode;
            case "rctrl":
                return Keys.RIGHT_CONTROL.keycode;
            case "lctrl":
                return Keys.LEFT_CONTROL.keycode;
            case "lalt":
                return Keys.LEFT_ALT.keycode;
            case "ralt":
            case "altgr":
                return Keys.ALT.keycode;
            default:
                return -1;
        }
    }
}