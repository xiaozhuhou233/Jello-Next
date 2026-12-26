package io.github.sst.remake.gui.screen.options;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.screen.holder.OptionsHolder;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.widget.ButtonWidget;


public class InGameOptionsScreen extends GameMenuScreen {
    private static long lastSaveTime;

    public InGameOptionsScreen() {
        super(true);

        long now = System.currentTimeMillis();
        if (now - lastSaveTime >= 3000L) {
            lastSaveTime = now;

            Client.LOGGER.info("Saving profiles...");

            Client.INSTANCE.configManager.saveProfile(Client.INSTANCE.configManager.currentProfile, false);
            Client.INSTANCE.configManager.saveScreenConfig(true);
            Client.INSTANCE.configManager.saveClientConfig();
        }
    }

    @Override
    protected void init() {
        super.init();

        addDrawableChild(ButtonWidget.builder(net.minecraft.text.Text.literal("Jello for Fabric Options"),
                w -> this.client.setScreen(new OptionsHolder()))
                .dimensions(this.width / 2 - 102, this.height - 26, 204, 20).build());
    }
}
