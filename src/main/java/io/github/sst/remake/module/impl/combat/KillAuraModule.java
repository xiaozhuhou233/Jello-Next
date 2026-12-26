package io.github.sst.remake.module.impl.combat;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.net.SendPacketEvent;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.player.MotionEvent;
import io.github.sst.remake.event.impl.game.player.RotateEvent;
import io.github.sst.remake.event.impl.game.render.Render3DEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.gui.screen.notifications.Notification;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.player.TeamsModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ColorSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.storage.impl.BotStorage;
import io.github.sst.remake.storage.impl.RotationStorage;
import io.github.sst.remake.util.game.combat.RotationUtils;
import io.github.sst.remake.util.game.combat.data.Rotation;
import io.github.sst.remake.util.game.net.ViaUtils;
import io.github.sst.remake.util.game.player.SwingUtils;
import io.github.sst.remake.util.math.ClickDelayCalculator;
import io.github.sst.remake.util.math.anim.AnimationUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.timer.BasicTimer;
import io.github.sst.remake.util.render.RenderUtils;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.WaterCreatureEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.consume.UseAction;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.awt.*;
import java.util.*;
import java.util.List;

@SuppressWarnings({"ALL"})
public class KillAuraModule extends Module {
    private final ModeSetting mode = new ModeSetting("Mode", "Attack mode", 0, "Single", "Switch");
    private final ModeSetting sortMode = new ModeSetting("Sort mode", "Target sort mode", 0, "Range", "Health", "Angle", "Armor", "LivingTime");
    private final ModeSetting attackMode = new ModeSetting("Attack mode", "Attack mode", 1, "Mouse", "Packet");
    private final ModeSetting rotationMode = new ModeSetting("Rotation mode", "Rotation mode", 0, "NCP", "LockView", "None");
    private final ModeSetting clickMode = new ModeSetting("Click mode", "Click mode", 0, "1.8", "1.9+");

    private final SliderSetting switchDelay = new SliderSetting("Switch Delay", "Milliseconds between targets", 200, 0, 1000, 50)
            .hide(() -> !mode.value.equals("Switch"));
    private final SliderSetting rotationSpeed = new SliderSetting("Rotation Speed", "Degrees per tick", 180, 0, 180, 5);
    private final SliderSetting wallRange = new SliderSetting("Wall Range", "Maximum distance without line of sight", 0, 0, 8, .1f);

    /* AutoBlock (Rewound combines smart Interact AB, vanilla hand order, automatic unblock, and offhand shield support) */
    public final ModeSetting blockMode = new ModeSetting(
            "AutoBlock Mode",
            "Automatically block with Rewound (unified Interact + smart Unblock), Basic, Legit, or Fake",
            0,
            "None", "Rewound", "Basic", "Legit", "Fake"
    );
    private final SliderSetting blockRange = new SliderSetting("Block Range", "AutoBlock activation range", 4, 1, 8, .1f)
            .hide(() -> blockMode.value.equals("None"));

    private final BooleanSetting keepSwing = new BooleanSetting("Keep Swing", "Swing during attack cooldown", false);
    private final BasicTimer switchTimer = new BasicTimer();

    // AutoBlock runtime state
    private Hand enforcedBlockingHand;
    private boolean serverBlocking;
    private boolean packetOnlyBlock;
    private boolean wantsBlockPose;
    private boolean hasBlockedSinceAttack;
    private int unblockWaitTicks;
    private int ticksSinceLastAttack = 100;
    private int pendingOffhandShieldTicks;
    private boolean redirectingOffhandPacket;
    private boolean targetInAttackRange;
    private boolean shouldBlockThisTick;
    private boolean attackReadyThisTick;
    private boolean motionHandledThisTick;

    private final BooleanSetting noSwing = new BooleanSetting("No swing", "Hit without swinging", false);

    private final SliderSetting aimRange = new SliderSetting("Aim range", "Rotation range", 6, 1, 8, 0.01f);
    private final SliderSetting attackRange = new SliderSetting("Attack range", "Working range", 3.0f, 1, 8, 0.01f);
    private final SliderSetting searchRange = new SliderSetting("Search range", "Search range (heavy!) (radius)", 9, 1, 15, 0.01f);

    private final SliderSetting minCPS = new SliderSetting("Min CPS", "Minimal attack cps", 7, 1, 20, 1);
    private final SliderSetting maxCPS = new SliderSetting("Max CPS", "Maximal attack cps", 10, 1, 20, 1);
    private final SliderSetting hitChance = new SliderSetting("Hit chance", "Chance of attacks landing (%)", 100, 25, 100, 1);

    private final BooleanSetting delayPatterns = new BooleanSetting("Delay patterns", "Use delay patterns", false).hide(() -> !clickMode.value.equals("1.8"));
    private final SliderSetting pattern1 = new SliderSetting("1st pattern", "First delay pattern value", 90, 0, 700, 10).hide(() -> !clickMode.value.equals("1.8") || !delayPatterns.value);
    private final SliderSetting pattern2 = new SliderSetting("2nd pattern", "Second delay pattern value", 110, 0, 700, 10).hide(() -> !clickMode.value.equals("1.8") || !delayPatterns.value);
    private final SliderSetting pattern3 = new SliderSetting("3rd pattern", "Third delay pattern value", 130, 0, 700, 10).hide(() -> !clickMode.value.equals("1.8") || !delayPatterns.value);

    private final BooleanSetting players = new BooleanSetting("Players", "Target players", true);
    private final BooleanSetting animals = new BooleanSetting("Animals", "Target animals", false);
    private final BooleanSetting monsters = new BooleanSetting("Monsters", "Target monsters", false);
    private final BooleanSetting invisibles = new BooleanSetting("Invisibles", "Target invisible entities", true);

    private final BooleanSetting raytrace = new BooleanSetting("Raytrace", "Raytrace to target", true);
    private final BooleanSetting throughWalls = new BooleanSetting("Through walls", "Target entities behind walls", false);

    private final BooleanSetting deathToggle = new BooleanSetting("Disable on death", "Toggle Aura on death", true);

    private final BooleanSetting targetESP = new BooleanSetting("Outline target", "Render an outline for the target(s)", true);
    private final ModeSetting targetESPStyle = new ModeSetting("Target ESP", "Visual target ESP style", 0, "Ribbon", "Ghost", "Circle", "Classic")
            .hide(() -> !targetESP.value);
    private final ColorSetting targetESPColor = new ColorSetting("Outline color", "Color for the outline", ClientColors.LIGHT_GRAY).hide(() -> !targetESP.value);

    private final ClickDelayCalculator cpsCalculator = new ClickDelayCalculator(minCPS.value, maxCPS.value);
    private final List<LivingEntity> targets = new ArrayList<>();
    private final BasicTimer attackTimer = new BasicTimer();
    public Entity target;

    private final HashMap<Entity, AnimationUtils> outlinedTargets = new HashMap<>();

    public KillAuraModule() {
        super("KillAura", "Attacks nearby entities.", Category.COMBAT);

        minCPS.addListener(setting -> cpsCalculator.setMinCPS(setting.value));
        maxCPS.addListener(setting -> cpsCalculator.setMaxCPS(setting.value));
        delayPatterns.addListener(setting -> cpsCalculator.setPatternEnabled(setting.value));
        pattern1.addListener(setting -> cpsCalculator.setDelayPattern1(setting.value));
        pattern2.addListener(setting -> cpsCalculator.setDelayPattern2(setting.value));
        pattern3.addListener(setting -> cpsCalculator.setDelayPattern3(setting.value));
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        reset();
        if (deathToggle.value) {
            Client.INSTANCE.notificationProcessor.send(new Notification("Aura", "Aura disabled due to world change"));
            toggle();
        }
    }

    @Subscribe(priority = Priority.HIGHEST)
    public void onClientPlayerTick(ClientPlayerTickEvent event) {
        if (client.player == null || client.world == null) return;
        if (event.isPost()) {
            // Fallback when riding a vehicle (sendMovementPackets / MotionEvent is skipped by vanilla).
            if (!motionHandledThisTick && target != null && client.currentScreen == null
                    && client.interactionManager != null && client.player.isAlive() && !client.player.isSpectator()) {
                handlePreCombat();
                handlePostBlock();
            }
            return;
        }

        motionHandledThisTick = false;
        ticksSinceLastAttack = Math.min(ticksSinceLastAttack + 1, 1000);
        if (unblockWaitTicks > 0) {
            unblockWaitTicks--;
        }
        syncBlockingState();

        // Handle delayed OFF_HAND shield activation after server equips a temporary shield on 1.9..1.21.4
        if (pendingOffhandShieldTicks > 0) {
            pendingOffhandShieldTicks--;
            if (pendingOffhandShieldTicks == 0 && shouldBlockThisTick
                    && client.player.getMainHandStack().isIn(ItemTags.SWORDS)
                    && client.player.getOffHandStack().isOf(Items.SHIELD)
                    && !client.player.isUsingItem()) {
                float[] rot = activeServerRotation();
                if (useItemWithRotation(Hand.OFF_HAND, rot[0], rot[1]).isAccepted() || client.player.isUsingItem()) {
                    enforcedBlockingHand = Hand.OFF_HAND;
                    serverBlocking = true;
                    packetOnlyBlock = false;
                    hasBlockedSinceAttack = true;
                }
            }
        }

        if (!client.player.isAlive() && deathToggle.value) {
            Client.INSTANCE.notificationProcessor.send(new Notification("Aura", "Aura disabled due to respawn"));
            toggle();
            return;
        }

        if (client.currentScreen != null || client.interactionManager == null || client.player.isSpectator()
                || !client.player.isAlive()) {
            reset();
            return;
        }

        updateTargets();
        if (target == null) {
            stopBlock(false);
            targetInAttackRange = false;
            shouldBlockThisTick = false;
            attackReadyThisTick = false;
            unblockWaitTicks = 0;
            return;
        }

        double range = distance(target);
        boolean inRange = range <= attackRange.value && (client.player.canSee(target)
                || (throughWalls.value && range <= wallRange.value));
        boolean cooled = ViaUtils.isLegacy18() || !clickMode.value.equals("1.9+")
                || client.player.getAttackCooldownProgress(.5f) >= 1.0f;
        if (inRange && raytrace.value) {
            Vec3d eye = client.player.getEyePos();
            Vec3d end = eye.add(Vec3d.fromPolar(RotationStorage.pitch, RotationStorage.yaw).multiply(attackRange.value));
            inRange = target.getBoundingBox().expand(.05).raycast(eye, end).isPresent();
        }

        targetInAttackRange = inRange;
        attackReadyThisTick = inRange && cooled && attackTimer.hasElapsed(cpsCalculator.getClickDelay(), false);

        if (inRange && !cooled && keepSwing.value && !noSwing.value && !client.player.handSwinging) {
            client.player.swingHand(Hand.MAIN_HAND);
        }

        boolean fakeMode = blockMode.value.equals("Fake");
        boolean blockEnabled = !blockMode.value.equals("None") && range <= blockRange.value;
        Hand candidateHand = findBlockHand();

        if (!blockEnabled) {
            shouldBlockThisTick = false;
            stopBlock(false);
        } else if (fakeMode) {
            shouldBlockThisTick = false;
            stopBlock(false);
            wantsBlockPose = client.player.getMainHandStack().isIn(ItemTags.SWORDS);
        } else if (candidateHand != null && !isUsingOtherItem()) {
            shouldBlockThisTick = true;
            wantsBlockPose = true;
        } else {
            shouldBlockThisTick = false;
            stopBlock(false);
        }
    }

    @Subscribe(priority = Priority.HIGHEST)
    public void onMotion(MotionEvent event) {
        if (!enabled || client.player == null || client.world == null
                || client.interactionManager == null || client.currentScreen != null
                || !client.player.isAlive() || client.player.isSpectator()) {
            return;
        }
        if (event.isPre()) {
            motionHandledThisTick = true;
            handlePreCombat();
        } else if (event.isPost()) {
            handlePostBlock();
        }
    }

    @Subscribe
    public void onSendPacket(SendPacketEvent event) {
        if (!enabled || client.player == null) return;
        if (event.packet instanceof UpdateSelectedSlotC2SPacket) {
            if (enforcedBlockingHand == Hand.MAIN_HAND || packetOnlyBlock) {
                clearBlockFlags();
                wantsBlockPose = false;
            }
        } else if (event.packet instanceof PlayerActionC2SPacket action) {
            if (action.getAction() == PlayerActionC2SPacket.Action.RELEASE_USE_ITEM
                    || action.getAction() == PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
                clearBlockFlags();
                if (action.getAction() == PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
                    wantsBlockPose = false;
                }
            }
        } else if (event.packet instanceof PlayerInteractItemC2SPacket usePacket
                && !redirectingOffhandPacket
                && !ViaUtils.isBlocksAttacksExisting()
                && !blockMode.value.equals("None") && !blockMode.value.equals("Fake")) {
            // 1.9..1.21.4 protocol on a 1.8 server: sword right-click causes server to grant an offhand shield.
            if (usePacket.getHand() == Hand.MAIN_HAND) {
                ItemStack main = client.player.getMainHandStack();
                if (main.isIn(ItemTags.SWORDS) && main.getUseAction() != UseAction.BLOCK) {
                    ItemStack off = client.player.getOffHandStack();
                    if (off.isOf(Items.SHIELD)) {
                        event.cancel();
                        float[] rot = activeServerRotation();
                        redirectingOffhandPacket = true;
                        try {
                            if (client.getNetworkHandler() != null) {
                                client.getNetworkHandler().sendPacket(new PlayerInteractItemC2SPacket(
                                        Hand.OFF_HAND, usePacket.getSequence(), rot[0], rot[1]
                                ));
                            }
                        } finally {
                            redirectingOffhandPacket = false;
                        }
                    } else {
                        pendingOffhandShieldTicks = 1;
                    }
                }
            }
        }
    }

    private void handlePreCombat() {
        if (target == null) {
            stopBlock(false);
            return;
        }

        String modeValue = blockMode.value;
        if (!shouldBlockThisTick && !modeValue.equals("Fake")) {
            stopBlock(false);
        }

        if (unblockWaitTicks > 0) {
            return;
        }

        if (!attackReadyThisTick) {
            return;
        }

        if (isPrioritizingBlocking()) {
            return;
        }

        boolean needsUnblock = !modeValue.equals("None") && !modeValue.equals("Fake");

        if (needsUnblock && isBlockingServerside()) {
            boolean unblocked = stopBlock(true);
            int pauseTicks = modeValue.equals("Legit") ? 1 : 0;
            if (unblocked && pauseTicks > 0) {
                unblockWaitTicks = pauseTicks;
                return;
            }
        }

        performScheduledAttack();
    }

    private void handlePostBlock() {
        if (target == null || !shouldBlockThisTick || isUsingOtherItem()) return;
        String modeValue = blockMode.value;
        if (modeValue.equals("None") || modeValue.equals("Fake")) return;
        if (unblockWaitTicks > 0) return;
        if (isBlockingServerside()) return;

        startBlocking();
    }

    private void performScheduledAttack() {
        if (target == null) return;
        attackTimer.reset();
        attackReadyThisTick = false;
        ticksSinceLastAttack = 0;
        hasBlockedSinceAttack = false;
        if (Math.random() * 100.0 <= hitChance.value) {
            if (noSwing.value) SwingUtils.suppressForTick();
            attack(target);
        }
    }

    @Subscribe
    public void onRender(Render3DEvent event) {
        if (client.player == null || !targetESP.value) return;

        Iterator<Map.Entry<Entity, AnimationUtils>> targets = outlinedTargets.entrySet().iterator();

        while (targets.hasNext()) {
            Map.Entry<Entity, AnimationUtils> entry = targets.next();
            entry.getValue().changeDirection(AnimationUtils.Direction.FORWARDS);
            if (entry.getValue().calcPercent() == 0.0f) {
                targets.remove();
            }
        }

        for (LivingEntity target : this.targets) {
            if (outlinedTargets.containsKey(target)) {
                outlinedTargets.get(target).changeDirection(AnimationUtils.Direction.BACKWARDS);
            } else {
                outlinedTargets.put(target, new AnimationUtils(250, 250));
            }
        }

        double maxRange = aimRange.value;

        for (Map.Entry<Entity, AnimationUtils> entry : outlinedTargets.entrySet()) {
            if (entry.getKey() != target) continue;
            if (distance(target) > maxRange) continue;

            float progress = entry.getValue().calcPercent();
            if (!io.github.sst.remake.module.impl.gui.VisualThemeModule.isAetheris()
                    || "Classic".equals(targetESPStyle.value)) {
                RenderUtils.drawTargetIndicatorRing(new Color(targetESPColor.getValue()), entry.getKey(), progress);
            } else {
                io.github.sst.remake.util.render.TargetRibbonRenderer.render(
                        entry.getKey(), targetESPStyle.value, progress, targetESPColor.getValue());
            }
        }
    }

    @Subscribe(priority = Priority.HIGHEST)
    public void onRotate(RotateEvent event) {
        if (client.player == null || target == null || !target.isAlive() || distance(target) > aimRange.value
                || rotationMode.value.equals("None") || client.currentScreen != null) return;
        Rotation desired = RotationUtils.getRotationsSmart(target, raytrace.value);
        if (desired == null) return;
        event.set(MathHelper.stepUnwrappedAngleTowards(RotationStorage.yaw, desired.yaw, rotationSpeed.value),
                MathHelper.stepTowards(RotationStorage.pitch, desired.pitch, rotationSpeed.value));
        if (rotationMode.value.equals("LockView")) {
            client.player.setYaw(event.yaw);
            client.player.setPitch(event.pitch);
        }
    }

    /**
     * LiquidBounce Nextgen-style high-version AutoBlock:
     * - Aligns PlayerInteractItemC2SPacket rotation with server rotation (RotationStorage) via sendSequencedPacket.
     * - Supports Interact mode (EntityHitResult / BlockHitResult -> interactEntityAtLocation -> interactEntity -> useItem)
     *   and Basic/Legit mode (direct sequenced useItem).
     * - Supports Simulate Vanilla (MAIN_HAND -> OFF_HAND) and Assume Shield (1.9..1.21.4 offhand shield redirect).
     */
    private boolean startBlocking() {
        if (client.player == null || client.interactionManager == null || isUsingOtherItem()) return false;
        if (client.player.isUsingItem()) {
            hasBlockedSinceAttack = true;
            return false;
        }

        Hand blockHand = findBlockHand();
        if (blockHand == null) return false;

        float[] rot = activeServerRotation();
        float yaw = rot[0];
        float pitch = rot[1];

        if (blockMode.value.equals("Rewound")) {
            if (interactWithFacing(yaw, pitch, blockHand)) {
                return true;
            }
            return false;
        }

        if (genericUseItem(yaw, pitch, blockHand)) {
            markBlockingStarted(blockHand, false);
            return true;
        }

        // Fallback for 1.8.9 / cross-version servers if a sword item lacks DataComponentTypes.BLOCKS_ATTACKS locally.
        ItemStack stack = client.player.getStackInHand(blockHand);
        if (blockHand == Hand.MAIN_HAND && stack.isIn(ItemTags.SWORDS) && client.getNetworkHandler() != null) {
            client.getNetworkHandler().sendPacket(new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, 0, yaw, pitch));
            markBlockingStarted(Hand.MAIN_HAND, true);
            return true;
        }
        return false;
    }

    private void markBlockingStarted(Hand hand, boolean packetOnly) {
        enforcedBlockingHand = hand;
        serverBlocking = true;
        packetOnlyBlock = packetOnly;
        wantsBlockPose = true;
        hasBlockedSinceAttack = true;
    }

    private boolean interactWithFacing(float yaw, float pitch, Hand blockHand) {
        if (client.player == null || client.world == null || client.interactionManager == null) return false;

        Vec3d eye = client.player.getEyePos();
        Vec3d look = Vec3d.fromPolar(pitch, yaw);
        double reach = Math.max(attackRange.value, 3.0);

        // 1. Rewound smart entity interaction along server rotation ray (single clean hand, never spams OFF_HAND on 1.8.9)
        if (target != null && target.isAlive()) {
            Vec3d end = eye.add(look.multiply(reach));
            Optional<Vec3d> hitPos = target.getBoundingBox().expand(0.1).raycast(eye, end);
            EntityHitResult entityHit = null;
            if (hitPos.isPresent()) {
                entityHit = new EntityHitResult(target, hitPos.get());
            } else if (targetInAttackRange) {
                entityHit = new EntityHitResult(target, target.getBoundingBox().getCenter());
            }
            if (entityHit != null) {
                interactEntityDirect(entityHit.getEntity(), entityHit, blockHand);
            }
        }

        // 2. Sequenced interactItem aligned with server rotation (works natively with ViaFabricPlus 1.8.9 BLOCKS_ATTACKS & 1.21 shields)
        ActionResult useRes = useItemWithRotation(blockHand, yaw, pitch);
        if (useRes.isAccepted() || client.player.isUsingItem()) {
            markBlockingStarted(blockHand, false);
            return true;
        }

        // 3. Clean packet fallback for swords when ViaVersion handles 1.8 blocking server-side without local BLOCKS_ATTACKS
        ItemStack stack = client.player.getStackInHand(blockHand);
        if (blockHand == Hand.MAIN_HAND && stack.isIn(ItemTags.SWORDS) && client.getNetworkHandler() != null) {
            client.getNetworkHandler().sendPacket(new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, 0, yaw, pitch));
            markBlockingStarted(Hand.MAIN_HAND, true);
            return true;
        }
        return false;
    }

    private ActionResult interactEntityDirect(Entity entity, EntityHitResult hit, Hand hand) {
        ActionResult atResult = client.interactionManager.interactEntityAtLocation(client.player, entity, hit, hand);
        if (atResult.isAccepted()) return atResult;
        return client.interactionManager.interactEntity(client.player, entity, hand);
    }

    private boolean genericUseItem(float yaw, float pitch, Hand blockHand) {
        if (blockMode.value.equals("Rewound")) {
            for (Hand hand : Hand.values()) {
                ActionResult res = useItemWithRotation(hand, yaw, pitch);
                if (res.isAccepted()) {
                    return hand == blockHand;
                }
            }
            return false;
        }
        return useItemWithRotation(blockHand, yaw, pitch).isAccepted();
    }

    /**
     * Calls vanilla ClientPlayerInteractionManager#interactItem with player rotation temporarily
     * aligned to server rotation so PlayerInteractItemC2SPacket embeds exact sequence + rotation.
     */
    private ActionResult useItemWithRotation(Hand hand, float yaw, float pitch) {
        if (client.player == null || client.interactionManager == null) return ActionResult.PASS;
        ItemStack stack = client.player.getStackInHand(hand);
        if (stack.isEmpty() || client.player.getItemCooldownManager().isCoolingDown(stack)) {
            return ActionResult.PASS;
        }
        float prevYaw = client.player.getYaw();
        float prevPitch = client.player.getPitch();
        client.player.setYaw(yaw);
        client.player.setPitch(pitch);
        try {
            return client.interactionManager.interactItem(client.player, hand);
        } finally {
            client.player.setYaw(prevYaw);
            client.player.setPitch(prevPitch);
        }
    }

    private boolean stopBlock(boolean pauses) {
        if (!pauses) {
            wantsBlockPose = false;
            pendingOffhandShieldTicks = 0;
            if (client.options.useKey.isPressed()) {
                return false;
            }
        }

        if (client.player == null || client.interactionManager == null) {
            clearBlockFlags();
            return false;
        }

        if (enforcedBlockingHand == null && !isBlockingServerside()) {
            clearBlockFlags();
            return false;
        }

        // Always release active block cleanly via vanilla stopUsingItem / RELEASE_USE_ITEM
        // (avoids ChangeSlot swap desyncs with ViaFabricPlus 1.8.9 BLOCKS_ATTACKS state and anticheats)
        releaseActiveBlock();
        return true;
    }

    private void releaseActiveBlock() {
        if (client.player != null && client.interactionManager != null) {
            if (client.player.isUsingItem() && isAnyBlockingItem(client.player.getActiveItem())) {
                client.interactionManager.stopUsingItem(client.player);
            } else if (serverBlocking && packetOnlyBlock && client.getNetworkHandler() != null) {
                client.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(
                        PlayerActionC2SPacket.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, Direction.DOWN
                ));
            }
        }
        clearBlockFlags();
    }

    private void syncBlockingState() {
        if (client.player == null) return;
        if (client.player.isUsingItem() && isAnyBlockingItem(client.player.getActiveItem())) {
            hasBlockedSinceAttack = true;
            return;
        }
        if (!serverBlocking) return;
        if (enforcedBlockingHand == null) {
            clearBlockFlags();
            return;
        }
        ItemStack stack = client.player.getStackInHand(enforcedBlockingHand);
        if (!isAnyBlockingItem(stack)) {
            clearBlockFlags();
            return;
        }
        if (!packetOnlyBlock && (!client.player.isUsingItem() || client.player.getActiveHand() != enforcedBlockingHand)) {
            serverBlocking = false;
            enforcedBlockingHand = null;
        }
    }

    private void clearBlockFlags() {
        enforcedBlockingHand = null;
        serverBlocking = false;
        packetOnlyBlock = false;
    }

    private boolean isPrioritizingBlocking() {
        if (client.player != null && client.player.isUsingItem()) {
            hasBlockedSinceAttack = true;
        }
        return false;
    }

    private boolean isBlockingWithShield() {
        if (client.player == null) return false;
        if (enforcedBlockingHand != null && client.player.getStackInHand(enforcedBlockingHand).isOf(Items.SHIELD)) {
            return true;
        }
        return client.player.isUsingItem() && client.player.getActiveItem().isOf(Items.SHIELD);
    }

    private boolean isBlockingServerside() {
        if (client.player == null) return false;
        if (serverBlocking || client.player.isBlocking()) return true;
        if (client.player.isUsingItem() && isAnyBlockingItem(client.player.getActiveItem())) {
            return true;
        }
        return false;
    }

    private float[] activeServerRotation() {
        float yaw = RotationStorage.active ? RotationStorage.yaw : client.player.getYaw();
        float pitch = RotationStorage.active ? RotationStorage.pitch : client.player.getPitch();
        return new float[]{yaw, pitch};
    }

    private Hand findBlockHand() {
        if (client.player == null) return null;
        for (Hand hand : Hand.values()) {
            if (hand == Hand.OFF_HAND && ViaUtils.isLegacy18()) continue;
            ItemStack stack = client.player.getStackInHand(hand);
            if (stack.isEmpty() || client.player.getItemCooldownManager().isCoolingDown(stack)) continue;
            if (stack.getUseAction() == UseAction.BLOCK
                    || stack.contains(DataComponentTypes.BLOCKS_ATTACKS)
                    || stack.isOf(Items.SHIELD)) {
                return hand;
            }
        }
        ItemStack main = client.player.getMainHandStack();
        if (main.isIn(ItemTags.SWORDS) && !client.player.getItemCooldownManager().isCoolingDown(main)) {
            return Hand.MAIN_HAND;
        }
        return null;
    }

    private boolean isSwordBlockingItem(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.isIn(ItemTags.SWORDS);
    }

    private boolean isShieldBlockingItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return stack.isOf(Items.SHIELD)
                || stack.contains(DataComponentTypes.BLOCKS_ATTACKS)
                || stack.getUseAction() == UseAction.BLOCK;
    }

    private boolean isAnyBlockingItem(ItemStack stack) {
        return isSwordBlockingItem(stack) || isShieldBlockingItem(stack);
    }

    private boolean isUsingOtherItem() {
        return client.player != null
                && client.player.isUsingItem()
                && !isAnyBlockingItem(client.player.getActiveItem());
    }

    /**
     * Prevents MinecraftClient.handleInputEvents() from releasing KillAura's active block
     * just because the physical right-click key is not held (mirrors LiquidBounce MixinMinecraft).
     */
    public boolean shouldSuppressVanillaRelease() {
        if (!enabled || enforcedBlockingHand == null || client.player == null) return false;
        return client.player.isUsingItem()
                && client.player.getActiveHand() == enforcedBlockingHand
                && isAnyBlockingItem(client.player.getActiveItem());
    }

    public boolean isServerBlocking() {
        return enabled && isBlockingServerside();
    }

    public boolean isAutoBlocking() {
        return enabled && (isBlockingServerside() || wantsBlockPose);
    }

    private void reset() {
        stopBlock(false);
        target = null;
        targets.clear();
        outlinedTargets.clear();
        switchTimer.reset();
        wantsBlockPose = false;
        hasBlockedSinceAttack = false;
        unblockWaitTicks = 0;
        ticksSinceLastAttack = 100;
        pendingOffhandShieldTicks = 0;
        targetInAttackRange = false;
        shouldBlockThisTick = false;
        attackReadyThisTick = false;
        motionHandledThisTick = false;
    }

    private double distance(Entity entity) {
        return Math.sqrt(entity.getBoundingBox().squaredMagnitude(client.player.getEyePos()));
    }

    private void attack(Entity target) {
        CriticalsModule criticals = Client.INSTANCE.moduleManager.getModule(CriticalsModule.class);
        if (criticals != null) criticals.doCrit(target);
        switch (attackMode.value) {
            case "Packet" -> {
                client.interactionManager.attackEntity(client.player, target);
                client.player.swingHand(Hand.MAIN_HAND);
            }
            default -> {
                if (client.targetedEntity == target) {
                    client.doAttack();
                } else {
                    client.interactionManager.attackEntity(client.player, target);
                    client.player.swingHand(Hand.MAIN_HAND);
                }
            }
        }
    }

    private boolean isValidTarget(Entity entity) {
        if (!(entity instanceof LivingEntity)) return false;
        LivingEntity living = (LivingEntity) entity;

        if (!living.isAlive()) return false;

        double range = searchRange.value;
        if (client.player.squaredDistanceTo(living) > range * range) return false;

        if (!invisibles.value && living.isInvisible()) return false;

        if (!client.player.canSee(living) && (!throughWalls.value || distance(living) > wallRange.value)) return false;

        if (living instanceof ArmorStandEntity) return false;

        boolean eligible =
                (players.value && living instanceof PlayerEntity && !BotStorage.isBot((PlayerEntity) living)
                        && !TeamsModule.isOnSameTeam(living))
                        || (animals.value && (living instanceof AnimalEntity || living instanceof WaterCreatureEntity))
                        || (monsters.value && living instanceof Monster);

        return eligible;
    }

    private void updateTargets() {
        var p = client.player;
        double range = Math.min(searchRange.value, Math.max(aimRange.value, Math.max(attackRange.value, blockRange.value)));
        var candidates = client.world.getEntitiesByClass(LivingEntity.class, p.getBoundingBox().expand(range),
                entity -> entity != p && entity.isAttackable() && !entity.isSpectator()
                        && isValidTarget(entity) && distance(entity) <= range);
        Comparator<LivingEntity> priority = switch (sortMode.value) {
            case "Health" -> Comparator.comparingDouble(entity -> entity.getHealth() + entity.getAbsorptionAmount());
            case "Armor" -> Comparator.comparingInt(LivingEntity::getArmor);
            case "Angle" -> Comparator.comparingDouble(entity -> RotationUtils.getAngleMetricToEntity(entity, p.getYaw()));
            case "LivingTime" -> Comparator.comparingInt((LivingEntity entity) -> entity.age).reversed();
            default -> Comparator.comparingDouble(this::distance);
        };
        candidates.sort(priority.thenComparingInt(Entity::getId));
        targets.clear();
        int index = candidates.indexOf(target);
        if (candidates.isEmpty()) { target = null; return; }
        if (index < 0) {
            index = 0;
            switchTimer.reset();
        } else if (mode.value.equals("Switch") && switchTimer.hasElapsed(switchDelay.value.longValue(), true)) {
            index = (index + 1) % candidates.size();
        }
        target = candidates.get(index);
        targets.add(candidates.get(index));
    }
}
