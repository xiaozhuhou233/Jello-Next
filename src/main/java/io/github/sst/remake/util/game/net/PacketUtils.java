package io.github.sst.remake.util.game.net;

import net.minecraft.client.MinecraftClient;
import net.minecraft.network.packet.Packet;

/** Sends packets directly over the network connection without firing SendPacketEvent. */
public final class PacketUtils {
    private static int bypassDepth;

    private PacketUtils() {
    }

    public static void sendNoEvent(Packet<?> packet) {
        var handler = MinecraftClient.getInstance().getNetworkHandler();
        if (handler == null) return;
        bypassDepth++;
        try {
            handler.sendPacket(packet);
        } finally {
            bypassDepth--;
        }
    }

    public static boolean shouldBypassEvent() {
        return bypassDepth > 0;
    }
}
