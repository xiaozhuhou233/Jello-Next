package io.github.sst.remake.module.impl.render;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;

public final class AnimationModule extends Module {
    public final SliderSetting swingSpeed = new SliderSetting("Swing Speed", "Ticks added to the six tick swing", 0, -4, 20, 1);
    public final ModeSetting swingMode = new ModeSetting("Swing Mode", "Hand swing translation", 0, "Vanilla", "Smooth");
    public final ModeSetting blockMode = new ModeSetting("Block Mode", "Sword block animation", 0,
            "Flux", "1.7", "Stella", "SideDown", "Leaked", "Styles", "Spin", "Screw", "Swang");
    public final BooleanSetting equipProgress = new BooleanSetting("Equip Progress", "Animate switching held items", true);

    public AnimationModule() {
        super("Animation", "Custom sword blocking and swing animations.", Category.RENDER);
    }

    public static AnimationModule active() {
        if (!Client.INSTANCE.started || client.player == null) return null;
        var mod = Client.INSTANCE.moduleManager.getModule(AnimationModule.class);
        return mod.enabled ? mod : null;
    }
}
