package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.gui.screen.altmanager.AltManagerScreen;
import io.github.sst.remake.gui.screen.mainmenu.ModeSelectScreen;
import io.github.sst.remake.gui.screen.mainmenu.VisualSelectScreen;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.game.net.ViaUtils;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.image.ImageUtils;
import io.github.sst.remake.util.render.image.Resources;
import io.github.sst.remake.util.render.shader.ShaderUtils;
import io.github.sst.remake.util.system.io.audio.SoundUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.realms.gui.screen.RealmsMainScreen;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.font.TrueTypeFont;
import org.newdawn.slick.opengl.texture.Texture;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Jello Next (Aetheris) Main Menu Screen (Stage A Clean Edition):
 * - Unobstructed full-bleed continuous wallpaper or live video (FFmpeg / GIF / Frame Sequence)
 *   with unified hover zoom & gentle parallax (zero image tearing across the diagonal split).
 * - Clean Helvetica Neue Light typography with a single whisper-soft drop shadow (zero weird outline).
 * - No top-left watermark bar and no top-right clutter pills — pure editorial composition.
 * - Bottom floating frosted-glass capsule rests collapsed as a tiny faint pill, and smoothly
 *   expands on hover to reveal Realms, Options, Alt Manager + Presets / Replace BG (Image & Video) /
 *   Mode / Style / Via / Exit.
 */
public class AetherisMainMenuScreen extends Screen implements IMinecraft {
    private static final class CrispLabel {
        final Texture texture;
        final float w;
        final float h;

        CrispLabel(Texture texture, float w, float h) {
            this.texture = texture;
            this.w = w;
            this.h = h;
        }
    }

    private static final class RectF {
        float x, y, w, h;

        void set(float x, float y, float w, float h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        boolean hit(float mx, float my) {
            return w > 0 && h > 0 && mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private static CrispLabel singleplayerLabel;
    private static CrispLabel multiplayerLabel;

    private final long openNs = System.nanoTime();
    private long lastFrameNs = System.nanoTime();

    // Smooth wallpaper crossfade & continuous motion state
    private MenuBackgroundManager.BackgroundPreset currentPreset;
    private MenuBackgroundManager.BackgroundPreset previousPreset;
    private float crossfade = 1.0F;

    private float parallaxX;
    private float parallaxY;
    private boolean firstParallax = true;
    private float bgZoom = 1.0F;
    private float hoverBiasX = 0.0F;

    private float leftHover;
    private float rightHover;

    // Collapsible bottom floating capsule state (0 = collapsed faint pill, 1 = expanded full capsule)
    private float capsuleExpand = 0.0F;
    private final float[] capsuleBtnHover = new float[3];
    private float presetsBtnHover;
    private float replaceBtnHover;
    private float modeBtnHover;
    private float styleBtnHover;
    private float viaBtnHover;
    private float recBtnHover;
    private float exitBtnHover;

    // Presets drawer (rises smoothly above the expanded bottom capsule)
    private boolean drawerOpen = false;
    private float drawerAnim = 0.0F;
    private float drawerScroll = 0.0F;
    private float drawerMaxScroll = 0.0F;
    private final List<RectF> presetCardRects = new ArrayList<>();
    private final List<String> presetCardIds = new ArrayList<>();
    private final RectF drawerPanelRect = new RectF();
    private final RectF drawerImportRect = new RectF();
    private final RectF drawerRefreshRect = new RectF();

    // Smoothly interpolated dynamic theme colors
    private boolean colorsInitialized = false;
    private float[] accentRgb = {0.95F, 0.65F, 0.72F};
    private float[] hoverMaskRgb = {0.96F, 0.72F, 0.77F};
    private float[] dimMaskRgb = {0.10F, 0.07F, 0.09F};
    private float[] leftTintRgb = {0.91F, 0.64F, 0.70F};
    private float[] rightTintRgb = {0.60F, 0.71F, 0.83F};
    private float[] capsuleTintRgb = {0.10F, 0.08F, 0.09F};
    private float[] lineGlowRgb = {1.0F, 0.86F, 0.90F};
    private float avgLuma = 0.50F;

    // Cached interactive rects
    private final RectF capsuleHitZone = new RectF();
    private final RectF capsuleRect = new RectF();
    private final RectF[] mainBtnRects = {new RectF(), new RectF(), new RectF()};
    private final RectF presetsBtnRect = new RectF();
    private final RectF replaceBtnRect = new RectF();
    private final RectF recBtnRect = new RectF();
    private final RectF viaBtnRect = new RectF();
    private final RectF modeBtnRect = new RectF();
    private final RectF styleBtnRect = new RectF();
    private final RectF exitBtnRect = new RectF();

    /** Optional automated smoke overrides. */
    private int forcedHoverSide = 0;
    private Boolean forcedCapsuleExpanded = null;

    public AetherisMainMenuScreen() {
        super("Jello Next Main Menu");
        this.setListening(false);
        MenuBackgroundManager.INSTANCE.ensureInitialized();
        this.currentPreset = MenuBackgroundManager.INSTANCE.activePreset();
        if (this.currentPreset != null && this.currentPreset.video) {
            VideoBackgroundPlayer vp = this.currentPreset.videoPlayer();
            if (vp != null) vp.start();
        }
    }

    public void setForcedHoverSide(int side) {
        this.forcedHoverSide = side;
    }

    public void setForcedCapsuleExpanded(Boolean expanded) {
        this.forcedCapsuleExpanded = expanded;
        if (expanded != null) {
            this.capsuleExpand = expanded ? 1.0F : 0.0F;
        }
    }

    public void setDrawerOpenForSmoke(boolean open) {
        this.drawerOpen = open;
        this.drawerAnim = open ? 1.0F : 0.0F;
        if (open) {
            this.capsuleExpand = 1.0F;
        }
    }

    public void onScreenClosed() {
        MenuBackgroundManager.INSTANCE.stopAllVideos();
    }

    public void resize(int width, int height) {
        if (this.width == width && this.height == height) return;
        setWidth(width);
        setHeight(height);
        firstParallax = true;
    }

    private static void ensureLabels() {
        if (singleplayerLabel == null) {
            singleplayerLabel = renderCleanLabel("SINGLE PLAYER", "next_menu_clean_singleplayer_v2");
        }
        if (multiplayerLabel == null) {
            multiplayerLabel = renderCleanLabel("MULTI PLAYER", "next_menu_clean_multiplayer_v2");
        }
    }

    /**
     * Renders ultra-crisp 2x supersampled Helvetica Neue Light typography with clean natural kerning
     * and zero artificial stroke/outline.
     */
    private static CrispLabel renderCleanLabel(String text, String texKey) {
        final float ss = 2.0F;
        final float pt = 25.0F * ss;
        final float tracking = 2.6F * ss;
        final int padX = (int) (14.0F * ss);
        final int padY = (int) (10.0F * ss);

        Font font;
        try (InputStream stream = Resources.readInputStream("font/helvetica-neue-light.ttf")) {
            font = Font.createFont(Font.TRUETYPE_FONT, stream).deriveFont(Font.PLAIN, pt);
        } catch (Exception e) {
            font = new Font("SansSerif", Font.PLAIN, Math.round(pt));
        }

        BufferedImage probe = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gp = probe.createGraphics();
        applyCrispHints(gp);
        gp.setFont(font);
        FontMetrics fm = gp.getFontMetrics();
        float adv = 0.0F;
        for (int i = 0; i < text.length(); i++) {
            adv += fm.charWidth(text.charAt(i));
            if (i + 1 < text.length()) adv += tracking;
        }
        int asc = fm.getAscent();
        int desc = fm.getDescent();
        gp.dispose();

        int imgW = Math.max(16, Math.round(adv) + padX * 2);
        int imgH = Math.max(16, asc + desc + padY * 2);
        BufferedImage img = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        applyCrispHints(g);
        g.setFont(font);
        g.setColor(Color.WHITE);
        float cx = padX;
        float by = padY + asc;
        for (int i = 0; i < text.length(); i++) {
            g.drawString(String.valueOf(text.charAt(i)), cx, by);
            cx += fm.charWidth(text.charAt(i)) + tracking;
        }
        g.dispose();

        try {
            return new CrispLabel(ImageUtils.createTexture(texKey, img), imgW / ss, imgH / ss);
        } catch (Exception e) {
            return new CrispLabel(null, imgW / ss, imgH / ss);
        }
    }

    private static void applyCrispHints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    private float seamTopX(float w) {
        return w * 0.542F;
    }

    private float seamBotX(float w) {
        return w * 0.458F;
    }

    private float seamXAt(float y, float w, float h) {
        float t = MathHelper.clamp(y / Math.max(1.0F, h), 0.0F, 1.0F);
        return MathHelper.lerp(t, seamTopX(w), seamBotX(w));
    }

    private void syncPresetChange() {
        MenuBackgroundManager.BackgroundPreset latest = MenuBackgroundManager.INSTANCE.activePreset();
        if (latest != null && latest != currentPreset) {
            previousPreset = currentPreset;
            currentPreset = latest;
            crossfade = previousPreset != null ? 0.0F : 1.0F;
        }
    }

    private void updateDynamicColors(float dtSec) {
        MenuBackgroundManager.DynamicThemeColors target = currentPreset != null
                ? currentPreset.colors()
                : MenuBackgroundManager.DynamicThemeColors.fallback();
        float t = colorsInitialized ? (1.0F - (float) Math.exp(-7.0 * dtSec)) : 1.0F;
        colorsInitialized = true;

        lerpColor(accentRgb, target.accentRgb, t);
        lerpColor(hoverMaskRgb, target.hoverMaskRgb, t);
        lerpColor(dimMaskRgb, target.dimMaskRgb, t);
        lerpColor(leftTintRgb, target.leftTintRgb, t);
        lerpColor(rightTintRgb, target.rightTintRgb, t);
        lerpColor(capsuleTintRgb, target.capsuleTintRgb, t);
        lerpColor(lineGlowRgb, target.lineGlowRgb, t);
        avgLuma += (target.avgLuminance - avgLuma) * t;
    }

    @Override
    public void draw(float partialTicks) {
        ensureLabels();
        syncPresetChange();

        long now = System.nanoTime();
        float dtSec = MathHelper.clamp((now - lastFrameNs) / 1_000_000_000.0F, 0.001F, 0.05F);
        lastFrameNs = now;

        if (crossfade < 1.0F) {
            crossfade = Math.min(1.0F, crossfade + dtSec / 0.36F);
            if (crossfade >= 1.0F) {
                previousPreset = null;
            }
        }

        updateDynamicColors(dtSec);

        float timeSec = (now - openNs) / 1_000_000_000.0F;
        float revealT = MathHelper.clamp(timeSec / 0.48F, 0.0F, 1.0F);
        float invRev = 1.0F - revealT;
        float screenReveal = 1.0F - invRev * invRev * invRev;

        int liveW = client.getWindow().getWidth();
        int liveH = client.getWindow().getHeight();
        if (liveW > 0 && liveH > 0 && (this.getWidth() != liveW || this.getHeight() != liveH)) {
            resize(liveW, liveH);
        }
        float w = Math.max(1.0F, this.getWidth());
        float h = Math.max(1.0F, this.getHeight());
        int mx = Math.clamp(getMouseX(), 0, (int) w);
        int my = Math.clamp(getMouseY(), 0, (int) h);

        float smooth = 1.0F - (float) Math.exp(-9.5 * dtSec);
        float slowSmooth = 1.0F - (float) Math.exp(-5.8 * dtSec);

        // Determine Dynamic Island bottom dock expansion (resting = perched animated Bocchi icon ONLY, hover/drawer = animated Figure 2 glass capsule!)
        boolean wantExpanded;
        if (forcedCapsuleExpanded != null) {
            wantExpanded = forcedCapsuleExpanded;
        } else {
            float probeW = MathHelper.lerp(capsuleExpand, 134.0F, computeExpandedCapsuleWidth(w) + 22.0F);
            float probeH = MathHelper.lerp(capsuleExpand, 72.0F, 102.0F);
            capsuleHitZone.set((w - probeW) * 0.5F, h - 12.0F - probeH, probeW, probeH + 12.0F);
            wantExpanded = drawerOpen || capsuleHitZone.hit(mx, my) || (drawerAnim > 0.05F && drawerPanelRect.hit(mx, my));
        }

        capsuleExpand += ((wantExpanded ? 1.0F : 0.0F) - capsuleExpand) * (1.0F - (float) Math.exp(-10.5 * dtSec));
        drawerAnim += ((drawerOpen ? 1.0F : 0.0F) - drawerAnim) * (1.0F - (float) Math.exp(-11.0 * dtSec));

        // Layout bottom capsule (interpolated smoothly between collapsed mini pill & expanded full bar)
        layoutBottomCapsule(w, h);

        boolean overChrome = wantExpanded
                || capsuleRect.hit(mx, my)
                || (drawerAnim > 0.05F && drawerPanelRect.hit(mx, my));

        boolean overLeft;
        boolean overRight;
        if (forcedHoverSide < 0) {
            overLeft = true;
            overRight = false;
            mx = Math.round(w * 0.25F);
            my = Math.round(h * 0.50F);
        } else if (forcedHoverSide > 0) {
            overLeft = false;
            overRight = true;
            mx = Math.round(w * 0.75F);
            my = Math.round(h * 0.50F);
        } else {
            boolean hasMouse = mx > 2 && mx < w - 2 && my > 2 && my < h - 2 && !overChrome;
            overLeft = hasMouse && mx < seamXAt(my, w, h);
            overRight = hasMouse && !overLeft;
        }

        leftHover += ((overLeft ? 1.0F : 0.0F) - leftHover) * smooth;
        rightHover += ((overRight ? 1.0F : 0.0F) - rightHover) * smooth;

        // Unified subtle hover zoom + soft bias toward hovered half — NEVER tears the wallpaper!
        float anySplitHover = Math.max(leftHover, rightHover);
        float targetZoom = 1.012F + anySplitHover * 0.032F;
        bgZoom += (targetZoom - bgZoom) * slowSmooth;

        float targetBiasX = (leftHover - rightHover) * 14.0F;
        hoverBiasX += (targetBiasX - hoverBiasX) * slowSmooth;

        float targetPx = ((mx / w) - 0.5F) * -22.0F;
        float targetPy = ((my / h) - 0.5F) * -14.0F;
        if (firstParallax) {
            parallaxX = targetPx;
            parallaxY = targetPy;
            firstParallax = false;
        }
        parallaxX += (targetPx - parallaxX) * Math.min(1.0F, dtSec * 5.5F);
        parallaxY += (targetPy - parallaxY) * Math.min(1.0F, dtSec * 5.5F);

        boolean capsuleInteractive = capsuleExpand > 0.65F;
        for (int i = 0; i < 3; i++) {
            float target = (capsuleInteractive && mainBtnRects[i].hit(mx, my)) ? 1.0F : 0.0F;
            capsuleBtnHover[i] += (target - capsuleBtnHover[i]) * smooth;
        }
        presetsBtnHover += (((capsuleInteractive && presetsBtnRect.hit(mx, my)) || drawerOpen ? 1.0F : 0.0F) - presetsBtnHover) * smooth;
        replaceBtnHover += ((capsuleInteractive && replaceBtnRect.hit(mx, my) ? 1.0F : 0.0F) - replaceBtnHover) * smooth;
        recBtnHover += ((capsuleInteractive && recBtnRect.hit(mx, my) ? 1.0F : 0.0F) - recBtnHover) * smooth;
        modeBtnHover += ((capsuleInteractive && modeBtnRect.hit(mx, my) ? 1.0F : 0.0F) - modeBtnHover) * smooth;
        styleBtnHover += ((capsuleInteractive && styleBtnRect.hit(mx, my) ? 1.0F : 0.0F) - styleBtnHover) * smooth;
        viaBtnHover += ((capsuleInteractive && viaBtnRect.hit(mx, my) ? 1.0F : 0.0F) - viaBtnHover) * smooth;
        exitBtnHover += ((capsuleInteractive && exitBtnRect.hit(mx, my) ? 1.0F : 0.0F) - exitBtnHover) * smooth;

        // 1) Draw single continuous unified full-bleed background (static image OR live FFmpeg/GIF video)
        drawUnifiedBackground(w, h, screenReveal);

        // 2) Draw adaptive dynamic-color diagonal masks (seamless, zero image tearing)
        float topX = seamTopX(w);
        float botX = seamBotX(w);
        float[] leftPoly = {0.0F, 0.0F, topX, 0.0F, botX, h, 0.0F, h};
        float[] rightPoly = {topX, 0.0F, w, 0.0F, w, h, botX, h};

        drawDynamicHalfMask(leftPoly, leftHover, rightHover, leftTintRgb, screenReveal);
        drawDynamicHalfMask(rightPoly, rightHover, leftHover, rightTintRgb, screenReveal);

        // 3) Subtle vertical atmospheric vignette for balanced contrast
        drawAtmosphericVignette(w, h, screenReveal);

        // 4) Diagonal hairline divider + glowing center circle node
        drawDiagonalDividerAndNode(topX, botX, w, h, anySplitHover, screenReveal);

        // 5) SINGLE PLAYER (left) & MULTI PLAYER (right) clean labels with single soft drop shadow
        drawSplitActionLabel(singleplayerLabel, w * 0.245F, h * 0.50F, leftHover, rightHover, screenReveal);
        drawSplitActionLabel(multiplayerLabel, w * 0.755F, h * 0.50F, rightHover, leftHover, screenReveal);

        // 6) Collapsible bottom-center floating frosted-glass capsule (faint mini pill -> expanded full dock)
        drawBottomGlassCapsule(w, h, screenReveal);

        // 7) Presets drawer rising smoothly above the expanded bottom capsule
        if (drawerAnim > 0.01F) {
            drawPresetsDrawer(mx, my, w, h, screenReveal);
        }

        // 8) Subtle fleeting status toast on media import
        String notice = MenuBackgroundManager.INSTANCE.activeStatusNotice();
        if (notice != null) {
            drawStatusToast(w, notice, screenReveal);
        }

        super.draw(partialTicks);
    }

    private float computeExpandedCapsuleWidth(float screenW) {
        TrueTypeFont font = AetherisPalette.labelSm();
        float total = 9.0F; // left+right outer pad
        // Primary 3 buttons (Realms, Options, Alt Manager)
        total += 68.0F + 3.0F + 68.0F + 3.0F + 86.0F;
        // Divider
        total += 10.0F;
        // Compact utilities: Presets (54), + BG icon (24), REC icon (23), optional Via icon (23), Mode pill, Style icon (23), Exit icon (23)
        total += 54.0F + 2.5F + 24.0F + 2.5F + 23.0F + 2.5F;
        if (ViaUtils.isLoaded()) {
            total += 23.0F + 2.5F;
        }
        String modeLbl = Client.INSTANCE.moduleManager.getActiveMode().displayName;
        total += Math.max(38.0F, font.getWidth(modeLbl) + 12.0F) + 2.5F;
        total += 23.0F + 2.5F + 23.0F;
        return Math.min(screenW - 36.0F, total);
    }

    private void layoutBottomCapsule(float w, float h) {
        float expandEase = capsuleExpand * capsuleExpand * (3.0F - 2.0F * capsuleExpand);
        // Refined compact proportions: petite pebble (48x17) -> sleek compact dock (~380x38)
        float collapsedW = 48.0F;
        float collapsedH = 17.0F;
        float expandedW = computeExpandedCapsuleWidth(w);
        float expandedH = 38.0F;

        float curW = MathHelper.lerp(expandEase, collapsedW, expandedW);
        float curH = MathHelper.lerp(expandEase, collapsedH, expandedH);
        float bottomMargin = MathHelper.lerp(expandEase, 22.0F, 24.0F);
        float cx = (w - curW) * 0.5F;
        float cy = h - bottomMargin - curH;
        capsuleRect.set(cx, cy, curW, curH);

        float expX = (w - expandedW) * 0.5F;
        float expY = h - 24.0F - expandedH;
        float pad = 4.5F;
        float bh = expandedH - pad * 2.0F;
        float by = expY + pad;
        float cursor = expX + pad;

        float[] mainWidths = {68.0F, 68.0F, 86.0F};
        for (int i = 0; i < 3; i++) {
            mainBtnRects[i].set(cursor, by, mainWidths[i], bh);
            cursor += mainWidths[i] + 3.0F;
        }

        // Divider space
        cursor += 7.0F;

        presetsBtnRect.set(cursor, by, 54.0F, bh);
        cursor += 54.0F + 2.5F;

        replaceBtnRect.set(cursor, by, 24.0F, bh);
        cursor += 24.0F + 2.5F;

        recBtnRect.set(cursor, by, 23.0F, bh);
        cursor += 23.0F + 2.5F;

        TrueTypeFont font = AetherisPalette.labelSm();
        if (ViaUtils.isLoaded()) {
            viaBtnRect.set(cursor, by, 23.0F, bh);
            cursor += 23.0F + 2.5F;
        } else {
            viaBtnRect.set(0, 0, 0, 0);
        }

        String modeLbl = Client.INSTANCE.moduleManager.getActiveMode().displayName;
        float mw = Math.max(38.0F, font.getWidth(modeLbl) + 12.0F);
        modeBtnRect.set(cursor, by, mw, bh);
        cursor += mw + 2.5F;

        styleBtnRect.set(cursor, by, 23.0F, bh);
        cursor += 23.0F + 2.5F;

        exitBtnRect.set(cursor, by, 23.0F, bh);
    }

    private void drawUnifiedBackground(float w, float h, float alpha) {
        RenderUtils.drawRect(0.0F, 0.0F, w, h, ColorHelper.applyAlpha(0xFF0E1014, 1.0F));
        if (previousPreset != null && crossfade < 1.0F) {
            drawCoverWallpaper(previousPreset, w, h, alpha);
        }
        if (currentPreset != null) {
            float ease = crossfade * crossfade * (3.0F - 2.0F * crossfade);
            drawCoverWallpaper(currentPreset, w, h, alpha * (previousPreset != null ? ease : 1.0F));
        }
    }

    private void drawCoverWallpaper(MenuBackgroundManager.BackgroundPreset preset, float w, float h, float alpha) {
        if (preset == null || alpha <= 0.004F) return;

        float aspect = (float) preset.width() / Math.max(1.0F, (float) preset.height());
        float overscan = 38.0F;
        float minW = w + overscan * 2.0F;
        float minH = h + overscan * 2.0F;

        float baseW = minW;
        float baseH = baseW / aspect;
        if (baseH < minH) {
            baseH = minH;
            baseW = baseH * aspect;
        }

        float drawW = baseW * bgZoom;
        float drawH = baseH * bgZoom;
        float cx = w * 0.5F + parallaxX + hoverBiasX;
        float cy = h * 0.5F + parallaxY;
        float drawX = cx - drawW * 0.5F;
        float drawY = cy - drawH * 0.5F;

        if (preset.video) {
            VideoBackgroundPlayer vp = preset.videoPlayer();
            if (vp != null) {
                if (!vp.isRunning() && !vp.hasFailed()) {
                    vp.start();
                }
                if (vp.renderFrame(drawX, drawY, drawW, drawH, alpha)) {
                    return;
                }
            }
        }

        Texture tex = preset.fullTexture();
        if (tex != null) {
            RenderUtils.drawImage(drawX, drawY, drawW, drawH, tex, ColorHelper.applyAlpha(0xFFFFFFFF, alpha), false);
        }
    }

    private void drawDynamicHalfMask(float[] polyXY, float selfHover, float otherHover,
                                     float[] sideTintRgb, float reveal) {
        float lightAdapt = MathHelper.clamp((avgLuma - 0.45F) / 0.45F, 0.0F, 1.0F);
        float baseDimAlpha = (0.05F + lightAdapt * 0.13F) * reveal;

        float otherDimAlpha = (0.28F + lightAdapt * 0.08F) * otherHover * reveal;
        float totalDimAlpha = Math.min(0.54F, baseDimAlpha + otherDimAlpha * (1.0F - selfHover * 0.6F));

        float glowAlpha = (0.11F - lightAdapt * 0.03F) * selfHover * reveal;

        if (totalDimAlpha > 0.004F) {
            fillPolygonColor(polyXY, dimMaskRgb[0], dimMaskRgb[1], dimMaskRgb[2], totalDimAlpha);
        }
        if (glowAlpha > 0.004F) {
            float r = MathHelper.lerp(0.45F, sideTintRgb[0], hoverMaskRgb[0]);
            float g = MathHelper.lerp(0.45F, sideTintRgb[1], hoverMaskRgb[1]);
            float b = MathHelper.lerp(0.45F, sideTintRgb[2], hoverMaskRgb[2]);
            fillPolygonColor(polyXY, r, g, b, glowAlpha);
        }
    }

    private void drawAtmosphericVignette(float w, float h, float reveal) {
        float topH = Math.min(110.0F, h * 0.16F);
        float botH = Math.min(145.0F, h * 0.22F);
        float strength = (0.18F + MathHelper.clamp((avgLuma - 0.45F) * 0.20F, 0.0F, 0.12F)) * reveal;

        int topCol = rgbFloatsToArgb(dimMaskRgb, strength * 0.70F);
        int botCol = rgbFloatsToArgb(dimMaskRgb, strength * 1.05F);
        int clear = rgbFloatsToArgb(dimMaskRgb, 0.0F);

        RenderUtils.drawVerticalGradientRect(0, 0, Math.round(w), Math.round(topH), topCol, clear);
        RenderUtils.drawVerticalGradientRect(0, Math.round(h - botH), Math.round(w), Math.round(h), clear, botCol);
    }

    private void drawDiagonalDividerAndNode(float topX, float botX, float w, float h,
                                            float hoverBoost, float reveal) {
        drawAngledRibbon(topX, 0.0F, botX, h, 5.0F + hoverBoost * 1.6F,
                lineGlowRgb[0], lineGlowRgb[1], lineGlowRgb[2], (0.08F + 0.08F * hoverBoost) * reveal);
        drawAngledRibbon(topX, 0.0F, botX, h, 1.9F + hoverBoost * 0.4F,
                lineGlowRgb[0], lineGlowRgb[1], lineGlowRgb[2], (0.22F + 0.14F * hoverBoost) * reveal);
        drawAngledRibbon(topX, 0.0F, botX, h, 0.85F,
                MathHelper.lerp(0.80F, lineGlowRgb[0], 1.0F),
                MathHelper.lerp(0.80F, lineGlowRgb[1], 1.0F),
                MathHelper.lerp(0.80F, lineGlowRgb[2], 1.0F),
                (0.82F + 0.18F * hoverBoost) * reveal);

        float cx = (topX + botX) * 0.5F;
        float cy = h * 0.50F;
        float outerR = 19.0F + hoverBoost * 4.5F;
        float midR = 13.5F + hoverBoost * 2.0F;
        float coreR = 9.5F + hoverBoost * 1.2F;

        drawFilledCircle(cx, cy, outerR, accentRgb[0], accentRgb[1], accentRgb[2], (0.16F + 0.14F * hoverBoost) * reveal);
        drawFilledCircle(cx, cy, midR, lineGlowRgb[0], lineGlowRgb[1], lineGlowRgb[2], (0.28F + 0.14F * hoverBoost) * reveal);
        drawFilledCircle(cx, cy, coreR, 1.0F, 1.0F, 1.0F, (0.94F + 0.06F * hoverBoost) * reveal);
    }

    private void drawSplitActionLabel(CrispLabel label, float cx, float cy,
                                      float selfHover, float otherHover, float reveal) {
        if (label == null || label.texture == null) return;

        float ease = selfHover * selfHover * (3.0F - 2.0F * selfHover);
        float scale = 1.0F + ease * 0.045F - otherHover * 0.015F;
        float liftY = -ease * 2.8F;
        float drawW = label.w * scale;
        float drawH = label.h * scale;
        float lx = cx - drawW * 0.5F;
        float ly = cy - drawH * 0.5F + liftY;

        float textAlpha = MathHelper.clamp((0.88F + 0.12F * ease - 0.36F * otherHover) * reveal, 0.30F, 1.0F);
        // Single clean whisper-soft drop shadow (no weird multi-offset stroke)
        float shadowAlpha = (0.19F + MathHelper.clamp((avgLuma - 0.50F) * 0.12F, 0.0F, 0.09F)) * textAlpha;
        RenderUtils.drawImage(lx, ly + 1.5F, drawW, drawH, label.texture,
                ColorHelper.applyAlpha(0xFF000000, shadowAlpha), false);
        RenderUtils.drawImage(lx, ly, drawW, drawH, label.texture,
                ColorHelper.applyAlpha(0xFFFFFFFF, textAlpha), false);

        // Sleek accent underline bar
        float lineY = ly + drawH + 7.0F;
        float baseLineW = 36.0F;
        float maxLineW = Math.max(drawW + 20.0F, 194.0F);
        float curLineW = MathHelper.lerp(ease, baseLineW, maxLineW);
        float lineH = 1.35F + ease * 0.6F;

        if (ease > 0.02F) {
            RenderUtils.drawSmoothRoundedRect(cx - curLineW * 0.5F - 4.0F, lineY - 2.0F, curLineW + 8.0F, lineH + 4.0F, 3.0F,
                    rgbFloatsToArgb(accentRgb, 0.24F * ease * reveal));
        }
        int barColor = ease > 0.02F
                ? rgbFloatsToArgb(
                        new float[]{
                                MathHelper.lerp(ease, 1.0F, accentRgb[0]),
                                MathHelper.lerp(ease, 1.0F, accentRgb[1]),
                                MathHelper.lerp(ease, 1.0F, accentRgb[2])
                        },
                        (0.44F + 0.54F * ease - 0.18F * otherHover) * reveal)
                : ColorHelper.applyAlpha(0xFFFFFFFF, (0.42F - 0.16F * otherHover) * reveal);
        RenderUtils.drawSmoothRoundedRect(cx - curLineW * 0.5F, lineY, curLineW, lineH, lineH * 0.5F, barColor);
    }

    private void drawBottomGlassCapsule(float w, float h, float reveal) {
        float expandEase = capsuleExpand * capsuleExpand * (3.0F - 2.0F * capsuleExpand);
        float springEase = AetherisPalette.easeOutBackSoft(MathHelper.clamp(capsuleExpand, 0.0F, 1.0F));
        float slideY = (1.0F - reveal) * 16.0F;
        float x = capsuleRect.x;
        float y = capsuleRect.y + slideY;
        float cw = capsuleRect.w;
        float ch = capsuleRect.h;
        float centerX = w * 0.5F;
        float timeSec = (System.nanoTime() % 86_400_000_000_000L) / 1_000_000_000.0F;

        AetherisDynamicIsland island = Client.INSTANCE.hudProcessor != null
                ? Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland : null;

        // 1) Dynamic Island Capsule: COMPLETELY HIDDEN in static idle state (capsuleExpand == 0),
        //    blooming smoothly underneath the perched Bocchi icon on hover with Figure 2 smoked-glass & icon-dyed top rim!
        float pillAlpha = MathHelper.clamp(expandEase * 1.15F, 0.0F, 1.0F) * reveal;
        float[] iconTint = accentRgb;
        if (pillAlpha > 0.015F) {
            float pivotY = y + ch * 0.5F;
            float animScaleX = MathHelper.lerp(expandEase, 0.32F, 1.0F);
            float animScaleY = MathHelper.lerp(springEase, 0.52F, 1.0F);
            StateManager.pushMatrix();
            StateManager.translatef(centerX, pivotY, 0.0F);
            StateManager.scalef(animScaleX, animScaleY, 1.0F);
            StateManager.translatef(-centerX, -pivotY, 0.0F);

            if (island != null) {
                island.renderExternalFigure2Pill(x, y, cw, ch, centerX, accentRgb, pillAlpha);
            } else {
                drawFrostedGlassPanel(x, y, cw, ch, ch * 0.5F, 0.54F * pillAlpha, 0.42F * pillAlpha);
            }

            // Expanded full capsule buttons (fade + slide smoothly inside the Figure 2 glass pill)
            float contentAlpha = MathHelper.clamp((expandEase - 0.30F) / 0.70F, 0.0F, 1.0F) * reveal;
            if (contentAlpha > 0.015F) {
                ScissorUtils.startScissorRect(x + 2.0F, y, Math.max(1.0F, cw - 4.0F), ch);
                try {
                    String[] labels = {"Realms", "Options", "Alt Manager"};
                    TrueTypeFont font = AetherisPalette.labelSm();
                    for (int i = 0; i < 3; i++) {
                        RectF r = mainBtnRects[i];
                        float bx = r.x;
                        float by = r.y + slideY;
                        float bw = r.w;
                        float bh = r.h;
                        float hov = capsuleBtnHover[i];

                        if (hov > 0.01F) {
                            AetherisPalette.drawSmokePill(bx, by, bw, bh, bh * 0.5F,
                                    rgbFloatsToArgb(accentRgb, 1.0F) & 0x00FFFFFF, 0.42F * hov * contentAlpha, i * 1.4F);
                            float indW = Math.min(20.0F, bw * 0.30F) * hov;
                            RenderUtils.drawSmoothRoundedRect(bx + (bw - indW) * 0.5F, by + bh - 2.2F,
                                    indW, 1.4F, 0.7F, rgbFloatsToArgb(accentRgb, 0.90F * hov * contentAlpha));
                        }

                        float textW = font.getWidth(labels[i]);
                        float iconW = 9.0F;
                        float gap = 4.5F;
                        float startX = bx + (bw - (iconW + gap + textW)) * 0.5F;
                        float midY = by + bh * 0.5F;
                        int col = ColorHelper.applyAlpha(0xFFF0F4FA, (0.86F + 0.14F * hov) * contentAlpha);
                        drawCapsuleIcon(i, startX + iconW * 0.5F, midY, col);
                        RenderUtils.drawString(font, startX + iconW + gap, midY, labels[i], col,
                                FontAlignment.LEFT, FontAlignment.CENTER);
                    }

                    // Delicate hairline separator between primary 3 buttons and utility actions
                    float divX = mainBtnRects[2].x + mainBtnRects[2].w + 4.5F;
                    RenderUtils.drawSmoothRoundedRect(divX, y + 9.0F, 1.0F, ch - 18.0F, 0.5F,
                            ColorHelper.applyAlpha(0xFFFFFFFF, 0.16F * contentAlpha));

                    drawCapsuleUtilityButton(presetsBtnRect, slideY, "Presets", presetsBtnHover, contentAlpha, true);
                    drawCapsuleCompactIconButton(replaceBtnRect, slideY, 0, replaceBtnHover, contentAlpha);
                    drawCapsuleCompactIconButton(recBtnRect, slideY, 4, recBtnHover, contentAlpha);
                    if (ViaUtils.isLoaded()) {
                        drawCapsuleCompactIconButton(viaBtnRect, slideY, 1, viaBtnHover, contentAlpha);
                    }
                    drawCapsuleUtilityButton(modeBtnRect, slideY,
                            Client.INSTANCE.moduleManager.getActiveMode().displayName, modeBtnHover, contentAlpha, false);
                    drawCapsuleCompactIconButton(styleBtnRect, slideY, 2, styleBtnHover, contentAlpha);
                    drawCapsuleCompactIconButton(exitBtnRect, slideY, 3, exitBtnHover, contentAlpha);
                } finally {
                    ScissorUtils.restoreScissor();
                }
            }
            StateManager.popMatrix();
        }

        // 2) Perched Animated Bocchi GIF Icon:
        //    - Static idle: sits cleanly alone at bottom-center with gentle breathing bob & soft aura (NO box!)
        //    - Hovered: springs gracefully upward onto the top flat deck of the expanding Dynamic Island capsule!
        if (island != null) {
            float idleBob = (float) Math.sin(timeSec * 2.4F) * 1.8F;
            float idleTilt = (float) Math.sin(timeSec * 1.4F) * 1.8F + (springEase - expandEase) * 5.0F;
            float restingFeetY = h - 18.0F + slideY;
            float expandedFeetY = y + 6.5F;
            float feetY = MathHelper.lerp(springEase, restingFeetY, expandedFeetY) + idleBob;
            float iconScale = MathHelper.lerp(expandEase, 0.96F, 1.05F);
            island.renderExternalMenuIcon("band/standby_0", centerX, feetY, 118.0F, 50.0F, iconScale, idleTilt, reveal);
        }
    }

    private void drawCapsuleCompactIconButton(RectF r, float slideY, int kind, float hov, float alpha) {
        if (r.w <= 0) return;
        float by = r.y + slideY;
        if (hov > 0.01F) {
            RenderUtils.drawSmoothRoundedRect(r.x, by, r.w, r.h, r.h * 0.5F,
                    rgbFloatsToArgb(accentRgb, 0.24F * hov * alpha));
        }
        float cx = r.x + r.w * 0.5F;
        float cy = by + r.h * 0.5F;
        int col = ColorHelper.applyAlpha(0xFFE5EAF2, (0.76F + 0.24F * hov) * alpha);
        if (kind == 0) {
            // '+' Import Image/Video icon
            RenderUtils.drawSmoothRoundedRect(cx - 3.9F, cy - 0.55F, 7.8F, 1.1F, 0.55F, col);
            RenderUtils.drawSmoothRoundedRect(cx - 0.55F, cy - 3.9F, 1.1F, 7.8F, 0.55F, col);
        } else if (kind == 1) {
            // Via protocol version switch arrows
            RenderUtils.drawSmoothRoundedRect(cx - 3.8F, cy - 1.9F, 7.6F, 1.0F, 0.45F, col);
            RenderUtils.drawSmoothRoundedRect(cx - 3.8F, cy + 1.1F, 7.6F, 1.0F, 0.45F, col);
            RenderUtils.drawSmoothRoundedRect(cx + 1.8F, cy - 3.3F, 1.9F, 1.9F, 0.95F, col);
            RenderUtils.drawSmoothRoundedRect(cx - 3.7F, cy + 1.3F, 1.9F, 1.9F, 0.95F, col);
        } else if (kind == 2) {
            // Style switcher (two overlapping rounded tiles)
            RenderUtils.drawSmoothRoundedRect(cx - 3.9F, cy - 3.4F, 5.4F, 5.4F, 1.5F,
                    ColorHelper.applyAlpha(0xFFE5EAF2, (0.45F + 0.20F * hov) * alpha));
            RenderUtils.drawSmoothRoundedRect(cx - 1.2F, cy - 1.0F, 5.4F, 5.4F, 1.5F, col);
        } else if (kind == 4) {
            // Native Screen Recorder icon (ring + pulsing center dot when recording)
            boolean rec = io.github.sst.remake.record.ClientRecorderManager.INSTANCE.isRecording();
            drawRing(cx, cy, 4.1F, 1.05F, rec ? ColorHelper.applyAlpha(0xFFE06C75, alpha) : col);
            if (rec) {
                RenderUtils.drawSmoothRoundedRect(cx - 1.9F, cy - 1.9F, 3.8F, 3.8F, 0.9F,
                        ColorHelper.applyAlpha(0xFFE06C75, alpha));
            } else {
                RenderUtils.drawSmoothRoundedRect(cx - 1.8F, cy - 1.8F, 3.6F, 3.6F, 1.8F, col);
            }
        } else {
            // Exit power icon (ring + top stem)
            drawRing(cx, cy + 0.35F, 3.7F, 1.05F, col);
            RenderUtils.drawSmoothRoundedRect(cx - 0.55F, cy - 4.2F, 1.1F, 3.8F, 0.55F, col);
        }
    }

    private void drawCapsuleUtilityButton(RectF r, float slideY, String label, float hov, float alpha, boolean accentDot) {
        if (r.w <= 0) return;
        float by = r.y + slideY;
        if (hov > 0.01F) {
            RenderUtils.drawSmoothRoundedRect(r.x, by, r.w, r.h, r.h * 0.5F,
                    rgbFloatsToArgb(accentRgb, 0.24F * hov * alpha));
        }
        TrueTypeFont font = AetherisPalette.labelSm();
        int col = ColorHelper.applyAlpha(0xFFE5EAF2, (0.76F + 0.24F * hov) * alpha);
        if (accentDot) {
            float tw = font.getWidth(label);
            float sx = r.x + (r.w - (9.0F + tw)) * 0.5F;
            drawFilledCircle(sx + 2.8F, by + r.h * 0.5F, 2.6F, accentRgb[0], accentRgb[1], accentRgb[2], 0.96F * alpha);
            RenderUtils.drawString(font, sx + 9.0F, by + r.h * 0.5F, label, col,
                    FontAlignment.LEFT, FontAlignment.CENTER);
        } else {
            RenderUtils.drawString(font, r.x + r.w * 0.5F, by + r.h * 0.5F, label, col,
                    FontAlignment.CENTER, FontAlignment.CENTER);
        }
    }

    private void drawCapsuleIcon(int index, float cx, float cy, int color) {
        if (index == 0) {
            drawRing(cx, cy, 4.0F, 1.0F, color);
            RenderUtils.drawSmoothRoundedRect(cx - 3.5F, cy - 0.45F, 7.0F, 0.9F, 0.45F, color);
            RenderUtils.drawSmoothRoundedRect(cx - 0.45F, cy - 3.5F, 0.9F, 7.0F, 0.45F, color);
        } else if (index == 1) {
            RenderUtils.drawSmoothRoundedRect(cx - 4.0F, cy - 2.1F, 8.0F, 0.95F, 0.45F, color);
            RenderUtils.drawSmoothRoundedRect(cx - 4.0F, cy + 1.3F, 8.0F, 0.95F, 0.45F, color);
            RenderUtils.drawSmoothRoundedRect(cx - 2.0F, cy - 3.1F, 2.5F, 2.8F, 1.2F, color);
            RenderUtils.drawSmoothRoundedRect(cx + 0.4F, cy + 0.35F, 2.5F, 2.8F, 1.2F, color);
        } else {
            RenderUtils.drawSmoothRoundedRect(cx - 1.8F, cy - 3.7F, 3.6F, 3.6F, 1.8F, color);
            RenderUtils.drawSmoothRoundedRect(cx - 3.7F, cy + 0.6F, 7.4F, 2.9F, 1.4F, color);
        }
    }

    private void drawPresetsDrawer(int mx, int my, float w, float h, float reveal) {
        float ease = drawerAnim * drawerAnim * (3.0F - 2.0F * drawerAnim);
        float alpha = ease * reveal;

        List<MenuBackgroundManager.BackgroundPreset> list = MenuBackgroundManager.INSTANCE.allPresets();
        float panelW = Math.min(360.0F, w - 44.0F);
        float cardGap = 10.0F;
        float pad = 14.0F;
        float cardW = (panelW - pad * 2.0F - cardGap) * 0.5F;
        float cardH = 102.0F;
        int rows = Math.max(1, (list.size() + 1) / 2);
        float headerH = 44.0F;
        float footerH = 40.0F;
        float contentH = rows * cardH + Math.max(0, rows - 1) * cardGap;
        float maxPanelH = Math.max(210.0F, h - 160.0F);
        float panelH = Math.min(maxPanelH, headerH + contentH + footerH + pad);
        float viewportH = panelH - headerH - footerH - 6.0F;
        drawerMaxScroll = Math.max(0.0F, contentH - viewportH);
        drawerScroll = MathHelper.clamp(drawerScroll, 0.0F, drawerMaxScroll);

        // Rises smoothly upward above the bottom floating capsule
        float px = MathHelper.clamp(presetsBtnRect.x + presetsBtnRect.w * 0.5F - panelW * 0.5F, 22.0F, w - 22.0F - panelW);
        float py = capsuleRect.y - 12.0F - panelH + (1.0F - ease) * 14.0F;
        drawerPanelRect.set(px, py, panelW, panelH);

        drawFrostedGlassPanel(px, py, panelW, panelH, 16.0F, 0.70F * alpha, 0.45F * alpha);

        TrueTypeFont titleFont = AetherisPalette.titleSm();
        TrueTypeFont bodyFont = AetherisPalette.labelLg();
        RenderUtils.drawString(titleFont, px + pad, py + 23.0F, "Background Presets",
                ColorHelper.applyAlpha(0xFFFFFFFF, 0.96F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        float refW = 60.0F;
        float refH = 22.0F;
        drawerRefreshRect.set(px + panelW - pad - refW, py + 12.0F, refW, refH);
        boolean refHov = drawerRefreshRect.hit(mx, my);
        RenderUtils.drawSmoothRoundedRect(drawerRefreshRect.x, drawerRefreshRect.y, refW, refH, 11.0F,
                ColorHelper.applyAlpha(0xFFFFFFFF, (refHov ? 0.18F : 0.09F) * alpha));
        RenderUtils.drawString(bodyFont, drawerRefreshRect.x + refW * 0.5F, drawerRefreshRect.y + refH * 0.5F,
                "Rescan", ColorHelper.applyAlpha(0xFFFFFFFF, 0.88F * alpha), FontAlignment.CENTER, FontAlignment.CENTER);

        presetCardRects.clear();
        presetCardIds.clear();
        float gridTop = py + headerH;
        ScissorUtils.startScissorRect(px + pad - 2.0F, gridTop, panelW - pad * 2.0F + 4.0F, viewportH);
        try {
            for (int i = 0; i < list.size(); i++) {
                MenuBackgroundManager.BackgroundPreset preset = list.get(i);
                int col = i % 2;
                int row = i / 2;
                float cx = px + pad + col * (cardW + cardGap);
                float cy = gridTop + row * (cardH + cardGap) - drawerScroll;

                RectF cardRect = new RectF();
                cardRect.set(cx, cy, cardW, cardH);
                presetCardRects.add(cardRect);
                presetCardIds.add(preset.id);

                if (cy + cardH < gridTop - 4.0F || cy > gridTop + viewportH + 4.0F) {
                    continue;
                }

                boolean active = currentPreset != null && preset.id.equals(currentPreset.id);
                boolean hov = cardRect.hit(mx, my) && my >= gridTop && my <= gridTop + viewportH;
                MenuBackgroundManager.DynamicThemeColors pCols = preset.colors();

                // Borderless elevation card (zero outline/stroke — uses clean low-sat fill tint)
                int cardFill = active
                        ? ColorHelper.applyAlpha(0xFF000000 | pCols.capsuleTintRgb, 0.92F * alpha)
                        : ColorHelper.applyAlpha(hov ? 0xFF1E2028 : 0xFF14161C, (hov ? 0.84F : 0.74F) * alpha);
                RenderUtils.drawSmoothRoundedRect(cx, cy, cardW, cardH, 10.0F, cardFill);
                if (active) {
                    RenderUtils.drawSmoothRoundedRect(cx, cy, cardW, cardH, 10.0F,
                            ColorHelper.applyAlpha(0xFF000000 | pCols.accentRgb, 0.14F * alpha));
                }

                float thumbH = 68.0F;
                Texture thumb = preset.thumbTexture();
                if (thumb != null) {
                    beginRoundedClip(cx + 3.0F, cy + 3.0F, cardW - 6.0F, thumbH, 8.0F);
                    RenderUtils.drawImage(cx + 3.0F, cy + 3.0F, cardW - 6.0F, thumbH, thumb,
                            ColorHelper.applyAlpha(0xFFFFFFFF, (hov || active ? 1.0F : 0.84F) * alpha), false);
                    endStencilClip();
                }

                if (preset.video) {
                    RenderUtils.drawSmoothRoundedRect(cx + cardW - 44.0F, cy + 6.0F, 38.0F, 15.0F, 7.5F,
                            ColorHelper.applyAlpha(0xFF0E1016, 0.78F * alpha));
                    RenderUtils.drawString(AetherisPalette.labelSm(), cx + cardW - 25.0F, cy + 13.5F, "VIDEO",
                            ColorHelper.applyAlpha(0xFF000000 | pCols.accentRgb, alpha),
                            FontAlignment.CENTER, FontAlignment.CENTER);
                }

                float textY = cy + thumbH + 17.0F;
                int dotArgb = ColorHelper.applyAlpha(0xFF000000 | pCols.accentRgb, alpha);
                RenderUtils.drawSmoothRoundedRect(cx + 8.0F, textY - 3.5F, 7.0F, 7.0F, 3.5F, dotArgb);
                RenderUtils.drawString(bodyFont, cx + 20.0F, textY, preset.displayName,
                        ColorHelper.applyAlpha(0xFFFFFFFF, (active ? 0.98F : 0.84F) * alpha),
                        FontAlignment.LEFT, FontAlignment.CENTER);
            }
        } finally {
            ScissorUtils.restoreScissor();
        }

        float footY = py + panelH - footerH;
        drawerImportRect.set(px + pad, footY + 5.0F, panelW - pad * 2.0F, 26.0F);
        boolean impHov = drawerImportRect.hit(mx, my);
        RenderUtils.drawSmoothRoundedRect(drawerImportRect.x, drawerImportRect.y,
                drawerImportRect.w, drawerImportRect.h, 13.0F,
                rgbFloatsToArgb(accentRgb, (impHov ? 0.34F : 0.20F) * alpha));
        RenderUtils.drawString(bodyFont, drawerImportRect.x + drawerImportRect.w * 0.5F,
                drawerImportRect.y + drawerImportRect.h * 0.5F,
                "+ Import Image or Video (PNG, JPG, MP4, GIF)",
                ColorHelper.applyAlpha(0xFFFFFFFF, 0.94F * alpha), FontAlignment.CENTER, FontAlignment.CENTER);
    }

    private void drawStatusToast(float w, String notice, float reveal) {
        TrueTypeFont font = AetherisPalette.labelLg();
        float tw = font.getWidth(notice) + 32.0F;
        float th = 30.0F;
        float tx = (w - tw) * 0.5F;
        float ty = 22.0F;
        drawFrostedGlassPanel(tx, ty, tw, th, th * 0.5F, 0.64F * reveal, 0.38F * reveal);
        RenderUtils.drawString(font, tx + tw * 0.5F, ty + th * 0.5F, notice,
                ColorHelper.applyAlpha(0xFFFFFFFF, 0.95F * reveal), FontAlignment.CENTER, FontAlignment.CENTER);
    }

    private void drawFrostedGlassPanel(float x, float y, float w, float h, float radius,
                                       float fillAlpha, float shadowAlpha) {
        int accentInt = rgbFloatsToArgb(accentRgb, 1.0F) & 0x00FFFFFF;
        if (shadowAlpha > 0.01F) {
            io.github.sst.remake.module.impl.gui.VisualThemeModule.drawAlignedShadow(
                    x, y, w, h, radius, shadowAlpha
            );
            io.github.sst.remake.module.impl.gui.VisualThemeModule.drawAlignedBloom(
                    x, y, w, h, radius, accentInt, shadowAlpha * 0.52F
            );
        }

        RenderUtils.beginRoundedStencil(x, y, w, h, radius);
        try {
            if (Client.INSTANCE.configManager == null || Client.INSTANCE.configManager.guiBlur) {
                int prevRadius = ShaderUtils.radius;
                ShaderUtils.radius = 18;
                io.github.sst.remake.processor.impl.HudProcessor.registerBlurArea((int) x, (int) y, (int) w, (int) h);
                io.github.sst.remake.processor.impl.HudProcessor.renderFinalBlur();
                ShaderUtils.radius = prevRadius;
            }
            RenderUtils.drawRect(x, y, w, h, rgbFloatsToArgb(capsuleTintRgb, fillAlpha));
        } finally {
            RenderUtils.endRoundedStencil();
        }
    }

    @Override
    public boolean onMouseDown(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton != 0 && mouseButton != 1) {
            return super.onMouseDown(mouseX, mouseY, mouseButton);
        }

        // 1) Presets drawer interactions
        if (drawerOpen && drawerAnim > 0.15F) {
            if (drawerImportRect.hit(mouseX, mouseY) && mouseButton == 0) {
                SoundUtils.play("clicksound");
                MenuBackgroundManager.INSTANCE.openReplaceBackgroundDialog();
                return true;
            }
            if (drawerRefreshRect.hit(mouseX, mouseY) && mouseButton == 0) {
                SoundUtils.play("clicksound");
                MenuBackgroundManager.INSTANCE.scanCustomFolder();
                MenuBackgroundManager.INSTANCE.setStatusNotice("Rescanned backgrounds folder");
                return true;
            }
            if (drawerPanelRect.hit(mouseX, mouseY)) {
                if (mouseButton == 0) {
                    for (int i = 0; i < presetCardRects.size() && i < presetCardIds.size(); i++) {
                        if (presetCardRects.get(i).hit(mouseX, mouseY)) {
                            SoundUtils.play("clicksound");
                            MenuBackgroundManager.INSTANCE.selectPreset(presetCardIds.get(i));
                            return true;
                        }
                    }
                }
                return true;
            }
            if (!presetsBtnRect.hit(mouseX, mouseY)) {
                drawerOpen = false;
            }
        }

        // 2) Expanded bottom capsule interactions
        if (capsuleExpand > 0.55F && capsuleRect.hit(mouseX, mouseY)) {
            if (presetsBtnRect.hit(mouseX, mouseY) && mouseButton == 0) {
                SoundUtils.play("clicksound");
                drawerOpen = !drawerOpen;
                if (drawerOpen) MenuBackgroundManager.INSTANCE.scanCustomFolder();
                return true;
            }
            if (replaceBtnRect.hit(mouseX, mouseY) && mouseButton == 0) {
                SoundUtils.play("clicksound");
                MenuBackgroundManager.INSTANCE.openReplaceBackgroundDialog();
                return true;
            }
            if (recBtnRect.hit(mouseX, mouseY) && mouseButton == 0) {
                SoundUtils.play("clicksound");
                boolean started = io.github.sst.remake.record.ClientRecorderManager.INSTANCE.toggleRecording();
                MenuBackgroundManager.INSTANCE.setStatusNotice(started
                        ? "Recording started (Main Menu + Game)"
                        : "Recording saved to recordings/");
                return true;
            }
            if (ViaUtils.isLoaded() && viaBtnRect.hit(mouseX, mouseY)) {
                SoundUtils.play("clicksound");
                if (mouseButton == 1) {
                    ViaUtils.toggle18AndNative();
                } else {
                    ViaUtils.openProtocolSelectionScreen(client.currentScreen);
                }
                return true;
            }
            if (modeBtnRect.hit(mouseX, mouseY) && mouseButton == 0) {
                SoundUtils.play("clicksound");
                onScreenClosed();
                Client.INSTANCE.screenProcessor.handle(new ModeSelectScreen());
                return true;
            }
            if (styleBtnRect.hit(mouseX, mouseY) && mouseButton == 0) {
                SoundUtils.play("clicksound");
                onScreenClosed();
                Client.INSTANCE.screenProcessor.handle(new VisualSelectScreen());
                return true;
            }
            if (exitBtnRect.hit(mouseX, mouseY) && mouseButton == 0) {
                onScreenClosed();
                io.github.sst.remake.util.system.ExitWatchdog.armStopWatchdog(5000L);
                MinecraftClient.getInstance().scheduleStop();
                return true;
            }
            if (mouseButton == 0) {
                if (mainBtnRects[0].hit(mouseX, mouseY)) {
                    SoundUtils.play("clicksound");
                    onScreenClosed();
                    MinecraftClient.getInstance().setScreen(new RealmsMainScreen(client.currentScreen));
                    return true;
                }
                if (mainBtnRects[1].hit(mouseX, mouseY)) {
                    SoundUtils.play("clicksound");
                    onScreenClosed();
                    MinecraftClient.getInstance().setScreen(new OptionsScreen(client.currentScreen, client.options));
                    return true;
                }
                if (mainBtnRects[2].hit(mouseX, mouseY)) {
                    SoundUtils.play("clicksound");
                    onScreenClosed();
                    Client.INSTANCE.screenProcessor.handle(new AetherisAltManagerScreen());
                    return true;
                }
            }
            return true;
        }

        if (mouseButton != 0) {
            return super.onMouseDown(mouseX, mouseY, mouseButton);
        }

        // 3) Diagonal Split: Left = Singleplayer, Right = Multiplayer
        int liveW = client.getWindow().getWidth();
        int liveH = client.getWindow().getHeight();
        if (liveW > 0 && liveH > 0 && (this.getWidth() != liveW || this.getHeight() != liveH)) {
            resize(liveW, liveH);
        }
        float w = Math.max(1.0F, this.getWidth());
        float h = Math.max(1.0F, this.getHeight());
        SoundUtils.play("clicksound");
        onScreenClosed();
        if (mouseX < seamXAt(mouseY, w, h)) {
            MinecraftClient.getInstance().setScreen(new SelectWorldScreen(client.currentScreen));
        } else {
            MinecraftClient.getInstance().setScreen(new MultiplayerScreen(client.currentScreen));
        }
        return true;
    }

    @Override
    public void onScroll(float scroll) {
        if (drawerOpen && drawerMaxScroll > 0.0F) {
            drawerScroll = MathHelper.clamp(drawerScroll - scroll * 28.0F, 0.0F, drawerMaxScroll);
        }
        super.onScroll(scroll);
    }

    @Override
    public void keyPressed(int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && drawerOpen) {
            drawerOpen = false;
            return;
        }
        super.keyPressed(keyCode);
    }

    // ------------------------------------------------------------- GL helpers

    private static void lerpColor(float[] dst, int targetRgb, float t) {
        float tr = ((targetRgb >> 16) & 0xFF) / 255.0F;
        float tg = ((targetRgb >> 8) & 0xFF) / 255.0F;
        float tb = (targetRgb & 0xFF) / 255.0F;
        dst[0] += (tr - dst[0]) * t;
        dst[1] += (tg - dst[1]) * t;
        dst[2] += (tb - dst[2]) * t;
    }

    private static int rgbFloatsToArgb(float[] rgb, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
        int r = Math.max(0, Math.min(255, Math.round(rgb[0] * 255.0F)));
        int g = Math.max(0, Math.min(255, Math.round(rgb[1] * 255.0F)));
        int b = Math.max(0, Math.min(255, Math.round(rgb[2] * 255.0F)));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static void fillPolygonColor(float[] xy, float r, float g, float b, float a) {
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.color4f(r, g, b, a);
        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        for (int i = 0; i < xy.length; i += 2) {
            StateManager.vertex2f(xy[i], xy[i + 1]);
        }
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void drawAngledRibbon(float x1, float y1, float x2, float y2, float halfWidth,
                                         float r, float g, float b, float a) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1.0E-4F) return;
        float nx = (-dy / len) * halfWidth;
        float ny = (dx / len) * halfWidth;

        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.color4f(r, g, b, a);
        StateManager.begin(GL11.GL_QUADS);
        StateManager.vertex2f(x1 + nx, y1 + ny);
        StateManager.vertex2f(x1 - nx, y1 - ny);
        StateManager.vertex2f(x2 - nx, y2 - ny);
        StateManager.vertex2f(x2 + nx, y2 + ny);
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void drawFilledCircle(float cx, float cy, float radius,
                                         float r, float g, float b, float a) {
        final int segs = 32;
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.color4f(r, g, b, a);
        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        StateManager.vertex2f(cx, cy);
        for (int i = 0; i <= segs; i++) {
            double ang = (Math.PI * 2.0D * i) / segs;
            StateManager.vertex2f(cx + (float) Math.cos(ang) * radius, cy + (float) Math.sin(ang) * radius);
        }
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void drawRing(float cx, float cy, float radius, float thickness, int argb) {
        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        float inner = Math.max(0.5F, radius - thickness);
        final int segs = 24;
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.color4f(r, g, b, a);
        StateManager.begin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= segs; i++) {
            double ang = (Math.PI * 2.0D * i) / segs;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            StateManager.vertex2f(cx + cos * radius, cy + sin * radius);
            StateManager.vertex2f(cx + cos * inner, cy + sin * inner);
        }
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void beginRoundedClip(float x, float y, float w, float h, float r) {
        StateManager.enable(GL11.GL_STENCIL_TEST);
        StateManager.stencilMask(0xFF);
        StateManager.clear(GL11.GL_STENCIL_BUFFER_BIT);
        StateManager.stencilFunc(GL11.GL_ALWAYS, 1, 0xFF);
        StateManager.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
        StateManager.colorMask(false, false, false, false);
        StateManager.depthMask(false);

        RenderUtils.drawSmoothRoundedRect(x, y, w, h, r, 0xFFFFFFFF);

        StateManager.colorMask(true, true, true, true);
        StateManager.depthMask(true);
        StateManager.stencilMask(0x00);
        StateManager.stencilFunc(GL11.GL_EQUAL, 1, 0xFF);
    }

    private static void endStencilClip() {
        StateManager.stencilMask(0xFF);
        StateManager.disable(GL11.GL_STENCIL_TEST);
    }
}
