package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.module.impl.render.MvpOutroModule;
import io.github.sst.remake.setting.Setting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.client.ClientVisualTheme;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.processor.impl.HudProcessor;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Full Win11 Fluent Acrylic Aetheris HUD Suite matching aetheris_cs2_mod_menu.html:
 * - Top-Left ClientName HUD (Aetheris | 1.21.11 | fps | ms)
 * - Top-Right Bind HUD (keyboard icon + active keybinds)
 * - Left-Side EffectHUD (vector potion flask icons + live timers)
 * - Right-Side ArmorHUD (vector armor silhouettes + animated durability bars)
 * - Bottom-Right Animated Notification Stack (enabled / disabled / info)
 * Every HUD element features smooth spring/cubic open, close, toggle, and theme-switch animations.
 */
public final class AetherisHudRenderer implements IMinecraft {
    public enum ToastVariant {
        ENABLED, DISABLED, INFO
    }

    private static final class ToastEntry {
        final String message;
        final ToastVariant variant;
        final long createdMs;
        final long durationMs;
        float enterProgress = 0.0F;
        float animatedY = -1.0F;

        ToastEntry(String message, ToastVariant variant, long durationMs) {
            this.message = message;
            this.variant = variant;
            this.createdMs = System.currentTimeMillis();
            this.durationMs = durationMs;
        }
    }

    private static final class ToggleBatchItem {
        final Category category;
        final String name;
        final char initial;
        final boolean enabled;
        final long timestampMs;

        ToggleBatchItem(Category category, String name, boolean enabled, long timestampMs) {
            this.category = category != null ? category : Category.MISC;
            this.name = name != null ? name : "";
            this.initial = this.name.isEmpty() ? '?' : Character.toLowerCase(this.name.charAt(0));
            this.enabled = enabled;
            this.timestampMs = timestampMs;
        }
    }

    // Strictly max 2 parallel bottom-right notification rows: 1 Alert/Warning row + 1 Smart Compact Module Toggle row!
    private ToastEntry alertToast = null;
    private final List<ToggleBatchItem> recentModuleToggles = new ArrayList<>();
    private float toggleRowAnim = 0.0F;
    private float toggleRowAnimatedY = -1.0F;
    private float toggleAnimatedW = 0.0F;
    private float togglePulseAnim = 0.0F;
    private float alertAnimatedW = 0.0F;
    private float alertPulseAnim = 0.0F;
    private final Map<Module, Float> hotkeyAnims = new HashMap<>();
    private final Map<Module, Float> hotkeyThumbAnims = new HashMap<>();
    private float hotkeyHeaderAnim = 0.0F;
    private final Map<String, Integer> effectMaxDurations = new HashMap<>();
    public final AetherisDynamicIsland dynamicIsland = new AetherisDynamicIsland();
    public final AetherisCustomHudExtras customExtras = new AetherisCustomHudExtras();

    private long lastFrameNs = 0L;
    private float themePresence = 0.0F;
    private float clientNameAnim = 0.0F;
    private float hotkeysAnim = 0.0F;
    private float effectHudAnim = 0.0F;
    private float armorHudAnim = 0.0F;
    private final float[] armorBarRatios = {1.0F, 1.0F, 1.0F, 1.0F};
    private float statusDotPhase = 0.0F;

    public void onThemeSwitched(ClientVisualTheme target) {
        if (target == ClientVisualTheme.AETHERIS) {
            themePresence = 0.0F;
            clientNameAnim = 0.0F;
            hotkeysAnim = 0.0F;
            effectHudAnim = 0.0F;
            armorHudAnim = 0.0F;
            hotkeyAnims.clear();
            hotkeyThumbAnims.clear();
            hotkeyHeaderAnim = 0.0F;
            recentModuleToggles.clear();
            pushToast("Jello Next enabled", ToastVariant.INFO);
        }
    }

    public void pushToast(String message, ToastVariant variant) {
        if (message == null || message.isBlank()) return;
        // Alert / Warning / Info occupies the dedicated single Alert slot (never stacks past 1 warning row!)
        if (variant == ToastVariant.INFO) {
            ToastEntry next = new ToastEntry(message, variant, 1400L);
            if (alertToast != null) {
                next.enterProgress = Math.max(0.45F, alertToast.enterProgress);
                next.animatedY = alertToast.animatedY;
            }
            alertToast = next;
            alertPulseAnim = 1.0F;
        } else {
            // Fallback for direct ENABLED/DISABLED pushes without Module reference
            String modName = message.replace(" enabled", "").replace(" disabled", "").trim();
            Category cat = Category.MISC;
            if (Client.INSTANCE.moduleManager != null) {
                Module found = Client.INSTANCE.moduleManager.getAnyModule(modName);
                if (found != null) cat = found.category;
            }
            recordModuleToggle(cat, modName, variant == ToastVariant.ENABLED);
        }
    }

    public void onModuleToggled(Module module) {
        if (module == null || !VisualThemeModule.isAetheris()) return;
        if (Client.INSTANCE.moduleManager != null && Client.INSTANCE.moduleManager.isToggleSoundSuppressed()) return;
        recordModuleToggle(module.category, module.name, module.enabled);
    }

    private void recordModuleToggle(Category category, String name, boolean enabled) {
        long now = System.currentTimeMillis();
        recentModuleToggles.removeIf(item -> now - item.timestampMs > 1400L || item.name.equalsIgnoreCase(name));
        recentModuleToggles.add(new ToggleBatchItem(category, name, enabled, now));
        togglePulseAnim = 1.0F;
        while (recentModuleToggles.size() > 6) {
            recentModuleToggles.remove(0);
        }
    }

    public float getThemePresence() {
        return themePresence;
    }

    public float getEffectHudAnim() {
        return effectHudAnim;
    }

    public void render(int winW, int winH) {
        long nowNs = System.nanoTime();
        float dt = lastFrameNs == 0L
                ? 0.016F
                : MathHelper.clamp((nowNs - lastFrameNs) / 1_000_000_000.0F, 0.001F, 0.08F);
        lastFrameNs = nowNs;
        statusDotPhase += dt * 3.2F;

        boolean active = VisualThemeModule.isAetheris()
                && !client.options.hudHidden
                && !MvpOutroModule.shouldHideHud();
        themePresence = AetherisPalette.approach(themePresence, active ? 1.0F : 0.0F, active ? 10.0F : 14.0F, dt);

        if (themePresence <= 0.005F) {
            return;
        }

        VisualThemeModule themeMod = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(VisualThemeModule.class) : null;
        boolean showClientName = themeMod == null || themeMod.clientNameHud.value;
        boolean showModuleList = themeMod == null || themeMod.moduleListHud.value;
        boolean showEffect = themeMod == null || themeMod.effectHud.value;
        boolean showArmor = themeMod == null || themeMod.armorHud.value;
        boolean showToasts = themeMod == null || themeMod.notificationsHud.value;

        boolean previewMode = client.currentScreen instanceof ChatScreen
                || Client.INSTANCE.screenProcessor.currentScreen instanceof AetherisClickGuiScreen;

        String islandMode = themeMod != null ? themeMod.islandStyle.value : "All Bocchi";
        boolean useDynamicIsland = active && showClientName && !"Classic Pill".equalsIgnoreCase(islandMode);

        // Tick Dynamic Island FIRST so Effect HUD and Island Pill read the EXACT same frame-locked handoff scalar!
        if (useDynamicIsland) {
            dynamicIsland.tick(islandMode, dt);
        }

        clientNameAnim = AetherisPalette.approach(clientNameAnim, (active && showClientName) ? 1.0F : 0.0F, 11.0F, dt);
        hotkeysAnim = AetherisPalette.approach(hotkeysAnim, (active && showModuleList) ? 1.0F : 0.0F, 10.5F, dt);
        armorHudAnim = AetherisPalette.approach(armorHudAnim, (active && showArmor) ? 1.0F : 0.0F, 9.5F, dt);

        boolean effectSyncedByIsland = useDynamicIsland && active && showEffect;
        if (effectSyncedByIsland) {
            effectHudAnim = dynamicIsland.getSyncedEffectHudAlpha();
        } else {
            effectHudAnim = AetherisPalette.approach(effectHudAnim, (active && showEffect) ? 1.0F : 0.0F, 10.5F, dt);
        }

        if (clientNameAnim > 0.01F) {
            if ("Classic Pill".equalsIgnoreCase(islandMode)) {
                renderClientNameHud(winW, winH, clientNameAnim * themePresence);
            } else {
                dynamicIsland.render(winW, winH, clientNameAnim * themePresence, islandMode, dt);
            }
        }
        if (hotkeysAnim > 0.01F) {
            renderModuleListHud(winW, winH, hotkeysAnim * themePresence, previewMode, dt);
        }
        if (effectHudAnim > 0.01F) {
            renderEffectHud(winW, winH, effectHudAnim * themePresence, previewMode, effectSyncedByIsland);
        }
        if (armorHudAnim > 0.01F) {
            renderArmorHud(winW, winH, armorHudAnim * themePresence, previewMode, dt);
        }
        customExtras.renderCustomScoreboard(winW, winH, themePresence, previewMode, dt);
        customExtras.renderCustomChat(winW, winH, themePresence, dt);
        if (showToasts) {
            renderNotifications(winW, winH, themePresence, dt);
        }
    }

    // -------------------------------------------------------------------------
    // 1. Top-Left Watermark HUD: Jello | 1.21.11 | 240 fps | 18 ms (no green dot)
    // -------------------------------------------------------------------------
    private void renderClientNameHud(int winW, int winH, float anim) {
        float ease = AetherisPalette.fluentEase(anim);
        String brand = "Jello";
        String ver = "1.21.11";
        String fpsText = Math.max(1, client.getCurrentFps()) + " fps";
        int pingMs = resolvePingMs();
        String pingText = pingMs + " ms";

        int brandW = AetherisPalette.titleSm().getWidth(brand);
        int verW = AetherisPalette.monoSm().getWidth(ver);
        int fpsW = AetherisPalette.monoSm().getWidth(fpsText);
        int pingW = AetherisPalette.monoSm().getWidth(pingText);

        CharacterStandeeManager.Character activeChar = CharacterStandeeManager.INSTANCE.resolveActiveCharacter();
        boolean hasEmblem = activeChar != null;
        float emblemSize = hasEmblem ? 18.0F : 0.0F;
        float emblemGap = hasEmblem ? 8.0F : 0.0F;

        float padX = hasEmblem ? 11.0F : 14.0F;
        float gap = 12.0F;
        float pillW = padX + emblemSize + emblemGap + brandW + gap + 1.0F + gap + verW + gap + 1.0F + gap + fpsW + gap + 1.0F + gap + pingW + 14.0F;
        float pillH = 34.0F;

        int[] pos = Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                "AetherisName", Math.round(pillW), Math.round(pillH), 16, 16
        );
        float x = pos[0];
        float y = pos[1] - (1.0F - ease) * 18.0F;

        AetherisPalette.drawAcrylicPanel(x, y, pillW, pillH, AetherisPalette.RADIUS_MD,
                VisualThemeModule.hudBgRgb(), VisualThemeModule.hudBgAlphaFactor() * ease,
                0, 0.0F,
                0.0F, 0.34F * ease, true);

        float cx = x + padX;
        float midY = y + pillH * 0.5F;

        // Razor-sharp animated Bocchi the Rock vector emblem (zero bitmap blur at any HUD scale)
        if (hasEmblem) {
            BocchiVectorIcons.drawCharacterEmblem(cx + emblemSize * 0.5F, midY, emblemSize, activeChar, ease);
            cx += emblemSize + emblemGap;
        }

        RenderUtils.drawString(AetherisPalette.titleSm(), cx, midY, brand,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, ease), FontAlignment.LEFT, FontAlignment.CENTER);
        cx += brandW + gap;

        drawVerticalDivider(cx, midY, 14.0F, ease);
        cx += 1.0F + gap;

        RenderUtils.drawString(AetherisPalette.monoSm(), cx, midY, ver,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, ease), FontAlignment.LEFT, FontAlignment.CENTER);
        cx += verW + gap;

        drawVerticalDivider(cx, midY, 14.0F, ease);
        cx += 1.0F + gap;

        RenderUtils.drawString(AetherisPalette.monoSm(), cx, midY, fpsText,
                AetherisPalette.rgba(AetherisPalette.primary(), ease), FontAlignment.LEFT, FontAlignment.CENTER);
        cx += fpsW + gap;

        drawVerticalDivider(cx, midY, 14.0F, ease);
        cx += 1.0F + gap;

        RenderUtils.drawString(AetherisPalette.monoSm(), cx, midY, pingText,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, ease), FontAlignment.LEFT, FontAlignment.CENTER);
    }

    // -------------------------------------------------------------------------
    // 2. Adaptive Capsule Hotkey List (Matches HTML: Top "Hotkeys" Capsule +
    //    Mini Toggle Capsule [26x18] + Content-Hugging Name Capsule,
    //    auto-adapts left/right alignment by screen half, uses unified HUD material)
    // -------------------------------------------------------------------------
    private static final class HotkeyRow {
        final String displayName;
        final float anim;
        final float thumbAnim;
        final boolean active;
        final float namePillW;
        final float totalW;

        HotkeyRow(String displayName, float anim, float thumbAnim, boolean active, float namePillW, float totalW) {
            this.displayName = displayName;
            this.anim = anim;
            this.thumbAnim = thumbAnim;
            this.active = active;
            this.namePillW = namePillW;
            this.totalW = totalW;
        }
    }

    private static boolean isAlwaysShownWhenEnabled(Module mod) {
        if (mod == null || mod.name == null) return false;
        return "Sprint".equalsIgnoreCase(mod.name) || "AutoTool".equalsIgnoreCase(mod.name);
    }

    private static boolean isImportantHotkeyModule(Module mod) {
        if (mod == null || mod.name == null) return false;
        if (mod.category == Category.GUI || mod.category == Category.RENDER || mod.category == Category.WORLD_RENDER) {
            return false;
        }
        String n = mod.name.toLowerCase(Locale.ROOT);
        boolean curated = switch (n) {
            case "killaura", "aura", "velocity", "criticals", "targetstrafe", "aimbot", "aimassist", "autoclicker",
                 "autorod", "fastbow", "autopot", "backtrack", "lagrange", "fakelag",
                 "speed", "fly", "blockfly", "scaffold", "legitscaffold", "fastplace", "noslow", "noslowdown", "keepsprint", "safewalk",
                 "invmanager", "cheststealer", "autoarmor",
                 "antivoid", "nofall", "timer" -> true;
            default -> false;
        };
        if (curated) return true;
        // Also support future Bypass-scope gameplay modules when bound
        return mod.scope == io.github.sst.remake.module.ModuleScope.BYPASS
                && (mod.category == Category.COMBAT || mod.category == Category.MOVEMENT
                || mod.category == Category.ITEM || mod.category == Category.PLAYER);
    }

    private static boolean shouldShowInHotkeyList(Module mod) {
        if (mod == null || !mod.enabled) return false;
        if (isAlwaysShownWhenEnabled(mod)) return true;
        return mod.keycode != 0 && isImportantHotkeyModule(mod);
    }

    private void renderModuleListHud(int winW, int winH, float anim, boolean previewMode, float dt) {
        if (Client.INSTANCE.moduleManager == null) return;

        float swW = 26.0F;
        float swH = 18.0F;
        float colGap = 6.0F;
        float namePadX = 11.5F;
        float rowH = 22.0F;
        float rowGap = 6.0F;

        List<HotkeyRow> rows = new ArrayList<>();
        for (Module mod : Client.INSTANCE.moduleManager.modules) {
            boolean show = shouldShowInHotkeyList(mod);
            float cur = hotkeyAnims.getOrDefault(mod, 0.0F);
            cur = AetherisPalette.approach(cur, show ? 1.0F : 0.0F, show ? 10.5F : 13.5F, dt);

            // Dedicated switch-thumb glide animation: lags slightly behind capsule entry so toggling ON
            // visibly pops the capsule in AND slides the white dot from OFF -> ON (and ON -> OFF on disable)!
            float thumbTarget = (show && cur > 0.28F) ? 1.0F : 0.0F;
            float thumb = hotkeyThumbAnims.getOrDefault(mod, 0.0F);
            thumb = AetherisPalette.approach(thumb, thumbTarget, show ? 12.5F : 17.0F, dt);

            if (cur <= 0.015F && !show) {
                hotkeyAnims.remove(mod);
                hotkeyThumbAnims.remove(mod);
                continue;
            }
            hotkeyAnims.put(mod, cur);
            hotkeyThumbAnims.put(mod, thumb);

            float namePillW = (float) Math.ceil(namePadX * 2.0F + AetherisPalette.labelSm().getWidth(mod.name));
            rows.add(new HotkeyRow(mod.name, cur, thumb, show, namePillW, swW + colGap + namePillW));
        }

        if (rows.isEmpty()) {
            if (!previewMode) {
                hotkeyHeaderAnim = AetherisPalette.approach(hotkeyHeaderAnim, 0.0F, 13.0F, dt);
                return;
            }
            for (String sample : new String[]{"InvManager", "KillAura", "ChestStealer", "Sprint"}) {
                float namePillW = (float) Math.ceil(namePadX * 2.0F + AetherisPalette.labelSm().getWidth(sample));
                rows.add(new HotkeyRow(sample, 1.0F, 1.0F, true, namePillW, swW + colGap + namePillW));
            }
        }

        hotkeyHeaderAnim = AetherisPalette.approach(hotkeyHeaderAnim, 1.0F, 11.0F, dt);
        rows.sort(Comparator.comparingDouble((HotkeyRow r) -> -r.totalW).thenComparing(r -> r.displayName));

        float ease = AetherisPalette.fluentEase(anim * hotkeyHeaderAnim);
        float headSpring = AetherisPalette.easeOutBackSoft(MathHelper.clamp(hotkeyHeaderAnim, 0.0F, 1.0F));
        String headerTitle = "Hotkeys";
        float headerH = 26.0F;
        float headerIconW = 13.0F;
        float headerIconGap = 7.0F;
        float headerPadLead = 13.0F;
        float headerPadTrail = 17.0F;
        float headerTextW = AetherisPalette.labelLg().getWidth(headerTitle);
        float headerW = (float) Math.ceil(headerPadLead + headerIconW + headerIconGap + headerTextW + headerPadTrail);

        float boxW = headerW;
        float rowsH = 0.0F;
        for (HotkeyRow row : rows) {
            boxW = Math.max(boxW, row.totalW);
            rowsH += (rowH + rowGap) * AetherisPalette.fluentEase(row.anim);
        }
        float totalH = headerH + rowsH;

        int defaultX = Math.max(12, winW - Math.round(boxW) - 14);
        int defaultY = 14;
        int[] pos = Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                "AetherisModuleList", Math.round(boxW), Math.round(totalH), defaultX, defaultY
        );

        // Adaptive direction: automatically mirrors left-aligned vs right-aligned based on screen side
        boolean alignRight = (pos[0] + boxW * 0.5F) >= (winW * 0.5F);
        float leftEdge = pos[0];
        float rightEdge = pos[0] + boxW;
        int bgRgb = VisualThemeModule.hudBgRgb();
        float bgAlpha = VisualThemeModule.hudBgAlphaFactor();

        // 1) Top Capsule Header ("Hotkeys" + format_list_bulleted vector icon) with spring pop-in
        float headSlideX = (1.0F - headSpring) * 26.0F;
        float hx = Math.round(alignRight ? (rightEdge - headerW + headSlideX) : (leftEdge - headSlideX));
        float hy = Math.round(pos[1]);
        float hMidY = Math.round(hy + headerH * 0.5F);
        float hRad = headerH * 0.5F;

        AetherisPalette.drawAcrylicPanel(hx, hy, headerW, headerH, hRad,
                bgRgb, bgAlpha * ease, 0, 0.0F, 0.0F, 0.30F * ease, true);
        if (headerW > headerH + 4.0F) {
            RenderUtils.drawRect(hx + hRad, hy + 1.0F, headerW - headerH, 1.0F,
                    AetherisPalette.rgba(0xFFFFFF, 0.09F * ease));
        }

        int iconCol = AetherisPalette.rgba(AetherisPalette.primary(), ease);
        int headTextCol = AetherisPalette.rgba(0xF3F3F4, 0.96F * ease);
        if (alignRight) {
            float iconX = Math.round(hx + headerW - headerPadLead - headerIconW);
            float textX = Math.round(iconX - headerIconGap);
            drawBulletedListIcon(iconX, hMidY, iconCol);
            RenderUtils.drawString(AetherisPalette.labelLg(), textX, hMidY, headerTitle,
                    headTextCol, FontAlignment.RIGHT, FontAlignment.CENTER);
        } else {
            float iconX = Math.round(hx + headerPadLead);
            float textX = Math.round(iconX + headerIconW + headerIconGap);
            drawBulletedListIcon(iconX, hMidY, iconCol);
            RenderUtils.drawString(AetherisPalette.labelLg(), textX, hMidY, headerTitle,
                    headTextCol, FontAlignment.LEFT, FontAlignment.CENTER);
        }

        // 2) Vertical Capsule Rows: spring slide-in + smooth vertical reveal + animated switch-thumb slide!
        float curY = hy + headerH + rowGap;
        for (HotkeyRow row : rows) {
            float rowEase = AetherisPalette.fluentEase(row.anim);
            float rowSpring = row.active ? AetherisPalette.easeOutBackSoft(row.anim) : rowEase;
            float thumbEase = AetherisPalette.fluentEase(row.thumbAnim);
            float rowAlpha = rowEase * ease;
            if (rowAlpha <= 0.015F) continue;

            float slideX = (1.0F - rowSpring) * 34.0F;
            float popScaleY = 0.86F + 0.14F * rowEase;
            float ry = Math.round(curY + (1.0F - popScaleY) * rowH * 0.5F);
            float rMidY = Math.round(ry + rowH * 0.5F);
            float swY = Math.round(ry + (rowH - swH) * 0.5F);
            float swR = swH * 0.5F;
            float nameR = rowH * 0.5F;

            float swX;
            float nameX;
            if (alignRight) {
                swX = Math.round(rightEdge - swW + slideX);
                nameX = Math.round(swX - colGap - row.namePillW);
            } else {
                swX = Math.round(leftEdge - slideX);
                nameX = Math.round(swX + swW + colGap);
            }

            // Mini Toggle Capsule (26x18) with animated OFF -> ON thumb glide
            AetherisPalette.drawAcrylicPanel(swX, swY, swW, swH, swR,
                    bgRgb, bgAlpha * rowAlpha, 0, 0.0F, 0.0F, 0.24F * rowAlpha, true);
            RenderUtils.drawRect(swX + swR, swY + 1.0F, swW - swH, 1.0F,
                    AetherisPalette.rgba(0xFFFFFF, 0.08F * rowAlpha));

            float dotSize = 10.0F;
            float dotPad = 3.0F;
            float dotTravel = swW - dotPad * 2.0F - dotSize;
            float dotX = swX + dotPad + thumbEase * dotTravel;
            float dotY = swY + (swH - dotSize) * 0.5F;
            int dotCol = AetherisPalette.lerpRgba(0xB6BAC0, 0xF3F3F4, thumbEase, 0.96F * rowAlpha);
            RenderUtils.drawSmoothRoundedRect(dotX, dotY + 0.8F, dotSize, dotSize, dotSize * 0.5F,
                    AetherisPalette.rgba(0x000000, 0.24F * rowAlpha));
            RenderUtils.drawSmoothRoundedRect(dotX, dotY, dotSize, dotSize, dotSize * 0.5F, dotCol);

            // Content-Hugging Name Capsule
            AetherisPalette.drawAcrylicPanel(nameX, ry, row.namePillW, rowH, nameR,
                    bgRgb, bgAlpha * rowAlpha, 0, 0.0F, 0.0F, 0.26F * rowAlpha, true);
            if (row.namePillW > rowH + 2.0F) {
                RenderUtils.drawRect(nameX + nameR, ry + 1.0F, row.namePillW - rowH, 1.0F,
                        AetherisPalette.rgba(0xFFFFFF, 0.08F * rowAlpha));
            }

            float textCenterX = Math.round(nameX + row.namePillW * 0.5F);
            RenderUtils.drawString(AetherisPalette.labelSm(), textCenterX, rMidY, row.displayName,
                    AetherisPalette.rgba(0xF3F3F4, 0.96F * rowAlpha), FontAlignment.CENTER, FontAlignment.CENTER);

            curY += (rowH + rowGap) * rowEase;
        }
    }

    /** Official Google Fonts Material Symbols format_list_bulleted icon (with crisp vector fallback). */
    private static void drawBulletedListIcon(float x, float midY, int color) {
        if (AetherisMaterialIcons.draw("hotkeys", x + 6.5F, midY, 15.0F, color)) return;
        float[] rowOffsets = {-3.6F, 0.0F, 3.6F};
        for (float dy : rowOffsets) {
            float ry = midY + dy;
            RenderUtils.drawSmoothRoundedRect(x, ry - 1.0F, 2.0F, 2.0F, 1.0F, color);
            RenderUtils.drawSmoothRoundedRect(x + 4.0F, ry - 0.9F, 8.8F, 1.8F, 0.9F, color);
        }
    }

    // -------------------------------------------------------------------------
    // 3. Left-Side EffectHUD: Frosted Glass Potion Card + Morandi Duration Bars
    // -------------------------------------------------------------------------
    private static final class EffectRow {
        final String name;
        final String effectKey;
        final String timer;
        final int durationTicks;
        final float ratio;
        final int tintRgb;

        EffectRow(String name, String effectKey, String timer, int durationTicks, float ratio, int tintRgb) {
            this.name = name;
            this.effectKey = effectKey;
            this.timer = timer;
            this.durationTicks = durationTicks;
            this.ratio = ratio;
            this.tintRgb = tintRgb;
        }
    }

    private void renderEffectHud(int winW, int winH, float anim, boolean previewMode, boolean rawSyncedAlpha) {
        List<EffectRow> rows = new ArrayList<>();
        if (client.player != null) {
            for (StatusEffectInstance inst : client.player.getStatusEffects()) {
                String baseName = inst.getEffectType().value().getName().getString();
                net.minecraft.util.Identifier effId = Registries.STATUS_EFFECT.getId(inst.getEffectType().value());
                String effKey = effId != null ? effId.getPath() : baseName;
                int amp = inst.getAmplifier();
                String name = amp > 0 ? (baseName + " " + toRoman(amp + 1)) : baseName;
                int dur = inst.isInfinite() ? 12000 : Math.max(0, inst.getDuration());
                String key = baseName + "#" + amp;
                int maxDur = Math.max(dur, effectMaxDurations.getOrDefault(key, Math.max(600, dur)));
                effectMaxDurations.put(key, maxDur);
                float ratio = inst.isInfinite() ? 1.0F : MathHelper.clamp((float) dur / (float) Math.max(1, maxDur), 0.0F, 1.0F);
                String timer = inst.isInfinite() ? "Inf" : formatTicks(dur);
                int rawColor = inst.getEffectType().value().getColor() & 0x00FFFFFF;
                // Soft Morandi blend (55% active palette + 45% effect hue) so potion tones stay harmonious
                int morandiTint = AetherisPalette.lerpRgba(AetherisPalette.primary(), rawColor, 0.45F, 1.0F) & 0x00FFFFFF;
                rows.add(new EffectRow(name, effKey, timer, dur, ratio, morandiTint));
                if (rows.size() >= 6) break;
            }
        }
        if (rows.isEmpty()) {
            if (!previewMode) return;
            rows.add(new EffectRow("Speed II", "speed", "01:42", 2040, 0.78F,
                    AetherisPalette.lerpRgba(AetherisPalette.primary(), 0x7CAFC6, 0.45F, 1.0F) & 0x00FFFFFF));
            rows.add(new EffectRow("Strength", "strength", "00:54", 1080, 0.56F,
                    AetherisPalette.lerpRgba(AetherisPalette.primary(), 0xC88A92, 0.45F, 1.0F) & 0x00FFFFFF));
            rows.add(new EffectRow("Regen", "regeneration", "00:18", 360, 0.28F,
                    AetherisPalette.lerpRgba(AetherisPalette.primary(), 0xC99FB8, 0.45F, 1.0F) & 0x00FFFFFF));
        }

        float ease = rawSyncedAlpha ? MathHelper.clamp(anim, 0.0F, 1.0F) : AetherisPalette.fluentEase(anim);
        float headerH = 22.0F;
        float rowH = 31.0F;
        float padX = 11.0F;
        float padY = 7.0F;
        float maxW = 152.0F;
        for (EffectRow row : rows) {
            float rw = padX + 24.0F + 8.0F + AetherisPalette.labelSm().getWidth(row.name) + 14.0F
                    + AetherisPalette.monoSm().getWidth(row.timer) + padX;
            maxW = Math.max(maxW, rw);
        }
        maxW = (float) Math.ceil(maxW);
        float cardH = padY + headerH + rows.size() * rowH + padY;

        int defaultY = Math.round(winH * 0.50F - cardH * 0.5F);
        int[] pos = Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                "AetherisEffects", Math.round(maxW), Math.round(cardH), 16, defaultY
        );
        float x = Math.round(pos[0] - (1.0F - ease) * 22.0F);
        float y = Math.round(pos[1]);

        AetherisPalette.drawAcrylicPanel(x, y, maxW, cardH, AetherisPalette.RADIUS_MD,
                VisualThemeModule.hudBgRgb(), VisualThemeModule.hudBgAlphaFactor() * ease,
                0, 0.0F,
                0.0F, 0.36F * ease, true);

        // Micro-header with Google Fonts Material Symbols potion flask icon
        float headMidY = y + padY + headerH * 0.5F - 1.0F;
        if (!AetherisMaterialIcons.draw("potion_default", x + padX + 6.5F, headMidY, 13.5F,
                AetherisPalette.rgba(AetherisPalette.primary(), 0.94F * ease))) {
            CharacterStandeeManager.Character ch = CharacterStandeeManager.INSTANCE.resolveActiveCharacter();
            BocchiVectorIcons.drawCharacterEmblem(x + padX + 6.5F, headMidY, 13.0F, ch, 0.92F * ease);
        }
        RenderUtils.drawString(AetherisPalette.labelSm(), x + padX + 18.0F, headMidY, "Effects",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, 0.90F * ease),
                FontAlignment.LEFT, FontAlignment.CENTER);
        String countTag = rows.size() + " active";
        RenderUtils.drawString(AetherisPalette.labelSm(), x + maxW - padX, headMidY, countTag,
                AetherisPalette.rgba(AetherisPalette.primary(), 0.76F * ease),
                FontAlignment.RIGHT, FontAlignment.CENTER);
        RenderUtils.drawRect(x + padX, y + padY + headerH - 1.0F, maxW - padX * 2.0F, 1.0F,
                AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.22F * ease));

        float timeSec = System.nanoTime() / 1_000_000_000.0F;
        for (int i = 0; i < rows.size(); i++) {
            EffectRow row = rows.get(i);
            float ry = y + padY + headerH + i * rowH;
            float topRowY = ry + 11.5F;
            boolean lowTime = row.durationTicks > 0 && row.durationTicks <= 200;
            float lowPulse = lowTime ? (0.72F + 0.28F * (float) Math.sin(timeSec * 6.0F)) : 1.0F;

            if (i > 0) {
                RenderUtils.drawRect(x + padX, ry, maxW - padX * 2.0F, 1.0F,
                        AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.14F * ease));
            }

            // Rounded smoked-glass potion tile with per-effect Google Fonts Material Symbols icon
            float tileSize = 20.0F;
            float tileX = x + padX;
            float tileY = ry + (rowH - tileSize) * 0.5F;
            RenderUtils.drawSmoothRoundedRect(tileX, tileY, tileSize, tileSize, 6.0F,
                    AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.74F * ease));
            RenderUtils.drawSmoothRoundedRect(tileX, tileY, tileSize, tileSize, 6.0F,
                    AetherisPalette.rgba(row.tintRgb, 0.18F * ease));
            if (!AetherisMaterialIcons.draw(AetherisMaterialIcons.effectIcon(row.effectKey),
                    tileX + tileSize * 0.5F, tileY + tileSize * 0.5F, 14.5F,
                    AetherisPalette.rgba(row.tintRgb, 0.96F * ease * lowPulse))) {
                drawPotionFlaskIcon(tileX + 2.5F, tileY + 2.5F, row.tintRgb, ease * lowPulse);
            }

            float textLeft = tileX + tileSize + 8.0F;
            float barRight = x + maxW - padX;
            RenderUtils.drawString(AetherisPalette.labelSm(), textLeft, topRowY, row.name,
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE, 0.94F * ease),
                    FontAlignment.LEFT, FontAlignment.CENTER);
            int timerRgb = lowTime ? AetherisPalette.STATUS_CAUTION : row.tintRgb;
            RenderUtils.drawString(AetherisPalette.monoSm(), barRight, topRowY, row.timer,
                    AetherisPalette.rgba(timerRgb, 0.92F * ease * lowPulse),
                    FontAlignment.RIGHT, FontAlignment.CENTER);

            // Dynamic GPU swirling smoke duration progress bar
            float barW = Math.max(24.0F, barRight - textLeft);
            float barH = 4.0F;
            float barY = ry + rowH - 8.0F;
            float fillW = Math.max(barH, barW * row.ratio);
            RenderUtils.drawSmoothRoundedRect(textLeft, barY, barW, barH, barH * 0.5F,
                    AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.80F * ease));
            AetherisPalette.drawSmokePill(textLeft, barY, fillW, barH, barH * 0.5F,
                    timerRgb, 0.94F * ease * lowPulse, i * 1.9F + 0.5F);
        }
    }

    // -------------------------------------------------------------------------
    // 4. Right-Side ArmorHUD: Frosted Glass Armor Card + Kessoku Durability Bars
    // -------------------------------------------------------------------------
    private void renderArmorHud(int winW, int winH, float anim, boolean previewMode, float dt) {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        float[] targetRatios = new float[4];
        int[] pieceTints = new int[4];
        boolean anyEquipped = false;
        if (client.player != null) {
            for (int i = 0; i < 4; i++) {
                ItemStack stack = client.player.getEquippedStack(slots[i]);
                if (stack != null && !stack.isEmpty()) {
                    anyEquipped = true;
                    pieceTints[i] = resolveArmorMaterialTint(stack);
                    if (stack.isDamageable() && stack.getMaxDamage() > 0) {
                        targetRatios[i] = MathHelper.clamp(1.0F - (float) stack.getDamage() / (float) stack.getMaxDamage(), 0.0F, 1.0F);
                    } else {
                        targetRatios[i] = 1.0F;
                    }
                } else {
                    targetRatios[i] = -1.0F;
                }
            }
        }
        if (!anyEquipped) {
            if (!previewMode) return;
            targetRatios = new float[]{0.94F, 0.88F, 0.91F, 0.62F};
            int defTint = AetherisPalette.primary();
            pieceTints = new int[]{defTint, defTint, defTint, AetherisPalette.STATUS_CAUTION};
        }

        List<Integer> visibleIndices = new ArrayList<>();
        float sumRatio = 0.0F;
        for (int i = 0; i < 4; i++) {
            if (targetRatios[i] >= 0.0F) {
                armorBarRatios[i] = AetherisPalette.approach(armorBarRatios[i], targetRatios[i], 10.0F, dt);
                visibleIndices.add(i);
                sumRatio += armorBarRatios[i];
            }
        }
        if (visibleIndices.isEmpty()) return;

        float ease = AetherisPalette.fluentEase(anim);
        float headerH = 22.0F;
        float rowH = 28.0F;
        float padX = 11.0F;
        float padY = 7.0F;
        float cardW = 142.0F;
        float cardH = padY + headerH + visibleIndices.size() * rowH + padY;

        int defaultX = winW - Math.round(cardW) - 16;
        int defaultY = Math.round(winH * 0.72F - cardH * 0.5F);
        int[] pos = Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                "AetherisArmor", Math.round(cardW), Math.round(cardH), defaultX, defaultY
        );
        float x = pos[0] + (1.0F - ease) * 26.0F;
        float y = pos[1];

        AetherisPalette.drawAcrylicPanel(x, y, cardW, cardH, AetherisPalette.RADIUS_MD,
                VisualThemeModule.hudBgRgb(), VisualThemeModule.hudBgAlphaFactor() * ease,
                0, 0.0F,
                0.0F, 0.36F * ease, true);

        // Micro-header with Google Fonts Material Symbols shield icon & overall average durability %
        float headMidY = y + padY + headerH * 0.5F - 1.0F;
        int avgPct = Math.round((sumRatio / visibleIndices.size()) * 100.0F);
        if (!AetherisMaterialIcons.draw("armor_header", x + padX + 6.0F, headMidY, 13.5F,
                AetherisPalette.rgba(AetherisPalette.primary(), 0.94F * ease))) {
            BocchiVectorIcons.drawGuitarPickThumb(x + padX + 5.5F, headMidY, 5.2F, 8.0F,
                    AetherisPalette.sliderRing(), AetherisPalette.ON_SURFACE, ease);
        }
        RenderUtils.drawString(AetherisPalette.labelSm(), x + padX + 15.0F, headMidY, "Armor",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, 0.90F * ease),
                FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.monoSm(), x + cardW - padX, headMidY, avgPct + "%",
                AetherisPalette.rgba(avgPct < 45 ? AetherisPalette.STATUS_CAUTION : AetherisPalette.primary(), 0.86F * ease),
                FontAlignment.RIGHT, FontAlignment.CENTER);
        RenderUtils.drawRect(x + padX, y + padY + headerH - 1.0F, cardW - padX * 2.0F, 1.0F,
                AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.22F * ease));

        for (int idx = 0; idx < visibleIndices.size(); idx++) {
            int piece = visibleIndices.get(idx);
            float ratio = armorBarRatios[piece];
            float ry = y + padY + headerH + idx * rowH;
            float midY = ry + rowH * 0.5F;

            if (idx > 0) {
                RenderUtils.drawRect(x + padX, ry, cardW - padX * 2.0F, 1.0F,
                        AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.14F * ease));
            }

            boolean low = ratio < 0.40F;
            boolean mid = ratio < 0.72F;
            int iconRgb = low ? AetherisPalette.STATUS_CAUTION
                    : (mid ? AetherisPalette.primaryContainer() : pieceTints[piece]);

            // Smoked glass slot tile with Google Fonts Material Symbols armor icon
            float tileSize = 20.0F;
            float tileX = x + padX;
            float tileY = ry + (rowH - tileSize) * 0.5F;
            RenderUtils.drawSmoothRoundedRect(tileX, tileY, tileSize, tileSize, 6.0F,
                    AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.74F * ease));
            RenderUtils.drawSmoothRoundedRect(tileX, tileY, tileSize, tileSize, 6.0F,
                    AetherisPalette.rgba(iconRgb, 0.16F * ease));
            if (!AetherisMaterialIcons.draw(AetherisMaterialIcons.armorSlotIcon(piece),
                    tileX + tileSize * 0.5F, tileY + tileSize * 0.5F, 14.5F,
                    AetherisPalette.rgba(iconRgb, 0.96F * ease))) {
                drawArmorPieceIcon(tileX + 2.5F, tileY + 2.5F, piece, iconRgb, ease);
            }

            float barX = tileX + tileSize + 8.0F;
            float barW = 52.0F;
            float barH = 5.5F;
            float fillW = Math.max(barH, barW * ratio);
            RenderUtils.drawSmoothRoundedRect(barX, midY - barH * 0.5F, barW, barH, barH * 0.5F,
                    AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.82F * ease));
            AetherisPalette.drawSmokePill(barX, midY - barH * 0.5F, fillW, barH, barH * 0.5F,
                    iconRgb, 0.95F * ease, idx * 2.1F + 1.3F);

            // Subtle traveling specular glint gliding smoothly across the clean uninterrupted durability bar (zero divider notches!)
            float glintCycle = (((System.nanoTime() / 1_000_000_000.0F) * 0.45F + idx * 0.22F) % 1.4F);
            if (glintCycle < 1.0F && fillW > 12.0F) {
                float gw = 9.0F;
                float gx = barX + (fillW - gw) * glintCycle;
                float ga = (float) Math.sin(glintCycle * Math.PI) * 0.22F * ease;
                RenderUtils.drawSmoothRoundedRect(gx, midY - barH * 0.5F, gw, barH, 2.2F,
                        AetherisPalette.rgba(0xFFFFFF, ga));
            }

            String pct = Math.round(ratio * 100.0F) + "%";
            RenderUtils.drawString(AetherisPalette.monoSm(), x + cardW - padX, midY, pct,
                    AetherisPalette.rgba(low ? AetherisPalette.STATUS_CAUTION : AetherisPalette.ON_SURFACE, ease),
                    FontAlignment.RIGHT, FontAlignment.CENTER);
        }
    }

    private int resolveArmorMaterialTint(ItemStack stack) {
        String id = Registries.ITEM.getId(stack.getItem()).getPath();
        int matRgb;
        if (id.contains("diamond")) matRgb = 0x86BFC8;
        else if (id.contains("netherite")) matRgb = 0x9C8FA8;
        else if (id.contains("gold")) matRgb = 0xCDB882;
        else if (id.contains("iron") || id.contains("chain")) matRgb = 0xB8C0CA;
        else if (id.contains("leather")) matRgb = 0xB69684;
        else return AetherisPalette.primary();
        return AetherisPalette.lerpRgba(AetherisPalette.primary(), matRgb, 0.48F, 1.0F) & 0x00FFFFFF;
    }

    // -------------------------------------------------------------------------
    // 5. Bottom-Right Compact Notifications (STRICTLY MAX 2 ROWS: 1 Alert/Warning + 1 Smart Module Toggle Row!)
    //    Multiple module toggles collapse into: [Category Icon] c/i/a (e.g. ChestStealer + InvManager + AutoArmor)!
    // -------------------------------------------------------------------------
    private void renderNotifications(int winW, int winH, float themeAlpha, float dt) {
        long now = System.currentTimeMillis();

        // Update Alert / Warning slot (max 1 row) with smooth spring pop & pulse
        alertPulseAnim = AetherisPalette.approach(alertPulseAnim, 0.0F, 7.5F, dt);
        togglePulseAnim = AetherisPalette.approach(togglePulseAnim, 0.0F, 7.5F, dt);

        if (alertToast != null) {
            long elapsed = now - alertToast.createdMs;
            boolean exiting = elapsed > alertToast.durationMs - 160L;
            alertToast.enterProgress = AetherisPalette.approach(alertToast.enterProgress, exiting ? 0.0F : 1.0F, exiting ? 12.5F : 10.5F, dt);
            if (elapsed >= alertToast.durationMs && alertToast.enterProgress <= 0.02F) {
                alertToast = null;
                alertAnimatedW = 0.0F;
            }
        }

        // Update Module Toggle batch slot (max 1 row)
        recentModuleToggles.removeIf(item -> now - item.timestampMs > 1450L);
        boolean hasToggles = !recentModuleToggles.isEmpty();
        boolean toggleExiting = hasToggles && (now - recentModuleToggles.get(recentModuleToggles.size() - 1).timestampMs) > 1280L;
        toggleRowAnim = AetherisPalette.approach(toggleRowAnim, (hasToggles && !toggleExiting) ? 1.0F : 0.0F,
                toggleExiting ? 12.5F : 11.0F, dt);
        if (!hasToggles && toggleRowAnim <= 0.02F) {
            toggleAnimatedW = 0.0F;
        }

        boolean showAlertRow = alertToast != null && alertToast.enterProgress > 0.015F;
        boolean showToggleRow = hasToggles && toggleRowAnim > 0.015F;
        if (!showAlertRow && !showToggleRow) return;

        float pillH = 30.0F;
        float gap = 6.0F;
        float margin = 16.0F;

        // Bottom row index 0 = Module Toggle Row (when visible), row above = Alert/Warning Row (strictly max 2 rows!)
        int alertSlotFromBottom = showToggleRow ? 1 : 0;

        if (showAlertRow) {
            long alertElapsed = now - alertToast.createdMs;
            boolean alertExiting = alertElapsed > alertToast.durationMs - 160L;
            float ease = AetherisPalette.fluentEase(alertToast.enterProgress) * themeAlpha;
            float spring = alertExiting ? ease : (AetherisPalette.easeOutBackSoft(alertToast.enterProgress) * themeAlpha);
            float targetY = winH - margin - pillH - alertSlotFromBottom * (pillH + gap);
            if (alertToast.animatedY < 0.0F) alertToast.animatedY = targetY + 14.0F;
            else alertToast.animatedY = AetherisPalette.approach(alertToast.animatedY, targetY, 14.0F, dt);

            int textW = AetherisPalette.labelLg().getWidth(alertToast.message);
            float targetW = Math.round(13.0F + 16.0F + 8.0F + textW + 14.0F);
            alertAnimatedW = alertAnimatedW <= 1.0F ? targetW : AetherisPalette.approach(alertAnimatedW, targetW, 15.0F, dt);
            float pillW = Math.round(alertAnimatedW);
            float pulseLift = (float) Math.sin(alertPulseAnim * Math.PI) * 2.5F;
            float x = Math.round(winW - margin - pillW + (1.0F - spring) * 52.0F);
            float y = Math.round(alertToast.animatedY - pulseLift);
            float midY = Math.round(y + pillH * 0.5F);

            AetherisPalette.drawAcrylicPanel(x, y, pillW, pillH, pillH * 0.5F,
                    VisualThemeModule.hudBgRgb(), VisualThemeModule.hudBgAlphaFactor() * ease, 0, 0.0F, 0.0F, 0.30F * ease, true);
            // Subtle progress bar fading along bottom edge of notification pill
            float lifeLeft = MathHelper.clamp(1.0F - (float) alertElapsed / (float) Math.max(1L, alertToast.durationMs), 0.0F, 1.0F);
            if (lifeLeft > 0.02F && pillW > pillH + 6.0F) {
                float trackW = pillW - pillH;
                RenderUtils.drawSmoothRoundedRect(x + pillH * 0.5F, y + pillH - 2.2F, trackW * lifeLeft, 1.4F, 0.7F,
                        AetherisPalette.rgba(AetherisPalette.primary(), 0.45F * ease));
            }
            drawToastIcon(x + 12.0F, midY, ToastVariant.INFO, AetherisPalette.rgba(AetherisPalette.primary(), ease));
            RenderUtils.drawString(AetherisPalette.labelLg(), x + 34.0F, midY, alertToast.message,
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE, ease), FontAlignment.LEFT, FontAlignment.CENTER);
        }

        if (showToggleRow) {
            float ease = AetherisPalette.fluentEase(toggleRowAnim) * themeAlpha;
            float spring = toggleExiting ? ease : (AetherisPalette.easeOutBackSoft(toggleRowAnim) * themeAlpha);
            float targetY = winH - margin - pillH;
            if (toggleRowAnimatedY < 0.0F) toggleRowAnimatedY = targetY + 14.0F;
            else toggleRowAnimatedY = AetherisPalette.approach(toggleRowAnimatedY, targetY, 14.0F, dt);

            float pulseLift = (float) Math.sin(togglePulseAnim * Math.PI) * 3.0F;
            float y = Math.round(toggleRowAnimatedY - pulseLift);
            float midY = Math.round(y + pillH * 0.5F);
            long lastToggleAge = now - recentModuleToggles.get(recentModuleToggles.size() - 1).timestampMs;
            float lifeLeft = MathHelper.clamp(1.0F - lastToggleAge / 1450.0F, 0.0F, 1.0F);

            if (recentModuleToggles.size() == 1) {
                // Single toggle: [Category Icon] KillAura enabled/disabled
                ToggleBatchItem item = recentModuleToggles.get(0);
                String msg = item.name + (item.enabled ? " enabled" : " disabled");
                float targetW = Math.round(13.0F + 16.0F + 8.0F + AetherisPalette.labelLg().getWidth(msg) + 14.0F);
                toggleAnimatedW = toggleAnimatedW <= 1.0F ? targetW : AetherisPalette.approach(toggleAnimatedW, targetW, 15.0F, dt);
                float pillW = Math.round(toggleAnimatedW);
                float x = Math.round(winW - margin - pillW + (1.0F - spring) * 52.0F);

                int fillRgb = VisualThemeModule.hudBgRgb();
                int iconRgb = item.enabled ? AetherisPalette.primary() : AetherisPalette.ON_SURFACE_VARIANT;
                AetherisPalette.drawAcrylicPanel(x, y, pillW, pillH, pillH * 0.5F,
                        fillRgb, VisualThemeModule.hudBgAlphaFactor() * ease, 0, 0.0F, 0.0F, 0.30F * ease, true);
                if (lifeLeft > 0.02F && pillW > pillH + 6.0F) {
                    RenderUtils.drawSmoothRoundedRect(x + pillH * 0.5F, y + pillH - 2.2F, (pillW - pillH) * lifeLeft, 1.4F, 0.7F,
                            AetherisPalette.rgba(iconRgb, 0.45F * ease));
                }
                drawCategoryMiniIcon(x + 19.0F, midY, item.category, AetherisPalette.rgba(iconRgb, ease));
                RenderUtils.drawString(AetherisPalette.labelLg(), x + 34.0F, midY, item.name,
                        AetherisPalette.rgba(item.enabled ? AetherisPalette.ON_SURFACE : AetherisPalette.ON_SURFACE_VARIANT, ease),
                        FontAlignment.LEFT, FontAlignment.CENTER);
                drawStateWord(AetherisPalette.labelLg(), x + 34.0F + AetherisPalette.labelLg().getWidth(item.name), midY,
                        item.enabled ? " enabled" : " disabled", item.enabled, ease);
            } else {
                // Multiple toggles grouped by (Category, enabled): [Category Icon] c/i/a enabled / disabled!
                java.util.LinkedHashMap<String, List<ToggleBatchItem>> grouped = new java.util.LinkedHashMap<>();
                for (ToggleBatchItem item : recentModuleToggles) {
                    String gKey = item.category.name() + "|" + (item.enabled ? "1" : "0");
                    grouped.computeIfAbsent(gKey, k -> new ArrayList<>()).add(item);
                }

                float padX = 13.0F;
                float groupGap = 11.0F;
                float contentW = padX * 2.0F;
                int gIdx = 0;
                for (List<ToggleBatchItem> items : grouped.values()) {
                    if (gIdx++ > 0) contentW += groupGap + 1.0F + groupGap;
                    contentW += 15.0F + 6.0F; // category icon + gap
                    int limit = Math.min(4, items.size());
                    for (int k = 0; k < limit; k++) {
                        contentW += AetherisPalette.labelLg().getWidth(String.valueOf(items.get(k).initial));
                        if (k + 1 < limit) contentW += AetherisPalette.labelSm().getWidth("/") + 2.0F;
                    }
                    String stateWord = items.get(0).enabled ? " enabled" : " disabled";
                    contentW += AetherisPalette.labelSm().getWidth(stateWord);
                }

                float targetW = Math.round(Math.max(92.0F, contentW));
                toggleAnimatedW = toggleAnimatedW <= 1.0F ? targetW : AetherisPalette.approach(toggleAnimatedW, targetW, 15.0F, dt);
                float pillW = Math.round(toggleAnimatedW);
                float x = Math.round(winW - margin - pillW + (1.0F - spring) * 52.0F);

                AetherisPalette.drawAcrylicPanel(x, y, pillW, pillH, pillH * 0.5F,
                        VisualThemeModule.hudBgRgb(), VisualThemeModule.hudBgAlphaFactor() * ease, 0, 0.0F, 0.0F, 0.30F * ease, true);
                if (lifeLeft > 0.02F && pillW > pillH + 6.0F) {
                    RenderUtils.drawSmoothRoundedRect(x + pillH * 0.5F, y + pillH - 2.2F, (pillW - pillH) * lifeLeft, 1.4F, 0.7F,
                            AetherisPalette.rgba(AetherisPalette.primary(), 0.45F * ease));
                }

                float cx = x + padX;
                gIdx = 0;
                for (List<ToggleBatchItem> items : grouped.values()) {
                    if (gIdx++ > 0) {
                        cx += groupGap;
                        drawVerticalDivider(cx, midY, 12.0F, ease);
                        cx += 1.0F + groupGap;
                    }
                    boolean isOn = items.get(0).enabled;
                    drawCategoryMiniIcon(cx + 7.5F, midY, items.get(0).category,
                            AetherisPalette.rgba(isOn ? AetherisPalette.primary() : AetherisPalette.ON_SURFACE_VARIANT, ease));
                    cx += 15.0F + 6.0F;

                    int limit = Math.min(4, items.size());
                    for (int k = 0; k < limit; k++) {
                        String letter = String.valueOf(items.get(k).initial);
                        int col = AetherisPalette.rgba(isOn ? AetherisPalette.ON_SURFACE : AetherisPalette.ON_SURFACE_VARIANT,
                                (isOn ? 0.98F : 0.72F) * ease);
                        RenderUtils.drawString(AetherisPalette.labelLg(), cx, midY, letter, col,
                                FontAlignment.LEFT, FontAlignment.CENTER);
                        cx += AetherisPalette.labelLg().getWidth(letter);
                        if (k + 1 < limit) {
                            cx += 1.0F;
                            RenderUtils.drawString(AetherisPalette.labelSm(), cx, midY, "/",
                                    AetherisPalette.rgba(AetherisPalette.primary(), 0.68F * ease),
                                    FontAlignment.LEFT, FontAlignment.CENTER);
                            cx += AetherisPalette.labelSm().getWidth("/") + 1.0F;
                        }
                    }
                    String stateWord = isOn ? " enabled" : " disabled";
                    cx += drawStateWord(AetherisPalette.labelSm(), cx, midY, stateWord, isOn, ease);
                }
            }
        }
    }

    /**
     * Draws the enabled/disabled word: "enabled" flows through the live smoke-bar gradient (deep -> mid -> crest),
     * "disabled" stays muted grey so grouped one-line notifications are instantly distinguishable.
     */
    private static float drawStateWord(org.newdawn.slick.opengl.font.TrueTypeFont font, float x, float midY,
                                       String word, boolean on, float alpha) {
        if (!on) {
            RenderUtils.drawString(font, x, midY, word,
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.72F * alpha),
                    FontAlignment.LEFT, FontAlignment.CENTER);
            return font.getWidth(word);
        }
        int base = AetherisPalette.primary() & 0x00FFFFFF;
        float[] hsb = java.awt.Color.RGBtoHSB((base >> 16) & 0xFF, (base >> 8) & 0xFF, base & 0xFF, null);
        float sat = VisualThemeModule.smokeSaturationFactor();
        float spd = VisualThemeModule.smokeSpeedFactor();
        int a = java.awt.Color.HSBtoRGB((hsb[0] + 0.025F) % 1.0F, MathHelper.clamp(0.64F * sat, 0.0F, 1.0F), 0.46F) & 0x00FFFFFF;
        int b = java.awt.Color.HSBtoRGB(hsb[0], MathHelper.clamp(0.50F * sat, 0.0F, 1.0F), 0.84F) & 0x00FFFFFF;
        int c = java.awt.Color.HSBtoRGB((hsb[0] - 0.045F + 1.0F) % 1.0F, MathHelper.clamp(0.14F * sat, 0.0F, 1.0F), 1.0F) & 0x00FFFFFF;
        int aBright = AetherisPalette.lerpRgba(a, b, 0.55F, 1.0F) & 0x00FFFFFF;
        float time = (System.nanoTime() % 3_600_000_000_000L) / 1_000_000_000.0F * spd;
        float cx = x;
        for (int i = 0; i < word.length(); i++) {
            String ch = String.valueOf(word.charAt(i));
            float u = 0.5F + 0.5F * (float) Math.sin(time * 1.8F - i * 0.5F);
            int col = u < 0.5F
                    ? AetherisPalette.lerpRgba(aBright, b, u * 2.0F, 1.0F)
                    : AetherisPalette.lerpRgba(b, c, (u - 0.5F) * 2.0F, 1.0F);
            RenderUtils.drawString(font, cx, midY, ch, AetherisPalette.rgba(col & 0x00FFFFFF, 0.97F * alpha),
                    FontAlignment.LEFT, FontAlignment.CENTER);
            cx += font.getWidth(ch);
        }
        return cx - x;
    }

    private static void drawCategoryMiniIcon(float cx, float cy, Category category, int color) {
        if (category == null) category = Category.MISC;
        if (AetherisMaterialIcons.draw(AetherisMaterialIcons.categoryIcon(category), cx, cy, 14.0F, color)) {
            return;
        }
        switch (category) {
            case COMBAT -> {
                // Crosshair target
                AetherisPalette.drawCircleOutline(cx, cy, 4.8F, 1.2F, color);
                RenderUtils.drawRect(cx - 6.8F, cy - 0.5F, 3.0F, 1.0F, color);
                RenderUtils.drawRect(cx + 3.8F, cy - 0.5F, 3.0F, 1.0F, color);
                RenderUtils.drawRect(cx - 0.5F, cy - 6.8F, 1.0F, 3.0F, color);
                RenderUtils.drawRect(cx - 0.5F, cy + 3.8F, 1.0F, 3.0F, color);
            }
            case ITEM -> {
                // Crisp chest / inventory satchel icon (e.g. ChestStealer / InvManager / AutoArmor)
                RenderUtils.drawSmoothRoundedOutline(cx - 5.5F, cy - 4.0F, 11.0F, 8.5F, 2.0F, 1.2F, color);
                RenderUtils.drawRect(cx - 5.5F, cy - 0.6F, 11.0F, 1.1F, color);
                RenderUtils.drawSmoothRoundedRect(cx - 1.4F, cy - 1.6F, 2.8F, 3.2F, 0.8F, color);
            }
            case MOVEMENT -> {
                // Forward velocity chevrons
                AetherisPalette.drawVectorStroke(new float[]{cx - 4.5F, cy - 4.0F, cx - 0.5F, cy, cx - 4.5F, cy + 4.0F}, false, 1.3F, color);
                AetherisPalette.drawVectorStroke(new float[]{cx + 0.5F, cy - 4.0F, cx + 4.5F, cy, cx + 0.5F, cy + 4.0F}, false, 1.3F, color);
            }
            case PLAYER -> {
                // Minimal user silhouette
                AetherisPalette.drawCircleOutline(cx, cy - 2.6F, 2.4F, 1.2F, color);
                AetherisPalette.drawVectorStroke(new float[]{cx - 4.8F, cy + 4.6F, cx - 3.6F, cy + 1.6F, cx + 3.6F, cy + 1.6F, cx + 4.8F, cy + 4.6F}, false, 1.2F, color);
            }
            case RENDER, WORLD_RENDER -> {
                // Eye outline + pupil
                AetherisPalette.drawVectorStroke(new float[]{cx - 6.0F, cy, cx - 2.5F, cy - 3.6F, cx + 2.5F, cy - 3.6F, cx + 6.0F, cy, cx + 2.5F, cy + 3.6F, cx - 2.5F, cy + 3.6F}, true, 1.2F, color);
                RenderUtils.drawSmoothRoundedRect(cx - 1.5F, cy - 1.5F, 3.0F, 3.0F, 1.5F, color);
            }
            default -> {
                // Diamond spark
                AetherisPalette.drawVectorStroke(new float[]{cx, cy - 5.2F, cx + 5.2F, cy, cx, cy + 5.2F, cx - 5.2F, cy}, true, 1.2F, color);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Crisp Custom Vector Icons matching HTML Material Symbols / SVGs
    // -------------------------------------------------------------------------
    private void drawVerticalDivider(float x, float midY, float h, float alpha) {
        RenderUtils.drawRect(x, midY - h * 0.5F, 1.0F, h,
                AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.42F * alpha));
    }

    private void drawPotionFlaskIcon(float x, float y, int rgb, float alpha) {
        int stroke = AetherisPalette.rgba(rgb, 0.95F * alpha);
        int liquid = AetherisPalette.rgba(rgb, 0.45F * alpha);
        // Liquid fill in lower flask
        RenderUtils.drawSmoothRoundedRect(x + 3.0F, y + 8.0F, 9.0F, 5.5F, 2.5F, liquid);
        // Neck & rim
        RenderUtils.drawRect(x + 5.0F, y + 1.0F, 5.0F, 1.4F, stroke);
        AetherisPalette.drawVectorStroke(new float[]{
                x + 6.0F, y + 2.0F,
                x + 6.0F, y + 5.0F,
                x + 2.5F, y + 10.5F,
                x + 3.8F, y + 13.8F,
                x + 11.2F, y + 13.8F,
                x + 12.5F, y + 10.5F,
                x + 9.0F, y + 5.0F,
                x + 9.0F, y + 2.0F
        }, false, 1.3F, stroke);
    }

    private void drawArmorPieceIcon(float x, float y, int piece, int rgb, float alpha) {
        int stroke = AetherisPalette.rgba(rgb, 0.92F * alpha);
        int fill = AetherisPalette.rgba(rgb, 0.18F * alpha);
        switch (piece) {
            case 0 -> { // Helmet
                RenderUtils.drawSmoothRoundedRect(x + 2.0F, y + 2.0F, 11.0F, 10.0F, 4.5F, fill);
                AetherisPalette.drawVectorStroke(new float[]{
                        x + 2.0F, y + 12.0F, x + 2.0F, y + 6.0F, x + 4.5F, y + 2.5F,
                        x + 10.5F, y + 2.5F, x + 13.0F, y + 6.0F, x + 13.0F, y + 12.0F,
                        x + 10.0F, y + 12.0F, x + 10.0F, y + 9.0F, x + 5.0F, y + 9.0F,
                        x + 5.0F, y + 12.0F
                }, true, 1.25F, stroke);
            }
            case 1 -> { // Chestplate
                RenderUtils.drawSmoothRoundedRect(x + 3.5F, y + 3.0F, 8.0F, 10.0F, 2.0F, fill);
                AetherisPalette.drawVectorStroke(new float[]{
                        x + 4.0F, y + 2.0F, x + 1.5F, y + 4.0F, x + 1.5F, y + 7.5F,
                        x + 3.8F, y + 8.2F, x + 3.8F, y + 13.0F, x + 11.2F, y + 13.0F,
                        x + 11.2F, y + 8.2F, x + 13.5F, y + 7.5F, x + 13.5F, y + 4.0F,
                        x + 11.0F, y + 2.0F, x + 9.2F, y + 3.6F, x + 5.8F, y + 3.6F
                }, true, 1.25F, stroke);
            }
            case 2 -> { // Leggings
                RenderUtils.drawSmoothRoundedRect(x + 3.5F, y + 2.5F, 8.0F, 10.5F, 1.5F, fill);
                AetherisPalette.drawVectorStroke(new float[]{
                        x + 3.2F, y + 2.0F, x + 11.8F, y + 2.0F, x + 11.2F, y + 13.2F,
                        x + 8.6F, y + 13.2F, x + 7.5F, y + 7.5F, x + 6.4F, y + 13.2F,
                        x + 3.8F, y + 13.2F
                }, true, 1.25F, stroke);
            }
            default -> { // Boots
                RenderUtils.drawSmoothRoundedRect(x + 2.0F, y + 5.0F, 4.5F, 8.0F, 1.2F, fill);
                RenderUtils.drawSmoothRoundedRect(x + 8.5F, y + 5.0F, 4.5F, 8.0F, 1.2F, fill);
                AetherisPalette.drawVectorStroke(new float[]{
                        x + 2.2F, y + 4.5F, x + 5.8F, y + 4.5F, x + 5.8F, y + 10.0F,
                        x + 6.8F, y + 10.8F, x + 6.8F, y + 13.2F, x + 2.2F, y + 13.2F
                }, true, 1.25F, stroke);
                AetherisPalette.drawVectorStroke(new float[]{
                        x + 9.2F, y + 4.5F, x + 12.8F, y + 4.5F, x + 12.8F, y + 13.2F,
                        x + 8.2F, y + 13.2F, x + 8.2F, y + 10.8F, x + 9.2F, y + 10.0F
                }, true, 1.25F, stroke);
            }
        }
    }

    private void drawToastIcon(float x, float midY, ToastVariant variant, int color) {
        float cx = x + 6.5F;
        String iconName = switch (variant) {
            case ENABLED -> "toast_enabled";
            case DISABLED -> "toast_disabled";
            default -> "toast_info";
        };
        if (AetherisMaterialIcons.draw(iconName, cx, midY, 14.5F, color)) {
            return;
        }
        switch (variant) {
            case ENABLED -> {
                AetherisPalette.drawCircleOutline(cx, midY, 6.2F, 1.25F, color);
                AetherisPalette.drawVectorStroke(new float[]{
                        cx - 2.8F, midY + 0.2F,
                        cx - 0.6F, midY + 2.4F,
                        cx + 3.1F, midY - 2.2F
                }, false, 1.4F, color);
            }
            case DISABLED -> {
                AetherisPalette.drawCircleOutline(cx, midY, 6.2F, 1.25F, color);
                RenderUtils.drawRect(cx - 3.0F, midY - 0.7F, 6.0F, 1.4F, color);
            }
            default -> {
                // Tune slider lines
                RenderUtils.drawRect(cx - 5.0F, midY - 3.2F, 10.0F, 1.2F, color);
                RenderUtils.drawRect(cx - 5.0F, midY + 2.0F, 10.0F, 1.2F, color);
                RenderUtils.drawSmoothRoundedRect(cx + 0.5F, midY - 4.7F, 3.2F, 4.2F, 1.5F, color);
                RenderUtils.drawSmoothRoundedRect(cx - 3.5F, midY + 0.5F, 3.2F, 4.2F, 1.5F, color);
            }
        }
    }

    private int resolvePingMs() {
        if (client.player == null || client.getNetworkHandler() == null) return 0;
        PlayerListEntry entry = client.getNetworkHandler().getPlayerListEntry(client.player.getUuid());
        return entry != null ? Math.max(0, entry.getLatency()) : 0;
    }

    private static String formatTicks(int ticks) {
        int totalSec = Math.max(0, ticks / 20);
        int mins = totalSec / 60;
        int secs = totalSec % 60;
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    private static String toRoman(int num) {
        return switch (num) {
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> String.valueOf(num);
        };
    }
}
