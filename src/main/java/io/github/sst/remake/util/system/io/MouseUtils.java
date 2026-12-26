package io.github.sst.remake.util.system.io;

import io.github.sst.remake.util.IMinecraft;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.util.hit.HitResult;
import org.lwjgl.glfw.GLFW;

public class MouseUtils implements IMinecraft {
    private static volatile Boolean sideButtonOverride;

    public static boolean isMouseButtonDown(int button) {
        if (client == null || client.getWindow() == null) return false;
        long handle = client.getWindow().getHandle();
        if (handle == 0L) return false;
        return GLFW.glfwGetMouseButton(handle, button) == GLFW.GLFW_PRESS;
    }

    /**
     * True while either mouse side button (Mouse4 / X1 or Mouse5 / X2) is held in-game.
     * Checks whether mouse side buttons (Mouse4 / Mouse5) are currently pressed.
     */
    public static boolean isSideButtonDown() {
        Boolean override = sideButtonOverride;
        if (override != null) return override;
        if (client == null || client.currentScreen != null) return false;
        return isMouseButtonDown(GLFW.GLFW_MOUSE_BUTTON_4) || isMouseButtonDown(GLFW.GLFW_MOUSE_BUTTON_5);
    }

    /** Used by automated smoke verification to simulate Mouse4 press/release without physical hardware. */
    public static void setSideButtonOverride(Boolean pressed) {
        sideButtonOverride = pressed;
    }
    public static void pressLeft() {
        pressBind(client.options.attackKey);
    }

    public static void releaseLeft() {
        releaseBind(client.options.attackKey);
    }

    public static void pressRight() {
        pressBind(client.options.useKey);
    }

    public static void releaseRight() {
        releaseBind(client.options.useKey);
    }

    public static void placeBlock(HitResult hitResult) {
        HitResult original = client.crosshairTarget;

        client.crosshairTarget = hitResult;
        client.doItemUse();
        client.crosshairTarget = original;
    }

    private static void pressBind(KeyBinding key) {
        if (key == null) return;

        key.setPressed(true);
        key.timesPressed++;
    }

    private static void releaseBind(KeyBinding key) {
        if (key == null) return;

        key.setPressed(false);
    }
}