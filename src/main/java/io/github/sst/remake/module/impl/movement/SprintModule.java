package io.github.sst.remake.module.impl.movement;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.util.math.Vec2f;

public final class SprintModule extends Module {
    private final BooleanSetting omni = new BooleanSetting("All Directions", "Allow sprinting while moving sideways or backwards", false);

    public SprintModule() {
        super("Sprint", "Automatically sprint while moving.", Category.MOVEMENT);
    }

    /**
     * Feeds the 1.21.5+ PlayerInput sprint bit without altering the user's physical sprint key.
     */
    public static boolean requested(float forward, float strafe, boolean sneaking) {
        if (!Client.INSTANCE.started || client.player == null || client.currentScreen != null
                || sneaking || client.player.hasVehicle() || !client.player.isAlive()) {
            return false;
        }
        SprintModule module = Client.INSTANCE.moduleManager.getModule(SprintModule.class);
        if (module == null || !module.enabled) return false;
        if (isSprintBlockedByBridge()) return false;
        return module.hasSprintDirection(forward, strafe);
    }

    /**
     * Applies sprinting directly in ClientPlayerEntity.tickMovement() right before physics/movement.
     * Required for <= 1.21.4 (including 1.8.9 via ViaFabricPlus), where ViaFabricPlus replaces the
     * vanilla sprint trigger with a direct sprintKey.isPressed() check and skips playerInput.sprint().
     */
    public static boolean shouldForceSprint(ClientPlayerEntity player) {
        if (!Client.INSTANCE.started || player == null || client.player != player || client.currentScreen != null
                || !player.isAlive() || player.hasVehicle()) {
            return false;
        }
        SprintModule module = Client.INSTANCE.moduleManager.getModule(SprintModule.class);
        if (module == null || !module.enabled) return false;
        if (isSprintBlockedByBridge()) return false;

        if (player.isSneaking() || player.input.playerInput.sneak()) return false;
        Vec2f move = player.input.getMovementInput();
        if (!module.hasSprintDirection(move.y, move.x)) return false;

        boolean hasEnoughFood = player.getHungerManager().getFoodLevel() > 6 || player.getAbilities().allowFlying;
        if (!hasEnoughFood) return false;
        if (player.hasStatusEffect(StatusEffects.BLINDNESS)) return false;
        if (player.isUsingItem() && !NoSlowDownModule.active(true)) return false;
        if (player.horizontalCollision && !player.collidedSoftly) return false;
        if (player.isTouchingWater() && !player.isSubmergedInWater() && !player.getAbilities().flying) return false;
        return true;
    }

    private boolean hasSprintDirection(float forward, float strafe) {
        if (omni.value) {
            return forward != 0.0f || strafe != 0.0f;
        }
        return forward > 0.0f;
    }

    private static boolean isSprintBlockedByBridge() {
        BlockFlyModule bridge = Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class);
        return bridge != null && bridge.enabled && bridge.isDisablingSprint();
    }
}
