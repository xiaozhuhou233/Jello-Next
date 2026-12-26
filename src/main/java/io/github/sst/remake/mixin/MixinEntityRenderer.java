package io.github.sst.remake.mixin;

import io.github.sst.remake.event.impl.game.render.RenderNameTagEvent;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;

@Mixin(EntityRenderer.class)
public class MixinEntityRenderer<T extends Entity> {

    @Inject(method = "hasLabel", at = @At("HEAD"), cancellable = true)
    private void injectHasLabel(T entity, double distance, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        RenderNameTagEvent event = new RenderNameTagEvent(entity);
        event.call();
        if (event.cancelled) cir.setReturnValue(false);
    }
}
