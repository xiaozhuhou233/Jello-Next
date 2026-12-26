package io.github.sst.remake.module.impl.movement;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.net.SendPacketEvent;
import io.github.sst.remake.event.impl.game.player.JumpEvent;
import io.github.sst.remake.event.impl.game.player.MotionEvent;
import io.github.sst.remake.event.impl.game.player.MoveEvent;
import io.github.sst.remake.event.impl.game.player.SafeWalkEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.world.TimerModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.storage.impl.RotationStorage;
import io.github.sst.remake.util.game.world.BlockUtils;
import io.github.sst.remake.util.math.timer.BasicTimer;
import io.github.sst.remake.util.system.io.MouseUtils;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Scaffold block-bridging module supporting Classic and Advanced bridging engines.
 */
public class BlockFlyModule extends Module {
    public BlockFlyModule() {
        super("BlockFly", "Automatically places blocks beneath you while bridging.", Category.MOVEMENT);
    }

    /* Core mode */
    private final ModeSetting sfMode = new ModeSetting("Mode", "Scaffold core mode", 0, "Classic", "Advanced");
    private final ModeSetting sprintMode = new ModeSetting("Sprint Mode", "Sprint handling", 0, "Normal", "Omni", "Silent", "Off");

    /* Classic mode settings */
    private final BooleanSetting addonSwing = new BooleanSetting("Swing Item", "Swing client side on placement", false)
            .hide(() -> !sfMode.value.equals("Classic"));
    private final BooleanSetting addonSafeWalk = new BooleanSetting("Safe Walk", "Prevent walking off edges", false)
            .hide(() -> !sfMode.value.equals("Classic"));
    private final BooleanSetting addonSwapper = new BooleanSetting("Swapper", "Swap blocks into the hotbar", true)
            .hide(() -> !sfMode.value.equals("Classic"));
    private final BooleanSetting addonSilent = new BooleanSetting("Silent", "Keep block slot selection silent", true)
            .hide(() -> !sfMode.value.equals("Classic"));
    private final BooleanSetting addonTower = new BooleanSetting("Tower", "Tower while standing still and holding jump", true)
            .hide(() -> !sfMode.value.equals("Classic"));
    private final BooleanSetting towerMove = new BooleanSetting("Tower Move", "Tower while moving", false)
            .hide(() -> !sfMode.value.equals("Classic"));
    private final BooleanSetting renderRotations = new BooleanSetting("Render Rotations", "Render scaffold rotations on the player model", true)
            .hide(() -> !sfMode.value.equals("Classic"));
    private final BooleanSetting keepYVal = new BooleanSetting("KeepY", "Keep the bridge height", false)
            .hide(() -> !sfMode.value.equals("Classic"));
    private final ModeSetting keepYMode = new ModeSetting("KeepY Mode", "When KeepY applies", 1, "Always", "Speed Only")
            .hide(() -> !sfMode.value.equals("Classic") || !keepYVal.value);
    private final SliderSetting swapSlot = new SliderSetting("Swap Slot", "Hotbar slot used for swapping", 6, 1, 9, 1)
            .hide(() -> !sfMode.value.equals("Classic"));

    /* Shared speed / timer enhancements */
    private final BooleanSetting returnSpeed = new BooleanSetting("Return Speed", "Restore movement speed after placing", false);
    private final SliderSetting returnSpeedValue = new SliderSetting("Return Value", "Return speed multiplier", 1, .1f, 5, .1f)
            .hide(() -> !returnSpeed.value);
    public final BooleanSetting gameSpeed = new BooleanSetting("Timer", "Alter the game timer while scaffold is active", true);
    public final SliderSetting gameSpeedValue = new SliderSetting("Timer Speed", "Game timer multiplier", 1, .1f, 5, .05f)
            .hide(() -> !gameSpeed.value);
    public final BooleanSetting gameSpeedMouse4 = new BooleanSetting("Timer on Mouse4", "Only apply the timer while a mouse side button (Mouse4/Mouse5) is held", false)
            .hide(() -> !gameSpeed.value);

    /* Advanced mode settings */
    private final ModeSetting placeMode = new ModeSetting("Place Mode", "Placement timing phase", 1, "PRE", "POST")
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final ModeSetting rotation = new ModeSetting("Rotation Mode", "Scaffold rotation style", 0, "DEFAULT", "SIDE", "EYE_ANGLE", "BACKWARD")
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final ModeSetting swingMode = new ModeSetting("Swing", "Hand swing mode", 2, "NO_SWING", "SILENT", "CLIENT")
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final ModeSetting towerMode = new ModeSetting("Tower Mode", "Towering mode", 1, "FALSE", "TRUE", "SLOW")
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting spoof = new BooleanSetting("Spoof Item", "Spoof the held block slot", true)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting raycast = new BooleanSetting("Ray-Cast", "Find the placement target by raycast", false)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting sfDown = new BooleanSetting("Down", "Allow down bridging while sneaking", true)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting sfSafeWalk = new BooleanSetting("Edge Safe Walk", "Safe walk while a target exists", false)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final SliderSetting sfExtend = new SliderSetting("Extend", "Block placement extend", 0, 0, 5, .1f)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final SliderSetting sfDelay = new SliderSetting("Place Delay", "Delay between placements", 0, 0, 1000, 10)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting towerCenter = new BooleanSetting("Tower Center", "Center the player while towering", true)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting sfKeepRotations = new BooleanSetting("Keep Rotations", "Keep scaffold rotations between placements", false)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting sfKeepY = new BooleanSetting("Lock Y", "Keep the bridge height locked", false)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting biggestStack = new BooleanSetting("Biggest Stack", "Use the largest block stack", true)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting sfSlow = new BooleanSetting("Slow", "Slow movement while bridging", false)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting edgeCheck = new BooleanSetting("Edge Check", "Only place near edges", false)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting hotbarMove = new BooleanSetting("Hotbar Move", "Move blocks into the hotbar", true)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final SliderSetting sfBlockSlot = new SliderSetting("Block Slot", "Hotbar slot used for block moves", 9, 1, 9, 1)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting keepSprint = new BooleanSetting("Keep Sprint", "Keep sprinting while bridging", true)
            .hide(() -> !sfMode.value.equals("Advanced"));
    private final BooleanSetting stairs = new BooleanSetting("Stairs", "Auto stairs while jumping", true)
            .hide(() -> !sfMode.value.equals("Advanced"));

    private final BooleanSetting showBlockAmount = new BooleanSetting("Show block amount", "Render available blocks in inventory", true);

    private final BlockCountHud blockCount = new BlockCountHud();
    private final BasicTimer timer = new BasicTimer();
    private final BasicTimer sfPlaceTimer = new BasicTimer();

    /* Classic runtime state */
    private BlockPos blockBelow;
    private BlockData blockData;
    private boolean canPlace;
    private int oldSlot = -1;
    private int floorY;
    private float yaw, pitch;

    /* Advanced runtime state */
    private BridgeTarget sfTarget;
    private float sfSentYaw, sfSentPitch;
    private double sfLastX, sfLastY, sfLastZ;
    private double sfPlaceY = -1.0D;
    private int sfPlaceSlot = -1;
    private int sfOldSlot = -1;
    private boolean sfRotated;
    private boolean sfTowering;
    private int sfTowerStage;
    private int sfAirTicks;
    private boolean timerModified;

    @Override
    public void onEnable() {
        if (client.player == null) return;

        var p = client.player;
        oldSlot = p.getInventory().getSelectedSlot();
        sfOldSlot = oldSlot;
        yaw = p.getYaw();
        pitch = p.getPitch();
        sfSentYaw = p.getYaw();
        sfSentPitch = p.getPitch();
        sfLastX = p.getX();
        sfLastY = p.getY();
        sfLastZ = p.getZ();
        sfPlaceY = -1.0D;
        sfTarget = null;
        sfRotated = false;
        sfTowering = false;
        sfTowerStage = 0;
        sfPlaceSlot = -1;
        sfAirTicks = 0;
        blockData = null;
        blockBelow = null;
        canPlace = false;
        timer.reset();
        sfPlaceTimer.reset();
        floorY = p.getBlockY();

        if (isSilentSprint() && p.isSprinting()) {
            p.setSprinting(false);
        }
    }

    @Override
    public void onDisable() {
        resetScaffoldTimer();

        var p = client.player;
        if (p != null) {
            int restore = oldSlot >= 0 ? oldSlot : sfOldSlot;
            if (restore >= 0 && restore < 9) {
                p.getInventory().setSelectedSlot(restore);
                if (client.getNetworkHandler() != null) {
                    client.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(restore));
                }
            }
        }

        sfTarget = null;
        sfTowering = false;
        sfTowerStage = 0;
        sfRotated = false;
        sfPlaceSlot = -1;
        sfPlaceY = -1.0D;
        blockData = null;
        blockBelow = null;
        canPlace = false;
        oldSlot = -1;
        sfOldSlot = -1;
        blockCount.hide();
    }

    private boolean isAdvanced() {
        return sfMode.value.equals("Advanced");
    }

    private boolean isSilentSprint() {
        return sprintMode.value.equals("Silent");
    }

    /* ==================== Events ==================== */

    @Subscribe
    public void onTick(io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent event) {
        if (event.isPost() || client.player == null || client.world == null) return;

        if (showBlockAmount.value) {
            blockCount.update();
        }
        applySprintState();
        applyScaffoldTimer();
    }

    @Subscribe
    public void onWorld(LoadWorldEvent event) {
        resetScaffoldTimer();
    }

    @Subscribe
    public void onRender(RenderClient2DEvent event) {
        if (client.player != null) {
            applyScaffoldTimer();
            blockCount.drawCount(showBlockAmount.value);
        }
    }

    @Subscribe
    public void onMotion(MotionEvent event) {
        var p = client.player;
        if (p == null || client.world == null || !p.isAlive() || p.hasVehicle()
                || client.currentScreen != null || client.interactionManager == null) {
            return;
        }

        if (event.isPre()) {
            applyScaffoldTimer();
            if (isAdvanced()) {
                advancedPre(event);
            } else {
                classicPre(event);
            }
        } else if (isAdvanced() && placeMode.value.equals("POST")) {
            placeAdvanced();
        }
    }

    @Subscribe
    public void onMove(MoveEvent event) {
        var p = client.player;
        if (p == null || !isAdvanced() || !sfTowering || sfTarget == null) return;

        switch (sfTowerStage) {
            case 0 -> {
                setVelocityY(p, 0.42F);
                event.setY(0.42F);
            }
            case 1 -> {
                setVelocityY(p, 0.2F);
                event.setY(0.2F);
            }
            case 2 -> {
                setVelocityY(p, 0.3F);
                event.setY(0.3F);
            }
            default -> {
                sfTowerStage = 0;
                sfTowering = false;
                return;
            }
        }
        sfTowerStage++;
    }

    @Subscribe
    public void onJump(JumpEvent event) {
        if (event.entity != client.player) return;
        if (!isAdvanced() && (towering() || towerMoving())) {
            event.cancel();
        }
    }

    @Subscribe
    public void onSafeWalk(SafeWalkEvent event) {
        if (client.player != null && safeWalk()) {
            event.setSafe(true);
        }
    }

    @Subscribe(priority = Priority.LOW)
    public void onSendPacket(SendPacketEvent event) {
        if (client.player == null) return;

        if (isSilentSprint() && event.packet instanceof ClientCommandC2SPacket command
                && command.getMode() == ClientCommandC2SPacket.Mode.START_SPRINTING) {
            event.cancel();
            return;
        }

        if (isAdvanced()) return;

        if (addonSilent.value && event.packet instanceof UpdateSelectedSlotC2SPacket slotPacket) {
            if (slotPacket.getSelectedSlot() != neededSlot()) {
                event.cancel();
                return;
            }
        }

        if (event.packet instanceof PlayerMoveC2SPacket movePacket && towering()) {
            canPlace = !movePacket.changesPosition();
        }
    }

    /* ==================== Classic Mode ==================== */

    private void classicPre(MotionEvent event) {
        var p = client.player;

        if (!keepY() || p.isOnGround()) {
            floorY = p.getBlockY();
        }

        double yPos = floorY - 1;
        blockBelow = BlockPos.ofFloored(p.getX(), yPos, p.getZ());
        BlockState belowState = client.world.getBlockState(blockBelow);
        boolean replaceable = belowState.isReplaceable() || belowState.isAir();
        blockData = replaceable ? getBlockData(blockBelow) : null;

        handleClassicSwapper();

        if (towerMoving()) {
            towerMove();
        }

        if (towering() || towerMoving()) {
            // Tower keeps camera still; handled by rotation below.
        } else if (blockBelow != null && Math.abs(p.getY() - blockBelow.getY()) == 1.0D) {
            p.setOnGround(true);
            p.setVelocity(p.getVelocity().x, 0.0D, p.getVelocity().z);
        }

        if (blockData != null) {
            double diffX = blockData.position.getX() + 0.5D - p.getX();
            double diffY = blockData.position.getY() + 0.5D + 0.6885D - (p.getY() + p.getEyeHeight(p.getPose()));
            double diffZ = blockData.position.getZ() + 0.5D - p.getZ();
            double dist = Math.sqrt(diffX * diffX + diffZ * diffZ);
            float targetYaw = (float) (Math.atan2(diffZ, diffX) * 180.0D / Math.PI) - 90.0F;
            float targetPitch = (float) -(Math.atan2(diffY, dist) * 180.0D / Math.PI);
            yaw = p.getYaw() + MathHelper.wrapDegrees(targetYaw - p.getYaw());
            pitch = p.getPitch() + MathHelper.wrapDegrees(targetPitch - p.getPitch());
        }

        float setYaw = isPlayerMoving() ? getYawBackward() : yaw;
        float setPitch = isPlayerMoving() ? pitch : 90.0F;
        event.set(setYaw, setPitch);
        applyRotation(event);

        if (towering()) {
            tower();
        }

        if (blockData != null && (!towering() || canPlace)) {
            placeBlock();
        }
    }

    private void handleClassicSwapper() {
        var p = client.player;
        if (p == null) return;

        int swapHotbarIdx = Math.clamp(swapSlot.value.intValue(), 1, 9) - 1;

        if (addonSwapper.value) {
            if (timer.hasElapsed(250L)) {
                int bestInvSlot = getBiggestBlockSlotInv();
                int bestHotbarSlot = getBiggestBlockSlotHotbar();
                int bestSlot = bestHotbarSlot > 0 ? bestHotbarSlot : bestInvSlot;
                int spoofSlot = 42;

                if (bestHotbarSlot > 0 && bestInvSlot > 0
                        && p.playerScreenHandler.getSlot(bestInvSlot).hasStack()
                        && p.playerScreenHandler.getSlot(bestHotbarSlot).hasStack()
                        && p.playerScreenHandler.getSlot(bestHotbarSlot).getStack().getCount()
                        < p.playerScreenHandler.getSlot(bestInvSlot).getStack().getCount()) {
                    bestSlot = bestInvSlot;
                }

                if (hotBarContainBlock()) {
                    for (int a = 36; a < 45; a++) {
                        if (p.playerScreenHandler.getSlot(a).hasStack()) {
                            Item item = p.playerScreenHandler.getSlot(a).getStack().getItem();
                            if (item instanceof BlockItem && isValid(item)) {
                                spoofSlot = a;
                                break;
                            }
                        }
                    }
                } else {
                    for (int a = 36; a < 45; a++) {
                        if (!p.playerScreenHandler.getSlot(a).hasStack()) {
                            spoofSlot = a;
                            break;
                        }
                    }
                }

                if (bestSlot >= 0 && spoofSlot != bestSlot) {
                    if (hotBarContainBlock()) {
                        swapInventorySlot(bestSlot, spoofSlot - 36);
                    } else {
                        swapInventorySlot(bestSlot, swapHotbarIdx);
                    }
                }
                timer.reset();
            }
        } else {
            if (countHotbarBlocks() <= 0) {
                int invSlot = getBiggestBlockSlotInv();
                if (invSlot >= 0) {
                    swapInventorySlot(invSlot, swapHotbarIdx);
                }
            }
        }
    }

    private boolean hotBarContainBlock() {
        var p = client.player;
        if (p == null) return false;
        for (int i = 36; i < 45; i++) {
            if (!p.playerScreenHandler.getSlot(i).hasStack()) continue;
            ItemStack stack = p.playerScreenHandler.getSlot(i).getStack();
            if (stack.getItem() instanceof BlockItem && isValid(stack.getItem())) {
                return true;
            }
        }
        return false;
    }

    private boolean isValid(Item item) {
        if (!(item instanceof BlockItem blockItem)) return false;
        if (!BlockUtils.isPlacableBlockItem(item)) return false;
        var block = blockItem.getBlock();
        return block != Blocks.CRAFTING_TABLE && block != Blocks.ENCHANTING_TABLE
                && block != Blocks.ANVIL && block != Blocks.CHIPPED_ANVIL && block != Blocks.DAMAGED_ANVIL
                && block != Blocks.FURNACE && block != Blocks.BLAST_FURNACE && block != Blocks.SMOKER;
    }

    private int getBiggestBlockSlotInv() {
        var p = client.player;
        if (p == null || countBlocks() == 0) return -1;
        int slot = -1;
        int size = 0;
        for (int i = 9; i < 36; i++) {
            if (!p.playerScreenHandler.getSlot(i).hasStack()) continue;
            ItemStack stack = p.playerScreenHandler.getSlot(i).getStack();
            if (isUsableBlock(stack) && stack.getCount() > size) {
                size = stack.getCount();
                slot = i;
            }
        }
        return slot;
    }

    private int getBiggestBlockSlotHotbar() {
        var p = client.player;
        if (p == null || countBlocks() == 0) return -1;
        int slot = -1;
        int size = 0;
        for (int i = 36; i < 45; i++) {
            if (!p.playerScreenHandler.getSlot(i).hasStack()) continue;
            ItemStack stack = p.playerScreenHandler.getSlot(i).getStack();
            if (isUsableBlock(stack) && stack.getCount() > size) {
                size = stack.getCount();
                slot = i;
            }
        }
        return slot;
    }

    private boolean isPosSolid(BlockPos pos) {
        BlockState state = client.world.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity()) return false;
        return !(state.isOf(Blocks.FIRE) || state.isOf(Blocks.SOUL_FIRE)
                || state.isOf(Blocks.CRAFTING_TABLE) || state.isOf(Blocks.ENCHANTING_TABLE)
                || state.isOf(Blocks.ANVIL) || state.isOf(Blocks.CHIPPED_ANVIL) || state.isOf(Blocks.DAMAGED_ANVIL))
                && !state.getCollisionShape(client.world, pos).isEmpty();
    }

    private BlockData getBlockData(BlockPos pos) {
        if (isPosSolid(pos.add(0, -1, 0))) {
            return new BlockData(pos.add(0, -1, 0), Direction.UP);
        } else if (isPosSolid(pos.add(-1, 0, 0))) {
            return new BlockData(pos.add(-1, 0, 0), Direction.EAST);
        } else if (isPosSolid(pos.add(1, 0, 0))) {
            return new BlockData(pos.add(1, 0, 0), Direction.WEST);
        } else if (isPosSolid(pos.add(0, 0, 1))) {
            return new BlockData(pos.add(0, 0, 1), Direction.NORTH);
        } else if (isPosSolid(pos.add(0, 0, -1))) {
            return new BlockData(pos.add(0, 0, -1), Direction.SOUTH);
        }

        BlockPos pos5 = pos.add(0, -1, 0);
        BlockData d5 = checkAdjacent(pos5);
        if (d5 != null) return d5;
        BlockData d6 = checkAdjacent(pos5.add(1, 0, 0));
        if (d6 != null) return d6;
        BlockData d7 = checkAdjacent(pos5.add(-1, 0, 0));
        if (d7 != null) return d7;
        BlockData d8 = checkAdjacent(pos5.add(0, 0, 1));
        if (d8 != null) return d8;
        return checkAdjacent(pos5.add(0, 0, -1));
    }

    private BlockData checkAdjacent(BlockPos base) {
        if (isPosSolid(base.add(0, -1, 0))) {
            return new BlockData(base.add(0, -1, 0), Direction.UP);
        } else if (isPosSolid(base.add(-1, 0, 0))) {
            return new BlockData(base.add(-1, 0, 0), Direction.EAST);
        } else if (isPosSolid(base.add(1, 0, 0))) {
            return new BlockData(base.add(1, 0, 0), Direction.WEST);
        } else if (isPosSolid(base.add(0, 0, 1))) {
            return new BlockData(base.add(0, 0, 1), Direction.NORTH);
        } else if (isPosSolid(base.add(0, 0, -1))) {
            return new BlockData(base.add(0, 0, -1), Direction.SOUTH);
        }
        return null;
    }

    private boolean isAirBlock(BlockState state) {
        return state.isAir() || state.isReplaceable();
    }

    private boolean towering() {
        return client.player != null
                && addonTower.value
                && !isPlayerMoving()
                && client.options.jumpKey.isPressed()
                && !client.player.hasStatusEffect(StatusEffects.JUMP_BOOST);
    }

    private boolean keepY() {
        SpeedModule speed = Client.INSTANCE.moduleManager.getModule(SpeedModule.class);
        boolean speedOn = speed != null && speed.enabled;
        return keepYVal.value && (keepYMode.value.equals("Always")
                || (keepYMode.value.equals("Speed Only") && speedOn && !client.options.jumpKey.isPressed()));
    }

    private boolean towerMoving() {
        return client.player != null
                && towerMove.value
                && !keepY()
                && client.options.jumpKey.isPressed()
                && isPlayerMoving();
    }

    private void towerMove() {
        var p = client.player;
        if (p == null) return;
        double my = p.getVelocity().y;
        if (isBlockBelow(0.76D) && !isBlockBelow(0.75D) && my > 0.23D && my < 0.25D) {
            setVelocityY(p, Math.round(p.getY()) - p.getY());
        }

        if (isBlockBelow(0.0001D)) {
            var v = p.getVelocity();
            p.setVelocity(v.x * 0.9D, 0.41999998688698D, v.z * 0.9D);
        } else if (p.getY() >= Math.round(p.getY()) - 0.0001D
                && p.getY() <= Math.round(p.getY()) + 0.0001D
                && !client.options.sneakKey.isPressed()) {
            setVelocityY(p, 0.0D);
        }
    }

    private void tower() {
        var p = client.player;
        if (p == null) return;
        p.setSprinting(false);
        setPlayerSpeed(0.0D);
        towerMove();
    }

    private float getYawBackward() {
        var p = client.player;
        float yaw = MathHelper.wrapDegrees(p.getYaw());
        var input = p.input.getMovementInput();
        float strafe = input.x;
        float forward = input.y;

        if (forward != 0.0F) {
            if (strafe < 0.0F) {
                yaw += forward < 0.0F ? 135.0F : 45.0F;
            } else if (strafe > 0.0F) {
                yaw -= forward < 0.0F ? 135.0F : 45.0F;
            } else if (strafe == 0.0F && forward < 0.0F) {
                yaw -= 180.0F;
            }
        } else {
            if (strafe < 0.0F) {
                yaw += 90.0F;
            } else if (strafe > 0.0F) {
                yaw -= 90.0F;
            }
        }

        return MathHelper.wrapDegrees(yaw - 180.0F);
    }

    private void placeBlock() {
        var p = client.player;
        if (p == null || blockData == null || client.interactionManager == null) return;

        int slot = neededSlot();
        if (slot < 0) return;

        boolean silent = addonSilent.value;
        if (silent) {
            if (client.getNetworkHandler() != null) {
                client.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
            }
        } else if (p.getInventory().getSelectedSlot() != slot) {
            p.getInventory().setSelectedSlot(slot);
        }

        ItemStack stack = p.getInventory().getStack(slot);
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) return;

        Vec3d vec = getVec3(blockData.position, blockData.facing);
        BlockHitResult hit = new BlockHitResult(vec, blockData.facing, blockData.position, false);

        if (client.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit).isAccepted()) {
            if (addonSwing.value) {
                p.swingHand(Hand.MAIN_HAND);
            } else if (client.getNetworkHandler() != null) {
                client.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
            }
            applyReturnSpeed();
        }
    }

    private Vec3d getVec3(BlockPos pos, Direction facing) {
        double x = pos.getX();
        double y = pos.getY();
        double z = pos.getZ();
        double random = ThreadLocalRandom.current().nextDouble();

        if (facing == Direction.NORTH) {
            x += random;
        } else if (facing == Direction.SOUTH) {
            x += random;
            z += 1.0D;
        } else if (facing == Direction.WEST) {
            z += random;
        } else if (facing == Direction.EAST) {
            z += random;
            x += 1.0D;
        }

        if (facing == Direction.UP) {
            x += random;
            z += random;
            y += 1.0D;
        } else {
            y += random;
        }

        return new Vec3d(x, y, z);
    }

    /* ==================== Advanced Mode ==================== */

    private void advancedPre(MotionEvent event) {
        var p = client.player;

        if (p.isOnGround()) {
            sfAirTicks = 0;
        } else {
            sfAirTicks++;
        }

        boolean sneakDown = sneakDown();
        double belowOffset = sneakDown ? 1.5D : 1.0D;
        sfTarget = null;

        float[] rotations = null;
        String rotationMode = rotation.value;

        if (sfKeepRotations.value && countBlocks() > 0) {
            if (rotationMode.equals("DEFAULT")) {
                float[] base = rotationTo(sfLastX, sfLastY, sfLastZ, p.getX(), p.getY() + p.getEyeHeight(p.getPose()), p.getZ());
                rotations = new float[]{base[0], 77.0F};
                event.set(base[0], 77.0F);
                sfSentYaw = base[0];
                sfSentPitch = 77.0F;
            } else if (rotationMode.equals("EYE_ANGLE")) {
                float pitchValue = 85.0F + (float) (Math.random() * 2.0D);
                event.pitch = pitchValue;
                sfSentPitch = pitchValue;
                sfSentYaw = p.getYaw();
            } else {
                event.set(sfSentYaw, sfSentPitch);
            }
        }

        if (countHotbarBlocks() <= 0) {
            if (client.currentScreen instanceof HandledScreen) {
                applyRotation(event);
                return;
            }

            sfPlaceY = p.getY();
            int inventoryBlock = findInventoryBlock();
            if (inventoryBlock != -1 && hotbarMove.value) {
                swapInventorySlot(inventoryBlock, Math.clamp(sfBlockSlot.value.intValue(), 1, 9) - 1);
            }
            applyRotation(event);
            return;
        }

        long delayMs = sfDelay.value.longValue();
        if (!sfPlaceTimer.hasElapsed(delayMs) && delayMs > 20L) {
            applyRotation(event);
            return;
        }

        if (sfSlow.value) {
            var v = p.getVelocity();
            p.setVelocity(v.x * 0.75D, v.y, v.z * 0.75D);
        }

        if (sprintMode.value.equals("Off") || !keepSprint.value) {
            p.setSprinting(false);
        } else {
            applySprintState();
        }

        if (sfKeepY.value) {
            if (sfPlaceY == -1.0D && !p.verticalCollision) {
                sfPlaceY = Math.floor(p.getY());
            }

            if (sfPlaceY == -1.0D && p.verticalCollision
                    || Math.abs(sfPlaceY - p.getY()) >= 0.41D && p.verticalCollision
                    || p.getVelocity().y > 0.0D && Math.abs(p.getVelocity().x) <= 0.05D && Math.abs(p.getVelocity().z) <= 0.05D
                    && client.options.jumpKey.isPressed()
                    || client.options.sneakKey.isPressed()) {
                sfPlaceY = p.getY();
            }
        } else {
            sfPlaceY = p.getY();
        }

        BlockPos blockPos = BlockPos.ofFloored(p.getX(), sfPlaceY - belowOffset, p.getZ());

        if (stairs.value && client.options.jumpKey.isPressed() && isPlayerMoving() && !sfKeepY.value) {
            double vy = p.getVelocity().y;
            if (isBlockBelow(0.76D) && !isBlockBelow(0.75D) && vy > 0.23D && vy < 0.25D) {
                setVelocityY(p, Math.round(p.getY()) - p.getY());
            }

            if (isBlockBelow(1.0E-4D)) {
                setVelocityY(p, 0.41965F);
            } else if (p.getY() >= Math.round(p.getY()) - 1.0E-4D
                    && p.getY() <= Math.round(p.getY()) + 1.0E-4D
                    && !client.options.sneakKey.isPressed()) {
                setVelocityY(p, 0.0D);
            }
        }

        if (sfExtend.value != 0.0D) {
            Vec3d extended = extendPosition(new Vec3d(p.getX(), sfPlaceY - belowOffset, p.getZ()),
                    isPlayerMoving() ? sfExtend.value.doubleValue() : 0.0D);
            BlockPos extendedPos = BlockPos.ofFloored(extended);
            if (findTarget(extendedPos) != null) {
                blockPos = extendedPos;
            }
        }

        BlockState stateAtTarget = client.world.getBlockState(blockPos);
        if (isReplaceable(stateAtTarget)) {
            if (shouldRayCastAdvanced()) {
                sfTarget = new BridgeTarget(null, null);
                rayCastTarget();
            } else {
                sfTarget = findTarget(blockPos);
            }

            if (sfTarget != null) {
                if (rotationMode.equals("SIDE")) {
                    if (sfTarget.pos != null && sfTarget.facing != null) {
                        Vec3d aim = getAimPoint(sfTarget.pos, sfTarget.facing);
                        rotations = rotationTo(p.getX(), p.getY() + p.getEyeHeight(p.getPose()), p.getZ(),
                                aim.x, aim.y, aim.z);
                    }
                } else if (rotationMode.equals("BACKWARD")) {
                    if (sfTarget.pos != null && sfTarget.facing != null) {
                        rotations = backwardRotations(sfTarget.pos, sfTarget.facing);
                    }
                }

                if (rotations != null) {
                    float pitchValue = rotations[1];
                    float yawValue = rotations[0];
                    float delta = MathHelper.wrapDegrees(yawValue - p.getYaw());
                    yawValue = p.getYaw() + delta;

                    event.set(yawValue, pitchValue);
                    sfSentYaw = yawValue;
                    sfSentPitch = pitchValue;

                    if (sfRotated && placeMode.value.equals("PRE")) {
                        placeAdvanced();
                    }
                    sfRotated = true;
                }
            }
        }

        sfLastX = p.getX();
        sfLastY = p.getY();
        sfLastZ = p.getZ();
        applyRotation(event);
    }

    private void placeAdvanced() {
        var p = client.player;
        if (p == null || client.interactionManager == null) return;
        int blockSlot = getBlockSlot();
        if (blockSlot == -1 || sfTarget == null || sfTarget.pos == null || sfTarget.facing == null) return;
        if (edgeCheck.value && !isOnEdge() && p.isOnGround()) return;

        sfPlaceSlot = blockSlot;
        boolean useSpoof = spoof.value;

        if (useSpoof) {
            if (client.getNetworkHandler() != null) {
                client.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(blockSlot));
            }
        } else if (p.getInventory().getSelectedSlot() != blockSlot) {
            p.getInventory().setSelectedSlot(blockSlot);
        }

        ItemStack stack = useSpoof ? p.getInventory().getStack(blockSlot)
                : p.getInventory().getStack(p.getInventory().getSelectedSlot());

        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) {
            if (useSpoof && client.getNetworkHandler() != null) {
                client.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(p.getInventory().getSelectedSlot()));
            }
            return;
        }

        Vec3d hitVec = sfTarget.hitVec != null ? sfTarget.hitVec : randomHitVec();
        BlockHitResult hit = new BlockHitResult(hitVec, sfTarget.facing, sfTarget.pos, false);

        if (client.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit).isAccepted()) {
            swingAdvanced();
            applyReturnSpeed();

            boolean still = Math.abs(p.getVelocity().x) <= 0.05D && Math.abs(p.getVelocity().z) <= 0.05D;
            if (towerMode.value.equals("SLOW")) {
                sfTowering = !p.isOnGround() && p.getVelocity().y > 0.0D && still
                        && client.options.jumpKey.isPressed() && !p.hasStatusEffect(StatusEffects.JUMP_BOOST);
            } else if (towerMode.value.equals("TRUE") && !p.isOnGround() && p.getVelocity().y > 0.0D && still
                    && client.options.jumpKey.isPressed() && !p.hasStatusEffect(StatusEffects.JUMP_BOOST)) {
                setVelocityY(p, 0.41986F);

                if (towerCenter.value && Math.floor(p.getX()) + 0.5D - p.getX() != 0.0D) {
                    p.setPosition(Math.floor(p.getX()) + 0.5D, p.getY(), Math.floor(p.getZ()) + 0.5D);
                }

                if (client.options.jumpKey.isPressed()) {
                    p.setOnGround(false);
                }
            }

            sfPlaceTimer.reset();
        }

        if (useSpoof && client.getNetworkHandler() != null) {
            client.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(p.getInventory().getSelectedSlot()));
        }
    }

    private void swingAdvanced() {
        var p = client.player;
        if (p == null) return;
        switch (swingMode.value) {
            case "CLIENT" -> p.swingHand(Hand.MAIN_HAND);
            case "SILENT" -> {
                if (client.getNetworkHandler() != null) {
                    client.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
                }
            }
            default -> {
            }
        }
    }

    private boolean shouldRayCastAdvanced() {
        return raycast.value || sneakDown();
    }

    private void rayCastTarget() {
        var p = client.player;
        double reach = p.getBlockInteractionRange();
        double dx = p.getX() - sfLastX;
        double dy = sneakDown() ? -0.25D : Math.max(p.getY() - sfLastY, 0.0D);
        double dz = p.getZ() - sfLastZ;
        Vec3d eye = new Vec3d(p.getX(), sfPlaceY - (sneakDown() ? 1.5D : 1.0D), p.getZ());
        Vec3d end = eye.add(-dx * reach, -dy * reach, -dz * reach);

        BlockHitResult hit = client.world.raycast(new RaycastContext(eye, end,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
        if (hit.getType() == HitResult.Type.BLOCK) {
            sfTarget.pos = hit.getBlockPos();
            sfTarget.hitVec = hit.getPos();
            sfTarget.facing = hit.getSide();
        }
    }

    private boolean isReplaceable(BlockState state) {
        return state.isAir() || state.isReplaceable();
    }

    private boolean canPlaceAgainst(BlockPos pos) {
        BlockState state = client.world.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity()) return false;
        if (state.isOf(Blocks.CRAFTING_TABLE) || state.isOf(Blocks.ENCHANTING_TABLE)) return false;
        return !state.getCollisionShape(client.world, pos).isEmpty();
    }

    private BridgeTarget findTarget(BlockPos pos) {
        int[][] anchors = {
                {0, 0, 0}, {-1, 0, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, -1},
                {-1, 0, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, -1},
                {0, -1, 0}, {1, -1, 0}, {-1, -1, 0}, {0, -1, 1}, {0, -1, -1}
        };

        for (int[] anchor : anchors) {
            BridgeTarget target = targetAt(pos.add(anchor[0], anchor[1], anchor[2]));
            if (target != null) return target;
        }
        return null;
    }

    private BridgeTarget targetAt(BlockPos base) {
        if (canPlaceAgainst(base.add(0, -1, 0))) {
            return new BridgeTarget(base.add(0, -1, 0), Direction.UP);
        } else if (canPlaceAgainst(base.add(-1, 0, 0))) {
            return new BridgeTarget(base.add(-1, 0, 0), Direction.EAST);
        } else if (canPlaceAgainst(base.add(1, 0, 0))) {
            return new BridgeTarget(base.add(1, 0, 0), Direction.WEST);
        } else if (canPlaceAgainst(base.add(0, 0, 1))) {
            return new BridgeTarget(base.add(0, 0, 1), Direction.NORTH);
        } else if (canPlaceAgainst(base.add(0, 0, -1))) {
            return new BridgeTarget(base.add(0, 0, -1), Direction.SOUTH);
        }
        return null;
    }

    private Vec3d getAimPoint(BlockPos pos, Direction facing) {
        return pos.toCenterPos().add(Vec3d.of(facing.getVector()).multiply(0.5D));
    }

    private float[] backwardRotations(BlockPos pos, Direction facing) {
        double x = 0.0D, y = 0.0D, z = 0.0D;
        switch (facing) {
            case UP -> {
                x = 0.5D;
                y = 1.0D;
                z = 0.5D;
            }
            case NORTH -> {
                x = 0.5D;
                y = 0.9D;
                z = 1.0D;
            }
            case SOUTH -> {
                x = 0.5D;
                y = 0.9D;
                z = 0.0D;
            }
            case WEST -> {
                x = 1.0D;
                y = 0.9D;
                z = 0.5D;
            }
            case EAST -> {
                x = 0.0D;
                y = 0.9D;
                z = 0.5D;
            }
            default -> {
            }
        }

        var p = client.player;
        double dX = pos.getX() + x - p.getX();
        double dY = pos.getY() + y - (p.getY() + p.getEyeHeight(p.getPose()));
        double dZ = pos.getZ() + z - p.getZ();
        return new float[]{
                (float) (Math.atan2(dZ, dX) * 180.0D / Math.PI) - 90.0F,
                (float) -(Math.atan2(dY, Math.sqrt(dX * dX + dZ * dZ)) * 180.0D / Math.PI)
        };
    }

    private float[] rotationTo(double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        double dX = toX - fromX;
        double dY = toY - fromY;
        double dZ = toZ - fromZ;
        double dist = Math.hypot(dX, dZ);
        float yawValue = (float) (Math.atan2(dZ, dX) * 180.0D / Math.PI) - 90.0F;
        float pitchValue = (float) -(Math.atan2(dY, dist) * 180.0D / Math.PI);
        return new float[]{MathHelper.wrapDegrees(yawValue), MathHelper.wrapDegrees(pitchValue)};
    }

    private Vec3d randomHitVec() {
        double x = sfTarget.pos.getX() + 0.5D;
        double y = sfTarget.pos.getY() + 0.5D;
        double z = sfTarget.pos.getZ() + 0.5D;

        x += sfTarget.facing.getOffsetX() / 2.0D;
        z += sfTarget.facing.getOffsetZ() / 2.0D;
        y += sfTarget.facing.getOffsetY() / 2.0D;

        if (sfTarget.facing != Direction.UP && sfTarget.facing != Direction.DOWN) {
            y += randomBetween(0.49D, 0.5D);
        } else {
            x += randomBetween(0.3D, -0.3D);
            z += randomBetween(0.3D, -0.3D);
        }

        if (sfTarget.facing == Direction.WEST || sfTarget.facing == Direction.EAST) {
            z += randomBetween(0.3D, -0.3D);
        }

        if (sfTarget.facing == Direction.SOUTH || sfTarget.facing == Direction.NORTH) {
            x += randomBetween(0.3D, -0.3D);
        }

        return new Vec3d(x, y, z);
    }

    private double randomBetween(double first, double second) {
        return Math.random() * (first - second) + second;
    }

    private Vec3d extendPosition(Vec3d vec, double extend) {
        var p = client.player;
        float playerYaw = p.getYaw();
        double x = Math.cos((playerYaw + 90.0F) * Math.PI / 180.0D) * extend;
        double z = Math.sin((playerYaw + 90.0F) * Math.PI / 180.0D) * extend;
        return vec.add(x, 0.0D, z);
    }

    private boolean isBlockBelow(double distance) {
        var p = client.player;
        return p != null && client.world != null
                && !client.world.isSpaceEmpty(p, p.getBoundingBox().offset(0.0D, -distance, 0.0D));
    }

    private boolean isOnEdge() {
        var p = client.player;
        if (p == null || client.world == null) return false;

        double x = p.getVelocity().x;
        double z = p.getVelocity().z;
        double startX = x;
        double startZ = z;
        double step = 0.05D;

        while (x != 0.0D && client.world.isSpaceEmpty(p, p.getBoundingBox().offset(x, -1.0D, 0.0D))) {
            if (x < step && x >= -step) {
                x = 0.0D;
            } else if (x > 0.0D) {
                x -= step;
            } else {
                x += step;
            }
        }

        while (z != 0.0D && client.world.isSpaceEmpty(p, p.getBoundingBox().offset(0.0D, -1.0D, z))) {
            if (z < step && z >= -step) {
                z = 0.0D;
            } else if (z > 0.0D) {
                z -= step;
            } else {
                z += step;
            }
        }

        while (x != 0.0D && z != 0.0D && client.world.isSpaceEmpty(p, p.getBoundingBox().offset(x, -1.0D, z))) {
            if (x < step && x >= -step) {
                x = 0.0D;
            } else if (x > 0.0D) {
                x -= step;
            } else {
                x += step;
            }

            if (z < step && z >= -step) {
                z = 0.0D;
            } else if (z > 0.0D) {
                z -= step;
            } else {
                z += step;
            }
        }

        return startX != x || startZ != z;
    }

    private boolean sneakDown() {
        var p = client.player;
        return sfDown.value && p != null && client.options.sneakKey.isPressed()
                && p.getVelocity().y < 0.0D && !client.options.jumpKey.isPressed();
    }

    /* ==================== Shared Helpers ==================== */

    private void applyRotation(MotionEvent event) {
        var p = client.player;
        if (p == null) return;
        RotationStorage.yaw = event.yaw;
        RotationStorage.pitch = event.pitch;
        RotationStorage.active = event.yaw != p.getYaw() || event.pitch != p.getPitch();
    }

    private int countBlocks() {
        var p = client.player;
        if (p == null) return 0;
        int count = 0;
        for (int slot = 9; slot <= 44; slot++) {
            if (!p.playerScreenHandler.getSlot(slot).hasStack()) continue;
            ItemStack stack = p.playerScreenHandler.getSlot(slot).getStack();
            if (isUsableBlock(stack)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private int countHotbarBlocks() {
        var p = client.player;
        if (p == null) return 0;
        int count = 0;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = p.getInventory().getStack(slot);
            if (isUsableBlock(stack)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private int findInventoryBlock() {
        var p = client.player;
        if (p == null) return -1;
        for (int slot = 9; slot <= 35; slot++) {
            if (!p.playerScreenHandler.getSlot(slot).hasStack()) continue;
            if (isUsableBlock(p.playerScreenHandler.getSlot(slot).getStack())) {
                return slot;
            }
        }
        return -1;
    }

    private boolean isUsableBlock(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() <= 0) return false;
        if (!(stack.getItem() instanceof BlockItem) || !isValid(stack.getItem())) return false;
        String displayName = stack.getName().getString();
        return displayName == null || !displayName.contains("Pumpkinator");
    }

    private int getBlockSlot() {
        var p = client.player;
        if (p == null) return -1;
        int slot = -1;
        int size = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = p.getInventory().getStack(i);
            if (isUsableBlock(stack) && stack.getCount() > size) {
                size = stack.getCount();
                slot = i;
                if (!biggestStack.value) return slot;
            }
        }
        return slot;
    }

    private int neededSlot() {
        var p = client.player;
        if (p == null) return -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = p.getInventory().getStack(i);
            if (isUsableBlock(stack)) {
                return i;
            }
        }
        return p.getInventory().getSelectedSlot();
    }

    private void swapInventorySlot(int invSlot, int hotbarSlot) {
        var p = client.player;
        if (client.interactionManager == null || p == null || invSlot < 0 || hotbarSlot < 0 || hotbarSlot >= 9) return;
        client.interactionManager.clickSlot(p.playerScreenHandler.syncId, invSlot, hotbarSlot,
                SlotActionType.SWAP, p);
    }

    private boolean isPlayerMoving() {
        var p = client.player;
        if (p == null) return false;
        var input = p.input.getMovementInput();
        return input.x != 0.0F || input.y != 0.0F;
    }

    private double getBaseMoveSpeed() {
        double baseSpeed = 0.2873D;
        var p = client.player;
        if (p != null && p.hasStatusEffect(StatusEffects.SPEED)) {
            int amplifier = p.getStatusEffect(StatusEffects.SPEED).getAmplifier();
            baseSpeed *= 1.0D + 0.2D * (amplifier + 1);
        }
        return baseSpeed;
    }

    private void setPlayerSpeed(double speed) {
        var p = client.player;
        if (p == null) return;
        var input = p.input.getMovementInput();
        double forward = input.y;
        double strafe = input.x;
        float playerYaw = p.getYaw();

        if (forward == 0.0D && strafe == 0.0D) {
            p.setVelocity(0.0D, p.getVelocity().y, 0.0D);
        } else {
            if (forward != 0.0D) {
                if (strafe > 0.0D) {
                    playerYaw += (forward > 0.0D ? -45.0F : 45.0F);
                } else if (strafe < 0.0D) {
                    playerYaw += (forward > 0.0D ? 45.0F : -45.0F);
                }
                strafe = 0.0D;
                forward = forward > 0.0D ? 1.0D : -1.0D;
            }
            double rad = Math.toRadians(playerYaw + 90.0F);
            double cos = Math.cos(rad);
            double sin = Math.sin(rad);
            double x = forward * speed * cos + strafe * speed * sin;
            double z = forward * speed * sin - strafe * speed * cos;
            p.setVelocity(x, p.getVelocity().y, z);
        }
    }

    private void applyReturnSpeed() {
        var p = client.player;
        if (!returnSpeed.value || p == null || client.world == null || !isPlayerMoving()) return;
        double target = getBaseMoveSpeed() * returnSpeedValue.value;
        double current = Math.hypot(p.getVelocity().x, p.getVelocity().z);
        if (current < target) {
            setPlayerSpeed(target);
        }
    }

    public boolean isDisablingSprint() {
        return enabled && (sprintMode.value.equals("Off") || (!isAdvanced() && towering()));
    }

    private void applySprintState() {
        var p = client.player;
        if (p == null) return;
        if (sprintMode.value.equals("Off") || (!isAdvanced() && towering())) {
            p.setSprinting(false);
            return;
        }
        boolean canSprint = (p.getHungerManager().getFoodLevel() > 6 || p.getAbilities().allowFlying)
                && !p.isSneaking() && !p.isUsingItem() && !p.horizontalCollision
                && !p.hasStatusEffect(StatusEffects.BLINDNESS);
        if (!canSprint) return;
        if (sprintMode.value.equals("Omni")) {
            if (isPlayerMoving()) {
                p.setSprinting(true);
            }
        } else if (p.input.getMovementInput().y > 0.0F) {
            p.setSprinting(true);
        }
    }

    public boolean isScaffoldTimerActive() {
        return enabled
                && gameSpeed.value
                && Math.abs(gameSpeedValue.value - 1.0F) > 0.001F
                && (!gameSpeedMouse4.value || MouseUtils.isSideButtonDown());
    }

    private void applyScaffoldTimer() {
        TimerModule timerMod = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(TimerModule.class) : null;
        if (timerMod != null && timerMod.isTimerActive()) {
            timerModified = false;
            return;
        }
        if (isScaffoldTimerActive()) {
            setTimer(gameSpeedValue.value);
            timerModified = true;
        } else if (timerModified) {
            resetScaffoldTimer();
        }
    }

    private void resetScaffoldTimer() {
        if (!timerModified) return;
        timerModified = false;
        TimerModule timerMod = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(TimerModule.class) : null;
        SpeedModule speedMod = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(SpeedModule.class) : null;
        if ((timerMod == null || !timerMod.isTimerActive()) && (speedMod == null || !speedMod.isGameSpeedActive())) {
            setTimer(1.0F);
        }
    }

    private boolean safeWalk() {
        if (addonSafeWalk.value) return true;
        if (!isAdvanced() || !sfSafeWalk.value || client.player == null) return false;
        return sfTarget != null && countHotbarBlocks() > 0;
    }

    private static void setVelocityY(net.minecraft.entity.Entity entity, double y) {
        var velocity = entity.getVelocity();
        entity.setVelocity(velocity.x, y, velocity.z);
    }

    /* ==================== Inner Types ==================== */

    private record BlockData(BlockPos position, Direction facing) {
    }

    private static final class BridgeTarget {
        BlockPos pos;
        Direction facing;
        Vec3d hitVec;

        BridgeTarget(BlockPos pos, Direction facing) {
            this.pos = pos;
            this.facing = facing;
        }
    }
}
