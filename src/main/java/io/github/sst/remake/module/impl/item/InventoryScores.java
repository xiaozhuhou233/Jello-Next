package io.github.sst.remake.module.impl.item;

// Combat gear and item valuation helpers for inventory management.
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.*;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.entity.EquipmentSlot;

final class InventoryScores {
    static float getArmorScore(ItemStack stack) {
        if (!isArmor(stack)) return -1.0F;

        float score = 0.0F;
        AttributeModifiersComponent modifiers = stack.getOrDefault(DataComponentTypes.ATTRIBUTE_MODIFIERS, AttributeModifiersComponent.DEFAULT);

        if (modifiers != null) {
            for (AttributeModifiersComponent.Entry entry : modifiers.modifiers()) {
                if (entry.attribute().equals(EntityAttributes.ARMOR)) {
                    score += (float) (entry.modifier().value() * 5);
                } else if (entry.attribute().equals(EntityAttributes.ARMOR_TOUGHNESS)) {
                    score += (float) (entry.modifier().value() * 3);
                }
            }
        }

        ItemEnchantmentsComponent enchantments = stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        if (enchantments != null && !enchantments.isEmpty()) {
            for (RegistryEntry<Enchantment> entry : enchantments.getEnchantments()) {
                int level = enchantments.getLevel(entry);
                if (entry.matchesKey(Enchantments.PROTECTION)) {
                    score += level * 3.0F;
                } else if (entry.matchesKey(Enchantments.FIRE_PROTECTION) || entry.matchesKey(Enchantments.BLAST_PROTECTION) || entry.matchesKey(Enchantments.PROJECTILE_PROTECTION)) {
                    score += level * 1.5F;
                } else if (entry.matchesKey(Enchantments.UNBREAKING)) {
                    score += level * 1.0F;
                } else if (entry.matchesKey(Enchantments.THORNS)) {
                    score += level * 1.0F;
                }
            }
        }

        float maxDamage = stack.getMaxDamage();
        if (maxDamage > 0) {
            score += (maxDamage - stack.getDamage()) / maxDamage * 0.1F;
        }

        return score;
    }

    static float getWeaponScore(ItemStack stack) {
        if (!isSword(stack)) return -1.0F;

        float score = 0.0F;
        AttributeModifiersComponent modifiers = stack.getOrDefault(DataComponentTypes.ATTRIBUTE_MODIFIERS, AttributeModifiersComponent.DEFAULT);

        if (modifiers != null) {
            for (AttributeModifiersComponent.Entry entry : modifiers.modifiers()) {
                if (entry.attribute().equals(EntityAttributes.ATTACK_DAMAGE)) {
                    score += (float) entry.modifier().value();
                } else if (entry.attribute().equals(EntityAttributes.ATTACK_SPEED)) {
                    score += (float) (entry.modifier().value() * 0.5F);
                }
            }
        }

        ItemEnchantmentsComponent enchantments = stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        if (enchantments != null && !enchantments.isEmpty()) {
            for (RegistryEntry<Enchantment> entry : enchantments.getEnchantments()) {
                int level = enchantments.getLevel(entry);
                if (entry.matchesKey(Enchantments.SHARPNESS)) {
                    score += level * 1.25F;
                } else if (entry.matchesKey(Enchantments.FIRE_ASPECT)) {
                    score += level * 1.0F;
                } else if (entry.matchesKey(Enchantments.KNOCKBACK)) {
                    score += level * 0.5F;
                } else if (entry.matchesKey(Enchantments.UNBREAKING)) {
                    score += level * 0.1F;
                }
            }
        }

        float maxDamage = stack.getMaxDamage();
        if (maxDamage > 0) {
            score += (maxDamage - stack.getDamage()) / maxDamage * 0.1F;
        }

        return score;
    }

    static float getToolScore(ItemStack stack) {
        if (!isTool(stack)) return -1.0F;

        float score = 0.0F;
        AttributeModifiersComponent modifiers = stack.getOrDefault(DataComponentTypes.ATTRIBUTE_MODIFIERS, AttributeModifiersComponent.DEFAULT);
        if (modifiers != null) {
            for (AttributeModifiersComponent.Entry entry : modifiers.modifiers()) {
                if (entry.attribute().equals(EntityAttributes.ATTACK_DAMAGE)) {
                    score += (float) entry.modifier().value();
                } else if (entry.attribute().equals(EntityAttributes.ATTACK_SPEED)) {
                    score += (float) (entry.modifier().value() * 0.5F);
                }
            }
        }

        ItemEnchantmentsComponent enchantments = stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        if (enchantments != null && !enchantments.isEmpty()) {
            for (RegistryEntry<Enchantment> entry : enchantments.getEnchantments()) {
                int level = enchantments.getLevel(entry);
                if (entry.matchesKey(Enchantments.EFFICIENCY)) {
                    score += level * 4.0F;
                } else if (entry.matchesKey(Enchantments.FORTUNE) || entry.matchesKey(Enchantments.SILK_TOUCH)) {
                    score += level * 3.0F;
                } else if (entry.matchesKey(Enchantments.UNBREAKING)) {
                    score += level * 1.0F;
                } else if (entry.matchesKey(Enchantments.SHARPNESS)) {
                    score += level * 1.25F;
                }
            }
        }

        float maxDamage = stack.getMaxDamage();
        if (maxDamage > 0) {
            score += (maxDamage - stack.getDamage()) / maxDamage * 0.1F;
        }

        return score;
    }

    static float getFoodScore(ItemStack stack) {
        if (stack.getItem() == Items.ENCHANTED_GOLDEN_APPLE) {
            return 1000.0F + stack.getCount();
        } else if (stack.getItem() == Items.GOLDEN_APPLE) {
            return 500.0F + stack.getCount();
        } else {
            return (float) stack.getCount();
        }
    }

    static boolean isArmor(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        EquippableComponent equippable = stack.get(DataComponentTypes.EQUIPPABLE);
        return equippable != null && isArmorSlot(equippable.slot());
    }

    private static boolean isArmorSlot(EquipmentSlot slot) {
        return slot == EquipmentSlot.HEAD || slot == EquipmentSlot.CHEST || slot == EquipmentSlot.LEGS || slot == EquipmentSlot.FEET;
    }

    static boolean isSword(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.isIn(ItemTags.SWORDS);
    }

    static boolean isTool(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return stack.isIn(ItemTags.PICKAXES) || stack.isIn(ItemTags.AXES) || stack.isIn(ItemTags.SHOVELS);
    }

}
