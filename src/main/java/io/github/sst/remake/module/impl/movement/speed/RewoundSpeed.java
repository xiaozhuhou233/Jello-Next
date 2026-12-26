package io.github.sst.remake.module.impl.movement.speed;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.player.JumpEvent;
import io.github.sst.remake.event.impl.game.player.MotionEvent;
import io.github.sst.remake.event.impl.game.player.MoveEvent;
import io.github.sst.remake.event.impl.game.render.RenderLevelEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.SubModule;
import io.github.sst.remake.module.impl.combat.KillAuraModule;
import io.github.sst.remake.module.impl.movement.BlockFlyModule;
import io.github.sst.remake.module.impl.movement.SpeedModule;
import io.github.sst.remake.module.impl.world.TimerModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.game.player.MovementUtils;
import io.github.sst.remake.util.game.world.WorldUtils;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.Box;

public class RewoundSpeed extends SubModule {
    private final SliderSetting speed = new SliderSetting("Rewound Speed", "Multiplier applied to Rewound movement speeds", 1.0F, 0.1F, 5.0F, 0.05F);
    private final BooleanSetting autoJump = new BooleanSetting("Auto jump", "Automatically jumps for you", true);
    private final BooleanSetting timerBoost = new BooleanSetting("Timer boost", "Boosts you using timer", true);
    private final BooleanSetting groundSpeed = new BooleanSetting("Ground boost", "Boosts you when on ground", true);
    private final BooleanSetting edgeJump = new BooleanSetting("Edge jump", "Automatically jumps on edges", true);

    private int airOrStepTicks;
    private double currentSpeed;
    private double lastGroundY;
    private double accumulatedFallDistance;
    private SpeedMode speedMode = SpeedMode.FULL_JUMP;

    private KillAuraModule killAuraInstance;

    public RewoundSpeed() {
        super("Rewound");
    }

    @Override
    public SpeedModule getParent() {
        return (SpeedModule) super.getParent();
    }

    @Override
    public void onEnable() {
        this.currentSpeed = getDumberSpeed();
        this.airOrStepTicks = 6;
        this.speedMode = SpeedMode.FULL_JUMP;
        this.lastGroundY = -1.0;
        this.accumulatedFallDistance = 0.0;
    }

    private boolean isExternalTimerActive() {
        TimerModule timerMod = Client.INSTANCE.moduleManager.getModule(TimerModule.class);
        if (timerMod != null && timerMod.isTimerActive()) return true;
        BlockFlyModule blockFly = Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class);
        if (blockFly != null && blockFly.isScaffoldTimerActive()) return true;
        SpeedModule parent = getParent();
        return parent != null && parent.isGameSpeedActive();
    }

    @Override
    public void onDisable() {
        if (this.speedMode == SpeedMode.LOW_HOP && client.player.getVelocity().y > 0.0 && this.airOrStepTicks == 0) {
            client.player.setVelocity(
                    client.player.getVelocity().x,
                    -MovementUtils.getJumpValue() - 1.0E-5 - 0.0625,
                    client.player.getVelocity().z
            );
        }

        if (Math.abs((double) getTimer() - 1.4123) < 0.001 && !isExternalTimerActive()) {
            setTimer(1.0f);
        }
    }

    @Subscribe(priority = Priority.LOW)
    public void onMotion(MotionEvent event) {
        if (killAuraInstance == null) {
            killAuraInstance = Client.INSTANCE.moduleManager.getModule(KillAuraModule.class);
        }

        if (client.player.isOnGround()) {
            if ((killAuraInstance.target == null) || this.speedMode != SpeedMode.LOW_HOP) {
                this.accumulatedFallDistance = 0.0;
            } else if (event.isPre()) {
                if (this.accumulatedFallDistance > 3.0) {
                    this.accumulatedFallDistance = 0.0;
                    client.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.OnGroundOnly(true, client.player.horizontalCollision));
                }

                event.onGround = false;
            }
        }
    }

    @Subscribe(priority = Priority.HIGH)
    public void onMove(MoveEvent event) {
        client.player.jumpingCooldown = 0;

        if (client.player.isOnGround()) {
            this.lastGroundY = client.player.getY();
            if (!isExternalTimerActive()) {
                setTimer(1.0f);
            }

            if (this.airOrStepTicks >= 0) {
                if ((event.getY() > 0.0 || (autoJump.value && MovementUtils.isMoving()))
                        && !inLiquid()) {
                    client.player.jump();
                    event.setY(MovementUtils.getJumpValue());
                    MovementUtils.setMotion(
                            event,
                            scaleSpeed(0.644348756324588 + (double) MovementUtils.getSpeedBoost() * 0.13) + Math.random() * 1.0E-6
                    );
                    if (timerBoost.value && !isExternalTimerActive()) {
                        setTimer(1.4123F);
                    }

                    this.airOrStepTicks = 0;
                    this.speedMode = SpeedMode.FULL_JUMP;
                } else if (MovementUtils.isMoving()
                        && groundSpeed.value
                        && !inLiquid()) {
                    client.player.jump();
                    event.setY(0.399 + (double) MovementUtils.getJumpBoost() * 0.1 + 1.0E-14);
                    MovementUtils.setMotion(
                            event,
                            scaleSpeed(0.51 + (double) MovementUtils.getSpeedBoost() * 0.098) + Math.random() * 1.0E-6
                    );
                    this.airOrStepTicks = 0;
                    if (timerBoost.value && !isExternalTimerActive()) {
                        setTimer(1.1123F);
                    }

                    this.speedMode = SpeedMode.LOW_HOP;
                } else {
                    this.accumulatedFallDistance = 0.0;
                }
            } else {
                MovementUtils.setMotion(event, scaleSpeed(0.25));
                if (this.airOrStepTicks < 0) {
                    this.airOrStepTicks++;
                }
            }
        } else if (this.airOrStepTicks >= 0) {
            double baseSpeed = MovementUtils.getSpeed();
            if (!isExternalTimerActive()) {
                setTimer(1.0f);
            }

            switch (this.speedMode) {
                case FULL_JUMP:
                    if (this.airOrStepTicks == 0) {
                        this.currentSpeed = scaleSpeed(0.3893478969348657 + (double) MovementUtils.getSpeedBoost() * 0.077) + Math.random() * 1.0E-6;
                    } else {
                        double airDecay = 0.99375 - (double) this.airOrStepTicks * 1.0E-13;
                        this.currentSpeed *= airDecay;
                    }

                    if (MovementUtils.getJumpBoost() == 0 && !Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class).enabled) {
                        this.applyAirYAdjustment(event, this.airOrStepTicks);
                    }

                    if (this.accumulatedFallDistance > 3.0) {
                        this.accumulatedFallDistance = 0.0;
                        client.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.OnGroundOnly(true, client.player.horizontalCollision));
                    }
                    break;

                case LOW_HOP:
                    if (this.airOrStepTicks == 0) {
                        double lowHopOffset = 0.399 + (double) MovementUtils.getJumpBoost() * 0.1 + 1.0E-5;
                        if (edgeJump.value
                                && !client.world.getBlockCollisions(client.player, client.player.getBoundingBox().expand(0.0, -lowHopOffset - 0.0625, 0.0)).iterator().hasNext()) {
                            this.currentSpeed = scaleSpeed(0.4103345672948576 + (double) MovementUtils.getSpeedBoost() * 0.085) + Math.random() * 1.0E-6;
                            this.lastGroundY = -1.0;
                        } else {
                            event.setY(-lowHopOffset - 0.0625);
                            this.accumulatedFallDistance = this.accumulatedFallDistance - event.getY();
                            this.currentSpeed = scaleSpeed(0.3 + (double) MovementUtils.getSpeedBoost() * 0.067) + Math.random() * 1.0E-6;
                        }
                    } else if (this.airOrStepTicks == 1 && event.getY() < 0.0) {
                        this.currentSpeed *= 0.7;
                    } else {
                        this.currentSpeed *= 0.981;
                    }
            }

            if (this.currentSpeed < baseSpeed || client.player.horizontalCollision || !MovementUtils.isMoving() || inLiquid()) {
                this.currentSpeed = baseSpeed;
            }

            MovementUtils.setMotion(event, this.currentSpeed);
            this.airOrStepTicks++;
        }
    }

    @Subscribe(priority = Priority.LOW)
    public void onJump(JumpEvent event) {
        if (autoJump.value || client.player.jumping) {
            if (this.airOrStepTicks < 0) {
                event.cancelled = true;
            }
        }
    }

    @Subscribe
    public void onReceivePacket(ReceivePacketEvent packetEvent) {
        if (packetEvent.packet instanceof PlayerPositionLookS2CPacket) {
            this.airOrStepTicks = -2;
        }
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        this.lastGroundY = -1.0;
    }

    @Subscribe
    public void onRender(RenderLevelEvent event) {
        if (!client.player.isOnGround()
                && !WorldUtils.isAboveBounds(client.player, 1.0E-4F)
                && WorldUtils.isAboveBounds(client.player, (float) (MovementUtils.getJumpValue() + 1.0E-5 + 0.0625))
                && !(this.lastGroundY < 0.0)
                && this.speedMode == SpeedMode.LOW_HOP
                && !(client.player.getY() < this.lastGroundY)) {
            client.player.setPosition(client.player.getX(), this.lastGroundY, client.player.getZ());
            client.player.lastRenderY = this.lastGroundY;
            client.player.lastY = this.lastGroundY;
        }
    }

    private void applyAirYAdjustment(MoveEvent event, int tick) {
        switch (tick) {
            case 0:
                event.setY(event.getY() * 0.985);
                break;
            case 1:
                event.setY(event.getY() * 0.98);
                break;
            case 2:
                event.setY(event.getY() * 0.967);
                break;
            case 3:
                break;
            default:
                break;
        }
    }

    private boolean inLiquid() {
        ClientWorld world = client.world;
        Box boundingBox = client.player.getBoundingBox();
        return world.containsFluid(boundingBox);
    }

    private double getDumberSpeed() {
        double baseSpeed = scaleSpeed(0.2873 + (double) MovementUtils.getSpeedBoost() * 0.057);
        if (client.player.isSneaking()) {
            baseSpeed *= 0.25;
        }

        return baseSpeed;
    }

    private double scaleSpeed(double value) {
        return value * (double) this.speed.value;
    }

    private enum SpeedMode {
        FULL_JUMP,
        LOW_HOP
    }
}