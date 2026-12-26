package io.github.sst.remake.module.impl.render.esp;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.render.Render3DEvent;
import io.github.sst.remake.module.SubModule;
import io.github.sst.remake.module.impl.render.ESPModule;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.shader.StencilUtils;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;

@SuppressWarnings("unused")
public class BoxOutlineESP extends SubModule {
    public BoxOutlineESP() {
        super("Box Outline");
    }

    @Override
    public ESPModule getParent() {
        return (ESPModule) super.getParent();
    }

    @Subscribe
    public void onRender3D(Render3DEvent event) {
        if (client.world == null) return;

        getParent().setup();
        StencilUtils.beginStencilWrite();
        StateManager.color4f(1.0f, 1.0f, 1.0f, 1.0f);
        renderBox(false);
        StencilUtils.configureStencilTest(StencilUtils.RenderShapeMode.OUTLINE);
        StateManager.lineWidth(3.0f);


        getParent().renderShadowSprites();

        StateManager.color4f(1.0f, 0.0f, 1.0f, 0.1f);
        StateManager.enable(GL11.GL_BLEND);
        StateManager.disable(GL11.GL_LIGHTING);
        renderBox(true);
        StateManager.color4f(1.0f, 1.0f, 1.0f, 1.0f);
        StencilUtils.endStencil();
        reset();
    }

    private void reset() {
        StateManager.color4f(1.0f, 1.0f, 1.0f, 1.0f);
        StateManager.disable(GL11.GL_LIGHTING);
        StateManager.enable(GL11.GL_TEXTURE_2D);
        StateManager.enable(GL11.GL_COLOR_MATERIAL);

    }

    private void renderBox(boolean inside) {
        Vec3d cameraPos = client.gameRenderer.getCamera().getCameraPos();
        for (LivingEntity target : getParent().getTargets()) {
            StateManager.pushMatrix();
            StateManager.translated(-cameraPos.x, -cameraPos.y, -cameraPos.z);

            StateManager.disable(GL11.GL_DEPTH_TEST);
            StateManager.enable(GL11.GL_BLEND);

            int color = getParent().color.getValue();
            double x = (target.getX() - target.lastRenderX) * (double) client.getRenderTickCounter().getTickProgress(false) - (target.getX() - target.lastRenderX);
            double y = (target.getY() - target.lastRenderY) * (double) client.getRenderTickCounter().getTickProgress(false) - (target.getY() - target.lastRenderY);
            double z = (target.getZ() - target.lastRenderZ) * (double) client.getRenderTickCounter().getTickProgress(false) - (target.getZ() - target.lastRenderZ);

            Box box = target.getBoundingBox().offset(x, y, z).expand(0.1f);

            if (inside) {
                RenderUtils.renderWireframeBox(box, 3.0f, ColorHelper.applyAlpha(color, 0.35f));
            } else {
                RenderUtils.render3DColoredBox(box, ClientColors.LIGHT_GRAY);
            }

            StateManager.disable(GL11.GL_BLEND);
            StateManager.popMatrix();
        }
    }
}