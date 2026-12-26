package io.github.sst.remake.module.impl.combat;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.player.MotionEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.PotionItem;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;

import java.util.ArrayList;
import java.util.List;

/**
 * AutoHeal module: throws the best splash Regeneration potion when health is low
 * and a splash Speed potion when the effect is missing, while no KillAura target is set.
 */
public final class AutoPotModule extends Module {
    private final BooleanSetting healthPot = new BooleanSetting("Health Pot", "Throw a regeneration potion when health is low", true);
    private final BooleanSetting speedPot = new BooleanSetting("Speed Pot", "Throw a speed potion when the effect is missing", true);
    private final SliderSetting potHealth = new SliderSetting("Pot Health", "Health at or below which to use a health potion", 15, 3, 20, 1);

    private long nextUse;
    private boolean potting;
    private int lastSlot = -1;

    public AutoPotModule() {
        super("AutoPot", "Throws splash potions when needed.", Category.COMBAT);
    }

    @Override
    public void onEnable() {
        potting = false;
        lastSlot = -1;
        nextUse = System.currentTimeMillis() + 1000L;
    }

    @Override
    public void onDisable() {
        var p = client.player;
        if (p != null && lastSlot != -1) {
            selectSlot(lastSlot);
        }
        potting = false;
        lastSlot = -1;
    }

    @Subscribe
    public void onReceivePacket(ReceivePacketEvent event) {
        if (event.packet instanceof PlayerPositionLookS2CPacket) {
            nextUse = System.currentTimeMillis() + 1000L;
        }
    }

    @Subscribe(priority = Priority.HIGH)
    public void onMotion(MotionEvent event) {
        if (Client.INSTANCE.moduleManager.isBridgeActive()) {
            if (potting) {
                var p = client.player;
                if (p != null && lastSlot != -1) selectSlot(lastSlot);
                potting = false;
                lastSlot = -1;
            }
            return;
        }
        if (!event.isPre()) {
            finishPotting();
            return;
        }
        var p = client.player;
        if (p == null || client.world == null || client.interactionManager == null) return;
        if (p.currentScreenHandler != p.playerScreenHandler) return;
        if (System.currentTimeMillis() < nextUse) return;
        var aura = Client.INSTANCE.moduleManager.getModule(KillAuraModule.class);
        if (aura != null && aura.target != null) return;
        if (potting || !p.isOnGround()) return;

        int slot = getSlot();
        boolean trigger = false;
        if (healthPot.value && !p.hasStatusEffect(StatusEffects.REGENERATION)
                && p.getHealth() <= potHealth.value && hasPot(StatusEffects.REGENERATION)) {
            int source = findPot(StatusEffects.REGENERATION, slot);
            if (source != -1) swap(source, slot);
            trigger = true;
        } else if (speedPot.value && !p.hasStatusEffect(StatusEffects.SPEED) && hasPot(StatusEffects.SPEED)) {
            int source = findPot(StatusEffects.SPEED, slot);
            if (source != -1) swap(source, slot);
            trigger = true;
        }
        if (!trigger) return;

        potting = true;
        nextUse = System.currentTimeMillis() + 1000L;
        lastSlot = p.getInventory().getSelectedSlot();
        selectSlot(slot);
        p.setVelocity(p.getVelocity().x, 0.051011199999D, p.getVelocity().z);
        event.pitch = 90.0F;
    }

    private void finishPotting() {
        if (!potting) return;
        var p = client.player;
        if (p != null) {
            if (p.isOnGround() && p.getMainHandStack().isOf(Items.SPLASH_POTION) && client.interactionManager != null) {
                float previousPitch = p.getPitch();
                p.setPitch(90.0F);
                var result = client.interactionManager.interactItem(p, Hand.MAIN_HAND);
                p.setPitch(previousPitch);
                if (result.isAccepted()) {
                    client.gameRenderer.firstPersonRenderer.resetEquipProgress(Hand.MAIN_HAND);
                }
            }
            if (lastSlot != -1) selectSlot(lastSlot);
        }
        potting = false;
        lastSlot = -1;
    }

    private int getSlot() {
        int slot = 8;
        var handler = client.player.playerScreenHandler;
        for (int i = 36; i < 45; i++) {
            var stack = handler.getSlot(i).getStack();
            if (stack.isEmpty()) {
                slot = i - 36;
                break;
            } else if (stack.getItem() instanceof PotionItem) {
                slot = i - 36;
                break;
            }
        }
        return slot;
    }

    private void swap(int sourceSlot, int hotbarSlot) {
        var p = client.player;
        if (client.interactionManager == null) return;
        client.interactionManager.clickSlot(p.playerScreenHandler.syncId, sourceSlot, hotbarSlot, SlotActionType.SWAP, p);
    }

    private void selectSlot(int slot) {
        var p = client.player;
        if (p == null) return;
        p.getInventory().setSelectedSlot(slot);
        if (client.getNetworkHandler() != null) {
            client.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
        }
    }

    private boolean hasPot(RegistryEntry<StatusEffect> effect) {
        var handler = client.player.playerScreenHandler;
        for (int i = 9; i < 45; i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (!isSplashPotion(stack)) continue;
            List<StatusEffectInstance> effects = effects(stack);
            if (effects.size() == 1 && effects.get(0).getEffectType().value() == effect.value() && isBestPot(stack)) {
                return true;
            }
        }
        return false;
    }

    private int findPot(RegistryEntry<StatusEffect> effect, int targetSlot) {
        var handler = client.player.playerScreenHandler;
        for (int i = 9; i < 45; i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (!isSplashPotion(stack)) continue;
            List<StatusEffectInstance> effects = effects(stack);
            if (effects.size() == 1 && effects.get(0).getEffectType().value() == effect.value() && isBestPot(stack)) {
                if (36 + targetSlot != i) return i;
            }
        }
        return -1;
    }

    private boolean isBestPot(ItemStack stack) {
        List<StatusEffectInstance> effects = effects(stack);
        if (effects.size() != 1) return false;
        StatusEffectInstance effect = effects.get(0);
        int amplifier = effect.getAmplifier();
        int duration = effect.getDuration();
        var handler = client.player.playerScreenHandler;
        for (int i = 9; i < 45; i++) {
            ItemStack other = handler.getSlot(i).getStack();
            if (!isSplashPotion(other)) continue;
            for (StatusEffectInstance o : effects(other)) {
                if (o.getEffectType().value() != effect.getEffectType().value()) continue;
                if (o.getAmplifier() > amplifier) return false;
                if (o.getAmplifier() == amplifier && o.getDuration() > duration) return false;
            }
        }
        return true;
    }

    private boolean isSplashPotion(ItemStack stack) {
        return stack.isOf(Items.SPLASH_POTION);
    }

    private List<StatusEffectInstance> effects(ItemStack stack) {
        var contents = stack.get(DataComponentTypes.POTION_CONTENTS);
        if (contents == null) return List.of();
        List<StatusEffectInstance> list = new ArrayList<>();
        for (StatusEffectInstance effect : contents.getEffects()) {
            list.add(effect);
        }
        return list;
    }
}
