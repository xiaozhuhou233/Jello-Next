package io.github.sst.remake.mixin;

import io.github.sst.remake.event.impl.game.player.JumpEvent;
import io.github.sst.remake.module.impl.render.AnimationModule;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEntity {
    @ModifyReturnValue(method = "getHandSwingDuration", at = @At("RETURN"))
    private int customSwingTicks(int original) {
        if ((Object) this != MinecraftClient.getInstance().player) return original;
        var animation = AnimationModule.active();
        return animation == null ? original : Math.max(1, 6 + animation.swingSpeed.value.intValue());
    }

    @org.spongepowered.asm.mixin.Unique
    private float jumpYaw;

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "jump", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/LivingEntity;getYaw()F"))
    private float modifyJumpYaw(float original) {
        return (Object)this == MinecraftClient.getInstance().player ? jumpYaw : original;
    }

    @Inject(method = "jump", at = @At("HEAD"), cancellable = true)
    private void injectJump(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self != MinecraftClient.getInstance().player) return;
        var velocity = self.getVelocity();
        var jump = new Vec3d(velocity.x, self.getJumpVelocity(), velocity.z);
        JumpEvent event = new JumpEvent(self, jump, self.getYaw());
        event.call();
        jumpYaw = event.yaw;
        if (event.cancelled) ci.cancel();
        else if (!event.velocity.equals(jump)) {
            self.setVelocity(event.velocity);
            ci.cancel();
        }
    }
}
