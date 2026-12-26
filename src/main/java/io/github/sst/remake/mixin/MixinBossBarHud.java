package io.github.sst.remake.mixin;

import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.BossBarHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BossBarHud.class)
public class MixinBossBarHud {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void hideServerBossBars(DrawContext context, CallbackInfo ci) {
        // Hypixel and other 1.8.9-based servers spawn invisible Wither entities nearby to show server promo BossBars,
        // so when Hide BossBar is enabled we unconditionally suppress BossBarHud rendering!
        if (VisualThemeModule.shouldHideServerBossBar()) {
            ci.cancel();
        }
    }
}
