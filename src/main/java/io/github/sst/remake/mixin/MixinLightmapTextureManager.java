package io.github.sst.remake.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.sst.remake.module.impl.render.FullBrightModule;
import net.minecraft.client.render.LightmapTextureManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LightmapTextureManager.class)
public class MixinLightmapTextureManager {
    @ModifyExpressionValue(method = "update", at = @At(value = "INVOKE", target = "Ljava/lang/Double;floatValue()F", ordinal = 1))
    private float modifyGamma(float original) {
        return FullBrightModule.active ? 1000f : original;
    }
}
