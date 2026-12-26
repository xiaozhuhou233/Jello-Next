package io.github.sst.remake.util.render.shader;

import io.github.sst.remake.util.porting.StateManager;
import org.lwjgl.opengl.GL11;

public class StencilUtils {
    public static void beginStencilWrite() {
        StateManager.pushMatrix();
        StateManager.enable(GL11.GL_STENCIL_TEST);
        StateManager.colorMask(false, false, false, false);
        StateManager.depthMask(false);
        StateManager.stencilFunc(GL11.GL_ALWAYS, 1, 0xFF);
        StateManager.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
        StateManager.stencilMask(0xFF);
        StateManager.clear(GL11.GL_STENCIL_BUFFER_BIT);
    }

    public static void configureStencilTest(RenderShapeMode mode) {
        StateManager.colorMask(true, true, true, true);
        StateManager.depthMask(true);
        StateManager.stencilMask(0);
        StateManager.stencilFunc(mode == RenderShapeMode.FILLED ? GL11.GL_EQUAL : GL11.GL_NOTEQUAL, 1, 0xFF);
    }

    public static void configureStencilTest() {
        configureStencilTest(RenderShapeMode.FILLED);
    }

    public static void endStencil() {
        StateManager.stencilMask(0xFF);
        StateManager.disable(GL11.GL_STENCIL_TEST);
        StateManager.popMatrix();
    }

    public enum RenderShapeMode {
        FILLED,
        OUTLINE
    }
}
