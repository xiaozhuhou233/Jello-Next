package io.github.sst.remake.util.game.player;

import io.github.sst.remake.module.impl.item.InvManagerModule;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.game.world.BlockUtils;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.*;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class InventoryUtils implements IMinecraft {

    public static final List<Item> JUNK_ITEMS = new ArrayList<>();

    static {
        JUNK_ITEMS.add(Items.COMPASS);
        JUNK_ITEMS.add(Items.FEATHER);
        JUNK_ITEMS.add(Items.FLINT);
        JUNK_ITEMS.add(Items.STRING);
        JUNK_ITEMS.add(Items.STICK);
        JUNK_ITEMS.add(Items.BUCKET);
        JUNK_ITEMS.add(Items.SNOW);
        JUNK_ITEMS.add(Items.ENCHANTED_BOOK);
        JUNK_ITEMS.add(Items.EXPERIENCE_BOTTLE);
        JUNK_ITEMS.add(Items.ANVIL);
        JUNK_ITEMS.add(Items.TORCH);
        JUNK_ITEMS.add(Items.BEETROOT_SEEDS);
        JUNK_ITEMS.add(Items.MELON_SEEDS);
        JUNK_ITEMS.add(Items.PUMPKIN_SEEDS);
        JUNK_ITEMS.add(Items.WHEAT_SEEDS);
        JUNK_ITEMS.add(Items.LEATHER);
        JUNK_ITEMS.add(Items.GLASS_BOTTLE);
        JUNK_ITEMS.add(Items.PISTON);
        JUNK_ITEMS.add(Items.FISHING_ROD);
    }

    public static String resolveSelectionId(Item item, Identifier itemId) {
        if (item instanceof BlockItem && "air".equals(itemId.getPath())) {
            return net.minecraft.registry.Registries.BLOCK.getId(((BlockItem) item).getBlock()).toString();
        }
        return itemId.toString();
    }

    public static List<Item> sortItemsBySearchPriority(List<Item> items, String searchTerm) {
        String normalizedSearch = searchTerm.toLowerCase();

        if (normalizedSearch.isEmpty()) {
            return items;
        }

        List<Item> prioritizedItems = new ArrayList<>();

        Iterator<Item> iterator = items.iterator();
        while (iterator.hasNext()) {
            Item item = iterator.next();
            String itemName = item.getName().getString().toLowerCase();

            if (itemName.startsWith(normalizedSearch)) {
                prioritizedItems.add(item);
                iterator.remove();
            }
        }

        iterator = items.iterator();
        while (iterator.hasNext()) {
            Item item = iterator.next();
            String itemName = item.getName().getString().toLowerCase();

            if (itemName.contains(normalizedSearch)) {
                prioritizedItems.add(item);
                iterator.remove();
            }
        }

        prioritizedItems.addAll(items);

        return prioritizedItems;
    }

    public static boolean isJunkItem(ItemStack itemStack, boolean ignoreJunk) {
        Item item = itemStack.getItem();

        if (!ignoreJunk || itemStack == null || itemStack.isEmpty()) {
            return false;
        }

        if (item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE
                || item == Items.ENDER_PEARL
                || item == Items.TNT || item == Items.SNOWBALL || item == Items.EGG
                || item == Items.FLINT_AND_STEEL || item == Items.SHIELD
                || item == Items.TOTEM_OF_UNDYING || item == Items.WIND_CHARGE
                || item == Items.FIRE_CHARGE || item instanceof BowItem || item instanceof ArrowItem) {
            return false;
        }
        if (item == Items.WATER_BUCKET) {
            return client.player != null && client.player.getInventory().count(Items.WATER_BUCKET) >= 1;
        }

        if (itemStack.isIn(net.minecraft.registry.tag.ItemTags.SWORDS)) {
            return !isBestSword(itemStack);
        } else if (itemStack.isIn(net.minecraft.registry.tag.ItemTags.PICKAXES)) {
            return !isBestPickaxe(itemStack);
        } else if (item instanceof AxeItem) {
            return !isBestAxe(itemStack);
        } else if (item instanceof HoeItem) {
            return true;
        } else if (item instanceof PotionItem) {
            return hasNegativePotionEffects(itemStack);
        } else if (InvManagerModule.isCombatTrash(itemStack)) {
            return true;
        } else if (item instanceof BlockItem) {
            return !BlockUtils.isPlacableBlockItem(item);
        } else {
            return JUNK_ITEMS.contains(item) || item.getName().getString().toLowerCase().contains("seed");
        }
    }

    public static boolean isBestSword(ItemStack stack) {
        float stackDamage = calculateItemDamage(stack);

        for (int i = 9; i < 45; i++) {
            Slot slot = client.player.playerScreenHandler.getSlot(i);
            if (!slot.hasStack()) continue;
            ItemStack other = slot.getStack();
            if (other.isIn(net.minecraft.registry.tag.ItemTags.SWORDS)) {
                if (calculateItemDamage(other) > stackDamage) {
                    return false;
                }
            }
        }

        return true;
    }

    public static boolean isBestPickaxe(ItemStack stack) {
        float stackEfficiency = getToolEfficiency(stack);

        for (int i = 9; i < 45; i++) {
            Slot slot = client.player.playerScreenHandler.getSlot(i);
            if (!slot.hasStack()) continue;
            ItemStack other = slot.getStack();
            if (other.isIn(net.minecraft.registry.tag.ItemTags.PICKAXES)) {
                if (getToolEfficiency(other) > stackEfficiency) {
                    return false;
                }
            }
        }

        return true;
    }

    public static boolean isBestAxe(ItemStack stack) {
        float stackEfficiency = getToolEfficiency(stack);

        for (int i = 9; i < 45; i++) {
            Slot slot = client.player.playerScreenHandler.getSlot(i);
            if (!slot.hasStack()) continue;
            ItemStack other = slot.getStack();
            if (other.getItem() instanceof AxeItem) {
                if (getToolEfficiency(other) > stackEfficiency) {
                    return false;
                }
            }
        }

        return true;
    }

    public static boolean isBestHoe(ItemStack stack) {
        float stackEfficiency = getToolEfficiency(stack);

        for (int i = 9; i < 45; i++) {
            Slot slot = client.player.playerScreenHandler.getSlot(i);
            if (!slot.hasStack()) continue;
            ItemStack other = slot.getStack();
            if (other.getItem() instanceof HoeItem) {
                if (getToolEfficiency(other) > stackEfficiency) {
                    return false;
                }
            }
        }

        return true;
    }

    public static float calculateItemDamage(ItemStack stack) {
        float[] damage = {1f};
        stack.applyAttributeModifiers(net.minecraft.entity.EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(net.minecraft.entity.attribute.EntityAttributes.ATTACK_DAMAGE)) damage[0] += (float) modifier.value();
        });
        return damage[0];
    }

    public static float getToolEfficiency(ItemStack stack) {
        var tool = stack.get(net.minecraft.component.DataComponentTypes.TOOL);
        if (tool == null) return 0;
        return tool.rules().stream().map(rule -> rule.speed().orElse(0f)).max(Float::compare).orElse(0f);
    }

    public static boolean hasNegativePotionEffects(ItemStack stack) {
        if (stack.getItem() instanceof PotionItem) {
            return InvManagerModule.isHarmfulOrUselessPotion(stack);
        }
        return false;
    }

    public static boolean canAcceptItem(ItemStack stack) {
        if (client.player == null || stack == null || stack.isEmpty()) return false;
        var inv = client.player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack existing = inv.getStack(i);
            if (existing.isEmpty()) return true;
            if (existing.getCount() < existing.getMaxCount()
                    && ItemStack.areItemsAndComponentsEqual(existing, stack)) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasAllSlotsFilled() {
        for (Slot slot : client.player.playerScreenHandler.slots) {
            if (!slot.hasStack() && slot.id > 8 && slot.id < 45) {
                return false;
            }
        }
        return true;
    }
}