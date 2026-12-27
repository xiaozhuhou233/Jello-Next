package io.github.sst.remake.mixin;

import io.github.sst.remake.record.GameAudioCapture;
import net.minecraft.client.sound.AudioStream;
import net.minecraft.client.sound.Source;
import net.minecraft.client.sound.StaticSound;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Source.class)
public abstract class MixinSource {
    @Inject(method = "setBuffer", at = @At("HEAD"))
    private void jello$onSetBuffer(StaticSound sound, CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourceBuffer((Source) (Object) this, sound);
    }

    @ModifyVariable(method = "setStream", at = @At("HEAD"), argsOnly = true)
    private AudioStream jello$onSetStream(AudioStream stream) {
        return GameAudioCapture.INSTANCE.wrapAudioStream((Source) (Object) this, stream);
    }

    @Inject(method = "play", at = @At("HEAD"))
    private void jello$onPlay(CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourcePlay((Source) (Object) this);
    }

    @Inject(method = "pause", at = @At("HEAD"))
    private void jello$onPause(CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourcePause((Source) (Object) this);
    }

    @Inject(method = "resume", at = @At("HEAD"))
    private void jello$onResume(CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourceResume((Source) (Object) this);
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void jello$onStop(CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourceStop((Source) (Object) this);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void jello$onClose(CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourceClose((Source) (Object) this);
    }

    @Inject(method = "setPosition", at = @At("HEAD"))
    private void jello$onSetPosition(Vec3d pos, CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourcePosition((Source) (Object) this, pos);
    }

    @Inject(method = "setVolume", at = @At("HEAD"))
    private void jello$onSetVolume(float volume, CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourceVolume((Source) (Object) this, volume);
    }

    @Inject(method = "setPitch", at = @At("HEAD"))
    private void jello$onSetPitch(float pitch, CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourcePitch((Source) (Object) this, pitch);
    }

    @Inject(method = "setLooping", at = @At("HEAD"))
    private void jello$onSetLooping(boolean looping, CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourceLooping((Source) (Object) this, looping);
    }

    @Inject(method = "setRelative", at = @At("HEAD"))
    private void jello$onSetRelative(boolean relative, CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourceRelative((Source) (Object) this, relative);
    }

    @Inject(method = "setAttenuation", at = @At("HEAD"))
    private void jello$onSetAttenuation(float attenuation, CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourceAttenuation((Source) (Object) this, attenuation);
    }

    @Inject(method = "disableAttenuation", at = @At("HEAD"))
    private void jello$onDisableAttenuation(CallbackInfo ci) {
        GameAudioCapture.INSTANCE.onSourceDisableAttenuation((Source) (Object) this);
    }
}
