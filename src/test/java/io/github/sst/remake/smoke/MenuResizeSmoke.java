package io.github.sst.remake.smoke;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.screen.mainmenu.MainMenuScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.util.ScreenshotRecorder;
import static org.lwjgl.glfw.GLFW.*;

/** Exercise real GLFW resize callbacks, then send clicks through Minecraft's registered input callbacks. */
final class MenuResizeSmoke {
    private static int stage;
    private static long next;
    private static final String[] sizes = {"max", "restored", "odd", "max-again"};

    static void frame(MinecraftClient mc) {
        if (mc.getOverlay() != null || System.currentTimeMillis() < next) return;
        long handle = mc.getWindow().getHandle();
        next = System.currentTimeMillis() + 1000;
        if (stage == 0) {
            mc.setScreen(new TitleScreen());
            glfwRestoreWindow(handle);
            glfwSetWindowSize(handle, 1280, 720);
            stage++;
            return;
        }
        int index = (stage - 1) / 4;
        if (index == sizes.length) {
            Client.LOGGER.info("Menu resize and input checks passed");
            mc.scheduleStop();
            return;
        }
        String size = sizes[index];
        switch ((stage++ - 1) % 4) {
            case 0 -> {
                if (index == 0 || index == 3) glfwMaximizeWindow(handle);
                else if (index == 1) glfwRestoreWindow(handle);
                else glfwSetWindowSize(handle, 1177, 699);
            }
            case 1 -> {
                var w = mc.getWindow();
                int width = w.getWidth(), height = w.getHeight();
                var ui = Client.INSTANCE.screenProcessor;
                Client.LOGGER.info("Menu {} window {}x{} framebuffer {}x{} scale {}", size, width, height,
                        w.getFramebufferWidth(), w.getFramebufferHeight(), ui.scaleFactor);
                if ((index == 0 || index == 3) && glfwGetWindowAttrib(handle, GLFW_MAXIMIZED) != GLFW_TRUE)
                    throw new AssertionError("Window did not maximize");
                if (index == 1 && (width != 1280 || height != 720)) throw new AssertionError("Restore failed");
                if (index == 2 && (width != 1177 || height != 699)) throw new AssertionError("Odd size failed");
                if (!(ui.currentScreen instanceof MainMenuScreen menu) || menu.getWidth() != width || menu.getHeight() != height)
                    throw new AssertionError("Wrong menu dimensions");
                var main = menu.getChildByName("main");
                if (main.getWidth() != width || main.getHeight() != height) throw new AssertionError("Stale button layout");
                double x = width / 2 + 125, y = height / 2 + 78;
                if (!main.getChildByName("Options").isMouseOverComponent((int)x, (int)y)) throw new AssertionError("Incorrect hitbox");
                ScreenshotRecorder.saveScreenshot(mc.runDirectory, "menu-" + size + ".png", mc.getFramebuffer(), 1,
                        message -> Client.LOGGER.info(message.getString()));
                // Restore the original callbacks immediately. Do not move the user's system cursor.
                var cursor = glfwSetCursorPosCallback(handle, null);
                glfwSetCursorPosCallback(handle, cursor);
                var mouse = glfwSetMouseButtonCallback(handle, null);
                glfwSetMouseButtonCallback(handle, mouse);
                cursor.invoke(handle, x, y);
                mouse.invoke(handle, GLFW_MOUSE_BUTTON_LEFT, GLFW_PRESS, 0);
                mouse.invoke(handle, GLFW_MOUSE_BUTTON_LEFT, GLFW_RELEASE, 0);
            }
            case 2 -> {
                if (!(mc.currentScreen instanceof OptionsScreen)) throw new AssertionError("Options click failed at " + size);
                Client.LOGGER.info("Options opened at {}", size);
                mc.currentScreen.close();
            }
            case 3 -> {
                if (!(Client.INSTANCE.screenProcessor.currentScreen instanceof MainMenuScreen))
                    throw new AssertionError("Unable to return to Jello menu at " + size);
            }
        }
    }
}
