package io.github.sst.remake.mixin;

import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.util.client.IChatHudAccessor;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ChatHud.class)
public abstract class MixinChatHud implements IChatHudAccessor {
    @Shadow
    @Final
    private List<ChatHudLine.Visible> visibleMessages;

    @Shadow
    private int scrolledLines;

    @Shadow
    private int getWidth() {
        return 320;
    }

    @Shadow
    private boolean isChatHidden() {
        return false;
    }

    @Override
    public List<ChatHudLine.Visible> jello$getVisibleMessages() {
        return this.visibleMessages;
    }

    @Override
    public int jello$getScrolledLines() {
        return this.scrolledLines;
    }

    @Override
    public int jello$getChatWidth() {
        return this.getWidth();
    }

    @Override
    public boolean jello$isChatHidden() {
        return this.isChatHidden();
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/font/TextRenderer;IIIZZ)V",
            at = @At("HEAD"), cancellable = true)
    private void cancelVanillaChatInAetheris(DrawContext context, TextRenderer textRenderer,
                                             int currentTick, int mouseX, int mouseY,
                                             boolean interactable, boolean bl, CallbackInfo ci) {
        if (VisualThemeModule.shouldUseCustomChat()) {
            ci.cancel();
        }
    }
}
