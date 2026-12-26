package io.github.sst.remake.module.impl.player;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.net.SendPacketEvent;
import io.github.sst.remake.event.impl.game.player.MotionEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.movement.BlockFlyModule;
import io.github.sst.remake.module.impl.movement.ScaffoldModule;
import io.github.sst.remake.module.impl.world.TimerModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.util.game.net.PacketUtils;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * NoFall module: prevents fall damage by adjusting outgoing ground state.
 */
public class NoFallModule extends Module {
    public NoFallModule() {
        super("NoFall", "Prevents fall damage by sending ground packets while falling.", Category.PLAYER);
    }

    private final BooleanSetting noVoid = new BooleanSetting("Void Check", "Skip NoFall when there is no block below", false);

    @Subscribe
    public void onSendPacket(SendPacketEvent event) {
        var p = client.player;
        if (p == null || client.world == null) return;

        if (!(p.getY() > 0.0D
                && p.fallDistance >= 2.0D
                && p.lastY - p.getY() > 0.0D
                && p.getVelocity().y != 0.0D)) {
            return;
        }

        boolean blockUnder = isBlockUnder();
        if (noVoid.value && !blockUnder
                || p.fallDistance > 255.0D
                || (!blockUnder && p.fallDistance > 50.0D)) {
            return;
        }

        if (event.packet instanceof PlayerInteractEntityC2SPacket interact && isAttack(interact)) {
            event.cancel();
        }

        if (event.packet instanceof PlayerMoveC2SPacket move && move.changesPosition() && move.changesLook()) {
            PlayerMoveC2SPacket replacement = new PlayerMoveC2SPacket.PositionAndOnGround(
                    move.getX(p.getX()),
                    move.getY(p.getY()),
                    move.getZ(p.getZ()),
                    move.isOnGround(),
                    move.horizontalCollision()
            );
            event.cancel();
            PacketUtils.sendNoEvent(replacement);
        }
    }

    @Subscribe
    public void onMotion(MotionEvent event) {
        if (!event.isPre()) return;
        var p = client.player;
        if (p == null || client.world == null) return;

        if (!(p.getY() > 0.0D
                && p.lastY - p.getY() > 0.0D
                && p.getVelocity().y != 0.0D
                && p.fallDistance >= 2.5D)) {
            return;
        }

        boolean blockUnder = isBlockUnder();
        if (noVoid.value && !blockUnder
                || p.fallDistance > 255.0D
                || (!blockUnder && p.fallDistance > 50.0D)) {
            return;
        }

        if (p.fallDistance > 10.0D || p.age % 2 == 0) {
            PacketUtils.sendNoEvent(new PlayerMoveC2SPacket.OnGroundOnly(true, p.horizontalCollision));
            if (!scaffoldEnabled() && !Client.INSTANCE.moduleManager.getModule(TimerModule.class).enabled) {
                setTimer(1.0F);
            }
        }
    }

    private boolean isAttack(PlayerInteractEntityC2SPacket packet) {
        final boolean[] attack = {false};
        packet.handle(new PlayerInteractEntityC2SPacket.Handler() {
            @Override
            public void interact(Hand hand) {
            }

            @Override
            public void interactAt(Hand hand, Vec3d pos) {
            }

            @Override
            public void attack() {
                attack[0] = true;
            }
        });
        return attack[0];
    }

    private boolean scaffoldEnabled() {
        return Client.INSTANCE.moduleManager.isBridgeActive();
    }

    private boolean isBlockUnder() {
        var p = client.player;
        for (int i = (int) (p.getY() - 1.0D); i > 0; --i) {
            if (!client.world.getBlockState(new BlockPos(p.getBlockX(), i, p.getBlockZ())).isAir()) {
                return true;
            }
        }
        return false;
    }
}
