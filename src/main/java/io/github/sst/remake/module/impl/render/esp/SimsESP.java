package io.github.sst.remake.module.impl.render.esp;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.render.Render3DEvent;
import io.github.sst.remake.module.SubModule;
import io.github.sst.remake.module.impl.render.ESPModule;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import org.lwjgl.opengl.GL11;

import java.awt.*;

@SuppressWarnings("unused")
public class SimsESP extends SubModule {
    public SimsESP() {
        super("Sims");
    }

    @Override
    public ESPModule getParent() {
        return (ESPModule) super.getParent();
    }

    @Subscribe
    public void onRender3D(Render3DEvent event) {
        if (client.world == null) return;

        for (LivingEntity entity : getParent().getTargets()) {
            double x = entity.lastRenderX + (entity.getX() - entity.lastRenderX) * (double) client.getRenderTickCounter().getTickProgress(false);
            double y = entity.lastRenderY + (double) entity.getHeight() + (entity.getY() - entity.lastRenderY) * (double) client.getRenderTickCounter().getTickProgress(false);
            double z = entity.lastRenderZ + (entity.getZ() - entity.lastRenderZ) * (double) client.getRenderTickCounter().getTickProgress(false);
            renderEntityTriangleIndicator(x, y, z, entity);
        }
    }

    private static void renderDirectionalTriangleRing() {
        Color[] triangleColors = new Color[]{
                new Color(136, 217, 72),
                new Color(124, 189, 72),
                new Color(103, 181, 75),
                new Color(136, 217, 72),
                new Color(124, 189, 72),
                new Color(103, 181, 75),
                new Color(136, 217, 72),
                new Color(103, 181, 75)
        };

        for (int rotation = 0; rotation <= 315; rotation += 45) {
            StateManager.pushMatrix();
            StateManager.rotatef(rotation, 0.0F, 1.0F, 0.0F);
            int colorIndex = rotation / 45;
            renderTriangleIndicator((float) triangleColors[colorIndex].getRed() / 255.0F, (float) triangleColors[colorIndex].getGreen() / 255.0F, (float) triangleColors[colorIndex].getBlue() / 255.0F);
            StateManager.popMatrix();
        }

        StateManager.rotatef(180.0F, 0.0F, 1.0F, 0.0F);

        for (int rotation = 0; rotation <= 315; rotation += 45) {
            StateManager.pushMatrix();
            StateManager.rotatef(rotation, 0.0F, 1.0F, 0.0F);
            StateManager.rotatef(180.0F, 1.0F, 0.0F, 0.0F);
            int colorIndex = rotation / 45;
            Color color = new Color(ColorHelper.darkenColor(triangleColors[colorIndex].getRGB(), 0.2F), false);
            renderTriangleIndicator((float) color.getRed() / 255.0F, (float) color.getGreen() / 255.0F, (float) color.getBlue() / 255.0F);
            StateManager.popMatrix();
        }
    }

    private static void renderTriangleIndicator(float red, float green, float blue) {
        StateManager.color3f(red, green, blue);

        StateManager.translatef(0.0F, 0.0F, 0.25F);

        StateManager.rotated(-30.0, 1.0, 0.0, 0.0);

        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        StateManager.vertex2f(0.0F, 0.5F);
        StateManager.vertex2f(-0.105F, 0.0F);
        StateManager.vertex2f(0.105F, 0.0F);
        StateManager.end();
    }

    private static void renderEntityTriangleIndicator(double x, double y, double z, Entity entity) {
        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        StateManager.enable(GL11.GL_BLEND);
        StateManager.enable(GL11.GL_LINE_SMOOTH);

        StateManager.disable(GL11.GL_TEXTURE_2D);
        StateManager.disable(GL11.GL_DEPTH_TEST);

        StateManager.depthMask(false);
        StateManager.pushMatrix();

        StateManager.translated(
                x - client.gameRenderer.getCamera().getCameraPos().getX(),
                y - client.gameRenderer.getCamera().getCameraPos().getY(),
                z - client.gameRenderer.getCamera().getCameraPos().getZ()
        );

        StateManager.rotated(entity.age % 180 * 2, 0.0, -1.0, 0.0);

        float bobOffset = (float) (entity.age % 100 - 50);
        if (bobOffset < 0.0F) {
            bobOffset *= -1.0F;
        }

        StateManager.translated(0.0, 0.7F + bobOffset / 500.0F, 0.0);
        renderDirectionalTriangleRing();
        StateManager.popMatrix();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        StateManager.enable(GL11.GL_TEXTURE_2D);
        StateManager.enable(GL11.GL_DEPTH_TEST);
        StateManager.disable(GL11.GL_LINE_SMOOTH);

        StateManager.depthMask(true);
        StateManager.disable(GL11.GL_BLEND);
    }
}