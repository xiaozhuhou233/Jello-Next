package io.github.sst.remake.module.impl.player;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.gui.screen.notifications.Notification;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;

import java.util.Locale;

/**
 * AutoPlay module: detects clickable /play commands in chat
 * (e.g. Hypixel "Play Again") and automatically re-queues after a configurable delay.
 */
public final class AutoPlayModule extends Module {
    private final SliderSetting delay = new SliderSetting("Delay", "Seconds before queuing next game", 5, 1, 10, 1);
    private final BooleanSetting hidePrompt = new BooleanSetting("Hide Prompt", "Hide the Play Again chat message", true);

    private volatile String pendingCommand;
    private volatile long executeAtMs;

    public AutoPlayModule() {
        super("AutoPlay", "Automatically queues the next game from Play Again prompts.", Category.PLAYER);
    }

    @Override
    public void onDisable() {
        clearPending();
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        clearPending();
    }

    @Subscribe
    public void onPacket(ReceivePacketEvent event) {
        if (!enabled || !(event.packet instanceof GameMessageS2CPacket packet) || packet.overlay()) {
            return;
        }
        String command = findPlayCommand(packet.content());
        if (command == null) return;

        int delaySeconds = Math.max(1, Math.round(delay.value));
        pendingCommand = command;
        executeAtMs = System.currentTimeMillis() + delaySeconds * 1000L;

        client.execute(() -> Client.INSTANCE.notificationProcessor.send(
                new Notification("AutoPlay", "Play again in " + delaySeconds + "s")
        ));

        if (hidePrompt.value) {
            event.cancel();
        }
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        if (!enabled || event.isPost() || client.player == null || client.getNetworkHandler() == null) return;
        String command = pendingCommand;
        if (command == null || System.currentTimeMillis() < executeAtMs) return;

        pendingCommand = null;
        executeAtMs = 0L;
        String normalized = command.startsWith("/") ? command.substring(1) : command;
        if (!normalized.isBlank()) {
            client.getNetworkHandler().sendChatCommand(normalized);
        }
    }

    private void clearPending() {
        pendingCommand = null;
        executeAtMs = 0L;
    }

    public boolean hasPendingCommand() {
        return pendingCommand != null;
    }

    public String getPendingCommand() {
        return pendingCommand;
    }

    public static String findPlayCommand(Text text) {
        if (text == null) return null;
        ClickEvent clickEvent = text.getStyle().getClickEvent();
        if (clickEvent instanceof ClickEvent.RunCommand(String command)) {
            String trimmed = command == null ? "" : command.trim();
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (lower.contains("/play") || lower.startsWith("play ")) {
                return trimmed;
            }
        }
        for (Text sibling : text.getSiblings()) {
            String found = findPlayCommand(sibling);
            if (found != null) return found;
        }
        return null;
    }
}
