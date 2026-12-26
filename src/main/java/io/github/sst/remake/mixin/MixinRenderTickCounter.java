package io.github.sst.remake.mixin;

import io.github.sst.remake.util.client.TimerSpeedAccess;
import net.minecraft.client.render.RenderTickCounter;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RenderTickCounter.Dynamic.class)
public class MixinRenderTickCounter implements TimerSpeedAccess {
    @Unique
    private float timerSpeed = 1.0f;

    @Override
    public float getTimerSpeed() {
        return timerSpeed;
    }

    @Override
    public void setTimerSpeed(float speed) {
        timerSpeed = speed;
    }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(
            method = "beginRenderTick(J)I",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/render/RenderTickCounter$Dynamic;dynamicDeltaTicks:F", opcode = Opcodes.GETFIELD))
    private float scaleTicks(float value) {
        return value * timerSpeed;
    }
}
