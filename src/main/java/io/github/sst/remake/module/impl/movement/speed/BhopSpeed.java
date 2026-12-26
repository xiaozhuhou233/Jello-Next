package io.github.sst.remake.module.impl.movement.speed;

import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.player.JumpEvent;
import io.github.sst.remake.event.impl.game.player.MoveEvent;
import io.github.sst.remake.module.SubModule;
import io.github.sst.remake.module.impl.movement.SpeedModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.util.math.Vec3d;

/**
 * Staged bunny-hop speed sub-mode with smooth strafe direction control and turn slowdown.
 */
public final class BhopSpeed extends SubModule {
    private final SliderSetting bhopSpeed = new SliderSetting(
            "Bhop Speed", "Custom speed multiplier for Bhop movement", 1.0f, 0.2f, 3.0f, 0.05f);
    private final SliderSetting turnSlowdown = new SliderSetting(
            "Turn Slowdown", "Slowdown factor when making sharp turns (>45 deg)", 0.0f, 0.0f, 1.0f, 0.05f);
    private final BooleanSetting damageBoost = new BooleanSetting(
            "Damage Boost", "Boost horizontal speed on damage (hurtTime == 1)", false);
    private final SliderSetting damageBoostMultiplier = new SliderSetting(
            "Damage Boost Speed", "Horizontal speed multiplier on damage boost", 2.0f, 1.0f, 3.0f, 0.1f)
            .hide(() -> !damageBoost.value);

    private double lastDistance;
    private double moveSpeed;
    private double baseSpeed;
    private int bhopStage;
    private int jumpGrace;
    private float lastYaw;

    public BhopSpeed() {
        super("Bhop");
    }

    @Override
    public SpeedModule getParent() {
        return (SpeedModule) super.getParent();
    }

    @Override
    public void onEnable() {
        if (client.player == null) return;
        lastDistance = 0.0D;
        moveSpeed = 0.0D;
        baseSpeed = getBaseSpeed();
        bhopStage = 0;
        jumpGrace = 0;
        lastYaw = client.player.getYaw();
    }

    @Override
    public void onDisable() {
        moveSpeed = 0.0D;
        bhopStage = 0;
        jumpGrace = 0;
    }

    @Subscribe
    public void onJump(JumpEvent event) {
        if (event.entity != client.player) return;
        jumpGrace = 4;
        if (isPlayerMoving()) {
            event.cancel();
        }
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        if (event.isPost() || client.player == null) return;
        var p = client.player;
        lastDistance = Math.hypot(p.getX() - p.lastX, p.getZ() - p.lastZ);
        baseSpeed = getBaseSpeed();
    }

    @Subscribe(priority = Priority.HIGH)
    public void onMove(MoveEvent event) {
        var p = client.player;
        if (p == null || client.world == null) return;

        if (jumpGrace > 0) {
            jumpGrace--;
        }

        double hopY = 0.4015F;

        if (p.isOnGround()) {
            bhopStage = 2;
        }

        boolean staged = false;
        switch (bhopStage) {
            case 1 -> {
                if (isPlayerMoving()) {
                    moveSpeed = 1.35D * baseSpeed - 0.01D;
                }
                staged = true;
            }
            case 2 -> {
                if ((p.isOnGround() || p.verticalCollision) && isPlayerMoving()) {
                    event.setY(hopY);
                    Vec3d vel = p.getVelocity();
                    p.setVelocity(vel.x, hopY, vel.z);
                    jumpGrace = 4;
                    moveSpeed = baseSpeed * 2.149D;
                }
                staged = true;
            }
            case 3 -> {
                double d2 = 0.66D * (lastDistance - baseSpeed);
                moveSpeed = lastDistance - d2;
                staged = true;
            }
            default -> {
            }
        }

        if (!staged) {
            if (!client.world.isSpaceEmpty(p, p.getBoundingBox().offset(0.0D, p.getVelocity().y, 0.0D))
                    || p.isOnGround()) {
                bhopStage = 1;
            }
            if (jumpGrace > 0) {
                moveSpeed = Math.max(moveSpeed, lastDistance);
            } else {
                moveSpeed = lastDistance - lastDistance / 159.0D;
            }
        }

        bhopStage++;
        moveSpeed = Math.max(moveSpeed, baseSpeed);
        if (damageBoost.value && p.hurtTime == 1 && isPlayerMoving()) {
            double currentHorizontal = Math.hypot(p.getVelocity().x, p.getVelocity().z);
            moveSpeed = Math.max(moveSpeed, currentHorizontal) * damageBoostMultiplier.value;
        }
        applyDirection(event, moveSpeed * 0.985D);
    }

    private void applyDirection(MoveEvent event, double value) {
        var p = client.player;
        float forward = p.input.getMovementInput().y;
        float strafe = p.input.getMovementInput().x;

        if (forward == 0.0F && strafe == 0.0F) {
            event.setX(0.0D);
            event.setZ(0.0D);
            p.setVelocity(0.0D, p.getVelocity().y, 0.0D);
            return;
        }

        double divisor = forward == 0.0F ? 90.0D : (forward < 0.0F ? -45.0D : 45.0D);
        float yaw = p.getYaw() + (forward < 0.0F ? 180.0F : 0.0F);

        if (strafe < 0.0F) {
            yaw += (float) divisor;
        } else if (strafe > 0.0F) {
            yaw -= (float) divisor;
        }

        double speedValue = value;
        if (turnSlowdown.value > 0.0F && Math.abs(yaw - lastYaw) > 45.0F) {
            speedValue = 0.25D - 0.0015D * (turnSlowdown.value * 100.0D);
        }

        double rad = Math.toRadians(yaw);
        double x = -Math.sin(rad) * speedValue;
        double z = Math.cos(rad) * speedValue;

        event.setX(x);
        event.setZ(z);
        p.setVelocity(x, p.getVelocity().y, z);
        lastYaw = yaw;
    }

    private double getBaseSpeed() {
        var p = client.player;
        if (p == null) return 0.0D;

        double value = p.isSprinting() ? 0.28700000047683716D : 0.22300000488758087D;
        StatusEffectInstance speedEffect = p.getStatusEffect(StatusEffects.SPEED);
        if (speedEffect != null) {
            StatusEffectInstance slowEffect = p.getStatusEffect(StatusEffects.SLOWNESS);
            int amplifier = (speedEffect.getAmplifier() + 1)
                    - (slowEffect != null ? slowEffect.getAmplifier() + 1 : 0);
            value *= 1.0D + 0.2D * amplifier;
        }

        if (p.isTouchingWater()) {
            value *= 0.52D;
        }
        if (p.isSneaking()) {
            value *= 0.6D;
        }
        return value * bhopSpeed.value;
    }

    private boolean isPlayerMoving() {
        var p = client.player;
        if (p == null || p.input == null) return false;
        var mv = p.input.getMovementInput();
        return mv.x != 0.0F || mv.y != 0.0F;
    }
}
