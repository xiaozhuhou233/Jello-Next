package io.github.sst.remake.module.impl.item;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.PreOpenScreenEvent;
import io.github.sst.remake.event.impl.game.EndTickEvent;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.net.SendPacketEvent;
import io.github.sst.remake.event.impl.game.player.MotionEvent;
import io.github.sst.remake.event.impl.game.player.RotateEvent;
import io.github.sst.remake.event.impl.game.render.RenderWorld2DEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.render.MvpOutroModule;
import io.github.sst.remake.module.impl.world.ViaFixModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.game.combat.RotationUtils;
import io.github.sst.remake.util.game.combat.data.Rotation;
import io.github.sst.remake.util.game.net.ViaUtils;
import io.github.sst.remake.util.game.player.InventoryUtils;
import io.github.sst.remake.util.game.world.RaytraceUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.math.timer.TogglableTimer;
import io.github.sst.remake.util.porting.CoreRenderer;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.EnderChestBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.EnderChestBlockEntity;
import net.minecraft.block.enums.ChestType;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.s2c.play.CloseScreenS2CPacket;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.WorldChunk;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

@SuppressWarnings({"unused", "DataFlowIssue"})
public class ChestStealerModule extends Module {
    public final ModeSetting mode = new ModeSetting("Mode", "Stealer mode", 0, "Normal", "Smart");
    public final BooleanSetting onlyChest = new BooleanSetting("Only Chest", "Ignore server menu GUIs that are not real chests", true);
    public final BooleanSetting silent = new BooleanSetting("Silent", "Steals without showing the chest GUI.", false);
    public final BooleanSetting silentUi = new BooleanSetting("Silent UI", "Floating Jello blur UI above the opened chest in Silent mode.", true)
            .hide(() -> !silent.value);
    public final SliderSetting silentUiSize = new SliderSetting("Silent UI Size", "Scale multiplier for the floating Silent Chest UI", 1.0F, 0.5F, 2.0F, 0.05F)
            .hide(() -> !silent.value || !silentUi.value);
    public final BooleanSetting aura = new BooleanSetting("Aura", "Automatically open chests near you.", false);
    public final BooleanSetting ignoreJunk = new BooleanSetting("Ignore junk", "Ignores useless items.", true);
    public final BooleanSetting close = new BooleanSetting("Close", "Automatically closes the chest when done", true)
            .hide(() -> silent.value);
    public final SliderSetting delay = new SliderSetting("Delay", "Click delay (seconds)", 0.08f, 0.0f, 1.0f, 0.01f)
            .hide(() -> mode.value.equals("Smart"));
    public final SliderSetting firstItem = new SliderSetting("First item delay", "Delay before grabbing first item (seconds)", 0.10f, 0.0f, 1.0f, 0.01f)
            .hide(() -> mode.value.equals("Smart"));

    public boolean stealingInProgress;
    private boolean silentStealing;
    private final ConcurrentHashMap<BlockPos, Boolean> chests = new ConcurrentHashMap<>();
    private final TogglableTimer auraTimer = new TogglableTimer();
    private BlockPos targetChestPos;
    private Rotation auraRotation;

    private int activeSyncId = -1;
    private boolean activeChestVerified;
    private long chestOpenedAtMs;
    private long lastClickAtMs;
    private long lastInteractedChestMs;
    private BlockPos lastInteractedChestPos;
    private int legacyCloseWaitTicks;

    // Floating Sigma Jello Gaussian-blur Silent Chest UI state
    private static final long SILENT_UI_OPEN_NS = 220_000_000L;
    private static final long SILENT_UI_CLOSE_NS = 150_000_000L;
    private static final long SILENT_SLOT_FLASH_NS = 240_000_000L;
    private BlockPos silentChestPos;
    private Vec3d silentChestAnchor;
    private String silentChestTitle = "Chest";
    private int silentUiRows = 3;
    private boolean silentUiVisible;
    private boolean silentUiClosing;
    private long silentUiOpenNs;
    private long silentUiCloseNs;
    private final ItemStack[] silentDisplayStacks = new ItemStack[54];
    private final long[] silentSlotFlashNs = new long[54];

    public boolean isIslandStealingActive() {
        return stealingInProgress || silentStealing || (silentUiVisible && !silentUiClosing)
                || (client.currentScreen instanceof GenericContainerScreen && activeChestVerified);
    }

    /**
     * Returns only the important/non-trash items remaining in the active chest
     * (blocks, golden apples, useful potions, weapons, armor, tools, pearls, etc.)
     * for the Jello Next Dynamic Island horizontal icon strip.
     */
    public List<ItemStack> getIslandWantedChestItems() {
        List<ItemStack> wanted = new ArrayList<>();
        if (client.player != null && client.player.currentScreenHandler instanceof GenericContainerScreenHandler handler) {
            int totalSlots = Math.min(handler.getRows() * 9, handler.slots.size());
            for (int i = 0; i < totalSlots; i++) {
                ItemStack st = handler.getSlot(i).getStack();
                if (st != null && !st.isEmpty() && !InventoryUtils.isJunkItem(st, true)) {
                    wanted.add(st);
                    if (wanted.size() >= 9) break;
                }
            }
            return wanted;
        }
        if (silentUiVisible) {
            int totalSlots = Math.min(Math.max(1, silentUiRows * 9), silentDisplayStacks.length);
            for (int i = 0; i < totalSlots; i++) {
                ItemStack st = silentDisplayStacks[i];
                if (st != null && !st.isEmpty() && !InventoryUtils.isJunkItem(st, true)) {
                    wanted.add(st);
                    if (wanted.size() >= 9) break;
                }
            }
        }
        return wanted;
    }

    public float getIslandStealProgress() {
        if (client.player != null && client.player.currentScreenHandler instanceof GenericContainerScreenHandler handler) {
            int totalSlots = handler.getRows() * 9;
            int remaining = 0;
            for (int i = 0; i < totalSlots && i < handler.slots.size(); i++) {
                if (!handler.slots.get(i).getStack().isEmpty()) remaining++;
            }
            return MathHelper.clamp(1.0F - (remaining / (float) Math.max(1, totalSlots)), 0.08F, 1.0F);
        }
        if (silentUiVisible) {
            int totalSlots = Math.max(1, silentUiRows * 9);
            int remaining = 0;
            for (int i = 0; i < totalSlots && i < silentDisplayStacks.length; i++) {
                if (silentDisplayStacks[i] != null && !silentDisplayStacks[i].isEmpty()) remaining++;
            }
            return MathHelper.clamp(1.0F - (remaining / (float) totalSlots), 0.12F, 1.0F);
        }
        return 0.5F;
    }

    // Smart mode fields (Fitts' Law model)
    private double lastClickX = -1;
    private double lastClickY = -1;
    private final Random random = new Random();
    private int clickCount = 0;
    private double lastDelay = 0;
    private static final double FITTS_A = 0.05;
    private static final double FITTS_B = 0.08;
    private static final double FITTS_W = 32.0;

    public ChestStealerModule() {
        super("ChestStealer", "Steals items from chests.", Category.ITEM);
    }

    @Override
    public void onEnable() {
        resetState(true);
    }

    @Override
    public void onDisable() {
        resetState(true);
    }

    private void resetState(boolean clearOpenedChests) {
        targetChestPos = null;
        auraRotation = null;
        stealingInProgress = false;
        silentStealing = false;
        activeSyncId = -1;
        activeChestVerified = false;
        chestOpenedAtMs = 0L;
        lastClickAtMs = 0L;
        legacyCloseWaitTicks = 0;
        clearSilentUiImmediate();
        resetHumanState();
        if (clearOpenedChests && !chests.isEmpty()) {
            chests.clear();
        }
    }

    private void clearSilentUiImmediate() {
        silentChestPos = null;
        silentChestAnchor = null;
        silentUiVisible = false;
        silentUiClosing = false;
        silentUiOpenNs = 0L;
        silentUiCloseNs = 0L;
        Arrays.fill(silentDisplayStacks, ItemStack.EMPTY);
        Arrays.fill(silentSlotFlashNs, 0L);
    }

    private void beginCloseSilentUi() {
        if (!silentUiVisible || silentUiClosing) return;
        silentUiClosing = true;
        silentUiCloseNs = System.nanoTime();
    }

    public boolean isSilentUiVisible() {
        return silentUiVisible;
    }

    @Subscribe
    public void onSendPacket(SendPacketEvent event) {
        if (client.world == null) return;
        if (event.packet instanceof PlayerInteractBlockC2SPacket interact) {
            BlockPos pos = interact.getBlockHitResult().getBlockPos();
            if (pos != null) {
                Block block = client.world.getBlockState(pos).getBlock();
                if (isContainerBlock(block)) {
                    lastInteractedChestMs = System.currentTimeMillis();
                    lastInteractedChestPos = pos.toImmutable();
                }
            }
        } else if (event.packet instanceof CloseHandledScreenC2SPacket) {
            beginCloseSilentUi();
        }
    }

    @Subscribe
    public void onReceivePacket(ReceivePacketEvent event) {
        if (event.packet instanceof CloseScreenS2CPacket) {
            silentStealing = false;
            stealingInProgress = false;
            beginCloseSilentUi();
        }
    }

    @Subscribe
    public void onRotate(RotateEvent event) {
        if (aura.value && auraRotation != null) {
            event.yaw = auraRotation.yaw;
            event.pitch = auraRotation.pitch;
        }
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        resetState(true);
        lastInteractedChestMs = 0L;
        lastInteractedChestPos = null;
    }

    @Subscribe
    public void onTick(EndTickEvent event) {
        if (!enabled || client.player == null || client.world == null || client.interactionManager == null) return;
        if (silent.value) {
            handleSilentTick();
        } else {
            handleNormalTick();
        }
    }

    @Subscribe
    public void onPreOpenScreen(PreOpenScreenEvent event) {
        if (!enabled || !silent.value) return;
        if (event.screen instanceof GenericContainerScreen chestScreen && shouldSteal(chestScreen)) {
            event.cancel();
            silentStealing = true;
            stealingInProgress = true;
            long now = System.currentTimeMillis();
            chestOpenedAtMs = now;
            lastClickAtMs = now;
            legacyCloseWaitTicks = 0;
            openSilentUi(chestScreen);
        }
    }

    private void openSilentUi(GenericContainerScreen chestScreen) {
        int rows = Math.clamp(chestScreen.getScreenHandler().getRows(), 1, 6);
        String title = chestScreen.getTitle() != null ? chestScreen.getTitle().getString().trim() : "";
        if (title.isEmpty()) {
            title = rows > 3 ? "Double Chest" : "Chest";
        }
        BlockPos pos = resolveOpenedChestPos();
        openSilentUiAt(pos, rows, title, chestScreen.getScreenHandler());
    }

    public void openSilentUiAt(BlockPos pos, int rows, String title, GenericContainerScreenHandler handler) {
        silentChestPos = pos;
        silentChestAnchor = computeChestAnchor(pos);
        silentUiRows = Math.clamp(rows, 1, 6);
        silentChestTitle = (title == null || title.isBlank()) ? (silentUiRows > 3 ? "Double Chest" : "Chest") : title;
        silentUiVisible = silentChestAnchor != null;
        silentUiClosing = false;
        silentUiOpenNs = System.nanoTime();
        silentUiCloseNs = 0L;
        Arrays.fill(silentDisplayStacks, ItemStack.EMPTY);
        Arrays.fill(silentSlotFlashNs, 0L);
        if (handler != null) {
            int count = Math.min(silentUiRows * 9, Math.min(silentDisplayStacks.length, handler.slots.size()));
            for (int i = 0; i < count; i++) {
                silentDisplayStacks[i] = handler.getSlot(i).getStack().copy();
            }
        }
    }

    private BlockPos resolveOpenedChestPos() {
        if (targetChestPos != null) return targetChestPos;
        if (lastInteractedChestPos != null && System.currentTimeMillis() - lastInteractedChestMs <= 3500L) {
            return lastInteractedChestPos;
        }
        if (client.player == null) return null;
        BlockPos closest = null;
        double bestDistSq = 6.5D * 6.5D;
        for (BlockPos candidate : collectNearbyChestPositions(1)) {
            double distSq = client.player.squaredDistanceTo(
                    candidate.getX() + 0.5D, candidate.getY() + 0.5D, candidate.getZ() + 0.5D);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                closest = candidate;
            }
        }
        return closest;
    }

    private Vec3d computeChestAnchor(BlockPos pos) {
        if (pos == null) return null;
        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 1.06D;
        double cz = pos.getZ() + 0.5D;
        if (client.world != null) {
            BlockState state = client.world.getBlockState(pos);
            if (state.getBlock() instanceof ChestBlock && state.contains(ChestBlock.CHEST_TYPE)) {
                ChestType type = state.get(ChestBlock.CHEST_TYPE);
                if (type != ChestType.SINGLE) {
                    Direction otherDir = ChestBlock.getFacing(state);
                    cx += otherDir.getOffsetX() * 0.5D;
                    cz += otherDir.getOffsetZ() * 0.5D;
                }
            }
        }
        return new Vec3d(cx, cy, cz);
    }

    @Subscribe
    public void onMotion(MotionEvent event) {
        if (!enabled || !event.isPre() || client.player == null || client.world == null || client.interactionManager == null) {
            return;
        }

        if (aura.value) {
            if (auraTimer.getElapsedTime() > 2000L && stealingInProgress) {
                auraTimer.reset();
                stealingInProgress = false;
            }

            if (!auraTimer.enabled) {
                auraTimer.start();
            }

            scanForChests();

            if (targetChestPos != null && client.currentScreen == null && !silentStealing && auraTimer.getElapsedTime() > 1000L) {
                Vec3d chestCenter = new Vec3d(
                        targetChestPos.getX() + 0.5,
                        targetChestPos.getY() + 0.45,
                        targetChestPos.getZ() + 0.5
                );
                Rotation rot = RotationUtils.getRotationsToVector(chestCenter);
                BlockHitResult hitResult = RaytraceUtils.rayTrace(rot.yaw, rot.pitch, 5.0f);

                if (hitResult != null && hitResult.getBlockPos().equals(targetChestPos)) {
                    stealingInProgress = true;
                    lastInteractedChestMs = System.currentTimeMillis();
                    lastInteractedChestPos = targetChestPos.toImmutable();
                    client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hitResult);
                    client.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
                    auraTimer.reset();
                }
            }

            boolean rotated = false;

            for (ConcurrentHashMap.Entry<BlockPos, Boolean> entry : chests.entrySet()) {
                BlockPos pos = entry.getKey();
                boolean opened = entry.getValue();
                double distSq = client.player.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.45, pos.getZ() + 0.5);
                double targetDistSq = targetChestPos != null
                        ? client.player.squaredDistanceTo(
                        targetChestPos.getX() + 0.5,
                        targetChestPos.getY() + 0.45,
                        targetChestPos.getZ() + 0.5)
                        : Double.MAX_VALUE;

                if (!stealingInProgress
                        && distSq < targetDistSq
                        && !opened
                        && distSq < 25.0
                        && auraTimer.getElapsedTime() > 1000L
                        && client.currentScreen == null
                        && !silentStealing) {

                    Vec3d chestCenter = new Vec3d(pos.getX() + 0.5, pos.getY() + 0.45, pos.getZ() + 0.5);
                    Rotation rot = RotationUtils.getRotationsToVector(chestCenter);
                    BlockHitResult hitResult = RaytraceUtils.rayTrace(rot.yaw, rot.pitch, 5.0f);

                    if (hitResult != null && hitResult.getBlockPos().equals(pos)) {
                        targetChestPos = pos;
                        auraRotation = rot;
                        rotated = true;
                    }
                }
            }

            if (!rotated && client.currentScreen == null && !silentStealing && targetChestPos != null) {
                chests.put(targetChestPos, true);
                targetChestPos = null;
                auraRotation = null;
            }
        }
    }

    private void handleSilentTick() {
        if (!silentStealing) return;
        ScreenHandler handler = client.player.currentScreenHandler;

        if (!(handler instanceof GenericContainerScreenHandler chestHandler)) {
            silentStealing = false;
            stealingInProgress = false;
            legacyCloseWaitTicks = 0;
            beginCloseSilentUi();
            return;
        }

        int chestSlotCount = chestHandler.getRows() * 9;
        long now = System.currentTimeMillis();
        if (delay.value > 0.0f && (now - lastClickAtMs) < (long) (delay.value * 1000.0f)) {
            return;
        }

        boolean legacySafe = ViaFixModule.isChestFixActive() || ViaUtils.isLegacy18();
        if (!chestHandler.getCursorStack().isEmpty()) {
            return;
        }

        boolean foundStealable = false;
        for (int i = 0; i < chestSlotCount && i < chestHandler.slots.size(); i++) {
            Slot slot = chestHandler.getSlot(i);
            if (!slot.hasStack()) continue;
            ItemStack stack = slot.getStack();
            if (InventoryUtils.isJunkItem(stack, ignoreJunk.value)) continue;
            if (!InventoryUtils.canAcceptItem(stack)) continue;

            foundStealable = true;
            client.interactionManager.clickSlot(
                    chestHandler.syncId,
                    slot.id,
                    0,
                    SlotActionType.QUICK_MOVE,
                    client.player
            );
            lastClickAtMs = now;
            if (legacySafe) {
                legacyCloseWaitTicks = 1;
                return;
            }
            if (delay.value > 0.0f) {
                return;
            }
        }

        if (!foundStealable) {
            if (legacySafe && legacyCloseWaitTicks > 0) {
                legacyCloseWaitTicks--;
                return;
            }
            client.player.closeHandledScreen();
            silentStealing = false;
            stealingInProgress = false;
            beginCloseSilentUi();
            if (targetChestPos != null) {
                chests.put(targetChestPos, true);
                targetChestPos = null;
            }
        }
    }

    @Subscribe
    public void onRenderWorld2D(RenderWorld2DEvent event) {
        if (!enabled || !silent.value || !silentUi.value || !silentUiVisible) return;
        if (client.world == null || client.player == null || client.options.hudHidden) return;
        if (client.currentScreen != null || MvpOutroModule.shouldHideHud()) return;
        if (silentChestAnchor == null) {
            silentUiVisible = false;
            return;
        }

        long nowNs = System.nanoTime();
        if (!silentUiClosing) {
            if (client.player.currentScreenHandler instanceof GenericContainerScreenHandler chestHandler) {
                int rows = Math.clamp(chestHandler.getRows(), 1, 6);
                silentUiRows = rows;
                int slotCount = Math.min(rows * 9, Math.min(silentDisplayStacks.length, chestHandler.slots.size()));
                for (int i = 0; i < slotCount; i++) {
                    ItemStack live = chestHandler.getSlot(i).getStack();
                    ItemStack prev = silentDisplayStacks[i];
                    if (prev != null && !prev.isEmpty() && (live.isEmpty() || live.getCount() < prev.getCount())) {
                        silentSlotFlashNs[i] = nowNs;
                    }
                    silentDisplayStacks[i] = live.isEmpty() ? ItemStack.EMPTY : live.copy();
                }
            } else {
                beginCloseSilentUi();
            }
        }

        float alpha;
        float popScale;
        float riseOffsetPx;
        if (!silentUiClosing) {
            float t = MathHelper.clamp((float) (nowNs - silentUiOpenNs) / (float) SILENT_UI_OPEN_NS, 0.0F, 1.0F);
            float inv = 1.0F - t;
            float easeOut = 1.0F - inv * inv * inv;
            alpha = easeOut;
            popScale = 0.86F + 0.14F * easeOut;
            riseOffsetPx = (1.0F - easeOut) * 14.0F;
        } else {
            float t = MathHelper.clamp((float) (nowNs - silentUiCloseNs) / (float) SILENT_UI_CLOSE_NS, 0.0F, 1.0F);
            if (t >= 1.0F) {
                clearSilentUiImmediate();
                return;
            }
            float ease = 1.0F - t * t;
            alpha = ease;
            popScale = 0.92F + 0.08F * ease;
            riseOffsetPx = t * 10.0F;
        }
        if (alpha <= 0.01F) return;

        float[] projected = CoreRenderer.projectToWindow(
                silentChestAnchor.x, silentChestAnchor.y, silentChestAnchor.z);
        if (projected == null) return;

        Vec3d camPos = client.gameRenderer.getCamera().getCameraPos();
        double dist = camPos.distanceTo(silentChestAnchor);
        float rawDistScale = MathHelper.clamp((float) (3.2D / Math.max(1.8D, dist)), 0.76F, 1.18F);
        float distScale = MathHelper.lerp(0.55F, 1.0F, rawDistScale);
        float totalScale = distScale * popScale * silentUiSize.value;

        int rows = Math.clamp(silentUiRows, 1, 6);
        int cols = 9;
        float cellSize = 31.0F * totalScale;
        float cellGap = 4.0F * totalScale;
        float padX = 10.0F * totalScale;
        float headerH = 24.0F * totalScale;
        float padBottom = 10.0F * totalScale;
        float radius = 8.0F * totalScale;

        float gridW = cols * cellSize + (cols - 1) * cellGap;
        float gridH = rows * cellSize + (rows - 1) * cellGap;
        float cardW = padX * 2.0F + gridW;
        float cardH = headerH + gridH + padBottom;

        float hudScale = Math.max(0.1F, io.github.sst.remake.processor.impl.HudProcessor.currentHudScale());
        float projX = projected[0] / hudScale;
        float projY = projected[1] / hudScale;
        int winW = io.github.sst.remake.processor.impl.HudProcessor.hudWidth();
        int winH = io.github.sst.remake.processor.impl.HudProcessor.hudHeight();
        float cardX = MathHelper.clamp(projX - cardW * 0.5F, 12.0F, Math.max(12.0F, winW - cardW - 12.0F));
        float cardY = MathHelper.clamp(projY - cardH - 8.0F * totalScale + riseOffsetPx,
                12.0F, Math.max(12.0F, winH - cardH - 12.0F));

        int totalSlots = rows * cols;
        int itemStacksRemaining = 0;
        for (int i = 0; i < totalSlots; i++) {
            ItemStack st = silentDisplayStacks[i];
            if (st != null && !st.isEmpty()) {
                itemStacksRemaining++;
            }
        }

        // 1) Soft ambient Jello shadow behind the floating frosted card
        RenderUtils.drawSmoothRoundedRect(
                cardX - 3.0F, cardY - 2.0F, cardW + 6.0F, cardH + 7.0F,
                radius + 3.0F,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.24F * alpha)
        );

        // 2) Sigma Jello Gaussian-blur frosted glass body + subtle white header sheen
        RenderUtils.beginRoundedStencil(cardX, cardY, cardW, cardH, radius);
        StateManager.drawBlur();
        // Cool Jello translucent dark-gray frost
        RenderUtils.drawRoundedRect(cardX, cardY, cardX + cardW, cardY + cardH,
                ColorHelper.applyAlpha(new Color(22, 26, 33).getRGB(), 0.44F * alpha));
        // Subtle luminous white glass sheen across the header bar
        RenderUtils.drawRoundedRect(cardX, cardY, cardX + cardW, cardY + headerH,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.14F * alpha));
        // Hairline white divider separating header and slot grid
        RenderUtils.drawRoundedRect(cardX + padX * 0.6F, cardY + headerH - 1.0F,
                cardX + cardW - padX * 0.6F, cardY + headerH,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.22F * alpha));
        RenderUtils.endRoundedStencil();

        // 3) Header text: chest title + live remaining stack counter
        String countLabel = itemStacksRemaining == 0 ? "Empty"
                : (itemStacksRemaining == 1 ? "1 item" : itemStacksRemaining + " items");
        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_14,
                cardX + padX,
                cardY + headerH * 0.5F,
                silentChestTitle,
                ColorHelper.applyAlpha(new Color(248, 250, 255).getRGB(), 0.94F * alpha),
                FontAlignment.LEFT,
                FontAlignment.CENTER
        );
        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_12,
                cardX + cardW - padX,
                cardY + headerH * 0.5F,
                countLabel,
                ColorHelper.applyAlpha(new Color(216, 222, 232).getRGB(), 0.80F * alpha),
                FontAlignment.RIGHT,
                FontAlignment.CENTER
        );

        // 4) Frosted slot grid (Jello gray/white/blur contrast) + large clean item icons (no stack count numbers)
        float startX = cardX + padX;
        float startY = cardY + headerH + 4.0F * totalScale;
        float slotRadius = 4.0F * totalScale;
        int itemDrawSize = Math.max(16, Math.round(cellSize * 0.88F));
        float itemInset = (cellSize - itemDrawSize) * 0.5F;

        for (int i = 0; i < totalSlots; i++) {
            int col = i % cols;
            int row = i / cols;
            float sx = startX + col * (cellSize + cellGap);
            float sy = startY + row * (cellSize + cellGap);

            ItemStack stack = silentDisplayStacks[i];
            boolean hasItem = stack != null && !stack.isEmpty();

            // Distinct Jello gray/white contrast: occupied slots glow crisp frosted white; empty slots recede into dark frosted gray
            int cellFill = hasItem
                    ? ColorHelper.applyAlpha(new Color(244, 247, 252).getRGB(), 0.28F * alpha)
                    : ColorHelper.applyAlpha(new Color(14, 17, 22).getRGB(), 0.36F * alpha);

            RenderUtils.drawSmoothRoundedRect(sx, sy, cellSize, cellSize, slotRadius, cellFill);

            long flashAge = nowNs - silentSlotFlashNs[i];
            if (silentSlotFlashNs[i] > 0L && flashAge >= 0L && flashAge < SILENT_SLOT_FLASH_NS) {
                float flash = 1.0F - (float) flashAge / (float) SILENT_SLOT_FLASH_NS;
                RenderUtils.drawSmoothRoundedRect(sx, sy, cellSize, cellSize, slotRadius,
                        ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.48F * flash * flash * alpha));
            }

            if (hasItem && alpha > 0.25F) {
                int ix = Math.round(sx + itemInset);
                int iy = Math.round(sy + itemInset);
                CoreRenderer.drawItem(stack, ix, iy, itemDrawSize, itemDrawSize);
            }
        }
    }

    private void handleNormalTick() {
        if (!(client.currentScreen instanceof GenericContainerScreen chestScreen)) {
            stealingInProgress = false;
            activeSyncId = -1;
            activeChestVerified = false;
            chestOpenedAtMs = 0L;
            legacyCloseWaitTicks = 0;
            resetHumanState();
            if (client.currentScreen == null && InventoryUtils.hasAllSlotsFilled()) {
                auraTimer.reset();
            }
            return;
        }

        GenericContainerScreenHandler handler = chestScreen.getScreenHandler();
        long now = System.currentTimeMillis();
        if (handler.syncId != activeSyncId) {
            activeSyncId = handler.syncId;
            activeChestVerified = shouldSteal(chestScreen);
            chestOpenedAtMs = now;
            lastClickAtMs = now;
            stealingInProgress = false;
            legacyCloseWaitTicks = 0;
            resetHumanState();
        }

        if (!activeChestVerified) {
            if (targetChestPos != null) {
                chests.put(targetChestPos, true);
            }
            return;
        }

        boolean legacySafe = ViaFixModule.isChestFixActive() || ViaUtils.isLegacy18();
        if (!handler.getCursorStack().isEmpty()) {
            return;
        }

        int chestSlotCount = handler.getRows() * 9;
        boolean foundStealable = false;

        for (int i = 0; i < chestSlotCount && i < handler.slots.size(); i++) {
            Slot slot = handler.getSlot(i);
            if (!slot.hasStack()) continue;
            ItemStack stack = slot.getStack();
            if (InventoryUtils.isJunkItem(stack, ignoreJunk.value)) continue;
            if (!InventoryUtils.canAcceptItem(stack)) continue;

            foundStealable = true;

            if (mode.value.equals("Smart")) {
                HandledScreen<?> containerScreen = chestScreen;
                double targetX = containerScreen.x + slot.x + 8;
                double targetY = containerScreen.y + slot.y + 8;

                if (lastClickX == -1) {
                    lastClickX = client.mouse.getX()
                            * (double) client.getWindow().getScaledWidth()
                            / (double) client.getWindow().getWidth();
                    lastClickY = client.mouse.getY()
                            * (double) client.getWindow().getScaledHeight()
                            / (double) client.getWindow().getHeight();
                }

                double dist = Math.hypot(targetX - lastClickX, targetY - lastClickY);
                double smartDelayMs = computeSmartDelay(dist) * 1000.0;
                if ((now - lastClickAtMs) < smartDelayMs) {
                    return;
                }

                lastClickX = targetX;
                lastClickY = targetY;
            } else {
                if (!stealingInProgress) {
                    if ((now - chestOpenedAtMs) < (long) (firstItem.value * 1000.0f)) {
                        return;
                    }
                    stealingInProgress = true;
                } else if (delay.value > 0.0f && (now - lastClickAtMs) < (long) (delay.value * 1000.0f)) {
                    return;
                }
            }

            client.interactionManager.clickSlot(
                    handler.syncId,
                    slot.id,
                    0,
                    SlotActionType.QUICK_MOVE,
                    client.player
            );

            lastClickAtMs = now;
            clickCount++;

            if (legacySafe) {
                legacyCloseWaitTicks = 1;
                return;
            }
            if (mode.value.equals("Smart") || delay.value > 0.0f) {
                return;
            }
        }

        if (!foundStealable) {
            if (legacySafe && legacyCloseWaitTicks > 0) {
                legacyCloseWaitTicks--;
                return;
            }
            stealingInProgress = false;
            if (close.value) {
                client.player.closeHandledScreen();
            }
            if (targetChestPos != null) {
                chests.put(targetChestPos, true);
                targetChestPos = null;
            }
        }
    }

    private void resetHumanState() {
        clickCount = 0;
        lastDelay = 0;
        lastClickX = -1;
        lastClickY = -1;
    }

    private double computeSmartDelay(double dist) {
        double indexOfDifficulty = Math.log(1.0 + (2.0 * dist / FITTS_W)) / Math.log(2);
        double fitts = FITTS_A + FITTS_B * indexOfDifficulty;

        double noise = random.nextGaussian() * 0.025;
        double hesitation = random.nextDouble() < 0.08 ? random.nextDouble() * 0.12 : 0.0;
        double fatigue = Math.min(clickCount * 0.003, 0.06);

        double raw = Math.max(0.08, fitts + noise + hesitation + fatigue);
        double smoothed = lastDelay == 0.0 ? raw : lastDelay * 0.35 + raw * 0.65;
        lastDelay = smoothed;

        return smoothed;
    }

    public boolean shouldSteal(GenericContainerScreen chestScreen) {
        if (!onlyChest.value) return true;
        if (client.player == null || client.world == null || chestScreen == null) return false;

        // 1. Direct confirmation: player interacted with a chest/barrel block right before the screen opened.
        if (System.currentTimeMillis() - lastInteractedChestMs <= 3500L) {
            return true;
        }

        // 2. Title check: standard vanilla / translated / Chinese chest titles.
        if (isChestTitle(chestScreen.getTitle())) {
            return true;
        }

        // 3. Fallback: scan loaded chunk BlockEntities (WorldChunk#getBlockEntities holds actual chests in 1.21.11).
        return hasNearbyChunkChest(6.5);
    }

    private static boolean isChestTitle(Text title) {
        if (title == null) return false;
        if (title.getContent() instanceof TranslatableTextContent tr) {
            String key = tr.getKey();
            if (key.equals("container.chest") || key.equals("container.chestDouble")
                    || key.equals("container.enderchest") || key.equals("container.barrel")) {
                return true;
            }
        }
        String plain = title.getString().trim().toLowerCase(Locale.ROOT);
        return plain.equals("chest") || plain.equals("large chest")
                || plain.equals("ender chest") || plain.equals("trapped chest")
                || plain.equals("barrel")
                || plain.equals("箱子") || plain.equals("大型箱子")
                || plain.equals("陷阱箱") || plain.equals("末影箱") || plain.equals("木桶");
    }

    private static boolean isContainerBlock(Block block) {
        return block instanceof ChestBlock || block instanceof EnderChestBlock || block instanceof BarrelBlock;
    }

    private boolean hasNearbyChunkChest(double radius) {
        double maxDistSq = radius * radius;
        for (BlockPos pos : collectNearbyChestPositions(1)) {
            if (client.player.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= maxDistSq) {
                return true;
            }
        }
        return false;
    }

    private List<BlockPos> collectNearbyChestPositions(int chunkRadius) {
        List<BlockPos> found = new ArrayList<>();
        if (client.world == null || client.player == null) return found;
        ChunkPos center = client.player.getChunkPos();
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                WorldChunk chunk = client.world.getChunkManager().getWorldChunk(center.x + dx, center.z + dz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof ChestBlockEntity || be instanceof EnderChestBlockEntity) {
                        found.add(be.getPos().toImmutable());
                    }
                }
            }
        }
        return found;
    }

    private void scanForChests() {
        List<BlockPos> nearby = collectNearbyChestPositions(1);
        for (BlockPos pos : nearby) {
            chests.putIfAbsent(pos, false);
        }
        chests.keySet().removeIf(pos -> !nearby.contains(pos));
    }
}
