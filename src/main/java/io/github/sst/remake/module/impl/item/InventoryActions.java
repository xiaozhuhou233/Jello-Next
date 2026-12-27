package io.github.sst.remake.module.impl.item;

import io.github.sst.remake.util.IMinecraft;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.screen.slot.SlotActionType;

final class InventoryActions implements IMinecraft {
    private static int lastTick = -1;

    static boolean isPlayerInventoryOpen() {
        return client.currentScreen instanceof InventoryScreen
                || client.currentScreen instanceof CreativeInventoryScreen;
    }

    static boolean ready(boolean inventoryOnly) {
        var p = client.player;
        if (p == null || !p.isAlive() || p.isSpectator() || p.isUsingItem() || client.interactionManager == null) {
            return false;
        }
        if (lastTick > p.age) {
            lastTick = -1;
        }
        if (lastTick == p.age) {
            return false;
        }
        boolean invOpen = isPlayerInventoryOpen();
        if (inventoryOnly) {
            if (!invOpen) return false;
        } else {
            if (!invOpen && client.currentScreen != null) return false;
        }
        if (client.currentScreen instanceof CreativeInventoryScreen) {
            return p.currentScreenHandler != null && p.currentScreenHandler.getCursorStack().isEmpty();
        }
        return p.currentScreenHandler == p.playerScreenHandler && p.playerScreenHandler.getCursorStack().isEmpty();
    }

    static void click(int slot, int button, SlotActionType action) {
        var p = client.player;
        if (p == null || client.interactionManager == null) return;
        lastTick = p.age;
        var prevHandler = p.currentScreenHandler;
        boolean swapped = prevHandler != p.playerScreenHandler;
        if (swapped) {
            p.currentScreenHandler = p.playerScreenHandler;
        }
        try {
            client.interactionManager.clickSlot(p.playerScreenHandler.syncId, slot, button, action, p);
        } finally {
            if (swapped) {
                p.currentScreenHandler = prevHandler;
            }
        }
    }
}
