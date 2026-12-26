package io.github.sst.remake.module.impl.combat;

import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.*;
import net.minecraft.util.math.Vec3d;

public final class VelocityModule extends Module {
    public VelocityModule() {
        super("Velocity", "Adjusts incoming player knockback.", Category.COMBAT);
    }

    private final ModeSetting mode = new ModeSetting("Mode", "Ignore or scale knockback", 0, "Normal", "Packet", "Reduce");
    private final SliderSetting horizontal = new SliderSetting("Horizontal", "Horizontal percent", 0, 0, 100, 1);
    private final SliderSetting vertical = new SliderSetting("Vertical", "Vertical percent", 0, 0, 100, 1);

    public Vec3d adjust(Vec3d incoming) {
        return switch (mode.value) {
            case "Normal" -> client.player.getVelocity();
            case "Reduce" -> incoming.multiply(.6, 1, .6);
            default -> incoming.multiply(horizontal.value / 100, vertical.value / 100, horizontal.value / 100);
        };
    }
}
