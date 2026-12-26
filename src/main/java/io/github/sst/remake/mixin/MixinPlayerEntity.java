package io.github.sst.remake.mixin;

import io.github.sst.remake.Client;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import io.github.sst.remake.module.impl.movement.KeepSprintModule;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;

@Mixin(PlayerEntity.class)
public abstract class MixinPlayerEntity {
    @Inject(method = "knockbackTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/player/PlayerEntity;setSprinting(Z)V", shift = At.Shift.AFTER))
    private void restoreSprint(Entity target, float strength, Vec3d velocity, CallbackInfo ci) {
        var player = MinecraftClient.getInstance().player;
        if (player != (Object) this || !Client.INSTANCE.started) return;
        var module = Client.INSTANCE.moduleManager.getModule(KeepSprintModule.class);
        if (!module.enabled) return;
        double factor = (0.6 + 0.4 * module.motion.value) / 0.6;
        player.setVelocity(player.getVelocity().multiply(factor, 1, factor));
        player.setSprinting(true);
    }
}
