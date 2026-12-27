package io.github.sst.remake.mixin;

import io.github.sst.remake.Client;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import io.github.sst.remake.module.impl.combat.VelocityModule;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.util.math.Vec3d;

@Mixin(ClientPlayNetworkHandler.class)
public abstract class MixinClientPlayNetworkHandler {
    @ModifyExpressionValue(method = "onEntityVelocityUpdate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/packet/s2c/play/EntityVelocityUpdateS2CPacket;getVelocity()Lnet/minecraft/util/math/Vec3d;"))
    private Vec3d adjustLocalMotion(Vec3d original, EntityVelocityUpdateS2CPacket packet) {
        var p = MinecraftClient.getInstance().player;
        if (p == null || p.getId() != packet.getEntityId() || !Client.INSTANCE.started) return original;
        var module = Client.INSTANCE.moduleManager.getModule(VelocityModule.class);
        return (module != null && module.enabled) ? module.adjust(original) : original;
    }
}
