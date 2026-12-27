package io.github.sst.remake.mixin;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.combat.CriticalsModule;
import io.github.sst.remake.storage.impl.RotationStorage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientPlayerInteractionManager.class)
public abstract class MixinClientPlayerInteractionManager {
    @Unique private boolean syncedInteractRotation;
    @Unique private float savedInteractYaw;
    @Unique private float savedInteractPitch;

    @Inject(method = "attackEntity", at = @At("HEAD"))
    private void timeCriticalHit(PlayerEntity player, Entity target, CallbackInfo ci) {
        if (player != MinecraftClient.getInstance().player || !Client.INSTANCE.started) return;
        CriticalsModule criticals = Client.INSTANCE.moduleManager.getModule(CriticalsModule.class);
        if (criticals != null) criticals.onAttack(target);
    }

    @Inject(method = "interactItem", at = @At("HEAD"))
    private void syncInteractItemRotationHead(PlayerEntity player, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
        syncedInteractRotation = false;
        if (player != MinecraftClient.getInstance().player || !Client.INSTANCE.started) return;
        if (RotationStorage.active) {
            savedInteractYaw = player.getYaw();
            savedInteractPitch = player.getPitch();
            player.setYaw(RotationStorage.yaw);
            player.setPitch(RotationStorage.pitch);
            syncedInteractRotation = true;
        }
    }

    @Inject(method = "interactItem", at = @At("RETURN"))
    private void syncInteractItemRotationTail(PlayerEntity player, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
        if (syncedInteractRotation && player != null) {
            player.setYaw(savedInteractYaw);
            player.setPitch(savedInteractPitch);
            syncedInteractRotation = false;
        }
    }
}
