package io.github.sst.remake.module.impl.world;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.OpenScreenEvent;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.net.SendPacketEvent;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.util.game.net.ViaUtils;
import net.minecraft.block.*;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.InventoryS2CPacket;
import net.minecraft.network.packet.s2c.play.OpenScreenS2CPacket;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.math.BlockPos;

/**
 * 1.21.11 -> 1.8.9 cross-version compatibility fixes via ViaFabricPlus:
 * - Chest Click Fix: stops residual sprinting/item-use when a container opens, waits for initial
 *   window item sync, deduplicates rapid same-slot clicks that trigger 1.8.9 ConfirmTransaction(false)
 *   rollbacks, and prevents invalid 1.8.9 container click actions without breaking drag-end state.
 * - Partial Block Fix: enables ViaFabricPlus 1.12.2-and-below block connection emulation and
 *   refreshes neighbor connections on live server block updates.
 * - Soft Block Push Fix: restores 1.8.9 full-cube semantics for pushOutOfBlocks so grazing
 *   partial blocks never applies client-only push impulses.
 */
public final class ViaFixModule extends Module {
    public final BooleanSetting chestClickFix = new BooleanSetting(
            "Chest Click Fix", "Prevent 1.8.9 chest click desyncs and item rollbacks", true);
    public final BooleanSetting partialBlockFix = new BooleanSetting(
            "Partial Block Fix", "Enable ViaFabricPlus 1.8.9 block connections and partial-block sync", true);
    public final BooleanSetting softBlockPushFix = new BooleanSetting(
            "Soft Block Push Fix", "Match 1.8.9 full-cube pushOutOfBlocks to stop snagging on partial blocks", true);

    private boolean settingsSynced;

    private static volatile int pendingOpenSyncId = -1;
    private static volatile long pendingOpenAtMs = 0L;
    private static volatile int syncedContainerId = -1;
    private static volatile int lastClickSyncId = -1;
    private static volatile int lastClickSlot = -999;
    private static volatile SlotActionType lastClickAction;
    private static volatile long lastClickMs = 0L;

    public ViaFixModule() {
        super("ViaFix", "1.21.11 -> 1.8.9 fixes for smooth chest looting and partial-block movement.", Category.WORLD);
    }

    public static ViaFixModule active() {
        if (!Client.INSTANCE.started || Client.INSTANCE.moduleManager == null) return null;
        return Client.INSTANCE.moduleManager.getModule(ViaFixModule.class);
    }

    public static boolean isChestFixActive() {
        ViaFixModule mod = active();
        return mod != null && mod.enabled && mod.chestClickFix.value && ViaUtils.isLegacy18();
    }

    @Override
    public void onInit() {
        applyCompatSettings();
    }

    @Override
    public void onEnable() {
        settingsSynced = false;
        resetContainerTracking();
        applyCompatSettings();
    }

    @Override
    public void onDisable() {
        settingsSynced = false;
        resetContainerTracking();
    }

    @Subscribe
    public void onWorld(LoadWorldEvent event) {
        settingsSynced = false;
        resetContainerTracking();
        applyCompatSettings();
    }

    private static void resetContainerTracking() {
        pendingOpenSyncId = -1;
        pendingOpenAtMs = 0L;
        syncedContainerId = -1;
        lastClickSyncId = -1;
        lastClickSlot = -999;
        lastClickAction = null;
        lastClickMs = 0L;
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        if (event.isPost() || !enabled) return;
        if (!settingsSynced) {
            applyCompatSettings();
        }
    }

    @Subscribe
    public void onOpenScreen(OpenScreenEvent event) {
        if (!enabled || !chestClickFix.value || !ViaUtils.isLegacy18()) return;
        if (client.player != null && client.currentScreen instanceof HandledScreen<?>) {
            releaseLegacyCombatStates(client.player);
        }
    }

    @Subscribe
    public void onSendPacket(SendPacketEvent event) {
        if (!enabled || !chestClickFix.value || !ViaUtils.isLegacy18()) return;
        if (client.player == null || client.world == null) return;
        if (event.packet instanceof PlayerInteractBlockC2SPacket interact) {
            BlockPos pos = interact.getBlockHitResult().getBlockPos();
            if (pos != null) {
                Block block = client.world.getBlockState(pos).getBlock();
                if (block instanceof ChestBlock || block instanceof EnderChestBlock || block instanceof BarrelBlock) {
                    releaseLegacyCombatStates(client.player);
                }
            }
        }
    }

    @Subscribe
    public void onPacket(ReceivePacketEvent event) {
        if (!enabled || client.world == null || !ViaUtils.isLegacy18()) return;

        if (chestClickFix.value) {
            if (event.packet instanceof OpenScreenS2CPacket open) {
                pendingOpenSyncId = open.getSyncId();
                pendingOpenAtMs = System.currentTimeMillis();
                lastClickSyncId = -1;
                lastClickSlot = -999;
                lastClickAction = null;
                lastClickMs = 0L;
            } else if (event.packet instanceof InventoryS2CPacket invPacket) {
                syncedContainerId = invPacket.syncId();
                if (invPacket.syncId() == pendingOpenSyncId) {
                    pendingOpenSyncId = -1;
                }
            }
        }

        if (partialBlockFix.value && event.packet instanceof BlockUpdateS2CPacket update) {
            BlockPos pos = update.getPos();
            Block block = update.getState() != null ? update.getState().getBlock() : null;
            if (pos != null && isConnectableBlock(block)) {
                client.execute(() -> {
                    if (client.world != null) {
                        ViaUtils.refreshLegacyBlockConnections(client.world, pos);
                    }
                });
            }
        }
    }

    private static void releaseLegacyCombatStates(ClientPlayerEntity player) {
        if (player == null) return;
        if (player.isUsingItem() && client.interactionManager != null) {
            client.interactionManager.stopUsingItem(player);
        }
        if (player.isSprinting()) {
            player.setSprinting(false);
            if (client.getNetworkHandler() != null) {
                client.getNetworkHandler().sendPacket(
                        new ClientCommandC2SPacket(player, ClientCommandC2SPacket.Mode.STOP_SPRINTING));
            }
        }
    }

    private static boolean isConnectableBlock(Block block) {
        return block == null || block instanceof ChestBlock || block instanceof StairsBlock
                || block instanceof FenceBlock || block instanceof WallBlock
                || block instanceof PaneBlock || block instanceof FenceGateBlock
                || block instanceof DoorBlock;
    }

    private void applyCompatSettings() {
        if (!ViaUtils.isLoaded()) return;
        settingsSynced = ViaUtils.applyLegacy18CompatSettings(partialBlockFix.value);
    }

    /**
     * Prevents 1.8.9 chest click bounce-back / ConfirmTransaction(false) rollbacks:
     * 1. Strips illegal 1.8.9 offhand swap (button 40).
     * 2. Stops residual sprinting/item-use right before the click so 1.8.9 anti-cheats never cancel clicks.
     * 3. Waits up to 140ms for the initial S30 WindowItems sync when a container just opened.
     * 4. Deduplicates accidental sub-65ms double-clicks on the exact same slot (stale prediction rollback).
     * 5. Guards empty-slot QUICK_MOVE / PICKUP while NEVER cancelling QUICK_CRAFT end-drag (button % 4 == 2).
     */
    public static boolean shouldCancelRedundantContainerClick(
            ScreenHandler handler, int slotIndex, int button, SlotActionType actionType, PlayerEntity player) {
        if (!isChestFixActive() || handler == null || player == null) return false;

        // 1.8.9 has no offhand slot (button 40)
        if (actionType == SlotActionType.SWAP && button == 40) {
            return true;
        }

        // Only guard container screens (chests, furnaces, dispensers, etc.)
        if (handler == player.playerScreenHandler) return false;

        if (player instanceof ClientPlayerEntity clientPlayer) {
            releaseLegacyCombatStates(clientPlayer);
        }

        long now = System.currentTimeMillis();
        int syncId = handler.syncId;

        // Wait briefly for initial S30 WindowItems packet before sending clicks to a freshly opened chest.
        if (pendingOpenSyncId == syncId && syncedContainerId != syncId && now - pendingOpenAtMs < 140L) {
            return true;
        }

        int totalSlots = handler.slots.size();
        int containerSlots = Math.max(0, totalSlots - 36);

        if (actionType == SlotActionType.QUICK_MOVE) {
            if (slotIndex < 0 || slotIndex >= totalSlots) return true;
            ItemStack clicked = handler.getSlot(slotIndex).getStack();
            if (clicked.isEmpty()) {
                return true;
            }
            if (slotIndex < containerSlots && !canPlayerInventoryAcceptAny(player.getInventory(), clicked)) {
                return true;
            }
            // Prevent same-slot rapid shift-click rollback before server processes the first click
            if (lastClickSyncId == syncId && lastClickSlot == slotIndex
                    && lastClickAction == SlotActionType.QUICK_MOVE && now - lastClickMs < 65L) {
                return true;
            }
        } else if (actionType == SlotActionType.PICKUP) {
            if (slotIndex >= 0 && slotIndex < totalSlots
                    && handler.getCursorStack().isEmpty()
                    && handler.getSlot(slotIndex).getStack().isEmpty()) {
                return true;
            }
        } else if (actionType == SlotActionType.QUICK_CRAFT) {
            // Only suppress empty-cursor drag START (0/4/8) or ADD (1/5/9); NEVER suppress END_DRAG (2/6/10)
            // so ScreenHandler.quickCraftStage always resets cleanly to 0!
            int dragStage = ScreenHandler.unpackQuickCraftStage(button);
            if (handler.getCursorStack().isEmpty() && dragStage != 2) {
                return true;
            }
        }

        lastClickSyncId = syncId;
        lastClickSlot = slotIndex;
        lastClickAction = actionType;
        lastClickMs = now;
        return false;
    }

    /**
     * In MC 1.8.9, EntityPlayerSP#pushOutOfBlocks only pushes the player out of full opaque cubes,
     * never partial blocks (chests, slabs, stairs, fences, panes, carpets, trapdoors, farmland, etc.).
     */
    public static boolean shouldPreventPartialBlockPush(ClientPlayerEntity player, BlockPos pos) {
        ViaFixModule mod = active();
        if (mod == null || !mod.enabled || !mod.softBlockPushFix.value || !ViaUtils.isLegacy18()) {
            return false;
        }
        if (player == null || player.getEntityWorld() == null || pos == null) return false;
        BlockState state = player.getEntityWorld().getBlockState(pos);
        return !state.isFullCube(player.getEntityWorld(), pos);
    }

    private static boolean canPlayerInventoryAcceptAny(PlayerInventory inv, ItemStack stack) {
        if (inv == null || stack == null || stack.isEmpty()) return false;
        for (int i = 0; i < 36; i++) {
            ItemStack slotStack = inv.getStack(i);
            if (slotStack.isEmpty()) return true;
            if (slotStack.getCount() < slotStack.getMaxCount()
                    && ItemStack.areItemsAndComponentsEqual(slotStack, stack)) {
                return true;
            }
        }
        return false;
    }
}
