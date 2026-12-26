package io.github.sst.remake.module.impl.render;

import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;

public class FullBrightModule extends Module {
    public static boolean active;

    public FullBrightModule() {
        super("FullBright", "Helps you see in the dark.", Category.RENDER);
    }

    @Override
    public void onDisable() {
        active = false;
    }

    @Override
    public void onEnable() {
        active = true;
    }
}
