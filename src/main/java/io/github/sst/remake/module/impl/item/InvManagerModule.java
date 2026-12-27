package io.github.sst.remake.module.impl.item;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.*;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.ModuleScope;
import io.github.sst.remake.setting.impl.*;
import io.github.sst.remake.util.game.world.BlockUtils;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.*;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.math.MathHelper;

import java.util.Set;

public final class InvManagerModule extends Module {
    public InvManagerModule() {
        this(ModuleScope.HVH);
    }

    public InvManagerModule(ModuleScope scope) {
        super("InvManager", "Organizes the hotbar and drops junk, duplicates and excess items.", Category.ITEM, scope);
    }

    private final BooleanSetting inventoryOnly = new BooleanSetting("Inventory Only", "Only when your inventory is open", false);
    private final SliderSetting delay = new SliderSetting("Delay", "Milliseconds between actions", 50, 0, 1000, 10);
    private long nextClick;
    private long lastActivityNs;
    private int recentActions;

    public boolean isIslandSortingActive() {
        return lastActivityNs > 0L && (System.nanoTime() - lastActivityNs) < 950_000_000L;
    }

    public float getIslandSortProgress() {
        if (!isIslandSortingActive()) return 0.0F;
        float elapsed = (System.nanoTime() - lastActivityNs) / 950_000_000.0F;
        return MathHelper.clamp(0.25F + Math.min(0.65F, recentActions * 0.12F) + elapsed * 0.10F, 0.15F, 1.0F);
    }

    private void markIslandActivity() {
        long now = System.nanoTime();
        if (now - lastActivityNs > 1_200_000_000L) recentActions = 0;
        recentActions++;
        lastActivityNs = now;
    }
    private final SliderSetting weaponSlot = new SliderSetting("Weapon Slot", "Hotbar position, zero to skip", 1, 0, 9, 1);
    private final SliderSetting pickaxeSlot = new SliderSetting("Pickaxe Slot", "Hotbar position, zero to skip", 2, 0, 9, 1);
    private final SliderSetting axeSlot = new SliderSetting("Axe Slot", "Hotbar position, zero to skip", 3, 0, 9, 1);
    private final SliderSetting shovelSlot = new SliderSetting("Shovel Slot", "Hotbar position, zero to skip", 4, 0, 9, 1);
    private final SliderSetting blockSlot = new SliderSetting("Block Slot", "Hotbar position, zero to skip", 5, 0, 9, 1);
    private final SliderSetting pearlSlot = new SliderSetting("Pearl Slot", "Hotbar position, zero to skip", 6, 0, 9, 1);
    private final SliderSetting projectileSlot = new SliderSetting("Projectile Slot", "Hotbar position, zero to skip", 7, 0, 9, 1);
    private final SliderSetting bowSlot = new SliderSetting("Bow Slot", "Hotbar position, zero to skip", 0, 0, 9, 1);
    private final SliderSetting waterBucketSlot = new SliderSetting("Water Bucket Slot", "Hotbar position, zero to skip", 0, 0, 9, 1);
    private final SliderSetting foodSlot = new SliderSetting("Food Slot", "Hotbar position, zero to skip", 8, 0, 9, 1);
    private final BooleanSetting keepFood = new BooleanSetting("Keep Food", "Sort food into the selected slot", false);
    private final BooleanSetting keepGapple = new BooleanSetting("Keep Golden Apple", "Keep and sort golden apples into the selected slot", true);
    private final SliderSetting gappleSlot = new SliderSetting("Golden Apple Slot", "Hotbar position, zero to skip", 9, 0, 9, 1);
    private final BooleanSetting cleaner = new BooleanSetting("Cleaner", "Drop junk, duplicate gear and excess blocks/arrows", true);
    private final BooleanSetting dropTrash = new BooleanSetting("Drop Trash", "Drop non-combat trash (rods, lava, cobwebs, string, harmful potions, junk)", true)
            .hide(() -> !cleaner.value);
    private final BooleanSetting extraGear = new BooleanSetting("Drop Extra Gear", "Drop non-best duplicate weapons, tools and armor", true)
            .hide(() -> !cleaner.value);
    private final SliderSetting maxBlocks = new SliderSetting("Max Blocks", "Maximum placeable blocks to keep", 384, 0, 1024, 64)
            .hide(() -> !cleaner.value);
    private final SliderSetting maxArrows = new SliderSetting("Arrows", "Maximum arrows to keep", 128, 0, 512, 64)
            .hide(() -> !cleaner.value);
    private final BooleanSetting keepProjectiles = new BooleanSetting("Keep Projectiles", "Keep snowballs and eggs", true)
            .hide(() -> !cleaner.value);

    private static final Set<Item> JUNK_ITEMS = Set.of(
            // Utility clutter explicitly excluded (rods, lava, cobwebs, string, non-water buckets)
            Items.FISHING_ROD, Items.LAVA_BUCKET, Items.COBWEB,
            Items.POWDER_SNOW_BUCKET, Items.MILK_BUCKET, Items.COD_BUCKET, Items.SALMON_BUCKET,
            Items.PUFFERFISH_BUCKET, Items.TROPICAL_FISH_BUCKET, Items.AXOLOTL_BUCKET, Items.TADPOLE_BUCKET,
            // Bad food & monster drops
            Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.FERMENTED_SPIDER_EYE, Items.PUFFERFISH,
            Items.POISONOUS_POTATO, Items.CHORUS_FRUIT, Items.POPPED_CHORUS_FRUIT,
            Items.FEATHER, Items.STRING, Items.FLINT, Items.BOWL, Items.LEATHER,
            Items.RABBIT_HIDE, Items.RABBIT_FOOT, Items.INK_SAC, Items.GLOW_INK_SAC,
            Items.BONE, Items.BONE_MEAL, Items.GUNPOWDER, Items.SLIME_BALL,
            Items.MAGMA_CREAM, Items.BLAZE_POWDER, Items.BLAZE_ROD, Items.GHAST_TEAR,
            Items.NETHER_WART, Items.GLOWSTONE_DUST, Items.PHANTOM_MEMBRANE,
            Items.PRISMARINE_SHARD, Items.PRISMARINE_CRYSTALS, Items.NAUTILUS_SHELL,
            Items.HEART_OF_THE_SEA, Items.HONEYCOMB, Items.ECHO_SHARD,
            // Non-combat bottles, XP, discs, books, maps, utility clutter
            Items.EXPERIENCE_BOTTLE, Items.GLASS_BOTTLE, Items.DISC_FRAGMENT_5,
            Items.STICK, Items.PAPER, Items.BOOK, Items.WRITABLE_BOOK, Items.WRITTEN_BOOK,
            Items.ENCHANTED_BOOK, Items.MAP, Items.FILLED_MAP, Items.COMPASS,
            Items.RECOVERY_COMPASS, Items.CLOCK, Items.SPYGLASS, Items.GOAT_HORN,
            Items.BRUSH, Items.BELL, Items.SADDLE, Items.NAME_TAG, Items.LEAD,
            Items.PAINTING, Items.ITEM_FRAME, Items.GLOW_ITEM_FRAME, Items.ARMOR_STAND,
            Items.MINECART, Items.CHEST_MINECART, Items.FURNACE_MINECART,
            Items.HOPPER_MINECART, Items.TNT_MINECART, Items.BUCKET, Items.SHEARS,
            Items.DIAMOND_HORSE_ARMOR, Items.IRON_HORSE_ARMOR,
            Items.GOLDEN_HORSE_ARMOR, Items.LEATHER_HORSE_ARMOR, Items.FIREWORK_STAR,
            // Ores / crafting mats / redstone / deco not used in PvP
            Items.REDSTONE, Items.LAPIS_LAZULI, Items.COAL, Items.CHARCOAL,
            Items.RAW_IRON, Items.RAW_GOLD, Items.RAW_COPPER, Items.IRON_NUGGET,
            Items.GOLD_NUGGET, Items.COPPER_INGOT, Items.EMERALD, Items.QUARTZ,
            Items.AMETHYST_SHARD, Items.CLAY_BALL, Items.BRICK, Items.NETHER_BRICK,
            Items.TORCH, Items.SOUL_TORCH, Items.REDSTONE_TORCH, Items.LANTERN, Items.SOUL_LANTERN,
            Items.ANVIL, Items.CHIPPED_ANVIL, Items.DAMAGED_ANVIL,
            Items.ENCHANTING_TABLE, Items.BREWING_STAND, Items.CAULDRON,
            Items.PISTON, Items.STICKY_PISTON, Items.DISPENSER, Items.DROPPER,
            Items.HOPPER, Items.OBSERVER, Items.REPEATER, Items.COMPARATOR,
            Items.LEVER, Items.TRIPWIRE_HOOK, Items.FLOWER_POT, Items.SNOW,
            Items.SUGAR, Items.COCOA_BEANS, Items.WHEAT, Items.KELP, Items.SEAGRASS,
            Items.BAMBOO, Items.CACTUS,
            // Plants & seeds
            Items.WHEAT_SEEDS, Items.PUMPKIN_SEEDS, Items.MELON_SEEDS, Items.BEETROOT_SEEDS,
            Items.TORCHFLOWER_SEEDS, Items.PITCHER_POD, Items.DEAD_BUSH,
            Items.SHORT_GRASS, Items.TALL_GRASS, Items.FERN, Items.LARGE_FERN,
            Items.VINE, Items.LILY_PAD, Items.SUGAR_CANE, Items.SHORT_DRY_GRASS, Items.TALL_DRY_GRASS
    );

    private SliderSetting[] sortOrder() {
        return new SliderSetting[]{
                weaponSlot, pickaxeSlot, axeSlot, shovelSlot, blockSlot, pearlSlot,
                projectileSlot, bowSlot, waterBucketSlot, foodSlot, gappleSlot
        };
    }

    /**
     * Returns true while InvManager is enabled, ready, and still has hotbar sorting or trash dropping to perform.
     * Used by {@link AutoArmorModule} so kept armor is equipped AFTER InvManager decides kept items and drops trash.
     */
    public boolean hasPendingSortOrClean() {
        if (!enabled || client.player == null || !InventoryActions.ready(inventoryOnly.value)) return false;
        if (!InventoryActions.isPlayerInventoryOpen() && Client.INSTANCE.moduleManager.isAutoBridgeActive()) return false;
        var handler = client.player.playerScreenHandler;
        SliderSetting[] order = sortOrder();
        if (findNextSortSwap(handler, order) != null) return true;
        if (cleaner.value) {
            int protectedHotbar = computeProtectedHotbar(handler, order);
            return findDropSlot(handler, protectedHotbar) >= 0;
        }
        return false;
    }

    @Subscribe
    public void tick(ClientPlayerTickEvent e) {
        if (e.isPost() || System.nanoTime() < nextClick || !InventoryActions.ready(inventoryOnly.value)) return;
        if (!InventoryActions.isPlayerInventoryOpen() && Client.INSTANCE.moduleManager.isAutoBridgeActive()) return;
        var handler = client.player.playerScreenHandler;
        SliderSetting[] order = sortOrder();

        // Phase 1: Decide ALL kept items and finish organizing target hotbar slots BEFORE dropping any trash.
        int[] sortSwap = findNextSortSwap(handler, order);
        if (sortSwap != null) {
            InventoryActions.click(sortSwap[0], sortSwap[1], SlotActionType.SWAP);
            markIslandActivity();
            nextClick = System.nanoTime() + delay.value.longValue() * 1_000_000;
            return;
        }

        // Phase 2: Only after all kept items are decided and organized, drop trash, duplicates, and excess items.
        // (Phase 3 — equipping kept best armor — is performed by AutoArmorModule right after Phase 2 completes.)
        if (cleaner.value) {
            int protectedHotbar = computeProtectedHotbar(handler, order);
            int dropSlot = findDropSlot(handler, protectedHotbar);
            if (dropSlot >= 0) {
                InventoryActions.click(dropSlot, 1, SlotActionType.THROW);
                markIslandActivity();
                nextClick = System.nanoTime() + delay.value.longValue() * 1_000_000;
            }
        }
    }

    private int[] findNextSortSwap(net.minecraft.screen.PlayerScreenHandler handler, SliderSetting[] order) {
        int reserved = 0;
        for (int type = 0; type < order.length; type++) {
            int dest = order[type].value.intValue() - 1;
            if (dest < 0 || dest > 8 || (reserved & (1 << dest)) != 0
                    || (type == 9 && !keepFood.value) || (type == 10 && !keepGapple.value)) continue;
            int best = dest + 36;
            float score = score(type, handler.getSlot(best).getStack());
            for (int slot = 9; slot < 45; slot++) {
                if (slot >= 36 && (reserved & (1 << (slot - 36))) != 0) continue;
                float candidate = score(type, handler.getSlot(slot).getStack());
                if (candidate > score) {
                    score = candidate;
                    best = slot;
                }
            }
            if (best != dest + 36) {
                return new int[]{best, dest};
            }
            if (score >= 0) reserved |= 1 << dest;
        }
        return null;
    }

    private int computeProtectedHotbar(net.minecraft.screen.PlayerScreenHandler handler, SliderSetting[] order) {
        int protectedMask = 0;
        for (int type = 0; type < order.length; type++) {
            int dest = order[type].value.intValue() - 1;
            if (dest < 0 || dest > 8 || (protectedMask & (1 << dest)) != 0
                    || (type == 9 && !keepFood.value) || (type == 10 && !keepGapple.value)) continue;
            float currentScore = score(type, handler.getSlot(dest + 36).getStack());
            if (currentScore < 0) continue;
            boolean isBest = true;
            for (int slot = 9; slot < 45; slot++) {
                if (slot == dest + 36) continue;
                if (score(type, handler.getSlot(slot).getStack()) > currentScore) {
                    isBest = false;
                    break;
                }
            }
            if (isBest) protectedMask |= 1 << dest;
        }
        return protectedMask;
    }

    private int findDropSlot(net.minecraft.screen.PlayerScreenHandler handler, int reserved) {
        int totalBlocks = 0;
        int totalArrows = 0;
        for (int slot = 9; slot < 45; slot++) {
            ItemStack stack = handler.getSlot(slot).getStack();
            if (stack.isEmpty()) continue;
            if (!isCombatTrash(stack) && BlockUtils.isPlacableBlockItem(stack.getItem())) totalBlocks += stack.getCount();
            if (isArrow(stack)) totalArrows += stack.getCount();
        }
        for (int slot = 9; slot < 45; slot++) {
            ItemStack stack = handler.getSlot(slot).getStack();
            if (stack.isEmpty()) continue;
            if (slot >= 36 && (reserved & (1 << (slot - 36))) != 0) continue;
            if (shouldDrop(stack, slot, totalBlocks, totalArrows)) return slot;
        }
        return -1;
    }

    private boolean shouldDrop(ItemStack stack, int slotIndex, int totalBlocks, int totalArrows) {
        Item item = stack.getItem();
        if (item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE) return false;
        if (item == Items.TNT || item == Items.ENDER_PEARL
                || item == Items.FLINT_AND_STEEL || item == Items.TOTEM_OF_UNDYING
                || item == Items.SHIELD || item == Items.WIND_CHARGE || item == Items.FIRE_CHARGE) {
            return false;
        }

        // Keep strictly ONE water bucket; drop all duplicate water buckets as clutter.
        if (item == Items.WATER_BUCKET) {
            return !isKeptWaterBucket(slotIndex);
        }

        // Drop non-combat trash (fishing rods, lava buckets, cobwebs, string, bad potions, junk, etc.)
        if (dropTrash.value && isCombatTrash(stack)) return true;
        if (!keepProjectiles.value && (item == Items.SNOWBALL || item == Items.EGG)) return true;

        if (isArrow(stack)) return totalArrows > maxArrows.value.intValue();
        if (BlockUtils.isPlacableBlockItem(item)) return totalBlocks > maxBlocks.value.intValue();

        if (extraGear.value) {
            if (InventoryScores.isArmor(stack)) {
                EquippableComponent equippable = stack.get(DataComponentTypes.EQUIPPABLE);
                if (equippable != null && !isBestArmor(stack, slotIndex, equippable.slot())) return true;
            }
            if (InventoryScores.isSword(stack)) return !isTopNSword(stack, slotIndex, 2);
            if (stack.isIn(ItemTags.PICKAXES)) return !isBestGear(stack, slotIndex, 1);
            if (stack.isIn(ItemTags.AXES)) return !isBestGear(stack, slotIndex, 2);
            if (stack.isIn(ItemTags.SHOVELS)) return !isBestGear(stack, slotIndex, 3);
            if (item == Items.BOW) return !isBestGear(stack, slotIndex, 7);
        }
        return false;
    }

    /** Keeps strictly a single water bucket (preferring waterBucketSlot, then hotbar, then first inventory slot). */
    private boolean isKeptWaterBucket(int slotIndex) {
        var handler = client.player.playerScreenHandler;
        int dest = waterBucketSlot.value.intValue() - 1;
        if (dest >= 0 && dest <= 8) {
            int prefSlot = dest + 36;
            if (handler.getSlot(prefSlot).getStack().isOf(Items.WATER_BUCKET)) {
                return slotIndex == prefSlot;
            }
        }
        for (int slot = 36; slot < 45; slot++) {
            if (handler.getSlot(slot).getStack().isOf(Items.WATER_BUCKET)) {
                return slotIndex == slot;
            }
        }
        for (int slot = 9; slot < 36; slot++) {
            if (handler.getSlot(slot).getStack().isOf(Items.WATER_BUCKET)) {
                return slotIndex == slot;
            }
        }
        return false;
    }

    /**
     * Identifies non-combat trash items: harmful/useless potions, experience bottles,
     * music discs, hoes, dyes, decorative blocks, redstone clutter, seeds, etc.
     */
    public static boolean isCombatTrash(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Item item = stack.getItem();
        if (JUNK_ITEMS.contains(item)) return true;
        if (stack.contains(DataComponentTypes.JUKEBOX_PLAYABLE)) return true;
        if (item instanceof PotionItem) return isHarmfulOrUselessPotion(stack);
        if (stack.isIn(ItemTags.HOES)) return true;
        if (item instanceof DyeItem || item instanceof SpawnEggItem) return true;
        if (stack.isIn(ItemTags.FLOWERS) || stack.isIn(ItemTags.SAPLINGS) || stack.isIn(ItemTags.BANNERS)
                || stack.isIn(ItemTags.SIGNS) || stack.isIn(ItemTags.HANGING_SIGNS)
                || stack.isIn(ItemTags.BOATS) || stack.isIn(ItemTags.BUTTONS)
                || stack.isIn(ItemTags.DOORS) || stack.isIn(ItemTags.TRAPDOORS)
                || stack.isIn(ItemTags.FENCE_GATES) || stack.isIn(ItemTags.WOODEN_PRESSURE_PLATES)
                || stack.isIn(ItemTags.RAILS) || stack.isIn(ItemTags.BEDS)
                || stack.isIn(ItemTags.WOOL_CARPETS) || stack.isIn(ItemTags.CANDLES)
                || stack.isIn(ItemTags.DECORATED_POT_SHERDS)) {
            return true;
        }
        return item instanceof BlockItem && !BlockUtils.isPlacableBlockItem(item);
    }

    public static boolean isHarmfulOrUselessPotion(ItemStack stack) {
        PotionContentsComponent contents = stack.getOrDefault(DataComponentTypes.POTION_CONTENTS, PotionContentsComponent.DEFAULT);
        boolean hasAnyEffect = false;
        for (StatusEffectInstance effect : contents.getEffects()) {
            hasAnyEffect = true;
            if (effect.getEffectType().value().getCategory() == StatusEffectCategory.HARMFUL) {
                return true;
            }
        }
        // Water bottles, awkward/mundane/thick potions have zero effects -> drop as trash
        return !hasAnyEffect;
    }

    /** Keeps the top {@code keepCount} best swords in the inventory, prioritizing the sword already in weaponSlot on ties. */
    public boolean isTopNSword(ItemStack stack, int slotIndex, int keepCount) {
        if (!InventoryScores.isSword(stack)) return false;
        float score = score(0, stack);
        if (score < 0) return false;
        var handler = client.player.playerScreenHandler;
        int swordDest = weaponSlot.value.intValue() - 1;
        int swordHandlerSlot = (swordDest >= 0 && swordDest <= 8) ? swordDest + 36 : -1;
        int betterCount = 0;
        for (int slot = 9; slot < 45; slot++) {
            if (slot == slotIndex) continue;
            ItemStack other = handler.getSlot(slot).getStack();
            if (other.isEmpty() || !InventoryScores.isSword(other)) continue;
            float otherScore = score(0, other);
            boolean otherAheadOnTie = (slot == swordHandlerSlot)
                    || (slotIndex != swordHandlerSlot && slot < slotIndex);
            if (otherScore > score || (otherScore == score && otherAheadOnTie)) {
                betterCount++;
                if (betterCount >= keepCount) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean isBestGear(ItemStack stack, int slotIndex, int type) {
        float score = score(type, stack);
        if (score < 0) return false;
        var handler = client.player.playerScreenHandler;
        for (int slot = 9; slot < 45; slot++) {
            if (slot == slotIndex) continue;
            ItemStack other = handler.getSlot(slot).getStack();
            if (other.isEmpty()) continue;
            float otherScore = score(type, other);
            if (otherScore > score || (otherScore == score && otherScore >= 0 && slot < slotIndex)) {
                return false;
            }
        }
        return true;
    }

    private boolean isBestArmor(ItemStack stack, int slotIndex, EquipmentSlot armorSlot) {
        float score = InventoryScores.getArmorScore(stack);
        if (score < 0) return false;
        var handler = client.player.playerScreenHandler;
        for (int slot = 5; slot < 45; slot++) {
            if (slot == slotIndex) continue;
            ItemStack other = handler.getSlot(slot).getStack();
            if (other.isEmpty() || !InventoryScores.isArmor(other)) continue;
            EquippableComponent equippable = other.get(DataComponentTypes.EQUIPPABLE);
            if (equippable == null || equippable.slot() != armorSlot) continue;
            float otherScore = InventoryScores.getArmorScore(other);
            if (otherScore > score || (otherScore == score && slot < slotIndex)) {
                return false;
            }
        }
        return true;
    }

    private boolean isArrow(ItemStack stack) {
        return stack.isOf(Items.ARROW) || stack.isOf(Items.SPECTRAL_ARROW) || stack.isOf(Items.TIPPED_ARROW);
    }

    private float score(int type, ItemStack stack) {
        if (stack.isEmpty()) return -1;
        return switch (type) {
            case 0 -> InventoryScores.getWeaponScore(stack);
            case 1 -> stack.isIn(ItemTags.PICKAXES) ? InventoryScores.getToolScore(stack) : -1;
            case 2 -> stack.isIn(ItemTags.AXES) ? InventoryScores.getToolScore(stack) : -1;
            case 3 -> stack.isIn(ItemTags.SHOVELS) ? InventoryScores.getToolScore(stack) : -1;
            case 4 -> (!isCombatTrash(stack) && BlockUtils.isPlacableBlockItem(stack.getItem())) ? stack.getCount() : -1;
            case 5 -> stack.isOf(Items.ENDER_PEARL) ? stack.getCount() : -1;
            case 6 -> stack.isOf(Items.SNOWBALL) || stack.isOf(Items.EGG) ? stack.getCount() : -1;
            case 7 -> stack.isOf(Items.BOW) ? stack.getMaxDamage() - stack.getDamage() : -1;
            case 8 -> stack.isOf(Items.WATER_BUCKET) ? 1 : -1;
            case 9 -> stack.contains(DataComponentTypes.FOOD)
                    && !(keepGapple.value && isGoldenApple(stack)) ? InventoryScores.getFoodScore(stack) : -1;
            case 10 -> isGoldenApple(stack) ? stack.getCount() : -1;
            default -> -1;
        };
    }

    private boolean isGoldenApple(ItemStack stack) {
        return stack.isOf(Items.GOLDEN_APPLE) || stack.isOf(Items.ENCHANTED_GOLDEN_APPLE);
    }
}
