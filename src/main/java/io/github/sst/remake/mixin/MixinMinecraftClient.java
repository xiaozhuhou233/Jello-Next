package io.github.sst.remake.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.combat.KillAuraModule;
import io.github.sst.remake.data.bus.State;
import io.github.sst.remake.event.impl.OpenScreenEvent;
import io.github.sst.remake.event.impl.PreOpenScreenEvent;
import io.github.sst.remake.event.impl.client.ActionEvent;
import io.github.sst.remake.event.impl.game.EndTickEvent;
import io.github.sst.remake.event.impl.game.RenderLoopEvent;
import io.github.sst.remake.event.impl.game.RunLoopEvent;
import io.github.sst.remake.event.impl.game.StartTickEvent;
import io.github.sst.remake.event.impl.game.player.RotateEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.event.impl.window.WindowResizeEvent;
import io.github.sst.remake.storage.impl.RotationStorage;
import io.github.sst.remake.util.game.combat.RotationUtils;
import io.github.sst.remake.util.game.combat.data.Rotation;
import io.github.sst.remake.util.game.player.SwingUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftClient.class)
public abstract class MixinMinecraftClient {
    @Unique
    private RunLoopEvent runLoopEvent;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void injectStart(CallbackInfo ci) {
        Client.INSTANCE.start();
        if (Client.INSTANCE.started) new OpenScreenEvent().call();
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void injectStop(CallbackInfo ci) {
        Client.INSTANCE.shutdown();
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void injectCloseTail(CallbackInfo ci) {
        Client.INSTANCE.shutdown();
        // Guarantee the JVM never lingers in background due to third-party non-daemon threads (Discord RPC / HTTP / audio)
        Thread exitWatchdog = new Thread(() -> {
            try {
                Thread.sleep(1500L);
            } catch (InterruptedException ignored) {
            }
            Runtime.getRuntime().halt(0);
        }, "Jello-Exit-Watchdog");
        exitWatchdog.setDaemon(true);
        exitWatchdog.start();
    }

    @Inject(method = "run", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MinecraftClient;render(Z)V"))
    private void injectRun(CallbackInfo ci) {
        runLoopEvent = new RunLoopEvent();
        runLoopEvent.call();
    }

    @Inject(method = "run", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MinecraftClient;render(Z)V", shift = At.Shift.AFTER))
    private void injectAfterRun(CallbackInfo ci) {
        runLoopEvent.state = State.POST;
        runLoopEvent.call();
    }

    @Inject(method = "onResolutionChanged", at = @At("RETURN"))
    private void injectResolutionChange(CallbackInfo ci) {
        if (Client.INSTANCE.started) new WindowResizeEvent().call();
    }

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void injectOpenScreenHead(Screen screen, CallbackInfo ci) {
        if (!Client.INSTANCE.started) return;
        PreOpenScreenEvent event = new PreOpenScreenEvent(screen);
        event.call();
        if (event.cancelled) {
            ci.cancel();
        }
    }

    @Inject(method = "setScreen", at = @At("RETURN"))
    private void injectOpenScreen(CallbackInfo ci) {
        if (Client.INSTANCE.started) new OpenScreenEvent().call();
    }

    @Inject(method = "joinWorld", at = @At(value = "HEAD"))
    private void injectJoinWorld(CallbackInfo ci) {
        RotationStorage.active = RotationStorage.wasActive = false;
        new LoadWorldEvent().call();
    }

    @ModifyReturnValue(method = "getWindowTitle", at = @At("RETURN"))
    private String modifyWindowTitle(String original) {
        return "Jello for Sigma " + Client.VERSION + " | " + original;
    }

    @Inject(method = "handleInputEvents", at = @At("HEAD"))
    private void injectHandleInputs(CallbackInfo ci) {
        new ActionEvent().call();
    }

    @Inject(at = @At("HEAD"), method = "render")
    private void injectRender(CallbackInfo info) {
        new RenderLoopEvent().call();
    }

    @Inject(at = @At("HEAD"), method = "tick")
    private void injectTick(CallbackInfo info) {
        new StartTickEvent().call();
    }

    @Inject(at = @At("RETURN"), method = "tick")
    private void injectTickReturn(CallbackInfo info) {
        new EndTickEvent().call();
        SwingUtils.endTick();
    }

    @WrapOperation(method = "handleInputEvents", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/network/ClientPlayerInteractionManager;stopUsingItem(Lnet/minecraft/entity/player/PlayerEntity;)V"))
    private void keepKillAuraAutoBlock(ClientPlayerInteractionManager interactionManager, PlayerEntity player, Operation<Void> original) {
        if (Client.INSTANCE.started) {
            KillAuraModule killAura = Client.INSTANCE.moduleManager.getModule(KillAuraModule.class);
            if (killAura != null && killAura.shouldSuppressVanillaRelease()) return;
        }
        original.call(interactionManager, player);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void injectRotate(CallbackInfo ci) {
        ClientPlayerEntity player = MinecraftClient.getInstance().player;
        if (player != null) {
            float cameraYaw = player.getYaw(), cameraPitch = player.getPitch();
            RotateEvent event = new RotateEvent(cameraYaw, cameraPitch);
            event.call();

            Rotation correct = RotationUtils.applyGcdFix(
                    RotationStorage.yaw, RotationStorage.pitch,
                    event.yaw, event.pitch
            );

            RotationStorage.wasActive = RotationStorage.active;
            RotationStorage.active = event.yaw != cameraYaw || event.pitch != cameraPitch;
            RotationStorage.lastYaw = RotationStorage.yaw;
            RotationStorage.lastPitch = RotationStorage.pitch;
            RotationStorage.yaw = correct.yaw;
            RotationStorage.pitch = correct.pitch;
        }
    }
}