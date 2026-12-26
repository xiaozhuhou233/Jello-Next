package io.github.sst.remake.module.impl.movement;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.*;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.*;
import io.github.sst.remake.event.impl.client.InputEvent;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.storage.impl.RotationStorage;
import io.github.sst.remake.util.game.player.MovementUtils;
import io.github.sst.remake.util.game.world.BlockUtils;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.*;

public final class ScaffoldModule extends Module {
    public ScaffoldModule() {
        super("Scaffold", "Places blocks below your feet while bridging.", Category.MOVEMENT);
    }

    private final ModeSetting mode = new ModeSetting("Mode", "Bridge style", 0, "Normal", "Telly Bridge");
    private final SliderSetting tellyTick = new SliderSetting("Telly Tick", "Air ticks before placing", 1, 1, 5, 1);
    private final SliderSetting delay = new SliderSetting("Delay", "Placement interval in milliseconds", 0, 0, 200, 10);
    private final ModeSetting rotation = new ModeSetting("Rotation Mode", "Scaffold rotation style", 0, "Default", "Side", "Eye Angle", "Backward");
    private final BooleanSetting keepRotations = new BooleanSetting("Keep Rotations", "Keep scaffold rotations between placements", false);
    private final ModeSetting tower = new ModeSetting("Tower Mode", "Build straight up while jumping", 0, "None", "Vanilla");
    private final BooleanSetting down = new BooleanSetting("Downwards", "Bridge lower while sneaking", false);
    private final BooleanSetting autoJump = new BooleanSetting("Auto Jump", "Jump when moving", false);
    private final BooleanSetting sprint = new BooleanSetting("Sprint", "Sprint when moving forward", false);
    private final BooleanSetting rayCast = new BooleanSetting("Ray Cast", "Require the aimed face to be visible", false);
    private final BooleanSetting maxStack = new BooleanSetting("Max Stack", "Use the largest stack first", false);
    private final BooleanSetting noSwing = new BooleanSetting("No Swing", "Hide placement swing", false);
    private final BooleanSetting count = new BooleanSetting("Show block amount", "Show Jello block count", true);

    private final BlockCountHud blockCount = new BlockCountHud();
    private int airTicks, initialSlot = -1, selected = -1;
    private long nextPlace;
    private BlockHitResult hit;
    private float sentYaw, sentPitch;
    private double lastX, lastY, lastZ;
    private BlockFlyModule blockFly() { return Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class); }

    @Override public void onEnable() {
        blockFly().setEnabled(false);
        reset();
    }

    private void reset() {
        hit = null;
        nextPlace = airTicks = 0;
        selected = initialSlot = -1;
        if (client.player != null) {
            sentYaw = client.player.getYaw();
            sentPitch = client.player.getPitch();
            lastX = client.player.getX();
            lastY = client.player.getY();
            lastZ = client.player.getZ();
        }
    }

    @Subscribe public void onWorld(LoadWorldEvent e) { reset(); }

    @Override public void onDisable() {
        if (client.player != null && initialSlot >= 0 && client.player.getInventory().getSelectedSlot() == selected)
            client.player.getInventory().setSelectedSlot(initialSlot);
        blockCount.hide();
        reset();
    }

    private int findStack() {
        int best = -1, amount = 0;
        for (int i = 0; i < 9; i++) {
            var stack = client.player.getInventory().getStack(i);
            if (stack.getCount() > amount && BlockUtils.isPlacableBlockItem(stack.getItem())) {
                best = i;
                amount = stack.getCount();
                if (!maxStack.value) break;
            }
        }
        return best;
    }

    @Subscribe public void draw(RenderClient2DEvent e) {
        if (client.player != null) blockCount.drawCount(count.value);
    }

    @Subscribe public void input(InputEvent e) {
        if (autoJump.value && client.player != null && client.player.isOnGround() && !e.sneaking
                && (e.forward != 0 || e.strafe != 0) && findStack() >= 0) e.jumping = true;
    }

    private boolean towering() {
        return tower.value.equals("Vanilla") && client.options.jumpKey.isPressed() && !MovementUtils.isMoving();
    }

    @Subscribe public void rotate(RotateEvent e) {
        hit = null;
        var p = client.player;
        if (p == null || client.world == null || !p.isAlive() || p.hasVehicle() || p.isSpectator()
                || client.currentScreen != null || p.isUsingItem() || findStack() < 0) {
            return;
        }
        airTicks = p.isOnGround() ? 0 : airTicks + 1;
        int y = p.getBlockY() - 1;
        if (down.value && client.options.sneakKey.isPressed()) y--;
        if (mode.value.equals("Telly Bridge") && airTicks < tellyTick.value && MovementUtils.isMoving()) return;

        BlockPos goal = new BlockPos(p.getBlockX(), y, p.getBlockZ());
        // Target selection uses BridgePlanner; apply the configured scaffold rotation style.
        var plan = client.world.getBlockState(goal).isReplaceable()
                ? new BridgePlanner("Normal", .1f, rayCast.value).plan(goal) : null;

        float[] rotations = null;
        String rotationMode = rotation.value;

        if (keepRotations.value) {
            if (rotationMode.equals("Default")) {
                float[] base = rotationTo(lastX, lastY, lastZ, p.getX(), p.getY() + p.getEyeHeight(p.getPose()), p.getZ());
                rotations = new float[]{base[0], 77.0f};
                e.set(base[0], 77.0f);
                sentYaw = base[0];
                sentPitch = 77.0f;
            } else if (rotationMode.equals("Eye Angle")) {
                float pitch = 85.0f + (float) (Math.random() * 2.0);
                e.set(p.getYaw(), pitch);
                sentYaw = p.getYaw();
                sentPitch = pitch;
            } else {
                e.set(sentYaw, sentPitch);
            }
        }

        if (plan != null) {
            hit = plan.hit();
            BlockPos support = hit.getBlockPos();
            Direction face = hit.getSide();

            if (rotationMode.equals("Side")) {
                Vec3d aim = getAimPoint(support, face);
                rotations = rotationTo(p.getX(), p.getY() + p.getEyeHeight(p.getPose()), p.getZ(), aim.x, aim.y, aim.z);
            } else if (rotationMode.equals("Backward")) {
                rotations = backwardRotations(support, face);
            }

            if (rotations != null) {
                float pitch = rotations[1];
                float delta = MathHelper.wrapDegrees(rotations[0] - p.getYaw());
                float yaw = p.getYaw() + delta;
                e.set(yaw, pitch);
                sentYaw = yaw;
                sentPitch = pitch;
            }
        }

        lastX = p.getX();
        lastY = p.getY();
        lastZ = p.getZ();
    }

    private static float[] rotationTo(double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        double dX = toX - fromX;
        double dY = toY - fromY;
        double dZ = toZ - fromZ;
        double dist = Math.hypot(dX, dZ);
        float yaw = (float) (Math.atan2(dZ, dX) * 180.0D / Math.PI) - 90.0F;
        float pitch = (float) -(Math.atan2(dY, dist) * 180.0D / Math.PI);
        return new float[]{MathHelper.wrapDegrees(yaw), MathHelper.wrapDegrees(pitch)};
    }

    private static Vec3d getAimPoint(BlockPos pos, Direction facing) {
        return pos.toCenterPos().add(Vec3d.of(facing.getVector()).multiply(0.5D));
    }

    private static float[] backwardRotations(BlockPos pos, Direction facing) {
        double x = 0.0D, y = 0.0D, z = 0.0D;
        switch (facing) {
            case UP -> {
                x = 0.5D;
                y = 1.0D;
                z = 0.5D;
            }
            case NORTH -> {
                x = 0.5D;
                y = 0.9D;
                z = 1.0D;
            }
            case SOUTH -> {
                x = 0.5D;
                y = 0.9D;
                z = 0.0D;
            }
            case WEST -> {
                x = 1.0D;
                y = 0.9D;
                z = 0.5D;
            }
            case EAST -> {
                x = 0.0D;
                y = 0.9D;
                z = 0.5D;
            }
            default -> {
            }
        }

        var p = client.player;
        double dX = pos.getX() + x - p.getX();
        double dY = pos.getY() + y - (p.getY() + p.getEyeHeight(p.getPose()));
        double dZ = pos.getZ() + z - p.getZ();
        return new float[]{
                (float) (Math.atan2(dZ, dX) * 180.0D / Math.PI) - 90.0F,
                (float) -(Math.atan2(dY, Math.sqrt(dX * dX + dZ * dZ)) * 180.0D / Math.PI)
        };
    }

    @Subscribe public void tick(ClientPlayerTickEvent e) {
        if (e.isPost() || client.player == null || client.world == null || client.interactionManager == null) return;
        var p = client.player;
        blockCount.update();
        if (client.currentScreen != null || p.isSpectator() || p.hasVehicle() || p.isUsingItem()) return;
        int slot = findStack();
        if (slot < 0) return;
        if (!Client.INSTANCE.moduleManager.getModule(SprintModule.class).enabled) {
            if (!sprint.value) p.setSprinting(false);
            else if (p.input.getMovementInput().y > 0 && !p.isSneaking()) p.setSprinting(true);
        }
        if (towering()) {
            var v = p.getVelocity();
            p.setVelocity(v.x, .42, v.z);
        }
        if (hit == null || System.nanoTime() < nextPlace) return;
        BlockPos cell = hit.getBlockPos().offset(hit.getSide());
        if (!client.world.getBlockState(cell).isReplaceable() || p.getBoundingBox().intersects(new Box(cell))
                || client.world.getBlockState(hit.getBlockPos()).isReplaceable()) return;
        var ray = BridgePlanner.trace(RotationStorage.yaw, RotationStorage.pitch);
        if (BridgePlanner.matches(ray, hit.getBlockPos(), hit.getSide())) hit = ray;
        else if (rayCast.value) return;
        if (initialSlot < 0) initialSlot = p.getInventory().getSelectedSlot();
        p.getInventory().setSelectedSlot(selected = slot);
        if (client.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit).isAccepted()) {
            if (!noSwing.value) p.swingHand(Hand.MAIN_HAND);
            nextPlace = System.nanoTime() + delay.value.longValue() * 1_000_000;
        }
        hit = null;
    }
}
