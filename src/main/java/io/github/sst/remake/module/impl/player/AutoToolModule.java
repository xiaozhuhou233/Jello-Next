package io.github.sst.remake.module.impl.player;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.net.SendPacketEvent;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import net.minecraft.block.BlockState;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

/**
 * Automatically selects the fastest effective hotbar tool when mining blocks,
 * with optional slot restoration and best-sword swap on attack.
 */
public final class AutoToolModule extends Module {
    public final BooleanSetting bestSword = new BooleanSetting("Best Sword", "Switch to the strongest sword in hotbar when attacking", false);
    public final BooleanSetting restoreSlot = new BooleanSetting("Restore Slot", "Restore the previous hotbar slot after finishing mining", true);
    public final BooleanSetting checkMouse = new BooleanSetting("Check Mouse", "Only switch tools while holding left click on a block", true);

    private int savedSlot = -1;
    private boolean swappedForMining;

    public AutoToolModule() {
        super("AutoTool", "Automatically selects the fastest tool when mining blocks.", Category.PLAYER);
    }

    @Override
    public void onDisable() {
        restorePreviousSlot();
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        savedSlot = -1;
        swappedForMining = false;
    }

    @Subscribe
    public void onSendPacket(SendPacketEvent event) {
        if (!enabled || client.player == null || client.world == null) return;

        if (event.packet instanceof PlayerActionC2SPacket actionPacket
                && actionPacket.getAction() == PlayerActionC2SPacket.Action.START_DESTROY_BLOCK) {
            if (client.player.isCreative()) return;
            BlockPos pos = actionPacket.getPos();
            if (checkMouse.value && (client.crosshairTarget == null || client.crosshairTarget.getType() != HitResult.Type.BLOCK)) {
                return;
            }
            if (checkMouse.value && client.crosshairTarget instanceof BlockHitResult bhr) {
                pos = bhr.getBlockPos();
            }
            if (pos != null) {
                selectBestToolFor(pos);
            }
        } else if (bestSword.value && event.packet instanceof PlayerInteractEntityC2SPacket interact) {
            if (client.player.isUsingItem()) return;
            if (isAttackInteractPacket(interact)) {
                selectBestSword();
            }
        }
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        if (!enabled || event.isPost() || client.player == null || client.world == null || client.interactionManager == null) {
            return;
        }
        if (client.player.isCreative() || client.currentScreen != null) {
            if (swappedForMining) restorePreviousSlot();
            return;
        }

        boolean mining = client.interactionManager.isBreakingBlock()
                || (client.options.attackKey.isPressed()
                && client.crosshairTarget instanceof BlockHitResult bhr
                && !client.world.getBlockState(bhr.getBlockPos()).isAir());

        if (mining && client.crosshairTarget instanceof BlockHitResult bhr) {
            selectBestToolFor(bhr.getBlockPos());
        } else if (swappedForMining && restoreSlot.value && !client.options.attackKey.isPressed()) {
            restorePreviousSlot();
        }
    }

    public int findBestToolSlot(BlockPos pos) {
        if (client.player == null || client.world == null || pos == null) return -1;
        BlockState state = client.world.getBlockState(pos);
        if (state.isAir()) return -1;

        int currentSlot = client.player.getInventory().getSelectedSlot();
        float bestScore = scoreToolForBlock(client.player.getInventory().getStack(currentSlot), state);
        int bestSlot = currentSlot;

        for (int i = 0; i < 9; i++) {
            ItemStack stack = client.player.getInventory().getStack(i);
            float score = scoreToolForBlock(stack, state);
            if (score > bestScore + 0.001f) {
                bestScore = score;
                bestSlot = i;
            }
        }
        return bestScore > 1.0f ? bestSlot : currentSlot;
    }

    public int findBestSwordSlot() {
        if (client.player == null) return -1;
        int bestSlot = -1;
        float bestDamage = -1.0f;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = client.player.getInventory().getStack(i);
            if (stack.isEmpty() || !stack.isIn(ItemTags.SWORDS)) continue;
            float dmg = scoreSword(stack);
            if (dmg > bestDamage) {
                bestDamage = dmg;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private void selectBestToolFor(BlockPos pos) {
        int bestSlot = findBestToolSlot(pos);
        if (bestSlot < 0 || client.player == null) return;
        int current = client.player.getInventory().getSelectedSlot();
        if (bestSlot == current) return;

        if (!swappedForMining) {
            savedSlot = current;
            swappedForMining = true;
        }
        switchHotbarSlot(bestSlot);
    }

    private void selectBestSword() {
        int bestSlot = findBestSwordSlot();
        if (bestSlot < 0 || client.player == null) return;
        if (bestSlot == client.player.getInventory().getSelectedSlot()) return;
        switchHotbarSlot(bestSlot);
    }

    private void restorePreviousSlot() {
        if (!swappedForMining) {
            savedSlot = -1;
            return;
        }
        int target = savedSlot;
        savedSlot = -1;
        swappedForMining = false;
        if (target >= 0 && target < 9 && client.player != null
                && client.player.getInventory().getSelectedSlot() != target) {
            switchHotbarSlot(target);
        }
    }

    private void switchHotbarSlot(int slot) {
        client.player.getInventory().setSelectedSlot(slot);
        if (client.getNetworkHandler() != null) {
            client.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
        }
    }

    private static float scoreToolForBlock(ItemStack stack, BlockState state) {
        if (stack == null || stack.isEmpty()) return 1.0f;
        float speed = stack.getMiningSpeedMultiplier(state);
        if (speed > 1.0f) {
            int eff = getEnchantmentLevel(stack, Enchantments.EFFICIENCY);
            if (eff > 0) {
                speed += eff * eff + 1.0f;
            }
        }
        if (stack.isSuitableFor(state)) {
            speed += 0.5f;
        }
        return speed;
    }

    private static float scoreSword(ItemStack stack) {
        float score = 1.0f;
        AttributeModifiersComponent modifiers = stack.getOrDefault(
                DataComponentTypes.ATTRIBUTE_MODIFIERS, AttributeModifiersComponent.DEFAULT);
        for (AttributeModifiersComponent.Entry entry : modifiers.modifiers()) {
            if (entry.attribute().equals(EntityAttributes.ATTACK_DAMAGE)) {
                score += (float) entry.modifier().value();
            }
        }
        score += getEnchantmentLevel(stack, Enchantments.SHARPNESS) * 1.25f;
        score += getEnchantmentLevel(stack, Enchantments.FIRE_ASPECT) * 1.0f;
        return score;
    }

    private static int getEnchantmentLevel(ItemStack stack, net.minecraft.registry.RegistryKey<Enchantment> key) {
        ItemEnchantmentsComponent enchants = stack.getOrDefault(
                DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        if (enchants.isEmpty()) return 0;
        for (RegistryEntry<Enchantment> entry : enchants.getEnchantments()) {
            if (entry.matchesKey(key)) {
                return enchants.getLevel(entry);
            }
        }
        return 0;
    }

    private static boolean isAttackInteractPacket(PlayerInteractEntityC2SPacket packet) {
        final boolean[] attack = {false};
        packet.handle(new PlayerInteractEntityC2SPacket.Handler() {
            @Override
            public void interact(net.minecraft.util.Hand hand) {
            }

            @Override
            public void interactAt(net.minecraft.util.Hand hand, net.minecraft.util.math.Vec3d pos) {
            }

            @Override
            public void attack() {
                attack[0] = true;
            }
        });
        return attack[0];
    }
}
