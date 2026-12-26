package io.github.sst.remake.util.client;

import net.minecraft.client.gui.hud.ChatHudLine;

import java.util.List;

/**
 * Clean accessor bridge into Minecraft 1.21.11's {@link net.minecraft.client.gui.hud.ChatHud}
 * for the unified frosted-glass custom Chat HUD.
 */
public interface IChatHudAccessor {
    List<ChatHudLine.Visible> jello$getVisibleMessages();

    int jello$getScrolledLines();

    int jello$getChatWidth();

    boolean jello$isChatHidden();
}
