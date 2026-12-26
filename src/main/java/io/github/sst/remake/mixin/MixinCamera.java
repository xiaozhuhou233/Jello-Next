package io.github.sst.remake.mixin;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.gui.RearViewModule;
import io.github.sst.remake.module.impl.render.MvpOutroModule;
import io.github.sst.remake.util.render.SmoothPerspectiveController;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinCamera {
    @Shadow private boolean thirdPerson;
    @Shadow private float cameraY;
    @Shadow private float lastCameraY;
    @Shadow private float yaw;
    @Shadow private float pitch;

    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Shadow protected abstract void setPos(double x, double y, double z);
    @Shadow protected abstract void moveBy(float f, float g, float h);
    @Shadow private float clipToSpace(float desiredCameraDistance) {
        throw new AssertionError();
    }

    @Inject(method = "update", at = @At("HEAD"))
    private void jello$tickSmoothPerspective(World area, Entity focusedEntity, boolean thirdPerson,
                                             boolean inverseView, float tickProgress, CallbackInfo ci) {
        SmoothPerspectiveController.update(focusedEntity, thirdPerson, inverseView);
    }

    @ModifyArg(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/Camera;clipToSpace(F)F"), index = 0)
    private float jello$scaleSmoothThirdPersonDistance(float desiredCameraDistance) {
        return SmoothPerspectiveController.scaleThirdPersonDistance(desiredCameraDistance);
    }

    @Inject(method = "update", at = @At("TAIL"))
    private void jello$applyMvpCamera(World area, Entity focusedEntity, boolean thirdPerson,
                                      boolean inverseView, float tickProgress, CallbackInfo ci) {
        if (!Client.INSTANCE.started || RearViewModule.RENDERING_REAR_VIEW) return;
        if (focusedEntity != MinecraftClient.getInstance().player) return;

        MvpOutroModule mvp = MvpOutroModule.active();
        if (mvp != null && mvp.isCameraActive()) {
            SmoothPerspectiveController.reset();
            MvpOutroModule.CameraShot shot = mvp.sampleCamera();
            if (shot == null) return;

            this.thirdPerson = true;
            double pivotX = MathHelper.lerp(tickProgress, focusedEntity.lastX, focusedEntity.getX());
            double pivotY = MathHelper.lerp(tickProgress, focusedEntity.lastY, focusedEntity.getY())
                    + MathHelper.lerp(tickProgress, this.lastCameraY, this.cameraY)
                    + shot.pivotYOffset;
            double pivotZ = MathHelper.lerp(tickProgress, focusedEntity.lastZ, focusedEntity.getZ());

            this.setRotation(shot.yaw, shot.pitch);
            this.setPos(pivotX, pivotY, pivotZ);
            this.moveBy(-this.clipToSpace(shot.distance), shot.verticalOffset, shot.lateralOffset);
            return;
        }

        // Smoothly pull the camera back into the player's eyes when returning from 3rd person to 1st person
        if (!thirdPerson && SmoothPerspectiveController.isZoomingIntoFirstPerson()) {
            this.thirdPerson = true;
            if (SmoothPerspectiveController.isActiveInverseView()) {
                this.setRotation(this.yaw + 180.0F, -this.pitch);
            }
            this.moveBy(-this.clipToSpace(SmoothPerspectiveController.getZoomInDistance()), 0.0F, 0.0F);
        }
    }
}
