package io.github.sst.remake.gui.screen.mainmenu;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.module.ClientPlayMode;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.client.ClientVisualTheme;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.ImageUtils;
import io.github.sst.remake.util.render.image.Resources;
import io.github.sst.remake.util.system.io.audio.SoundUtils;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.texture.Texture;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;

/**
 * 1:1 SIGMA PROD frosted-glass Visual Selection Screen:
 * - Full-bleed HD Makoto Shinkai twilight sky artwork (Your Name).
 * - Centered bold geometric "SIGMA PROD" hero wordmark.
 * - Top full-width frosted banner card (active HVH / BYPASS mode switcher).
 * - Bottom-left frosted card: "Jello" rendered in the client font (Helvetica Neue Light) with NO shadow.
 * - Bottom-right frosted card: "Jello Next" rendered in a new artistic display font (Yeseva One).
 * - Real-time Fluent Reveal mouse-tracking radial spotlight & proximity-lit glass borders across all cards.
 * - Bottom centered minimalist icon row matching the 1:1 SIGMA PROD layout.
 */
public class VisualSelectScreen extends Screen implements IMinecraft {
    private static final class CrispText {
        final Texture texture;
        final float w;
        final float h;

        CrispText(Texture texture, float w, float h) {
            this.texture = texture;
            this.w = w;
            this.h = h;
        }
    }

    private static Texture bgTexture;
    private static int bgW = 1920;
    private static int bgH = 1080;

    private static CrispText sigmaProdTitle;
    private static CrispText jelloCardTitle;       // Client font (Helvetica Neue Light), NO shadow
    private static CrispText jelloNextCardTitle;   // New artistic display font (Yeseva One)

    private final long openNs = System.nanoTime();
    private long lastFrameNs = System.nanoTime();

    private float parallaxX;
    private float parallaxY;
    private boolean firstParallax = true;

    private float trackedMouseX = -1000.0F;
    private float trackedMouseY = -1000.0F;
    private boolean mouseInitialized = false;

    private float topHover;
    private float leftHover;
    private float rightHover;

    // Cached card rects for click handling
    private float topX, topY, topW, topH;
    private float leftX, leftY, leftW, leftH;
    private float rightX, rightY, rightW, rightH;

    /** Optional automated smoke hover coordinate override (null = real mouse). */
    private float[] forcedCursorPos = null;

    public VisualSelectScreen() {
        super("Visual Select");
        this.setListening(false);
    }

    public void setForcedCursorRatio(Float rx, Float ry) {
        if (rx == null || ry == null) {
            this.forcedCursorPos = null;
        } else {
            this.forcedCursorPos = new float[]{rx, ry};
        }
    }

    public void resize(int width, int height) {
        if (this.width == width && this.height == height) return;
        setWidth(width);
        setHeight(height);
        firstParallax = true;
    }

    private static void ensureAssets() {
        if (bgTexture == null) {
            try (InputStream stream = Resources.readInputStream("jello/menu/visual_select_bg.jpg")) {
                BufferedImage img = ImageIO.read(stream);
                if (img != null) {
                    bgW = img.getWidth();
                    bgH = img.getHeight();
                    bgTexture = ImageUtils.createTexture("visual_select_shinkai_bg", img);
                }
            } catch (Exception e) {
                Client.LOGGER.error("Failed to load visual select Shinkai background", e);
                bgTexture = Resources.MENU_BACKGROUND;
            }
        }
        if (sigmaProdTitle == null) {
            sigmaProdTitle = renderSigmaProdTitle();
        }
        if (jelloCardTitle == null) {
            // Left Jello card: Jello client font (helvetica-neue-light.ttf), ultra-crisp 2x retina, NO shadow!
            jelloCardTitle = renderSingleWordmark("Jello", "font/helvetica-neue-light.ttf", Font.PLAIN, 30.0F, 1.0F, "vis_title_jello");
        }
        if (jelloNextCardTitle == null) {
            // Right Jello Next card: brand-new artistic display font (Yeseva One), ultra-crisp 2x retina!
            jelloNextCardTitle = renderSingleWordmark("Jello Next", "font/visual_next_artistic.ttf", Font.PLAIN, 27.0F, 1.2F, "vis_title_jello_next");
        }
    }

    private static CrispText renderSigmaProdTitle() {
        final float ss = 2.0F;
        final float mainPx = 80.0F * ss;
        final float supPx = 28.0F * ss;
        final int padX = (int) (18.0F * ss);
        final int padY = (int) (16.0F * ss);

        Font mainFont;
        Font supFont;
        try (InputStream s1 = Resources.readInputStream("font/SF-UI-Display-Bold.ttf")) {
            Font loaded = Font.createFont(Font.TRUETYPE_FONT, s1);
            mainFont = loaded.deriveFont(Font.BOLD, mainPx);
            supFont = loaded.deriveFont(Font.BOLD, supPx);
        } catch (Exception e) {
            mainFont = new Font("SansSerif", Font.BOLD, Math.round(mainPx));
            supFont = new Font("SansSerif", Font.BOLD, Math.round(supPx));
        }

        BufferedImage probe = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gp = probe.createGraphics();
        applyCrispHints(gp);
        gp.setFont(mainFont);
        FontMetrics fmMain = gp.getFontMetrics();
        int mainW = fmMain.stringWidth("SIGMA");
        int mainAsc = fmMain.getAscent();
        int mainDesc = fmMain.getDescent();
        gp.setFont(supFont);
        FontMetrics fmSup = gp.getFontMetrics();
        int supW = fmSup.stringWidth("PROD");
        gp.dispose();

        int gap = Math.round(6.0F * ss);
        int imgW = mainW + gap + supW + padX * 2;
        int imgH = mainAsc + mainDesc + padY * 2;

        BufferedImage img = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        applyCrispHints(g);
        g.setColor(Color.WHITE);
        g.setFont(mainFont);
        g.drawString("SIGMA", padX, padY + mainAsc);

        // Superscript "PROD" aligned neatly to top cap-height of "SIGMA"
        g.setFont(supFont);
        int supY = padY + Math.round(mainAsc * 0.44F);
        g.drawString("PROD", padX + mainW + gap, supY);
        g.dispose();

        try {
            return new CrispText(ImageUtils.createTexture("vis_sigma_prod_title", img), imgW / ss, imgH / ss);
        } catch (Exception e) {
            return new CrispText(null, imgW / ss, imgH / ss);
        }
    }

    private static CrispText renderSingleWordmark(String text, String fontPath, int style,
                                                  float logicalPt, float trackingPx, String texKey) {
        final float ss = 2.0F;
        final float px = logicalPt * ss;
        final float track = trackingPx * ss;
        final int padX = (int) (8.0F * ss);
        final int padY = (int) (8.0F * ss);

        Font font;
        try (InputStream stream = Resources.readInputStream(fontPath)) {
            font = Font.createFont(Font.TRUETYPE_FONT, stream).deriveFont(style, px);
        } catch (Exception e) {
            font = new Font("SansSerif", style, Math.round(px));
        }

        BufferedImage probe = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gp = probe.createGraphics();
        applyCrispHints(gp);
        gp.setFont(font);
        FontMetrics fm = gp.getFontMetrics();
        float adv = 0.0F;
        for (int i = 0; i < text.length(); i++) {
            adv += fm.charWidth(text.charAt(i));
            if (i + 1 < text.length()) adv += track;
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
            String ch = String.valueOf(text.charAt(i));
            g.drawString(ch, cx, by);
            cx += fm.charWidth(text.charAt(i)) + track;
        }
        g.dispose();

        try {
            return new CrispText(ImageUtils.createTexture(texKey, img), imgW / ss, imgH / ss);
        } catch (Exception e) {
            return new CrispText(null, imgW / ss, imgH / ss);
        }
    }

    private static void applyCrispHints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    public void selectVisual(ClientVisualTheme theme) {
        SoundUtils.play("clicksound");
        VisualThemeModule.applyTheme(theme, false);
        if (Client.INSTANCE.configManager != null) {
            Client.INSTANCE.configManager.saveClientConfig();
        }
        Client.INSTANCE.screenProcessor.handle(new ModeSelectScreen());
    }

    @Override
    public boolean onMouseDown(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton != 0) return super.onMouseDown(mouseX, mouseY, mouseButton);

        if (hit(mouseX, mouseY, leftX, leftY, leftW, leftH)) {
            selectVisual(ClientVisualTheme.JELLO);
            return true;
        }
        if (hit(mouseX, mouseY, rightX, rightY, rightW, rightH)) {
            selectVisual(ClientVisualTheme.AETHERIS);
            return true;
        }
        if (hit(mouseX, mouseY, topX, topY, topW, topH)) {
            SoundUtils.play("clicksound");
            Client.INSTANCE.screenProcessor.handle(new ModeSelectScreen());
            return true;
        }
        return super.onMouseDown(mouseX, mouseY, mouseButton);
    }

    @Override
    public void keyPressed(int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_1 || keyCode == GLFW.GLFW_KEY_KP_1) {
            selectVisual(ClientVisualTheme.JELLO);
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_2 || keyCode == GLFW.GLFW_KEY_KP_2) {
            selectVisual(ClientVisualTheme.AETHERIS);
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            Client.INSTANCE.screenProcessor.handle(new ModeSelectScreen());
            return;
        }
        super.keyPressed(keyCode);
    }

    private static boolean hit(float mx, float my, float x, float y, float w, float h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    @Override
    public void draw(float partialTicks) {
        ensureAssets();

        long now = System.nanoTime();
        float dt = MathHelper.clamp((now - lastFrameNs) / 1_000_000_000.0F, 0.001F, 0.05F);
        lastFrameNs = now;

        float elapsedSec = (now - openNs) / 1_000_000_000.0F;
        float revT = MathHelper.clamp(elapsedSec / 0.45F, 0.0F, 1.0F);
        float invRev = 1.0F - revT;
        float reveal = 1.0F - invRev * invRev * invRev;

        float w = Math.max(1.0F, this.getWidth());
        float h = Math.max(1.0F, this.getHeight());

        float rawMx;
        float rawMy;
        if (forcedCursorPos != null) {
            rawMx = w * forcedCursorPos[0];
            rawMy = h * forcedCursorPos[1];
        } else {
            rawMx = Math.clamp(getMouseX(), 0, (int) w);
            rawMy = Math.clamp(getMouseY(), 0, (int) h);
        }

        if (!mouseInitialized) {
            trackedMouseX = rawMx;
            trackedMouseY = rawMy;
            mouseInitialized = true;
        } else {
            float mSmooth = 1.0F - (float) Math.exp(-24.0 * dt);
            trackedMouseX += (rawMx - trackedMouseX) * mSmooth;
            trackedMouseY += (rawMy - trackedMouseY) * mSmooth;
        }

        // Gentle parallax Makoto Shinkai background
        float targetPx = ((rawMx / w) - 0.5F) * -22.0F;
        float targetPy = ((rawMy / h) - 0.5F) * -14.0F;
        if (firstParallax) {
            parallaxX = targetPx;
            parallaxY = targetPy;
            firstParallax = false;
        }
        parallaxX += (targetPx - parallaxX) * Math.min(1.0F, dt * 6.5F);
        parallaxY += (targetPy - parallaxY) * Math.min(1.0F, dt * 6.5F);

        drawBackgroundCover(w, h, reveal);

        // Subtle atmospheric darkening scrim for crisp SIGMA PROD frosted glass contrast
        RenderUtils.drawRoundedRect(0.0F, 0.0F, w, h,
                ColorHelper.applyAlpha(new Color(10, 12, 18).getRGB(), 0.36F * reveal));

        // Capture full background once for crisp frosted Gaussian blur inside every card
        StateManager.requestBlur();

        // 1:1 SIGMA PROD layout proportions scaled cleanly to window size
        float clusterW = MathHelper.clamp(w * 0.54F, 480.0F, 680.0F);
        float cardH = MathHelper.clamp(h * 0.135F, 84.0F, 104.0F);
        float gap = 10.0F;
        float halfW = (clusterW - gap) * 0.5F;

        float titleH = sigmaProdTitle != null ? sigmaProdTitle.h : 88.0F;
        float titleGap = MathHelper.clamp(h * 0.055F, 28.0F, 48.0F);
        float iconsGap = MathHelper.clamp(h * 0.048F, 24.0F, 40.0F);
        float totalBlockH = titleH + titleGap + cardH * 2.0F + gap + iconsGap + 24.0F;
        float blockTopY = (h - totalBlockH) * 0.5F + (1.0F - reveal) * 14.0F;

        // 1) Centered "SIGMA PROD" Hero Wordmark
        if (sigmaProdTitle != null && sigmaProdTitle.texture != null) {
            float tx = (w - sigmaProdTitle.w) * 0.5F;
            float ty = blockTopY;
            RenderUtils.drawImage(tx, ty, sigmaProdTitle.w, sigmaProdTitle.h, sigmaProdTitle.texture,
                    ColorHelper.applyAlpha(-1, reveal), true);
        }

        // Card rectangles (1:1 SIGMA PROD 1-over-2 grid)
        topW = clusterW;
        topH = cardH;
        topX = (w - clusterW) * 0.5F;
        topY = blockTopY + titleH + titleGap;

        leftW = halfW;
        leftH = cardH;
        leftX = topX;
        leftY = topY + topH + gap;

        rightW = halfW;
        rightH = cardH;
        rightX = leftX + leftW + gap;
        rightY = leftY;

        float hSmooth = 1.0F - (float) Math.exp(-12.0 * dt);
        topHover += ((hit(rawMx, rawMy, topX, topY, topW, topH) ? 1.0F : 0.0F) - topHover) * hSmooth;
        leftHover += ((hit(rawMx, rawMy, leftX, leftY, leftW, leftH) ? 1.0F : 0.0F) - leftHover) * hSmooth;
        rightHover += ((hit(rawMx, rawMy, rightX, rightY, rightW, rightH) ? 1.0F : 0.0F) - rightHover) * hSmooth;

        boolean hasActiveCursor = forcedCursorPos != null || (rawMx > 2 && rawMx < w - 2 && rawMy > 2 && rawMy < h - 2);

        // 2) Top Wide Frosted Glass Banner Card (Quick continue into Mode Select)
        drawTopModeBannerCard(topX, topY, topW, topH, "Select Style", "1.8 - 1.21",
                topHover, hasActiveCursor, reveal);

        // 3) Bottom-Left Frosted Glass Card: Jello (Client Font, NO SHADOW!)
        drawVisualChoiceCard(leftX, leftY, leftW, leftH, jelloCardTitle, "1.8 - 1.21",
                false, leftHover, hasActiveCursor, reveal);

        // 4) Bottom-Right Frosted Glass Card: Jello Next (New Artistic Display Font!)
        drawVisualChoiceCard(rightX, rightY, rightW, rightH, jelloNextCardTitle, "1.8 - 1.21",
                true, rightHover, hasActiveCursor, reveal);

        // 5) Bottom Centered Minimalist White Icon Row (1:1 SIGMA PROD footer balance)
        drawFooterIcons(w * 0.5F, leftY + leftH + iconsGap + 10.0F, reveal);

        super.draw(partialTicks);
    }

    private void drawBackgroundCover(float w, float h, float reveal) {
        if (bgTexture == null) return;
        float bgAspect = (float) bgW / Math.max(1.0F, (float) bgH);
        float winAspect = w / Math.max(1.0F, h);
        float drawW;
        float drawH;
        if (winAspect > bgAspect) {
            drawW = w * 1.05F;
            drawH = drawW / bgAspect;
        } else {
            drawH = h * 1.05F;
            drawW = drawH * bgAspect;
        }
        float x = (w - drawW) * 0.5F + parallaxX;
        float y = (h - drawH) * 0.5F + parallaxY;
        RenderUtils.drawImage(x, y, drawW, drawH, bgTexture, ColorHelper.applyAlpha(-1, reveal), true);
    }

    private void drawTopModeBannerCard(float x, float y, float w, float h,
                                       String title, String subtitle,
                                       float hover, boolean cursorActive, float alpha) {
        // Subtle soft shadow behind frosted glass card
        RenderUtils.drawSmoothRoundedRect(x - 3.0F, y + 3.0F, w + 6.0F, h + 4.0F, 3.0F,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.24F * alpha));

        ScissorUtils.startScissorRect(x, y, w, h);
        StateManager.drawBlur();

        // Dark frosted glass base
        RenderUtils.drawRect(x, y, w, h,
                ColorHelper.applyAlpha(new Color(22, 26, 36).getRGB(), (0.50F - 0.08F * hover) * alpha));
        RenderUtils.drawRect(x, y, w, h,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, (0.05F + 0.06F * hover) * alpha));

        // Left miniature scenic thumbnail fading smoothly right into frosted glass (1:1 No Addons look)
        float thumbW = w * 0.44F;
        if (bgTexture != null) {
            RenderUtils.drawImage(x, y - h * 0.25F, thumbW, h * 1.50F, bgTexture,
                    ColorHelper.applyAlpha(-1, 0.52F * alpha), true);
            drawHorizontalGradient(x + thumbW * 0.30F, y, thumbW * 0.72F, h,
                    22, 26, 36, 0.0F, 0.78F * alpha);
        }

        // Real-time mouse-tracking radial spotlight inside frosted glass
        if (cursorActive) {
            drawMouseTrackingSpotlight(x, y, w, h, hover, alpha);
        }

        ScissorUtils.restoreScissor();

        // Real-time Fluent Reveal proximity-lit border
        drawProximityLitBorder(x, y, w, h, cursorActive, hover, alpha);

        // Right-aligned crisp title + version tag (1:1 No Addons layout)
        float rightPad = 24.0F;
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_25, x + w - rightPad, y + h * 0.43F, title,
                ColorHelper.applyAlpha(-1, (0.90F + 0.10F * hover) * alpha),
                FontAlignment.RIGHT, FontAlignment.CENTER);
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, x + w - rightPad, y + h * 0.68F, subtitle,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.62F * alpha),
                FontAlignment.RIGHT, FontAlignment.CENTER);
    }

    private void drawVisualChoiceCard(float x, float y, float w, float h,
                                      CrispText titleTex, String versionLabel,
                                      boolean isNextStyle, float hover,
                                      boolean cursorActive, float alpha) {
        // Soft drop shadow
        RenderUtils.drawSmoothRoundedRect(x - 3.0F, y + 3.0F, w + 6.0F, h + 4.0F, 3.0F,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.26F * alpha));

        ScissorUtils.startScissorRect(x, y, w, h);
        StateManager.drawBlur();

        // Frosted glass tint (subtle cool indigo-slate on left, deep twilight slate on right)
        int tintRgb = isNextStyle ? new Color(24, 30, 42).getRGB() : new Color(36, 30, 52).getRGB();
        RenderUtils.drawRect(x, y, w, h,
                ColorHelper.applyAlpha(tintRgb, (0.48F - 0.10F * hover) * alpha));
        RenderUtils.drawRect(x, y, w, h,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, (0.06F + 0.08F * hover) * alpha));

        // Left subtle stylized miniature HUD/UI preview fading right into frosted glass (1:1 screenshot look)
        drawMiniaturePreview(x, y, w, h, isNextStyle, alpha);

        // Real-time mouse-tracking radial glass spotlight
        if (cursorActive) {
            drawMouseTrackingSpotlight(x, y, w, h, hover, alpha);
        }

        ScissorUtils.restoreScissor();

        // Real-time Fluent Reveal proximity-lit border
        drawProximityLitBorder(x, y, w, h, cursorActive, hover, alpha);

        // Right-aligned version label + crisp wordmark
        float rightPad = 20.0F;
        if (titleTex != null && titleTex.texture != null) {
            float scale = 1.00F + 0.045F * hover;
            float tw = titleTex.w * scale;
            float th = titleTex.h * scale;
            float tx = x + w - rightPad - tw;
            float ty = y + (h - th) * 0.5F + 1.0F;

            // Left Jello card: STRICTLY NO SHADOW per user request!
            // Right Jello Next card: subtle soft lift when hovered, crisp artistic display glyph
            if (isNextStyle) {
                RenderUtils.drawImage(tx + 1.0F, ty + 1.5F, tw, th, titleTex.texture,
                        ColorHelper.applyAlpha(ClientColors.BLACK, 0.26F * alpha), true);
            }
            RenderUtils.drawImage(tx, ty, tw, th, titleTex.texture,
                    ColorHelper.applyAlpha(-1, (0.90F + 0.10F * hover) * alpha), true);

            // Subtle "1.8 - 1.21" version tag neatly left of the title (1:1 matching screenshot's "1.8 - 1.16  Jello")
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, tx - 8.0F, y + h * 0.54F, versionLabel,
                    ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, (0.58F + 0.18F * hover) * alpha),
                    FontAlignment.RIGHT, FontAlignment.CENTER);
        }
    }

    private void drawMiniaturePreview(float x, float y, float w, float h, boolean isNextStyle, float alpha) {
        float prevW = w * 0.42F;
        if (!isNextStyle) {
            // Miniature Classic Jello HUD silhouette (top-left Sigma text + TabGUI rows)
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, x + 12.0F, y + 14.0F, "Sigma",
                    ColorHelper.applyAlpha(-1, 0.34F * alpha));
            float boxX = x + 12.0F;
            float boxY = y + 36.0F;
            float boxW = 54.0F;
            float boxH = 44.0F;
            RenderUtils.drawRect(boxX, boxY, boxW, boxH, ColorHelper.applyAlpha(ClientColors.BLACK, 0.22F * alpha));
            RenderUtils.drawRect(boxX, boxY, boxW, 11.0F, ColorHelper.applyAlpha(-1, 0.16F * alpha));
            for (int i = 0; i < 4; i++) {
                RenderUtils.drawRect(boxX + 5.0F, boxY + 4.0F + i * 10.5F, 26.0F + (i % 2) * 10.0F, 2.2F,
                        ColorHelper.applyAlpha(-1, (i == 0 ? 0.42F : 0.22F) * alpha));
            }
        } else {
            // Miniature Jello Next Fluent Acrylic card silhouette
            float mx = x + 12.0F;
            float my = y + 18.0F;
            float mw = 86.0F;
            float mh = h - 36.0F;
            RenderUtils.drawSmoothRoundedRect(mx, my, mw, mh, 6.0F,
                    ColorHelper.applyAlpha(new Color(19, 19, 20).getRGB(), 0.34F * alpha));
            RenderUtils.drawSmoothRoundedOutline(mx, my, mw, mh, 6.0F, 1.0F,
                    ColorHelper.applyAlpha(new Color(185, 200, 215).getRGB(), 0.24F * alpha));
            // Tiny sidebar + pill + 2 cards
            RenderUtils.drawRect(mx + 20.0F, my, 1.0F, mh, ColorHelper.applyAlpha(-1, 0.14F * alpha));
            RenderUtils.drawSmoothRoundedRect(mx + 4.0F, my + 12.0F, 2.5F, 10.0F, 1.2F,
                    ColorHelper.applyAlpha(new Color(185, 200, 215).getRGB(), 0.65F * alpha));
            RenderUtils.drawSmoothRoundedRect(mx + 26.0F, my + 12.0F, 26.0F, mh - 20.0F, 4.0F,
                    ColorHelper.applyAlpha(-1, 0.11F * alpha));
            RenderUtils.drawSmoothRoundedRect(mx + 56.0F, my + 12.0F, 24.0F, mh - 20.0F, 4.0F,
                    ColorHelper.applyAlpha(-1, 0.11F * alpha));
        }

        // Smooth rightward frost fade into the glass body
        drawHorizontalGradient(x + prevW * 0.45F, y, prevW * 0.65F, h,
                22, 26, 36, 0.0F, 0.42F * alpha);
    }

    /**
     * Real-time Fluent Reveal radial spotlight tracking the exact live cursor inside the frosted glass card.
     */
    private void drawMouseTrackingSpotlight(float x, float y, float w, float h, float hover, float alpha) {
        // Compute distance from cursor to nearest point on card rect so nearby cards also catch subtle light bleed!
        float clampedX = MathHelper.clamp(trackedMouseX, x, x + w);
        float clampedY = MathHelper.clamp(trackedMouseY, y, y + h);
        float dist = (float) Math.hypot(trackedMouseX - clampedX, trackedMouseY - clampedY);
        float proximity = MathHelper.clamp(1.0F - dist / 150.0F, 0.0F, 1.0F);
        float peakAlpha = (0.07F * proximity * proximity + 0.18F * hover) * alpha;
        if (peakAlpha <= 0.004F) return;

        float radius = 155.0F + 45.0F * hover;
        int segs = 36;

        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        StateManager.color4f(0.95F, 0.97F, 1.0F, peakAlpha);
        StateManager.vertex2f(trackedMouseX, trackedMouseY);
        StateManager.color4f(0.95F, 0.97F, 1.0F, 0.0F);
        for (int i = 0; i <= segs; i++) {
            double ang = (Math.PI * 2.0 * i) / segs;
            StateManager.vertex2f(
                    trackedMouseX + (float) Math.cos(ang) * radius,
                    trackedMouseY + (float) Math.sin(ang) * radius
            );
        }
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * Subdivided Fluent Reveal border that glows brightest on the exact edge pixels nearest the live mouse pointer!
     */
    private void drawProximityLitBorder(float x, float y, float w, float h,
                                        boolean cursorActive, float hover, float alpha) {
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.lineWidth(1.0F);

        drawLitEdge(x, y, x + w, y, 24, cursorActive, hover, alpha);
        drawLitEdge(x + w, y, x + w, y + h, 10, cursorActive, hover, alpha);
        drawLitEdge(x + w, y + h, x, y + h, 24, cursorActive, hover, alpha);
        drawLitEdge(x, y + h, x, y, 10, cursorActive, hover, alpha);

        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void drawLitEdge(float x0, float y0, float x1, float y1, int segments,
                             boolean cursorActive, float hover, float alpha) {
        StateManager.begin(GL11.GL_LINE_STRIP);
        for (int i = 0; i <= segments; i++) {
            float t = (float) i / (float) segments;
            float px = MathHelper.lerp(t, x0, x1);
            float py = MathHelper.lerp(t, y0, y1);
            float baseA = (0.18F + 0.14F * hover) * alpha;
            float glowA = 0.0F;
            if (cursorActive) {
                float d = (float) Math.hypot(px - trackedMouseX, py - trackedMouseY);
                float near = MathHelper.clamp(1.0F - d / 165.0F, 0.0F, 1.0F);
                glowA = near * near * 0.72F * alpha;
            }
            StateManager.color4f(0.95F, 0.97F, 1.0F, Math.min(0.95F, baseA + glowA));
            StateManager.vertex2f(px, py);
        }
        StateManager.end();
    }

    private void drawHorizontalGradient(float x, float y, float w, float h,
                                        int r, int g, int b, float leftAlpha, float rightAlpha) {
        float rf = r / 255.0F, gf = g / 255.0F, bf = b / 255.0F;
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.begin(GL11.GL_QUADS);
        StateManager.color4f(rf, gf, bf, leftAlpha);
        StateManager.vertex2f(x, y);
        StateManager.vertex2f(x, y + h);
        StateManager.color4f(rf, gf, bf, rightAlpha);
        StateManager.vertex2f(x + w, y + h);
        StateManager.vertex2f(x + w, y);
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void drawFooterIcons(float centerX, float cy, float alpha) {
        int col = ColorHelper.applyAlpha(-1, 0.85F * alpha);
        int dark = ColorHelper.applyAlpha(new Color(14, 16, 22).getRGB(), 0.90F * alpha);

        // Icon 1 (left): Rounded media play badge
        float x1 = centerX - 38.0F;
        RenderUtils.drawSmoothRoundedRect(x1 - 11.0F, cy - 8.0F, 22.0F, 16.0F, 4.5F, col);
        StateManager.enableBlend();
        StateManager.disableTexture();
        StateManager.color4f(0.06F, 0.07F, 0.10F, 0.90F * alpha);
        StateManager.begin(GL11.GL_TRIANGLES);
        StateManager.vertex2f(x1 - 3.0F, cy - 4.0F);
        StateManager.vertex2f(x1 - 3.0F, cy + 4.0F);
        StateManager.vertex2f(x1 + 4.5F, cy);
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);

        // Icon 2 (center): Clean circular community emblem
        float x2 = centerX;
        RenderUtils.drawSmoothRoundedRect(x2 - 9.0F, cy - 9.0F, 18.0F, 18.0F, 9.0F, col);
        RenderUtils.drawSmoothRoundedRect(x2 - 4.5F, cy - 2.0F, 2.5F, 2.5F, 1.25F, dark);
        RenderUtils.drawSmoothRoundedRect(x2 + 2.0F, cy - 2.0F, 2.5F, 2.5F, 1.25F, dark);
        RenderUtils.drawSmoothRoundedRect(x2 - 3.5F, cy + 3.0F, 7.0F, 1.6F, 0.8F, dark);

        // Icon 3 (right): Rounded chat/gaming badge
        float x3 = centerX + 38.0F;
        RenderUtils.drawSmoothRoundedRect(x3 - 10.5F, cy - 8.0F, 21.0F, 16.0F, 5.5F, col);
        RenderUtils.drawSmoothRoundedRect(x3 - 5.0F, cy - 1.5F, 3.0F, 3.0F, 1.5F, dark);
        RenderUtils.drawSmoothRoundedRect(x3 + 2.0F, cy - 1.5F, 3.0F, 3.0F, 1.5F, dark);
    }
}
