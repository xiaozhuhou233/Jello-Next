package io.github.sst.remake.mixin;

import io.github.sst.remake.util.render.CustomSkyRenderer;
import net.minecraft.client.render.SkyRendering;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRendering.class)
public class MixinSkyRendering {
    @Inject(method = "renderTopSky", at = @At("TAIL"))
    private void jello$renderResourcePackCustomSky(int skyColor, CallbackInfo ci) {
        CustomSkyRenderer.renderCustomSkyIfPresent();
    }
}
