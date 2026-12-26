package io.github.sst.remake.mixin;

import io.github.sst.remake.util.playermotion.PlayerMotionRenderer;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerEntityRenderer.class)
public abstract class MixinPlayerEntityRenderer {
    /** Jello Nametags replaces the vanilla floating player name label entirely while the module is enabled. */
    @Inject(method = "renderLabelIfPresent(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/render/state/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true)
    private void jello$replaceVanillaNameLabel(PlayerEntityRenderState state,
                                               net.minecraft.client.util.math.MatrixStack matrices,
                                               net.minecraft.client.render.command.OrderedRenderCommandQueue queue,
                                               net.minecraft.client.render.state.CameraRenderState camera,
                                               org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        var cm = io.github.sst.remake.Client.INSTANCE.moduleManager;
        if (cm == null) return;
        var nt = cm.getModule(io.github.sst.remake.module.impl.render.NametagsModule.class);
        if (nt != null && nt.enabled) {
            ci.cancel();
        }
    }

    /** Hide armor/cape/held-item features while the player model is replaced by an emote. */
    @Inject(method = "shouldRenderFeatures(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;)Z",
            at = @At("HEAD"), cancellable = true)
    private void jello$hideFeaturesDuringMotion(PlayerEntityRenderState state, CallbackInfoReturnable<Boolean> cir) {
        if (PlayerMotionRenderer.isRenderingState(state)) {
            cir.setReturnValue(false);
        }
    }
}
