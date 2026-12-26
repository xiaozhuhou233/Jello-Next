package io.github.sst.remake.module.impl.gui;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.render.RenderLevelEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.gui.screen.clickgui.ClickGuiScreen;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.combat.KillAuraModule;
import io.github.sst.remake.module.impl.player.TeamsModule;
import io.github.sst.remake.module.impl.render.MvpOutroModule;
import io.github.sst.remake.processor.impl.HudProcessor;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.game.world.EntityUtils;
import io.github.sst.remake.util.math.anim.AnimationUtils;
import io.github.sst.remake.util.math.anim.ease.EasingFunctions;
import io.github.sst.remake.util.math.anim.ease.QuadraticEasing;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.CoreRenderer;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

import java.awt.*;
import java.util.Locale;

/**
 * Sigma Jello frosted-glass TargetHUD:
 * - Left: target player head avatar (with hit-flash tint).
 * - Middle: Jello client font target name and numeric HP readout.
 * - Right: 2x2 grid of the target's equipped armor icons (Helmet/Chestplate + Leggings/Boots).
 * - Background: full-card Jello TabGUI-style frosted glass where the left filled portion
 *   (0..healthRatio) is deeper frosted glass and the remaining right portion is lighter frosted glass.
 */
public final class TargetHudModule extends Module {
    public final BooleanSetting blur = new BooleanSetting("Blur", "Backdrop blur behind the TargetHUD card", true)
            .group("Display");
    public final BooleanSetting trackCrosshair = new BooleanSetting("Track Aim", "Show entities under crosshair when KillAura has no target", true)
            .group("Display");
    public final ModeSetting positionMode = new ModeSetting(
            "Position Mode",
            "Fixed HUD slot, or follow the target on its side or above its head",
            0,
            "Fixed", "Target Side", "Target Above"
    ).group("Position");
    public final SliderSetting offsetX = new SliderSetting("Offset X", "Horizontal offset from screen center", 28, -400, 400, 2)
            .group("Position")
            .hide(() -> !"Fixed".equals(positionMode.value));
    public final SliderSetting offsetY = new SliderSetting("Offset Y", "Vertical offset from screen center", 26, -300, 300, 2)
            .group("Position")
            .hide(() -> !"Fixed".equals(positionMode.value));

    private final AnimationUtils visibilityAnim = new AnimationUtils(220, 180, AnimationUtils.Direction.FORWARDS);
    private LivingEntity activeTarget;
    private long lastSeenTargetMs;
    private float animatedHealthRatio = 1.0f;
    private float trailingHealthRatio = 1.0f;
    private long lastFrameNs;
    private float smoothFollowX = Float.NaN;
    private float smoothFollowY = Float.NaN;

    private int lastCardX;
    private int lastCardY;
    private int lastCardW;
    private int lastCardH;

    public TargetHudModule() {
        super(Category.GUI, "TargetHUD", "Displays target avatar, HP, armor, and full-card frosted glass health fill.");
        offsetX.addListener(s -> Client.INSTANCE.hudProcessor.hudLayoutManager.resetWidget("TargetHUD"));
        offsetY.addListener(s -> Client.INSTANCE.hudProcessor.hudLayoutManager.resetWidget("TargetHUD"));
    }

    @Override
    public void onDisable() {
        resetState();
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        resetState();
    }

    private void resetState() {
        activeTarget = null;
        lastSeenTargetMs = 0L;
        animatedHealthRatio = 1.0f;
        trailingHealthRatio = 1.0f;
        lastFrameNs = 0L;
        smoothFollowX = Float.NaN;
        smoothFollowY = Float.NaN;
        visibilityAnim.changeDirection(AnimationUtils.Direction.FORWARDS);
    }

    public LivingEntity getDisplayedTarget() {
        return activeTarget;
    }

    @Subscribe
    public void onRenderLevel(RenderLevelEvent event) {
        if (client.player == null || client.world == null || client.options.hudHidden) return;
        if (MvpOutroModule.shouldHideHud()) return;
        if (!blur.value || !Client.INSTANCE.configManager.hqBlur) return;
        if (activeTarget != null && lastCardW > 0 && lastCardH > 0) {
            HudProcessor.registerBlurArea(lastCardX, lastCardY, lastCardW, lastCardH);
        }
    }

    @Subscribe
    public void onRender2D(RenderClient2DEvent event) {
        if (client.player == null || client.world == null || client.options.hudHidden) return;
        if (MvpOutroModule.shouldHideHud()) return;

        LivingEntity candidate = resolveTarget();
        long nowMs = System.currentTimeMillis();
        if (candidate != null) {
            if (activeTarget != candidate) {
                float maxHp = Math.max(1.0f, candidate.getMaxHealth());
                float ratio = MathHelper.clamp(candidate.getHealth() / maxHp, 0.0f, 1.0f);
                animatedHealthRatio = ratio;
                trailingHealthRatio = ratio;
                smoothFollowX = Float.NaN;
                smoothFollowY = Float.NaN;
            }
            activeTarget = candidate;
            lastSeenTargetMs = nowMs;
            visibilityAnim.changeDirection(AnimationUtils.Direction.BACKWARDS);
        } else if (activeTarget != null && nowMs - lastSeenTargetMs > 650L) {
            visibilityAnim.changeDirection(AnimationUtils.Direction.FORWARDS);
        }

        float progress = visibilityAnim.calcPercent();
        if (activeTarget == null || progress <= 0.01f) {
            if (progress <= 0.01f) activeTarget = null;
            return;
        }

        long nowNs = System.nanoTime();
        float dt = lastFrameNs == 0L ? 0.016f : MathHelper.clamp((nowNs - lastFrameNs) / 1_000_000_000.0f, 0.001f, 0.1f);
        lastFrameNs = nowNs;

        float maxHp = Math.max(1.0f, activeTarget.getMaxHealth());
        float hp = Math.max(0.0f, activeTarget.getHealth());
        float absorption = Math.max(0.0f, activeTarget.getAbsorptionAmount());
        float targetRatio = MathHelper.clamp(hp / maxHp, 0.0f, 1.0f);

        float healthLerp = MathHelper.clamp(dt * 12.0f, 0.0f, 1.0f);
        float trailLerp = MathHelper.clamp(dt * 3.8f, 0.0f, 1.0f);
        animatedHealthRatio += (targetRatio - animatedHealthRatio) * healthLerp;
        if (trailingHealthRatio > animatedHealthRatio) {
            trailingHealthRatio += (animatedHealthRatio - trailingHealthRatio) * trailLerp;
        } else {
            trailingHealthRatio = animatedHealthRatio;
        }

        String displayName = activeTarget.getName().getString();
        if (displayName.isEmpty()) displayName = "Target";
        if (displayName.length() > 18) displayName = displayName.substring(0, 17) + "…";

        String hpText = absorption > 0.1f
                ? String.format(Locale.US, "%.1f HP +%.1f", hp, absorption)
                : String.format(Locale.US, "%.1f HP", hp);

        int padX = 8;
        int padY = 8;
        int avatarSize = 48;
        int armorIconSize = 18;
        int armorGap = 4;
        int armorGridSize = armorIconSize * 2 + armorGap; // 40px
        int cardHeight = avatarSize + padY * 2; // 64px
        float cardRadius = 7.5f;

        int nameW = FontUtils.HELVETICA_LIGHT_25.getWidth(displayName);
        int hpW = FontUtils.HELVETICA_LIGHT_18.getWidth(hpText);
        int textColW = Math.max(88, Math.max(nameW, hpW));

        int cardWidth = Math.max(222, Math.min(308, padX + avatarSize + 12 + textColW + 18 + armorGridSize + padX));

        int screenW = HudProcessor.hudWidth();
        int screenH = HudProcessor.hudHeight();
        int defaultX = Math.max(8, Math.min(screenW - cardWidth - 8, Math.round(screenW * 0.5f + offsetX.value)));
        int defaultY = Math.max(8, Math.min(screenH - cardHeight - 8, Math.round(screenH * 0.5f + offsetY.value)));
        int[] fixedPos = Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                "TargetHUD", cardWidth, cardHeight, defaultX, defaultY
        );
        int x;
        int y;
        boolean followMode = !"Fixed".equals(positionMode.value) && activeTarget != client.player;
        if (followMode) {
            float[] anchor = resolveTargetFollowAnchor(activeTarget, cardWidth, cardHeight, screenW, screenH);
            float goalX = (anchor != null) ? anchor[0] : (float) fixedPos[0];
            float goalY = (anchor != null) ? anchor[1] : (float) fixedPos[1];
            if (Float.isNaN(smoothFollowX) || Float.isNaN(smoothFollowY)) {
                smoothFollowX = goalX;
                smoothFollowY = goalY;
            } else {
                float k = 1.0F - (float) Math.exp(-16.0F * dt);
                smoothFollowX += (goalX - smoothFollowX) * k;
                smoothFollowY += (goalY - smoothFollowY) * k;
            }
            x = Math.round(smoothFollowX);
            y = Math.round(smoothFollowY);
        } else {
            smoothFollowX = Float.NaN;
            smoothFollowY = Float.NaN;
            x = fixedPos[0];
            y = fixedPos[1];
        }

        lastCardX = x;
        lastCardY = y;
        lastCardW = cardWidth;
        lastCardH = cardHeight;

        float easedScale = visibilityAnim.direction == AnimationUtils.Direction.BACKWARDS
                ? 0.90f + 0.10f * EasingFunctions.easeOutBack(progress, 0.0f, 1.0f, 1.0f)
                : 0.92f + 0.08f * QuadraticEasing.easeInQuad(progress, 0.0f, 1.0f, 1.0f);
        float alpha = MathHelper.clamp(progress, 0.0f, 1.0f);
        boolean useBlur = blur.value && Client.INSTANCE.configManager.hqBlur;

        if (VisualThemeModule.isAetheris()) {
            renderAetherisTargetHud(x, y, cardWidth, cardHeight, avatarSize, padX, padY,
                    armorIconSize, armorGap, armorGridSize, displayName, hpText, easedScale, alpha);
            return;
        }

        StateManager.pushMatrix();
        float centerX = x + cardWidth * 0.5f;
        float centerY = y + cardHeight * 0.5f;
        StateManager.translatef(centerX, centerY, 0.0f);
        StateManager.scalef(easedScale, easedScale, 1.0f);
        StateManager.translatef(-centerX, -centerY, 0.0f);

        // 0. Pixel-aligned adjustable soft drop shadow + palette-tinted luminous bloom behind the card
        VisualThemeModule.drawAlignedShadow((float) x, (float) y, (float) cardWidth, (float) cardHeight, cardRadius, 0.55f * alpha);
        VisualThemeModule.drawAlignedBloom((float) x, (float) y, (float) cardWidth, (float) cardHeight, cardRadius,
                io.github.sst.remake.gui.screen.aetheris.AetherisPalette.primary(), 0.42f * alpha);

        // 1..3. Clip blur + lighter glass base + trailing damage + deeper frosted HP fill cleanly to rounded card shape
        RenderUtils.beginRoundedStencil((float) x, (float) y, (float) cardWidth, (float) cardHeight, cardRadius);
        try {
            if (useBlur) {
                HudProcessor.renderFinalBlur();
                RenderUtils.drawRect(
                        (float) x, (float) y, (float) cardWidth, (float) cardHeight,
                        ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY_2, 0.06f * alpha)
                );
                RenderUtils.drawRect(
                        (float) x, (float) y, (float) cardWidth, (float) cardHeight,
                        ColorHelper.applyAlpha(new Color(235, 242, 252).getRGB(), 0.09f * alpha)
                );
            } else {
                RenderUtils.drawRect(
                        (float) x, (float) y, (float) cardWidth, (float) cardHeight,
                        ColorHelper.applyAlpha(new Color(148, 160, 178).getRGB(), 0.36f * alpha)
                );
            }

            float fillW = MathHelper.clamp(cardWidth * animatedHealthRatio, 0.0f, (float) cardWidth);
            float trailW = MathHelper.clamp(cardWidth * trailingHealthRatio, 0.0f, (float) cardWidth);
            if (trailW > fillW + 0.5f) {
                RenderUtils.drawRect(
                        x + fillW,
                        (float) y,
                        trailW - fillW,
                        (float) cardHeight,
                        ColorHelper.applyAlpha(ClientColors.BLACK, 0.10f * alpha)
                );
            }

            // Deeper frosted glass health fill spanning FULL height (left 0..fillW = active HP; right = missing HP)
            if (fillW > 0.5f) {
                float deepAlpha = useBlur ? 0.25f : 0.31f;
                RenderUtils.drawRect(
                        (float) x,
                        (float) y,
                        fillW,
                        (float) cardHeight,
                        ColorHelper.applyAlpha(ClientColors.BLACK, deepAlpha * alpha)
                );

                // Subtle Jello TabGUI inner top/bottom depth shadows inside the filled HP region
                ScissorUtils.startScissorRect((float) x, (float) y, fillW, (float) cardHeight);
                int innerShadowTint = ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.22f * alpha);
                RenderUtils.drawImage((float) x, (float) y, fillW, 12.0f, Resources.SHADOW_BOTTOM, innerShadowTint);
                RenderUtils.drawImage((float) x, (float) (y + cardHeight - 12), fillW, 12.0f, Resources.SHADOW_TOP, innerShadowTint);
                ScissorUtils.restoreScissor();

                if (animatedHealthRatio < 0.992f) {
                    RenderUtils.drawImage(
                            x + fillW - 1.0f,
                            (float) y,
                            8.0f,
                            (float) cardHeight,
                            Resources.SHADOW_LEFT,
                            ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.16f * alpha)
                    );
                }
            }
        } finally {
            RenderUtils.endRoundedStencil();
        }

        // 5. Left: Gently rounded Target Head Avatar (48x48)
        int avatarX = x + padX;
        int avatarY = y + padY;
        float hurtProgress = activeTarget.maxHurtTime > 0
                ? MathHelper.clamp((float) activeTarget.hurtTime / (float) activeTarget.maxHurtTime, 0.0f, 1.0f)
                : 0.0f;

        float headScale = 1.0f - hurtProgress * 0.07f;
        float headDrawSize = avatarSize * headScale;
        float headDrawX = avatarX + (avatarSize - headDrawSize) * 0.5f;
        float headDrawY = avatarY + (avatarSize - headDrawSize) * 0.5f;

        RenderUtils.beginRoundedStencil(headDrawX, headDrawY, headDrawSize, headDrawSize, 5.0f);
        try {
            if (activeTarget instanceof AbstractClientPlayerEntity targetPlayer) {
                Identifier skinId = targetPlayer.getSkin().body().texturePath();
                CoreRenderer.drawPlayerHead(skinId, headDrawX, headDrawY, headDrawSize, alpha, hurtProgress);
            } else {
                RenderUtils.drawRect(
                        (float) avatarX,
                        (float) avatarY,
                        (float) avatarSize,
                        (float) avatarSize,
                        ColorHelper.applyAlpha(ClientColors.BLACK, 0.28f * alpha)
                );
                String initial = displayName.substring(0, 1).toUpperCase(Locale.ROOT);
                int tint = hurtProgress > 0.05f
                        ? ColorHelper.blendColors(new Color(244, 63, 94).getRGB(), -1, hurtProgress * 0.7f)
                        : FadeModule.whiteColor(avatarX, avatarY, alpha);
                RenderUtils.drawString(
                        FontUtils.HELVETICA_LIGHT_25,
                        avatarX + avatarSize * 0.5f,
                        avatarY + avatarSize * 0.5f - 1.0f,
                        initial,
                        ColorHelper.applyAlpha(tint, alpha),
                        FontAlignment.CENTER,
                        FontAlignment.CENTER
                );
            }
        } finally {
            RenderUtils.endRoundedStencil();
        }

        // 6. Middle: Balanced Jello Client Font Name (HELVETICA_LIGHT_25) + HP (HELVETICA_LIGHT_18), vertically centered
        int textX = avatarX + avatarSize + 12;
        int nameH = FontUtils.HELVETICA_LIGHT_25.getHeight(displayName);
        int hpH = FontUtils.HELVETICA_LIGHT_18.getHeight(hpText);
        int lineGap = 1;
        float textBlockTop = y + (cardHeight - (nameH + lineGap + hpH)) * 0.5f - 1.0f;
        float nameY = textBlockTop;
        float hpY = textBlockTop + nameH + lineGap;

        int nameColor = FadeModule.whiteColor(-1, textX, nameY, 0.96f * alpha);
        int hpColor = FadeModule.whiteColor(ClientColors.LIGHT_GRAY, textX, hpY, 0.80f * alpha);

        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_25, (float) textX, nameY, displayName, nameColor);
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, (float) textX, hpY, hpText, hpColor);

        // 7. Right: 2x2 Equipped Armor Icons (Helmet/Chestplate on left col, Leggings/Boots on right col)
        int armorStartX = x + cardWidth - padX - armorGridSize;
        int armorStartY = y + (cardHeight - armorGridSize) / 2;

        ItemStack helmet = activeTarget.getEquippedStack(EquipmentSlot.HEAD);
        ItemStack chestplate = activeTarget.getEquippedStack(EquipmentSlot.CHEST);
        ItemStack leggings = activeTarget.getEquippedStack(EquipmentSlot.LEGS);
        ItemStack boots = activeTarget.getEquippedStack(EquipmentSlot.FEET);

        drawArmorPiece(helmet, armorStartX, armorStartY, armorIconSize);
        drawArmorPiece(chestplate, armorStartX, armorStartY + armorIconSize + armorGap, armorIconSize);
        drawArmorPiece(leggings, armorStartX + armorIconSize + armorGap, armorStartY, armorIconSize);
        drawArmorPiece(boots, armorStartX + armorIconSize + armorGap, armorStartY + armorIconSize + armorGap, armorIconSize);

        StateManager.popMatrix();
    }

    private void renderAetherisTargetHud(int x, int y, int cardWidth, int cardHeight,
                                         int avatarSize, int padX, int padY,
                                         int armorIconSize, int armorGap, int armorGridSize,
                                         String displayName, String hpText, float easedScale, float alpha) {
        StateManager.pushMatrix();
        float centerX = x + cardWidth * 0.5f;
        float centerY = y + cardHeight * 0.5f;
        StateManager.translatef(centerX, centerY, 0.0f);
        StateManager.scalef(easedScale, easedScale, 1.0f);
        StateManager.translatef(-centerX, -centerY, 0.0f);

        io.github.sst.remake.gui.screen.aetheris.AetherisPalette.drawAcrylicPanel(
                x, y, cardWidth, cardHeight,
                io.github.sst.remake.gui.screen.aetheris.AetherisPalette.RADIUS_MD,
                VisualThemeModule.hudBgRgb(), VisualThemeModule.hudBgAlphaFactor() * alpha,
                0, 0.0f,
                0.0f, 0.36f * alpha, blur.value
        );

        int avatarX = x + padX;
        int avatarY = y + padY;
        float hurtProgress = activeTarget.maxHurtTime > 0
                ? MathHelper.clamp((float) activeTarget.hurtTime / (float) activeTarget.maxHurtTime, 0.0f, 1.0f) : 0.0f;
        RenderUtils.beginRoundedStencil(avatarX, avatarY, avatarSize, avatarSize, 8.0f);
        try {
            if (activeTarget instanceof AbstractClientPlayerEntity targetPlayer) {
                CoreRenderer.drawPlayerHead(targetPlayer.getSkin().body().texturePath(), avatarX, avatarY, avatarSize, alpha, hurtProgress);
            } else {
                RenderUtils.drawRect(avatarX, avatarY, avatarSize, avatarSize,
                        io.github.sst.remake.gui.screen.aetheris.AetherisPalette.rgba(
                                io.github.sst.remake.gui.screen.aetheris.AetherisPalette.surfaceHigh(), 0.65f * alpha));
            }
        } finally {
            RenderUtils.endRoundedStencil();
        }

        int textX = avatarX + avatarSize + 12;
        int armorStartX = x + cardWidth - padX - armorGridSize;
        int armorStartY = y + (cardHeight - armorGridSize) / 2;
        float barW = Math.max(76.0f, armorStartX - textX - 12.0f);

        RenderUtils.drawString(io.github.sst.remake.gui.screen.aetheris.AetherisPalette.titleSm(),
                textX, y + 14.0f, displayName,
                io.github.sst.remake.gui.screen.aetheris.AetherisPalette.rgba(
                        io.github.sst.remake.gui.screen.aetheris.AetherisPalette.ON_SURFACE, alpha));
        RenderUtils.drawString(io.github.sst.remake.gui.screen.aetheris.AetherisPalette.monoSm(),
                textX, y + 32.0f, hpText,
                io.github.sst.remake.gui.screen.aetheris.AetherisPalette.rgba(
                        io.github.sst.remake.gui.screen.aetheris.AetherisPalette.primary(), alpha));

        float barY = y + cardHeight - 13.5f;
        RenderUtils.drawSmoothRoundedRect(textX, barY, barW, 5.5f, 2.75f,
                io.github.sst.remake.gui.screen.aetheris.AetherisPalette.rgba(
                        io.github.sst.remake.gui.screen.aetheris.AetherisPalette.surfaceLowest(), 0.72f * alpha));
        RenderUtils.drawSmoothRoundedRect(textX, barY, Math.max(5.5f, barW * trailingHealthRatio), 5.5f, 2.75f,
                io.github.sst.remake.gui.screen.aetheris.AetherisPalette.rgba(
                        io.github.sst.remake.gui.screen.aetheris.AetherisPalette.primaryContainer(), 0.42f * alpha));
        io.github.sst.remake.gui.screen.aetheris.AetherisPalette.drawSmokePill(
                textX, barY, Math.max(5.5f, barW * animatedHealthRatio), 5.5f, 2.75f,
                io.github.sst.remake.gui.screen.aetheris.AetherisPalette.primary(), 0.96f * alpha, 4.2f);

        drawArmorPiece(activeTarget.getEquippedStack(EquipmentSlot.HEAD), armorStartX, armorStartY, armorIconSize);
        drawArmorPiece(activeTarget.getEquippedStack(EquipmentSlot.CHEST), armorStartX, armorStartY + armorIconSize + armorGap, armorIconSize);
        drawArmorPiece(activeTarget.getEquippedStack(EquipmentSlot.LEGS), armorStartX + armorIconSize + armorGap, armorStartY, armorIconSize);
        drawArmorPiece(activeTarget.getEquippedStack(EquipmentSlot.FEET), armorStartX + armorIconSize + armorGap, armorStartY + armorIconSize + armorGap, armorIconSize);

        StateManager.popMatrix();
    }

    /**
     * Checks via both 3D camera yaw/pitch FOV angles AND projected window bounds whether the target
     * is genuinely visible on screen. Returns false whenever the target is behind the camera or
     * outside the visible viewport so TargetHUD smoothly returns to its normal fixed HUD slot.
     */
    public boolean isTargetVisibleOnScreen(LivingEntity target) {
        if (target == null || client.gameRenderer == null || client.getWindow() == null) return false;
        int winW = client.getWindow().getWidth();
        int winH = client.getWindow().getHeight();
        if (winW <= 0 || winH <= 0) return false;

        var worldPos = EntityUtils.getEntityPosition(target);
        double tx = worldPos.x;
        double ty = worldPos.y + target.getHeight() * 0.56D;
        double tz = worldPos.z;

        // 1) Exact 3D yaw / pitch FOV angular visibility check against active camera orientation
        var camera = client.gameRenderer.getCamera();
        var camPos = camera.getCameraPos();
        double dx = tx - camPos.x;
        double dy = ty - camPos.y;
        double dz = tz - camPos.z;
        double horizDist = Math.hypot(dx, dz);
        if (horizDist > 1.0E-4D || Math.abs(dy) > 1.0E-4D) {
            float targetYaw = (float) (Math.toDegrees(Math.atan2(-dx, dz)));
            float targetPitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.max(1.0E-4D, horizDist))));
            float yawDiff = Math.abs(MathHelper.wrapDegrees(targetYaw - camera.getYaw()));
            float pitchDiff = Math.abs(targetPitch - camera.getPitch());

            double vfovDeg = client.options != null
                    ? MathHelper.clamp(client.options.getFov().getValue(), 30, 110)
                    : 70.0;
            double aspect = (double) winW / (double) Math.max(1, winH);
            double halfVfovDeg = vfovDeg * 0.5D;
            double halfHfovDeg = Math.toDegrees(Math.atan(Math.tan(Math.toRadians(halfVfovDeg)) * aspect));
            if (yawDiff > halfHfovDeg + 6.0D || pitchDiff > halfVfovDeg + 6.0D) {
                return false;
            }
        }

        // 2) Exact projected window viewport bounds check (target torso must be inside visible screen)
        float[] midProj = CoreRenderer.projectToWindow(tx, ty, tz);
        if (midProj == null) return false;
        return midProj[0] >= 4.0F && midProj[0] <= winW - 4.0F
                && midProj[1] >= 4.0F && midProj[1] <= winH - 4.0F;
    }

    private float[] resolveTargetFollowAnchor(LivingEntity target, int cardWidth, int cardHeight, int screenW, int screenH) {
        if (target == null || client.getWindow() == null) return null;
        // If target is outside camera yaw/pitch FOV or off-screen, return null -> smoothly restore normal HUD slot!
        if (!isTargetVisibleOnScreen(target)) return null;

        var worldPos = EntityUtils.getEntityPosition(target);
        float hudScale = (float) client.getWindow().getWidth() / (float) Math.max(1, screenW);
        if (hudScale <= 0.05F) hudScale = 1.0F;

        if ("Target Above".equals(positionMode.value)) {
            float[] headProj = CoreRenderer.projectToWindow(
                    worldPos.x, worldPos.y + target.getHeight() + 0.52D, worldPos.z);
            if (headProj == null) return null;
            float hx = headProj[0] / hudScale;
            float hy = headProj[1] / hudScale;
            float fx = MathHelper.clamp(hx - cardWidth * 0.5F, 8.0F, Math.max(8.0F, screenW - cardWidth - 8.0F));
            float fy = MathHelper.clamp(hy - cardHeight - 16.0F, 8.0F, Math.max(8.0F, screenH - cardHeight - 8.0F));
            return new float[]{fx, fy};
        }

        // "Target Side": project target torso center + measure projected height to offset neatly beside the target
        float[] midProj = CoreRenderer.projectToWindow(
                worldPos.x, worldPos.y + target.getHeight() * 0.56D, worldPos.z);
        if (midProj == null) return null;
        float[] topProj = CoreRenderer.projectToWindow(worldPos.x, worldPos.y + target.getHeight(), worldPos.z);
        float[] botProj = CoreRenderer.projectToWindow(worldPos.x, worldPos.y, worldPos.z);
        float projectedHeight = (topProj != null && botProj != null)
                ? Math.abs(botProj[1] - topProj[1]) / hudScale
                : 96.0F;
        float sideOffset = MathHelper.clamp(projectedHeight * 0.34F + 14.0F, 26.0F, 92.0F);

        float cx = midProj[0] / hudScale;
        float cy = midProj[1] / hudScale;
        float fx = cx + sideOffset;
        // Flip cleanly to the target's left side if the right side would clip off the viewport
        if (fx + cardWidth > screenW - 10.0F) {
            fx = cx - sideOffset - cardWidth;
        }
        fx = MathHelper.clamp(fx, 8.0F, Math.max(8.0F, screenW - cardWidth - 8.0F));
        float fy = MathHelper.clamp(cy - cardHeight * 0.5F, 8.0F, Math.max(8.0F, screenH - cardHeight - 8.0F));
        return new float[]{fx, fy};
    }

    public int getLastCardX() { return lastCardX; }
    public int getLastCardY() { return lastCardY; }

    private void drawArmorPiece(ItemStack stack, int x, int y, int size) {
        if (stack != null && !stack.isEmpty()) {
            RenderUtils.renderItemStack(stack, x, y, size, size);
        }
    }

    private LivingEntity resolveTarget() {
        KillAuraModule aura = Client.INSTANCE.moduleManager.getModule(KillAuraModule.class);
        if (aura != null && aura.enabled && aura.target instanceof LivingEntity living
                && living.isAlive() && !TeamsModule.isOnSameTeam(living)) {
            return living;
        }
        if (trackCrosshair.value && client.targetedEntity instanceof LivingEntity living
                && living != client.player && living.isAlive()
                && !TeamsModule.isOnSameTeam(living)) {
            return living;
        }
        if (client.currentScreen instanceof ChatScreen
                || Client.INSTANCE.screenProcessor.currentScreen instanceof ClickGuiScreen) {
            return client.player;
        }
        return null;
    }
}
