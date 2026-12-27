package io.github.sst.remake.gui.screen.mainmenu;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.GuiComponent;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.gui.framework.widget.Button;
import io.github.sst.remake.gui.framework.widget.Text;
import io.github.sst.remake.gui.framework.widget.TextButton;
import io.github.sst.remake.gui.screen.altmanager.AltManagerScreen;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.game.net.ViaUtils;
import io.github.sst.remake.util.system.io.audio.SoundUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.realms.gui.screen.RealmsMainScreen;
import org.newdawn.slick.opengl.font.TrueTypeFont;
import org.newdawn.slick.opengl.texture.Texture;

public class MainPage extends GuiComponent implements IMinecraft {
    private final Button[] menuButtons;
    private final TextButton changelogButton;
    private final TextButton quitButton;
    private final TextButton viaButton;
    private final TextButton modeButton;

    public MainPage(GuiComponent parent, String id, int x, int y, int width, int height) {
        super(parent, id, x, y, width, height);
        this.setListening(false);

        TrueTypeFont textFont = FontUtils.HELVETICA_LIGHT_20;

        String copyright = "© Sigma Prod";
        String versionText = "Jello for Fabric " + Client.VERSION;

        int index = 0;

        Button singleplayerButton = new AnimatedRoundButton(
                this,
                "Singleplayer",
                calculateButtonX(index++),
                calculateButtonY(),
                128,
                128,
                Resources.SINGLEPLAYER_ICON,
                new ColorHelper(ClientColors.LIGHT_GRAY, ClientColors.BLACK)
        );
        this.addToList(singleplayerButton);

        Button multiplayerButton = new AnimatedRoundButton(
                this,
                "Multiplayer",
                calculateButtonX(index++),
                calculateButtonY(),
                128,
                128,
                Resources.MULTIPLAYER_ICON,
                new ColorHelper(ClientColors.LIGHT_GRAY, ClientColors.BLACK)
        );
        this.addToList(multiplayerButton);

        Button realmsButton = new AnimatedRoundButton(
                this,
                "Realms",
                calculateButtonX(index++),
                calculateButtonY(),
                128,
                128,
                Resources.WORLD_ICON,
                new ColorHelper(ClientColors.LIGHT_GRAY, ClientColors.BLACK)
        );
        this.addToList(realmsButton);

        Button optionsButton = new AnimatedRoundButton(
                this,
                "Options",
                calculateButtonX(index++),
                calculateButtonY(),
                128,
                128,
                Resources.OPTIONS_ICON,
                new ColorHelper(ClientColors.LIGHT_GRAY, ClientColors.BLACK)
        );
        this.addToList(optionsButton);

        Button altManagerButton = new AnimatedRoundButton(
                this,
                "Alt Manager",
                calculateButtonX(index),
                calculateButtonY(),
                128,
                128,
                Resources.ALT_ICON,
                new ColorHelper(ClientColors.LIGHT_GRAY, ClientColors.BLACK)
        );
        this.addToList(altManagerButton);
        // The child list is reordered on hover. Keep the original button order for layout.
        menuButtons = new Button[]{singleplayerButton, multiplayerButton, realmsButton, optionsButton, altManagerButton};

        this.addToList(new Text(
                this,
                "Copyright",
                10,
                this.getHeight() - 31,
                textFont.getWidth(copyright),
                128,
                new ColorHelper(ClientColors.LIGHT_GRAY),
                copyright,
                textFont,
                true
        ));

        this.addToList(new Text(
                this,
                "Version",
                this.getWidth() - textFont.getWidth(versionText) - 9,
                this.getHeight() - 31,
                128,
                128,
                new ColorHelper(ClientColors.LIGHT_GRAY),
                versionText,
                textFont,
                true
        ));

        this.changelogButton = new TextButton(
                this,
                "changelog",
                432,
                24,
                110,
                50,
                new ColorHelper(ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.7F)),
                "Changelog",
                FontUtils.HELVETICA_LIGHT_20
        );
        this.addToList(this.changelogButton);

        this.quitButton = new TextButton(
                this,
                "quit",
                30,
                24,
                50,
                50,
                new ColorHelper(ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.4F)),
                "Exit",
                FontUtils.HELVETICA_LIGHT_20
        );
        this.addToList(this.quitButton);

        this.viaButton = new TextButton(
                this,
                "via",
                215,
                24,
                190,
                50,
                new ColorHelper(ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.7F)),
                viaButtonLabel(),
                FontUtils.HELVETICA_LIGHT_20
        );
        this.viaButton.setSelfVisible(ViaUtils.isLoaded());
        this.addToList(this.viaButton);

        this.modeButton = new TextButton(
                this,
                "mode",
                420,
                24,
                140,
                50,
                new ColorHelper(ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.7F)),
                modeButtonLabel(),
                FontUtils.HELVETICA_LIGHT_20
        );
        this.addToList(this.modeButton);

        this.quitButton.onClick((component, mouseButton) -> {
            ((MainMenuScreen) this.getParent()).startQuitAnimation();
            io.github.sst.remake.util.system.ExitWatchdog.armStopWatchdog(5000L);
            Thread quitThread = new Thread(() -> {
                try {
                    Thread.sleep(600L);
                } catch (InterruptedException ignored) {
                    // stop immediately
                }
                MinecraftClient.getInstance().scheduleStop();
            }, "Jello-Quit-Trigger");
            quitThread.setDaemon(true);
            quitThread.start();
        });

        this.changelogButton.onClick((component, mouseButton) -> ((MainMenuScreen) this.getParent()).showChangelog());
        this.modeButton.onClick((component, mouseButton) -> {
            this.playClickSound();
            Client.INSTANCE.screenProcessor.handle(new ModeSelectScreen());
        });
        this.viaButton.onClick((component, mouseButton) -> {
            if (!ViaUtils.isLoaded()) return;
            if (mouseButton == 1) {
                ViaUtils.toggle18AndNative();
                this.viaButton.setText(viaButtonLabel());
                this.playClickSound();
            } else {
                ViaUtils.openProtocolSelectionScreen(client.currentScreen);
                this.playClickSound();
            }
        });
        singleplayerButton.onClick((component, mouseButton) -> openMinecraftScreen(new SelectWorldScreen(client.currentScreen)));
        multiplayerButton.onClick((component, mouseButton) -> openMinecraftScreen(new MultiplayerScreen(client.currentScreen)));
        optionsButton.onClick((component, mouseButton) -> openMinecraftScreen(new OptionsScreen(client.currentScreen, client.options)));
        altManagerButton.onClick((component, mouseButton) -> openClientScreen(new AltManagerScreen()));
        realmsButton.onClick((component, mouseButton) -> openMinecraftScreen(new RealmsMainScreen(client.currentScreen)));
    }

    @Override
    public void draw(float partialTicks) {
        this.applyScaleTransforms();

        Texture largeLogo = Resources.LOGO_LARGE;
        int imageWidth = largeLogo.getImageWidth();
        int imageHeight = largeLogo.getImageHeight();

        if (Client.INSTANCE.screenProcessor.scaleFactor > 1.0F) {
            largeLogo = Resources.LOGO_LARGE_2X;
        }

        RenderUtils.drawImage((float) (this.getWidth() / 2 - imageWidth / 2), (float) (this.getHeight() / 2 - imageHeight), (float) imageWidth, (float) imageHeight, largeLogo, ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, partialTicks));

        super.draw(partialTicks);
    }

    @Override
    public void updatePanelDimensions(int mouseX, int mouseY) {
        this.changelogButton.setX(90);
        this.quitButton.setX(30);
        int nextX = 215;
        boolean loaded = ViaUtils.isLoaded();
        this.viaButton.setSelfVisible(loaded);
        if (loaded) {
            String label = viaButtonLabel();
            if (!label.equals(this.viaButton.getText())) {
                this.viaButton.setText(label);
            }
            int w = Math.max(120, FontUtils.HELVETICA_LIGHT_20.getWidth(label) + 16);
            this.viaButton.setWidth(w);
            this.viaButton.setX(nextX);
            nextX += w + 18;
        }
        String modeLabel = modeButtonLabel();
        if (!modeLabel.equals(this.modeButton.getText())) {
            this.modeButton.setText(modeLabel);
        }
        this.modeButton.setWidth(Math.max(110, FontUtils.HELVETICA_LIGHT_20.getWidth(modeLabel) + 16));
        this.modeButton.setX(nextX);
        super.updatePanelDimensions(mouseX, mouseY);
    }

    private String viaButtonLabel() {
        return "Via: " + ViaUtils.getTargetVersionName();
    }

    private String modeButtonLabel() {
        return "Mode: " + Client.INSTANCE.moduleManager.getActiveMode().displayName;
    }

    void resize(int width, int height) {
        setWidth(width);
        setHeight(height);
        for (int i = 0; i < menuButtons.length; i++) {
            menuButtons[i].setX(calculateButtonX(i));
            menuButtons[i].setY(calculateButtonY());
        }
        getChildByName("Copyright").setY(height - 31);
        GuiComponent version = getChildByName("Version");
        version.setX(width - version.getFont().getWidth(version.getText()) - 9);
        version.setY(height - 31);
    }

    private void playClickSound() {
        SoundUtils.play("clicksound");
    }

    private void openMinecraftScreen(net.minecraft.client.gui.screen.Screen screen) {
        MinecraftClient.getInstance().setScreen(screen);
        this.playClickSound();
    }

    private void openClientScreen(Screen screen) {
        Client.INSTANCE.screenProcessor.handle(screen);
        this.playClickSound();
    }

    private int calculateButtonX(int index) {
        return this.getWidth() / 2 - 305 + index * 128 + index * -6;
    }

    private int calculateButtonY() {
        return this.getHeight() / 2 + 14;
    }
}
