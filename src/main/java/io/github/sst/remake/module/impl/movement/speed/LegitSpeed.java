package io.github.sst.remake.module.impl.movement.speed;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.MotionEvent;
import io.github.sst.remake.module.SubModule;
import io.github.sst.remake.util.game.player.MovementUtils;

public class LegitSpeed extends SubModule {
    public LegitSpeed() {
        super("Legit");
    }

    @Override
    public void onDisable() {
        client.options.sprintKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
    }

    @Subscribe
    public void onMotion(MotionEvent event) {
        client.options.sprintKey.setPressed(MovementUtils.isMoving());
        client.options.jumpKey.setPressed(MovementUtils.isMoving());
    }
}