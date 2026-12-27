package io.github.sst.remake.mixin;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.gui.RearViewModule;
import io.github.sst.remake.module.impl.render.MvpOutroModule;
import io.github.sst.remake.util.porting.StateManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class MixinGameRenderer {
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "updateFovMultiplier",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/AbstractClientPlayerEntity;getFovMultiplier(ZF)F"))
    private float modifyFovMultiplier(float original) {
        var event = new io.github.sst.remake.event.impl.game.player.MovementFovEvent(original);
        event.call();
        return event.speed;
    }

    @Shadow
    @Final
    private MinecraftClient client;

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/GameRenderer;renderWorld(Lnet/minecraft/client/render/RenderTickCounter;)V"))
    private void injectRearView(net.minecraft.client.render.RenderTickCounter counter, boolean tick, CallbackInfo ci) {
        if (Client.INSTANCE.started) Client.INSTANCE.moduleManager.getModule(RearViewModule.class).capture(counter);
    }

    @Inject(method = "renderHand", at = @At("HEAD"), cancellable = true)
    private void injectRenderHand(CallbackInfo ci) {
        if (RearViewModule.RENDERING_REAR_VIEW
                || MvpOutroModule.isActiveCamera()
                || io.github.sst.remake.util.render.SmoothPerspectiveController.shouldHideFirstPersonHand()) {
            ci.cancel();
        }
    }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "renderHand",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/Perspective;isFirstPerson()Z"))
    private boolean jello$allowSyncedHandRetraction(boolean original) {
        if (original) return true;
        return io.github.sst.remake.util.render.SmoothPerspectiveController.shouldRenderTransitionHand();
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "renderHand",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/render/item/HeldItemRenderer;renderItem(FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/network/ClientPlayerEntity;I)V"))
    private void jello$applySyncedHandRetractTransform(
            net.minecraft.client.render.item.HeldItemRenderer instance,
            float tickProgress,
            net.minecraft.client.util.math.MatrixStack matrices,
            net.minecraft.client.render.command.OrderedRenderCommandQueue commandQueue,
            net.minecraft.client.network.ClientPlayerEntity player,
            int light,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        float retract = io.github.sst.remake.util.render.SmoothPerspectiveController.getHandRetractProgress();
        if (retract > 0.0005F) {
            // Smooth linear-weighted cubic curve across full camera travel so hand glides down/up in exact lockstep
            float eased = retract * (0.45F + 0.55F * retract * (3.0F - 2.0F * retract));
            matrices.push();
            matrices.translate(0.0F, -0.54F * eased, 0.08F * eased);
            original.call(instance, tickProgress, matrices, commandQueue, player, light);
            matrices.pop();
            return;
        }
        original.call(instance, tickProgress, matrices, commandQueue, player, light);
    }

    @com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "getFov", at = @At("RETURN"))
    private float rearFov(float fov) {
        if (RearViewModule.RENDERING_REAR_VIEW) return 114f;
        MvpOutroModule mvp = MvpOutroModule.active();
        if (mvp != null && mvp.isCameraActive()) {
            return Math.max(30.0f, fov + mvp.currentFovOffset());
        }
        return fov;
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V"))
    private void injectWorldOverlays(net.minecraft.client.render.RenderTickCounter counter, boolean tick, CallbackInfo ci) {
        if (!Client.INSTANCE.started) return;
        float delta = counter.getTickProgress(false);
        StateManager.renderWorldOverlays(client, delta);
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;incrementFrame()V"))
    private void injectRender(net.minecraft.client.render.RenderTickCounter counter, boolean tick, CallbackInfo ci) {
        if (!Client.INSTANCE.started) return;
        float delta = counter.getTickProgress(false);
        StateManager.renderFrame(client, delta, tick);
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/WorldRenderer;drawEntityOutlinesFramebuffer()V",
            shift = At.Shift.AFTER))
    private void injectWorldPostProcess(net.minecraft.client.render.RenderTickCounter counter, boolean tick, CallbackInfo ci) {
        if (!Client.INSTANCE.started || client.world == null || client.player == null) return;
        if (!io.github.sst.remake.module.impl.render.WorldEffectModule.needsWorldPostProcess()) return;
        io.github.sst.remake.util.render.effect.WorldRenderCapture.fire(client, counter);
    }

    @Inject(method = "renderWorld", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/WorldRenderer;render(Lnet/minecraft/client/util/memory/ObjectAllocator;Lnet/minecraft/client/render/RenderTickCounter;ZLnet/minecraft/client/render/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V",
            shift = At.Shift.AFTER))
    private void captureWorldDepth(net.minecraft.client.render.RenderTickCounter counter, CallbackInfo ci) {
        if (!Client.INSTANCE.started || client.world == null || client.player == null) return;
        if (!io.github.sst.remake.module.impl.render.WorldEffectModule.needsWorldPostProcess()) return;
        io.github.sst.remake.util.render.effect.WorldDepthSnapshot.capture(client);
    }
}
