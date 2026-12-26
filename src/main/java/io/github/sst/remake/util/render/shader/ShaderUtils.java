package io.github.sst.remake.util.render.shader;

import io.github.sst.remake.Client;
import io.github.sst.remake.util.IMinecraft;

public class ShaderUtils implements IMinecraft {
    public static int radius;

    public static void applyBlurShader() { setShaderRadius(20); }
    public static void resetShader() { radius = 0; }
    public static void setShaderRadius(int value) {
        radius = Client.INSTANCE.configManager.guiBlur && client.world != null ? Math.clamp(value, 0, 35) : 0;
    }
    public static void setShaderRadiusRounded(float value) { setShaderRadius(Math.round(value * 20)); }
}
