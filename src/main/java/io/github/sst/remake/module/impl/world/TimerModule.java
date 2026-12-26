package io.github.sst.remake.module.impl.world;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.system.io.MouseUtils;

@SuppressWarnings("unused")
public class TimerModule extends Module {
    public final SliderSetting gameSpeed = new SliderSetting("Game speed", "Timer value", 1.0f, 0.1f, 10.0f, 0.05f);
    public final BooleanSetting onlyMouse4 = new BooleanSetting("Timer on Mouse4", "Only apply Timer while a mouse side button (Mouse4/Mouse5) is held", false);

    private boolean timerModified;

    public TimerModule() {
        super("Timer", "Alter the game speed.", Category.WORLD);
    }

    public boolean isTimerActive() {
        return enabled && (!onlyMouse4.value || MouseUtils.isSideButtonDown());
    }

    @Override
    public void onDisable() {
        if (timerModified || !onlyMouse4.value) {
            setTimer(1.0f);
            timerModified = false;
        }
    }

    @Subscribe
    public void onWorld(LoadWorldEvent event) {
        if (timerModified) {
            setTimer(1.0f);
            timerModified = false;
        }
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        if (event.isPost()) return;
        applyTimerState();
    }

    @Subscribe
    public void onRender(RenderClient2DEvent event) {
        applyTimerState();
    }

    private void applyTimerState() {
        if (client.player == null) return;
        if (isTimerActive()) {
            setTimer(gameSpeed.value);
            timerModified = true;
        } else if (timerModified) {
            setTimer(1.0f);
            timerModified = false;
        }
    }
}