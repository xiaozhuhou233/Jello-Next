package io.github.sst.remake.module.impl.combat;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.InputEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import net.minecraft.util.math.Vec3d;

import java.util.Random;

public final class VelocityModule extends Module {
    public VelocityModule() {
        super("Velocity", "Adjusts incoming player knockback.", Category.COMBAT);
    }

    private final ModeSetting mode = new ModeSetting("Mode", "Ignore, scale, or jump-reset knockback", 0,
            "Normal", "Packet", "Reduce", "Legit");
    private final SliderSetting horizontal = new SliderSetting("Horizontal", "Horizontal percent", 0, 0, 100, 1)
            .hide(() -> !"Packet".equals(mode.value));
    private final SliderSetting vertical = new SliderSetting("Vertical", "Vertical percent", 0, 0, 100, 1)
            .hide(() -> !"Packet".equals(mode.value));
    private final SliderSetting jumpChance = new SliderSetting("Chance", "Probability (%) to jump-reset on knockback", 100.0F, 10.0F, 100.0F, 5.0F)
            .hide(() -> !"Legit".equals(mode.value));
    private final BooleanSetting onlySprinting = new BooleanSetting("Only Sprinting", "Only jump-reset while sprinting", false)
            .hide(() -> !"Legit".equals(mode.value));

    private final Random rng = new Random();
    private boolean pendingJumpReset = false;

    @Override
    public void onDisable() {
        pendingJumpReset = false;
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        pendingJumpReset = false;
    }

    public Vec3d adjust(Vec3d incoming) {
        return switch (mode.value) {
            case "Normal" -> client.player.getVelocity();
            case "Reduce" -> incoming.multiply(.6, 1, .6);
            case "Legit" -> {
                if (client != null && client.player != null
                        && (!onlySprinting.value || client.player.isSprinting())
                        && shouldTriggerJumpReset(
                                client.player.isOnGround(),
                                client.player.isTouchingWater(),
                                client.player.isInLava(),
                                client.player.isClimbing(),
                                incoming.y,
                                jumpChance.value,
                                rng.nextDouble())) {
                    pendingJumpReset = true;
                }
                yield incoming;
            }
            default -> incoming.multiply(horizontal.value / 100, vertical.value / 100, horizontal.value / 100);
        };
    }

    public static boolean shouldTriggerJumpReset(boolean onGround, boolean inWater, boolean inLava,
                                                 boolean climbing, double incomingY, float chancePct, double rand01) {
        if (!onGround || inWater || inLava || climbing || incomingY <= 0.0D) return false;
        return chancePct >= 100.0F || (rand01 * 100.0D < chancePct);
    }

    @Subscribe
    public void onInput(InputEvent event) {
        if (!pendingJumpReset || client == null || client.player == null) return;
        if (client.player.isOnGround()) {
            event.jumping = true;
        }
        pendingJumpReset = false;
    }
}
