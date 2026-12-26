package io.github.sst.remake.module.impl.combat;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.MotionEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.movement.FlyModule;
import io.github.sst.remake.module.impl.movement.SpeedModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.math.timer.BasicTimer;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.math.BlockPos;

import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Criticals module supporting Packet, AACv4, NoGround, and Jump modes.
 */
public final class CriticalsModule extends Module {
    public CriticalsModule() {
        super("Criticals", "Times melee hits for critical damage.", Category.COMBAT);
    }

    private final ModeSetting mode = new ModeSetting("Mode", "Criticals mode", 0,
            "Packet", "AACv4", "NoGround", "Jump");
    private final ModeSetting packetMode = new ModeSetting("Packet Mode", "Packet Y offsets", 0,
            "Minus", "Drop", "Offest", "Old", "Hover", "Rise", "Abuse1", "Abuse2")
            .hide(() -> !mode.value.equals("Packet"));
    private final SliderSetting hurtTime = new SliderSetting("Hurt Time", "Maximum target hurt time to crit", 15, 1, 20, 1)
            .hide(() -> !mode.value.equals("Packet"));
    private final SliderSetting delay = new SliderSetting("Delay", "Delay between packet crits in milliseconds", 100, 50, 800, 10)
            .hide(() -> !mode.value.equals("Packet"));
    private final SliderSetting stepTick = new SliderSetting("Step Timer", "Step timer in milliseconds", 100, 50, 500, 10)
            .hide(() -> !mode.value.equals("Packet"));
    private final SliderSetting editValue = new SliderSetting("Edit Value", "Pre-fall Y offset", 0.0625f, -0.0725f, 0.0725f, 0.0025f)
            .hide(() -> !mode.value.equals("Packet"));
    private final BooleanSetting notification = new BooleanSetting("Notification", "Chat message on packet crit", false)
            .hide(() -> !mode.value.equals("Packet"));
    private final BooleanSetting preFall = new BooleanSetting("Pre-FDistance", "Send an extra ground packet before offsets", false)
            .hide(() -> !mode.value.equals("Packet"));
    private final BooleanSetting keepPacket = new BooleanSetting("Keep Packet", "Repeat the first two offsets", false)
            .hide(() -> !mode.value.equals("Packet"));

    private final Random random = new Random();
    private final BasicTimer stepTimer = new BasicTimer();
    private final BasicTimer critTimer = new BasicTimer();
    public static boolean isReadyToCritical = false;

    private static final double[] Y1 = {
            0.104080378093037, 0.105454222033912, 0.102888018147468, 0.099634532004642
    };

    @Override
    public void onEnable() {
        stepTimer.reset();
        critTimer.reset();
        isReadyToCritical = false;
    }

    @Override
    public void onDisable() {
        isReadyToCritical = false;
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        stepTimer.reset();
        isReadyToCritical = false;
    }

    /**
     * Called from the interaction manager before every attack packet, mirroring
     * Attack event handler (Jump and AACv4 modes).
     */
    public void onAttack(Entity target) {
        if (!enabled) return;
        var p = client.player;
        if (p == null || client.world == null) return;

        if (!p.isOnGround() || p.isClimbing() || p.isTouchingWater() || p.isInLava()
                || !(target instanceof LivingEntity) || p.hasVehicle()) {
            return;
        }

        if (mode.value.equals("Jump")) {
            p.jump();
        } else if (mode.value.equals("AACv4")) {
            double x = p.getX();
            double y = p.getY();
            double z = p.getZ();
            sendPositionPacket(x, y + 0.0000000000000036D, z, false);
            sendPositionPacket(x, y, z, false);
        }
    }

    /**
     * Called from KillAura before attacking to trigger packet/position criticals.
     */
    public void doCrit(Entity targetEntity) {
        if (!enabled || !(targetEntity instanceof LivingEntity target)) return;
        var p = client.player;
        if (p == null || client.world == null) return;

        var input = p.input.getMovementInput();
        boolean moving = input.x != 0.0F || input.y != 0.0F;

        double[] packet = new double[]{
                0.051 * Y1[random.nextInt(Y1.length)] + ThreadLocalRandom.current().nextDouble(0.005),
                (!moving ? 0.001 : ThreadLocalRandom.current().nextDouble(0.0003, 0.0005)) + ThreadLocalRandom.current().nextDouble(0.0001),
                0.031 * Y1[random.nextInt(Y1.length)] + ThreadLocalRandom.current().nextDouble(0.001),
                (!moving ? 0.008 : ThreadLocalRandom.current().nextDouble(0.0001, 0.0007)) + ThreadLocalRandom.current().nextDouble(0.0001)};

        double[] hover = new double[]{
                -0.0091165721 * Y1[random.nextInt(Y1.length)] * 10,
                0.0679999 + p.age % 0.0215,
                0.0176063469198817 * Y1[random.nextInt(Y1.length)] * 10};

        double[] edit = new double[]{
                0,
                0.075 + ThreadLocalRandom.current().nextDouble(0.008) * (random.nextBoolean() ? 0.98 : 0.99) + p.age % 0.0215 * 0.94,
                (random.nextBoolean() ? 0.01063469198817 : 0.013999999) * (random.nextBoolean() ? 0.98 : 0.99) * Y1[random.nextInt(Y1.length)] * 10};

        double[] test = new double[]{
                0.06 + ThreadLocalRandom.current().nextDouble(0.0001),
                (0.06 + ThreadLocalRandom.current().nextDouble(0.0001)) / 2,
                (0.06 + ThreadLocalRandom.current().nextDouble(0.0001)) / 4,
                ThreadLocalRandom.current().nextDouble(1.5E-4, 1.63166800276E-4)};

        double[] old = new double[]{
                0,
                -0.0075,
                (moving ? 0.00045 : 0.0055) + ThreadLocalRandom.current().nextDouble(0.0001)};

        double[] offest = new double[]{
                -ThreadLocalRandom.current().nextDouble(1.5E-4, 1.63166800276E-4),
                0.011 * Y1[random.nextInt(Y1.length)] + ThreadLocalRandom.current().nextDouble(0.005),
                0.001 + ThreadLocalRandom.current().nextDouble(0.0001),
                1.0E-4,
                (!moving ? 2.0E-3 : ThreadLocalRandom.current().nextDouble(5.0E-4, 8.0E-4)) + ThreadLocalRandom.current().nextDouble(1.0E-5)};

        double[] morgan = new double[]{
                0.00124 + ThreadLocalRandom.current().nextDouble(1.0E-4, 9.0E-4),
                moving ? 8.5E-4 : 0.005 + ThreadLocalRandom.current().nextDouble(0.0001)};

        double[] morganFork = new double[]{
                0.012 + ThreadLocalRandom.current().nextDouble(1.0E-4, 9.0E-4),
                (moving ? 8.5E-4 : 0.005) + ThreadLocalRandom.current().nextDouble(0.001)};

        if (keepPacket.value) {
            double i1 = 0.0319 * Y1[random.nextInt(Y1.length)] + ThreadLocalRandom.current().nextDouble(0.005);
            double i2 = (!moving ? 0.008 : ThreadLocalRandom.current().nextDouble(0.0001, 0.0007)) + ThreadLocalRandom.current().nextDouble(0.0001);
            packet = new double[]{i1, i2, i1, i2};
        }

        boolean allDisabled = !Client.INSTANCE.moduleManager.getModule(SpeedModule.class).enabled
                && !Client.INSTANCE.moduleManager.getModule(FlyModule.class).enabled
                && !Client.INSTANCE.moduleManager.isBridgeActive();

        isReadyToCritical = !isReadyToCritical
                && target.hurtTime <= hurtTime.value.intValue()
                && p.isOnGround()
                && !inLiquid(p)
                && allDisabled;

        if (!critTimer.hasElapsed(delay.value.longValue())
                || (!stepTimer.hasElapsed(stepTick.value.longValue()) && isReadyToCritical)) {
            isReadyToCritical = false;
        }

        if (isReadyToCritical) {
            double[] offsets = null;
            if (mode.value.equals("Packet")) {
                switch (packetMode.value) {
                    case "Minus" -> offsets = packet;
                    case "Hover" -> offsets = hover;
                    case "Rise" -> offsets = edit;
                    case "Drop" -> offsets = test;
                    case "Old" -> offsets = old;
                    case "Offest" -> offsets = offest;
                    case "Abuse1" -> offsets = morgan;
                    case "Abuse2" -> offsets = morganFork;
                    default -> {
                    }
                }
            }

            if (offsets != null) {
                // Check for a solid block collision one block above the player.
                if (!client.world.isSpaceEmpty(p, p.getBoundingBox().offset(0.0D, 1.0D, 0.0D))) {
                    p.jump();
                } else {
                    double x = p.getX();
                    double y = p.getY();
                    double z = p.getZ();
                    if (preFall.value) {
                        sendPositionPacket(x, y + editValue.value.doubleValue(), z, true);
                    }
                    for (double offset : offsets) {
                        sendPositionPacket(x, y + offset, z, false);
                    }
                }
            }

            if (notification.value) {
                addChatMessage("Crit: " + randomNumber(-9999, 9999));
            }

            critTimer.reset();
        }
    }

    @Subscribe
    public void onMotion(MotionEvent event) {
        if (!enabled || !event.isPre()) return;
        var p = client.player;
        if (p == null || client.world == null) return;

        if (mode.value.equals("NoGround")) {
            event.onGround = false;
            return;
        }

        if (!mode.value.equals("Packet")) return;
        if (!p.isOnGround() || !isReallyOnGround(p) || inLiquid(p)) return;

        BlockPos belowPos = BlockPos.ofFloored(p.getX(), p.getY() - 1.0D, p.getZ());
        if (!client.world.getBlockState(belowPos).isSolidBlock(client.world, belowPos)) return;

        SpeedModule speed = Client.INSTANCE.moduleManager.getModule(SpeedModule.class);
        KillAuraModule aura = Client.INSTANCE.moduleManager.getModule(KillAuraModule.class);
        if (speed == null || !speed.enabled || aura == null || !aura.enabled) return;
        if (!(aura.target instanceof LivingEntity target)) return;

        switch (target.hurtTime) {
            case 20 -> {
                event.onGround = false;
                event.y = p.getY() + ThreadLocalRandom.current().nextDouble(0.0099, 0.011921599284565);
            }
            case 17, 19 -> {
                event.onGround = false;
                event.y = p.getY() + ThreadLocalRandom.current().nextDouble(1.5E-4, 1.63166800276E-4);
            }
            case 18 -> {
                event.onGround = false;
                event.y = p.getY() + ThreadLocalRandom.current().nextDouble(0.0019, 0.0091921599284565);
            }
        }
    }

    private void sendPositionPacket(double x, double y, double z, boolean onGround) {
        var p = client.player;
        if (p == null || client.getNetworkHandler() == null) return;
        client.getNetworkHandler().sendPacket(
                new PlayerMoveC2SPacket.PositionAndOnGround(x, y, z, onGround, p.horizontalCollision));
    }

    private boolean isReallyOnGround(LivingEntity p) {
        double minY = p.getBoundingBox().minY - 0.01D;
        BlockPos pos = BlockPos.ofFloored(p.getX(), minY, p.getZ());
        BlockState state = client.world.getBlockState(pos);
        return p.isOnGround() && !state.isAir() && state.getFluidState().isEmpty();
    }

    private boolean inLiquid(LivingEntity p) {
        return p.isTouchingWater() || p.isInLava();
    }

    private static int randomNumber(int max, int min) {
        return (int) (Math.random() * (double) (max - min)) + min;
    }
}
