package io.github.sst.remake.gui.screen.clickgui;

import com.google.gson.JsonObject;
import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.GuiComponent;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.gui.framework.widget.Alert;
import io.github.sst.remake.gui.framework.widget.Image;
import io.github.sst.remake.gui.framework.widget.internal.AlertComponent;
import io.github.sst.remake.gui.framework.widget.internal.ComponentType;
import io.github.sst.remake.gui.screen.clickgui.config.ProfileScreen;
import io.github.sst.remake.gui.screen.clickgui.overlay.BrainFreezeOverlay;
import io.github.sst.remake.gui.screen.holder.ClickGuiHolder;
import io.github.sst.remake.gui.screen.holder.CosmeticsHolder;
import io.github.sst.remake.gui.screen.holder.PlayerMotionHolder;
import io.github.sst.remake.gui.screen.musicplayer.MusicPlayer;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.gui.BrainFreezeModule;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.java.RandomUtils;
import io.github.sst.remake.util.math.anim.AnimationUtils;
import io.github.sst.remake.util.math.anim.ease.EasingFunctions;
import io.github.sst.remake.util.math.anim.ease.QuadraticEasing;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.shader.ShaderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.Resources;
import io.github.sst.remake.util.client.yt.YtDlpUtils;
import io.github.sst.remake.util.system.VersionUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;
import org.newdawn.slick.opengl.font.TrueTypeFont;

import java.util.*;

public class ClickGuiScreen extends Screen implements IMinecraft {
    private final AnimationUtils openCloseAnimation;
    private boolean openState;
    private boolean animationActive;

    private final Map<Category, CategoryPanel> categoryPanels = new HashMap<>();
    public MusicPlayer musicPlayer;
    public ProfileScreen profileScreen;
    public BrainFreezeOverlay brainFreeze;
    public ModuleSettingsModal moduleSettingsModal;
    public CategoryPanel categoryPanel = null;
    public Alert dependencyAlert;
    private float themePillHover = 0.0F;
    private float themePillX, themePillY, themePillW, themePillH;

    public ClickGuiScreen() {
        super("JelloScreen");
        animationActive = animationActive | !openState;
        int x = 30;
        int y = 30;
        this.addToList(this.brainFreeze = new BrainFreezeOverlay(this, "brainFreeze"));

        for (Module module : Client.INSTANCE.moduleManager.modules) {
            if (!this.categoryPanels.containsKey(module.category)) {
                CategoryPanel categoryPanel = new CategoryPanel(this, x, y, module.category);
                this.categoryPanels.put(module.category, categoryPanel);
                this.addToList(categoryPanel);

                x += categoryPanel.getWidth() + 10;
                if (this.categoryPanels.size() % 5 == 0) {
                    x = 30;
                    y += categoryPanel.getHeight() - 20;
                }

                categoryPanel.addModuleClickListener(clickedModule -> this.addRunnable(() -> {
                    this.addToList(this.moduleSettingsModal = new ModuleSettingsModal(this, "settings", 0, 0, this.width, this.height, clickedModule));
                    this.moduleSettingsModal.setReAddChildren(true);
                }));
            }
        }

        this.addToList(this.musicPlayer = new MusicPlayer(this, "musicPlayer"));
        this.musicPlayer.setDraggable(true);
        this.musicPlayer.setSelfVisible(true);

        Image moreButton;
        this.addToList(moreButton = new Image(this, "more", this.getWidth() - 69, this.getHeight() - 55, 55, 41, Resources.MORE_ICON));

        moreButton.getTextColor().setPrimaryColor(ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.3F));
        moreButton.setListening(false);
        moreButton.onClick((parent, mouseButton) -> this.addRunnable(() -> {
            if (this.profileScreen != null && this.hasChild(this.profileScreen)) {
                this.queueChildRemoval(this.profileScreen);
            } else {
                this.addToList(this.profileScreen = new ProfileScreen(this, "morepopover", this.getWidth() - 14, this.getHeight() - 14));
                this.profileScreen.setReAddChildren(true);
            }
        }));

        // Bottom-right English shortcuts left of the three-dot button (same Image style):
        // Actions opens the PlayerMotion wheel editor, Cosmetics opens the cosmetics picker.
        ColorHelper navColor = new ColorHelper(
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.34F),
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.62F)
        );
        Image cosmeticsButton = new Image(this, "cosmeticsButton", 0, 0, 96, 41, Resources.NAV_COSMETICS, navColor);
        cosmeticsButton.setListening(false);
        cosmeticsButton.onClick((parent, mouseButton) -> client.send(
                () -> client.setScreen(new CosmeticsHolder(Text.literal("Cosmetics")))));
        this.addToList(cosmeticsButton);

        Image actionsButton = new Image(this, "actionsButton", 0, 0, 76, 41, Resources.NAV_ACTIONS, navColor);
        actionsButton.setListening(false);
        actionsButton.onClick((parent, mouseButton) -> client.send(
                () -> client.setScreen(new PlayerMotionHolder(Text.literal("PlayerMotion")))));
        this.addToList(actionsButton);
        layoutNavButtons();

        openCloseAnimation = new AnimationUtils(450, 125);
        ShaderUtils.applyBlurShader();
        ShaderUtils.setShaderRadiusRounded(openCloseAnimation.calcPercent());
    }

    /** Re-anchors the Actions/Cosmetics shortcuts to the bottom-right corner every frame. */
    private void layoutNavButtons() {
        GuiComponent deco = this.getChildByName("cosmeticsButton");
        GuiComponent actions = this.getChildByName("actionsButton");
        if (deco == null || actions == null) return;
        int decoW = 96;
        int actionsW = 76;
        int h = 41;
        int y = this.getHeight() - 55;
        int decoX = this.getWidth() - 69 - 10 - decoW;
        int actionX = decoX - 8 - actionsW;
        deco.setX(decoX);
        deco.setY(y);
        deco.setWidth(decoW);
        deco.setHeight(h);
        actions.setX(actionX);
        actions.setY(y);
        actions.setWidth(actionsW);
        actions.setHeight(h);
    }

    public void updateSideBar() {
        for (CategoryPanel panel : this.categoryPanels.values()) {
            panel.rebuildModuleList();
        }
    }

    public boolean checkMusicPlayerDependencies() {
        boolean hasPy = VersionUtils.hasPython3_11();
        boolean hasFF = VersionUtils.hasFFMPEG();
        boolean hasYtDlp = YtDlpUtils.isPrepared();

        if ((!hasPy || !hasFF || !hasYtDlp) && dependencyAlert == null) {
            addRunnable(() -> {
                List<AlertComponent> components = new ArrayList<>();
                components.add(new AlertComponent(ComponentType.HEADER, "Music", 40));
                components.add(new AlertComponent(ComponentType.FIRST_LINE, "Jello Music requires:", 20));
                if (!hasPy)
                    components.add(new AlertComponent(ComponentType.FIRST_LINE, "- Python 3.11+", 30));
                if (!hasFF)
                    components.add(new AlertComponent(ComponentType.FIRST_LINE, "- FFMPEG", 30));
                if (!hasYtDlp)
                    components.add(new AlertComponent(ComponentType.FIRST_LINE, "- yt-dlp (auto install failed)", 30));

                components.add(new AlertComponent(ComponentType.BUTTON, "Download", 55));
                showAlert(dependencyAlert = new Alert(this, "music", components.toArray(new AlertComponent[0])));
                dependencyAlert.onPress(interactiveWidget -> {
                    if (!hasPy)
                        Util.getOperatingSystem().open("https://www.python.org/downloads/release/python-31114/");

                    if (!hasFF)
                        Util.getOperatingSystem().open("https://ffmpeg.org/download.html");

                    if (!hasYtDlp)
                        Util.getOperatingSystem().open("https://github.com/yt-dlp/yt-dlp/releases/latest");
                });

                dependencyAlert.addCloseListener(thread -> new Thread(() -> addRunnable(() -> {
                    removeChildren(dependencyAlert);
                    dependencyAlert = null;
                })).start());

                dependencyAlert.setOpen(true);
            });

            return false;
        }

        return true;
    }

    @Override
    public void updatePanelDimensions(int mouseX, int mouseY) {
        layoutNavButtons();
        this.musicPlayer.setSelfVisible(this.musicPlayer.getWidth() < this.getWidth() && this.musicPlayer.getHeight() < this.getHeight());
        super.updatePanelDimensions(mouseX, mouseY);
        ShaderUtils.setShaderRadiusRounded(Math.min(1.0F, openCloseAnimation.calcPercent() * 4.0F));
        brainFreeze.setSelfVisible(Objects.requireNonNull(Client.INSTANCE.moduleManager.getModule(BrainFreezeModule.class)).enabled);

        if (profileScreen != null) {
            int xOver = mouseX - profileScreen.getAbsoluteX();
            int yOver = mouseY - profileScreen.getAbsoluteY();
            boolean conditionMet = xOver >= -10 && yOver >= -10;
            if (!conditionMet) {
                profileScreen.close();
            }
        }

        if (profileScreen != null && profileScreen.isClosed()) {
            removeChildren(profileScreen);
            profileScreen = null;
        }

        if (openCloseAnimation.direction == AnimationUtils.Direction.FORWARDS && moduleSettingsModal != null && !moduleSettingsModal.closing) {
            moduleSettingsModal.closing = true;
        }

        if (moduleSettingsModal != null && moduleSettingsModal.closing && moduleSettingsModal.scaleAnimation.calcPercent() == 0.0F) {
            addRunnable(() -> {
                removeChildren(moduleSettingsModal);
                moduleSettingsModal = null;
            });
        }

        if (animationActive) {
            AnimationUtils.Direction direction = openCloseAnimation.direction;
            openCloseAnimation.changeDirection(!openState ? AnimationUtils.Direction.BACKWARDS : AnimationUtils.Direction.FORWARDS);

            if (openCloseAnimation.calcPercent() <= 0.0F && openState) {
                openState = false;
                handleAnimationCompletion(openState);
            } else if (openCloseAnimation.calcPercent() >= 1.0F && openCloseAnimation.direction == direction) {
                openState = true;
                handleAnimationCompletion(openState);
            }
        }

        if (animationActive && openState) {
            ShaderUtils.resetShader();
        }
    }

    @Override
    public int getFPS() {
        return Math.max(1, MinecraftClient.getInstance().getCurrentFps());
    }

    @Override
    public JsonObject toPersistedConfig(JsonObject config) {
        ShaderUtils.resetShader();
        return super.toPersistedConfig(config);
    }

    private void handleAnimationCompletion(boolean started) {
        animationActive = false;
        if (!started) {
            client.setScreen(null);
        }
    }

    @Override
    public boolean onMouseDown(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && themePillW > 0.0F
                && mouseX >= themePillX && mouseX <= themePillX + themePillW
                && mouseY >= themePillY && mouseY <= themePillY + themePillH) {
            io.github.sst.remake.util.system.io.audio.SoundUtils.play("clicksound");
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyTheme(
                    io.github.sst.remake.util.client.ClientVisualTheme.AETHERIS, true);
            return true;
        }
        if (mouseButton <= 1) {
            return super.onMouseDown(mouseX, mouseY, mouseButton);
        } else {
            keyPressed(mouseButton);
            return false;
        }
    }

    @Override
    public void keyPressed(int keyCode) {
        super.keyPressed(keyCode);
        int keyBindForClickGui = Client.INSTANCE.bindProcessor.getKeybindFor(ClickGuiHolder.class);
        if (keyCode == keyBindForClickGui && animationActive) {
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == keyBindForClickGui && this.moduleSettingsModal == null && !this.hasFocusedTextField()) {
            if (animationActive) {
                openState = !openState;
            }

            animationActive = true;
        }
    }

    public float computeOpenCloseEasing(float progress, float period) {
        return openCloseAnimation.direction != AnimationUtils.Direction.FORWARDS
                ? (float) (Math.pow(2.0, -10.0F * progress) * Math.sin((double) (progress - period / 4.0F) * (Math.PI * 2) / (double) period) + 1.0)
                : QuadraticEasing.easeOutQuad(progress, 0.0F, 1.0F, 1.0F);
    }

    @Override
    public void draw(float partialTicks) {
        float openCloseProgress = openCloseAnimation.calcPercent();

        float openCloseFactor = (animationActive && !openState)
                ? this.computeOpenCloseEasing(openCloseProgress, 0.8F) * 0.5F + 0.5F
                : (!animationActive ? 1.0F : this.computeOpenCloseEasing(openCloseProgress, 1.0F));

        float backgroundAlpha = 0.2F * partialTicks * openCloseFactor;

        RenderUtils.drawRoundedRect(
                (float) this.x,
                (float) this.y,
                (float) (this.x + this.width),
                (float) (this.y + this.height),
                ColorHelper.applyAlpha(ClientColors.BLACK, backgroundAlpha)
        );

        float contentFadeMultiplier = 1.0F;

        if (this.moduleSettingsModal != null) {
            float modalFadeProgress = this.moduleSettingsModal.fadeAnimation.calcPercent();

            float modalEasedScale = EasingFunctions.easeOutBack(modalFadeProgress, 0.0F, 1.0F, 1.0F);
            if (this.moduleSettingsModal.fadeAnimation.direction == AnimationUtils.Direction.FORWARDS) {
                modalEasedScale = AnimationUtils.easeInCubic(modalFadeProgress, 0.0F, 1.0F, 1.0F);
            }

            contentFadeMultiplier -= modalFadeProgress * 0.1F;
            openCloseFactor *= 1.0F + modalEasedScale * 0.2F;
        }

        int navLeft = this.width - 69 - 10 - 96 - 8 - 76;
        // One-click borderless theme switch pill ("Jello Next") cleanly anchored left of Actions/Cosmetics
        themePillW = 92.0F;
        themePillH = 28.0F;
        themePillX = navLeft - 14.0F - themePillW;
        themePillY = this.height - 48.0F;
        boolean overThemePill = getMouseX() >= themePillX && getMouseX() <= themePillX + themePillW
                && getMouseY() >= themePillY && getMouseY() <= themePillY + themePillH;
        themePillHover += ((overThemePill ? 1.0F : 0.0F) - themePillHover) * 0.18F;
        float pillAlpha = RandomUtils.clamp01(openCloseFactor);
        RenderUtils.drawSmoothRoundedRect(themePillX, themePillY, themePillW, themePillH, 14.0F,
                ColorHelper.applyAlpha(ClientColors.BLACK, (0.30F + 0.18F * themePillHover) * pillAlpha));
        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_14,
                themePillX + themePillW * 0.5F,
                themePillY + themePillH * 0.5F,
                "Jello Next",
                ColorHelper.applyAlpha(-1, (0.76F + 0.22F * themePillHover) * pillAlpha),
                io.github.sst.remake.util.render.font.FontAlignment.CENTER,
                io.github.sst.remake.util.render.font.FontAlignment.CENTER
        );

        if (Client.INSTANCE.configManager.currentProfile != null && !Client.INSTANCE.notificationProcessor.isRendering()) {
            String profileName = Client.INSTANCE.configManager.currentProfile.name;
            RenderUtils.drawString(
                    FontUtils.HELVETICA_LIGHT_20,
                    (float) (themePillX - 14 - FontUtils.HELVETICA_LIGHT_20.getWidth(profileName)),
                    (float) (this.height - 47),
                    profileName,
                    ColorHelper.applyAlpha(
                            ClientColors.LIGHT_GRAY,
                            0.5F * RandomUtils.clamp01(openCloseFactor)
                    )
            );
        }

        for (GuiComponent child : this.getChildren()) {
            float translateX = (float) (child.getX() + child.getWidth() / 2 - client.getWindow().getWidth() / 2)
                    * (1.0F - openCloseFactor) * 0.5F;
            float translateY = (float) (child.getY() + child.getHeight() / 2 - client.getWindow().getHeight() / 2)
                    * (1.0F - openCloseFactor) * 0.5F;

            child.setTranslate((int) translateX, (int) translateY);
            child.setScale(1.5F - openCloseFactor * 0.5F, 1.5F - openCloseFactor * 0.5F);
        }

        super.draw(partialTicks * Math.min(1.0F, openCloseFactor) * contentFadeMultiplier);

        if (this.categoryPanel != null) {
            this.categoryPanel.setReAddChildren(false);
        }
    }
}