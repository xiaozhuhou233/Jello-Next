package io.github.sst.remake.module.impl.item;

import io.github.sst.remake.util.IMinecraft;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.screen.slot.SlotActionType;

final class InventoryActions implements IMinecraft {
    private static int lastTick = -1;

    static boolean ready(boolean inventoryOnly) {
        var p = client.player;
        if (p == null || !p.isAlive() || p.isSpectator() || p.isUsingItem() || client.interactionManager == null
                || lastTick == p.age) return false;
        if (client.currentScreen instanceof InventoryScreen || (!inventoryOnly && client.currentScreen == null))
            return p.currentScreenHandler == p.playerScreenHandler && p.playerScreenHandler.getCursorStack().isEmpty();
        return false;
    }

    static void click(int slot, int button, SlotActionType action) {
        lastTick = client.player.age;
        client.interactionManager.clickSlot(client.player.playerScreenHandler.syncId, slot, button, action, client.player);
    }
}
