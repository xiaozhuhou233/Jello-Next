package io.github.sst.remake.util.render.effect;

import io.github.sst.remake.event.impl.game.render.RenderWorldLastEvent;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.texture.GlTexture;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/**
 * Stores the camera matrices WorldRenderer used for the current frame so post-process
 * effects can reconstruct world positions from the main framebuffer's depth buffer.
 */
public final class WorldRenderCapture {
    private static final Matrix4f view = new Matrix4f();
    private static final Matrix4f projection = new Matrix4f();
    private static double cameraX, cameraY, cameraZ;
    private static boolean valid;

    private WorldRenderCapture() {
    }

    public static void capture(Matrix4f positionMatrix, Matrix4f projectionMatrix, Vec3d cameraPos) {
        view.set(positionMatrix);
        projection.set(projectionMatrix);
        cameraX = cameraPos.x;
        cameraY = cameraPos.y;
        cameraZ = cameraPos.z;
        valid = true;
    }

    public static void fire(MinecraftClient client, RenderTickCounter counter) {
        if (!valid || client.world == null || client.player == null) return;
        Framebuffer framebuffer = client.getFramebuffer();
        if (framebuffer == null || framebuffer.textureWidth < 2 || framebuffer.textureHeight < 2) return;
        if (!(framebuffer.getColorAttachment() instanceof GlTexture color)) return;
        if (!(framebuffer.getDepthAttachment() instanceof GlTexture depth)) return;
        int colorId = color.getGlId();
        int depthId = depth.getGlId();
        if (colorId <= 0 || depthId <= 0) return;
        int worldDepth = WorldDepthSnapshot.depthTexture();
        if (worldDepth > 0) depthId = worldDepth;

        float tickDelta = counter.getTickProgress(false);
        RenderWorldLastEvent event = new RenderWorldLastEvent(
                tickDelta, view, projection, new Vec3d(cameraX, cameraY, cameraZ),
                framebuffer.textureWidth, framebuffer.textureHeight, colorId, depthId
        );
        event.call();
    }
}
