package io.github.sst.remake.module.impl.item;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.*;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.ModuleScope;
import io.github.sst.remake.setting.impl.*;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;

public final class AutoArmorModule extends Module {
    public AutoArmorModule() {
        this(ModuleScope.HVH);
    }

    public AutoArmorModule(ModuleScope scope) {
        super("AutoArmor", "Equips better armor and stores replaced items.", Category.ITEM, scope);
    }

    private final BooleanSetting inventoryOnly = new BooleanSetting("Inventory Only", "Only when your inventory is open", false);
    private final SliderSetting delay = new SliderSetting("Delay", "Milliseconds between actions", 50, 0, 1000, 10);
    private long nextClick;

    @Subscribe
    public void tick(ClientPlayerTickEvent e) {
        if (e.isPost() || System.nanoTime() < nextClick || !InventoryActions.ready(inventoryOnly.value)) return;
        if (!InventoryActions.isPlayerInventoryOpen() && Client.INSTANCE.moduleManager.isAutoBridgeActive()) return;
        // Wait until InvManager finishes deciding/sorting kept items and dropping trash before equipping armor
        InvManagerModule invManager = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(InvManagerModule.class) : null;
        if (invManager != null && invManager.hasPendingSortOrClean()) return;
        var p = client.player;
        var handler = p.playerScreenHandler;
        for (int armor = 5; armor <= 8; armor++) {
            var slot = handler.getSlot(armor);
            var equipped = slot.getStack();
            if (!equipped.isEmpty() && (!slot.canTakeItems(p) || equipped.isOf(Items.ELYTRA)
                    || p.getInventory().getEmptySlot() < 0)) continue;
            float best = InventoryScores.getArmorScore(equipped);
            int replacement = -1;
            for (int i = 9; i < 45; i++) {
                var stack = handler.getSlot(i).getStack();
                if (stack.isEmpty() || !slot.canInsert(stack) || stack.isOf(Items.ELYTRA)) continue;
                var enchants = stack.getEnchantments();
                if (enchants.getEnchantments().stream().anyMatch(key -> key.matchesKey(Enchantments.BINDING_CURSE))) continue;
                float score = InventoryScores.getArmorScore(stack);
                if (score > best) {
                    best = score;
                    replacement = i;
                }
            }
            if (replacement >= 0) {
                InventoryActions.click(equipped.isEmpty() ? replacement : armor, 0, SlotActionType.QUICK_MOVE);
                nextClick = System.nanoTime() + delay.value.longValue() * 1_000_000;
                return;
            }
        }
    }
}
