package io.github.sst.remake.util.game.net;

import net.minecraft.client.MinecraftClient;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;

/**
 * Sends outbound packets without firing SendPacketEvent and replays delayed inbound packets
 * without re-firing ReceivePacketEvent (thread-safe across Netty IO & Render threads).
 */
public final class PacketUtils {
    private static final ThreadLocal<Integer> sendBypassDepth = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Integer> receiveBypassDepth = ThreadLocal.withInitial(() -> 0);

    private PacketUtils() {
    }

    public static void sendNoEvent(Packet<?> packet) {
        if (packet == null) return;
        var handler = MinecraftClient.getInstance().getNetworkHandler();
        if (handler == null) return;
        sendBypassDepth.set(sendBypassDepth.get() + 1);
        try {
            handler.sendPacket(packet);
        } finally {
            sendBypassDepth.set(Math.max(0, sendBypassDepth.get() - 1));
        }
    }

    @SuppressWarnings("unchecked")
    public static void applyInboundNoEvent(Packet<?> packet) {
        if (packet == null) return;
        var handler = MinecraftClient.getInstance().getNetworkHandler();
        if (handler == null) return;
        receiveBypassDepth.set(receiveBypassDepth.get() + 1);
        try {
            ((Packet<ClientPlayPacketListener>) packet).apply(handler);
        } catch (Exception ignored) {
        } finally {
            receiveBypassDepth.set(Math.max(0, receiveBypassDepth.get() - 1));
        }
    }

    public static boolean shouldBypassEvent() {
        return sendBypassDepth.get() > 0;
    }

    public static boolean shouldBypassReceive() {
        return receiveBypassDepth.get() > 0;
    }
}
