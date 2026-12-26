package io.github.sst.remake.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import io.github.sst.remake.util.render.effect.WorldRenderCapture;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.memory.ObjectAllocator;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldRenderer.class)
public class MixinWorldRenderer {
    @Inject(method = "render", at = @At("HEAD"))
    private void jello$captureMatrices(ObjectAllocator allocator, RenderTickCounter counter,
                                       boolean shouldRenderBlockOutline, Camera camera,
                                       Matrix4f positionMatrix, Matrix4f projectionMatrix,
                                       Matrix4f projectionMatrix2, GpuBufferSlice fogBuffer,
                                       Vector4f fogColor, boolean shouldRender, CallbackInfo ci) {
        io.github.sst.remake.module.impl.render.MonetModule.beginFrame();
        WorldRenderCapture.capture(positionMatrix, projectionMatrix, camera.getCameraPos());
    }
}
