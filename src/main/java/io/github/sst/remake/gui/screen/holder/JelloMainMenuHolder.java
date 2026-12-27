package io.github.sst.remake.gui.screen.holder;

import io.github.sst.remake.Client;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/**
 * Full native Minecraft Screen replacement for vanilla {@link net.minecraft.client.gui.screen.TitleScreen}.
 * Renders zero vanilla panorama, zero vanilla logo, and zero vanilla widgets so vanilla TitleScreen
 * can never flash or leak on fullscreen toggle, window resize, Alt-Tab, or screen transitions.
 */
public final class JelloMainMenuHolder extends Screen {
    public JelloMainMenuHolder() {
        super(Text.literal("Jello Main Menu"));
    }

    @Override
    protected void init() {
        // Intentionally empty: zero vanilla buttons/widgets exist on the main menu.
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // Intentionally empty: Jello's custom MainMenuScreen / AetherisMainMenuScreen / VisualSelectScreen renders cleanly via CoreRenderer.
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Intentionally empty: never render vanilla panorama, dirt, or blur scrim behind our custom menu.
    }

    @Override
    protected void renderPanoramaBackground(DrawContext context, float delta) {
        // Intentionally empty.
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        if (Client.INSTANCE.started && Client.INSTANCE.screenProcessor != null) {
            Client.INSTANCE.screenProcessor.forceSyncWindowSize();
        }
    }
}
