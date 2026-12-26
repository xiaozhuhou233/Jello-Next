package io.github.sst.remake.module.impl.movement;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.player.MotionEvent;
import io.github.sst.remake.event.impl.game.player.MoveEvent;
import io.github.sst.remake.gui.screen.notifications.Notification;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.world.TimerModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.game.net.PacketUtils;
import io.github.sst.remake.util.game.player.MovementUtils;
import io.github.sst.remake.util.math.timer.BasicTimer;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/**
 * Flight module supporting Vanilla, Hypixel, BlocksMC, Float, OldNCP, Motion, Boat,
 * Old Watchdog, and LongJump Bow modes.
 */
public final class FlyModule extends Module {
    public FlyModule() {
        super("Fly", "Free horizontal and vertical flight.", Category.MOVEMENT);
    }

    private final ModeSetting mode = new ModeSetting("Mode", "Flight mode", 0,
            "Vanilla", "Hypixel", "BlocksMC", "Float", "OldNCP", "Motion", "Boat", "Old Watchdog", "LongJump Bow");

    private final BooleanSetting lagbackCheck = new BooleanSetting("Lagback Check", "Disable Fly when the server teleports you back", true);
    private final BooleanSetting speedDisplay = new BooleanSetting("Speed Display", "Show current speed in blocks per second", true);
    private final SliderSetting vanillaSpeed = new SliderSetting("Speed (Vanilla)", "Creative fly speed", 1.0f, 1.0f, 10.0f, 0.5f)
            .hide(() -> !mode.value.equals("Vanilla") && !mode.value.equals("Boat"));
    private final SliderSetting motionSpeed = new SliderSetting("Motion Speed", "Motion mode speed", 0.5f, 0.1f, 3.0f, 0.1f)
            .hide(() -> !mode.value.equals("Motion"));

    /* Old Watchdog (Moon 4.1.0 Flight defaults) */
    private final BooleanSetting watchdogBoost = new BooleanSetting("Watchdog Boost", "Send damage boost before launching", true)
            .hide(() -> !mode.value.equals("Old Watchdog"));
    private final BooleanSetting watchdogBow = new BooleanSetting("Watchdog Bow", "Self-damage with a bow before launching Old Watchdog flight", false)
            .hide(() -> !mode.value.equals("Old Watchdog"));
    // Present in Moon's UI but never read by the mode; kept for config parity.
    @SuppressWarnings("unused")
    private final BooleanSetting watchdogWaitForDamage = new BooleanSetting("Watchdog Wait Damage", "Moon parity option", true)
            .hide(() -> !mode.value.equals("Old Watchdog"));
    private final SliderSetting watchdogSpeed = new SliderSetting("Watchdog Speed", "Second stage speed multiplier", 3.0f, 0.1f, 3.0f, 0.1f)
            .hide(() -> !mode.value.equals("Old Watchdog"));
    private final BooleanSetting watchdogDropFly = new BooleanSetting("Watchdog Drop Fly", "Enable drop fly when falling at least 2.5 blocks", true)
            .hide(() -> !mode.value.equals("Old Watchdog"));
    private final SliderSetting watchdogDropFlySpeed = new SliderSetting("Watchdog Drop Speed", "Drop fly speed", 3.0f, 0.1f, 3.0f, 0.1f)
            .hide(() -> !mode.value.equals("Old Watchdog"));
    private final BooleanSetting watchdogTimerBoost = new BooleanSetting("Watchdog Timer Boost", "Boost the game timer while gliding", true)
            .hide(() -> !mode.value.equals("Old Watchdog"));
    private final SliderSetting watchdogTimerAmount = new SliderSetting("Watchdog Timer Amount", "Game timer value while boosted", 2.0f, 0.1f, 5.0f, 0.1f)
            .hide(() -> !mode.value.equals("Old Watchdog"));
    private final SliderSetting watchdogTimerDuration = new SliderSetting("Watchdog Timer Duration", "Timer boost duration in milliseconds", 500.0f, 100.0f, 1500.0f, 50.0f)
            .hide(() -> !mode.value.equals("Old Watchdog"));

    private String lastActiveMode = "";

    // Hypixel
    private int hypixelTicks;
    private boolean hypixelShouldFly;

    // OldNCP
    private boolean oldNcpFlying;
    private boolean oldNcpSecond;
    private double oldNcpStartY;

    // LongJump Bow runtime state
    private int bowStage;
    private int bowTick;
    private int bowWaitTicks;
    private boolean bowHoldingUse;
    private int bowSlot;
    private int bowStartSlot;
    private double bowSpeed;
    private double bowLast;
    private boolean bowJumped;
    private boolean bowDamaged;

    // Old Watchdog
    private final BasicTimer watchdogTimer = new BasicTimer();
    private int watchdogCounter;
    private double watchdogMoveSpeed;
    private double watchdogLastDistance;
    private double watchdogYOffset;
    private boolean watchdogDamageBoostStarted;
    private boolean watchdogTimerActive;
    private boolean watchdogDropFlyActive;
    private int watchdogBowStage;
    private int watchdogBowTick;
    private int watchdogBowWaitTicks;
    private int watchdogBowSlot;
    private int watchdogBowStartSlot;
    private boolean watchdogBowHoldingUse;

    @Override
    public void onEnable() {
        var speed = Client.INSTANCE.moduleManager.getModule(SpeedModule.class);
        if (speed != null && speed.enabled) {
            speed.setEnabled(false);
        }
        lastActiveMode = mode.value;
        resetModeState(lastActiveMode);
    }

    @Override
    public void onDisable() {
        String previous = lastActiveMode.isEmpty() ? mode.value : lastActiveMode;
        cleanupModeState(previous);
        lastActiveMode = "";
        resetWatchdogRuntime();
    }

    private void checkModeSwitch() {
        String current = mode.value;
        if (!current.equals(lastActiveMode)) {
            if (!lastActiveMode.isEmpty()) {
                cleanupModeState(lastActiveMode);
            }
            resetModeState(current);
            lastActiveMode = current;
        }
    }

    private void resetModeState(String targetMode) {
        hypixelTicks = 0;
        hypixelShouldFly = false;
        oldNcpFlying = false;
        oldNcpSecond = false;
        if (client.player != null) {
            oldNcpStartY = client.player.getY();
        }

        if ("LongJump Bow".equals(targetMode)) {
            bowStage = 0;
            bowTick = 0;
            bowSlot = -1;
            bowSpeed = 0.0D;
            bowLast = 0.0D;
            bowJumped = false;
            bowDamaged = false;
            bowStartSlot = client.player == null ? 0 : Math.clamp(client.player.getInventory().getSelectedSlot(), 0, 8);
        }

        if ("Old Watchdog".equals(targetMode)) {
            resetWatchdogRuntime();
            var p = client.player;
            if (p != null && p.fallDistance >= 2.5 && watchdogDropFly.value) {
                watchdogDropFlyActive = true;
            } else if (watchdogBow.value) {
                watchdogBowStage = 1;
                watchdogBowStartSlot = p == null ? 0 : Math.clamp(p.getInventory().getSelectedSlot(), 0, 8);
            }
        }
    }

    private void cleanupModeState(String previousMode) {
        if (client.world == null || client.player == null) return;
        var p = client.player;

        if ("Vanilla".equals(previousMode)) {
            if (canModifyFlight()) {
                var abilities = p.getAbilities();
                abilities.allowFlying = false;
                abilities.flying = false;
                abilities.setFlySpeed(0.05F);
            }
        } else if ("Motion".equals(previousMode)) {
            p.setVelocity(0, 0, 0);
        } else if ("Old Watchdog".equals(previousMode)) {
            applyTimer(1.0f);
            p.setVelocity(0, p.getVelocity().y, 0);
            cleanupWatchdogBow(p);
            watchdogDropFlyActive = false;
            watchdogTimerActive = false;
            watchdogDamageBoostStarted = false;
        } else if ("LongJump Bow".equals(previousMode)) {
            longJumpBowDisable(p);
        }
    }

    private void resetWatchdogRuntime() {
        watchdogCounter = 0;
        watchdogMoveSpeed = 0.0D;
        watchdogLastDistance = 0.0D;
        watchdogYOffset = 0.0D;
        watchdogDamageBoostStarted = false;
        watchdogTimerActive = false;
        watchdogDropFlyActive = false;
        watchdogBowStage = 0;
        watchdogBowTick = 0;
        watchdogBowWaitTicks = 0;
        watchdogBowSlot = -1;
        watchdogBowStartSlot = -1;
        if (watchdogBowHoldingUse) {
            client.options.useKey.setPressed(false);
            watchdogBowHoldingUse = false;
        }
        watchdogTimer.reset();
        applyTimer(1.0f);
    }

    private void cleanupWatchdogBow(ClientPlayerEntity p) {
        if (watchdogBowHoldingUse) {
            client.options.useKey.setPressed(false);
            watchdogBowHoldingUse = false;
        }
        if ((watchdogBowTick != 0 || (watchdogBowStage > 0 && p.isUsingItem())) && client.interactionManager != null) {
            client.interactionManager.stopUsingItem(p);
        }
        if (watchdogBowStage > 0 && watchdogBowStartSlot >= 0 && p.getInventory().getSelectedSlot() != watchdogBowStartSlot) {
            selectSlot(watchdogBowStartSlot);
        }
        watchdogBowStage = 0;
        watchdogBowTick = 0;
        watchdogBowWaitTicks = 0;
        watchdogBowSlot = -1;
        watchdogBowStartSlot = -1;
    }

    private void applyTimer(float speed) {
        TimerModule timerMod = Client.INSTANCE.moduleManager.getModule(TimerModule.class);
        if (timerMod != null && timerMod.isTimerActive()) return;
        setTimer(speed);
    }

    private boolean canModifyFlight() {
        if (client.interactionManager == null) return false;
        GameMode gameMode = client.interactionManager.getCurrentGameMode();
        return gameMode != GameMode.CREATIVE && gameMode != GameMode.SPECTATOR;
    }

    /* ==================== Events ==================== */

    @Subscribe
    public void onUpdate(ClientPlayerTickEvent event) {
        if (event.isPost()) return;
        var p = client.player;
        if (p == null || client.world == null) return;

        checkModeSwitch();
        String current = mode.value;

        if ("Motion".equals(current)) {
            double mSpeed = motionSpeed.value;
            p.setVelocity(0, 0, 0);
            if (client.options.jumpKey.isPressed()) {
                p.setVelocity(0, mSpeed, 0);
            }
            if (client.options.sneakKey.isPressed()) {
                p.setVelocity(0, -mSpeed, 0);
            }
            if (isMoving()) {
                applyStrafeSpeed(mSpeed * 3.0D);
            }
        } else if ("Boat".equals(current)) {
            Entity vehicle = p.getVehicle();
            if (vehicle != null) {
                double vSpeed = vanillaSpeed.value;
                if (client.options.jumpKey.isPressed()) {
                    vehicle.setVelocity(vehicle.getVelocity().x, vSpeed * 0.5D, vehicle.getVelocity().z);
                } else if (vehicle.getVelocity().y < 0.0D) {
                    vehicle.setVelocity(vehicle.getVelocity().x, -vehicle.getVelocity().y / 2.0D, vehicle.getVelocity().z);
                }
                vehicle.setYaw(p.getYaw());
                var input = p.input.getMovementInput();
                if (input.x != 0.0F || input.y != 0.0F) {
                    setEntityMotion(vehicle, vSpeed);
                } else {
                    vehicle.setVelocity(0, vehicle.getVelocity().y, 0);
                }
            }
        }
    }

    @Subscribe
    public void onMotion(MotionEvent event) {
        var p = client.player;
        if (p == null || client.world == null || p.hasVehicle() || !p.isAlive()) return;

        checkModeSwitch();
        String current = mode.value;

        if (event.isPre()) {
            if ("Hypixel".equals(current)) {
                hypixelPreMotion(event);
            } else if ("Float".equals(current)) {
                event.onGround = true;
            } else if ("Old Watchdog".equals(current)) {
                oldWatchdogPreMotion(event);
            } else if ("LongJump Bow".equals(current)) {
                longJumpBowPreMotion(event);
            }
        } else {
            if ("Vanilla".equals(current)) {
                vanillaPostMotion();
            } else if ("OldNCP".equals(current)) {
                oldNcpPostMotion();
            } else if ("Old Watchdog".equals(current)) {
                oldWatchdogPostMotion();
            }
        }
    }

    @Subscribe(priority = Priority.HIGHEST)
    public void move(MoveEvent event) {
        var p = client.player;
        if (p == null || client.world == null || p.hasVehicle() || !p.isAlive()) return;

        checkModeSwitch();
        String current = mode.value;

        if ("BlocksMC".equals(current)) {
            if (p.fallDistance >= 1.0F) {
                p.fallDistance = 0.0F;
                p.jump();
                event.setY(0.42D);
            }
        } else if ("Float".equals(current)) {
            event.setY(0.0D);
            p.setVelocity(p.getVelocity().x, 0.0D, p.getVelocity().z);
            moveWithEvent(event, getBaseMoveSpeed(0.2872D));
        } else if ("Old Watchdog".equals(current)) {
            oldWatchdogMove(event);
        } else if ("LongJump Bow".equals(current)) {
            longJumpBowMove(event);
        }
    }

    @Subscribe
    public void onReceivePacket(ReceivePacketEvent event) {
        if (!(event.packet instanceof PlayerPositionLookS2CPacket)) return;
        if (client.player == null || client.world == null) return;

        if ("Hypixel".equals(mode.value) && !hypixelShouldFly) {
            hypixelShouldFly = true;
            return;
        }
        if (lagbackCheck.value) {
            watchdogTimer.reset();
            Client.INSTANCE.notificationProcessor.send(new Notification("Fly", "Disabled due to lagback."));
            setEnabled(false);
        }
    }

    public boolean isSpeedDisplayActive() {
        return enabled && speedDisplay.value;
    }

    public String getActiveModeName() {
        return mode.value;
    }

    public double computeLiveBps() {
        var p = client.player;
        if (p == null) return 0.0D;
        double dx = p.getX() - p.lastX;
        double dz = p.getZ() - p.lastZ;
        return Math.hypot(dx, dz) * 20.0D * getTimer();
    }

    @Subscribe
    public void onRender2D(RenderClient2DEvent event) {
        // In Jello Next mode, Fly's live speed readout is moved onto the Dynamic Island (no duplicate center text)
        if (io.github.sst.remake.module.impl.gui.VisualThemeModule.isAetheris()) return;
        var p = client.player;
        if (p == null || !speedDisplay.value || client.options.hudHidden) return;

        double xDiff = (p.getX() - p.lastX) * 2.0D;
        double zDiff = (p.getZ() - p.lastZ) * 2.0D;
        int bps = (int) ((int) (Math.sqrt(xDiff * xDiff + zDiff * zDiff) * 10.0D) * getTimer());
        String str = bps + "block/sec";

        float x = io.github.sst.remake.processor.impl.HudProcessor.hudWidth() / 2.0F;
        float y = io.github.sst.remake.processor.impl.HudProcessor.hudHeight() / 2.0F - 20.0F * client.getWindow().getScaleFactor();
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_20, x, y, str, 0xFFFFFFFF,
                FontAlignment.CENTER, FontAlignment.CENTER, true);
    }

    /* ==================== Modes ==================== */

    private void hypixelPreMotion(MotionEvent event) {
        var p = client.player;
        hypixelTicks++;
        if (hypixelTicks == 1) {
            p.setVelocity(p.getVelocity().x, 0.1D, p.getVelocity().z);
        } else if (hypixelTicks == 3) {
            // C08PacketPlayerBlockPlacement(null) has no direct 1.21.11 equivalent without
            // performing a real block interaction; only the ground position packet is kept.
            PacketUtils.sendNoEvent(new PlayerMoveC2SPacket.PositionAndOnGround(
                    p.getX(), p.getY(), p.getZ(), true, p.horizontalCollision));
            event.y -= 0.2D;
        }

        if (hypixelShouldFly) {
            p.setVelocity(p.getVelocity().x, Math.random() / 500.0D, p.getVelocity().z);
            applyStrafeSpeed(getBaseMoveSpeed(0.2875D));
        } else {
            applyStrafeSpeed(0.1D);
        }
    }

    private void vanillaPostMotion() {
        if (!canModifyFlight()) return;
        var abilities = client.player.getAbilities();
        abilities.allowFlying = true;
        abilities.flying = true;
        abilities.setFlySpeed(vanillaSpeed.value * 0.05F);
    }

    private void oldNcpPostMotion() {
        var p = client.player;
        if (p.isOnGround()) {
            oldNcpFlying = false;
            oldNcpSecond = false;
            oldNcpStartY = p.getY();
            return;
        }
        if (p.fallDistance > 3.0F && !oldNcpFlying) {
            oldNcpFlying = true;
        }
        if (client.options.jumpKey.isPressed()
                && oldNcpFlying
                && p.fallDistance > 1.12F
                && p.getY() < oldNcpStartY - 1.0D) {
            if (!oldNcpSecond) {
                oldNcpSecond = true;
                p.setVelocity(0, 0, 0);
            } else {
                float radians = p.getYaw() * ((float) Math.PI / 180.0F);
                p.setVelocity(
                        p.getVelocity().x - (float) Math.sin(radians) * 0.07F,
                        0.42D,
                        p.getVelocity().z + (float) Math.cos(radians) * 0.07F
                );
                p.fallDistance = 0.0F;
            }
        }
    }

    /* ==================== LongJump Bow ==================== */

    private void longJumpBowPreMotion(MotionEvent event) {
        var p = client.player;
        if (!bowJumped && !p.isOnGround() && p.getVelocity().y > 0.0D) {
            bowJumped = true;
        }
        if (getBowCount() == 0 || getArrowCount() == 0) {
            Client.INSTANCE.notificationProcessor.send(new Notification("Fly", "You need bow & arrows."));
            setEnabled(false);
            return;
        }
        if (bowStage == 0) bowStage = 1;

        switch (bowStage) {
            case 1 -> {
                bowSlot = findHotbarBow();
                if (bowSlot == -1) {
                    int source = findInventoryBow();
                    int targetHotbar = findBowHotbarTarget(p);
                    if (source >= 0 && source < p.playerScreenHandler.slots.size()
                            && targetHotbar >= 0 && targetHotbar < 9
                            && client.interactionManager != null) {
                        client.interactionManager.clickSlot(p.playerScreenHandler.syncId, source,
                                targetHotbar, SlotActionType.SWAP, p);
                    }
                    bowSlot = findHotbarBow();
                }
                if (bowSlot < 0 || bowSlot >= 9) {
                    Client.INSTANCE.notificationProcessor.send(new Notification("Fly",
                            "Unknown exception, maybe your inventory is in desync."));
                    setEnabled(false);
                    return;
                }
                bowTick = 0;
                bowWaitTicks = 0;
                bowStage = 2;
            }
            case 2 -> {
                if (bowSlot < 0 || bowSlot >= 9) {
                    setEnabled(false);
                    return;
                }
                if (p.getInventory().getSelectedSlot() != bowSlot) {
                    selectSlot(bowSlot);
                    bowTick = 0;
                    return;
                }
                if (p.getMainHandStack().isOf(Items.BOW)) {
                    event.yaw = p.getYaw();
                    event.pitch = -90.0F;
                    bowTick++;
                    if (bowTick == 1) {
                        // Sync straight-up (-90) pitch to the server before drawing the bow.
                        return;
                    }
                    if (bowTick >= 2 && bowTick <= 5) {
                        // Hold useKey so MinecraftClient.handleInputEvents() does not immediately cancel bow draw.
                        client.options.useKey.setPressed(true);
                        bowHoldingUse = true;
                        if (!p.isUsingItem() && client.interactionManager != null) {
                            float prevPitch = p.getPitch();
                            p.setPitch(-90.0F);
                            try {
                                client.interactionManager.interactItem(p, Hand.MAIN_HAND);
                            } finally {
                                p.setPitch(prevPitch);
                            }
                        }
                    } else if (bowTick >= 6) {
                        client.options.useKey.setPressed(false);
                        bowHoldingUse = false;
                        if (client.interactionManager != null) {
                            float prevPitch = p.getPitch();
                            p.setPitch(-90.0F);
                            try {
                                client.interactionManager.stopUsingItem(p);
                            } finally {
                                p.setPitch(prevPitch);
                            }
                        }
                        bowWaitTicks = 0;
                        bowStage = 3;
                    }
                }
            }
            case 3 -> {
                event.yaw = p.getYaw();
                event.pitch = -90.0F;
                bowWaitTicks++;
                if (p.hurtTime > 0 && !bowDamaged) {
                    selectSlot(bowStartSlot);
                    bowDamaged = true;
                    bowStage = 4;
                } else if (bowWaitTicks > 50) {
                    setEnabled(false);
                }
            }
            default -> {
            }
        }

        if (bowStage > 5) {
            double dx = p.getX() - p.lastX;
            double dz = p.getZ() - p.lastZ;
            bowLast = Math.sqrt(dx * dx + dz * dz);
        }
    }

    private void longJumpBowMove(MoveEvent event) {
        var p = client.player;
        double baseSpeed = getBaseMoveSpeed(0.2873D);
        if (!bowDamaged && bowStage > 0) {
            MovementUtils.setMotion(event, 0.0D);
            return;
        }
        if (bowStage == 4) {
            double jumpMotion = getBaseJumpHeight() * 1.95D;
            p.setVelocity(p.getVelocity().x, jumpMotion, p.getVelocity().z);
            event.setY(jumpMotion);
            bowSpeed = baseSpeed * 1.3D;
        } else if (bowStage >= 4 && bowStage != 5) {
            if (!client.world.isSpaceEmpty(p, p.getBoundingBox().offset(0.0D, p.getVelocity().y, 0.0D))
                    || (p.verticalCollision && p.isOnGround())) {
                setEnabled(false);
                return;
            }
            double adjustedY = p.getVelocity().y + (0.005D - (bowSpeed / baseSpeed) * 0.005D);
            p.setVelocity(p.getVelocity().x, adjustedY, p.getVelocity().z);
            event.setY(adjustedY);
            bowSpeed = bowLast - bowLast / 159.0D;
        }
        bowStage++;
        bowSpeed = Math.max(bowSpeed, baseSpeed);
        MovementUtils.setMotion(event, bowSpeed);
    }

    private void longJumpBowDisable(ClientPlayerEntity p) {
        p.setVelocity(0.0D, p.getVelocity().y, 0.0D);
        if (bowHoldingUse) {
            client.options.useKey.setPressed(false);
            bowHoldingUse = false;
        }
        if ((bowTick != 0 || p.isUsingItem()) && client.interactionManager != null) {
            client.interactionManager.stopUsingItem(p);
        }
        if (bowStartSlot >= 0 && p.getInventory().getSelectedSlot() != bowStartSlot) {
            selectSlot(bowStartSlot);
        }
        bowStage = 0;
        bowTick = 0;
        bowWaitTicks = 0;
        bowSlot = -1;
        bowSpeed = 0.0D;
        bowLast = 0.0D;
        bowJumped = false;
        bowDamaged = false;
    }

    private void selectSlot(int slot) {
        var p = client.player;
        if (p == null || slot < 0 || slot >= 9) return;
        p.getInventory().setSelectedSlot(slot);
        if (client.getNetworkHandler() != null) {
            client.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
        }
    }

    private double getBaseJumpHeight() {
        if (client.world == null || client.player == null) return 0.41999998688697815D;
        if (client.world.containsFluid(client.player.getBoundingBox())) return 0.13500000163912773D;
        return 0.41999998688697815D + (double) MovementUtils.getJumpBoost() * 0.1D;
    }

    private int getBowCount() {
        var p = client.player;
        if (p == null) return 0;
        var inv = p.getInventory();
        int count = 0;
        for (int i = 0; i < 36; i++) {
            var stack = inv.getStack(i);
            if (stack.isOf(Items.BOW)) count += stack.getCount();
        }
        var offhand = p.getOffHandStack();
        if (offhand != null && offhand.isOf(Items.BOW)) count += offhand.getCount();
        return count;
    }

    private int getArrowCount() {
        var p = client.player;
        if (p == null) return 0;
        var inv = p.getInventory();
        int count = 0;
        for (int i = 0; i < 36; i++) {
            var stack = inv.getStack(i);
            if (stack.isOf(Items.ARROW) || stack.isOf(Items.SPECTRAL_ARROW) || stack.isOf(Items.TIPPED_ARROW)) {
                count += stack.getCount();
            }
        }
        var offhand = p.getOffHandStack();
        if (offhand != null && (offhand.isOf(Items.ARROW) || offhand.isOf(Items.SPECTRAL_ARROW) || offhand.isOf(Items.TIPPED_ARROW))) {
            count += offhand.getCount();
        }
        return count;
    }

    private int findHotbarBow() {
        var p = client.player;
        if (p == null) return -1;
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            if (inv.getStack(i).isOf(Items.BOW)) return i;
        }
        return -1;
    }

    private int findInventoryBow() {
        var p = client.player;
        if (p == null) return -1;
        var inv = p.getInventory();
        for (int slot = 9; slot < 36; slot++) {
            if (inv.getStack(slot).isOf(Items.BOW)) return slot;
        }
        return -1;
    }

    private int findBowHotbarTarget(ClientPlayerEntity p) {
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            if (inv.getStack(i).isEmpty()) return i;
        }
        return 7;
    }

    /* ==================== Old Watchdog (Moon 4.1.0 Flight port) ==================== */

    private void oldWatchdogPreMotion(MotionEvent event) {
        var p = client.player;

        if (watchdogDropFlyActive) {
            double speed = watchdogDropFlySpeed.value;
            double y = client.options.sneakKey.isPressed() ? -speed
                    : client.options.jumpKey.isPressed() ? speed : 0.0D;
            p.setVelocity(p.getVelocity().x, y, p.getVelocity().z);
            return;
        }

        if (watchdogBowStage > 0 && watchdogBowStage < 4) {
            stepWatchdogBowPreMotion(event);
            return;
        }

        boolean noBoost = !watchdogBoost.value;
        if (noBoost) {
            watchdogCounter++;
        }

        if (watchdogTimerBoost.value) {
            updateWatchdogTimer();
        }

        if (watchdogCounter > 1) {
            if (watchdogCounter % 5 != 0) {
                watchdogYOffset += 1.0E-13D + Math.random() * (1.0E-12D - 1.0E-13D);
            }
            event.y = p.getY() + watchdogYOffset;
        } else if (watchdogCounter == 1) {
            applyTimer(1.0f);
        }

        p.setVelocity(p.getVelocity().x, 0.0D, p.getVelocity().z);

        if (!noBoost && !watchdogDamageBoostStarted) {
            sendWatchdogDamagePackets();
            watchdogDamageBoostStarted = true;
        }

        if (isMovementKeyDown() && noBoost && p.isOnGround()) {
            p.setVelocity(p.getVelocity().x, watchdogJumpMotion(), p.getVelocity().z);
        }
    }

    private void stepWatchdogBowPreMotion(MotionEvent event) {
        var p = client.player;
        if (getBowCount() == 0 || getArrowCount() == 0) {
            Client.INSTANCE.notificationProcessor.send(new Notification("Fly", "You need bow & arrows."));
            setEnabled(false);
            return;
        }

        switch (watchdogBowStage) {
            case 1 -> {
                if (!p.isOnGround()) {
                    Client.INSTANCE.notificationProcessor.send(new Notification("Fly", "Enable Old Watchdog while on ground."));
                    setEnabled(false);
                    return;
                }
                watchdogBowSlot = findHotbarBow();
                if (watchdogBowSlot == -1) {
                    int source = findInventoryBow();
                    int targetHotbar = findBowHotbarTarget(p);
                    if (source >= 0 && source < p.playerScreenHandler.slots.size()
                            && targetHotbar >= 0 && targetHotbar < 9
                            && client.interactionManager != null) {
                        client.interactionManager.clickSlot(p.playerScreenHandler.syncId, source,
                                targetHotbar, SlotActionType.SWAP, p);
                    }
                    watchdogBowSlot = findHotbarBow();
                }
                if (watchdogBowSlot < 0 || watchdogBowSlot >= 9) {
                    Client.INSTANCE.notificationProcessor.send(new Notification("Fly",
                            "Unknown exception, maybe your inventory is in desync."));
                    setEnabled(false);
                    return;
                }
                watchdogBowTick = 0;
                watchdogBowWaitTicks = 0;
                watchdogBowStage = 2;
            }
            case 2 -> {
                if (watchdogBowSlot < 0 || watchdogBowSlot >= 9) {
                    setEnabled(false);
                    return;
                }
                if (p.getInventory().getSelectedSlot() != watchdogBowSlot) {
                    selectSlot(watchdogBowSlot);
                    watchdogBowTick = 0;
                    return;
                }
                if (p.getMainHandStack().isOf(Items.BOW)) {
                    event.yaw = p.getYaw();
                    event.pitch = -90.0F;
                    watchdogBowTick++;
                    if (watchdogBowTick == 1) {
                        return;
                    }
                    if (watchdogBowTick >= 2 && watchdogBowTick <= 5) {
                        client.options.useKey.setPressed(true);
                        watchdogBowHoldingUse = true;
                        if (!p.isUsingItem() && client.interactionManager != null) {
                            float prevPitch = p.getPitch();
                            p.setPitch(-90.0F);
                            try {
                                client.interactionManager.interactItem(p, Hand.MAIN_HAND);
                            } finally {
                                p.setPitch(prevPitch);
                            }
                        }
                    } else if (watchdogBowTick >= 6) {
                        client.options.useKey.setPressed(false);
                        watchdogBowHoldingUse = false;
                        if (client.interactionManager != null) {
                            float prevPitch = p.getPitch();
                            p.setPitch(-90.0F);
                            try {
                                client.interactionManager.stopUsingItem(p);
                            } finally {
                                p.setPitch(prevPitch);
                            }
                        }
                        watchdogBowWaitTicks = 0;
                        watchdogBowStage = 3;
                    }
                }
            }
            case 3 -> {
                event.yaw = p.getYaw();
                event.pitch = -90.0F;
                watchdogBowWaitTicks++;
                if (p.hurtTime > 0) {
                    if (watchdogBowStartSlot >= 0) {
                        selectSlot(watchdogBowStartSlot);
                    }
                    watchdogBowStage = 4;
                    watchdogDamageBoostStarted = true;
                    watchdogCounter = 2;
                    watchdogYOffset = 0.0D;
                    watchdogTimerActive = false;
                    watchdogTimer.reset();
                } else if (watchdogBowWaitTicks > 50) {
                    setEnabled(false);
                }
            }
            default -> {
            }
        }
    }

    private void oldWatchdogPostMotion() {
        var p = client.player;
        if (p == null) return;
        double xDiff = p.getX() - p.lastX;
        double zDiff = p.getZ() - p.lastZ;
        watchdogLastDistance = Math.sqrt(xDiff * xDiff + zDiff * zDiff);
    }

    private void oldWatchdogMove(MoveEvent event) {
        if (watchdogDropFlyActive) {
            moveWithEvent(event, watchdogDropFlySpeed.value);
            return;
        }
        if (watchdogBowStage > 0 && watchdogBowStage < 4) {
            moveWithEvent(event, 0.0D);
            return;
        }
        if (!watchdogBoost.value) {
            moveWithEvent(event, getWatchdogBaseSpeed());
            return;
        }
        applyWatchdogDamageBoost(event);
    }

    private void applyWatchdogDamageBoost(MoveEvent event) {
        var p = client.player;

        if (watchdogCounter == 0 && watchdogBowStage == 0 && !p.isOnGround()) {
            setEnabled(false);
            Client.INSTANCE.notificationProcessor.send(new Notification("Fly", "Enable Old Watchdog while on ground."));
            return;
        }

        if (!isMovementKeyDown()) {
            watchdogMoveSpeed = 0.0D;
        }

        double baseSpeed = getWatchdogBaseSpeed();
        boolean hasSpeedPotion = p.hasStatusEffect(StatusEffects.SPEED);

        switch (watchdogCounter) {
            case 2:
                double jumpMotion = watchdogJumpMotion();
                p.setVelocity(p.getVelocity().x, jumpMotion, p.getVelocity().z);
                event.setY(jumpMotion);
                double acceleration = 1.7D - (hasSpeedPotion ? 0.21D : 0.0D);
                watchdogMoveSpeed = acceleration * baseSpeed;
                watchdogCounter++;
                watchdogTimerActive = true;
                break;
            case 3:
                watchdogMoveSpeed *= watchdogSpeed.value - (hasSpeedPotion ? 0.3D : 0.0D);
                watchdogCounter++;
                break;
            case 4:
                double drag = 0.06D * (watchdogLastDistance - baseSpeed);
                watchdogMoveSpeed = watchdogLastDistance - drag;
                watchdogCounter++;
                break;
            default:
                watchdogCounter++;
                watchdogMoveSpeed = watchdogLastDistance - watchdogLastDistance / 158.0D;
                boolean colliding = !client.world.isSpaceEmpty(p, p.getBoundingBox().offset(0.0D, p.getVelocity().y, 0.0D))
                        || p.verticalCollision;
                if (colliding) {
                    watchdogCounter = 1;
                }
                break;
        }

        watchdogMoveSpeed = Math.max(watchdogMoveSpeed, baseSpeed);
        moveWithEvent(event, isMovementKeyDown() ? watchdogMoveSpeed : 0.0D);
    }

    private void updateWatchdogTimer() {
        long duration = (long) watchdogTimerDuration.value.floatValue();
        if (watchdogTimerActive && !watchdogTimer.hasElapsed(duration)) {
            applyTimer(watchdogTimerAmount.value);
        } else {
            applyTimer(1.0f);
        }
    }

    private void sendWatchdogDamagePackets() {
        var p = client.player;
        var handler = client.getNetworkHandler();
        if (p == null || handler == null) return;

        double x = p.getX();
        double y = p.getY();
        double z = p.getZ();
        boolean onGroundCollision = p.horizontalCollision;
        int packets = 67 + (p.hasStatusEffect(StatusEffects.JUMP_BOOST) ? 89 : 0);

        for (int i = 0; i < packets; i++) {
            handler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(x, y + 0.055D, z, false, onGroundCollision));
            handler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(x, y, z, false, onGroundCollision));
            handler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(x, y + 5.1E-5D, z, false, onGroundCollision));
        }

        PacketUtils.sendNoEvent(new PlayerMoveC2SPacket.PositionAndOnGround(x, y, z, true, onGroundCollision));
    }

    private double watchdogJumpMotion() {
        return client.player.hasStatusEffect(StatusEffects.JUMP_BOOST) ? 0.8125D : 0.42D;
    }

    private double getWatchdogBaseSpeed() {
        var p = client.player;
        double base = p.isSprinting() ? 0.2873D : 0.216D;
        var speedEffect = p.getStatusEffect(StatusEffects.SPEED);
        if (speedEffect != null) {
            // Moon uses 1 + 0.2 * amplifier (no +1). Kept verbatim so the tuning matches.
            base *= 1.0D + 0.2D * speedEffect.getAmplifier();
        }
        return base;
    }

    /* ==================== Movement Helpers ==================== */

    private boolean isMoving() {
        if (client.player.horizontalCollision || client.player.isSneaking()) return false;
        var input = client.player.input.getMovementInput();
        return input.x != 0.0F || input.y != 0.0F;
    }

    private boolean isMovementKeyDown() {
        if (client.options.forwardKey.isPressed()
                || client.options.leftKey.isPressed()
                || client.options.rightKey.isPressed()
                || client.options.backKey.isPressed()) {
            return true;
        }
        var input = client.player.input.getMovementInput();
        return input.x != 0.0F || input.y != 0.0F;
    }

    private double getBaseMoveSpeed(double base) {
        double baseSpeed = base;
        var p = client.player;
        if (p != null && p.hasStatusEffect(StatusEffects.SPEED)) {
            int amplifier = p.getStatusEffect(StatusEffects.SPEED).getAmplifier();
            baseSpeed *= 1.0D + 0.2D * (amplifier + 1);
        }
        return baseSpeed;
    }

    private void applyStrafeSpeed(double speedValue) {
        var p = client.player;
        var input = p.input.getMovementInput();
        double forward = input.y;
        double strafe = input.x;
        float yaw = p.getYaw();

        if (forward == 0.0D && strafe == 0.0D) {
            p.setVelocity(0.0D, p.getVelocity().y, 0.0D);
            return;
        }
        if (forward != 0.0D) {
            if (strafe > 0.0D) {
                yaw += forward > 0.0D ? -45.0F : 45.0F;
            } else if (strafe < 0.0D) {
                yaw += forward > 0.0D ? 45.0F : -45.0F;
            }
            strafe = 0.0D;
            forward = forward > 0.0D ? 1.0D : -1.0D;
        }
        double radians = Math.toRadians(yaw + 90.0F);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double x = forward * speedValue * cos + strafe * speedValue * sin;
        double z = forward * speedValue * sin - strafe * speedValue * cos;
        p.setVelocity(x, p.getVelocity().y, z);
    }

    private void moveWithEvent(MoveEvent event, double speedValue) {
        var p = client.player;
        var input = p.input.getMovementInput();
        double forward = input.y;
        double strafe = input.x;
        float yaw = p.getYaw();

        if (forward == 0.0D && strafe == 0.0D) {
            event.setX(0.0D);
            event.setZ(0.0D);
            p.setVelocity(0.0D, p.getVelocity().y, 0.0D);
            return;
        }
        if (forward != 0.0D) {
            if (strafe > 0.0D) {
                yaw += forward > 0.0D ? -45.0F : 45.0F;
            } else if (strafe < 0.0D) {
                yaw += forward > 0.0D ? 45.0F : -45.0F;
            }
            strafe = 0.0D;
            forward = forward > 0.0D ? 1.0D : -1.0D;
        }
        double radians = Math.toRadians(yaw + 90.0F);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double x = forward * speedValue * cos + strafe * speedValue * sin;
        double z = forward * speedValue * sin - strafe * speedValue * cos;

        event.setX(x);
        event.setZ(z);
        p.setVelocity(x, p.getVelocity().y, z);
    }

    private void setEntityMotion(Entity entity, double speedValue) {
        var p = client.player;
        var input = p.input.getMovementInput();
        double forward = input.y;
        double strafe = input.x;
        float yaw = entity.getYaw();

        if (forward == 0.0D && strafe == 0.0D) {
            entity.setVelocity(0.0D, entity.getVelocity().y, 0.0D);
            return;
        }
        if (forward != 0.0D) {
            if (strafe > 0.0D) {
                yaw += forward > 0.0D ? -45.0F : 45.0F;
            } else if (strafe < 0.0D) {
                yaw += forward > 0.0D ? 45.0F : -45.0F;
            }
            strafe = 0.0D;
            forward = forward > 0.0D ? 1.0D : -1.0D;
        }
        double radians = Math.toRadians(yaw + 90.0F);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double x = forward * speedValue * cos + strafe * speedValue * sin;
        double z = forward * speedValue * sin - strafe * speedValue * cos;
        entity.setVelocity(x, entity.getVelocity().y, z);
    }
}
