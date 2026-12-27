package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.profile.Profile;
import io.github.sst.remake.data.setting.DropdownSetting;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.gui.screen.holder.ClickGuiHolder;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.setting.Setting;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ButtonSetting;
import io.github.sst.remake.setting.impl.ColorSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.setting.impl.SubModuleSetting;
import io.github.sst.remake.setting.impl.TextInputSetting;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.client.BindUtils;
import io.github.sst.remake.util.client.ClientVisualTheme;
import io.github.sst.remake.util.porting.CoreRenderer;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.shader.ShaderUtils;
import io.github.sst.remake.util.system.io.audio.SoundUtils;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Full Win11 Fluent Acrylic ClickGUI strictly matching aetheris_cs2_mod_menu.html,
 * equipped with a complete frame-rate-independent animation system:
 * - Open / Close spring scale + backdrop blur ramp
 * - Sliding active category pill + cross-sliding header title + staggered card cascade
 * - Animated expanding pill search bar with focus halo, caret, clear button & live filtering
 * - Animated glass switches, sliding segmented mode capsules, fluent thumb-scaling sliders
 * - Animated Win11 Acrylic Color Picker popover (6 exact presets + Hue & Opacity sliders)
 * - Profiles & Visual Theme switcher tab + instant one-click Jello <-> Aetheris switch
 */
public class AetherisClickGuiScreen extends Screen implements IMinecraft {
    private static final class NavTab {
        final String key;
        final String label;
        final Category category; // null for Config tab
        float hoverAnim;
        float selectAnim;
        float x, y, w, h;

        NavTab(String key, String label, Category category) {
            this.key = key;
            this.label = label;
            this.category = category;
        }
    }

    private static final class HitBox {
        final float x, y, w, h;
        final Runnable onClick;
        final Object dragTarget; // SliderSetting or special string ("picker_hue", "picker_alpha")
        final float dragX, dragW;

        HitBox(float x, float y, float w, float h, Runnable onClick) {
            this(x, y, w, h, onClick, null, 0.0F, 0.0F);
        }

        HitBox(float x, float y, float w, float h, Runnable onClick, Object dragTarget, float dragX, float dragW) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.onClick = onClick;
            this.dragTarget = dragTarget;
            this.dragX = dragX;
            this.dragW = dragW;
        }

        boolean contains(float mx, float my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final List<NavTab> navTabs = new ArrayList<>();
    private int gameplayGroupCount = 0;
    private int activeTabIndex = 0;

    // Master open/close & transition animations
    private final long openNs = System.nanoTime();
    private long lastFrameNs = 0L;
    private float openProgress = 0.0F;
    private boolean closing = false;
    private float panelTransition = 0.0F;
    private float activePillY = -1.0F;
    private float activePillH = 14.0F;
    private float activeTabBgY = -1.0F;
    private float railTravelGlow = 0.0F;
    private float paletteTileX = -1.0F;
    private float paletteTileY = -1.0F;
    private float paletteBloomAnim = 0.0F;
    private float cornerGhostSettle = 0.0F;
    private CharacterStandeeManager.Character lastStandeeCharacter = null;
    private float standeeSwapAnim = 1.0F;
    private final String brandChibiClipKey;

    // Search bar state & animations
    private String searchQuery = "";
    private boolean searchFocused = false;
    private float searchFocusAnim = 0.0F;
    private float emptyStateAnim = 0.0F;
    private float savePulseAnim = 0.0F;
    private float themeBtnHover = 0.0F;
    private float saveBtnHover = 0.0F;
    private float caretBlinkTime = 0.0F;

    // Smooth scrolling
    private float scrollY = 0.0F;
    private float targetScrollY = 0.0F;
    private float maxScrollY = 0.0F;

    // Per-control animation state caches
    private final Map<Object, Float> toggleAnims = new HashMap<>();
    private final Map<Object, Float> sliderAnims = new HashMap<>();
    private final Map<Object, Float> sliderHoverAnims = new HashMap<>();
    private final Map<Object, Float> sliderPluckAnims = new HashMap<>();
    private final Map<Object, float[]> modeCapsulePos = new HashMap<>();
    private final Map<Object, Float> modeCapsuleGlow = new HashMap<>();
    private final Map<Module, Float> cardOpacityAnims = new HashMap<>();
    private final Map<Module, Float> cardHoverAnims = new HashMap<>();
    // Persisted across GUI re-opens so reopening restores category tab, search query, scroll position and folded groups
    private static final Map<String, Boolean> collapsedGroups = new HashMap<>();
    private static final Map<String, Float> groupExpandAnims = new HashMap<>();
    private static int savedTabIndex = 0;
    private static float savedScrollY = 0.0F;
    private static String savedSearchQuery = "";

    // Interactive state
    private final List<HitBox> contentHitBoxes = new ArrayList<>();
    private final List<HitBox> chromeHitBoxes = new ArrayList<>();
    private final List<HitBox> popoverHitBoxes = new ArrayList<>();
    private Object draggingSlider = null;
    private float dragTrackX = 0.0F;
    private float dragTrackW = 1.0F;
    private float lastCameraDragX = 0.0F;
    private float lastCameraDragY = 0.0F;
    private Module bindingModule = null;
    private TextInputSetting editingTextSetting = null;

    // Color Picker Popover state & animation
    private ColorSetting activeColorSetting = null;
    private String activeColorLabel = "";
    private float popoverAnchorX = 0.0F;
    private float popoverAnchorY = 0.0F;
    private float popoverAnim = 0.0F;
    private float pickerHue = 210.0F;
    private float pickerAlpha = 0.90F;
    private boolean pickerClosing = false;

    // Cached layout bounds
    private float shellX, shellY, shellW, shellH;
    private float contentX, contentY, contentW, contentH;
    private float searchBoxX, searchBoxY, searchBoxW, searchBoxH;
    private float popoverX, popoverY, popoverW, popoverH;

    public AetherisClickGuiScreen() {
        super("AetherisClickGui");
        this.brandChibiClipKey = (Client.INSTANCE.hudProcessor != null)
                ? Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland.pickRandomSingleChibiKey()
                : "chibi/standby_0";
        rebuildTabs();
        activeTabIndex = MathHelper.clamp(savedTabIndex, 0, Math.max(0, navTabs.size() - 1));
        searchQuery = savedSearchQuery == null ? "" : savedSearchQuery;
        searchFocusAnim = searchQuery.isEmpty() ? 0.0F : 1.0F;
        scrollY = savedScrollY;
        targetScrollY = savedScrollY;
        ShaderUtils.applyBlurShader();
        ShaderUtils.setShaderRadiusRounded(0.0F);
    }

    private void rebuildTabs() {
        navTabs.clear();
        // Group 1 (Gameplay): Combat, Movement, Render, Player (merged with Item), Misc (merged with World)
        Category[] gameplayOrder = {
                Category.COMBAT, Category.MOVEMENT, Category.RENDER, Category.PLAYER, Category.MISC
        };
        for (Category cat : gameplayOrder) {
            if (Client.INSTANCE.moduleManager != null
                    && (!Client.INSTANCE.moduleManager.getModulesByCategory(cat).isEmpty()
                    || (cat == Category.PLAYER && !Client.INSTANCE.moduleManager.getModulesByCategory(Category.ITEM).isEmpty())
                    || (cat == Category.MISC && !Client.INSTANCE.moduleManager.getModulesByCategory(Category.WORLD).isEmpty()))) {
                navTabs.add(new NavTab(cat.name().toLowerCase(Locale.ROOT), cat.toString(), cat));
            }
        }
        gameplayGroupCount = navTabs.size();

        // Group 2 (Atmosphere, UI & Studio): World Render, Gui, Config, Music, Record
        Category[] studioOrder = {Category.WORLD_RENDER, Category.GUI};
        for (Category cat : studioOrder) {
            if (Client.INSTANCE.moduleManager != null
                    && !Client.INSTANCE.moduleManager.getModulesByCategory(cat).isEmpty()) {
                navTabs.add(new NavTab(cat.name().toLowerCase(Locale.ROOT), cat.toString(), cat));
            }
        }
        navTabs.add(new NavTab("config", "Config", null));
        navTabs.add(new NavTab("music", "Music", null));
        navTabs.add(new NavTab("record", "Record", null));
        activeTabIndex = MathHelper.clamp(activeTabIndex, 0, Math.max(0, navTabs.size() - 1));
    }

    public List<String> getTabKeysForTest() {
        List<String> keys = new ArrayList<>(navTabs.size());
        for (NavTab t : navTabs) keys.add(t.key);
        return keys;
    }

    public int getGameplayGroupCountForTest() {
        return gameplayGroupCount;
    }

    public boolean selectTabByKey(String key) {
        if (key == null) return false;
        for (int i = 0; i < navTabs.size(); i++) {
            if (key.equalsIgnoreCase(navTabs.get(i).key)) {
                selectCategoryByIndex(i);
                return true;
            }
        }
        return false;
    }

    public void selectCategoryByIndex(int index) {
        int clamped = MathHelper.clamp(index, 0, Math.max(0, navTabs.size() - 1));
        boolean clearedSearch = !searchQuery.isEmpty();
        if (clearedSearch) {
            searchQuery = "";
            savedSearchQuery = "";
            searchFocused = false;
        }
        if (clamped != activeTabIndex || clearedSearch) {
            activeTabIndex = clamped;
            panelTransition = 0.0F;
            railTravelGlow = 1.0F;
            scrollY = 0.0F;
            targetScrollY = 0.0F;
            savedTabIndex = activeTabIndex;
            savedScrollY = 0.0F;
            closeColorPicker();
            editingTextSetting = null;
            SoundUtils.play("clicksound");
        }
    }

    public void setSearchQueryForTest(String query) {
        this.searchQuery = query == null ? "" : query;
        savedSearchQuery = this.searchQuery;
        this.searchFocused = !this.searchQuery.isEmpty();
        this.scrollY = 0.0F;
        this.targetScrollY = 0.0F;
        savedScrollY = 0.0F;
    }

    public String getSearchQueryForTest() {
        return this.searchQuery;
    }

    public void setScrollYForTest(float y) {
        this.scrollY = Math.max(0.0F, y);
        this.targetScrollY = this.scrollY;
        savedScrollY = this.targetScrollY;
    }

    public float getScrollYForTest() {
        return this.targetScrollY;
    }

    public void pluckSliderForShowcase(SliderSetting slider) {
        if (slider != null) {
            sliderPluckAnims.put(slider, 1.0F);
        }
    }

    public void requestClose() {
        if (!closing) {
            closing = true;
            savedTabIndex = activeTabIndex;
            savedScrollY = targetScrollY;
            savedSearchQuery = searchQuery == null ? "" : searchQuery;
            CoreRenderer.requestWorldPreviewCapture = false;
            searchFocused = false;
            bindingModule = null;
            editingTextSetting = null;
            closeColorPicker();
        }
    }

    public boolean isClosing() {
        return closing;
    }

    public float getOpenProgress() {
        return openProgress;
    }

    public String getActiveCategoryLabel() {
        return navTabs.isEmpty() ? "Combat" : navTabs.get(activeTabIndex).label;
    }

    private void openColorPicker(ColorSetting setting, float anchorX, float anchorY) {
        this.activeColorSetting = setting;
        this.activeColorLabel = setting.name;
        this.popoverAnchorX = anchorX;
        this.popoverAnchorY = anchorY;
        this.pickerClosing = false;

        int argb = setting.value;
        int a = (argb >>> 24) & 0xFF;
        this.pickerAlpha = a == 0 ? 1.0F : MathHelper.clamp(a / 255.0F, 0.10F, 1.0F);
        float[] hsb = Color.RGBtoHSB((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, null);
        this.pickerHue = hsb[0] * 360.0F;
    }

    private void closeColorPicker() {
        if (activeColorSetting != null) {
            pickerClosing = true;
        }
    }

    @Override
    public void updatePanelDimensions(int mouseX, int mouseY) {
        super.updatePanelDimensions(mouseX, mouseY);
        if ("wr_camera".equals(draggingSlider)) {
            float dx = mouseX - lastCameraDragX;
            float dy = mouseY - lastCameraDragY;
            lastCameraDragX = mouseX;
            lastCameraDragY = mouseY;
            AetherisWorldRenderPanel.handleCameraLookDrag(dx, dy);
        } else if (draggingSlider != null) {
            updateDraggingSlider(mouseX);
        }
    }

    @Override
    public void onScroll(float scroll) {
        if (closing) return;
        targetScrollY = MathHelper.clamp(targetScrollY - scroll * 42.0F, 0.0F, Math.max(0.0F, maxScrollY));
    }

    @Override
    public boolean onMouseDown(int mouseX, int mouseY, int mouseButton) {
        if (closing) return true;
        if (mouseButton != 0 && mouseButton != 1) return super.onMouseDown(mouseX, mouseY, mouseButton);

        // Cancel keybind listening on mouse click
        if (bindingModule != null) {
            bindingModule = null;
            return true;
        }

        // 1) Color picker popover has top priority when open
        if (activeColorSetting != null && !pickerClosing && popoverAnim > 0.15F) {
            if (mouseX >= popoverX && mouseX <= popoverX + popoverW && mouseY >= popoverY && mouseY <= popoverY + popoverH) {
                for (HitBox hb : popoverHitBoxes) {
                    if (hb.contains(mouseX, mouseY)) {
                        if (hb.dragTarget != null) {
                            draggingSlider = hb.dragTarget;
                            dragTrackX = hb.dragX;
                            dragTrackW = hb.dragW;
                            updateDraggingSlider(mouseX);
                        } else if (hb.onClick != null) {
                            hb.onClick.run();
                        }
                        return true;
                    }
                }
                return true;
            } else {
                closeColorPicker();
            }
        }

        // 2) Search box focus / click
        if (mouseX >= searchBoxX && mouseX <= searchBoxX + searchBoxW && mouseY >= searchBoxY && mouseY <= searchBoxY + searchBoxH) {
            // Clear 'x' button at right end when query non-empty
            if (!searchQuery.isEmpty() && mouseX >= searchBoxX + searchBoxW - 26.0F) {
                searchQuery = "";
                savedSearchQuery = "";
                scrollY = 0.0F;
                targetScrollY = 0.0F;
                savedScrollY = 0.0F;
                SoundUtils.play("clicksound");
                return true;
            }
            searchFocused = true;
            editingTextSetting = null;
            return true;
        } else {
            searchFocused = false;
        }

        // 3) Chrome (tabs, save button, theme switch)
        for (HitBox hb : chromeHitBoxes) {
            if (hb.contains(mouseX, mouseY)) {
                editingTextSetting = null;
                if (hb.onClick != null) hb.onClick.run();
                return true;
            }
        }

        // 4) Scrollable module card content (only inside clip viewport)
        if (mouseX >= contentX && mouseX <= contentX + contentW && mouseY >= contentY && mouseY <= contentY + contentH) {
            for (int i = contentHitBoxes.size() - 1; i >= 0; i--) {
                HitBox hb = contentHitBoxes.get(i);
                if (hb.contains(mouseX, mouseY)) {
                    if (hb.dragTarget != null) {
                        draggingSlider = hb.dragTarget;
                        dragTrackX = hb.dragX;
                        dragTrackW = hb.dragW;
                        lastCameraDragX = mouseX;
                        lastCameraDragY = mouseY;
                        editingTextSetting = null;
                        if (!"wr_camera".equals(draggingSlider)) {
                            updateDraggingSlider(mouseX);
                        }
                    } else if (hb.onClick != null) {
                        hb.onClick.run();
                    }
                    return true;
                }
            }
        }

        editingTextSetting = null;
        return true;
    }

    @Override
    public void onMouseRelease(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && draggingSlider != null) {
            draggingSlider = null;
        }
        super.onMouseRelease(mouseX, mouseY, mouseButton);
    }

    private void updateDraggingSlider(float mouseX) {
        float ratio = MathHelper.clamp((mouseX - dragTrackX) / Math.max(1.0F, dragTrackW), 0.0F, 1.0F);
        if (draggingSlider instanceof SliderSetting slider) {
            float raw = slider.min + ratio * (slider.max - slider.min);
            float step = Math.max(0.0001F, slider.increment);
            float snapped = Math.round((raw - slider.min) / step) * step + slider.min;
            snapped = MathHelper.clamp(snapped, slider.min, slider.max);
            if (Math.abs(snapped - slider.value) > 1.0E-5F) {
                sliderPluckAnims.put(slider, 1.0F);
            }
            slider.setValue(snapped);
        } else if ("picker_hue".equals(draggingSlider) && activeColorSetting != null) {
            pickerHue = ratio * 360.0F;
            applyPickerColor();
        } else if ("picker_alpha".equals(draggingSlider) && activeColorSetting != null) {
            pickerAlpha = 0.10F + ratio * 0.90F;
            applyPickerColor();
        } else if (draggingSlider instanceof String s && s.startsWith("music_")) {
            AetherisMusicPanel.handleDrag(s, ratio);
        } else if (draggingSlider instanceof String s && s.startsWith("rec_")) {
            AetherisRecordPanel.handleDrag(s, ratio);
        } else if (draggingSlider instanceof String s && s.startsWith("wr_")) {
            AetherisWorldRenderPanel.handleDrag(s, ratio);
        }
    }

    private void applyPickerColor() {
        if (activeColorSetting == null) return;
        int rgb = Color.HSBtoRGB(pickerHue / 360.0F, 0.34F, 0.78F) & 0x00FFFFFF;
        int a = MathHelper.clamp(Math.round(pickerAlpha * 255.0F), 25, 255);
        activeColorSetting.setValue((a << 24) | rgb);
    }

    @Override
    public void keyPressed(int keyCode) {
        if (AetherisRecordPanel.handleKeyPressed(keyCode)) {
            return;
        }
        if (bindingModule != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_DELETE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                bindingModule.setKeycode(0);
            } else {
                bindingModule.setKeycode(keyCode);
            }
            if (Client.INSTANCE.hudProcessor != null) {
                String k = bindingModule.keycode == 0 ? "Unbound" : BindUtils.getKeyName(bindingModule.keycode);
                Client.INSTANCE.hudProcessor.aetherisHud.pushToast(
                        bindingModule.name + " bind -> " + k, AetherisHudRenderer.ToastVariant.INFO);
            }
            bindingModule = null;
            return;
        }

        if (editingTextSetting != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER) {
                editingTextSetting = null;
            } else if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                String v = editingTextSetting.value == null ? "" : editingTextSetting.value;
                if (!v.isEmpty()) editingTextSetting.setValue(v.substring(0, v.length() - 1));
            }
            return;
        }

        if (searchFocused) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                if (!searchQuery.isEmpty()) {
                    searchQuery = "";
                    savedSearchQuery = "";
                    scrollY = 0.0F;
                    targetScrollY = 0.0F;
                    savedScrollY = 0.0F;
                } else {
                    searchFocused = false;
                }
                return;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !searchQuery.isEmpty()) {
                searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                savedSearchQuery = searchQuery;
                scrollY = 0.0F;
                targetScrollY = 0.0F;
                savedScrollY = 0.0F;
                return;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER) {
                NavTab curTab = navTabs.isEmpty() ? null : navTabs.get(activeTabIndex);
                if (curTab != null && "music".equals(curTab.key) && !searchQuery.isBlank()) {
                    AetherisMusicPanel.onSearchSubmit(searchQuery);
                }
                searchFocused = false;
                return;
            }
            return;
        }

        // Ctrl+F focuses search bar immediately!
        if (keyCode == GLFW.GLFW_KEY_F && (GLFW.glfwGetKey(client.getWindow().getHandle(), GLFW.GLFW_KEY_LEFT_CONTROL) == GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(client.getWindow().getHandle(), GLFW.GLFW_KEY_RIGHT_CONTROL) == GLFW.GLFW_PRESS)) {
            searchFocused = true;
            return;
        }

        int clickGuiKey = Client.INSTANCE.bindProcessor.getKeybindFor(ClickGuiHolder.class);
        if (keyCode == clickGuiKey && (openProgress < 0.35F || (System.nanoTime() - openNs) < 220_000_000L)) {
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == clickGuiKey) {
            if (activeColorSetting != null && !pickerClosing) {
                closeColorPicker();
            } else {
                requestClose();
            }
        }
    }

    @Override
    public void charTyped(char chr) {
        if (chr < 32 || chr == 127) return;
        if (editingTextSetting != null) {
            String v = editingTextSetting.value == null ? "" : editingTextSetting.value;
            if (v.length() < 48) {
                editingTextSetting.setValue(v + chr);
            }
            return;
        }
        if (searchFocused && searchQuery.length() < 32) {
            searchQuery += chr;
            savedSearchQuery = searchQuery;
            scrollY = 0.0F;
            targetScrollY = 0.0F;
            savedScrollY = 0.0F;
        }
    }

    @Override
    public void draw(float partialTicks) {
        long nowNs = System.nanoTime();
        float dt = lastFrameNs == 0L
                ? 0.016F
                : MathHelper.clamp((nowNs - lastFrameNs) / 1_000_000_000.0F, 0.001F, 0.08F);
        lastFrameNs = nowNs;
        caretBlinkTime += dt;

        // 1) Advance master open/close & UI animations
        float targetOpen = closing ? 0.0F : 1.0F;
        openProgress = AetherisPalette.approach(openProgress, targetOpen, closing ? 15.0F : 11.0F, dt);
        ShaderUtils.setShaderRadiusRounded(MathHelper.clamp(openProgress * 1.15F, 0.0F, 1.0F));

        if (closing && openProgress <= 0.015F) {
            CoreRenderer.requestWorldPreviewCapture = false;
            ShaderUtils.resetShader();
            client.setScreen(null);
            return;
        }
        NavTab curPreviewTab = navTabs.isEmpty() ? null : navTabs.get(activeTabIndex);
        CoreRenderer.requestWorldPreviewCapture = !closing
                && searchQuery.isEmpty()
                && curPreviewTab != null
                && "world_render".equals(curPreviewTab.key);

        panelTransition = AetherisPalette.approach(panelTransition, 1.0F, 9.5F, dt);
        searchFocusAnim = AetherisPalette.approach(searchFocusAnim, (searchFocused || !searchQuery.isEmpty()) ? 1.0F : 0.0F, 12.0F, dt);
        savePulseAnim = AetherisPalette.approach(savePulseAnim, 0.0F, 9.0F, dt);
        scrollY = AetherisPalette.approach(scrollY, targetScrollY, 14.0F, dt);

        if (activeColorSetting != null) {
            popoverAnim = AetherisPalette.approach(popoverAnim, pickerClosing ? 0.0F : 1.0F, 14.0F, dt);
            if (pickerClosing && popoverAnim <= 0.015F) {
                activeColorSetting = null;
                pickerClosing = false;
            }
        }

        float easeOpen = AetherisPalette.fluentEase(openProgress);
        float winW = Math.max(640.0F, client.getWindow().getWidth());
        float winH = Math.max(420.0F, client.getWindow().getHeight());
        int mx = getMouseX();
        int my = getMouseY();

        // Subtle dark acrylic backdrop scrim matching low-saturation palette
        RenderUtils.drawRoundedRect(0.0F, 0.0F, winW, winH,
                AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.24F * easeOpen));

        // Enlarged spacious shell geometry (up to 1060x640, breathing room on all monitors)
        shellW = Math.min(1060.0F, winW - 56.0F);
        shellH = Math.min(640.0F, winH - 56.0F);
        shellX = Math.round((winW - shellW) * 0.5F);
        shellY = Math.round((winH - shellH) * 0.5F);

        float scale = closing
                ? (0.93F + 0.07F * easeOpen)
                : (0.92F + 0.08F * AetherisPalette.easeOutBackSoft(openProgress));
        float offsetY = closing ? ((1.0F - easeOpen) * 14.0F) : ((1.0F - easeOpen) * 20.0F);
        if (!closing && openProgress > 0.992F) {
            scale = 1.0F;
            offsetY = 0.0F;
        }

        chromeHitBoxes.clear();
        contentHitBoxes.clear();
        popoverHitBoxes.clear();

        StateManager.pushMatrix();
        if (Math.abs(scale - 1.0F) > 0.0005F || Math.abs(offsetY) > 0.25F) {
            float pivX = shellX + shellW * 0.5F;
            float pivY = shellY + shellH * 0.5F;
            StateManager.translatef(pivX, pivY + offsetY, 0.0F);
            StateManager.scalef(scale, scale, 1.0F);
            StateManager.translatef(-pivX, -pivY, 0.0F);
        }

        // Main Smoked Obsidian Translucent Acrylic Window Shell (SDF AA corners + unified Moon shadow!)
        AetherisPalette.drawAcrylicPanel(shellX, shellY, shellW, shellH, AetherisPalette.RADIUS_MD,
                0x0E1115, 0.56F * easeOpen,
                0xFFFFFF, 0.065F * easeOpen,
                0.0F, 0.35F * easeOpen, true);

        cornerGhostSettle = AetherisPalette.approach(cornerGhostSettle, 1.0F, 7.2F, dt);
        paletteBloomAnim = AetherisPalette.approach(paletteBloomAnim, 0.0F, 6.5F, dt);

        float railW = 186.0F;
        float headerH = 62.0F;

        // Left Navigation Rail (#0E0E0F @ 24% + right border #43474B @ 30%)
        drawLeftRail(railW, mx, my, easeOpen, dt);

        // Right Main Pane Header (Category Title | Centered Pill Search | Save Pill)
        float mainX = shellX + railW;
        float mainW = shellW - railW;
        drawHeader(mainX, shellY, mainW, headerH, mx, my, easeOpen, dt);

        // Scrollable 2-Column Content Grid
        contentX = mainX;
        contentY = shellY + headerH;
        contentW = mainW;
        contentH = shellH - headerH;
        drawContentArea(mx, my, easeOpen, dt);

        StateManager.popMatrix();

        // Floating Color Picker Popover (drawn above shell so it never clips)
        if (activeColorSetting != null && popoverAnim > 0.01F) {
            drawColorPickerPopover(winW, winH, mx, my, easeOpen * popoverAnim, dt);
        }
    }

    // -------------------------------------------------------------------------
    // Left Navigation Rail
    // -------------------------------------------------------------------------
    private void drawLeftRail(float railW, int mx, int my, float alpha, float dt) {
        // Silky SDF-AA dark carbon sidebar (#080B0E @ 56% + crisp right hairline divider, ZERO binary stencil!)
        ScissorUtils.startScissorRect(shellX, shellY, railW, shellH);
        try {
            CoreRenderer.drawRoundedRectSDF(shellX, shellY, railW + AetherisPalette.RADIUS_MD, shellH,
                    AetherisPalette.RADIUS_MD, AetherisPalette.rgba(0x080B0E, 0.56F * alpha));
        } finally {
            ScissorUtils.restoreScissor();
        }
        RenderUtils.drawRect(shellX + railW - 1.0F, shellY + 1.0F, 1.0F, shellH - 2.0F,
                AetherisPalette.rgba(0xFFFFFF, 0.065F * alpha));

        // Brand Header (30x30 smoked carbon badge with random single-character Bocchi chibi GIF + "Jello")
        float pad = 12.0F;
        float brandX = shellX + pad + 6.0F;
        float brandY = shellY + pad + 3.0F;
        CharacterStandeeManager.StandeeAsset activeStandee = CharacterStandeeManager.INSTANCE.activeAsset();
        RenderUtils.drawSmoothRoundedRect(brandX, brandY, 30.0F, 30.0F, AetherisPalette.RADIUS_SM,
                AetherisPalette.rgba(0x0B0F14, 0.78F * alpha));
        if (Client.INSTANCE.hudProcessor != null) {
            RenderUtils.beginRoundedStencil(brandX, brandY, 30.0F, 30.0F, AetherisPalette.RADIUS_SM);
            try {
                Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland
                        .drawSingleChibiIcon(brandChibiClipKey, brandX + 15.0F, brandY + 15.0F, 28.0F, alpha);
            } finally {
                RenderUtils.endRoundedStencil();
            }
        } else {
            drawCubeBrandIcon(brandX + 15.0F, brandY + 15.0F, AetherisPalette.rgba(AetherisPalette.primary(), alpha));
        }

        RenderUtils.drawString(AetherisPalette.headlineMd(), brandX + 38.0F, brandY + 15.0F, "Jello",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        // Category Tab List split cleanly into Gameplay Group | Divider | Atmosphere & Studio Group
        float tabStartY = brandY + 40.0F;
        boolean hasStandee = activeStandee != null && activeStandee.activeBustFrame() != null;
        boolean hasDivider = gameplayGroupCount > 0 && gameplayGroupCount < navTabs.size();
        float dividerGap = hasDivider ? 13.0F : 0.0F;
        float bottomReserve = hasStandee ? 186.0F : 24.0F;
        float availTabH = Math.max(200.0F, shellH - (tabStartY - shellY) - bottomReserve - dividerGap);
        float tabGap = 3.0F;
        float tabH = Math.min(hasStandee ? 30.0F : 34.0F,
                Math.max(24.0F, (availTabH - tabGap * Math.max(0, navTabs.size() - 1)) / Math.max(1, navTabs.size())));
        float tabW = railW - pad * 2.0F;
        float targetTabY = tabStartY + activeTabIndex * (tabH + tabGap)
                + (hasDivider && activeTabIndex >= gameplayGroupCount ? dividerGap : 0.0F);
        float targetPillY = targetTabY + (tabH - 14.0F) * 0.5F;

        // Smooth Fluent sliding active-tab capsule + elastic Win11 worm indicator
        railTravelGlow = AetherisPalette.approach(railTravelGlow, 0.0F, 7.5F, dt);
        if (activeTabBgY < 0.0F) {
            activeTabBgY = targetTabY;
        } else {
            activeTabBgY = AetherisPalette.approach(activeTabBgY, targetTabY, 16.0F, dt);
        }
        float pillTravelDist = activePillY < 0.0F ? 0.0F : Math.abs(targetPillY - activePillY);
        float targetPillH = Math.min(tabH * 0.86F, 14.0F + pillTravelDist * 0.36F);
        activePillH = AetherisPalette.approach(activePillH, targetPillH, 18.0F, dt);
        if (activePillY < 0.0F) {
            activePillY = targetPillY;
        } else {
            activePillY = AetherisPalette.approach(activePillY, targetPillY, 16.5F, dt);
        }

        // Subtle horizontal divider separating Gameplay tabs from WorldRender / Gui / Config / Music / Record
        if (hasDivider) {
            float divY = tabStartY + gameplayGroupCount * (tabH + tabGap) - tabGap * 0.5F + dividerGap * 0.5F;
            RenderUtils.drawRect(shellX + pad + 8.0F, divY, tabW - 16.0F, 1.0F,
                    AetherisPalette.rgba(0xFFFFFF, 0.11F * alpha));
        }

        // First draw hover highlights for unselected tabs
        for (int i = 0; i < navTabs.size(); i++) {
            NavTab tab = navTabs.get(i);
            float tx = shellX + pad;
            float ty = tabStartY + i * (tabH + tabGap)
                    + (hasDivider && i >= gameplayGroupCount ? dividerGap : 0.0F);
            tab.x = tx;
            tab.y = ty;
            tab.w = tabW;
            tab.h = tabH;

            boolean selected = (i == activeTabIndex);
            boolean hovered = mx >= tx && mx <= tx + tabW && my >= ty && my <= ty + tabH;
            tab.hoverAnim = AetherisPalette.approach(tab.hoverAnim, hovered ? 1.0F : 0.0F, 14.0F, dt);
            tab.selectAnim = AetherisPalette.approach(tab.selectAnim, selected ? 1.0F : 0.0F, 14.0F, dt);

            float hoverBgAlpha = 0.54F * tab.hoverAnim * (1.0F - tab.selectAnim) * alpha;
            if (hoverBgAlpha > 0.01F) {
                RenderUtils.drawSmoothRoundedRect(tx, ty, tabW, tabH, AetherisPalette.RADIUS_SM,
                        AetherisPalette.rgba(0x161C23, hoverBgAlpha));
            }
        }

        // Single unified sliding active capsule gliding across the sidebar (deep smoked glass highlight)
        if (!navTabs.isEmpty()) {
            float tx = shellX + pad;
            int activeBg = AetherisPalette.lerpRgba(
                    0x131920,
                    AetherisPalette.primary(),
                    0.18F + 0.14F * railTravelGlow,
                    (0.78F + 0.10F * railTravelGlow) * alpha
            );
            RenderUtils.drawSmoothRoundedRect(tx, activeTabBgY, tabW, tabH, AetherisPalette.RADIUS_SM, activeBg);
        }

        // Tab icons & labels with subtle horizontal arrival nudge when selected
        for (int i = 0; i < navTabs.size(); i++) {
            NavTab tab = navTabs.get(i);
            float nudgeX = 4.0F * tab.selectAnim * (1.0F - AetherisPalette.fluentEase(panelTransition));
            int iconColor = AetherisPalette.lerpRgba(AetherisPalette.ON_SURFACE_VARIANT, AetherisPalette.primary(),
                    tab.selectAnim, alpha);
            int labelColor = AetherisPalette.lerpRgba(AetherisPalette.ON_SURFACE_VARIANT, AetherisPalette.ON_SURFACE,
                    Math.max(tab.selectAnim, tab.hoverAnim * 0.7F), alpha);

            drawCategoryIcon(tab.x + 18.0F + nudgeX, tab.y + tab.h * 0.5F, tab.key, iconColor);
            RenderUtils.drawString(AetherisPalette.labelLg(), tab.x + 34.0F + nudgeX, tab.y + tab.h * 0.5F, tab.label,
                    labelColor, FontAlignment.LEFT, FontAlignment.CENTER);

            final int idx = i;
            chromeHitBoxes.add(new HitBox(tab.x, tab.y, tab.w, tab.h, () -> selectCategoryByIndex(idx)));
        }

        // Elastic sliding twin-cube active indicator (3.5px slim, subtle Bocchi stacked hairpin rhythm)
        float pillCenterY = activePillY + 7.0F;
        float halfSeg = Math.max(4.5F, (activePillH - 2.0F) * 0.5F);
        RenderUtils.drawSmoothRoundedRect(shellX + pad + 4.0F, pillCenterY - halfSeg - 1.0F, 3.5F, halfSeg, 1.4F,
                AetherisPalette.rgba(AetherisPalette.primary(), alpha));
        RenderUtils.drawSmoothRoundedRect(shellX + pad + 4.0F, pillCenterY + 1.0F, 3.5F, halfSeg, 1.4F,
                AetherisPalette.rgba(AetherisPalette.primaryContainer(), 0.92F * alpha));

        // Integrated Live2D-style Animated Character Bust inside the clean unobstructed lower Left Sidebar glass stage
        if (hasStandee) {
            if (activeStandee.character != lastStandeeCharacter) {
                if (lastStandeeCharacter != null) {
                    standeeSwapAnim = 0.0F;
                }
                lastStandeeCharacter = activeStandee.character;
            }
            standeeSwapAnim = AetherisPalette.approach(standeeSwapAnim, 1.0F, 9.5F, dt);
            float tabsBottomY = tabStartY + navTabs.size() * (tabH + tabGap) + dividerGap;
            drawSidebarIntegratedStandee(activeStandee, shellX, tabsBottomY + 6.0F, railW,
                    (shellY + shellH) - (tabsBottomY + 6.0F), mx, my, alpha);
        }
    }

    // -------------------------------------------------------------------------
    // Top Acrylic Header: Title | Animated Pill Search | Save Pill
    // -------------------------------------------------------------------------
    private void drawHeader(float x, float y, float w, float h, int mx, int my, float alpha, float dt) {
        float padX = 24.0F;
        float midY = y + h * 0.5F;

        // Animated cross-sliding Category Title + crisp matching vector icon
        float titleEase = AetherisPalette.fluentEase(panelTransition);
        String heading = !searchQuery.isEmpty() ? "Search" : getActiveCategoryLabel();
        float titleY = midY + (1.0F - titleEase) * 8.0F;
        float titleStartX = x + padX;
        if (searchQuery.isEmpty() && !navTabs.isEmpty() && activeTabIndex >= 0 && activeTabIndex < navTabs.size()) {
            drawCategoryIcon(titleStartX + 7.0F, titleY, navTabs.get(activeTabIndex).key,
                    AetherisPalette.rgba(AetherisPalette.primary(), 0.92F * alpha * titleEase));
            titleStartX += 21.0F;
        }
        RenderUtils.drawString(AetherisPalette.headlineLg(), titleStartX, titleY, heading,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha * titleEase),
                FontAlignment.LEFT, FontAlignment.CENTER);

        // Centered borderless Win11 Pill Searchbar with smooth focus width expansion
        float baseSearchW = Math.min(246.0F, w * 0.40F);
        searchBoxW = baseSearchW + 46.0F * searchFocusAnim;
        searchBoxH = 32.0F;
        searchBoxX = x + (w - searchBoxW) * 0.5F;
        searchBoxY = midY - searchBoxH * 0.5F;

        RenderUtils.drawSmoothRoundedRect(searchBoxX, searchBoxY, searchBoxW, searchBoxH, searchBoxH * 0.5F,
                AetherisPalette.lerpRgba(0x0A0D10, 0x131920,
                        0.42F * searchFocusAnim, (0.72F + 0.14F * searchFocusAnim) * alpha));
        CoreRenderer.drawRoundedOutlineSDF(searchBoxX, searchBoxY, searchBoxW, searchBoxH, searchBoxH * 0.5F, 1.0F,
                AetherisPalette.rgba(searchFocused ? AetherisPalette.primary() : 0xFFFFFF,
                        (searchFocused ? 0.30F : 0.065F) * alpha));

        // Magnifying glass vector icon
        int searchIconCol = AetherisPalette.lerpRgba(AetherisPalette.ON_SURFACE_VARIANT, AetherisPalette.primary(), searchFocusAnim, alpha);
        drawSearchIcon(searchBoxX + 16.0F, midY, searchIconCol);

        // Query or placeholder text
        float textStartX = searchBoxX + 32.0F;
        ScissorUtils.startScissorRect(textStartX, searchBoxY, searchBoxW - 56.0F, searchBoxH);
        if (searchQuery.isEmpty() && !searchFocused) {
            NavTab curTab = navTabs.isEmpty() ? null : navTabs.get(activeTabIndex);
            String ph = (curTab != null && "music".equals(curTab.key)) ? "Search music / link" : "Search modules";
            RenderUtils.drawString(AetherisPalette.bodyMd(), textStartX, midY, ph,
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.78F * alpha),
                    FontAlignment.LEFT, FontAlignment.CENTER);
        } else {
            String shown = searchQuery;
            RenderUtils.drawString(AetherisPalette.bodyMd(), textStartX, midY, shown,
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha),
                    FontAlignment.LEFT, FontAlignment.CENTER);
            if (searchFocused && ((int) (caretBlinkTime * 2.2F) % 2 == 0)) {
                float caretX = textStartX + AetherisPalette.bodyMd().getWidth(shown) + 1.5F;
                RenderUtils.drawRect(caretX, midY - 7.5F, 1.4F, 15.0F,
                        AetherisPalette.rgba(AetherisPalette.primary(), alpha));
            }
        }
        ScissorUtils.restoreScissor();

        // Clear 'x' button when query non-empty
        if (!searchQuery.isEmpty()) {
            float cx = searchBoxX + searchBoxW - 15.0F;
            drawCloseCross(cx, midY, 3.8F, AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, alpha));
        }

        // Save Pill Button (dynamic low-saturation palette primary)
        float saveW = 78.0F;
        float saveH = 32.0F;
        float saveX = x + w - padX - saveW;
        float saveY = midY - saveH * 0.5F;
        boolean saveHover = mx >= saveX && mx <= saveX + saveW && my >= saveY && my <= saveY + saveH;
        saveBtnHover = AetherisPalette.approach(saveBtnHover, saveHover ? 1.0F : 0.0F, 14.0F, dt);

        float pulseScale = 1.0F - 0.06F * savePulseAnim;
        StateManager.pushMatrix();
        StateManager.translatef(saveX + saveW * 0.5F, midY, 0.0F);
        StateManager.scalef(pulseScale, pulseScale, 1.0F);
        StateManager.translatef(-(saveX + saveW * 0.5F), -midY, 0.0F);

        int saveBg = AetherisPalette.lerpRgba(AetherisPalette.surfaceLowest(), AetherisPalette.primaryContainer(),
                0.46F + 0.22F * saveBtnHover, 0.92F * alpha);
        int saveFg = AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha);
        RenderUtils.drawSmoothRoundedRect(saveX, saveY, saveW, saveH, saveH * 0.5F, saveBg);
        drawSaveIcon(saveX + 16.0F, midY, saveFg);
        RenderUtils.drawString(AetherisPalette.labelLg(), saveX + 30.0F, midY, "Save",
                saveFg, FontAlignment.LEFT, FontAlignment.CENTER);
        StateManager.popMatrix();

        chromeHitBoxes.add(new HitBox(saveX, saveY, saveW, saveH, () -> {
            savePulseAnim = 1.0F;
            SoundUtils.play("clicksound");
            if (Client.INSTANCE.configManager != null) {
                Client.INSTANCE.configManager.saveClientConfig();
                if (Client.INSTANCE.configManager.currentProfile != null) {
                    Client.INSTANCE.configManager.saveProfile(Client.INSTANCE.configManager.currentProfile, false);
                }
                String profName = Client.INSTANCE.configManager.currentProfile != null
                        ? Client.INSTANCE.configManager.currentProfile.name : "Default";
                Client.INSTANCE.hudProcessor.aetherisHud.pushToast("Saved to " + profName + ".cfg",
                        AetherisHudRenderer.ToastVariant.INFO);
            }
        }));
    }

    // -------------------------------------------------------------------------
    // Scrollable 2-Column Content Area (Module Cards or Config Panel)
    // -------------------------------------------------------------------------
    private void drawContentArea(int mx, int my, float alpha, float dt) {
        savedTabIndex = activeTabIndex;
        savedScrollY = targetScrollY;
        savedSearchQuery = searchQuery == null ? "" : searchQuery;
        ScissorUtils.startScissorRect(contentX, contentY, contentW, contentH);

        float pad = 22.0F;
        float gap = 18.0F;
        float colW = (float) Math.floor((contentW - pad * 2.0F - gap) * 0.5F);
        float startY = Math.round(contentY + pad - scrollY);

        NavTab activeTab = navTabs.isEmpty() ? null : navTabs.get(activeTabIndex);
        boolean isWorldRenderTab = activeTab != null && "world_render".equals(activeTab.key) && searchQuery.isEmpty();
        boolean isConfigTab = activeTab != null && "config".equals(activeTab.key) && searchQuery.isEmpty();
        boolean isMusicTab = activeTab != null && "music".equals(activeTab.key);
        boolean isRecordTab = activeTab != null && "record".equals(activeTab.key);

        if (isWorldRenderTab) {
            float fullW = contentW - pad * 2.0F;
            float totalH = AetherisWorldRenderPanel.render(contentX + pad, startY, fullW, mx, my, alpha, dt,
                    new AetherisMusicPanel.HitRegistrar() {
                        @Override
                        public void addClick(float hx, float hy, float hw, float hh, Runnable onClick) {
                            contentHitBoxes.add(new HitBox(hx, hy, hw, hh, onClick));
                        }

                        @Override
                        public void addDrag(float hx, float hy, float hw, float hh, String dragId, float tx, float tw) {
                            contentHitBoxes.add(new HitBox(hx, hy, hw, hh, null, dragId, tx, tw));
                        }
                    },
                    (colorSetting, anchor) -> openColorPicker(colorSetting, anchor[0], anchor[1]));
            maxScrollY = Math.max(0.0F, totalH + pad * 2.0F - contentH);
            targetScrollY = MathHelper.clamp(targetScrollY, 0.0F, maxScrollY);
        } else if (isRecordTab) {
            float fullW = contentW - pad * 2.0F;
            float totalH = AetherisRecordPanel.render(contentX + pad, startY, fullW, mx, my, alpha, dt, searchQuery,
                    new AetherisMusicPanel.HitRegistrar() {
                        @Override
                        public void addClick(float hx, float hy, float hw, float hh, Runnable onClick) {
                            contentHitBoxes.add(new HitBox(hx, hy, hw, hh, onClick));
                        }

                        @Override
                        public void addDrag(float hx, float hy, float hw, float hh, String dragId, float tx, float tw) {
                            contentHitBoxes.add(new HitBox(hx, hy, hw, hh, null, dragId, tx, tw));
                        }
                    });
            maxScrollY = Math.max(0.0F, totalH + pad * 2.0F - contentH);
            targetScrollY = MathHelper.clamp(targetScrollY, 0.0F, maxScrollY);
        } else if (isMusicTab) {
            float fullW = contentW - pad * 2.0F;
            float totalH = AetherisMusicPanel.render(contentX + pad, startY, fullW, mx, my, alpha, dt, searchQuery,
                    new AetherisMusicPanel.HitRegistrar() {
                        @Override
                        public void addClick(float hx, float hy, float hw, float hh, Runnable onClick) {
                            contentHitBoxes.add(new HitBox(hx, hy, hw, hh, onClick));
                        }

                        @Override
                        public void addDrag(float hx, float hy, float hw, float hh, String dragId, float tx, float tw) {
                            contentHitBoxes.add(new HitBox(hx, hy, hw, hh, null, dragId, tx, tw));
                        }
                    });
            maxScrollY = Math.max(0.0F, totalH + pad * 2.0F - contentH);
            targetScrollY = MathHelper.clamp(targetScrollY, 0.0F, maxScrollY);
        } else if (isConfigTab) {
            float totalH = drawConfigCards(contentX + pad, startY, colW, gap, mx, my, alpha, dt);
            maxScrollY = Math.max(0.0F, totalH + pad * 2.0F - contentH);
            targetScrollY = MathHelper.clamp(targetScrollY, 0.0F, maxScrollY);
        } else {
            List<Module> modules = collectDisplayedModules(activeTab);
            emptyStateAnim = AetherisPalette.approach(emptyStateAnim, modules.isEmpty() ? 1.0F : 0.0F, 12.0F, dt);

            if (modules.isEmpty()) {
                drawEmptySearchState(alpha * emptyStateAnim);
                maxScrollY = 0.0F;
            } else {
                float[] colBottom = {startY, startY};
                float panelEase = AetherisPalette.fluentEase(panelTransition);

                // Advance group fold animations BEFORE measuring so card heights and drawn content never disagree
                for (Module m : modules) {
                    for (Map.Entry<String, List<Setting<?>>> ge : groupVisibleSettings(m).entrySet()) {
                        if (ge.getKey().isEmpty()) continue;
                        String gk = m.name + ":" + ge.getKey();
                        boolean coll = isGroupCollapsed(m, ge.getKey());
                        float ga = groupExpandAnims.getOrDefault(gk, coll ? 0.0F : 1.0F);
                        groupExpandAnims.put(gk, AetherisPalette.approach(ga, coll ? 0.0F : 1.0F, 14.0F, dt));
                    }
                }
                // Stable column assignment from FINAL (target) heights: folding never reshuffles cards between columns (no jitter)
                int[] colOf = new int[modules.size()];
                float[] tgtBottom = {0.0F, 0.0F};
                for (int i = 0; i < modules.size(); i++) {
                    colOf[i] = tgtBottom[0] <= tgtBottom[1] ? 0 : 1;
                    tgtBottom[colOf[i]] += measureModuleCardHeight(modules.get(i), true) + gap;
                }

                for (int i = 0; i < modules.size(); i++) {
                    Module mod = modules.get(i);
                    int col = colOf[i];
                    float cardX = contentX + pad + col * (colW + gap);
                    float stagger = MathHelper.clamp((panelEase - i * 0.035F) / 0.72F, 0.0F, 1.0F);
                    float cardEase = AetherisPalette.fluentEase(stagger);
                    float cardY = colBottom[col] + (1.0F - cardEase) * 16.0F;

                    float cardH = measureModuleCardHeight(mod);
                    if (cardY + cardH >= contentY - 40.0F && cardY <= contentY + contentH + 40.0F) {
                        drawModuleCard(mod, cardX, cardY, colW, cardH, mx, my, alpha * cardEase, dt);
                    }
                    colBottom[col] += cardH + gap;
                }

                float totalContentH = Math.max(colBottom[0], colBottom[1]) - startY;
                maxScrollY = Math.max(0.0F, totalContentH + pad * 2.0F - contentH);
                targetScrollY = MathHelper.clamp(targetScrollY, 0.0F, maxScrollY);
            }
        }

        // Thin Win11 frosted scrollbar
        if (maxScrollY > 4.0F) {
            float trackH = contentH - 20.0F;
            float thumbH = Math.max(28.0F, trackH * (contentH / (contentH + maxScrollY)));
            float scrollRatio = scrollY / Math.max(1.0F, maxScrollY);
            float thumbY = contentY + 10.0F + scrollRatio * (trackH - thumbH);
            RenderUtils.drawSmoothRoundedRect(contentX + contentW - 8.0F, thumbY, 4.0F, thumbH, 2.0F,
                    AetherisPalette.rgba(0xFFFFFF, 0.16F * alpha));
        }

        ScissorUtils.restoreScissor();
    }

    public List<Module> getDisplayedModulesForTest() {
        NavTab tab = (activeTabIndex >= 0 && activeTabIndex < navTabs.size()) ? navTabs.get(activeTabIndex) : null;
        return collectDisplayedModules(tab);
    }

    public boolean isGroupCollapsedForTest(Module mod, String groupName) {
        return isGroupCollapsed(mod, groupName);
    }

    private static boolean containsAllTokens(String haystack, String[] tokens) {
        if (haystack == null || haystack.isEmpty()) return false;
        String lower = haystack.toLowerCase(Locale.ROOT);
        for (String tok : tokens) {
            if (!tok.isEmpty() && !lower.contains(tok)) return false;
        }
        return true;
    }

    private static boolean settingMatchesQuery(Setting<?> s, String[] tokens) {
        if (s == null || tokens.length == 0) return false;
        StringBuilder sb = new StringBuilder(96);
        if (s.name != null) sb.append(s.name).append(' ');
        if (s.description != null) sb.append(s.description).append(' ');
        if (s.group != null) sb.append(s.group).append(' ');
        if (s instanceof ModeSetting ms) {
            for (String m : ms.modes) {
                if (m != null) sb.append(m).append(' ');
            }
        } else if (s instanceof SubModuleSetting sms) {
            for (io.github.sst.remake.module.SubModule sub : sms.modes) {
                if (sub != null && sub.name != null) {
                    sb.append(sub.name).append(' ');
                }
            }
        } else if (s instanceof io.github.sst.remake.setting.impl.GroupSetting gs && gs.subSettings != null) {
            for (Setting<?> child : gs.subSettings) {
                if (settingMatchesQuery(child, tokens)) return true;
                if (child.name != null) sb.append(child.name).append(' ');
            }
        }
        return containsAllTokens(sb.toString(), tokens);
    }

    private static String findFirstMatchedFeatureLabel(Module mod, String[] tokens) {
        if (mod == null || tokens.length == 0) return null;
        for (Setting<?> s : mod.settings) {
            if (settingMatchesQuery(s, tokens)) {
                if (s instanceof ModeSetting ms) {
                    for (String m : ms.modes) {
                        if (m != null && containsAllTokens(m, tokens)) {
                            return s.name + ": " + m;
                        }
                    }
                } else if (s instanceof SubModuleSetting sms) {
                    for (io.github.sst.remake.module.SubModule sub : sms.modes) {
                        if (sub != null && sub.name != null && containsAllTokens(sub.name, tokens)) {
                            return sub.name;
                        }
                    }
                }
                return s.name;
            }
        }
        return null;
    }

    private static boolean moduleMatchesDirectly(Module mod, String[] tokens) {
        StringBuilder sb = new StringBuilder(96);
        if (mod.name != null) sb.append(mod.name).append(' ');
        if (mod.description != null) sb.append(mod.description).append(' ');
        if (mod.category != null) sb.append(mod.category).append(' ');
        return containsAllTokens(sb.toString(), tokens);
    }

    private List<Module> collectDisplayedModules(NavTab activeTab) {
        List<Module> list = new ArrayList<>();
        if (Client.INSTANCE.moduleManager == null) return list;

        String q = searchQuery.trim().toLowerCase(Locale.ROOT);
        if (!q.isEmpty()) {
            String[] tokens = q.split("\\s+");
            List<Module> directMatches = new ArrayList<>();
            List<Module> featureMatches = new ArrayList<>();
            for (Module mod : Client.INSTANCE.moduleManager.modules) {
                if (VisualThemeModule.isClassicOnlyGuiModule(mod)) continue;
                if (moduleMatchesDirectly(mod, tokens)) {
                    directMatches.add(mod);
                } else if (findFirstMatchedFeatureLabel(mod, tokens) != null) {
                    featureMatches.add(mod);
                } else {
                    // Fallback: allow cross-field multi-token queries (e.g. "killaura ribbon" or "theme shadow")
                    StringBuilder all = new StringBuilder(256);
                    if (mod.name != null) all.append(mod.name).append(' ');
                    if (mod.category != null) all.append(mod.category).append(' ');
                    for (Setting<?> s : mod.settings) {
                        if (s.name != null) all.append(s.name).append(' ');
                        if (s.group != null) all.append(s.group).append(' ');
                        if (s instanceof ModeSetting ms) {
                            for (String m : ms.modes) if (m != null) all.append(m).append(' ');
                        } else if (s instanceof SubModuleSetting sms) {
                            for (io.github.sst.remake.module.SubModule sub : sms.modes) {
                                if (sub != null && sub.name != null) all.append(sub.name).append(' ');
                            }
                        }
                    }
                    if (containsAllTokens(all.toString(), tokens)) {
                        featureMatches.add(mod);
                    }
                }
            }
            list.addAll(directMatches);
            list.addAll(featureMatches);
            return list;
        }
        if (activeTab != null && activeTab.category != null) {
            for (Module mod : Client.INSTANCE.moduleManager.getModulesByCategory(activeTab.category)) {
                if (VisualThemeModule.isClassicOnlyGuiModule(mod)) continue;
                list.add(mod);
            }
            if (activeTab.category == Category.PLAYER) {
                for (Module mod : Client.INSTANCE.moduleManager.getModulesByCategory(Category.ITEM)) {
                    if (VisualThemeModule.isClassicOnlyGuiModule(mod)) continue;
                    list.add(mod);
                }
            }
            if (activeTab.category == Category.MISC) {
                for (Module mod : Client.INSTANCE.moduleManager.getModulesByCategory(Category.WORLD)) {
                    if (VisualThemeModule.isClassicOnlyGuiModule(mod)) continue;
                    list.add(mod);
                }
            }
        }
        return list;
    }

    private void drawEmptySearchState(float alpha) {
        if (alpha <= 0.01F) return;
        float cx = contentX + contentW * 0.5F;
        float cy = contentY + contentH * 0.5F + (1.0F - alpha) * 10.0F;
        drawSearchIcon(cx, cy - 16.0F, AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.72F * alpha));
        RenderUtils.drawString(AetherisPalette.bodyMd(), cx, cy + 12.0F, "No matching modules",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.85F * alpha),
                FontAlignment.CENTER, FontAlignment.CENTER);
    }

    private boolean isGroupCollapsed(Module mod, String groupName) {
        // Auto-expand any collapsible group whose name or child settings match the live search query
        String q = searchQuery.trim().toLowerCase(Locale.ROOT);
        if (!q.isEmpty() && groupName != null && !groupName.isEmpty()) {
            String[] tokens = q.split("\\s+");
            if (containsAllTokens(groupName, tokens)) {
                return false;
            }
            for (Setting<?> s : mod.settings) {
                if (s.isHidden()) continue;
                if (groupName.equals(s.group) && settingMatchesQuery(s, tokens)) {
                    return false;
                }
            }
        }
        String key = mod.name + ":" + groupName;
        Boolean state = collapsedGroups.get(key);
        if (state != null) return state;
        // For Theme, start with Appearance & Glass & Shadow open and Fluid / HUD & Island neatly folded
        if (mod instanceof VisualThemeModule) {
            return !("Appearance".equals(groupName) || "Glass & Shadow".equals(groupName));
        }
        return false;
    }

    private float measureSettingHeight(Setting<?> s) {
        if (s instanceof ModeSetting || s instanceof SubModuleSetting) {
            int optCount = getDropdownLabels(s).size();
            int cols = Math.min(3, Math.max(1, optCount));
            int rows = Math.max(1, (optCount + cols - 1) / cols);
            return 20.0F + rows * 24.0F + (rows - 1) * 3.0F + 6.0F + 12.0F;
        } else if (s instanceof SliderSetting) {
            return 42.0F;
        } else if (s instanceof BooleanSetting || s instanceof ColorSetting || s instanceof ButtonSetting) {
            return 32.0F;
        } else if (s instanceof TextInputSetting) {
            return 46.0F;
        }
        return 0.0F;
    }

    private java.util.LinkedHashMap<String, List<Setting<?>>> groupVisibleSettings(Module mod) {
        java.util.LinkedHashMap<String, List<Setting<?>>> grouped = new java.util.LinkedHashMap<>();
        for (Setting<?> s : mod.settings) {
            if (s.isHidden()) continue;
            String g = (s.group != null && !s.group.isBlank()) ? s.group : "";
            grouped.computeIfAbsent(g, k -> new ArrayList<>()).add(s);
        }
        return grouped;
    }

    private float measureModuleCardHeight(Module mod) {
        return measureModuleCardHeight(mod, false);
    }

    private float measureModuleCardHeight(Module mod, boolean target) {
        float h = 16.0F + 28.0F; // top pad + header
        java.util.LinkedHashMap<String, List<Setting<?>>> grouped = groupVisibleSettings(mod);
        if (!grouped.isEmpty()) {
            h += 12.0F; // divider + gap
            for (Map.Entry<String, List<Setting<?>>> entry : grouped.entrySet()) {
                String groupName = entry.getKey();
                float bodyH = 0.0F;
                for (Setting<?> s : entry.getValue()) {
                    bodyH += measureSettingHeight(s);
                }
                if (groupName.isEmpty()) {
                    h += bodyH;
                } else {
                    String key = mod.name + ":" + groupName;
                    float anim = target
                            ? (isGroupCollapsed(mod, groupName) ? 0.0F : 1.0F)
                            : groupExpandAnims.getOrDefault(key, isGroupCollapsed(mod, groupName) ? 0.0F : 1.0F);
                    float expandEase = AetherisPalette.fluentEase(anim);
                    h += 32.0F + (bodyH + 6.0F) * expandEase;
                }
            }
        }
        return Math.max(66.0F, h + 10.0F);
    }

    private void drawModuleCard(Module mod, float x, float y, float w, float h, int mx, int my, float alpha, float dt) {
        boolean hovered = mx >= x && mx <= x + w && my >= y && my <= y + h;
        float hoverA = cardHoverAnims.getOrDefault(mod, 0.0F);
        hoverA = AetherisPalette.approach(hoverA, hovered ? 1.0F : 0.0F, 12.0F, dt);
        cardHoverAnims.put(mod, hoverA);

        float enabledOp = cardOpacityAnims.getOrDefault(mod, mod.enabled ? 1.0F : 0.76F);
        enabledOp = AetherisPalette.approach(enabledOp, mod.enabled ? 1.0F : 0.76F, 10.0F, dt);
        cardOpacityAnims.put(mod, enabledOp);

        float cardAlpha = alpha * enabledOp;

        // Smoked translucent obsidian module card with whisper-thin glass rim (SDF AA corners!)
        AetherisPalette.drawAcrylicPanel(x, y, w, h, AetherisPalette.RADIUS_CARD,
                0x11161B, (0.54F + 0.10F * hoverA) * cardAlpha,
                0xFFFFFF, 0.055F * cardAlpha,
                0.0F, 0.0F, false);

        float pad = 16.0F;
        float innerW = w - pad * 2.0F;
        float cursorY = y + pad;

        // Card Header: Module Name | Optional matched feature tag | Keybind Chip | Master Glass Toggle
        RenderUtils.drawString(AetherisPalette.titleSm(), x + pad, cursorY + 10.0F, mod.name,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, cardAlpha),
                FontAlignment.LEFT, FontAlignment.CENTER);
        String activeQ = searchQuery.trim().toLowerCase(Locale.ROOT);
        if (!activeQ.isEmpty()) {
            String[] toks = activeQ.split("\\s+");
            if (!moduleMatchesDirectly(mod, toks)) {
                String feat = findFirstMatchedFeatureLabel(mod, toks);
                if (feat != null && !feat.isEmpty()) {
                    float nameW = AetherisPalette.titleSm().getWidth(mod.name);
                    String tag = "· " + feat;
                    float avail = (w - pad * 2.0F - 110.0F) - (nameW + 8.0F);
                    if (avail > 36.0F) {
                        RenderUtils.drawString(AetherisPalette.labelSm(), x + pad + nameW + 8.0F, cursorY + 10.5F,
                                truncateToWidth(tag, AetherisPalette.labelSm(), avail),
                                AetherisPalette.rgba(AetherisPalette.primary(), 0.88F * cardAlpha),
                                FontAlignment.LEFT, FontAlignment.CENTER);
                    }
                }
            }
        }

        // Keybind chip next to toggle (borderless)
        String bindText = (bindingModule == mod) ? "..." : (mod.keycode > 0 ? "[" + BindUtils.getKeyName(mod.keycode) + "]" : "Bind");
        int bindTextW = AetherisPalette.labelSm().getWidth(bindText);
        float bindChipW = bindTextW + 12.0F;
        float bindChipH = 19.0F;
        float toggleX = x + w - pad - 44.0F;
        float toggleY = cursorY - 1.0F;
        float bindChipX = toggleX - 8.0F - bindChipW;
        float bindChipY = cursorY + 0.5F;

        boolean bindActive = (bindingModule == mod) || mod.keycode > 0;
        RenderUtils.drawSmoothRoundedRect(bindChipX, bindChipY, bindChipW, bindChipH, 6.0F,
                AetherisPalette.rgba(AetherisPalette.surfaceLowest(), (bindActive ? 0.84F : 0.64F) * cardAlpha));
        RenderUtils.drawString(AetherisPalette.labelSm(), bindChipX + bindChipW * 0.5F, bindChipY + bindChipH * 0.5F, bindText,
                AetherisPalette.rgba(bindActive ? AetherisPalette.primary() : AetherisPalette.ON_SURFACE_VARIANT, 0.88F * cardAlpha),
                FontAlignment.CENTER, FontAlignment.CENTER);
        contentHitBoxes.add(new HitBox(bindChipX, bindChipY, bindChipW, bindChipH, () -> {
            bindingModule = (bindingModule == mod) ? null : mod;
            SoundUtils.play("clicksound");
        }));

        // Animated Master Toggle Switch (44x22 with Bocchi hairpin cube + scrolling pattern)
        float toggleAnim = toggleAnims.getOrDefault(mod, mod.enabled ? 1.0F : 0.0F);
        toggleAnim = AetherisPalette.approach(toggleAnim, mod.enabled ? 1.0F : 0.0F, 16.0F, dt);
        toggleAnims.put(mod, toggleAnim);
        AetherisPalette.drawGlassToggle(toggleX, toggleY, toggleAnim, alpha);
        contentHitBoxes.add(new HitBox(toggleX - 2.0F, toggleY - 2.0F, 48.0F, 26.0F, mod::toggle));

        cursorY += 28.0F;

        // Divider under header if settings exist
        boolean hasVisibleSettings = false;
        for (Setting<?> s : mod.settings) {
            if (!s.isHidden()) {
                hasVisibleSettings = true;
                break;
            }
        }
        if (!hasVisibleSettings) return;

        RenderUtils.drawRect(x + pad, cursorY, innerW, 1.0F,
                AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.26F * cardAlpha));
        cursorY += 12.0F;

        // Render all visible settings cleanly (supporting collapsible categorized groups!)
        java.util.LinkedHashMap<String, List<Setting<?>>> grouped = groupVisibleSettings(mod);
        for (Map.Entry<String, List<Setting<?>>> entry : grouped.entrySet()) {
            String groupName = entry.getKey();
            List<Setting<?>> groupItems = entry.getValue();

            if (groupName.isEmpty()) {
                for (Setting<?> setting : groupItems) {
                    cursorY = drawSingleSettingRow(setting, x + pad, cursorY, innerW, mx, my, cardAlpha, dt);
                }
                continue;
            }

            String gKey = mod.name + ":" + groupName;
            boolean collapsed = isGroupCollapsed(mod, groupName);
            float expandAnim = groupExpandAnims.getOrDefault(gKey, collapsed ? 0.0F : 1.0F);
            groupExpandAnims.putIfAbsent(gKey, expandAnim);
            float expandEase = AetherisPalette.fluentEase(expandAnim);

            // Collapsible group header bar
            float gh = 26.0F;
            float gx = x + pad;
            float gy = cursorY;
            boolean gHover = mx >= gx && mx <= gx + innerW && my >= gy && my <= gy + gh;
            int headerFill = AetherisPalette.rgba(
                    gHover ? AetherisPalette.surfaceHigh() : AetherisPalette.surfaceLowest(),
                    (gHover ? 0.72F : 0.56F) * cardAlpha
            );
            RenderUtils.drawSmoothRoundedRect(gx, gy, innerW, gh, 7.0F, headerFill);

            // Left accent indicator pill
            float barH = 10.0F + 2.0F * expandEase;
            RenderUtils.drawSmoothRoundedRect(gx + 6.0F, gy + (gh - barH) * 0.5F, 2.5F, barH, 1.25F,
                    AetherisPalette.rgba(AetherisPalette.primary(), (0.55F + 0.42F * expandEase) * cardAlpha));

            // Group label
            RenderUtils.drawString(AetherisPalette.labelSm(), gx + 15.0F, gy + gh * 0.5F, groupName,
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE, (0.86F + 0.14F * expandEase) * cardAlpha),
                    FontAlignment.LEFT, FontAlignment.CENTER);

            // Subtle setting count badge + rotating chevron
            String countStr = String.valueOf(groupItems.size());
            float chevX = gx + innerW - 13.0F;
            float chevY = gy + gh * 0.5F;
            RenderUtils.drawString(AetherisPalette.monoSm(), chevX - 13.0F, chevY, countStr,
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.65F * cardAlpha),
                    FontAlignment.RIGHT, FontAlignment.CENTER);
            drawGroupChevron(chevX, chevY, expandEase,
                    AetherisPalette.rgba(expandEase > 0.5F ? AetherisPalette.primary() : AetherisPalette.ON_SURFACE_VARIANT, 0.90F * cardAlpha));

            contentHitBoxes.add(new HitBox(gx, gy, innerW, gh, () -> {
                collapsedGroups.put(gKey, !isGroupCollapsed(mod, groupName));
                SoundUtils.play("clicksound");
            }));

            cursorY += 32.0F;

            if (expandEase > 0.015F) {
                float fullBodyH = 0.0F;
                for (Setting<?> s : groupItems) {
                    fullBodyH += measureSettingHeight(s);
                }
                float visBodyH = (fullBodyH + 6.0F) * expandEase;
                boolean clipAnim = expandEase < 0.992F;
                boolean clipPushed = false;
                if (clipAnim) {
                    float clipTop = Math.max(contentY, cursorY - 2.0F);
                    float clipBot = Math.min(contentY + contentH, cursorY + visBodyH);
                    if (clipBot > clipTop) {
                        ScissorUtils.startScissorRect(contentX, clipTop, contentW, clipBot - clipTop);
                        clipPushed = true;
                    }
                }

                float innerCursor = cursorY + 2.0F;
                float groupAlpha = cardAlpha * expandEase;
                for (Setting<?> setting : groupItems) {
                    innerCursor = drawSingleSettingRow(setting, x + pad + 4.0F, innerCursor, innerW - 4.0F, mx, my, groupAlpha, dt);
                }

                if (clipPushed) {
                    // Pop ONLY the group clip (previously re-pushed a new scissor each frame -> leaked stack, sidebar vanished)
                    ScissorUtils.restoreScissor();
                }
                cursorY += visBodyH;
            }
        }
    }

    private float drawSingleSettingRow(Setting<?> setting, float x, float y, float w, int mx, int my, float alpha, float dt) {
        boolean searchHit = false;
        String q = searchQuery.trim().toLowerCase(Locale.ROOT);
        if (!q.isEmpty()) {
            searchHit = settingMatchesQuery(setting, q.split("\\s+"));
        }
        float rowH = measureSettingHeight(setting);
        if (searchHit && rowH > 4.0F) {
            RenderUtils.drawSmoothRoundedRect(x - 6.0F, y - 3.0F, w + 12.0F, rowH - 2.0F, 6.0F,
                    AetherisPalette.rgba(AetherisPalette.primary(), 0.10F * alpha));
            RenderUtils.drawSmoothRoundedRect(x - 6.0F, y + 2.0F, 2.5F, Math.max(8.0F, rowH - 12.0F), 1.25F,
                    AetherisPalette.rgba(AetherisPalette.primary(), 0.85F * alpha));
        }
        if (setting instanceof ModeSetting || setting instanceof SubModuleSetting) {
            return drawModeSettingRow(setting, x, y, w, mx, my, alpha, dt);
        } else if (setting instanceof SliderSetting slider) {
            return drawSliderSettingRow(slider, x, y, w, mx, my, alpha, dt);
        } else if (setting instanceof BooleanSetting bool) {
            return drawBooleanSettingRow(bool, x, y, w, alpha, dt);
        } else if (setting instanceof ColorSetting color) {
            return drawColorSettingRow(color, x, y, w, mx, my, alpha);
        } else if (setting instanceof TextInputSetting text) {
            return drawTextSettingRow(text, x, y, w, alpha);
        } else if (setting instanceof ButtonSetting btn) {
            return drawButtonSettingRow(btn, x, y, w, mx, my, alpha);
        }
        return y;
    }

    private static void drawGroupChevron(float cx, float cy, float expandEase, int color) {
        double angle = Math.toRadians(90.0 * expandEase); // 0 deg = right (>), 90 deg = down (v)
        float cos = (float) Math.cos(angle);
        float sin = (float) Math.sin(angle);
        float[] local = {-2.2F, -3.6F, 2.0F, 0.0F, -2.2F, 3.6F};
        float[] pts = new float[6];
        for (int i = 0; i < 3; i++) {
            float lx = local[i * 2];
            float ly = local[i * 2 + 1];
            pts[i * 2] = cx + lx * cos - ly * sin;
            pts[i * 2 + 1] = cy + lx * sin + ly * cos;
        }
        AetherisPalette.drawVectorStroke(pts, false, 1.4F, color);
    }

    private float drawModeSettingRow(Setting<?> setting, float x, float y, float w, int mx, int my, float alpha, float dt) {
        List<String> labels = getDropdownLabels(setting);
        int selectedIndex = getDropdownIndex(setting);
        String currentLabel = (selectedIndex >= 0 && selectedIndex < labels.size()) ? labels.get(selectedIndex) : "";

        RenderUtils.drawString(AetherisPalette.bodyMd(), x, y + 7.0F, setting.name,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.monoSm(), x + w, y + 7.0F, currentLabel,
                AetherisPalette.rgba(AetherisPalette.primary(), alpha), FontAlignment.RIGHT, FontAlignment.CENTER);
        y += 20.0F;

        int cols = Math.min(3, Math.max(1, labels.size()));
        int rows = (labels.size() + cols - 1) / cols;
        float rowH = 24.0F;
        float innerPad = 3.0F;
        float boxH = rows * rowH + (rows - 1) * 3.0F + innerPad * 2.0F;

        RenderUtils.drawSmoothRoundedRect(x, y, w, boxH, AetherisPalette.RADIUS_SM,
                AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.68F * alpha));

        float cellGap = 3.0F;
        float cellW = (w - innerPad * 2.0F - cellGap * (cols - 1)) / cols;

        // Smooth 2D sliding highlight capsule supporting BOTH single-row and multi-row mode selectors!
        int selRow = Math.max(0, selectedIndex) / cols;
        int selCol = Math.max(0, selectedIndex) % cols;
        float targetRelX = innerPad + selCol * (cellW + cellGap);
        float targetRelY = innerPad + selRow * (rowH + 3.0F);
        float[] animPos = modeCapsulePos.get(setting);
        if (animPos == null) {
            animPos = new float[]{targetRelX, targetRelY};
            modeCapsulePos.put(setting, animPos);
        } else {
            animPos[0] = AetherisPalette.approach(animPos[0], targetRelX, 17.0F, dt);
            animPos[1] = AetherisPalette.approach(animPos[1], targetRelY, 17.0F, dt);
        }
        float travelDist = Math.abs(targetRelX - animPos[0]) + Math.abs(targetRelY - animPos[1]);
        float glowTarget = travelDist > 0.8F ? 1.0F : 0.0F;
        float glow = AetherisPalette.approach(modeCapsuleGlow.getOrDefault(setting, 0.0F), glowTarget, 12.0F, dt);
        modeCapsuleGlow.put(setting, glow);

        // Hover backdrop behind non-active cells
        for (int i = 0; i < labels.size(); i++) {
            int r = i / cols;
            int c = i % cols;
            float bx = x + innerPad + c * (cellW + cellGap);
            float by = y + innerPad + r * (rowH + 3.0F);
            boolean active = (i == selectedIndex);
            boolean hovered = mx >= bx && mx <= bx + cellW && my >= by && my <= by + rowH;
            if (!active && hovered) {
                RenderUtils.drawSmoothRoundedRect(bx, by, cellW, rowH, 6.0F,
                        AetherisPalette.rgba(AetherisPalette.surfaceContainer(), 0.54F * alpha));
            }
        }

        // Gliding borderless mode capsule (deeper smoked highlight + slim 1.4px guitar-string bottom accent)
        if (!labels.isEmpty()) {
            int capBg = AetherisPalette.lerpRgba(
                    AetherisPalette.surfaceContainer(),
                    AetherisPalette.primaryContainer(),
                    0.26F + 0.18F * glow,
                    (0.92F + 0.06F * glow) * alpha
            );
            float capX = x + animPos[0];
            float capY = y + animPos[1];
            RenderUtils.drawSmoothRoundedRect(capX, capY, cellW, rowH, 6.0F, capBg);
            float strW = Math.min(cellW - 14.0F, cellW * (0.42F + 0.18F * glow));
            RenderUtils.drawSmoothRoundedRect(capX + (cellW - strW) * 0.5F, capY + rowH - 2.3F,
                    strW, 1.35F, 0.65F, AetherisPalette.rgba(AetherisPalette.primary(), (0.72F + 0.22F * glow) * alpha));
        }

        for (int i = 0; i < labels.size(); i++) {
            int r = i / cols;
            int c = i % cols;
            float bx = x + innerPad + c * (cellW + cellGap);
            float by = y + innerPad + r * (rowH + 3.0F);
            boolean active = (i == selectedIndex);
            boolean hovered = mx >= bx && mx <= bx + cellW && my >= by && my <= by + rowH;

            String text = truncateToWidth(labels.get(i), AetherisPalette.labelSm(), cellW - 4.0F);
            RenderUtils.drawString(AetherisPalette.labelSm(), bx + cellW * 0.5F, by + rowH * 0.5F, text,
                    AetherisPalette.rgba(active || hovered ? AetherisPalette.ON_SURFACE : AetherisPalette.ON_SURFACE_VARIANT, alpha),
                    FontAlignment.CENTER, FontAlignment.CENTER);

            final int optionIndex = i;
            contentHitBoxes.add(new HitBox(bx, by, cellW, rowH, () -> {
                setDropdownIndex(setting, optionIndex);
                modeCapsuleGlow.put(setting, 1.0F);
                SoundUtils.play("clicksound");
            }));
        }

        return y + boxH + 12.0F;
    }

    private float drawSliderSettingRow(SliderSetting slider, float x, float y, float w, int mx, int my, float alpha, float dt) {
        String formatted = formatSliderValue(slider);
        RenderUtils.drawString(AetherisPalette.bodyMd(), x, y + 7.0F, slider.name,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.monoSm(), x + w, y + 7.0F, formatted,
                AetherisPalette.rgba(AetherisPalette.primary(), alpha), FontAlignment.RIGHT, FontAlignment.CENTER);

        float sliderY = y + 18.0F;
        float targetRatio = (slider.max <= slider.min) ? 0.0F : MathHelper.clamp((slider.value - slider.min) / (slider.max - slider.min), 0.0F, 1.0F);
        float animRatio = sliderAnims.getOrDefault(slider, targetRatio);
        animRatio = AetherisPalette.approach(animRatio, targetRatio, 20.0F, dt);
        sliderAnims.put(slider, animRatio);

        boolean hoverOrDrag = (draggingSlider == slider) || (mx >= x - 4.0F && mx <= x + w + 4.0F && my >= sliderY - 2.0F && my <= sliderY + 18.0F);
        float hoverA = sliderHoverAnims.getOrDefault(slider, 0.0F);
        hoverA = AetherisPalette.approach(hoverA, hoverOrDrag ? 1.0F : 0.0F, 16.0F, dt);
        sliderHoverAnims.put(slider, hoverA);

        float pluckA = sliderPluckAnims.getOrDefault(slider, 0.0F);
        pluckA = AetherisPalette.approach(pluckA, 0.0F, 4.8F, dt);
        sliderPluckAnims.put(slider, pluckA);

        AetherisPalette.drawFluentSlider(x, sliderY, w, animRatio, hoverA, pluckA, alpha);
        contentHitBoxes.add(new HitBox(x - 4.0F, sliderY - 2.0F, w + 8.0F, 20.0F, null, slider, x, w));
        return y + 42.0F;
    }

    private float drawBooleanSettingRow(BooleanSetting bool, float x, float y, float w, float alpha, float dt) {
        RenderUtils.drawString(AetherisPalette.bodyMd(), x, y + 10.0F, bool.name,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        float anim = toggleAnims.getOrDefault(bool, bool.value ? 1.0F : 0.0F);
        anim = AetherisPalette.approach(anim, bool.value ? 1.0F : 0.0F, 16.0F, dt);
        toggleAnims.put(bool, anim);

        float tx = x + w - 44.0F;
        AetherisPalette.drawGlassToggle(tx, y - 1.0F, anim, alpha);
        contentHitBoxes.add(new HitBox(tx - 2.0F, y - 3.0F, 48.0F, 26.0F, () -> {
            bool.setValue(!bool.value);
            SoundUtils.play("clicksound");
        }));
        return y + 32.0F;
    }

    private float drawColorSettingRow(ColorSetting color, float x, float y, float w, int mx, int my, float alpha) {
        RenderUtils.drawString(AetherisPalette.bodyMd(), x, y + 11.0F, color.name,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        int argb = color.getValue();
        String hex = String.format(Locale.US, "#%06X", argb & 0x00FFFFFF);
        float pillW = 88.0F;
        float pillH = 24.0F;
        float px = x + w - pillW;
        float py = y - 1.0F;
        boolean hover = mx >= px && mx <= px + pillW && my >= py && my <= py + pillH;

        RenderUtils.drawSmoothRoundedRect(px, py, pillW, pillH, pillH * 0.5F,
                AetherisPalette.rgba(hover ? AetherisPalette.surfaceContainer() : AetherisPalette.surfaceLowest(), (hover ? 0.84F : 0.70F) * alpha));

        RenderUtils.drawSmoothRoundedRect(px + 6.0F, py + 5.0F, 14.0F, 14.0F, 7.0F,
                AetherisPalette.rgba(argb & 0x00FFFFFF, alpha));

        RenderUtils.drawString(AetherisPalette.monoSm(), px + 26.0F, py + pillH * 0.5F, hex,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        contentHitBoxes.add(new HitBox(px, py, pillW, pillH, () -> {
            openColorPicker(color, px, py + pillH + 6.0F);
            SoundUtils.play("clicksound");
        }));
        return y + 32.0F;
    }

    private float drawTextSettingRow(TextInputSetting text, float x, float y, float w, float alpha) {
        RenderUtils.drawString(AetherisPalette.bodyMd(), x, y + 7.0F, text.name,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        float boxY = y + 18.0F;
        float boxH = 24.0F;
        boolean editing = (editingTextSetting == text);
        RenderUtils.drawSmoothRoundedRect(x, boxY, w, boxH, 6.0F,
                AetherisPalette.rgba(editing ? AetherisPalette.surfaceContainer() : AetherisPalette.surfaceLowest(), (editing ? 0.84F : 0.72F) * alpha));
        String shown = (text.value == null ? "" : text.value) + (editing && ((int) (caretBlinkTime * 2.2F) % 2 == 0) ? "|" : "");
        RenderUtils.drawString(AetherisPalette.monoSm(), x + 8.0F, boxY + boxH * 0.5F,
                truncateToWidth(shown, AetherisPalette.monoSm(), w - 16.0F),
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        contentHitBoxes.add(new HitBox(x, boxY, w, boxH, () -> {
            editingTextSetting = text;
            searchFocused = false;
        }));
        return y + 48.0F;
    }

    private float drawButtonSettingRow(ButtonSetting btn, float x, float y, float w, int mx, int my, float alpha) {
        RenderUtils.drawString(AetherisPalette.bodyMd(), x, y + 10.0F, btn.name,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        float pillW = Math.max(66.0F, AetherisPalette.labelSm().getWidth(btn.label) + 22.0F);
        float pillH = 22.0F;
        float px = x + w - pillW;
        float py = y - 1.0F;
        boolean hover = mx >= px && mx <= px + pillW && my >= py && my <= py + pillH;

        RenderUtils.drawSmoothRoundedRect(px, py, pillW, pillH, pillH * 0.5F,
                AetherisPalette.lerpRgba(AetherisPalette.surfaceLowest(), AetherisPalette.primaryContainer(),
                        hover ? 0.34F : 0.14F, (hover ? 0.90F : 0.80F) * alpha));
        RenderUtils.drawString(AetherisPalette.labelSm(), px + pillW * 0.5F, py + pillH * 0.5F, btn.label,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.CENTER, FontAlignment.CENTER);

        contentHitBoxes.add(new HitBox(px, py, pillW, pillH, () -> {
            SoundUtils.play("clicksound");
            btn.run();
        }));
        return y + 32.0F;
    }

    // -------------------------------------------------------------------------
    // Config Tab (Profiles + Visual Style Switcher + HUD Toggles)
    // -------------------------------------------------------------------------
    private float drawConfigCards(float startX, float startY, float colW, float gap, int mx, int my, float alpha, float dt) {
        float panelEase = AetherisPalette.fluentEase(panelTransition);
        float slideY = (1.0F - panelEase) * 14.0F;
        float a = alpha * panelEase;

        // Card 1: Profiles (matching HTML Config panel)
        List<Profile> profiles = Client.INSTANCE.configManager != null && Client.INSTANCE.configManager.profiles != null
                ? Client.INSTANCE.configManager.profiles : List.of();
        Profile active = Client.INSTANCE.configManager != null ? Client.INSTANCE.configManager.currentProfile : null;
        float profCardH = 16.0F + 30.0F + 12.0F + Math.max(1, profiles.size()) * 44.0F + 12.0F;
        float pX = startX;
        float pY = startY + slideY;

        AetherisPalette.drawAcrylicPanel(pX, pY, colW, profCardH, AetherisPalette.RADIUS_CARD,
                0x11161B, 0.56F * a,
                0xFFFFFF, 0.055F * a,
                0.0F, 0.0F, false);

        float pad = 16.0F;
        RenderUtils.drawString(AetherisPalette.titleSm(), pX + pad, pY + pad + 8.0F, "Profiles",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, a), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawRect(pX + pad, pY + pad + 26.0F, colW - pad * 2.0F, 1.0F,
                AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.22F * a));

        float ry = pY + pad + 38.0F;
        for (Profile prof : profiles) {
            boolean isAct = (prof == active);
            float rowW = colW - pad * 2.0F;
            float rowH = 36.0F;
            RenderUtils.drawSmoothRoundedRect(pX + pad, ry, rowW, rowH, AetherisPalette.RADIUS_SM,
                    AetherisPalette.rgba(isAct ? AetherisPalette.surfaceContainer() : AetherisPalette.surfaceLowest(),
                            (isAct ? 0.78F : 0.58F) * a));
            RenderUtils.drawString(AetherisPalette.labelLg(), pX + pad + 12.0F, ry + rowH * 0.5F, prof.name + ".cfg",
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE, a), FontAlignment.LEFT, FontAlignment.CENTER);

            if (isAct) {
                RenderUtils.drawString(AetherisPalette.monoSm(), pX + pad + rowW - 12.0F, ry + rowH * 0.5F, "Active",
                        AetherisPalette.rgba(AetherisPalette.statusActive(), a), FontAlignment.RIGHT, FontAlignment.CENTER);
            } else {
                float btnW = 54.0F;
                float btnH = 22.0F;
                float bx = pX + pad + rowW - 10.0F - btnW;
                float by = ry + (rowH - btnH) * 0.5F;
                boolean hover = mx >= bx && mx <= bx + btnW && my >= by && my <= by + btnH;
                RenderUtils.drawSmoothRoundedRect(bx, by, btnW, btnH, btnH * 0.5F,
                        AetherisPalette.lerpRgba(AetherisPalette.surfaceLowest(), AetherisPalette.primaryContainer(),
                                hover ? 0.36F : 0.16F, (hover ? 0.90F : 0.80F) * a));
                RenderUtils.drawString(AetherisPalette.labelSm(), bx + btnW * 0.5F, by + btnH * 0.5F, "Load",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE, a), FontAlignment.CENTER, FontAlignment.CENTER);
                contentHitBoxes.add(new HitBox(bx, by, btnW, btnH, () -> {
                    Client.INSTANCE.configManager.loadProfile(prof);
                    Client.INSTANCE.hudProcessor.aetherisHud.pushToast(prof.name + ".cfg loaded",
                            AetherisHudRenderer.ToastVariant.INFO);
                    SoundUtils.play("clicksound");
                }));
            }
            ry += 44.0F;
        }

        // Card 1B (under Profiles): Interactive Low-Saturation Color Palette Swatch Selector
        float palY = pY + profCardH + gap;
        ClientColorPalette[] palettes = ClientColorPalette.values();
        ClientColorPalette activePal = AetherisPalette.activePalette();
        int palCols = 2;
        int palRows = (palettes.length + palCols - 1) / palCols;
        float tileH = 38.0F;
        float tileGap = 8.0F;
        float palCardH = 16.0F + 28.0F + 10.0F + palRows * tileH + (palRows - 1) * tileGap + 16.0F;

        AetherisPalette.drawAcrylicPanel(pX, palY, colW, palCardH, AetherisPalette.RADIUS_CARD,
                0x11161B, 0.56F * a,
                0xFFFFFF, 0.055F * a,
                0.0F, 0.0F, false);

        RenderUtils.drawString(AetherisPalette.titleSm(), pX + pad, palY + pad + 8.0F, "Color Palette",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, a), FontAlignment.LEFT, FontAlignment.CENTER);
        String palRightTag = activePal == ClientColorPalette.WALLPAPER_AUTO
                ? ("WP · " + MenuBackgroundManager.INSTANCE.activePresetDisplayName().toUpperCase(Locale.ROOT))
                : activePal.displayName;
        RenderUtils.drawString(AetherisPalette.monoSm(), pX + colW - pad, palY + pad + 8.0F, palRightTag,
                AetherisPalette.rgba(AetherisPalette.primary(), 0.86F * a), FontAlignment.RIGHT, FontAlignment.CENTER);
        RenderUtils.drawRect(pX + pad, palY + pad + 26.0F, colW - pad * 2.0F, 1.0F,
                AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.22F * a));

        float tileW = (colW - pad * 2.0F - tileGap * (palCols - 1)) / palCols;
        float gridTopY = palY + pad + 36.0F;
        int activePalIdx = activePal.ordinal();
        float targetPalRelX = (activePalIdx % palCols) * (tileW + tileGap);
        float targetPalRelY = (activePalIdx / palCols) * (tileH + tileGap);
        if (paletteTileX < 0.0F) {
            paletteTileX = targetPalRelX;
            paletteTileY = targetPalRelY;
        } else {
            paletteTileX = AetherisPalette.approach(paletteTileX, targetPalRelX, 16.0F, dt);
            paletteTileY = AetherisPalette.approach(paletteTileY, targetPalRelY, 16.0F, dt);
        }

        // Base tile backgrounds
        for (int i = 0; i < palettes.length; i++) {
            int col = i % palCols;
            int row = i / palCols;
            float tx = pX + pad + col * (tileW + tileGap);
            float ty = gridTopY + row * (tileH + tileGap);
            boolean hover = mx >= tx && mx <= tx + tileW && my >= ty && my <= ty + tileH;
            RenderUtils.drawSmoothRoundedRect(tx, ty, tileW, tileH, AetherisPalette.RADIUS_SM,
                    AetherisPalette.rgba(hover ? AetherisPalette.surfaceContainer() : AetherisPalette.surfaceLowest(),
                            (hover ? 0.76F : 0.62F) * a));
        }

        // Smoothly sliding active palette highlight tile (deeper smoked glass lift on switch, zero border)
        RenderUtils.drawSmoothRoundedRect(pX + pad + paletteTileX, gridTopY + paletteTileY, tileW, tileH, AetherisPalette.RADIUS_SM,
                AetherisPalette.lerpRgba(AetherisPalette.surfaceContainer(), AetherisPalette.primaryContainer(),
                        0.28F + 0.12F * paletteBloomAnim, (0.88F + 0.08F * paletteBloomAnim) * a));

        for (int i = 0; i < palettes.length; i++) {
            ClientColorPalette pal = palettes[i];
            int col = i % palCols;
            int row = i / palCols;
            float tx = pX + pad + col * (tileW + tileGap);
            float ty = gridTopY + row * (tileH + tileGap);
            boolean selected = (pal == activePal);
            boolean hover = mx >= tx && mx <= tx + tileW && my >= ty && my <= ty + tileH;

            // Dual-tone low-saturation swatch dots (Wallpaper Auto reflects live active wallpaper Morandi hue)
            ClientColorPalette.MorandiTokens tok = AetherisPalette.previewTokensFor(pal);
            RenderUtils.drawSmoothRoundedRect(tx + 9.0F, ty + (tileH - 14.0F) * 0.5F, 14.0F, 14.0F, 7.0F,
                    AetherisPalette.rgba(tok.primary, a));
            RenderUtils.drawSmoothRoundedRect(tx + 19.0F, ty + (tileH - 10.0F) * 0.5F, 10.0F, 10.0F, 5.0F,
                    AetherisPalette.rgba(tok.primaryContainer, a));

            String label = truncateToWidth(pal.displayName, AetherisPalette.labelSm(), tileW - 40.0F);
            RenderUtils.drawString(AetherisPalette.labelSm(), tx + 35.0F, ty + tileH * 0.5F, label,
                    AetherisPalette.rgba(selected || hover ? AetherisPalette.ON_SURFACE : AetherisPalette.ON_SURFACE_VARIANT, a),
                    FontAlignment.LEFT, FontAlignment.CENTER);

            final ClientColorPalette picked = pal;
            contentHitBoxes.add(new HitBox(tx, ty, tileW, tileH, () -> {
                VisualThemeModule.applyPalette(picked, true);
                paletteBloomAnim = 1.0F;
                SoundUtils.play("clicksound");
            }));
        }

        // Card 2: Visual Theme & HUD Controls + Compact Quick Tools (Cosmetics / Actions / Classic Jello moved out of sidebar)
        VisualThemeModule themeMod = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(VisualThemeModule.class) : null;
        float tX = startX + colW + gap;
        float tY = startY + slideY;
        float themeCardH = themeMod != null ? measureModuleCardHeight(themeMod) : 140.0F;
        if (themeMod != null) {
            drawModuleCard(themeMod, tX, tY, colW, themeCardH, mx, my, a, dt);
        }

        float toolsY = tY + themeCardH + gap;
        float toolsH = 82.0F;
        AetherisPalette.drawAcrylicPanel(tX, toolsY, colW, toolsH, AetherisPalette.RADIUS_CARD,
                0x11161B, 0.56F * a, 0xFFFFFF, 0.055F * a, 0.0F, 0.0F, false);
        RenderUtils.drawString(AetherisPalette.titleSm(), tX + pad, toolsY + pad + 8.0F, "Quick Tools",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, a), FontAlignment.LEFT, FontAlignment.CENTER);
        float btnW3 = (colW - pad * 2.0F - 12.0F) / 3.0F;
        float btnY3 = toolsY + 42.0F;
        float btnH3 = 26.0F;
        String[] toolLabels = {"Cosmetics", "Actions", "Classic Jello"};
        Runnable[] toolActions = {
                () -> client.send(() -> client.setScreen(new io.github.sst.remake.gui.screen.holder.CosmeticsHolder(
                        net.minecraft.text.Text.literal("Cosmetics")))),
                () -> client.send(() -> client.setScreen(new io.github.sst.remake.gui.screen.holder.PlayerMotionHolder(
                        net.minecraft.text.Text.literal("PlayerMotion")))),
                () -> VisualThemeModule.applyTheme(ClientVisualTheme.JELLO, true)
        };
        for (int i = 0; i < 3; i++) {
            float bx = tX + pad + i * (btnW3 + 6.0F);
            boolean hov = mx >= bx && mx <= bx + btnW3 && my >= btnY3 && my <= btnY3 + btnH3;
            RenderUtils.drawSmoothRoundedRect(bx, btnY3, btnW3, btnH3, AetherisPalette.RADIUS_SM,
                    AetherisPalette.lerpRgba(AetherisPalette.surfaceLowest(), AetherisPalette.primaryContainer(),
                            hov ? 0.34F : 0.12F, (hov ? 0.90F : 0.78F) * a));
            RenderUtils.drawString(AetherisPalette.labelSm(), bx + btnW3 * 0.5F, btnY3 + btnH3 * 0.5F, toolLabels[i],
                    AetherisPalette.rgba(hov ? AetherisPalette.ON_SURFACE : AetherisPalette.ON_SURFACE_VARIANT, a),
                    FontAlignment.CENTER, FontAlignment.CENTER);
            Runnable act = toolActions[i];
            contentHitBoxes.add(new HitBox(bx, btnY3, btnW3, btnH3, () -> {
                SoundUtils.play("clicksound");
                act.run();
            }));
        }

        return Math.max(profCardH + gap + palCardH, themeCardH + gap + toolsH);
    }

    /**
     * Renders the feathered upper-body character bust natively INSIDE the ClickGUI left sidebar
     * (clipped to the rounded glass shell — zero awkward external protrusion!), complete with
     * Live2D-style breathing, gentle sway, cursor parallax, and rising musical dust motes.
     */
    private void drawSidebarIntegratedStandee(CharacterStandeeManager.StandeeAsset asset,
                                              float railX, float stageY, float railW, float stageH,
                                              int mx, int my, float alpha) {
        if (stageH < 90.0F || alpha <= 0.02F) return;
        org.newdawn.slick.opengl.texture.Texture bust = asset.activeBustFrame();
        if (bust == null) return;

        float swapEase = AetherisPalette.easeOutBackSoft(standeeSwapAnim);
        float opacity = VisualThemeModule.standeeOpacityFactor() * alpha
                * AetherisPalette.fluentEase(cornerGhostSettle) * MathHelper.clamp(standeeSwapAnim * 1.4F, 0.0F, 1.0F);
        if (opacity <= 0.01F) return;

        float t = (System.nanoTime() - openNs) / 1_000_000_000.0F;
        float breatheScaleY = 1.0F + 0.015F * (float) Math.sin(t * 2.25F);
        float swayDeg = 1.55F * (float) Math.sin(t * 1.25F);
        float normMx = MathHelper.clamp((mx - (railX + railW * 0.5F)) / Math.max(120.0F, shellW * 0.5F), -1.0F, 1.0F);
        float normMy = MathHelper.clamp((my - (stageY + stageH * 0.5F)) / Math.max(120.0F, shellH * 0.5F), -1.0F, 1.0F);
        float px = normMx * 4.2F;
        float py = normMy * 2.4F;
        float settleY = (1.0F - AetherisPalette.fluentEase(cornerGhostSettle)) * 10.0F + (1.0F - swapEase) * 14.0F;

        // Clip cleanly inside the ClickGUI rounded glass shell + left sidebar horizontal bounds
        RenderUtils.beginRoundedStencil(shellX, shellY, shellW, shellH, AetherisPalette.RADIUS_MD);
        ScissorUtils.startScissorRect(railX, stageY - 4.0F, railW, stageH + 6.0F);
        try {
            // 0) Soft low-saturation breathing ambient aura behind shoulders (zero hard rim)
            float auraPulse = 0.09F + 0.04F * (float) Math.sin(t * 1.9F);
            float auraW = railW * 0.78F;
            float auraH = Math.min(130.0F, stageH * 0.62F);
            RenderUtils.drawSmoothRoundedRect(
                    railX + (railW - auraW) * 0.5F, stageY + 18.0F, auraW, auraH, auraW * 0.5F,
                    AetherisPalette.rgba(AetherisPalette.primary(), auraPulse * opacity));

            // 1) 6 whisper-delicate rising low-saturation musical notes, sparkles, and hairpin cubes
            int moteRgb = AetherisPalette.primary();
            for (int i = 0; i < 6; i++) {
                float cycle = ((t * (0.16F + i * 0.03F) + i * 0.19F) % 1.0F);
                float myPos = stageY + stageH - 26.0F - cycle * (stageH - 36.0F);
                float mxPos = railX + 16.0F + ((i * 29.0F) % (railW - 32.0F)) + (float) Math.sin(t * 1.8F + i * 1.9F) * 6.0F;
                float fade = (float) Math.sin(cycle * Math.PI);
                BocchiVectorIcons.drawFloatingNoteMote(mxPos, myPos, 0.85F + (i % 2) * 0.18F,
                        i, moteRgb, 0.38F * fade * opacity);
            }

            // 2) Crisp 2x pre-sharpened feathered upper-body character bust anchored inside lower left rail
            float drawW = Math.min(railW * 0.96F, stageH * asset.bustAspectRatio() * 0.98F);
            float drawH = drawW / Math.max(0.25F, asset.bustAspectRatio());
            float maxH = stageH * 1.04F;
            if (drawH > maxH) {
                drawH = maxH;
                drawW = drawH * asset.bustAspectRatio();
            }
            float bx = Math.round(railX + (railW - drawW) * 0.5F + px);
            float by = Math.round(stageY + Math.max(2.0F, (stageH - drawH) * 0.34F) + py + settleY);

            // Transform around lower-center waist pivot for organic Live2D-style breathing & tilt
            float pivX = bx + drawW * 0.5F;
            float pivY = by + drawH * 0.88F;
            StateManager.pushMatrix();
            StateManager.translatef(pivX, pivY, 0.0F);
            StateManager.rotatef(swayDeg, 0.0F, 0.0F, 1.0F);
            StateManager.scalef(1.0F, breatheScaleY, 1.0F);
            StateManager.translatef(-pivX, -pivY, 0.0F);
            RenderUtils.drawImage(bx, by, drawW, drawH, bust,
                    AetherisPalette.rgba(0xFFFFFF, opacity), false);
            StateManager.popMatrix();

            // 3) Soft lower glass wash + quiet character credit above bottom utility pills
            float washH = 78.0F;
            int topClear = AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.0F);
            int botWash = AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.54F * alpha);
            RenderUtils.drawVerticalGradientRect(
                    Math.round(railX), Math.round(shellY + shellH - washH),
                    Math.round(railX + railW), Math.round(shellY + shellH),
                    topClear, botWash);
            RenderUtils.drawString(AetherisPalette.labelSm(), railX + railW * 0.5F, shellY + shellH - 72.0F,
                    asset.character.fullName.toUpperCase(Locale.ROOT),
                    AetherisPalette.rgba(AetherisPalette.primary(), 0.44F * opacity),
                    FontAlignment.CENTER, FontAlignment.CENTER);
        } finally {
            ScissorUtils.restoreScissor();
            RenderUtils.endRoundedStencil();
        }
    }

    // -------------------------------------------------------------------------
    // Floating Interactive Win11 Acrylic Color Picker Popover (Exact HTML Spec)
    // -------------------------------------------------------------------------
    private void drawColorPickerPopover(float winW, float winH, int mx, int my, float alpha, float dt) {
        popoverW = 276.0F;
        popoverH = 224.0F;
        popoverX = MathHelper.clamp(popoverAnchorX - 90.0F, 16.0F, winW - popoverW - 16.0F);
        popoverY = MathHelper.clamp(popoverAnchorY, 16.0F, winH - popoverH - 16.0F);

        float ease = AetherisPalette.easeOutBackSoft(popoverAnim);
        float scale = 0.90F + 0.10F * ease;

        StateManager.pushMatrix();
        StateManager.translatef(popoverX + popoverW * 0.5F, popoverY + popoverH * 0.5F, 0.0F);
        StateManager.scalef(scale, scale, 1.0F);
        StateManager.translatef(-(popoverX + popoverW * 0.5F), -(popoverY + popoverH * 0.5F), 0.0F);

        AetherisPalette.drawAcrylicPanel(popoverX, popoverY, popoverW, popoverH, AetherisPalette.RADIUS_MD,
                0x0F1419, 0.88F * alpha,
                0xFFFFFF, 0.075F * alpha,
                0.0F, 0.35F * alpha, true);

        float pad = 16.0F;
        float innerW = popoverW - pad * 2.0F;
        float cy = popoverY + pad;

        // Popover Header + Close button
        RenderUtils.drawString(AetherisPalette.titleSm(), popoverX + pad, cy + 8.0F, activeColorLabel,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        float closeX = popoverX + popoverW - pad - 20.0F;
        drawCloseCross(closeX + 10.0F, cy + 8.0F, 4.2F, AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, alpha));
        popoverHitBoxes.add(new HitBox(closeX, cy - 2.0F, 22.0F, 22.0F, this::closeColorPicker));

        cy += 24.0F;
        RenderUtils.drawRect(popoverX + pad, cy, innerW, 1.0F,
                AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.24F * alpha));
        cy += 12.0F;

        // 6 Preset Swatches from the active low-saturation palette (borderless)
        int[] swatches = AetherisPalette.presetSwatches();
        float swGap = 8.0F;
        float swSize = (innerW - swGap * 5.0F) / 6.0F;
        for (int i = 0; i < swatches.length; i++) {
            int presetRgb = swatches[i];
            float sx = popoverX + pad + i * (swSize + swGap);
            RenderUtils.drawSmoothRoundedRect(sx, cy, swSize, 24.0F, 12.0F,
                    AetherisPalette.rgba(presetRgb, alpha));
            popoverHitBoxes.add(new HitBox(sx, cy, swSize, 24.0F, () -> {
                if (activeColorSetting != null) {
                    int a = MathHelper.clamp(Math.round(pickerAlpha * 255.0F), 25, 255);
                    activeColorSetting.setValue((a << 24) | presetRgb);
                    float[] hsb = Color.RGBtoHSB((presetRgb >> 16) & 0xFF, (presetRgb >> 8) & 0xFF, presetRgb & 0xFF, null);
                    pickerHue = hsb[0] * 360.0F;
                    SoundUtils.play("clicksound");
                }
            }));
        }
        cy += 36.0F;

        // Hue Slider
        RenderUtils.drawString(AetherisPalette.labelSm(), popoverX + pad, cy + 6.0F, "Hue",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.monoSm(), popoverX + pad + innerW, cy + 6.0F, Math.round(pickerHue) + "°",
                AetherisPalette.rgba(AetherisPalette.primary(), alpha), FontAlignment.RIGHT, FontAlignment.CENTER);
        AetherisPalette.drawFluentSlider(popoverX + pad, cy + 16.0F, innerW, pickerHue / 360.0F,
                "picker_hue".equals(draggingSlider) ? 1.0F : 0.0F, alpha);
        popoverHitBoxes.add(new HitBox(popoverX + pad - 4.0F, cy + 14.0F, innerW + 8.0F, 20.0F,
                null, "picker_hue", popoverX + pad, innerW));
        cy += 42.0F;

        // Opacity Slider
        RenderUtils.drawString(AetherisPalette.labelSm(), popoverX + pad, cy + 6.0F, "Opacity",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.monoSm(), popoverX + pad + innerW, cy + 6.0F, Math.round(pickerAlpha * 100.0F) + "%",
                AetherisPalette.rgba(AetherisPalette.primary(), alpha), FontAlignment.RIGHT, FontAlignment.CENTER);
        float alphaRatio = MathHelper.clamp((pickerAlpha - 0.10F) / 0.90F, 0.0F, 1.0F);
        AetherisPalette.drawFluentSlider(popoverX + pad, cy + 16.0F, innerW, alphaRatio,
                "picker_alpha".equals(draggingSlider) ? 1.0F : 0.0F, alpha);
        popoverHitBoxes.add(new HitBox(popoverX + pad - 4.0F, cy + 14.0F, innerW + 8.0F, 20.0F,
                null, "picker_alpha", popoverX + pad, innerW));
        cy += 42.0F;

        // Footer preview (#HEX · XX%)
        RenderUtils.drawRect(popoverX + pad, cy, innerW, 1.0F,
                AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.30F * alpha));
        cy += 14.0F;
        String hexPreview = String.format(Locale.US, "#%06X · %d%%",
                activeColorSetting.value & 0x00FFFFFF, Math.round(pickerAlpha * 100.0F));
        RenderUtils.drawString(AetherisPalette.labelSm(), popoverX + pad, cy + 4.0F, "Value",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.monoSm(), popoverX + pad + innerW, cy + 4.0F, hexPreview,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.RIGHT, FontAlignment.CENTER);

        StateManager.popMatrix();
    }

    // -------------------------------------------------------------------------
    // Vector Icons & Utility Helpers
    // -------------------------------------------------------------------------
    private void drawCubeBrandIcon(float cx, float cy, int color) {
        float r = 6.5F;
        AetherisPalette.drawVectorStroke(new float[]{
                cx, cy - r, cx + r * 0.86F, cy - r * 0.45F, cx + r * 0.86F, cy + r * 0.45F,
                cx, cy + r, cx - r * 0.86F, cy + r * 0.45F, cx - r * 0.86F, cy - r * 0.45F
        }, true, 1.25F, color);
        AetherisPalette.drawVectorStroke(new float[]{cx - r * 0.86F, cy - r * 0.45F, cx, cy, cx + r * 0.86F, cy - r * 0.45F}, false, 1.2F, color);
        AetherisPalette.drawVectorStroke(new float[]{cx, cy, cx, cy + r}, false, 1.2F, color);
    }

    private void drawCategoryIcon(float cx, float cy, String key, int color) {
        int drawColor = color;
        if ("record".equalsIgnoreCase(key) && io.github.sst.remake.record.ClientRecorderManager.INSTANCE.isRecording()) {
            drawColor = (color & 0xFF000000) | 0xE06C75;
        }
        if (AetherisMaterialIcons.draw(AetherisMaterialIcons.categoryKeyIcon(key), cx, cy, 15.0F, drawColor)) {
            return;
        }
        switch (key) {
            case "combat" -> {
                AetherisPalette.drawCircleOutline(cx, cy, 5.2F, 1.25F, color);
                RenderUtils.drawRect(cx - 7.5F, cy - 0.6F, 3.0F, 1.2F, color);
                RenderUtils.drawRect(cx + 4.5F, cy - 0.6F, 3.0F, 1.2F, color);
                RenderUtils.drawRect(cx - 0.6F, cy - 7.5F, 1.2F, 3.0F, color);
                RenderUtils.drawRect(cx - 0.6F, cy + 4.5F, 1.2F, 3.0F, color);
            }
            case "player" -> {
                AetherisPalette.drawCircleOutline(cx, cy - 2.6F, 2.8F, 1.25F, color);
                AetherisPalette.drawVectorStroke(new float[]{cx - 5.2F, cy + 5.5F, cx - 3.6F, cy + 2.2F, cx + 3.6F, cy + 2.2F, cx + 5.2F, cy + 5.5F}, false, 1.25F, color);
            }
            case "item" -> {
                RenderUtils.drawSmoothRoundedOutline(cx - 5.5F, cy - 4.5F, 11.0F, 9.5F, 2.0F, 1.2F, color);
                RenderUtils.drawRect(cx - 5.5F, cy - 1.5F, 11.0F, 1.2F, color);
                RenderUtils.drawRect(cx - 2.0F, cy + 1.0F, 4.0F, 1.2F, color);
            }
            case "render", "world_render" -> {
                AetherisPalette.drawVectorStroke(new float[]{cx - 6.5F, cy, cx - 2.5F, cy - 4.0F, cx + 2.5F, cy - 4.0F, cx + 6.5F, cy, cx + 2.5F, cy + 4.0F, cx - 2.5F, cy + 4.0F}, true, 1.2F, color);
                AetherisPalette.drawCircleOutline(cx, cy, 2.0F, 1.2F, color);
            }
            case "config" -> {
                AetherisPalette.drawVectorStroke(new float[]{cx - 6.0F, cy - 4.5F, cx - 1.5F, cy - 4.5F, cx, cy - 2.8F, cx + 6.0F, cy - 2.8F, cx + 6.0F, cy + 4.8F, cx - 6.0F, cy + 4.8F}, true, 1.2F, color);
            }
            case "music" -> {
                RenderUtils.drawSmoothRoundedRect(cx - 5.2F, cy + 1.4F, 4.0F, 3.2F, 1.6F, color);
                RenderUtils.drawSmoothRoundedRect(cx + 1.0F, cy + 0.2F, 4.0F, 3.2F, 1.6F, color);
                RenderUtils.drawRect(cx - 2.2F, cy - 5.2F, 1.4F, 7.6F, color);
                RenderUtils.drawRect(cx + 3.8F, cy - 6.2F, 1.4F, 7.6F, color);
                RenderUtils.drawRect(cx - 2.2F, cy - 6.0F, 7.4F, 1.8F, color);
            }
            case "record" -> {
                AetherisPalette.drawCircleOutline(cx, cy, 5.4F, 1.25F, color);
                RenderUtils.drawSmoothRoundedRect(cx - 2.5F, cy - 2.5F, 5.0F, 5.0F, 2.5F, drawColor);
            }
            default -> {
                RenderUtils.drawSmoothRoundedOutline(cx - 5.0F, cy - 5.0F, 10.0F, 10.0F, 2.5F, 1.2F, color);
                RenderUtils.drawSmoothRoundedRect(cx - 1.5F, cy - 1.5F, 3.0F, 3.0F, 1.5F, color);
            }
        }
    }

    private void drawSearchIcon(float cx, float cy, int color) {
        if (AetherisMaterialIcons.draw("search", cx, cy, 14.5F, color)) return;
        AetherisPalette.drawCircleOutline(cx - 1.2F, cy - 1.2F, 4.6F, 1.3F, color);
        AetherisPalette.drawVectorStroke(new float[]{cx + 2.2F, cy + 2.2F, cx + 5.6F, cy + 5.6F}, false, 1.4F, color);
    }

    private void drawSaveIcon(float cx, float cy, int color) {
        if (AetherisMaterialIcons.draw("save", cx, cy, 14.5F, color)) return;
        RenderUtils.drawSmoothRoundedOutline(cx - 5.0F, cy - 5.5F, 10.0F, 11.0F, 1.5F, 1.25F, color);
        RenderUtils.drawRect(cx - 2.6F, cy - 5.0F, 5.2F, 3.2F, color);
        RenderUtils.drawRect(cx - 2.8F, cy + 1.0F, 5.6F, 3.2F, color);
    }

    private void drawCloseCross(float cx, float cy, float r, int color) {
        AetherisPalette.drawVectorStroke(new float[]{cx - r, cy - r, cx + r, cy + r}, false, 1.35F, color);
        AetherisPalette.drawVectorStroke(new float[]{cx + r, cy - r, cx - r, cy + r}, false, 1.35F, color);
    }

    private static List<String> getDropdownLabels(Setting<?> setting) {
        if (setting instanceof DropdownSetting ds) return ds.getModeLabels();
        if (setting instanceof ModeSetting ms) return ms.modes;
        return List.of();
    }

    private static int getDropdownIndex(Setting<?> setting) {
        if (setting instanceof DropdownSetting ds) return ds.getModeIndex();
        if (setting instanceof ModeSetting ms) return ms.getModeIndex();
        return 0;
    }

    private static void setDropdownIndex(Setting<?> setting, int idx) {
        if (setting instanceof DropdownSetting ds) ds.setModeByIndex(idx);
        else if (setting instanceof ModeSetting ms) ms.setModeByIndex(idx);
    }

    private static String formatSliderValue(SliderSetting s) {
        int places = MathHelper.clamp(s.getPlaces(), 0, 2);
        return String.format(Locale.US, "%." + places + "f", s.value);
    }

    private static String truncateToWidth(String text, org.newdawn.slick.opengl.font.TrueTypeFont font, float maxW) {
        if (text == null || font.getWidth(text) <= maxW) return text == null ? "" : text;
        StringBuilder sb = new StringBuilder(text);
        while (sb.length() > 1 && font.getWidth(sb + "…") > maxW) {
            sb.setLength(sb.length() - 1);
        }
        return sb + "…";
    }
}
