package io.github.sst.remake.module.impl.combat;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.*;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.*;
import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.module.impl.movement.*;
import net.minecraft.client.option.Perspective;

public final class TargetStrafeModule extends Module {
    public TargetStrafeModule() {
        super("TargetStrafe", "Moves around the current KillAura target.", Category.COMBAT);
    }

    private final ModeSetting mode = new ModeSetting("Mode", "Path around target", 0, "Adaptive", "Behind");
    private final SliderSetting distance = new SliderSetting("Distance", "Radius in blocks", 2, .5f, 4.5f, .1f);
    private final SliderSetting points = new SliderSetting("Points", "Steps around a circle", 12, 3, 16, 1);
    private final BooleanSetting space = new BooleanSetting("Require space key", "Only while holding jump", false);
    private final BooleanSetting speedCheck = new BooleanSetting("Speed Check", "Only strafe while Speed is enabled", false);
    private final BooleanSetting thirdPerson = new BooleanSetting("Auto 3rd Person", "Switch perspective while active", false);
    private int direction = 1;
    private boolean changedView, collided;

    public boolean active() {
        var manager = Client.INSTANCE.moduleManager;
        var aura = manager.getModule(KillAuraModule.class);
        return enabled && client.player != null && !client.player.hasVehicle() && client.currentScreen == null
                && aura.enabled && aura.target != null && aura.target.isAlive()
                && !manager.isBridgeActive()
                && (!speedCheck.value || manager.getModule(SpeedModule.class).enabled)
                && (!space.value || client.options.jumpKey.isPressed());
    }

    @Subscribe(priority = Priority.LOWEST)
    public void move(MoveEvent event) {
        if (!active()) { resetView(); return; }
        var p = client.player;
        var target = Client.INSTANCE.moduleManager.getModule(KillAuraModule.class).target;
        if (thirdPerson.value && !changedView && client.options.getPerspective() == Perspective.FIRST_PERSON) {
            client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
            changedView = true;
        } else if (!thirdPerson.value) resetView();
        if (client.options.leftKey.isPressed()) direction = 1;
        else if (client.options.rightKey.isPressed()) direction = -1;
        if (p.horizontalCollision && !collided) direction = -direction;
        collided = p.horizontalCollision;

        double angle = mode.value.equals("Behind") ? Math.toRadians(target.getYaw() - 90)
                : Math.atan2(p.getZ() - target.getZ(), p.getX() - target.getX()) + direction * 2 * Math.PI / points.value;
        double dx = target.getX() + Math.cos(angle) * distance.value - p.getX();
        double dz = target.getZ() + Math.sin(angle) * distance.value - p.getZ();
        double length = Math.hypot(dx, dz);
        double scale = Math.min(1, Math.hypot(event.getX(), event.getZ()) / Math.max(.001, length));
        double x = dx * scale, z = dz * scale;
        if (!Client.INSTANCE.moduleManager.getModule(FlyModule.class).enabled &&
                client.world.isSpaceEmpty(p, p.getBoundingBox().offset(x, 0, z).stretch(0, -3, 0))) {
            direction = -direction;
            event.setX(0);
            event.setZ(0);
            return;
        }
        event.setX(x);
        event.setZ(z);
    }

    @Subscribe public void onWorld(LoadWorldEvent e) { resetView(); }
    @Override public void onDisable() { resetView(); }
    private void resetView() {
        if (changedView && client.options.getPerspective() == Perspective.THIRD_PERSON_BACK)
            client.options.setPerspective(Perspective.FIRST_PERSON);
        changedView = collided = false;
    }
}
