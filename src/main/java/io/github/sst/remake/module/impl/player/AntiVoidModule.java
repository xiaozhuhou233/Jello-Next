package io.github.sst.remake.module.impl.player;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.net.SendPacketEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.movement.FlyModule;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.game.net.PacketUtils;
import io.github.sst.remake.util.game.world.BlockUtils;
import io.github.sst.remake.util.math.timer.BasicTimer;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * AntiVoid module: holds outgoing movement packets while falling into the void,
 * then pulls the player back to the last ground position after "Pull MS"
 * (or flushes held packets once back above solid ground).
 */
public class AntiVoidModule extends Module {
    public AntiVoidModule() {
        super("AntiVoid", "Holds movement packets in the void and pulls back to the last ground position.", Category.PLAYER);
    }

    private final SliderSetting pullMs = new SliderSetting("Pull MS", "Milliseconds before pulling back", 1000.0f, 1000.0f, 3000.0f, 100.0f);
    private final BasicTimer pullTimer = new BasicTimer();
    private final List<Packet<?>> packets = new ArrayList<>();

    private double x, y, z;
    private boolean hasGroundPos;

    @Override
    public void onEnable() {
        packets.clear();
        hasGroundPos = false;
        pullTimer.reset();
        var p = client.player;
        if (p != null && client.world != null && p.isOnGround() && isBlockUnder()) {
            x = p.getX();
            y = p.getY();
            z = p.getZ();
            hasGroundPos = true;
        }
    }

    @Override
    public void onDisable() {
        flushHeldPackets();
        hasGroundPos = false;
        pullTimer.reset();
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        packets.clear();
        hasGroundPos = false;
        pullTimer.reset();
    }

    @Subscribe
    public void onReceivePacket(ReceivePacketEvent event) {
        if (event.packet instanceof PlayerPositionLookS2CPacket) {
            packets.clear();
            pullTimer.reset();
        }
    }

    @Subscribe
    public void onSendPacket(SendPacketEvent event) {
        var p = client.player;
        if (p == null || client.world == null) return;
        if (!(event.packet instanceof PlayerMoveC2SPacket packet)) return;

        // Only active flight suspends AntiVoid; Scaffold/BlockFly must KEEP AntiVoid active!
        if (isFlightActive()) {
            flushHeldPackets();
            hasGroundPos = false;
            pullTimer.reset();
            return;
        }

        boolean blockUnder = isBlockUnder();
        boolean bridgeActive = Client.INSTANCE.moduleManager.isBridgeActive();

        if (packet.isOnGround()) {
            // Always record safe ground position on solid blocks (including newly placed Scaffold blocks!).
            // Ignore spoofed onGround packets when falling over the void (e.g. NoFall).
            if (blockUnder) {
                if (packet.changesPosition()) {
                    x = packet.getX(p.getX());
                    y = packet.getY(p.getY());
                    z = packet.getZ(p.getZ());
                } else {
                    x = p.getX();
                    y = p.getY();
                    z = p.getZ();
                }
                hasGroundPos = true;
                pullTimer.reset();
            }
        } else if (!blockUnder) {
            // While Scaffold is enabled, let normal flat-bridging/upward jumps over the void pass through
            // so block placements never lag; the instant the player drops below the bridge or runs out of blocks,
            // catch them immediately and pull them back to the last safe bridge position!
            boolean fallingOffBridge = !bridgeActive
                    || !packets.isEmpty()
                    || p.fallDistance >= 0.8F
                    || (hasGroundPos && p.getY() < y - 0.35D)
                    || !hasPlaceableScaffoldBlock();

            if (!fallingOffBridge) {
                pullTimer.reset();
                return;
            }

            event.cancel();
            packets.add(event.packet);

            if (hasGroundPos
                    && pullTimer.hasElapsed(pullMs.value.longValue())
                    && p.getVelocity().y < 0.0D) {
                p.setPosition(x, y, z);
                p.setVelocity(0.0D, 0.0D, 0.0D);
                p.fallDistance = 0.0F;
                packets.clear();
                pullTimer.reset();
            }
        }

        if (blockUnder && !packets.isEmpty()) {
            flushHeldPackets();
        }
    }

    private void flushHeldPackets() {
        if (packets.isEmpty()) return;
        List<Packet<?>> held = new ArrayList<>(packets);
        packets.clear();
        for (Packet<?> heldPacket : held) {
            PacketUtils.sendNoEvent(heldPacket);
        }
    }

    private boolean isFlightActive() {
        var fly = Client.INSTANCE.moduleManager.getModule(FlyModule.class);
        return fly != null && fly.enabled;
    }

    private boolean hasPlaceableScaffoldBlock() {
        var p = client.player;
        if (p == null) return false;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = p.getInventory().getStack(slot);
            if (!stack.isEmpty() && BlockUtils.isPlacableBlockItem(stack.getItem())) {
                return true;
            }
        }
        return false;
    }

    public boolean hasRecordedGroundPos() {
        return hasGroundPos;
    }

    /**
     * Checks whether any non-air block exists beneath the player's horizontal footprint
     * down to the world's bottom Y (supports both 1.8.9 y >= 0 and modern y >= -64 worlds).
     */
    public boolean isBlockUnder() {
        var p = client.player;
        if (p == null || client.world == null) return false;
        int bottomY = client.world.getBottomY();
        if (p.getY() < bottomY) return false;

        int startY = MathHelper.floor(p.getY() - 0.01D);
        if (startY < bottomY) return false;

        Box box = p.getBoundingBox();
        int minX = MathHelper.floor(box.minX + 0.01D);
        int maxX = MathHelper.floor(box.maxX - 0.01D);
        int minZ = MathHelper.floor(box.minZ + 0.01D);
        int maxZ = MathHelper.floor(box.maxZ - 0.01D);

        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int scanY = startY; scanY >= bottomY; --scanY) {
            for (int bx = minX; bx <= maxX; ++bx) {
                for (int bz = minZ; bz <= maxZ; ++bz) {
                    pos.set(bx, scanY, bz);
                    if (!client.world.getBlockState(pos).isAir()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public int heldPacketCount() {
        return packets.size();
    }
}
