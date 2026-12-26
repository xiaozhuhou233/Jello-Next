package io.github.sst.remake.module.impl.movement;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.*;

public final class NoSlowDownModule extends Module {
    public NoSlowDownModule() {
        super("NoSlowDown", "Keeps movement speed while using items.", Category.MOVEMENT);
    }

    private final BooleanSetting keepSprint = new BooleanSetting("Keep Sprint", "Allow sprinting while using an item", true);

    public static boolean active(boolean sprintCheck) {
        if (!Client.INSTANCE.started || client.player == null || client.player.hasVehicle()) return false;
        var module = Client.INSTANCE.moduleManager.getModule(NoSlowDownModule.class);
        return module.enabled && (!sprintCheck || module.keepSprint.value);
    }
}
