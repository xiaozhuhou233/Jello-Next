package io.github.sst.remake.smoke;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.EndTickEvent;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.storage.impl.RotationStorage;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.util.math.BlockPos;

public final class MovementSmoke {
    private static int elapsed = -1;
    static boolean finished;
    private static BlockPos start;
    private int jumps;
    private boolean grounded, sprinting, turned;
    private double peakSpeed, lastSpeed;

    private static void toggle(String name, boolean enabled) {
        Client.INSTANCE.moduleManager.getModule(name).setEnabled(enabled);
    }

    private static void set(String name, String key, Object value) {
        var module = Client.INSTANCE.moduleManager.getModule(name);
        var s = module.settings.stream().filter(setting -> key.equals(setting.name)).findFirst().orElseThrow();
        if (s instanceof BooleanSetting b) b.setValue((Boolean)value);
        else if (s instanceof ModeSetting m) m.setValue((String)value);
        else throw new AssertionError(key);
    }

    static void start(MinecraftClient mc) {
        toggle("Animation", true);
        set("Animation", "Equip Progress", false);
        mc.player.getInventory().setSelectedSlot(0);
        mc.options.useKey.setPressed(true);
        elapsed = 0;
    }

    private void pad(MinecraftClient mc, int offset) {
        var server = mc.getServer();
        var id = mc.player.getUuid();
        start = mc.player.getBlockPos().down().add(0, 8, offset);
        var pad = start;
        server.execute(() -> {
            var player = server.getPlayerManager().getPlayer(id);
            server.getOverworld().setBlockState(pad, Blocks.STONE.getDefaultState());
            player.requestTeleport(pad.getX() + .5, pad.getY() + 1, pad.getZ() + .5);
        });
    }

    private void screenshot(MinecraftClient mc, String name) {
        ScreenshotRecorder.saveScreenshot(mc.runDirectory, name + ".png", mc.getFramebuffer(), 1, m -> Client.LOGGER.info(m.getString()));
    }

    @Subscribe
    public void tick(EndTickEvent event) {
        if (elapsed < 0 || finished) return;
        var mc = MinecraftClient.getInstance();
        var p = mc.player;
        int t = ++elapsed;
        if (t == 10) screenshot(mc, "sword-flux");
        if (t >= 12 && t <= 28 && t % 2 == 0) {
            var animation = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.AnimationModule.class);
            animation.blockMode.setModeByIndex((t - 12) / 2);
            p.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        }
        if (t == 30) {
            mc.options.useKey.setPressed(false);
            set("Animation", "Block Mode", "Flux");
            set("Animation", "Equip Progress", true);
            toggle("Animation", false);
            pad(mc, 0);
        }
        if (t == 112 || t == 194) pad(mc, 12);
        if (t >= 44 && t < 290) {
            boolean telly = t >= 208;
            boolean auto = t >= 126 && !telly;
            int phase = (t - 44) % 82;
            if (phase == 0) {
                p.setYaw(telly ? -32 : auto ? 45 : -45);
                set("BlockFly", "Mode", "Advanced");
                set("BlockFly", "Rotation Mode", "SIDE");
                p.setPitch(10);
                mc.options.setPerspective(Perspective.THIRD_PERSON_BACK);
                set("BlockFly", "Ray-Cast", false);
                toggle("Sprint", true);
                toggle("BlockFly", true);
                mc.options.forwardKey.setPressed(true);
                mc.options.jumpKey.setPressed(true);
                jumps = 0;
                grounded = p.isOnGround();
                sprinting = turned = false;
            }
            if (phase < 48) {
                if (grounded && !p.isOnGround() && p.getVelocity().y > 0) jumps++;
                grounded = p.isOnGround();
                sprinting |= p.isSprinting();
                turned |= RotationStorage.active && RotationStorage.pitch > 45;
                if (phase == 39) screenshot(mc, telly ? "bridge-telly" : auto ? "bridge-auto" : "bridge-held");
            }
            if (phase == 48) {
                mc.options.forwardKey.setPressed(false);
                mc.options.jumpKey.setPressed(false);
            }
            if (phase == 66) {
                int blocks = 0;
                for (int x = -20; x <= 20; x++) for (int z = 0; z <= 20; z++)
                    if (mc.world.getBlockState(start.add(x, 0, z)).isOf(Blocks.STONE)) blocks++;
                Client.LOGGER.info("Diagonal telly={} auto={} jumps={} blocks={} sprint={} turned={} displacement={} height={}",
                        telly, auto, jumps, blocks, sprinting, turned, p.getBlockPos().subtract(start), p.getY());
                int span = Math.abs(p.getBlockX() - start.getX()) + p.getBlockZ() - start.getZ();
                if (blocks > span + 2) throw new AssertionError("Excess side placements: " + blocks + " over " + span);
                if (jumps < 3 || !sprinting || !turned || blocks < 10 || !p.isOnGround()
                        || p.getBlockY() != start.getY() + 1 || Math.abs(p.getBlockX() - start.getX()) < 5
                        || p.getBlockZ() - start.getZ() < 5 || Math.abs(p.getPitch() - 10) > .01)
                    throw new AssertionError("Diagonal jump bridge failed");
                toggle("BlockFly", false);
                toggle("Sprint", false);
                set("BlockFly", "Mode", "Classic");
                set("BlockFly", "Rotation Mode", "DEFAULT");
                set("BlockFly", "Ray-Cast", false);
            }
        }
        if (t == 290) {
            mc.options.setPerspective(Perspective.FIRST_PERSON);
            set("Fly", "Mode", "Old Watchdog");
            toggle("Fly", true);
            mc.options.forwardKey.setPressed(true);
        }
        if (t > 290 && t < 304) {
            lastSpeed = p.getVelocity().horizontalLength();
            peakSpeed = Math.max(peakSpeed, lastSpeed);
        }
        if (t == 304) {
            mc.options.forwardKey.setPressed(false);
            toggle("Fly", false);
            set("Fly", "Mode", "Vanilla");
            Client.LOGGER.info("Old Watchdog movement peak={} glide={}", peakSpeed, lastSpeed);
            if (peakSpeed < .6 || lastSpeed >= peakSpeed || lastSpeed <= .2) throw new AssertionError("Flight stages failed");
            finished = true;
        }
    }
}
