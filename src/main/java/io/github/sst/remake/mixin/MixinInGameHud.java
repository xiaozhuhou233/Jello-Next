package io.github.sst.remake.mixin;

import io.github.sst.remake.event.impl.game.render.RenderScoreboardEvent;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.module.impl.render.MvpOutroModule;
import net.minecraft.client.gui.hud.InGameHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InGameHud.class)
public class MixinInGameHud {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void hideHudDuringMvpOutro(net.minecraft.client.gui.DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter, CallbackInfo ci) {
        if (MvpOutroModule.shouldHideHud()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderStatusEffectOverlay", at = @At("HEAD"), cancellable = true)
    private void hideVanillaEffectsInAetheris(net.minecraft.client.gui.DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter, CallbackInfo ci) {
        if (VisualThemeModule.isAetheris()) {
            VisualThemeModule theme = VisualThemeModule.instance();
            if (theme == null || theme.effectHud.value) {
                ci.cancel();
            }
        }
    }

    @Inject(method = "renderScoreboardSidebar(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/scoreboard/ScoreboardObjective;)V", at = @At("HEAD"), cancellable = true)
    private void injectSidebar(net.minecraft.client.gui.DrawContext context, net.minecraft.scoreboard.ScoreboardObjective objective, CallbackInfo ci) {
        if (VisualThemeModule.shouldUseCustomScoreboard()) {
            ci.cancel();
            return;
        }
        RenderScoreboardEvent event = new RenderScoreboardEvent(context, false);
        event.call();
        if (event.cancelled) ci.cancel();
    }

    @Inject(method = "renderScoreboardSidebar(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/scoreboard/ScoreboardObjective;)V", at = @At("RETURN"))
    private void injectSidebarEnd(net.minecraft.client.gui.DrawContext context, net.minecraft.scoreboard.ScoreboardObjective objective, CallbackInfo ci) {
        new RenderScoreboardEvent(context, true).call();
    }
}
