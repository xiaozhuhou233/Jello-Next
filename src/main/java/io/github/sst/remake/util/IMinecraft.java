package io.github.sst.remake.util;

import io.github.sst.remake.Client;
import io.github.sst.remake.util.client.TimerSpeedAccess;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.packet.Packet;
import net.minecraft.text.Text;

public interface IMinecraft {
    MinecraftClient client = MinecraftClient.getInstance();

    default float getTimer() {
        return ((TimerSpeedAccess) client.getRenderTickCounter()).getTimerSpeed();
    }

    default void setTimer(float speed) {
        ((TimerSpeedAccess) client.getRenderTickCounter()).setTimerSpeed(speed);
    }

    default void addChatMessage(String text) {
        text = "&7[&6Sigma&7] &7:: &r" + text;
        text = text.replace('&', '§');
        client.inGameHud.getChatHud().addMessage(Text.of(text));
    }

    default void sendPacket(Packet<?> packet) {
        if (client.player == null) {
            Client.LOGGER.error("Failed to send packet {}, player is null!", packet);
            return;
        }

        client.player.networkHandler.sendPacket(packet);
    }

    default void sendChatMessage(String text) {
        if (client.player != null) client.player.networkHandler.sendChatMessage(text);
    }
}