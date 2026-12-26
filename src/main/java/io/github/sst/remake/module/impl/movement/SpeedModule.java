package io.github.sst.remake.module.impl.movement;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.player.MoveEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.gui.screen.notifications.Notification;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.movement.speed.BhopSpeed;
import io.github.sst.remake.module.impl.movement.speed.LegitSpeed;
import io.github.sst.remake.module.impl.movement.speed.RewoundSpeed;
import io.github.sst.remake.module.impl.world.TimerModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.setting.impl.SubModuleSetting;
import io.github.sst.remake.util.system.io.MouseUtils;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;

public class SpeedModule extends Module {
    public static int tickCounter = 0;

    private final SubModuleSetting mode = new SubModuleSetting("Mode", "Speed mode", new LegitSpeed(), new RewoundSpeed(), new BhopSpeed());
    private final BooleanSetting lagbackChecker = new BooleanSetting("Lagback checker", "Disable speed when you get lagbacked", true);

    /* GameSpeed timer + Mouse4/Mouse5 side-button trigger */
    public final BooleanSetting gameSpeed = new BooleanSetting("GameSpeed", "Alter the game timer while Speed is active", false);
    public final SliderSetting gameSpeedValue = new SliderSetting("GameSpeed Value", "Game timer multiplier", 1.0f, 0.1f, 5.0f, 0.05f)
            .hide(() -> !gameSpeed.value);
    public final BooleanSetting gameSpeedMouse4 = new BooleanSetting("GameSpeed on Mouse4", "Only apply GameSpeed while a mouse side button (Mouse4/Mouse5) is held", false)
            .hide(() -> !gameSpeed.value);

    private boolean timerModified;

    public SpeedModule() {
        super("Speed", "Allows you to go faster.", Category.MOVEMENT);
    }

    public boolean isGameSpeedActive() {
        return enabled
                && gameSpeed.value
                && Math.abs(gameSpeedValue.value - 1.0f) > 0.001f
                && (!gameSpeedMouse4.value || MouseUtils.isSideButtonDown());
    }

    @Override
    public void onEnable() {
        tickCounter = 0;
        FlyModule fly = Client.INSTANCE.moduleManager.getModule(FlyModule.class);
        if (fly != null && fly.enabled) {
            fly.setEnabled(false);
        }
    }

    @Override
    public void onDisable() {
        resetSpeedTimer();
    }

    @Subscribe
    public void onWorld(LoadWorldEvent event) {
        resetSpeedTimer();
    }

    @Subscribe
    public void onReceivePacket(ReceivePacketEvent event) {
        if (event.packet instanceof PlayerPositionLookS2CPacket && client.player != null) {
            tickCounter = 0;
            if (this.lagbackChecker.value && this.enabled) {
                Client.INSTANCE.notificationProcessor.send(new Notification("Speed", "Disabled speed due to lagback."));
                this.toggle();
            }
        }
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        if (event.isPost()) return;
        tickCounter++;
        applySpeedTimer();
    }

    @Subscribe(priority = Priority.LOW)
    public void onMove(MoveEvent event) {
        applySpeedTimer();
    }

    @Subscribe
    public void onRender(RenderClient2DEvent event) {
        applySpeedTimer();
    }

    private void applySpeedTimer() {
        if (client.player == null) return;
        TimerModule timerMod = Client.INSTANCE.moduleManager.getModule(TimerModule.class);
        if (timerMod != null && timerMod.isTimerActive()) {
            timerModified = false;
            return;
        }
        BlockFlyModule blockFly = Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class);
        if (blockFly != null && blockFly.isScaffoldTimerActive()) {
            timerModified = false;
            return;
        }

        if (isGameSpeedActive()) {
            setTimer(gameSpeedValue.value);
            timerModified = true;
        } else if (timerModified) {
            setTimer(1.0f);
            timerModified = false;
        }
    }

    private void resetSpeedTimer() {
        if (!timerModified) return;
        timerModified = false;
        TimerModule timerMod = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(TimerModule.class) : null;
        BlockFlyModule blockFly = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class) : null;
        if ((timerMod == null || !timerMod.isTimerActive()) && (blockFly == null || !blockFly.isScaffoldTimerActive())) {
            setTimer(1.0f);
        }
    }
}