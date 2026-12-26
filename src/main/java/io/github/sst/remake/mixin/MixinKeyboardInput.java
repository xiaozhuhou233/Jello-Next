package io.github.sst.remake.mixin;

import io.github.sst.remake.event.impl.client.InputEvent;
import io.github.sst.remake.module.impl.movement.SprintModule;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class MixinKeyboardInput extends Input {
    @Inject(method = "tick", at = @At("RETURN"))
    private void injectTick(CallbackInfo ci) {
        var input = playerInput;
        InputEvent event = new InputEvent(movementVector.y, movementVector.x, input.jump(), input.sneak(), 0.3F);
        event.call();
        movementVector = new net.minecraft.util.math.Vec2f(event.strafe, event.forward);
        playerInput = new net.minecraft.util.PlayerInput(event.forward > 0, event.forward < 0,
                event.strafe > 0, event.strafe < 0, event.jumping, event.sneaking,
                input.sprint() || SprintModule.requested(event.forward, event.strafe, event.sneaking));
    }
}
