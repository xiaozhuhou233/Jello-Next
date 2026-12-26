package io.github.sst.remake.module.impl.movement;

import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.*;

public final class KeepSprintModule extends Module {
    public KeepSprintModule() {
        super("KeepSprint", "Preserves sprint momentum after a hit.", Category.MOVEMENT);
    }

    public final SliderSetting motion = new SliderSetting("Motion", "Fraction of lost speed to restore", 1, 0, 1, .1f);
}
