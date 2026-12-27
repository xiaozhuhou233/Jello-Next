package io.github.sst.remake.mixin;

import io.github.sst.remake.record.GameAudioCapture;
import net.minecraft.client.sound.SoundListener;
import net.minecraft.client.sound.SoundListenerTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SoundListener.class)
public abstract class MixinSoundListener {
    @Inject(method = "setTransform", at = @At("HEAD"))
    private void jello$onSetTransform(SoundListenerTransform transform, CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onListenerTransform(transform);
    }
}
