package io.github.sst.remake.module.impl.player;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.DyedColorComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.scoreboard.AbstractTeam;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import net.minecraft.util.Formatting;

/**
 * Teammate detection module with MC 1.21.11 + ViaFabricPlus 1.8.9 support:
 * detects teammates by legacy '§' display-name prefix / JSON TextColor, scoreboard team,
 * and optional dyed leather armor color.
 */
public final class TeamsModule extends Module {
    public final BooleanSetting nameColor = new BooleanSetting(
            "Name Color", "Match teammates by display-name color prefix", true);
    public final BooleanSetting scoreboardTeam = new BooleanSetting(
            "Scoreboard Team", "Match teammates by vanilla scoreboard team or team color", true);
    public final BooleanSetting armorColor = new BooleanSetting(
            "Armor Color", "Match teammates by dyed leather helmet/chestplate color", false);

    public TeamsModule() {
        super("Teams", "Prevents combat modules from targeting teammates.", Category.PLAYER);
    }

    public static boolean isOnSameTeam(Entity entity) {
        if (!Client.INSTANCE.started || Client.INSTANCE.moduleManager == null) return false;
        TeamsModule mod = Client.INSTANCE.moduleManager.getModule(TeamsModule.class);
        if (mod == null || !mod.enabled || !Client.INSTANCE.moduleManager.isActiveInCurrentMode(mod)) return false;
        if (client == null || client.player == null || entity == null || entity == client.player) return false;

        if (mod.nameColor.value && hasSameDisplayNameColor(client.player, entity)) {
            return true;
        }
        if (mod.scoreboardTeam.value && hasSameScoreboardTeam(client.player, entity)) {
            return true;
        }
        if (mod.armorColor.value && entity instanceof LivingEntity living && hasSameArmorColor(client.player, living)) {
            return true;
        }
        return false;
    }

    private static boolean hasSameDisplayNameColor(PlayerEntity self, Entity other) {
        Text selfDisplay = self.getDisplayName();
        Text otherDisplay = other.getDisplayName();
        if (selfDisplay == null || otherDisplay == null) return false;

        // 1. Legacy 1.8.9 '§' color prefix check
        String selfRaw = selfDisplay.getString();
        String otherRaw = otherDisplay.getString();
        if (selfRaw != null && otherRaw != null
                && selfRaw.startsWith("\u00a7") && otherRaw.startsWith("\u00a7")
                && selfRaw.length() > 2 && otherRaw.length() > 2) {
            return selfRaw.substring(0, 2).equalsIgnoreCase(otherRaw.substring(0, 2));
        }

        // 2. MC 1.21.11 / ViaFabricPlus component TextColor check (1.8.9 '§c' gets decoded into Style.color)
        TextColor selfColor = extractLeadingTextColor(selfDisplay);
        if (selfColor == null) return false;
        TextColor otherColor = extractLeadingTextColor(otherDisplay);
        return selfColor.equals(otherColor);
    }

    private static TextColor extractLeadingTextColor(Text text) {
        if (text == null) return null;
        TextColor own = text.getStyle().getColor();
        if (own != null && !text.getString().isEmpty()) {
            return own;
        }
        for (Text sibling : text.getSiblings()) {
            TextColor child = extractLeadingTextColor(sibling);
            if (child != null) return child;
        }
        return own;
    }

    private static boolean hasSameScoreboardTeam(PlayerEntity self, Entity other) {
        if (self.isTeammate(other)) return true;
        AbstractTeam selfTeam = self.getScoreboardTeam();
        AbstractTeam otherTeam = other.getScoreboardTeam();
        if (selfTeam == null || otherTeam == null) return false;
        if (selfTeam.getName().equals(otherTeam.getName())) return true;
        Formatting selfFmt = selfTeam.getColor();
        Formatting otherFmt = otherTeam.getColor();
        return selfFmt != null && selfFmt != Formatting.RESET && selfFmt == otherFmt;
    }

    private static boolean hasSameArmorColor(PlayerEntity self, LivingEntity other) {
        Integer selfColor = getLeatherArmorRgb(self);
        if (selfColor == null) return false;
        Integer otherColor = getLeatherArmorRgb(other);
        return selfColor.equals(otherColor);
    }

    private static Integer getLeatherArmorRgb(LivingEntity entity) {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST};
        for (EquipmentSlot slot : slots) {
            ItemStack stack = entity.getEquippedStack(slot);
            if (stack == null || stack.isEmpty()) continue;
            DyedColorComponent dyed = stack.get(DataComponentTypes.DYED_COLOR);
            if (dyed != null) {
                return dyed.rgb();
            }
        }
        return null;
    }
}
