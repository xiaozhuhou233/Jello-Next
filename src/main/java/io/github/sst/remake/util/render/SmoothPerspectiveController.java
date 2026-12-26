package io.github.sst.remake.util.render;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.gui.RearViewModule;
import io.github.sst.remake.module.impl.render.MvpOutroModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;

/**
 * Always-on smooth perspective transition controller (not registered as a ClickGUI module).
 * Drives BOTH the 3rd-person camera distance AND the first-person hand retract/raise from one
 * shared normalized curve {@code transitionT} (0 = 1st person, 1 = 3rd person) with ZERO start
 * dead-zone so the hand never vanishes ahead of the camera and always moves in 1:1 lockstep.
 */
public final class SmoothPerspectiveController {
    private static final float PULL_OUT_SPEED = 11.0F; // Brisk, silky ease-out pull-back from 1st -> 3rd
    private static final float PULL_IN_SPEED = 13.0F;  // Crisp zoom-in from 3rd -> 1st
    // 0.22 * 4.0 = 0.88 blocks: strictly outside player head/helmet hitbox so camera NEVER clips inside helmet!
    private static final float HELMET_SAFE_FACTOR = 0.22F;
    private static final float FLIP_START_T = 0.20F;
    // Hand retracts/raises continuously across virtually the entire 0.0 <-> 0.96 camera motion
    private static final float HAND_SYNC_WINDOW = 0.96F;
    // On 3rd -> 1st return, drop thirdPerson camera cleanly once t <= BODY_EXIT_T while hand finishes its final rise
    private static final float BODY_EXIT_T = 0.14F;
    private static final float FIRST_PERSON_SNAP_T = 0.008F;
    private static final float THIRD_PERSON_SNAP_T = 0.996F;

    private static boolean initialized = false;
    private static boolean lastThirdPerson = false;
    private static boolean lastInverseView = false;
    private static boolean activeInverseView = false;
    private static boolean currentTargetThirdPerson = false;
    // True only when transitioning between 1st <-> 3rd (never true during 3rd Back <-> 3rd Front flips)
    private static boolean handTransitionActive = false;
    private static float transitionT = 0.0F; // 0.0 = settled 1st person, 1.0 = settled 3rd person
    private static float lastVanillaDistance = 4.0F;
    private static long lastUpdateNanos = 0L;

    private SmoothPerspectiveController() {}

    public static void reset() {
        initialized = false;
        currentTargetThirdPerson = false;
        handTransitionActive = false;
        transitionT = 0.0F;
        lastUpdateNanos = 0L;
    }

    public static void update(Entity focusedEntity, boolean thirdPerson, boolean inverseView) {
        if (!Client.INSTANCE.started || RearViewModule.RENDERING_REAR_VIEW) {
            return;
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null || focusedEntity != mc.player || MvpOutroModule.isActiveCamera()) {
            reset();
            return;
        }
        if (focusedEntity instanceof LivingEntity living && living.isSleeping()) {
            reset();
            return;
        }

        long now = System.nanoTime();
        if (!initialized) {
            initialized = true;
            lastThirdPerson = thirdPerson;
            lastInverseView = inverseView;
            activeInverseView = inverseView;
            currentTargetThirdPerson = thirdPerson;
            handTransitionActive = false;
            transitionT = thirdPerson ? 1.0F : 0.0F;
            lastUpdateNanos = now;
            return;
        }

        float dt = lastUpdateNanos == 0L ? (1.0F / 60.0F) : (now - lastUpdateNanos) / 1_000_000_000.0F;
        lastUpdateNanos = now;
        dt = MathHelper.clamp(dt, 0.0F, 0.08F);

        currentTargetThirdPerson = thirdPerson;

        if (thirdPerson) {
            if (!lastThirdPerson) {
                // Transitioning 1st -> 3rd: engage synced hand retraction IMMEDIATELY with zero dead-zone gap!
                activeInverseView = inverseView;
                handTransitionActive = true;
                // Ensure the camera & hand begin moving on frame 0 even at 1000+ FPS (tiny dt)
                if (transitionT < 0.001F) {
                    transitionT = 0.001F;
                }
            } else if (inverseView != lastInverseView) {
                // Switching 3rd Back <-> 3rd Front: brief smooth re-pull without showing the 1st-person hand
                activeInverseView = inverseView;
                handTransitionActive = false;
                transitionT = Math.min(transitionT, FLIP_START_T);
            }
            float alpha = 1.0F - (float) Math.exp(-PULL_OUT_SPEED * dt);
            transitionT += (1.0F - transitionT) * alpha;
            if (transitionT >= THIRD_PERSON_SNAP_T) {
                transitionT = 1.0F;
                handTransitionActive = false;
            }
        } else {
            if (lastThirdPerson) {
                // Returning 3rd -> 1st: preserve back/front orientation and engage synced hand rise immediately
                activeInverseView = lastInverseView;
                handTransitionActive = true;
            }
            if (transitionT > FIRST_PERSON_SNAP_T) {
                float alpha = 1.0F - (float) Math.exp(-PULL_IN_SPEED * dt);
                transitionT += (0.0F - transitionT) * alpha;
                if (transitionT <= FIRST_PERSON_SNAP_T) {
                    transitionT = 0.0F;
                    handTransitionActive = false;
                }
            } else {
                transitionT = 0.0F;
                handTransitionActive = false;
            }
        }

        lastThirdPerson = thirdPerson;
        lastInverseView = inverseView;
    }

    /**
     * Maps transitionT to safe outside-helmet distance factor in [HELMET_SAFE_FACTOR, 1.0].
     * Never returns a dead-zone 0.0 while {@code currentTargetThirdPerson} is true, so camera pull-out
     * starts on the exact same frame as hand retraction.
     */
    public static float getCurrentFactor() {
        if (!initialized) {
            return 0.0F;
        }
        if (!currentTargetThirdPerson && transitionT <= FIRST_PERSON_SNAP_T) {
            return 0.0F;
        }
        return HELMET_SAFE_FACTOR + (1.0F - HELMET_SAFE_FACTOR) * MathHelper.clamp(transitionT, 0.0F, 1.0F);
    }

    public static float getTransitionT() {
        return transitionT;
    }

    public static float scaleThirdPersonDistance(float vanillaDistance) {
        if (vanillaDistance > 0.1F) {
            lastVanillaDistance = vanillaDistance;
        }
        if (!initialized || RearViewModule.RENDERING_REAR_VIEW || MvpOutroModule.isActiveCamera()) {
            return vanillaDistance;
        }
        return vanillaDistance * getCurrentFactor();
    }

    public static boolean isZoomingIntoFirstPerson() {
        return initialized && !currentTargetThirdPerson && transitionT > BODY_EXIT_T
                && !RearViewModule.RENDERING_REAR_VIEW && !MvpOutroModule.isActiveCamera();
    }

    /**
     * Hand retraction progress locked 1:1 to {@code transitionT}:
     * 0.0 = hand fully raised in 1st person, 1.0 = hand cleanly retracted off bottom of screen.
     */
    public static float getHandRetractProgress() {
        if (!initialized || !handTransitionActive || RearViewModule.RENDERING_REAR_VIEW || MvpOutroModule.isActiveCamera()) {
            return 0.0F;
        }
        return MathHelper.clamp(transitionT / HAND_SYNC_WINDOW, 0.0F, 1.0F);
    }

    /**
     * True during 1st <-> 3rd transitions whenever the hand is still on-screen (transitionT < HAND_SYNC_WINDOW),
     * with ZERO lower dead-zone so the hand never blinks out on frame 0 even at 1000+ FPS.
     */
    public static boolean shouldRenderTransitionHand() {
        if (!initialized || !handTransitionActive || RearViewModule.RENDERING_REAR_VIEW || MvpOutroModule.isActiveCamera()) {
            return false;
        }
        return transitionT < HAND_SYNC_WINDOW;
    }

    /**
     * True when returning 3rd -> 1st (vanilla isFirstPerson() already true) only while transitionT >= HAND_SYNC_WINDOW.
     */
    public static boolean shouldHideFirstPersonHand() {
        if (!initialized || RearViewModule.RENDERING_REAR_VIEW || MvpOutroModule.isActiveCamera()) {
            return false;
        }
        return !currentTargetThirdPerson && transitionT >= HAND_SYNC_WINDOW;
    }

    public static boolean isActiveInverseView() {
        return activeInverseView;
    }

    public static float getZoomInDistance() {
        return lastVanillaDistance * getCurrentFactor();
    }
}
