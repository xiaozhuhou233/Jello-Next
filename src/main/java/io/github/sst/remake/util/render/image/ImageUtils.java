package io.github.sst.remake.util.render.image;

import io.github.sst.remake.Client;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.porting.StateManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import org.apache.commons.codec.binary.Base64;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.newdawn.slick.opengl.texture.Texture;
import org.newdawn.slick.util.image.BufferedImageUtil;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

public class ImageUtils {
    private static float getScaleFactor() {
        return Client.INSTANCE.screenProcessor.scaleFactor;
    }

    private static float clamp(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    public static BufferedImage applyBlur(BufferedImage image, int blurRadius) {
        if (image == null) {
            return null;
        }

        if (image.getWidth() <= blurRadius * 2 || image.getHeight() <= blurRadius * 2) {
            return image;
        }

        ConvolveOp blurOp =
                new ConvolveOp(BufferedImageUtil.createGaussianKernel((float) blurRadius));

        BufferedImage blurred = blurOp.filter(image, null);
        blurred = blurOp.filter(BufferedImageUtil.applyEdgeWrap(blurred), null);
        blurred = BufferedImageUtil.applyEdgeWrap(blurred);

        return blurred.getSubimage(
                blurRadius,
                blurRadius,
                image.getWidth() - blurRadius * 2,
                image.getHeight() - blurRadius * 2
        );
    }

    public static BufferedImage adjustImageHSB(
            BufferedImage image,
            float hueOffset,
            float saturationMultiplier,
            float brightnessOffset
    ) {
        int width = image.getWidth();
        int height = image.getHeight();

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int rgb = image.getRGB(x, y);

                int red = (rgb >> 16) & 0xFF;
                int green = (rgb >> 8) & 0xFF;
                int blue = rgb & 0xFF;

                float[] hsb = Color.RGBtoHSB(red, green, blue, null);

                float hue = clamp(hsb[0] + hueOffset);
                float saturation = clamp(hsb[1] * saturationMultiplier);
                float brightness = clamp(hsb[2] + brightnessOffset);

                image.setRGB(x, y, Color.HSBtoRGB(hue, saturation, brightness));
            }
        }

        return image;
    }

    public static BufferedImage addPadding(BufferedImage image, int padding) {
        int paddedWidth = image.getWidth() + padding * 2;
        int paddedHeight = image.getHeight() + padding * 2;

        BufferedImage paddedImage = scaleImage(
                image,
                (double) paddedWidth / image.getWidth(),
                (double) paddedHeight / image.getHeight()
        );

        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                paddedImage.setRGB(x + padding, y + padding, image.getRGB(x, y));
            }
        }

        return paddedImage;
    }

    public static BufferedImage scaleImage(
            BufferedImage image,
            double scaleX,
            double scaleY
    ) {
        if (image == null) {
            return null;
        }

        int newWidth = (int) (image.getWidth() * scaleX);
        int newHeight = (int) (image.getHeight() * scaleY);

        BufferedImage scaledImage =
                new BufferedImage(newWidth, newHeight, image.getType());

        Graphics2D graphics = scaledImage.createGraphics();
        try {
            AffineTransform transform =
                    AffineTransform.getScaleInstance(scaleX, scaleY);
            graphics.drawRenderedImage(image, transform);
        } finally {
            graphics.dispose();
        }

        return scaledImage;
    }

    public static BufferedImage captureFramebufferRegion(
            int x,
            int y,
            int width,
            int height,
            int downscaleFactor,
            int blurRadius,
            int paddingColor,
            boolean blurAfterPadding
    ) {
        final int BYTES_PER_PIXEL = 4;

        x = (int) (x * getScaleFactor());
        y = (int) (y * getScaleFactor());
        width = (int) (width * getScaleFactor());
        height = (int) (height * getScaleFactor());
        downscaleFactor = (int) (downscaleFactor * getScaleFactor());

        int framebufferWidth = MinecraftClient.getInstance().getWindow().getFramebufferWidth();
        int framebufferHeight = MinecraftClient.getInstance().getWindow().getFramebufferHeight();

        y = framebufferHeight - y - height;

        if (downscaleFactor <= 0) {
            downscaleFactor = 1;
        }

        if (width <= 0 || height <= 0) {
            BufferedImage empty = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            empty.setRGB(0, 0, paddingColor);
            return empty;
        }

        if (x < 0) {
            width += x;
            x = 0;
        }
        if (y < 0) {
            height += y;
            y = 0;
        }

        if (x + width > framebufferWidth) {
            width = framebufferWidth - x;
        }
        if (y + height > framebufferHeight) {
            height = framebufferHeight - y;
        }

        if (width <= 0 || height <= 0) {
            BufferedImage empty = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            empty.setRGB(0, 0, paddingColor);
            return empty;
        }

        ByteBuffer pixelBuffer = BufferUtils.createByteBuffer(width * height * BYTES_PER_PIXEL);


        StateManager.readPixels(x, y, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixelBuffer);

        BufferedImage image = new BufferedImage(Math.max(1, width / downscaleFactor), Math.max(1, height / downscaleFactor), BufferedImage.TYPE_INT_ARGB);

        for (int sx = downscaleFactor / 2; sx < width; sx += downscaleFactor) {
            for (int sy = downscaleFactor / 2; sy < height; sy += downscaleFactor) {

                int targetX = sx / downscaleFactor;
                int targetY = sy / downscaleFactor;

                if (targetX >= image.getWidth() || targetY >= image.getHeight()) {
                    continue;
                }

                int bufferIndex = (sx + width * sy) * BYTES_PER_PIXEL;

                int r = pixelBuffer.get(bufferIndex) & 0xFF;
                int g = pixelBuffer.get(bufferIndex + 1) & 0xFF;
                int b = pixelBuffer.get(bufferIndex + 2) & 0xFF;

                // Flip Y for BufferedImage coordinate system
                image.setRGB(
                        targetX,
                        image.getHeight() - targetY - 1,
                        0xFF000000 | (r << 16) | (g << 8) | b
                );
            }
        }

        if (blurRadius <= 1) {
            return image;
        }

        if (blurAfterPadding) {
            return applyBlur(addPadding(image, blurRadius), blurRadius);
        } else {
            return applyBlur(expandCanvas(image, blurRadius, paddingColor), blurRadius);
        }
    }

    public static BufferedImage expandCanvas(BufferedImage source, int padding, int fillColor) {
        int newWidth = source.getWidth() + padding * 2;
        int newHeight = source.getHeight() + padding * 2;

        BufferedImage result = new BufferedImage(newWidth, newHeight, source.getType());

        if (fillColor != ClientColors.BLACK) {
            for (int x = 0; x < newWidth; x++) {
                for (int y = 0; y < newHeight; y++) {
                    result.setRGB(x, y, fillColor);
                }
            }
        }

        for (int x = 0; x < source.getWidth(); x++) {
            for (int y = 0; y < source.getHeight(); y++) {
                result.setRGB(
                        padding + x,
                        padding + y,
                        source.getRGB(x, y)
                );
            }
        }

        return result;
    }

    public static BufferedImage captureRegionImage(
            int x,
            int y,
            int width,
            int height,
            int downscaleFactor,
            int blurRadius,
            boolean padBeforeBlur
    ) {
        return captureAndProcessRegion(
                x,
                y,
                width,
                height,
                downscaleFactor,
                blurRadius,
                ClientColors.BLACK,
                padBeforeBlur
        );
    }

    private static BufferedImage captureAndProcessRegion(
            int x,
            int y,
            int width,
            int height,
            int downscaleFactor,
            int blurRadius,
            int paddingColor,
            boolean padBeforeBlur
    ) {
        int bytesPerPixel = 4;

        y = (int) (y * getScaleFactor());
        x = (int) (x * getScaleFactor());
        width = (int) (width * getScaleFactor());
        height = (int) (height * getScaleFactor());
        downscaleFactor = (int) (downscaleFactor * getScaleFactor());

        y = MinecraftClient.getInstance().getWindow().getFramebufferHeight() - y - height;

        if (downscaleFactor <= 0) {
            downscaleFactor = 1;
        }

        ByteBuffer pixelBuffer = BufferUtils.createByteBuffer(width * height * bytesPerPixel);
        StateManager.readPixels(x, y, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixelBuffer);

        BufferedImage image = new BufferedImage(
                Math.max(1, width / downscaleFactor),
                Math.max(1, height / downscaleFactor),
                BufferedImage.TYPE_INT_ARGB
        );

        for (int px = downscaleFactor / 2; px < width; px += downscaleFactor) {
            for (int py = downscaleFactor / 2; py < height; py += downscaleFactor) {
                int imgX = px / downscaleFactor;
                int imgY = py / downscaleFactor;

                if (imgX < image.getWidth() && imgY < image.getHeight()) {
                    int index = (px + width * py) * bytesPerPixel;
                    int r = pixelBuffer.get(index) & 255;
                    int g = pixelBuffer.get(index + 1) & 255;
                    int b = pixelBuffer.get(index + 2) & 255;

                    image.setRGB(
                            imgX,
                            image.getHeight() - (imgY + 1),
                            0xFF000000 | (r << 16) | (g << 8) | b
                    );
                }
            }
        }

        if (blurRadius <= 1) {
            return image;
        }

        if (padBeforeBlur) {
            return applyBlur(addPadding(image, blurRadius), blurRadius);
        }

        return applyBlur(
                addPaddingWithColor(image, blurRadius, paddingColor),
                blurRadius
        );
    }

    private static BufferedImage addPaddingWithColor(
            BufferedImage source,
            int padding,
            int color
    ) {
        int newWidth = source.getWidth() + padding * 2;
        int newHeight = source.getHeight() + padding * 2;

        BufferedImage padded = new BufferedImage(newWidth, newHeight, source.getType());

        if (color != ClientColors.BLACK) {
            for (int x = 0; x < newWidth; x++) {
                for (int y = 0; y < newHeight; y++) {
                    padded.setRGB(x, y, color);
                }
            }
        }

        for (int x = 0; x < source.getWidth(); x++) {
            for (int y = 0; y < source.getHeight(); y++) {
                padded.setRGB(padding + x, padding + y, source.getRGB(x, y));
            }
        }

        return padded;
    }

    public static BufferedImage captureAndProcessRegion(int x, int y, int width, int height, int downscaleFactor, int blurRadius) {
        return captureAndProcessRegion(x, y, width, height, downscaleFactor, blurRadius, ClientColors.BLACK, false);
    }

    public static BufferedImage copyImage(BufferedImage image) {
        if (image == null) {
            return null;
        }
        BufferedImage copy = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        copy.getGraphics().drawImage(image, 0, 0, null);
        copy.getGraphics().dispose();
        return copy;
    }

    public static BufferedImage copySubImageSafe(BufferedImage source, int x, int y, int width, int height) {
        if (source == null || width <= 0 || height <= 0) {
            return null;
        }
        int safeX = Math.max(0, Math.min(x, source.getWidth() - 1));
        int safeY = Math.max(0, Math.min(y, source.getHeight() - 1));
        int safeWidth = Math.max(1, Math.min(width, source.getWidth() - safeX));
        int safeHeight = Math.max(1, Math.min(height, source.getHeight() - safeY));
        return copyImage(source.getSubimage(safeX, safeY, safeWidth, safeHeight));
    }

    public static BufferedImage createSquareThumbnail(BufferedImage source, int size) {
        if (source == null || size <= 0) {
            return source;
        }
        int width = source.getWidth();
        int height = source.getHeight();
        int side = Math.min(width, height);
        if (side <= 0) {
            return source;
        }
        int x = (width - side) / 2;
        int y = (height - side) / 2;
        BufferedImage square = copySubImageSafe(source, x, y, side, side);
        if (square == null) {
            return null;
        }
        if (side == size) {
            return square;
        }
        double scale = (double) size / (double) side;
        return toCompatibleImageType(scaleImage(square, scale, scale));
    }

    public static BufferedImage toCompatibleImageType(BufferedImage image) {
        if (image == null || image.getType() == BufferedImage.TYPE_INT_ARGB) {
            return image;
        }
        BufferedImage compatibleImage = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        var graphics = compatibleImage.createGraphics();
        try { graphics.drawImage(image, 0, 0, null); }
        finally { graphics.dispose(); }
        return compatibleImage;
    }

    public static Texture createTexture(String key, BufferedImage image) throws IOException {
        int prevUnpackAlignment = StateManager.getInteger(GL11.GL_UNPACK_ALIGNMENT);
        int prevUnpackRowLength = StateManager.getInteger(GL12.GL_UNPACK_ROW_LENGTH);
        int prevUnpackSkipRows = StateManager.getInteger(GL12.GL_UNPACK_SKIP_ROWS);
        int prevUnpackSkipPixels = StateManager.getInteger(GL12.GL_UNPACK_SKIP_PIXELS);

        StateManager.pixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        StateManager.pixelStorei(GL12.GL_UNPACK_ROW_LENGTH, 0);
        StateManager.pixelStorei(GL12.GL_UNPACK_SKIP_ROWS, 0);
        StateManager.pixelStorei(GL12.GL_UNPACK_SKIP_PIXELS, 0);

        try {
            return BufferedImageUtil.getTexture(key, image);
        } finally {
            StateManager.pixelStorei(GL11.GL_UNPACK_ALIGNMENT, prevUnpackAlignment);
            StateManager.pixelStorei(GL12.GL_UNPACK_ROW_LENGTH, prevUnpackRowLength);
            StateManager.pixelStorei(GL12.GL_UNPACK_SKIP_ROWS, prevUnpackSkipRows);
            StateManager.pixelStorei(GL12.GL_UNPACK_SKIP_PIXELS, prevUnpackSkipPixels);
        }
    }

    public static BufferedImage decodeBase64Image(String input) {
        if (input == null) {
            return null;
        }
        if (!Base64.isBase64(input)) {
            return null;
        }

        try {
            return ImageIO.read(new ByteArrayInputStream(Base64.decodeBase64(input)));
        } catch (IOException e) {
            return null;
        }
    }

    public static BufferedImage scaleSquareImage(BufferedImage img, double widthScale, double heightScale) {
        BufferedImage out = null;
        if (img != null) {
            int scaledHeight = (int) ((double) img.getHeight() * heightScale);
            int scaledWidth = (int) ((double) img.getWidth() * widthScale);

            out = new BufferedImage(scaledWidth, scaledHeight, img.getType());
            Graphics2D g = out.createGraphics();
            AffineTransform scale = AffineTransform.getScaleInstance(widthScale, heightScale);
            g.drawRenderedImage(img, scale);
        }

        return out;
    }

    public static NativeImage toNativeImage(BufferedImage bufferedImage) {
        NativeImage nativeImage = new NativeImage(bufferedImage.getWidth(), bufferedImage.getHeight(), false);
        for (int y = 0; y < bufferedImage.getHeight(); y++) {
            for (int x = 0; x < bufferedImage.getWidth(); x++) {
                int argb = bufferedImage.getRGB(x, y);
                int a = (argb >> 24) & 0xFF;
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                nativeImage.setColorArgb(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return nativeImage;
    }
}
