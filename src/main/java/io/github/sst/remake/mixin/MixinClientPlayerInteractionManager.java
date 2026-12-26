package io.github.sst.remake.mixin;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.combat.CriticalsModule;
import io.github.sst.remake.module.impl.world.ViaFixModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.screen.slot.SlotActionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayerInteractionManager.class)
public abstract class MixinClientPlayerInteractionManager {
    @Inject(method = "attackEntity", at = @At("HEAD"))
    private void timeCriticalHit(PlayerEntity player, Entity target, CallbackInfo ci) {
        if (player != MinecraftClient.getInstance().player || !Client.INSTANCE.started) return;
        CriticalsModule criticals = Client.INSTANCE.moduleManager.getModule(CriticalsModule.class);
        if (criticals != null) criticals.onAttack(target);
    }

    @Inject(method = "clickSlot", at = @At("HEAD"), cancellable = true)
    private void guardLegacyContainerClick(int syncId, int slotId, int button, SlotActionType actionType, PlayerEntity player, CallbackInfo ci) {
        if (player == null || player != MinecraftClient.getInstance().player || !Client.INSTANCE.started) return;
        if (ViaFixModule.shouldCancelRedundantContainerClick(player.currentScreenHandler, slotId, button, actionType, player)) {
            ci.cancel();
        }
    }
}
