package io.github.sst.remake.event.impl.game.render;

import io.github.sst.remake.event.Event;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/**
 * Fired after the world (including hand and overlays) has been rendered into the main
 * framebuffer, before the HUD is extracted. Equivalent of Forge's RenderWorldLastEvent.
 */
public class RenderWorldLastEvent extends Event {
    public final float tickDelta;
    public final Matrix4f view;
    public final Matrix4f projection;
    public final Matrix4f viewProjection;
    public final Matrix4f inverseViewProjection;
    public final Matrix4f cameraMatrix;
    public final Vec3d cameraPos;
    public final int width;
    public final int height;
    public final int mainColorTexture;
    public final int mainDepthTexture;

    public RenderWorldLastEvent(float tickDelta, Matrix4f view, Matrix4f projection, Vec3d cameraPos,
                                int width, int height, int mainColorTexture, int mainDepthTexture) {
        this.tickDelta = tickDelta;
        this.view = new Matrix4f(view);
        this.projection = new Matrix4f(projection);
        this.viewProjection = new Matrix4f(this.projection).mul(this.view);
        this.inverseViewProjection = new Matrix4f(this.viewProjection).invert();
        this.cameraMatrix = new Matrix4f(this.view).invert();
        this.cameraPos = cameraPos;
        this.width = width;
        this.height = height;
        this.mainColorTexture = mainColorTexture;
        this.mainDepthTexture = mainDepthTexture;
    }
}
