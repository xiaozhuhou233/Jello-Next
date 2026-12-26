package io.github.sst.remake.module.impl.gui;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.game.combat.RotationUtils;
import io.github.sst.remake.util.math.anim.AnimationUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.math.vec.VecUtils;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import org.lwjgl.opengl.GL11;

import java.util.List;

@SuppressWarnings({"deprecation", "unused"})
public class RearViewModule extends Module {
    public static boolean RENDERING_REAR_VIEW = false;

    private final AnimationUtils visibilityAnimation = new AnimationUtils(230, 200, AnimationUtils.Direction.BACKWARDS);
    private Framebuffer rearViewFramebuffer;
    private int smartVisibilityTicks = 0;

    private final BooleanSetting showInGui = new BooleanSetting("Show in GUI", "Makes the Rear View visible in guis", false);
    private final BooleanSetting smartVisibility = new BooleanSetting("Smart visibility", "Only pops up when a player is behind you", false);
    private final SliderSetting size = new SliderSetting("Size", "Width", 400, 120, 1000, 1);

    public RearViewModule() {
        super("RearView", "Lets you see what's going on behind you.", Category.GUI);
    }

    @Override
    public void onDisable() {
        if (rearViewFramebuffer != null) {
            rearViewFramebuffer.delete();
            rearViewFramebuffer = null;
        }
        smartVisibilityTicks = 0;
    }

    public void capture(net.minecraft.client.render.RenderTickCounter counter) {
        if (!enabled || client.player == null || client.options.hudHidden) return;
        if (smartVisibility.value ? smartVisibilityTicks == 0 : client.currentScreen != null && !showInGui.value) return;
        var source = client.getFramebuffer();
        int width = source.textureWidth, height = source.textureHeight;
        if (rearViewFramebuffer == null) {
            rearViewFramebuffer = new net.minecraft.client.gl.SimpleFramebuffer("Jello rear view", width, height, false);
        } else if (rearViewFramebuffer.textureWidth != width || rearViewFramebuffer.textureHeight != height) {
            rearViewFramebuffer.resize(width, height);
        }
        var camera = client.gameRenderer.getCamera();
        float yaw = camera.getYaw(), pitch = camera.getPitch();
        try {
            RENDERING_REAR_VIEW = true;
            camera.setRotation(yaw + 180, pitch);
            client.gameRenderer.renderWorld(counter);
            com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder()
                    .copyTextureToTexture(source.getColorAttachment(), rearViewFramebuffer.getColorAttachment(),
                            0, 0, 0, 0, 0, width, height);
        } finally {
            camera.setRotation(yaw, pitch);
            RENDERING_REAR_VIEW = false;
        }
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        if (event.isPost()) return;
        if (!smartVisibility.value) {
            return;
        }

        List<PlayerEntity> nearbyPlayersBehindYou = client.world.getEntitiesByClass(
                PlayerEntity.class,
                client.player.getBoundingBox().expand(14.0),
                player -> player.distanceTo(client.player) < 12.0F
                        && !isEntityWithinViewAngle(player)
                        && client.player != player
        );

        if (nearbyPlayersBehindYou.isEmpty()) {
            if (smartVisibilityTicks > 0) {
                smartVisibilityTicks--;
            }
        } else {
            smartVisibilityTicks = 5;
        }
    }

    @Subscribe
    public void onRender(RenderClient2DEvent event) {
        if (client.options.hudHidden) return;
        if (VisualThemeModule.isAetheris()) return;
        boolean inChat = client.currentScreen instanceof ChatScreen;
        if (rearViewFramebuffer == null && !inChat) return;

        if (inChat) {
            visibilityAnimation.changeDirection(AnimationUtils.Direction.BACKWARDS);
        } else if (!smartVisibility.value) {
            boolean inScreenAndNotAllowed = client.currentScreen != null && !showInGui.value;
            visibilityAnimation.changeDirection(inScreenAndNotAllowed
                    ? AnimationUtils.Direction.FORWARDS
                    : AnimationUtils.Direction.BACKWARDS);
        } else {
            visibilityAnimation.changeDirection(smartVisibilityTicks <= 0
                    ? AnimationUtils.Direction.FORWARDS
                    : AnimationUtils.Direction.BACKWARDS);
        }

        float aspectRatio = (float) client.getWindow().getWidth() / (float) Math.max(1, client.getWindow().getHeight());

        int rearViewWidth = size.value.intValue();
        int rearViewHeight = Math.max(40, (int) ((float) rearViewWidth / aspectRatio));

        int padding = 10;
        int defaultX = io.github.sst.remake.processor.impl.HudProcessor.hudWidth() - padding - rearViewWidth;
        int defaultY = io.github.sst.remake.processor.impl.HudProcessor.hudHeight() - padding - rearViewHeight;
        int[] pos = Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                "RearView", rearViewWidth, rearViewHeight, defaultX, defaultY
        );

        float anim = inChat ? 1.0F : visibilityAnimation.calcPercent();
        if (anim == 0.0F) {
            return;
        }

        float slideFactor;
        if (inChat) {
            slideFactor = 1.0F;
        } else if (visibilityAnimation.direction != AnimationUtils.Direction.BACKWARDS) {
            slideFactor = (float) VecUtils.interpolate(anim, 0.49, 0.59, 0.16, 1.04);
        } else {
            slideFactor = (float) VecUtils.interpolate(anim, 0.3, 0.88, 0.47, 1.0);
        }

        float x = pos[0];
        float y = pos[1] + (1.0F - slideFactor) * (rearViewHeight + padding);

        RenderUtils.drawRoundedRect(
                x,
                y,
                (float) rearViewWidth,
                (float) (rearViewHeight - 1),
                14.0F,
                anim
        );

        if (rearViewFramebuffer == null || !(rearViewFramebuffer.getColorAttachment() instanceof net.minecraft.client.texture.GlTexture texture)) {
            if (inChat) {
                RenderUtils.drawSmoothRoundedRect(x, y, rearViewWidth, rearViewHeight, 6.0F,
                        ColorHelper.applyAlpha(ClientColors.BLACK, 0.36F));
                RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, x + rearViewWidth * 0.5F, y + rearViewHeight * 0.5F,
                        "RearView", ColorHelper.applyAlpha(-1, 0.78F), FontAlignment.CENTER, FontAlignment.CENTER);
            }
            return;
        }
        int prev = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        StateManager.bindTexture(GL11.GL_TEXTURE_2D, texture.getGlId());
        StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1,1,1,1);
        StateManager.begin(GL11.GL_QUADS);
        StateManager.texCoord2f(0,1);
        StateManager.vertex2f(x,y);
        StateManager.texCoord2f(0,0);
        StateManager.vertex2f(x,y+rearViewHeight);
        StateManager.texCoord2f(1,0);
        StateManager.vertex2f(x+rearViewWidth,y+rearViewHeight);
        StateManager.texCoord2f(1,1);
        StateManager.vertex2f(x+rearViewWidth,y);
        StateManager.end();
        StateManager.bindTexture(GL11.GL_TEXTURE_2D, prev);
    }

    private boolean isEntityWithinViewAngle(LivingEntity targetEntity) {
        float yawToTarget = RotationUtils.getRotationsToEntityFrom(
                targetEntity,
                client.player.getX(),
                client.player.getY(),
                client.player.getZ()
        )[0];

        return RotationUtils.getWrappedAngleDifference(client.player.yaw, yawToTarget) <= 90.0F;
    }

}
