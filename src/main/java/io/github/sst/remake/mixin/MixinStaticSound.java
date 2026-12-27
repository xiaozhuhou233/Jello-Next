package io.github.sst.remake.mixin;

import io.github.sst.remake.record.GameAudioCapture;
import net.minecraft.client.sound.StaticSound;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteBuffer;

@Mixin(StaticSound.class)
public abstract class MixinStaticSound {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void jello$captureStaticPcm(ByteBuffer sample, AudioFormat format, CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onStaticSoundCreated((StaticSound) (Object) this, sample, format);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void jello$releaseStaticPcm(CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onStaticSoundClosed((StaticSound) (Object) this);
    }
}
