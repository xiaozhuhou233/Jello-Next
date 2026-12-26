package io.github.sst.remake.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.combat.KillAuraModule;
import io.github.sst.remake.module.impl.render.AnimationModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.consume.UseAction;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HeldItemRenderer.class)
public abstract class MixinHeldItemRenderer {
    @Shadow private ItemStack mainHand;
    @Shadow private ItemStack offHand;
    @Shadow private float equipProgressMainHand;
    @Shadow private float lastEquipProgressMainHand;
    @Shadow private float equipProgressOffHand;
    @Shadow private float lastEquipProgressOffHand;
    @Shadow protected abstract void applySwingOffset(MatrixStack matrices, Arm arm, float progress);

    @Inject(method = "updateHeldItems", at = @At("HEAD"), cancellable = true)
    private void skipEquip(CallbackInfo ci) {
        AnimationModule animation = AnimationModule.active();
        if (animation == null || animation.equipProgress.value) return;
        var player = MinecraftClient.getInstance().player;
        mainHand = player.getMainHandStack();
        offHand = player.getOffHandStack();
        lastEquipProgressMainHand = equipProgressMainHand = 1;
        lastEquipProgressOffHand = equipProgressOffHand = 1;
        ci.cancel();
    }

    // When really sword-blocking (ViaFabricPlus 1.8.9 BLOCKS_ATTACKS) or auto-blocking with an offhand shield
    // while Animation is enabled, route through the normal arm path so custom sword block animations play cleanly.
    @WrapOperation(method = "renderFirstPersonItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/network/AbstractClientPlayerEntity;isUsingItem()Z"))
    private boolean routeSwordBlockToCustomAnimation(AbstractClientPlayerEntity player, Operation<Boolean> original) {
        boolean using = original.call(player);
        if (using && AnimationModule.active() != null) {
            if (player.getActiveHand() == Hand.MAIN_HAND
                    && player.getActiveItem().isIn(ItemTags.SWORDS)
                    && player.getActiveItem().getUseAction() == UseAction.BLOCK) {
                return false;
            }
            if (player.getActiveHand() == Hand.OFF_HAND
                    && player.getActiveItem().isOf(Items.SHIELD)
                    && mainHand.isIn(ItemTags.SWORDS)) {
                KillAuraModule killAura = Client.INSTANCE.moduleManager == null ? null : Client.INSTANCE.moduleManager.getModule(KillAuraModule.class);
                if (killAura != null && killAura.isAutoBlocking()) {
                    return false;
                }
            }
        }
        return using;
    }

    @Inject(method = "renderFirstPersonItem", at = @At("HEAD"), cancellable = true)
    private void hideTemporaryOffhandShieldDuringSwordBlock(
            AbstractClientPlayerEntity player, float tickDelta, float pitch, Hand hand,
            float swingProgress, ItemStack item, float equipProgress, MatrixStack matrices,
            net.minecraft.client.render.command.OrderedRenderCommandQueue queue, int light, CallbackInfo ci) {
        if (hand != Hand.OFF_HAND || item == null || !item.isOf(Items.SHIELD)) return;
        if (!player.getMainHandStack().isIn(ItemTags.SWORDS)) return;
        if (AnimationModule.active() == null) return;
        KillAuraModule killAura = Client.INSTANCE.moduleManager == null ? null : Client.INSTANCE.moduleManager.getModule(KillAuraModule.class);
        if (killAura != null && killAura.isAutoBlocking()) {
            ci.cancel();
        }
    }

    // In 1.21.11 vanilla has already applied the equip offset at this point.
    @Inject(method = "swingArm", at = @At("HEAD"), cancellable = true)
    private void animateSwing(float progress, MatrixStack matrices, int sign, Arm arm, CallbackInfo ci) {
        AnimationModule animation = AnimationModule.active();
        if (animation == null) return;
        var mc = MinecraftClient.getInstance();
        var player = mc.player;
        KillAuraModule killAura = Client.INSTANCE.moduleManager == null ? null : Client.INSTANCE.moduleManager.getModule(KillAuraModule.class);
        boolean killAuraBlocking = killAura != null && killAura.isAutoBlocking();
        boolean realSwordBlock = player.isUsingItem()
                && player.getActiveHand() == Hand.MAIN_HAND
                && mainHand.isIn(ItemTags.SWORDS);
        boolean blocking = realSwordBlock
                || offHand.isEmpty() && mc.options.useKey.isPressed()
                || player.isUsingItem() && player.getActiveItem().isOf(Items.SHIELD)
                || killAuraBlocking;
        if (arm == player.getMainArm() && mainHand.isIn(ItemTags.SWORDS) && blocking) {
            blockAnimation(progress, matrices, arm, sign, animation);
        } else if (animation.swingMode.value.equals("Smooth")) {
            applySwingOffset(matrices, arm, progress);
        } else return;
        ci.cancel();
    }

    // Custom sword block transform presets.
    @Unique
    private void blockAnimation(float swingProgress, MatrixStack matrices, Arm arm, int armX, AnimationModule animation) {
        float process = MathHelper.sin((float) (MathHelper.sqrt(swingProgress) * Math.PI));
        float processSqr = MathHelper.sin((float) (swingProgress * swingProgress * Math.PI));

        switch (animation.blockMode.value) {
            case "1.7" -> {
                this.applySwingOffset(matrices, arm, swingProgress);
                matrices.translate((float) armX * -0.15F, 0.05F, 0.1F);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-105.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * 16.0F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * -278.0F));
            }

            case "Stella" -> {
                this.applySwingOffset(matrices, arm, swingProgress);
                matrices.translate(-0.15F * armX, 0.1F, -0.06F);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-95.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(armX * 16.0F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(armX * -278.0F));
            }

            case "Leaked" -> {
                matrices.translate((float) armX * -0.15F, 0.05F, 0.1F);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-102.25F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * 7.365F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * 78.05F));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(process * -10.0F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * process * 30.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * process * -13.0F));
            }

            case "SideDown" -> {
                matrices.translate((float) armX * -0.15F, 0.05F, 0.1F);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-105.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * 16.0F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * -278.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * processSqr * -20.0F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * process * -20.0F));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(process * -80.0F));
            }

            case "Styles" -> {
                this.applySwingOffset(matrices, arm, 0);
                matrices.translate(0.08F * (float) armX, 0.02F, 0.0F);
                matrices.translate((float) armX * -0.15F, 0.05F, 0.1F);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-105.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * 16.0F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * -278.0F));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-process * 41.0F));
            }

            case "Flux" -> {
                matrices.translate((float) armX * -0.15F, 0.05F, 0.1F);
                matrices.translate(0.0F, 0.0F, process * -0.25F);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-105.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * 16.0F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * -278.0F));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(process * -15.0F));
            }

            case "Spin" -> {
                float spin = (System.currentTimeMillis() % 720) / 2.0F;
                matrices.translate((float) armX * -0.15F, 0.05F, 0.1F);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-105.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * (16.0F + spin)));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * -278.0F));
            }

            case "Screw" -> {
                float timeSpin = (System.currentTimeMillis() % 1000) / 2.7F;
                matrices.translate((float) armX * -0.15F, 0.05F, 0.1F);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-105.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * 16.0F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * -278.0F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * timeSpin * 2.0F));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(timeSpin));
            }

            case "Swang" -> {
                this.applySwingOffset(matrices, arm, swingProgress);
                matrices.translate((float) armX * -0.15F, 0.15F, 0.1F);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-105.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * 16.0F));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) armX * -278.0F));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(process * 40.0F));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) armX * process * -10.0F));
            }
        }
    }
}
