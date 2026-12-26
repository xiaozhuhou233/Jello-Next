package io.github.sst.remake.mixin;

import io.github.sst.remake.data.bus.State;
import io.github.sst.remake.module.impl.movement.NoSlowDownModule;
import io.github.sst.remake.module.impl.movement.SprintModule;
import io.github.sst.remake.module.impl.world.ViaFixModule;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.sst.remake.event.impl.game.player.*;
import io.github.sst.remake.storage.impl.RotationStorage;
import io.github.sst.remake.util.game.player.SwingUtils;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(ClientPlayerEntity.class)
public abstract class MixinClientPlayerEntity {
    @Unique
    private ClientPlayerTickEvent clientPlayerTickEvent;

    @Unique
    private MoveEvent moveEvent;

    @Inject(method = "tick", at = @At("HEAD"))
    private void injectTick(CallbackInfo ci) {
        clientPlayerTickEvent = new ClientPlayerTickEvent();
        clientPlayerTickEvent.call();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void injectTickEnd(CallbackInfo ci) {
        clientPlayerTickEvent.state = State.POST;
        clientPlayerTickEvent.call();
    }

    @Inject(method = "move", at = @At("HEAD"), cancellable = true)
    private void injectMove(MovementType movementType, Vec3d movement, CallbackInfo ci) {
        moveEvent = new MoveEvent(movement);
        moveEvent.call();

        if (moveEvent.cancelled) {
            ci.cancel();
        }
    }

    @ModifyArgs(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/AbstractClientPlayerEntity;move(Lnet/minecraft/entity/MovementType;Lnet/minecraft/util/math/Vec3d;)V"))
    private void injectMoveAccessVec3d(Args args) {
        args.set(1, moveEvent.movement);
    }

    @Inject(method = "swingHand(Lnet/minecraft/util/Hand;)V", at = @At("HEAD"), cancellable = true)
    private void injectSwingHand(Hand hand, CallbackInfo ci) {
        if (!SwingUtils.isSuppressed()) return;

        ci.cancel();

        var self = (ClientPlayerEntity) (Object) this;
        if (self.networkHandler != null) {
            self.networkHandler.sendPacket(new HandSwingC2SPacket(hand));
        }
    }

    @ModifyExpressionValue(method = "applyMovementSpeedFactors", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/network/ClientPlayerEntity;isUsingItem()Z"))
    private boolean slowWhileUsingItem(boolean using) {
        return using && !NoSlowDownModule.active(false);
    }

    @ModifyExpressionValue(method = "isBlockedFromSprinting", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/network/ClientPlayerEntity;isUsingItem()Z"))
    private boolean sprintWhileUsingItem(boolean using) {
        return using && !NoSlowDownModule.active(true);
    }

    @Inject(method = "tickMovement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/network/AbstractClientPlayerEntity;tickMovement()V"))
    private void applyAutoSprint(CallbackInfo ci) {
        var self = (ClientPlayerEntity) (Object) this;
        if (SprintModule.shouldForceSprint(self)) {
            self.setSprinting(true);
        }
    }

    @Inject(method = "wouldCollideAt", at = @At("HEAD"), cancellable = true)
    private void preventLegacyPartialBlockPush(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (ViaFixModule.shouldPreventPartialBlockPush((ClientPlayerEntity) (Object) this, pos)) {
            cir.setReturnValue(false);
        }
    }

    @Unique private MotionEvent motion;

    @Inject(method = "sendMovementPackets", at = @At("HEAD"))
    private void injectMovement(CallbackInfo ci) {
        var p = (ClientPlayerEntity) (Object) this;
        motion = new MotionEvent(p.getX(), p.getY(), p.getZ(), RotationStorage.yaw, RotationStorage.pitch, p.isOnGround());
        motion.call();
    }

    @Inject(method = "sendMovementPackets", at = @At("RETURN"))
    private void injectMovementEnd(CallbackInfo ci) {
        motion.state = State.POST;
        motion.call();
    }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "sendMovementPackets",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;getEntityPos()Lnet/minecraft/util/math/Vec3d;"))
    private Vec3d modifyGetEntityPos(Vec3d value) { return new Vec3d(motion.x, motion.y, motion.z); }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "sendMovementPackets",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;getX()D"))
    private double modifygetX(double value) { return motion.x; }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "sendMovementPackets",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;getY()D"))
    private double modifygetY(double value) { return motion.y; }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "sendMovementPackets",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;getZ()D"))
    private double modifygetZ(double value) { return motion.z; }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "sendMovementPackets",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;getYaw()F"))
    private float modifygetYaw(float value) { return motion.yaw; }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "sendMovementPackets",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;getPitch()F"))
    private float modifygetPitch(float value) { return motion.pitch; }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "sendMovementPackets",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;isOnGround()Z"))
    private boolean modifyisOnGround(boolean value) { return motion.onGround; }
}
