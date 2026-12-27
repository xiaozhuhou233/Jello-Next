package io.github.sst.remake.processor.impl;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.OpenScreenEvent;
import io.github.sst.remake.event.impl.game.RunLoopEvent;
import io.github.sst.remake.event.impl.window.*;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.gui.screen.mainmenu.MainMenuScreen;
import io.github.sst.remake.gui.screen.mainmenu.ModeSelectScreen;
import io.github.sst.remake.gui.screen.mainmenu.VisualSelectScreen;
import io.github.sst.remake.processor.Processor;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.client.ScreenUtils;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public final class ScreenProcessor extends Processor implements IMinecraft {
    public int[] mousePositions = new int[2];
    public float scaleFactor = 1.0F;
    public double mouseScroll;

    public Screen currentScreen;
    private int windowWidth, windowHeight;
    private boolean resizePending = true;

    private List<Integer> keysPressed;
    private List<Integer> modifiersPressed;
    private List<Integer> mouseButtonsPressed;
    private List<Integer> mouseButtonsReleased;
    private List<Integer> charsTyped;

    @Override
    public void init() {
        keysPressed = new ArrayList<>();
        modifiersPressed = new ArrayList<>();
        mouseButtonsPressed = new ArrayList<>();
        mouseButtonsReleased = new ArrayList<>();
        charsTyped = new ArrayList<>();

        GLFW.glfwSetCursor(client.getWindow().getHandle(), GLFW.glfwCreateStandardCursor(GLFW.GLFW_ARROW_CURSOR));
        syncWindowSize();
        super.init();
    }

    @Subscribe
    public void onRunLoop(RunLoopEvent event) {
        if (!event.isPost()) return;
        syncWindowSize();
        if (this.currentScreen != null) {
            this.mousePositions[0] = Math.max(0, Math.min(client.getWindow().getWidth(), (int) client.mouse.getX()));
            this.mousePositions[1] = Math.max(0, Math.min(client.getWindow().getHeight(), (int) client.mouse.getY()));

            // Drain input queues before iterating so screens closing/switching inside callbacks
            // (e.g., pressing ESC in CosmeticsScreen -> client.setScreen(null) -> handle())
            // never cause ConcurrentModificationException.
            List<Integer> keys = this.keysPressed.isEmpty() ? List.of() : new ArrayList<>(this.keysPressed);
            List<Integer> modifiers = this.modifiersPressed.isEmpty() ? List.of() : new ArrayList<>(this.modifiersPressed);
            List<Integer> mouseDown = this.mouseButtonsPressed.isEmpty() ? List.of() : new ArrayList<>(this.mouseButtonsPressed);
            List<Integer> mouseUp = this.mouseButtonsReleased.isEmpty() ? List.of() : new ArrayList<>(this.mouseButtonsReleased);
            List<Integer> chars = this.charsTyped.isEmpty() ? List.of() : new ArrayList<>(this.charsTyped);

            this.keysPressed.clear();
            this.modifiersPressed.clear();
            this.mouseButtonsPressed.clear();
            this.mouseButtonsReleased.clear();
            this.charsTyped.clear();

            Screen activeScreen = this.currentScreen;

            for (int key : keys) {
                if (this.currentScreen != activeScreen || this.currentScreen == null) break;
                this.currentScreen.keyPressed(key);
            }

            for (int modifier : modifiers) {
                if (this.currentScreen != activeScreen || this.currentScreen == null) break;
                this.currentScreen.modifierPressed(modifier);
            }

            if (client.getOverlay() == null) {
                for (int mouseButton : mouseDown) {
                    if (this.currentScreen != activeScreen || this.currentScreen == null) break;
                    this.currentScreen.onMouseDown(this.mousePositions[0], this.mousePositions[1], mouseButton);
                }

                for (int mouseButton : mouseUp) {
                    if (this.currentScreen != activeScreen || this.currentScreen == null) break;
                    this.currentScreen.onMouseRelease(this.mousePositions[0], this.mousePositions[1], mouseButton);
                }
            }

            for (int chr : chars) {
                if (this.currentScreen != activeScreen || this.currentScreen == null) break;
                this.currentScreen.charTyped((char) chr);
            }

            if (this.mouseScroll != 0.0) {
                if (client.getOverlay() == null && this.currentScreen != null) {
                    this.currentScreen.onScroll((float) this.mouseScroll);
                }
                this.mouseScroll = 0.0;
            }

            if (this.currentScreen != null) {
                this.currentScreen.updatePanelDimensions(this.mousePositions[0], this.mousePositions[1]);
            }
        }
    }

    @Subscribe
    public void onResize(WindowResizeEvent ignoredEvent) {
        // Re-sync immediately so fullscreen / resize transitions never render a stale-sized frame.
        resizePending = true;
        syncWindowSize();
    }

    public void forceSyncWindowSize() {
        resizePending = true;
        syncWindowSize();
    }

    public void syncWindowSize() {
        var window = client.getWindow();
        int width = window.getWidth(), height = window.getHeight();
        if (width <= 0 || height <= 0 || window.isMinimized() || window.hasZeroWidthOrHeight()) return;
        if (!resizePending && width == windowWidth && height == windowHeight) return;

        windowWidth = width;
        windowHeight = height;
        resizePending = false;
        scaleFactor = (float) window.getFramebufferHeight() / height;
        if (currentScreen == null) return;
        if (currentScreen instanceof MainMenuScreen menu) {
            menu.resize(width, height);
        } else if (currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisMainMenuScreen nextMenu) {
            nextMenu.resize(width, height);
        } else if (currentScreen instanceof ModeSelectScreen modeScreen) {
            modeScreen.resize(width, height);
        } else if (currentScreen instanceof VisualSelectScreen visualScreen) {
            visualScreen.resize(width, height);
        } else if (currentScreen.getWidth() != width || currentScreen.getHeight() != height) {
            try {
                handle(currentScreen.getClass().getDeclaredConstructor().newInstance());
            } catch (ReflectiveOperationException e) {
                Client.LOGGER.warn("Failed to resize {}", currentScreen.getName(), e);
            }
        }
    }

    @Subscribe
    public void onKey(KeyEvent event) {
        if (currentScreen != null) {
            if (event.action == 1 || event.action == 2) {
                this.keysPressed.add(event.key);
            } else if (event.action == 0) {
                this.modifiersPressed.add(event.key);
            }
            event.cancel();
        }
    }

    @Subscribe
    public void onChar(CharEvent event) {
        if (currentScreen != null) {
            this.charsTyped.add(event.codepoint);
            event.cancel();
        }
    }

    @Subscribe
    public void onMouse(MouseButtonEvent event) {
        if (currentScreen != null) {
            if (event.action != 1) {
                if (event.action == 0) {
                    this.mouseButtonsReleased.add(event.button);
                }
            } else {
                this.mouseButtonsPressed.add(event.button);
            }
            event.cancel();
        }
    }

    @Subscribe
    public void onScroll(MouseScrollEvent event) {
        if (currentScreen != null) {
            this.mouseScroll += event.vertical;
            event.cancel();
        }
    }

    @Subscribe
    public void onOpenScreen(OpenScreenEvent ignoredEvent) {
        handle(ScreenUtils.mcToSigma(client.currentScreen));
    }

    public void handle(Screen screen) {
        Client.INSTANCE.configManager.saveScreenConfig(false);

        if (currentScreen instanceof io.github.sst.remake.gui.screen.clickgui.ClickGuiScreen gui) {
            gui.musicPlayer.spotify.releaseArtwork();
        }
        if (currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisMainMenuScreen nextMenu
                && screen != currentScreen) {
            nextMenu.onScreenClosed();
        }
        this.currentScreen = screen;
        if (this.keysPressed != null) this.keysPressed.clear();
        if (this.modifiersPressed != null) this.modifiersPressed.clear();
        if (this.mouseButtonsPressed != null) this.mouseButtonsPressed.clear();
        if (this.mouseButtonsReleased != null) this.mouseButtonsReleased.clear();
        if (this.charsTyped != null) this.charsTyped.clear();
        this.mouseScroll = 0.0;

        Client.INSTANCE.configManager.loadScreenConfig();

        if (this.currentScreen != null) {
            this.currentScreen.updatePanelDimensions(this.mousePositions[0], this.mousePositions[1]);
        }
    }
}
