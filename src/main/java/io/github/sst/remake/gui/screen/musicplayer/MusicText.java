package io.github.sst.remake.gui.screen.musicplayer;

import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.image.ImageUtils;
import org.newdawn.slick.opengl.texture.Texture;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;

/** Cache a single line, using the system's fallback fonts for titles outside the Latin atlas. */
public final class MusicText {
    private final Font font;
    private final FontMetrics metrics;
    private String cached;
    private int cachedLimit;
    private Texture texture;

    public MusicText(int size) {
        font = new Font(Font.DIALOG, size > 20 ? Font.BOLD : Font.PLAIN, size);
        var g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        try { metrics = g.getFontMetrics(font); } finally { g.dispose(); }
    }

    int width(String value) { return metrics.stringWidth(value); }
    int height() { return metrics.getHeight(); }

    public void draw(String value, float x, float y, int maxWidth, int color) {
        if (!value.equals(cached) || maxWidth != cachedLimit) {
            release();
            cached = value;
            cachedLimit = maxWidth;
            int width = Math.clamp(width(value), 1, maxWidth);
            var image = new BufferedImage(width, height(), BufferedImage.TYPE_INT_ARGB);
            var g = image.createGraphics();
            try {
                g.setFont(font);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setColor(Color.WHITE);
                g.drawString(value, 0, metrics.getAscent());
            } finally { g.dispose(); }
            try { texture = ImageUtils.createTexture("music-label-" + System.nanoTime(), image); }
            catch (IOException ignored) { return; }
        }
        if (texture != null) RenderUtils.drawImage(x, y, texture.getImageWidth(), texture.getImageHeight(), texture, color);
    }

    public void release() {
        if (texture != null) texture.release();
        texture = null;
        cached = null;
    }
}
