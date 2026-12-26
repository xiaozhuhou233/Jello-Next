package io.github.sst.remake.gui.screen.mainmenu;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.module.ClientPlayMode;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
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
 * Editorial Makoto Shinkai diagonal split mode selector:
 * - Full-bleed HD Makoto Shinkai artwork (Suzume door & azure sky).
 * - Clean angled diagonal split line.
 * - Ornate artistic display typography (Cinzel Decorative Bold, 2x supersampled retina textures).
 * - HVH / BYPASS remain completely hidden until hovered; hovering smoothly reveals the hovered label
 *   with upward glide, scale bloom, and ornament expansion, while slightly brightening the hovered side
 *   and darkening the opposite side to emphasize selection.
 */
public class ModeSelectScreen extends Screen implements IMinecraft {
    private static final class ArtisticWordmark {
        final Texture texture;
        final float logicalWidth;
        final float logicalHeight;

        ArtisticWordmark(Texture texture, float logicalWidth, float logicalHeight) {
            this.texture = texture;
            this.logicalWidth = logicalWidth;
            this.logicalHeight = logicalHeight;
        }
    }

    private static Texture shinkaiBackground;
    private static int shinkaiBgW = 1920;
    private static int shinkaiBgH = 1080;
    private static ArtisticWordmark hvhWordmark;
    private static ArtisticWordmark bypassWordmark;

    private final long openNs = System.nanoTime();
    private long lastFrameNs = System.nanoTime();

    private float parallaxX;
    private float parallaxY;
    private boolean firstParallax = true;

    private float splitShift;
    private float leftHover;
    private float rightHover;
    private float leftZoom = 1.0F;
    private float rightZoom = 1.0F;

    /** Optional automated smoke hover override (-1 = left HVH, 1 = right BYPASS, 0 = real mouse). */
    private int forcedHoverSide = 0;

    public ModeSelectScreen() {
        super("Mode Select");
        this.setListening(false);
    }

    public void setForcedHoverSide(int side) {
        this.forcedHoverSide = side;
    }

    public void resize(int width, int height) {
        if (this.width == width && this.height == height) return;
        setWidth(width);
        setHeight(height);
        firstParallax = true;
    }

    private static void ensureAssets() {
        if (shinkaiBackground == null) {
            try (InputStream stream = Resources.readInputStream("jello/menu/mode_select_bg.jpg")) {
                BufferedImage img = ImageIO.read(stream);
                if (img != null) {
                    shinkaiBgW = img.getWidth();
                    shinkaiBgH = img.getHeight();
                    shinkaiBackground = ImageUtils.createTexture("mode_select_shinkai_bg", img);
                }
            } catch (Exception e) {
                Client.LOGGER.error("Failed to load Makoto Shinkai background", e);
                shinkaiBackground = Resources.MENU_BACKGROUND;
            }
        }
        if (hvhWordmark == null) {
            hvhWordmark = renderArtisticWordmark("HVH", "mode_select_art_hvh");
        }
        if (bypassWordmark == null) {
            bypassWordmark = renderArtisticWordmark("BYPASS", "mode_select_art_bypass");
        }
    }

    private static ArtisticWordmark renderArtisticWordmark(String text, String textureKey) {
        final float supersample = 2.0F;
        final float fontSizePx = 76.0F * supersample;
        final float letterSpacing = 12.0F * supersample;
        final int padX = (int) (24.0F * supersample);
        final int padY = (int) (20.0F * supersample);

        Font baseFont;
        try (InputStream stream = Resources.readInputStream("font/mode_artistic.ttf")) {
            baseFont = Font.createFont(Font.TRUETYPE_FONT, stream).deriveFont(Font.BOLD, fontSizePx);
        } catch (Exception e) {
            baseFont = new Font("Serif", Font.BOLD, Math.round(fontSizePx));
        }

        BufferedImage probe = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gProbe = probe.createGraphics();
        applyCrispHints(gProbe);
        gProbe.setFont(baseFont);
        FontMetrics fm = gProbe.getFontMetrics();
        float totalAdvance = 0.0F;
        for (int i = 0; i < text.length(); i++) {
            totalAdvance += fm.charWidth(text.charAt(i));
            if (i + 1 < text.length()) totalAdvance += letterSpacing;
        }
        int ascent = fm.getAscent();
        int descent = fm.getDescent();
        gProbe.dispose();

        int imgW = Math.max(16, Math.round(totalAdvance) + padX * 2);
        int imgH = Math.max(16, ascent + descent + padY * 2);

        BufferedImage image = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        applyCrispHints(g);
        g.setFont(baseFont);
        g.setColor(Color.WHITE);

        float cursorX = padX;
        float baselineY = padY + ascent;
        for (int i = 0; i < text.length(); i++) {
            String ch = String.valueOf(text.charAt(i));
            g.drawString(ch, cursorX, baselineY);
            cursorX += fm.charWidth(text.charAt(i)) + letterSpacing;
        }
        g.dispose();

        try {
            Texture tex = ImageUtils.createTexture(textureKey, image);
            return new ArtisticWordmark(tex, imgW / supersample, imgH / supersample);
        } catch (Exception e) {
            Client.LOGGER.error("Failed to create artistic wordmark texture for {}", text, e);
            return new ArtisticWordmark(null, imgW / supersample, imgH / supersample);
        }
    }

    private static void applyCrispHints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    private float seamTopX() {
        return this.getWidth() * 0.565F + splitShift;
    }

    private float seamBotX() {
        return this.getWidth() * 0.435F + splitShift;
    }

    private float seamXAt(float y) {
        float t = MathHelper.clamp(y / Math.max(1.0F, (float) this.getHeight()), 0.0F, 1.0F);
        return MathHelper.lerp(t, seamTopX(), seamBotX());
    }

    private boolean isMouseLeftHalf(int mouseX, int mouseY) {
        return mouseX < seamXAt(mouseY);
    }

    public void selectMode(ClientPlayMode mode) {
        SoundUtils.play("clicksound");
        Client.INSTANCE.moduleManager.switchPlayMode(mode);
        if (io.github.sst.remake.module.impl.gui.VisualThemeModule.isAetheris()) {
            Client.INSTANCE.screenProcessor.handle(new io.github.sst.remake.gui.screen.aetheris.AetherisMainMenuScreen());
        } else {
            Client.INSTANCE.screenProcessor.handle(new MainMenuScreen());
        }
    }

    @Override
    public boolean onMouseDown(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0) {
            selectMode(isMouseLeftHalf(mouseX, mouseY) ? ClientPlayMode.HVH : ClientPlayMode.BYPASS);
            return true;
        }
        return super.onMouseDown(mouseX, mouseY, mouseButton);
    }

    @Override
    public void keyPressed(int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_1 || keyCode == GLFW.GLFW_KEY_KP_1) {
            selectMode(ClientPlayMode.HVH);
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_2 || keyCode == GLFW.GLFW_KEY_KP_2) {
            selectMode(ClientPlayMode.BYPASS);
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            SoundUtils.play("clicksound");
            Client.INSTANCE.screenProcessor.handle(new VisualSelectScreen());
            return;
        }
        super.keyPressed(keyCode);
    }

    @Override
    public void draw(float partialTicks) {
        ensureAssets();

        long now = System.nanoTime();
        float dtSec = MathHelper.clamp((now - lastFrameNs) / 1_000_000_000.0F, 0.001F, 0.05F);
        lastFrameNs = now;

        float timeSec = (now - openNs) / 1_000_000_000.0F;
        float revealT = MathHelper.clamp(timeSec / 0.50F, 0.0F, 1.0F);
        float invRev = 1.0F - revealT;
        float screenReveal = 1.0F - invRev * invRev * invRev;

        float w = Math.max(1.0F, this.getWidth());
        float h = Math.max(1.0F, this.getHeight());
        int mx = Math.clamp(getMouseX(), 0, (int) w);
        int my = Math.clamp(getMouseY(), 0, (int) h);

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
            boolean hasMouse = mx > 2 && mx < w - 2 && my > 2 && my < h - 2;
            overLeft = hasMouse && isMouseLeftHalf(mx, my);
            overRight = hasMouse && !overLeft;
        }

        float smooth = 1.0F - (float) Math.exp(-8.5 * dtSec);
        float zoomSmooth = 1.0F - (float) Math.exp(-6.5 * dtSec);

        float targetShift = overLeft ? w * 0.065F : (overRight ? -w * 0.065F : 0.0F);
        splitShift += (targetShift - splitShift) * smooth;
        leftHover += ((overLeft ? 1.0F : 0.0F) - leftHover) * smooth;
        rightHover += ((overRight ? 1.0F : 0.0F) - rightHover) * smooth;

        float targetLeftZoom = 1.02F + 0.075F * (overLeft ? 1.0F : 0.0F) - 0.015F * (overRight ? 1.0F : 0.0F);
        float targetRightZoom = 1.02F + 0.075F * (overRight ? 1.0F : 0.0F) - 0.015F * (overLeft ? 1.0F : 0.0F);
        leftZoom += (targetLeftZoom - leftZoom) * zoomSmooth;
        rightZoom += (targetRightZoom - rightZoom) * zoomSmooth;

        float targetPx = ((mx / w) - 0.5F) * -28.0F;
        float targetPy = ((my / h) - 0.5F) * -18.0F;
        if (firstParallax) {
            parallaxX = targetPx;
            parallaxY = targetPy;
            firstParallax = false;
        }
        parallaxX += (targetPx - parallaxX) * Math.min(1.0F, dtSec * 6.0F);
        parallaxY += (targetPy - parallaxY) * Math.min(1.0F, dtSec * 6.0F);

        float topX = seamTopX();
        float botX = seamBotX();

        float[] leftPoly = new float[]{0.0F, 0.0F, topX, 0.0F, botX, h, 0.0F, h};
        float[] rightPoly = new float[]{topX, 0.0F, w, 0.0F, w, h, botX, h};

        // 1) Draw Left & Right diagonal halves with independent hover zoom + brighten/darken lighting
        drawDiagonalSceneHalf(leftPoly, w, h, leftZoom, w * 0.25F, h * 0.50F, leftHover, rightHover, screenReveal);
        drawDiagonalSceneHalf(rightPoly, w, h, rightZoom, w * 0.75F, h * 0.50F, rightHover, leftHover, screenReveal);

        // 2) Delicate architectural diagonal split line (crisp hairline + soft subtle ambient edge)
        drawRefinedDiagonalLine(topX, botX, h, screenReveal, Math.max(leftHover, rightHover));

        // 3) Hover-only animated artistic wordmark reveal (completely hidden when NOT hovered!)
        float leftCenterX = (topX + botX) * 0.25F;
        float rightCenterX = w - (w * 2.0F - topX - botX) * 0.25F;
        float centerY = h * 0.50F;

        if (leftHover > 0.008F) {
            drawHoverRevealWordmark(hvhWordmark, leftCenterX, centerY, leftHover, screenReveal);
        }
        if (rightHover > 0.008F) {
            drawHoverRevealWordmark(bypassWordmark, rightCenterX, centerY, rightHover, screenReveal);
        }

        super.draw(partialTicks);
    }

    private void drawDiagonalSceneHalf(float[] polyXY, float w, float h, float zoom,
                                       float pivotX, float pivotY,
                                       float selfHover, float otherHover, float reveal) {
        beginPolygonStencil(polyXY);

        // Cover-fit Makoto Shinkai HD background with smooth zoom and subtle parallax
        float bgAspect = (float) shinkaiBgW / Math.max(1.0F, (float) shinkaiBgH);
        float winAspect = w / Math.max(1.0F, h);
        float drawW;
        float drawH;
        if (winAspect > bgAspect) {
            drawW = w * 1.06F;
            drawH = drawW / bgAspect;
        } else {
            drawH = h * 1.06F;
            drawW = drawH * bgAspect;
        }
        float baseX = (w - drawW) * 0.5F + parallaxX;
        float baseY = (h - drawH) * 0.5F + parallaxY;

        StateManager.pushMatrix();
        StateManager.translatef(pivotX, pivotY, 0.0F);
        StateManager.scalef(zoom, zoom, 1.0F);
        StateManager.translatef(-pivotX, -pivotY, 0.0F);
        if (shinkaiBackground != null) {
            RenderUtils.drawImage(baseX, baseY, drawW, drawH, shinkaiBackground,
                    ColorHelper.applyAlpha(-1, reveal), true);
        }
        StateManager.popMatrix();

        // Neutral: gentle cinematic tone (0.14 dark).
        // Hovered: slightly BRIGHTENED (dark drops to 0.02 + subtle warm-white lift 0.10).
        // Opposite (non-hovered): noticeably DARKENED (dark rises to 0.56) to highlight the hovered side!
        float darkAlpha = MathHelper.clamp((0.14F - 0.12F * selfHover + 0.42F * otherHover) * reveal, 0.0F, 0.62F);
        if (darkAlpha > 0.004F) {
            RenderUtils.drawRoundedRect(0.0F, 0.0F, w, h,
                    ColorHelper.applyAlpha(new Color(8, 11, 16).getRGB(), darkAlpha));
        }

        float brightenAlpha = 0.11F * selfHover * reveal;
        if (brightenAlpha > 0.004F) {
            RenderUtils.drawRoundedRect(0.0F, 0.0F, w, h,
                    ColorHelper.applyAlpha(new Color(246, 250, 255).getRGB(), brightenAlpha));
        }

        RenderUtils.endRoundedStencil();
    }

    private void drawRefinedDiagonalLine(float topX, float botX, float h, float alpha, float activeHover) {
        float dx = botX - topX;
        float dy = h;
        float len = (float) Math.hypot(dx, dy);
        float nx = dy / Math.max(1.0F, len);
        float ny = -dx / Math.max(1.0F, len);

        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();

        // Soft feathered shadow edge behind the diagonal split so contrast feels sculptural
        float shadowW = 26.0F + 10.0F * activeHover;
        drawDiagonalColorStrip(topX, 0.0F, botX, h, nx, ny, -shadowW, 0.0F,
                0.03F, 0.05F, 0.08F, 0.0F, 0.22F * alpha);
        drawDiagonalColorStrip(topX, 0.0F, botX, h, nx, ny, 0.0F, shadowW,
                0.03F, 0.05F, 0.08F, 0.22F * alpha, 0.0F);

        // Ultra-crisp 1.1px translucent white editorial hairline
        float lineHalf = 0.65F + 0.25F * activeHover;
        float lineAlpha = (0.38F + 0.36F * activeHover) * alpha;
        drawDiagonalColorStrip(topX, 0.0F, botX, h, nx, ny, -lineHalf, lineHalf,
                1.0F, 1.0F, 1.0F, lineAlpha, lineAlpha);

        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void drawDiagonalColorStrip(float x0, float y0, float x1, float y1,
                                        float nx, float ny, float offsetA, float offsetB,
                                        float r, float g, float b, float alphaA, float alphaB) {
        StateManager.begin(GL11.GL_TRIANGLE_STRIP);
        StateManager.color4f(r, g, b, alphaA);
        StateManager.vertex2f(x0 + nx * offsetA, y0 + ny * offsetA);
        StateManager.vertex2f(x1 + nx * offsetA, y1 + ny * offsetA);
        StateManager.color4f(r, g, b, alphaB);
        StateManager.vertex2f(x0 + nx * offsetB, y0 + ny * offsetB);
        StateManager.vertex2f(x1 + nx * offsetB, y1 + ny * offsetB);
        StateManager.end();
    }

    private void drawHoverRevealWordmark(ArtisticWordmark wordmark, float cx, float cy,
                                         float hoverProgress, float screenReveal) {
        if (wordmark == null || wordmark.texture == null) return;

        // Smooth cubic-out reveal curve for emergence animation
        float inv = 1.0F - MathHelper.clamp(hoverProgress, 0.0F, 1.0F);
        float ease = 1.0F - inv * inv * inv;
        float alpha = ease * screenReveal;
        if (alpha <= 0.01F) return;

        float scale = 0.88F + 0.14F * ease;
        float floatOffsetY = (1.0F - ease) * 28.0F;
        float centerY = cy + floatOffsetY;

        float drawW = wordmark.logicalWidth * scale;
        float drawH = wordmark.logicalHeight * scale;
        float drawX = cx - drawW * 0.5F;
        float drawY = centerY - drawH * 0.5F;

        // Soft atmospheric shadow halo for effortless legibility over bright Shinkai clouds
        float haloW = drawW + 170.0F;
        float haloH = drawH + 110.0F;
        RenderUtils.drawImage(
                cx - haloW * 0.5F,
                centerY - haloH * 0.5F,
                haloW,
                haloH,
                Resources.SHADOW,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.42F * alpha)
        );

        // Soft artistic white backlit glow
        RenderUtils.drawImage(
                cx - haloW * 0.36F,
                centerY - haloH * 0.30F,
                haloW * 0.72F,
                haloH * 0.60F,
                Resources.SHADOW,
                ColorHelper.applyAlpha(-1, 0.12F * alpha)
        );

        // Drop shadow + crisp 2x artistic wordmark
        RenderUtils.drawImage(
                drawX + 1.5F,
                drawY + 3.0F,
                drawW,
                drawH,
                wordmark.texture,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.45F * alpha),
                true
        );
        RenderUtils.drawImage(
                drawX,
                drawY,
                drawW,
                drawH,
                wordmark.texture,
                ColorHelper.applyAlpha(-1, alpha),
                true
        );

        // Ornamental thin hairline + center diamond flourishing outward as the label emerges
        float lineTotalW = drawW * 0.72F * ease;
        float lineY = drawY + drawH + 8.0F;
        if (lineTotalW > 8.0F) {
            float halfGap = 7.0F;
            float wingW = Math.max(0.0F, lineTotalW * 0.5F - halfGap);
            int ornamentColor = ColorHelper.applyAlpha(-1, 0.85F * alpha);
            if (wingW > 1.0F) {
                RenderUtils.drawSmoothRoundedRect(cx - halfGap - wingW, lineY, wingW, 1.3F, 0.65F, ornamentColor);
                RenderUtils.drawSmoothRoundedRect(cx + halfGap, lineY, wingW, 1.3F, 0.65F, ornamentColor);
            }
            // Small center rotated diamond
            float d = 3.2F * ease;
            StateManager.enableBlend();
            StateManager.defaultBlendFunc();
            StateManager.disableTexture();
            StateManager.color4f(1.0F, 1.0F, 1.0F, 0.92F * alpha);
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex2f(cx, lineY + 0.65F - d);
            StateManager.vertex2f(cx + d, lineY + 0.65F);
            StateManager.vertex2f(cx, lineY + 0.65F + d);
            StateManager.vertex2f(cx - d, lineY + 0.65F);
            StateManager.end();
            StateManager.enableTexture();
            StateManager.disableBlend();
            StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private void beginPolygonStencil(float[] xy) {
        StateManager.enable(GL11.GL_STENCIL_TEST);
        StateManager.stencilMask(0xFF);
        StateManager.clear(GL11.GL_STENCIL_BUFFER_BIT);
        StateManager.stencilFunc(GL11.GL_ALWAYS, 1, 0xFF);
        StateManager.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
        StateManager.colorMask(false, false, false, false);
        StateManager.depthMask(false);

        StateManager.disableTexture();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        for (int i = 0; i < xy.length; i += 2) {
            StateManager.vertex2f(xy[i], xy[i + 1]);
        }
        StateManager.end();
        StateManager.enableTexture();

        StateManager.colorMask(true, true, true, true);
        StateManager.depthMask(true);
        StateManager.stencilMask(0x00);
        StateManager.stencilFunc(GL11.GL_EQUAL, 1, 0xFF);
    }
}
