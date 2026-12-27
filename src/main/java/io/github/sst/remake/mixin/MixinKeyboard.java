package io.github.sst.remake.mixin;

import io.github.sst.remake.event.impl.window.CharEvent;
import io.github.sst.remake.event.impl.window.KeyEvent;
import net.minecraft.client.Keyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Keyboard.class)
public class MixinKeyboard {
    @Inject(method = "onKey", at = @At("HEAD"), cancellable = true)
    private void injectOnKey(long window, int action, net.minecraft.client.input.KeyInput input, CallbackInfo ci) {
        KeyEvent event = new KeyEvent(window, input.key(), input.scancode(), action, input.modifiers());
        event.call();

        if (!event.cancelled && action == org.lwjgl.glfw.GLFW.GLFW_PRESS && io.github.sst.remake.Client.INSTANCE.started) {
            var rec = io.github.sst.remake.record.ClientRecorderManager.INSTANCE;
            int recKey = rec.settings.toggleKeyCode;
            if (recKey > 0 && input.key() == recKey
                    && !io.github.sst.remake.gui.screen.aetheris.AetherisRecordPanel.isBindingHotkey()) {
                net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
                if (mc == null || !(mc.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen)) {
                    rec.toggleRecording();
                }
            }
        }

        if (event.cancelled) {
            ci.cancel();
        }
    }

    @Inject(method = "onChar", at = @At("HEAD"), cancellable = true)
    private void injectOnChar(long window, net.minecraft.client.input.CharInput input, CallbackInfo ci) {
        CharEvent event = new CharEvent(window, input.codepoint(), input.modifiers());
        event.call();

        if (event.cancelled) {
            ci.cancel();
        }
    }
}