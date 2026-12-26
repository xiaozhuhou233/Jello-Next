package io.github.sst.remake.util.render;

import io.github.sst.remake.Client;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Box;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.newdawn.slick.opengl.font.TrueTypeFont;
import org.newdawn.slick.opengl.texture.Texture;
import org.newdawn.slick.opengl.texture.TextureImpl;
import org.newdawn.slick.util.math.Color;

import java.nio.ByteBuffer;

public class RenderUtils implements IMinecraft {

    private static int dynamicPixelTextureId = -1;
    private static int dynamicPixelTextureWidth = -1;
    private static int dynamicPixelTextureHeight = -1;

    private static float getScaleFactor() {
        return Client.INSTANCE.screenProcessor.scaleFactor;
    }

    public static void drawRoundedRect(float x, float y, float width, float height, int color) {
        if (x < width) {
            int adjustedWidth = (int) x;
            x = width;
            width = (float) adjustedWidth;
        }

        if (y < height) {
            int adjustedHeight = (int) y;
            y = height;
            height = (float) adjustedHeight;
        }

        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;

        buildTessellator(x, y, width, height, alpha, red, green, blue);
    }

    public static void drawRoundedRect2(float x, float y, float width, float height, int color) {
        drawRoundedRect(x, y, x + width, y + height, color);
    }

    public static void drawRoundedRect(float x, float y, float width, float height, float radius, int color) {
        drawSmoothRoundedRect(x, y, width, height, radius, color);
    }

    public static void beginRoundedStencil(float x, float y, float width, float height, float radius) {
        StateManager.enable(GL11.GL_STENCIL_TEST);
        StateManager.stencilMask(0xFF);
        StateManager.clear(GL11.GL_STENCIL_BUFFER_BIT);
        StateManager.stencilFunc(GL11.GL_ALWAYS, 1, 0xFF);
        StateManager.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
        StateManager.colorMask(false, false, false, false);
        StateManager.depthMask(false);
        drawSmoothRoundedRect(x, y, width, height, radius, 0xFFFFFFFF);
        StateManager.colorMask(true, true, true, true);
        StateManager.depthMask(true);
        StateManager.stencilMask(0x00);
        StateManager.stencilFunc(GL11.GL_EQUAL, 1, 0xFF);
    }

    public static void endRoundedStencil() {
        StateManager.stencilMask(0xFF);
        StateManager.disable(GL11.GL_STENCIL_TEST);
    }

    public static void drawSmoothRoundedRect(float x, float y, float width, float height, float radius, int color) {
        if (width <= 0.0F || height <= 0.0F) {
            return;
        }
        float r = Math.min(Math.max(0.0F, radius), Math.min(width, height) * 0.5F);
        if (r <= 0.25F) {
            drawRoundedRect(x, y, x + width, y + height, color);
            return;
        }

        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        if (alpha <= 0.001F) {
            return;
        }

        StateManager.enableBlend();
        StateManager.disableTexture();
        StateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        StateManager.color4f(red, green, blue, alpha);

        int segments = Math.max(12, Math.min(28, Math.round(r * 1.4F)));
        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        StateManager.vertex2f(x + width * 0.5F, y + height * 0.5F);

        float[][] corners = {
                {x + width - r, y + r, -90.0F, 0.0F},
                {x + width - r, y + height - r, 0.0F, 90.0F},
                {x + r, y + height - r, 90.0F, 180.0F},
                {x + r, y + r, 180.0F, 270.0F}
        };
        for (float[] corner : corners) {
            float cx = corner[0];
            float cy = corner[1];
            float startDeg = corner[2];
            float endDeg = corner[3];
            for (int i = 0; i <= segments; i++) {
                double rad = Math.toRadians(startDeg + (endDeg - startDeg) * ((float) i / (float) segments));
                StateManager.vertex2f(cx + (float) Math.cos(rad) * r, cy + (float) Math.sin(rad) * r);
            }
        }
        // Close fan cleanly back to first perimeter vertex
        double closeRad = Math.toRadians(-90.0);
        StateManager.vertex2f(x + width - r + (float) Math.cos(closeRad) * r, y + r + (float) Math.sin(closeRad) * r);
        StateManager.end();

        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    public static void drawSmoothRoundedOutline(float x, float y, float width, float height, float radius, float lineWidth, int color) {
        if (width <= 0.0F || height <= 0.0F) {
            return;
        }
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        if (alpha <= 0.001F) {
            return;
        }
        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        float r = Math.min(Math.max(0.0F, radius), Math.min(width, height) * 0.5F);
        int segments = Math.max(8, Math.min(20, Math.round(r * 1.4F)));

        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        StateManager.enable(GL11.GL_LINE_SMOOTH);
        // Core OpenGL 3.3 forbids glLineWidth > 1.0F (triggers GL_INVALID_VALUE every call)
        StateManager.lineWidth(1.0F);
        StateManager.color4f(red, green, blue, alpha);
        StateManager.begin(GL11.GL_LINE_LOOP);

        float right = x + width;
        float bottom = y + height;
        float[][] corners = {
                {right - r, y + r, -90.0F, 0.0F},
                {right - r, bottom - r, 0.0F, 90.0F},
                {x + r, bottom - r, 90.0F, 180.0F},
                {x + r, y + r, 180.0F, 270.0F}
        };
        for (float[] c : corners) {
            float cx = c[0];
            float cy = c[1];
            float startDeg = c[2];
            float endDeg = c[3];
            for (int i = 0; i <= segments; i++) {
                double rad = Math.toRadians(startDeg + (endDeg - startDeg) * ((double) i / segments));
                StateManager.vertex2f(cx + (float) Math.cos(rad) * r, cy + (float) Math.sin(rad) * r);
            }
        }

        StateManager.end();
        StateManager.disable(GL11.GL_LINE_SMOOTH);
        StateManager.lineWidth(1.0F);
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    public static void drawRoundedRect(float x, float y, float width, float height, float radius, float alpha) {

        int color = ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, alpha);

        drawImage(x - radius, y - radius, radius, radius, Resources.SHADOW_CORNER_1, color);
        drawImage(x + width, y - radius, radius, radius, Resources.SHADOW_CORNER_2, color);
        drawImage(x - radius, y + height, radius, radius, Resources.SHADOW_CORNER_3, color);
        drawImage(x + width, y + height, radius, radius, Resources.SHADOW_CORNER_4, color);
        drawImage(x - radius, y, radius, height, Resources.SHADOW_LEFT, color, false);
        drawImage(x + width, y, radius, height, Resources.SHADOW_RIGHT, color, false);
        drawImage(x, y - radius, width, radius, Resources.SHADOW_TOP, color, false);
        drawImage(x, y + height, width, radius, Resources.SHADOW_BOTTOM, color, false);
    }

    public static void drawImage(float x, float y, float width, float height, Texture tex, float alphaValue) {
        drawImage(x, y, width, height, tex, ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, alphaValue));
    }

    public static void drawImage(float x, float y, float width, float height, Texture texture) {
        drawImage(x, y, width, height, texture, -1);
    }

    public static void drawImage(float x, float y, float width, float height, Texture texture, int color) {
        drawImage(x, y, width, height, texture, color, 0.0F, 0.0F, (float) texture.getImageWidth(), (float) texture.getImageHeight(), true);
    }

    public static void drawImage(float x, float y, float width, float height, Texture texture, int color, boolean linearFiltering) {
        drawImage(x, y, width, height, texture, color, 0.0F, 0.0F, (float) texture.getImageWidth(), (float) texture.getImageHeight(), linearFiltering);
    }

    public static void drawImage(float x, float y, float width, float height, Texture texture, int color, float tlX, float tlY, float siW, float siH) {
        drawImage(x, y, width, height, texture, color, tlX, tlY, siW, siH, true);
    }

    public static void drawImage(float x, float y, float width, float height, Texture texture, int color, float tlX, float tlY, float siW, float siH, boolean linearFiltering) {
        if (texture != null) {
            StateManager.color4f(0.0F, 0.0F, 0.0F, 1.0F);
            StateManager.color4f(0.0F, 0.0F, 0.0F, 0.0F);

            x = (float) Math.round(x);
            width = (float) Math.round(width);
            y = (float) Math.round(y);
            height = (float) Math.round(height);

            float red = (float) (color >> 16 & 0xFF) / 255.0F;
            float green = (float) (color >> 8 & 0xFF) / 255.0F;
            float blue = (float) (color & 0xFF) / 255.0F;
            float alpha = (float) (color >> 24 & 0xFF) / 255.0F;

            StateManager.enableBlend();
            StateManager.disableTexture();

            StateManager.color4f(red, green, blue, alpha);
            StateManager.enable(GL11.GL_BLEND);
            StateManager.enable(GL11.GL_TEXTURE_2D);
            texture.bind();

            float uScale = width / (float) texture.getTextureWidth() / (width / (float) texture.getImageWidth());
            float vScale = height / (float) texture.getTextureHeight() / (height / (float) texture.getImageHeight());

            float u0 = siW / (float) texture.getImageWidth() * uScale;
            float v0 = siH / (float) texture.getImageHeight() * vScale;
            float u1 = tlX / (float) texture.getImageWidth() * uScale;
            float v1 = tlY / (float) texture.getImageHeight() * vScale;

            if (!linearFiltering) {
                StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            } else {
                StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            }

            StateManager.begin(GL11.GL_QUADS);
            StateManager.texCoord2f(u1, v1);
            StateManager.vertex2f(x, y);

            StateManager.texCoord2f(u1, v1 + v0);
            StateManager.vertex2f(x, y + height);

            StateManager.texCoord2f(u1 + u0, v1 + v0);
            StateManager.vertex2f(x + width, y + height);

            StateManager.texCoord2f(u1 + u0, v1);
            StateManager.vertex2f(x + width, y);
            StateManager.end();

            StateManager.disable(GL11.GL_TEXTURE_2D);
            StateManager.disable(GL11.GL_BLEND);

            StateManager.enableTexture();
            StateManager.disableBlend();
        }
    }

    public static void drawTexture(float x, float y, float width, float height, Texture texture, int color) {
        if (texture == null) return;

        drawImage(x, y, width, height, texture, color, 0.0F, 0.0F, (float) texture.getImageWidth(), (float) texture.getImageHeight(), true);
        drawImage(x, y, width, height, texture, color, 0.0F, 0.0F, (float) texture.getImageWidth(), (float) texture.getImageHeight(), false);
    }

    public static void drawImageFlowing(float x, float y, float width, float height, Texture texture,
                                        int topLeftColor, int topRightColor, int bottomRightColor, int bottomLeftColor) {
        if (texture == null) return;

        x = (float) Math.round(x);
        y = (float) Math.round(y);
        width = (float) Math.round(width);
        height = (float) Math.round(height);

        StateManager.enableBlend();
        StateManager.disableTexture();
        StateManager.enable(GL11.GL_BLEND);
        StateManager.enable(GL11.GL_TEXTURE_2D);
        texture.bind();

        float uScale = width / (float) texture.getTextureWidth() / (width / (float) texture.getImageWidth());
        float vScale = height / (float) texture.getTextureHeight() / (height / (float) texture.getImageHeight());
        float u0 = (float) texture.getImageWidth() / (float) texture.getImageWidth() * uScale;
        float v0 = (float) texture.getImageHeight() / (float) texture.getImageHeight() * vScale;

        StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);

        StateManager.begin(GL11.GL_QUADS);
        setVertexColor(topLeftColor);
        StateManager.texCoord2f(0.0F, 0.0F);
        StateManager.vertex2f(x, y);

        setVertexColor(bottomLeftColor);
        StateManager.texCoord2f(0.0F, v0);
        StateManager.vertex2f(x, y + height);

        setVertexColor(bottomRightColor);
        StateManager.texCoord2f(u0, v0);
        StateManager.vertex2f(x + width, y + height);

        setVertexColor(topRightColor);
        StateManager.texCoord2f(u0, 0.0F);
        StateManager.vertex2f(x + width, y);
        StateManager.end();

        StateManager.disable(GL11.GL_TEXTURE_2D);
        StateManager.disable(GL11.GL_BLEND);
        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    private static void setVertexColor(int color) {
        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        StateManager.color4f(red, green, blue, alpha);
    }

    public static void drawRoundedButton(float x, float y, float width, float height, float radius, int color) {
        drawSmoothRoundedRect(x, y, width, height, radius, color);
    }

    public static void drawCircle(float x, float y, float size, int color) {
        StateManager.color4f(0.0F, 0.0F, 0.0F, 0.0F);
        StateManager.color4f(0.0F, 0.0F, 0.0F, 0.0F);

        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;

        StateManager.disableTexture();
        StateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        StateManager.color4f(red, green, blue, alpha);

        StateManager.enable(GL11.GL_POINT_SMOOTH);
        StateManager.enable(GL11.GL_BLEND);

        StateManager.pointSize(size * getScaleFactor());
        StateManager.begin(GL11.GL_POINTS);
        StateManager.vertex2f(x, y);
        StateManager.end();
        StateManager.disable(GL11.GL_POINT_SMOOTH);
        StateManager.disable(GL11.GL_BLEND);

        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    public static void drawString(TrueTypeFont font, float x, float y, String text, int color, FontAlignment widthAlignment, FontAlignment heightAlignment) {
        drawString(font, x, y, text, color, widthAlignment, heightAlignment, false);
    }

    public static void drawString(TrueTypeFont font, float x, float y, String text, int color) {
        drawString(font, x, y, text, color, FontAlignment.LEFT, FontAlignment.TOP, false);
    }

    public static void drawString(TrueTypeFont font, float x, float y, String text, int color, FontAlignment widthAlignment, FontAlignment heightAlignment, boolean shadow) {
        StateManager.color4f(0.0F, 0.0F, 0.0F, 1.0F);
        StateManager.color4f(0.0F, 0.0F, 0.0F, 0.0F);

        StateManager.pushMatrix();

        // Snap anchor coordinates to whole screen pixels to eliminate half-pixel (.5) bilinear blur
        float snappedX = Math.round(x);
        float snappedY = Math.round(y);

        // Automatically use 2x supersampled font atlases whenever HUD Scale > 1.0 or HiDPI display is active
        // so enlarged HUD text stays razor-sharp instead of stretching 1x bitmap glyphs.
        float effectiveScale = getScaleFactor() * io.github.sst.remake.processor.impl.HudProcessor.currentHudScale();
        TrueTypeFont renderFont = font;
        boolean usingHiDpi = false;
        if (font.shouldPreferHiDpi() || effectiveScale > 1.05F) {
            TrueTypeFont hiDpi = font.getHiDpiPartner() != null ? font.getHiDpiPartner() : FontUtils.hiDpiCounterpart(font);
            if (hiDpi != null) {
                renderFont = hiDpi;
                usingHiDpi = true;
                StateManager.translatef(snappedX, snappedY, 0.0F);
                StateManager.scalef(0.5F, 0.5F, 1.0F);
                StateManager.translatef(-snappedX, -snappedY, 0.0F);
            }
        }

        float adjustedX = 0.0F;
        float adjustedY = 0.0F;

        switch (widthAlignment) {
            case CENTER:
                adjustedX = -renderFont.getWidth(text) * 0.5F;
                break;

            case RIGHT:
                adjustedX = -renderFont.getWidth(text);
                break;

            default:
                break;
        }

        switch (heightAlignment) {
            case CENTER:
                adjustedY = -renderFont.getHeight(text) * 0.5F;
                break;

            case BOTTOM:
                adjustedY = -renderFont.getHeight(text);
                break;

            default:
                break;
        }

        // Snap alignment offsets to exact screen pixels (multiples of 2.0 in 2x HiDPI space, 1.0 in 1x space)
        if (usingHiDpi) {
            adjustedX = Math.round(adjustedX * 0.5F) * 2.0F;
            adjustedY = Math.round(adjustedY * 0.5F) * 2.0F;
        } else {
            adjustedX = Math.round(adjustedX);
            adjustedY = Math.round(adjustedY);
        }

        StateManager.enableBlend();
        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);

        float drawX = snappedX + adjustedX;
        float drawY = snappedY + adjustedY;

        if (renderFont.fontTexture != null) {
            renderFont.fontTexture.bind();
            int filter = (usingHiDpi || Math.abs(effectiveScale - 1.0F) > 0.02F) ? GL11.GL_LINEAR : GL11.GL_NEAREST;
            StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
            StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        }

        if (shadow) {
            float shadowOff = usingHiDpi ? 4.0F : 2.0F;
            renderFont.drawString(drawX, drawY + shadowOff, text, new Color(0.0F, 0.0F, 0.0F, 0.35F));
        }

        if (text != null) {
            float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
            float red = (float) (color >> 16 & 0xFF) / 255.0F;
            float green = (float) (color >> 8 & 0xFF) / 255.0F;
            float blue = (float) (color & 0xFF) / 255.0F;

            renderFont.drawString(drawX, drawY, text, new Color(red, green, blue, alpha));
            TextureImpl.unbind();
        }

        StateManager.disableBlend();
        StateManager.popMatrix();
    }

    public static void drawFilledArc(float x, float y, float radius, int color) {
        drawFilledArc(x, y, 0.0F, 360.0F, radius - 1.0F, color);
    }

    public static void drawFilledArc(float x, float y, float startAngle, float endAngle, float radius, int color) {
        drawFilledArc(x, y, startAngle, endAngle, radius, radius, color);
    }

    public static void drawFilledArc(float x, float y, float startAngle, float endAngle, float hRadius, float vRadius, int color) {
        StateManager.color4f(0.0F, 0.0F, 0.0F, 1.0F);
        StateManager.color4f(0.0F, 0.0F, 0.0F, 0.0F);

        if (startAngle > endAngle) {
            float tempAngle = endAngle;
            endAngle = startAngle;
            startAngle = tempAngle;
        }

        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;

        StateManager.enableBlend();
        StateManager.disableTexture();
        StateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        StateManager.color4f(red, green, blue, alpha);

        if (alpha > 0.5F) {
            StateManager.enable(GL11.GL_LINE_SMOOTH);
            StateManager.lineWidth(2.0F);
            StateManager.begin(GL11.GL_LINE_STRIP);

            for (float angle = endAngle; angle >= startAngle; angle -= 4.0F) {
                float radiusX = (float) Math.cos((double) angle * Math.PI / 180.0) * hRadius * 1.001F;
                float radiusY = (float) Math.sin((double) angle * Math.PI / 180.0) * vRadius * 1.001F;
                StateManager.vertex2f(x + radiusX, y + radiusY);
            }

            StateManager.end();
            StateManager.disable(GL11.GL_LINE_SMOOTH);
        }

        StateManager.begin(GL11.GL_TRIANGLE_FAN);

        for (float angle = endAngle; angle >= startAngle; angle -= 4.0F) {
            float radiusX = (float) Math.cos((double) angle * Math.PI / 180.0) * hRadius;
            float radiusY = (float) Math.sin((double) angle * Math.PI / 180.0) * vRadius;
            StateManager.vertex2f(x + radiusX, y + radiusY);
        }

        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    public static void drawGradient(int x, int y, int width, int height, int color1, int color2) {
        float red1 = (float) (color1 >> 16 & 0xFF) / 255.0F;
        float green1 = (float) (color1 >> 8 & 0xFF) / 255.0F;
        float blue1 = (float) (color1 & 0xFF) / 255.0F;
        float alpha1 = (float) (color1 >> 24 & 0xFF) / 255.0F;

        float red2 = (float) (color2 >> 16 & 0xFF) / 255.0F;
        float green2 = (float) (color2 >> 8 & 0xFF) / 255.0F;
        float blue2 = (float) (color2 & 0xFF) / 255.0F;
        float alpha2 = (float) (color2 >> 24 & 0xFF) / 255.0F;

        StateManager.disableTexture();
        StateManager.enableBlend();

        StateManager.blendFuncSeparate(StateManager.SrcFactor.SRC_ALPHA, StateManager.DstFactor.ONE_MINUS_SRC_ALPHA, StateManager.SrcFactor.ONE, StateManager.DstFactor.ZERO);

        StateManager.disableTexture();
        StateManager.begin(GL11.GL_QUADS);
        StateManager.color4f(red1, green1, blue1, alpha1);
        StateManager.vertex3d(width, y, 0.0);
        StateManager.color4f(red1, green1, blue1, alpha1);
        StateManager.vertex3d(x, y, 0.0);
        StateManager.color4f(red2, green2, blue2, alpha2);
        StateManager.vertex3d(x, height, 0.0);
        StateManager.color4f(red2, green2, blue2, alpha2);
        StateManager.vertex3d(width, height, 0.0);
        StateManager.end();

        StateManager.disableBlend();

        StateManager.enableTexture();
    }

    public static void drawRoundedRect2(float x, float y, float width, float height, int radius, int color) {
        drawRoundedRect(x, height - (float) radius, width - (float) radius, height, color);
        drawRoundedRect(x, y, width - (float) radius, y + (float) radius, color);
        drawRoundedRect(x, y + (float) radius, x + (float) radius, height - (float) radius, color);
        drawRoundedRect(width - (float) radius, y, width, height, color);
    }

    public static void drawRoundedRect3(float x, float y, float width, float height, int color) {
        drawRoundedRect2(x, y, width, height, 1, color);
    }

    public static void drawTriangle(float left, float top, float right, float bottom, float tipX, float tipY, int color) {
        StateManager.color4f(0.0F, 0.0F, 0.0F, 1.0F);
        StateManager.color4f(0.0F, 0.0F, 0.0F, 0.0F);

        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;

        StateManager.enableBlend();
        StateManager.disableTexture();
        StateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        StateManager.color4f(red, green, blue, alpha);
        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        StateManager.vertex2f(left, top);
        StateManager.vertex2f(tipX, tipY);
        StateManager.vertex2f(right, bottom);
        StateManager.vertex2f(left, top);
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    public static void drawTexturedQuad(float x, float y, float width, float height, int color, float u, float v, float textureWidth, float textureHeight) {
        StateManager.color4f(0.0F, 0.0F, 0.0F, 1.0F);
        StateManager.color4f(0.0F, 0.0F, 0.0F, 0.0F);

        x = (float) Math.round(x);
        y = (float) Math.round(y);
        width = (float) Math.round(width);
        height = (float) Math.round(height);

        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;

        StateManager.enableBlend();
        StateManager.disableTexture();
        StateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        StateManager.color4f(red, green, blue, alpha);

        StateManager.enable(GL11.GL_BLEND);
        StateManager.enable(GL11.GL_TEXTURE_2D);

        resetGlUnpackState();

        float texU = u / textureWidth;
        float texV = v / textureHeight;

        StateManager.begin(GL11.GL_QUADS);
        StateManager.texCoord2f(texU, texV);
        StateManager.vertex2f(x, y);

        StateManager.texCoord2f(texU, texV + 1.0f);
        StateManager.vertex2f(x, y + height);

        StateManager.texCoord2f(texU + 1.0f, texV + 1.0f);
        StateManager.vertex2f(x + width, y + height);

        StateManager.texCoord2f(texU + 1.0f, texV);
        StateManager.vertex2f(x + width, y);
        StateManager.end();

        StateManager.disable(GL11.GL_TEXTURE_2D);
        StateManager.disable(GL11.GL_BLEND);

        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    public static void drawFloatingPanel(int x, int y, int width, int height, int color) {
        drawFloatingPanelClipped(x, y, width, height, color, x, y);
    }

    public static void drawFloatingPanelClipped(int x, int y, int width, int height, int color, int scissorX, int scissorY) {
        int tileSize = 36;
        int padding = 10;
        int innerOffset = tileSize - padding;

        renderTile(tileSize, padding, innerOffset, x, y, width, height, color);

        ScissorUtils.startScissorNoGL(
                scissorX - tileSize,
                scissorY + padding,
                scissorX - innerOffset + tileSize,
                scissorY - padding + height
        );

        for (int offsetY = 0; offsetY < height; offsetY += tileSize) {
            drawImage(
                    (float) (x - innerOffset),
                    (float) (y + padding + offsetY),
                    (float) tileSize,
                    (float) tileSize,
                    Resources.FLOATING_BORDER,
                    color
            );
        }

        ScissorUtils.restoreScissor();

        ScissorUtils.startScissorNoGL(
                scissorX,
                scissorY - innerOffset,
                scissorX + width - padding,
                scissorY + padding
        );

        for (int offsetX = 0; offsetX < width; offsetX += tileSize) {
            rotate90Tile(x, y, tileSize);
            drawImage(
                    (float) (x - innerOffset),
                    (float) (y - padding - offsetX),
                    (float) tileSize,
                    (float) tileSize,
                    Resources.FLOATING_BORDER,
                    color
            );
            StateManager.popMatrix();
        }

        ScissorUtils.restoreScissor();

        ScissorUtils.startScissorNoGL(
                scissorX + width - padding,
                scissorY - innerOffset,
                x + width + innerOffset,
                scissorY + height - padding
        );

        for (int offsetY = 0; offsetY < height; offsetY += tileSize) {
            rotate180Tile(x, y, tileSize);
            drawImage(
                    (float) (x - width + padding),
                    (float) (y - padding - offsetY),
                    (float) tileSize,
                    (float) tileSize,
                    Resources.FLOATING_BORDER,
                    color
            );
            StateManager.popMatrix();
        }

        ScissorUtils.restoreScissor();

        ScissorUtils.startScissorNoGL(
                scissorX - padding,
                scissorY - innerOffset + height - tileSize,
                scissorX + width - padding,
                scissorY + height + padding * 2
        );

        for (int offsetX = 0; offsetX < width; offsetX += tileSize) {
            rotate270Tile(x, y, tileSize);
            drawImage(
                    (float) (x - height + padding),
                    (float) (y + padding + offsetX),
                    (float) tileSize,
                    (float) tileSize,
                    Resources.FLOATING_BORDER,
                    color
            );
            StateManager.popMatrix();
        }

        ScissorUtils.restoreScissor();
    }

    public static void drawFloatingPanelScaled(int x, int y, int width, int height, int color) {
        int tileSize = 36;
        int padding = 10;
        int innerOffset = tileSize - padding;

        renderTile(tileSize, padding, innerOffset, x, y, width, height, color);

        ScissorUtils.startScissor(
                x - tileSize,
                y + padding,
                x - innerOffset + tileSize,
                y - padding + height,
                true
        );

        for (int offsetY = 0; offsetY < height; offsetY += tileSize) {
            drawImage(
                    (float) (x - innerOffset),
                    (float) (y + padding + offsetY) - 0.4F,
                    (float) tileSize,
                    (float) tileSize + 0.4F,
                    Resources.FLOATING_BORDER,
                    color
            );
        }

        ScissorUtils.restoreScissor();

        ScissorUtils.startScissor(
                x,
                y - innerOffset,
                x + width - padding,
                y + padding,
                true
        );

        for (int offsetX = 0; offsetX < width; offsetX += tileSize) {
            rotate90Tile(x, y, tileSize);
            drawImage(
                    (float) (x - innerOffset),
                    (float) (y - padding - offsetX) - 0.4F,
                    (float) tileSize,
                    (float) tileSize + 0.4F,
                    Resources.FLOATING_BORDER,
                    color
            );
            StateManager.popMatrix();
        }

        ScissorUtils.restoreScissor();

        ScissorUtils.startScissor(
                x + width - padding,
                y - innerOffset,
                x + width + innerOffset,
                y + height - padding,
                true
        );

        for (int offsetY = 0; offsetY < height; offsetY += tileSize) {
            rotate180Tile(x, y, tileSize);
            drawImage(
                    (float) (x - width + padding),
                    (float) (y - padding - offsetY) - 0.4F,
                    (float) tileSize,
                    (float) tileSize + 0.4F,
                    Resources.FLOATING_BORDER,
                    color
            );
            StateManager.popMatrix();
        }

        ScissorUtils.restoreScissor();

        ScissorUtils.startScissor(
                x - padding,
                y - innerOffset + height - tileSize,
                x + width - padding,
                y + height + padding * 2,
                true
        );

        for (int offsetX = 0; offsetX < width; offsetX += tileSize) {
            rotate270Tile(x, y, tileSize);
            drawImage(
                    (float) (x - height + padding),
                    (float) (y + padding + offsetX) - 0.4F,
                    (float) tileSize,
                    (float) tileSize + 0.4F,
                    Resources.FLOATING_BORDER,
                    color
            );
            StateManager.popMatrix();
        }

        ScissorUtils.restoreScissor();
    }

    private static void renderTile(int tileSize, int padding, int innerOffset, float x, float y, float width, float height, int color) {
        drawRoundedRect(
                x + padding,
                y + padding,
                x + width - padding,
                y + height - padding,
                color
        );

        drawImage(
                x - innerOffset,
                y - innerOffset,
                (float) tileSize,
                (float) tileSize,
                Resources.FLOATING_CORNER,
                color
        );

        StateManager.pushMatrix();
        StateManager.translatef(x + width - tileSize / 2.0f, y + tileSize / 2.0f, 0.0F);
        StateManager.rotatef(90.0F, 0.0F, 0.0F, 1.0F);
        StateManager.translatef(-x - width - tileSize / 2.0f, -y - tileSize / 2.0f, 0.0F);
        drawImage(
                x + width - innerOffset,
                y - innerOffset,
                (float) tileSize,
                (float) tileSize,
                Resources.FLOATING_CORNER,
                color
        );
        StateManager.popMatrix();

        StateManager.pushMatrix();
        StateManager.translatef(x + width - tileSize / 2.0f, y + height + tileSize / 2.0f, 0.0F);
        StateManager.rotatef(180.0F, 0.0F, 0.0F, 1.0F);
        StateManager.translatef(-x - width - tileSize / 2.0f, -y - height - tileSize / 2.0f, 0.0F);
        drawImage(
                x + width - innerOffset,
                y + padding + height,
                (float) tileSize,
                (float) tileSize,
                Resources.FLOATING_CORNER,
                color
        );
        StateManager.popMatrix();

        StateManager.pushMatrix();
        StateManager.translatef(x - tileSize / 2.0f, y + height + tileSize / 2.0f, 0.0F);
        StateManager.rotatef(270.0F, 0.0F, 0.0F, 1.0F);
        StateManager.translatef(-x - tileSize / 2.0f, -y - height - tileSize / 2.0f, 0.0F);
        drawImage(
                x + padding,
                y + padding + height,
                (float) tileSize,
                (float) tileSize,
                Resources.FLOATING_CORNER,
                color
        );
        StateManager.popMatrix();
    }

    private static void rotate90Tile(int x, int y, int tileSize) {
        StateManager.pushMatrix();
        StateManager.translatef(x + tileSize / 2.0f, y + tileSize / 2.0f, 0.0F);
        StateManager.rotatef(90.0F, 0.0F, 0.0F, 1.0F);
        StateManager.translatef(-x - tileSize / 2.0f, -y - tileSize / 2.0f, 0.0F);
    }

    private static void rotate270Tile(int x, int y, int tileSize) {
        StateManager.pushMatrix();
        StateManager.translatef(x + tileSize / 2.0f, y + tileSize / 2.0f, 0.0F);
        StateManager.rotatef(270.0F, 0.0F, 0.0F, 1.0F);
        StateManager.translatef(-x - tileSize / 2.0f, -y - tileSize / 2.0f, 0.0F);
    }

    private static void rotate180Tile(int x, int y, int tileSize) {
        StateManager.pushMatrix();
        StateManager.translatef(x + tileSize / 2.0f, y + tileSize / 2.0f, 0.0F);
        StateManager.rotatef(180.0F, 0.0F, 0.0F, 1.0F);
        StateManager.translatef(-x - tileSize / 2.0f, -y - tileSize / 2.0f, 0.0F);
    }

    public static void drawPanelShadow(float x, float y, float width, float height, float shadowSize, float alpha) {
        int shadowColor = ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, alpha);

        drawImage(x, y, shadowSize, height, Resources.SHADOW_RIGHT, shadowColor, false);
        drawImage(x + width - shadowSize, y, shadowSize, height, Resources.SHADOW_LEFT, shadowColor, false);
        drawImage(x, y, width, shadowSize, Resources.SHADOW_BOTTOM, shadowColor, false);
        drawImage(x, y + height - shadowSize, width, shadowSize, Resources.SHADOW_TOP, shadowColor, false);
    }

    public static void renderItemStack(ItemStack stack, int x, int y, int width, int height) {
        if (stack != null) StateManager.drawItem(stack, x, y, width, height);
    }

    public static void drawColoredQuad(int x1, int y1, int x2, int y2, int topLeftColor, int topRightColor, int bottomRightColor, int bottomLeftColor) {
        float a1 = (float) (topLeftColor >> 24 & 0xFF) / 255.0F;
        float r1 = (float) (topLeftColor >> 16 & 0xFF) / 255.0F;
        float g1 = (float) (topLeftColor >> 8 & 0xFF) / 255.0F;
        float b1 = (float) (topLeftColor & 0xFF) / 255.0F;

        float a2 = (float) (topRightColor >> 24 & 0xFF) / 255.0F;
        float r2 = (float) (topRightColor >> 16 & 0xFF) / 255.0F;
        float g2 = (float) (topRightColor >> 8 & 0xFF) / 255.0F;
        float b2 = (float) (topRightColor & 0xFF) / 255.0F;

        float a3 = (float) (bottomRightColor >> 24 & 0xFF) / 255.0F;
        float r3 = (float) (bottomRightColor >> 16 & 0xFF) / 255.0F;
        float g3 = (float) (bottomRightColor >> 8 & 0xFF) / 255.0F;
        float b3 = (float) (bottomRightColor & 0xFF) / 255.0F;

        float a4 = (float) (bottomLeftColor >> 24 & 0xFF) / 255.0F;
        float r4 = (float) (bottomLeftColor >> 16 & 0xFF) / 255.0F;
        float g4 = (float) (bottomLeftColor >> 8 & 0xFF) / 255.0F;
        float b4 = (float) (bottomLeftColor & 0xFF) / 255.0F;

        StateManager.disableTexture();
        StateManager.enableBlend();

        StateManager.blendFuncSeparate(
                StateManager.SrcFactor.SRC_ALPHA,
                StateManager.DstFactor.ONE_MINUS_SRC_ALPHA,
                StateManager.SrcFactor.ONE,
                StateManager.DstFactor.ZERO
        );

        StateManager.disableTexture();
        StateManager.begin(GL11.GL_QUADS);

        StateManager.color4f(r2, g2, b2, a2);
        StateManager.vertex3d(x2, y1, 0.0);
        StateManager.color4f(r1, g1, b1, a1);
        StateManager.vertex3d(x1, y1, 0.0);
        StateManager.color4f(r4, g4, b4, a4);
        StateManager.vertex3d(x1, y2, 0.0);
        StateManager.color4f(r3, g3, b3, a3);
        StateManager.vertex3d(x2, y2, 0.0);

        StateManager.end();

        StateManager.disableBlend();

        StateManager.enableTexture();
    }

    public static void drawVerticalDivider(float x, float yStart, float xEnd, float yEnd, int color) {
        drawVerticalDivider(x, yStart, xEnd, yEnd, 1, color);
    }

    public static void drawVerticalDivider(float x, float yStart, float xEnd, float yEnd, int thickness, int color) {
        drawRoundedRect(x, yEnd - (float) thickness, xEnd - (float) thickness, yEnd, color);
        drawRoundedRect(x, yStart, xEnd - (float) thickness, yStart + (float) thickness, color);
        drawRoundedRect(x, yStart + (float) thickness, x + (float) thickness, yEnd - (float) thickness, color);
        drawRoundedRect(xEnd - (float) thickness, yStart, xEnd, yEnd, color);
    }

    public static void drawTexturedQuad(float x, float y, float width, float height, ByteBuffer pixelBuffer, int color, float textureOffsetX, float textureOffsetY, float textureWidth, float textureHeight, boolean flipX, boolean flipY) {
        x = (float) Math.round(x);
        y = (float) Math.round(y);
        width = (float) Math.round(width);
        height = (float) Math.round(height);

        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;

        StateManager.enableBlend();
        StateManager.disableTexture();
        StateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        StateManager.color4f(red, green, blue, alpha);

        StateManager.enable(GL11.GL_BLEND);
        StateManager.enable(GL11.GL_TEXTURE_2D);

        int previousTexture = StateManager.getInteger(GL11.GL_TEXTURE_BINDING_2D);
        if (dynamicPixelTextureId == -1) {
            dynamicPixelTextureId = StateManager.genTextures();
            dynamicPixelTextureWidth = -1;
            dynamicPixelTextureHeight = -1;
        }

        StateManager.bindTexture(GL11.GL_TEXTURE_2D, dynamicPixelTextureId);

        resetGlUnpackState();

        StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);

        if (dynamicPixelTextureWidth != (int) textureWidth || dynamicPixelTextureHeight != (int) textureHeight) {
            StateManager.texImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB, (int) textureWidth, (int) textureHeight, 0, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, pixelBuffer);
            dynamicPixelTextureWidth = (int) textureWidth;
            dynamicPixelTextureHeight = (int) textureHeight;
        } else {
            StateManager.texSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, (int) textureWidth, (int) textureHeight, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, pixelBuffer);
        }

        float u = textureOffsetX / textureWidth;
        float v = textureOffsetY / textureHeight;

        float uMax = 1.0f;
        float vMax = 1.0f;

        StateManager.begin(GL11.GL_QUADS);
        StateManager.texCoord2f(u + (flipX ? uMax : 0.0F), v + (flipY ? vMax : 0.0F));
        StateManager.vertex2f(x, y);

        StateManager.texCoord2f(u + (flipX ? uMax : 0.0F), v + (flipY ? 0.0F : vMax));
        StateManager.vertex2f(x, y + height);

        StateManager.texCoord2f(u + (flipX ? 0.0F : uMax), v + (flipY ? 0.0F : vMax));
        StateManager.vertex2f(x + width, y + height);

        StateManager.texCoord2f(u + (flipX ? 0.0F : uMax), v + (flipY ? vMax : 0.0F));
        StateManager.vertex2f(x + width, y);
        StateManager.end();

        StateManager.bindTexture(GL11.GL_TEXTURE_2D, previousTexture);
        StateManager.disable(GL11.GL_TEXTURE_2D);
        StateManager.disable(GL11.GL_BLEND);

        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    public static void drawRotatedTriangle() {
        StateManager.translatef(0.0F, 0.0F, 0.3F);

        StateManager.rotated(-37.0, 1.0, 0.0, 0.0);

        StateManager.begin(GL11.GL_TRIANGLES);
        StateManager.vertex2f(0.0F, 0.4985F);
        StateManager.vertex2f(-0.3F, 0.0F);
        StateManager.vertex2f(0.3F, 0.0F);
        StateManager.end();
    }

    public static void drawColoredRect(float x1, float y1, float x2, float y2, int color) {
        if (x1 < x2) {
            int temp = (int) x1;
            x1 = x2;
            x2 = temp;
        }

        if (y1 < y2) {
            int temp = (int) y1;
            y1 = y2;
            y2 = temp;
        }

        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;

        buildTessellator(x1, y1, x2, y2, alpha, red, green, blue);
    }

    private static void buildTessellator(float x1, float y1, float x2, float y2, float alpha, float red, float green, float blue) {

        StateManager.enableBlend();
        StateManager.disableTexture();
        StateManager.blendFuncSeparate(
                StateManager.SrcFactor.SRC_ALPHA,
                StateManager.DstFactor.ONE_MINUS_SRC_ALPHA,
                StateManager.SrcFactor.ONE,
                StateManager.DstFactor.ZERO
        );

        StateManager.color4f(red, green, blue, alpha);

        StateManager.disableTexture();
        StateManager.begin(GL11.GL_QUADS);
        StateManager.vertex3d(x1, y2, 0.0);
        StateManager.vertex3d(x2, y2, 0.0);
        StateManager.vertex3d(x2, y1, 0.0);
        StateManager.vertex3d(x1, y1, 0.0);

        StateManager.end();

        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    public static void drawColoredRotatedTriangle(int color) {
        StateManager.color4fv(ColorHelper.unpackColorToRGBA(color));
        drawRotatedTriangle();
    }

    public static void drawCircleOutline(float radius) {
        StateManager.begin(GL11.GL_LINE_LOOP);
        for (int angle = 0; angle < 360; angle++) {
            double rad = angle * Math.PI / 180.0;
            StateManager.vertex2d(Math.cos(rad) * radius, Math.sin(rad) * radius);
        }
        StateManager.end();
    }

    public static void drawFilledCircle(float radius) {
        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        for (int angle = 0; angle < 360; angle++) {
            double rad = angle * Math.PI / 180.0;
            StateManager.vertex2d(Math.cos(rad) * radius, Math.sin(rad) * radius);
        }
        StateManager.end();
    }

    public static void drawRotatingTriangles(int color) {
        for (int angle = 0; angle <= 270; angle += 90) {
            StateManager.pushMatrix();
            StateManager.rotatef(angle, 0.0F, 1.0F, 0.0F);
            StateManager.rotatef(180.0F, 1.0F, 0.0F, 0.0F);
            drawColoredRotatedTriangle(ColorHelper.blendColors(ClientColors.BLACK, color, 0.04F * angle / 90.0F));
            StateManager.popMatrix();
        }

        for (int angle = 0; angle <= 270; angle += 90) {
            StateManager.pushMatrix();
            StateManager.rotatef(angle, 0.0F, 1.0F, 0.0F);
            drawColoredRotatedTriangle(ColorHelper.blendColors(ClientColors.BLACK, color, 0.04F * angle / 90.0F));
            StateManager.popMatrix();
        }
    }

    public static void drawWaypointIndicator(float x, float y, float z, String label, int color, float scale) {
        boolean lightingWasEnabled = StateManager.isEnabled(GL11.GL_LIGHTING);

        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        StateManager.enable(GL11.GL_BLEND);
        StateManager.enable(GL11.GL_LINE_SMOOTH);
        StateManager.disable(GL11.GL_TEXTURE_2D);
        StateManager.disable(GL11.GL_DEPTH_TEST);
        StateManager.disable(GL11.GL_LIGHTING);
        StateManager.depthMask(false);

        StateManager.pushMatrix();

        StateManager.color4f(0.0F, 0.0F, 0.0F, 0.114F);
        StateManager.translated(x + 0.5, y, z + 0.5);
        StateManager.rotatef(90.0F, -1.0F, 0.0F, 0.0F);
        drawFilledCircle(0.5F);
        StateManager.popMatrix();

        StateManager.pushMatrix();
        StateManager.color4fv(ColorHelper.unpackColorToRGBA(color));
        StateManager.translated(x + 0.5, y + 0.7F, z + 0.5);
        StateManager.rotatef((float) (client.player.age % 90 * 4), 0.0F, -1.0F, 0.0F);
        StateManager.lineWidth(1.4F + 1.4F / scale);
        drawCircleOutline(0.6F);
        StateManager.popMatrix();

        StateManager.pushMatrix();
        StateManager.translated(x + 0.5, y + 0.7F, z + 0.5);
        StateManager.rotatef((float) (client.player.age % 90 * 4), 0.0F, 1.0F, 0.0F);
        drawRotatingTriangles(color);
        StateManager.popMatrix();

        StateManager.pushMatrix();

        StateManager.translated(x + 0.5, y + 1.9, z + 0.5);
        StateManager.rotatef(client.gameRenderer.getCamera().getYaw(), 0.0F, -1.0F, 0.0F);
        StateManager.rotatef(client.gameRenderer.getCamera().getPitch(), 1.0F, 0.0F, 0.0F);

        TrueTypeFont font = FontUtils.HELVETICA_LIGHT_25;

        StateManager.pushMatrix();
        StateManager.scalef(-0.009F * scale, -0.009F * scale, -0.009F * scale);
        StateManager.translated(0.0, -20.0 * Math.sqrt(Math.sqrt(scale)), 0.0);

        int bgColor = ColorHelper.applyAlpha(
                ColorHelper.blendColors(ClientColors.LIGHT_GRAY, ClientColors.BLACK, 75.0F),
                0.5F
        );

        drawColoredRect(
                (float) (-font.getWidth(label) / 2 - 14),
                -5.0F,
                (float) font.getWidth(label) / 2.0F + 14.0F,
                (float) (font.getHeight() + 7),
                bgColor
        );

        drawRoundedRect(
                (float) (-font.getWidth(label) / 2 - 14),
                -5.0F,
                (float) (font.getWidth(label) + 28),
                (float) (font.getHeight() + 12),
                20.0F,
                0.5F
        );

        StateManager.translated((double) -font.getWidth(label) / 2, 0.0, 0.0);
        drawString(font, 0.0F, 0.0F, label, ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.8F));

        StateManager.popMatrix();
        StateManager.popMatrix();

        StateManager.enable(GL11.GL_TEXTURE_2D);
        StateManager.enable(GL11.GL_DEPTH_TEST);

        if (lightingWasEnabled) {
            StateManager.enable(GL11.GL_LIGHTING);
        } else {
            StateManager.disable(GL11.GL_LIGHTING);
        }

        StateManager.disable(GL11.GL_LINE_SMOOTH);
        StateManager.depthMask(true);
        StateManager.disable(GL11.GL_BLEND);
    }

    public static void drawRect(float x, float y, float width, float height, int color) {
        drawColoredRect(x, y, x + width, y + height, color);
    }

    public static void drawTargetIndicatorRing(java.awt.Color baseColor, Entity target, float progress) {
        StateManager.pushMatrix();
        StateManager.enable(GL11.GL_LINE_SMOOTH);
        StateManager.disable(GL11.GL_TEXTURE_2D);
        StateManager.disable(GL11.GL_LIGHTING);
        StateManager.enable(GL13.GL_MULTISAMPLE);
        StateManager.enable(GL11.GL_DEPTH_TEST);
        StateManager.lineWidth(1.4F);

        double tickDelta = client.getRenderTickCounter().getTickProgress(false);
        if (!target.isAlive()) {
            tickDelta = 0.0;
        }

        StateManager.translated(
                target.lastX + (target.getX() - target.lastX) * tickDelta,
                target.lastY + (target.getY() - target.lastY) * tickDelta,
                target.lastZ + (target.getZ() - target.lastZ) * tickDelta);
        StateManager.translated(
                -client.gameRenderer.getCamera().getCameraPos().getX(),
                -client.gameRenderer.getCamera().getCameraPos().getY(),
                -client.gameRenderer.getCamera().getCameraPos().getZ());

        StateManager.enable(GL11.GL_POLYGON_OFFSET_FILL);
        StateManager.enable(GL11.GL_ALPHA_TEST);
        StateManager.enable(GL11.GL_BLEND);

        long animationPeriodMs = 1800;
        float phase = (float) (System.currentTimeMillis() % animationPeriodMs) / (float) animationPeriodMs;
        boolean reverseGradient = phase > 0.5F;

        phase = !reverseGradient ? phase * 2.0F : 1.0F - phase * 2.0F % 1.0F;

        StateManager.translatef(0.0F, (target.getHeight() + 0.4F) * phase, 0.0F);
        float pulse = (float) Math.sin((double) phase * Math.PI);
        drawAnimatedRing(baseColor, reverseGradient, 0.45F * pulse, 0.6F, 0.35F * pulse, progress);
        StateManager.pushMatrix();
        StateManager.translated(
                client.gameRenderer.getCamera().getCameraPos().getX(),
                client.gameRenderer.getCamera().getCameraPos().getY(),
                client.gameRenderer.getCamera().getCameraPos().getZ());
        StateManager.popMatrix();
        StateManager.disable(GL11.GL_POLYGON_OFFSET_FILL);
        StateManager.disable(GL11.GL_ALPHA_TEST);

        StateManager.enable(GL11.GL_TEXTURE_2D);
        StateManager.disable(GL13.GL_MULTISAMPLE);
        StateManager.disable(GL11.GL_LINE_SMOOTH);
        StateManager.popMatrix();
    }

    public static void drawAnimatedRing(java.awt.Color baseColor, boolean reverseGradient, float ringHeight, float ringRadius, float ringAlphaScale, float progressAlpha) {

        StateManager.disable(GL11.GL_POLYGON_OFFSET_FILL);
        StateManager.disable(GL11.GL_DEPTH_TEST);
        StateManager.begin(GL11.GL_TRIANGLE_STRIP);

        int angleStep = (int) (360.0F / (40.0F * ringRadius));
        float red = (float) baseColor.getRed() / 255.0F;
        float green = (float) baseColor.getGreen() / 255.0F;
        float blue = (float) baseColor.getBlue() / 255.0F;

        for (int angle = 0; angle <= 360 + angleStep; angle += angleStep) {
            int clampedAngle = angle;
            if (angle > 360) {
                clampedAngle = 0;
            }

            double x = Math.sin((double) clampedAngle * Math.PI / 180.0) * (double) ringRadius;
            double z = Math.cos((double) clampedAngle * Math.PI / 180.0) * (double) ringRadius;
            StateManager.color4f(red, green, blue, !reverseGradient ? 0.0F : ringAlphaScale * progressAlpha);
            StateManager.vertex3d(x, 0.0, z);
            StateManager.color4f(red, green, blue, reverseGradient ? 0.0F : ringAlphaScale * progressAlpha);
            StateManager.vertex3d(x, ringHeight, z);
        }

        StateManager.end();
        StateManager.lineWidth(2.2F);
        StateManager.begin(GL11.GL_LINE_STRIP);

        for (int angle = 0; angle <= 360 + angleStep; angle += angleStep) {
            int clampedAngle = angle;
            if (angle > 360) {
                clampedAngle = 0;
            }

            double x = Math.sin((double) clampedAngle * Math.PI / 180.0) * (double) ringRadius;
            double z = Math.cos((double) clampedAngle * Math.PI / 180.0) * (double) ringRadius;
            StateManager.color4f(red, green, blue, (0.5F + 0.5F * ringAlphaScale) * progressAlpha);
            StateManager.vertex3d(x, !reverseGradient ? (double) ringHeight : 0.0, z);
        }

        StateManager.end();
        StateManager.enable(GL11.GL_DEPTH_TEST);

    }

    public static void resetHudGlState() {
        StateManager.activeTexture(GL13.GL_TEXTURE0);
        TextureImpl.unbind();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        StateManager.colorMask(true, true, true, true);
        StateManager.depthMask(true);
        StateManager.disable(GL11.GL_STENCIL_TEST);
        StateManager.disable(GL11.GL_SCISSOR_TEST);
        StateManager.enableTexture();
        StateManager.enableBlend();
        StateManager.blendFuncSeparate(
                StateManager.SrcFactor.SRC_ALPHA,
                StateManager.DstFactor.ONE_MINUS_SRC_ALPHA,
                StateManager.SrcFactor.ONE,
                StateManager.DstFactor.ZERO
        );
    }

    public static void resetGlUnpackState() {
        StateManager.pixelStorei(GL11.GL_UNPACK_SWAP_BYTES, 0);
        StateManager.pixelStorei(GL11.GL_UNPACK_LSB_FIRST, 0);
        StateManager.pixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        StateManager.pixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        StateManager.pixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        StateManager.pixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
    }

    public static void drawLayeredCircle(int centerX, int centerY, int color, float alpha) {
        final float baseRadius = 14.0F;

        drawCircle(
                (float) centerX,
                (float) centerY,
                baseRadius,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.1F * alpha)
        );
        drawCircle(
                (float) centerX,
                (float) centerY,
                baseRadius - 1.0F,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.14F * alpha)
        );
        drawCircle(
                (float) centerX,
                (float) centerY,
                baseRadius - 2.0F,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, alpha)
        );
        drawCircle(
                (float) centerX,
                (float) centerY,
                baseRadius - 6.0F,
                ColorHelper.applyAlpha(ColorHelper.shiftTowardsOther(color, ClientColors.BLACK, 0.7F), alpha)
        );
        drawCircle(
                (float) centerX,
                (float) centerY,
                baseRadius - 7.0F,
                ColorHelper.applyAlpha(color, alpha)
        );
    }

    public static void renderFadeOut(float backgroundOpacity, float progress) {
        StateManager.enable(GL11.GL_ALPHA_TEST);
        StateManager.enable(GL11.GL_BLEND);

        float screenWidth = (float) client.getWindow().getWidth();
        float screenHeight = (float) client.getWindow().getHeight();

        drawImage(0.0F, 0.0F, screenWidth, screenHeight, Resources.LOADING_SCREEN_BACKGROUND, backgroundOpacity);
        drawRoundedRect2(0.0F, 0.0F, screenWidth, screenHeight, ColorHelper.applyAlpha(0, 0.75F));

        final int logoWidth = 455;
        final int logoHeight = 78;

        int logoX = (client.getWindow().getWidth() - logoWidth) / 2;
        int logoY = Math.round(((client.getWindow().getHeight() - logoHeight) / 2.0F) - (14.0F * backgroundOpacity));

        float logoScale = 0.75F + (float) (Math.pow(backgroundOpacity, 4.0) * 0.25F);

        StateManager.pushMatrix();
        StateManager.translatef(client.getWindow().getWidth() / 2.0F, client.getWindow().getHeight() / 2.0F, 0.0F);
        StateManager.scalef(logoScale, logoScale, 0.0F);
        StateManager.translatef(-client.getWindow().getWidth() / 2.0F, -client.getWindow().getHeight() / 2.0F, 0.0F);

        drawImage(
                (float) logoX,
                (float) logoY,
                (float) logoWidth,
                (float) logoHeight,
                Resources.LOGO,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, backgroundOpacity)
        );

        float clampedProgress = Math.min(1.0F, progress * 1.02F);
        final float progressBarYOffset = 80.0F;

        if (backgroundOpacity == 1.0F) {
            drawRoundedRect(
                    (float) logoX,
                    logoY + logoHeight + progressBarYOffset,
                    (float) logoWidth,
                    20.0F,
                    10.0F,
                    ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.3F * backgroundOpacity)
            );
            drawRoundedRect(
                    (float) (logoX + 1),
                    logoY + logoHeight + progressBarYOffset + 1,
                    (float) (logoWidth - 2),
                    18.0F,
                    9.0F,
                    ColorHelper.applyAlpha(ClientColors.BLACK, backgroundOpacity)
            );
        }

        drawRoundedRect(
                (float) (logoX + 2),
                logoY + logoHeight + progressBarYOffset + 2,
                (float) ((int) ((float) (logoWidth - 4) * clampedProgress)),
                16.0F,
                8.0F,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.9F * backgroundOpacity)
        );

        StateManager.popMatrix();
    }

    public static void drawVerticalGradientRect(int left, int top, int right, int bottom, int topColor, int bottomColor) {
        float topA = (float) ((topColor >> 24) & 0xFF) / 255.0F;
        float topR = (float) ((topColor >> 16) & 0xFF) / 255.0F;
        float topG = (float) ((topColor >> 8) & 0xFF) / 255.0F;
        float topB = (float) (topColor & 0xFF) / 255.0F;

        float botA = (float) ((bottomColor >> 24) & 0xFF) / 255.0F;
        float botR = (float) ((bottomColor >> 16) & 0xFF) / 255.0F;
        float botG = (float) ((bottomColor >> 8) & 0xFF) / 255.0F;
        float botB = (float) (bottomColor & 0xFF) / 255.0F;

        StateManager.disableTexture();
        StateManager.enableBlend();

        StateManager.blendFuncSeparate(
                StateManager.SrcFactor.SRC_ALPHA, StateManager.DstFactor.ONE_MINUS_SRC_ALPHA,
                StateManager.SrcFactor.ONE, StateManager.DstFactor.ZERO
        );

        StateManager.disableTexture();
        StateManager.begin(GL11.GL_QUADS);

        StateManager.color4f(topR, topG, topB, topA);
        StateManager.vertex3d(right, top, 0.0);
        StateManager.color4f(topR, topG, topB, topA);
        StateManager.vertex3d(left, top, 0.0);
        StateManager.color4f(botR, botG, botB, botA);
        StateManager.vertex3d(left, bottom, 0.0);
        StateManager.color4f(botR, botG, botB, botA);
        StateManager.vertex3d(right, bottom, 0.0);

        StateManager.end();

        StateManager.disableBlend();

        StateManager.enableTexture();
    }

    public static void renderWireframeBox(Box box, float width, int color) {
        if (box != null) {
            float red = (float) (color >> 16 & 0xFF) / 255.0f;
            float green = (float) (color >> 8 & 0xFF) / 255.0f;
            float blue = (float) (color & 0xFF) / 255.0f;
            float alpha = (float) (color >> 24 & 0xFF) / 255.0f;

            StateManager.color4f(red, green, blue, alpha);
            StateManager.disable(GL11.GL_TEXTURE_2D);
            StateManager.disable(GL11.GL_LIGHTING);
            StateManager.lineWidth(width);
            StateManager.enable(GL11.GL_LINE_SMOOTH);
            StateManager.enable(GL11.GL_BLEND);
            StateManager.begin(GL11.GL_LINE_STRIP);
            StateManager.vertex3d(box.minX, box.minY, box.minZ);
            StateManager.vertex3d(box.maxX, box.minY, box.minZ);
            StateManager.vertex3d(box.maxX, box.minY, box.maxZ);
            StateManager.vertex3d(box.minX, box.minY, box.maxZ);
            StateManager.vertex3d(box.minX, box.minY, box.minZ);
            StateManager.end();
            StateManager.begin(GL11.GL_LINE_STRIP);
            StateManager.vertex3d(box.minX, box.maxY, box.minZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.minZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.maxZ);
            StateManager.vertex3d(box.minX, box.maxY, box.maxZ);
            StateManager.vertex3d(box.minX, box.maxY, box.minZ);
            StateManager.end();
            StateManager.begin(GL11.GL_LINES);
            StateManager.vertex3d(box.minX, box.minY, box.minZ);
            StateManager.vertex3d(box.minX, box.maxY, box.minZ);
            StateManager.vertex3d(box.maxX, box.minY, box.minZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.minZ);
            StateManager.vertex3d(box.maxX, box.minY, box.maxZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.maxZ);
            StateManager.vertex3d(box.minX, box.minY, box.maxZ);
            StateManager.vertex3d(box.minX, box.maxY, box.maxZ);
            StateManager.end();
            StateManager.enable(GL11.GL_TEXTURE_2D);
            StateManager.enable(GL11.GL_LIGHTING);
            StateManager.disable(GL11.GL_LINE_SMOOTH);
            StateManager.disable(GL11.GL_BLEND);
        }
    }

    public static void render3DColoredBox(Box box, int color) {
        if (box != null) {
            float alpha = (float) (color >> 24 & 0xFF) / 255.0f;
            float red = (float) (color >> 16 & 0xFF) / 255.0f;
            float green = (float) (color >> 8 & 0xFF) / 255.0f;
            float blue = (float) (color & 0xFF) / 255.0f;

            StateManager.color4f(red, green, blue, alpha);
            StateManager.enable(GL11.GL_BLEND);
            StateManager.disable(GL11.GL_TEXTURE_2D);
            StateManager.disable(GL11.GL_LIGHTING);
            StateManager.lineWidth(1.8f * getScaleFactor());
            StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            StateManager.enable(GL11.GL_LINE_SMOOTH);
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.minX, box.minY, box.maxZ);
            StateManager.vertex3d(box.maxX, box.minY, box.maxZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.maxZ);
            StateManager.vertex3d(box.minX, box.maxY, box.maxZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.maxX, box.minY, box.maxZ);
            StateManager.vertex3d(box.minX, box.minY, box.maxZ);
            StateManager.vertex3d(box.minX, box.maxY, box.maxZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.maxZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.minX, box.minY, box.minZ);
            StateManager.vertex3d(box.minX, box.minY, box.maxZ);
            StateManager.vertex3d(box.minX, box.maxY, box.maxZ);
            StateManager.vertex3d(box.minX, box.maxY, box.minZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.minX, box.minY, box.maxZ);
            StateManager.vertex3d(box.minX, box.minY, box.minZ);
            StateManager.vertex3d(box.minX, box.maxY, box.minZ);
            StateManager.vertex3d(box.minX, box.maxY, box.maxZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.maxX, box.minY, box.maxZ);
            StateManager.vertex3d(box.maxX, box.minY, box.minZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.minZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.maxZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.maxX, box.minY, box.minZ);
            StateManager.vertex3d(box.maxX, box.minY, box.maxZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.maxZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.minZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.minX, box.minY, box.minZ);
            StateManager.vertex3d(box.maxX, box.minY, box.minZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.minZ);
            StateManager.vertex3d(box.minX, box.maxY, box.minZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.maxX, box.minY, box.minZ);
            StateManager.vertex3d(box.minX, box.minY, box.minZ);
            StateManager.vertex3d(box.minX, box.maxY, box.minZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.minZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.minX, box.maxY, box.minZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.minZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.maxZ);
            StateManager.vertex3d(box.minX, box.maxY, box.maxZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.maxX, box.maxY, box.minZ);
            StateManager.vertex3d(box.minX, box.maxY, box.minZ);
            StateManager.vertex3d(box.minX, box.maxY, box.maxZ);
            StateManager.vertex3d(box.maxX, box.maxY, box.maxZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.minX, box.minY, box.minZ);
            StateManager.vertex3d(box.maxX, box.minY, box.minZ);
            StateManager.vertex3d(box.maxX, box.minY, box.maxZ);
            StateManager.vertex3d(box.minX, box.minY, box.maxZ);
            StateManager.end();
            StateManager.begin(GL11.GL_QUADS);
            StateManager.vertex3d(box.maxX, box.minY, box.minZ);
            StateManager.vertex3d(box.minX, box.minY, box.minZ);
            StateManager.vertex3d(box.minX, box.minY, box.maxZ);
            StateManager.vertex3d(box.maxX, box.minY, box.maxZ);
            StateManager.end();
            StateManager.enable(GL11.GL_TEXTURE_2D);
            StateManager.enable(GL11.GL_LIGHTING);
            StateManager.disable(GL11.GL_LINE_SMOOTH);
            StateManager.disable(GL11.GL_BLEND);
        }
    }
}
