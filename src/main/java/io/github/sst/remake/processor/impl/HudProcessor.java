package io.github.sst.remake.processor.impl;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.render.Render2DEvent;
import io.github.sst.remake.gui.screen.aetheris.AetherisHudRenderer;
import io.github.sst.remake.module.impl.gui.FadeModule;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.processor.Processor;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.client.HudLayoutManager;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.image.Resources;
import io.github.sst.remake.util.render.shader.ShaderUtils;
import net.minecraft.network.packet.s2c.play.CloseScreenS2CPacket;
import org.lwjgl.opengl.GL11;


public final class HudProcessor extends Processor implements IMinecraft {
    private static float activeHudScale = 1.0F;

    public final HudLayoutManager hudLayoutManager = new HudLayoutManager();
    public final AetherisHudRenderer aetherisHud = new AetherisHudRenderer();

    public static float currentHudScale() {
        return activeHudScale;
    }

    public static int hudWidth() {
        var win = net.minecraft.client.MinecraftClient.getInstance().getWindow();
        return Math.max(1, Math.round(win.getWidth() / Math.max(0.1F, activeHudScale)));
    }

    public static int hudHeight() {
        var win = net.minecraft.client.MinecraftClient.getInstance().getWindow();
        return Math.max(1, Math.round(win.getHeight() / Math.max(0.1F, activeHudScale)));
    }

    @Override
    public void init() {
        super.init();
        Client.BUS.register(hudLayoutManager);
    }

    @Override
    public void shutdown() {
        Client.BUS.unregister(hudLayoutManager);
        super.shutdown();
    }

    @Subscribe(priority = Priority.HIGH)
    public void onRender(Render2DEvent event) {
        var window = client.getWindow();
        if (window.getWidth() <= 0 || window.getHeight() <= 0 || window.hasZeroWidthOrHeight()) return;
        Client.INSTANCE.screenProcessor.syncWindowSize();
        StateManager.pushMatrix();

        // Jello uses GLFW window coordinates, just like Mouse.getX/Y. The projection uses
        // Minecraft's independently rounded GUI width and height, including odd-sized windows.
        StateManager.scaled((double) window.getScaledWidth() / window.getWidth(),
                (double) window.getScaledHeight() / window.getHeight(), 1.0);
        StateManager.disableDepthTest();
        StateManager.pushMatrix();
        StateManager.translatef(0.0F, 0.0F, 1000.0F);

        if (client.world != null && client.player != null && !client.options.hudHidden) {
            float hudScale = VisualThemeModule.hudScaleFactor();
            activeHudScale = hudScale;
            int hudW = Math.max(1, Math.round(window.getWidth() / hudScale));
            int hudH = Math.max(1, Math.round(window.getHeight() / hudScale));

            StateManager.pushMatrix();
            StateManager.scalef(hudScale, hudScale, 1.0F);
            try {
                StateManager.disable(GL11.GL_LIGHTING);
                int x = 0;
                int y = 0;

                int imageWidth = 170;

                if (client.getDebugHud().shouldShowDebugHud()) {
                    x = hudW / 2 - imageWidth / 2;
                }

                if (!io.github.sst.remake.module.impl.render.MvpOutroModule.shouldHideHud() && !VisualThemeModule.isAetheris()) {
                    var watermarkTex = !(Client.INSTANCE.screenProcessor.scaleFactor * hudScale > 1.05F)
                            ? Resources.WATERMARK
                            : Resources.WATERMARK_2X;
                    if (FadeModule.isActive()) {
                        float wx = (float) x;
                        float wy = (float) y;
                        float dx1 = FadeModule.shadowOffsetX(wx + 24.0F, wy + 28.0F) * 1.4F;
                        float dy1 = FadeModule.shadowOffsetY(wx + 24.0F, wy + 28.0F) * 1.1F;
                        float a1 = FadeModule.shadowAlpha(0.24F, wx + 24.0F, wy + 28.0F);

                        float dx2 = FadeModule.shadowOffsetX(wx + 140.0F, wy + 68.0F) * -1.2F;
                        float dy2 = FadeModule.shadowOffsetY(wx + 140.0F, wy + 68.0F) * 1.1F;
                        float a2 = FadeModule.shadowAlpha(0.18F, wx + 140.0F, wy + 68.0F);

                        float shadowScale = Math.min(1.8F, VisualThemeModule.shadowStrengthFactor() / 0.65F);
                        if (shadowScale > 0.005F) {
                            RenderUtils.drawImage(
                                    wx - 32.0F + dx1,
                                    wy - 22.0F + dy1 + VisualThemeModule.shadowOffsetYPx(),
                                    234.0F,
                                    146.0F,
                                    Resources.SHADOW,
                                    ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, Math.min(0.85F, a1 * shadowScale))
                            );
                            RenderUtils.drawImage(
                                    wx - 16.0F + dx2,
                                    wy - 14.0F + dy2 + VisualThemeModule.shadowOffsetYPx(),
                                    210.0F,
                                    132.0F,
                                    Resources.SHADOW,
                                    ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, Math.min(0.85F, a2 * shadowScale))
                            );
                        }

                        RenderUtils.drawImage(wx, wy, 170.0F, 104.0F, watermarkTex);
                    } else {
                        RenderUtils.drawImage((float) x, y, 170.0F, 104.0F, watermarkTex);
                    }
                }

                hudLayoutManager.beginFrame(hudW, hudH, hudScale);
                new io.github.sst.remake.event.impl.game.render.RenderHudEvent().call();
                new RenderClient2DEvent().call();
                aetherisHud.render(hudW, hudH);
                hudLayoutManager.renderChatOverlay(hudW, hudH);
            } finally {
                activeHudScale = 1.0F;
                StateManager.popMatrix();
            }
        }

        if (Client.INSTANCE.screenProcessor.currentScreen != null && client.getOverlay() == null) {
            Client.INSTANCE.screenProcessor.currentScreen.draw(1.0F);
        }

        StateManager.popMatrix();
        StateManager.enableDepthTest();


        StateManager.popMatrix();
    }

    @Subscribe
    public void onPacketReceive(ReceivePacketEvent event) {
        if (event.packet instanceof CloseScreenS2CPacket) {
            client.execute(ShaderUtils::resetShader);
        }
    }

    public static void registerBlurArea(int x, int y, int width, int height) {
        StateManager.requestBlur();
    }

    public static void renderFinalBlur() {
        StateManager.drawBlur();
    }
}
