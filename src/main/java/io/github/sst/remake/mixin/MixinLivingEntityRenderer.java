package io.github.sst.remake.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.sst.remake.storage.impl.RotationStorage;
import io.github.sst.remake.util.cosmetics.CosmeticRenderer;
import io.github.sst.remake.util.playermotion.PlayerMotionRenderer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.Model;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.command.ModelCommandRenderer;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class MixinLivingEntityRenderer {
    @Inject(method = "updateRenderState(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"))
    private void renderModuleAim(LivingEntity entity, LivingEntityRenderState state, float delta, CallbackInfo ci) {
        var mc = MinecraftClient.getInstance();
        if (entity != mc.player || mc.currentScreen != null || entity.isSleeping()
                || (!RotationStorage.active && !RotationStorage.wasActive)) return;

        // Animate only this frame's model. Never overwrite player or camera rotations.
        float yaw = MathHelper.lerpAngleDegrees(delta, RotationStorage.lastYaw, RotationStorage.yaw);
        float pitch = MathHelper.lerp(delta, RotationStorage.lastPitch, RotationStorage.pitch);
        float relative = MathHelper.wrapDegrees(yaw - state.bodyYaw);
        state.relativeHeadYaw = Math.clamp(relative, -55f, 55f);
        state.bodyYaw = yaw - state.relativeHeadYaw;
        state.pitch = Math.clamp(pitch, -90f, 90f);
    }

    /**
     * While PlayerMotion plays an emote on the local player, replace the vanilla
     * player model submission with the skinned BOBJ emote model.
     */
    @WrapOperation(
            method = "render(Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/render/state/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/RenderLayer;IIILnet/minecraft/client/texture/Sprite;ILnet/minecraft/client/render/command/ModelCommandRenderer$CrumblingOverlayCommand;)V")
    )
    private void jello$playerMotionModel(OrderedRenderCommandQueue queue, Model<?> model, Object state, MatrixStack matrices,
                                         RenderLayer layer, int light, int overlay, int color, Sprite sprite,
                                         int outlineColor, ModelCommandRenderer.CrumblingOverlayCommand crumbling,
                                         Operation<Void> original) {
        if (state instanceof PlayerEntityRenderState playerState) {
            if (PlayerMotionRenderer.tryRender(playerState, matrices, queue, light, overlay, color)) {
                return;
            }
            original.call(queue, model, state, matrices, layer, light, overlay, color, sprite, outlineColor, crumbling);
            CosmeticRenderer.render(playerState, matrices, queue, light, overlay, color);
            return;
        }
        original.call(queue, model, state, matrices, layer, light, overlay, color, sprite, outlineColor, crumbling);
    }
}
