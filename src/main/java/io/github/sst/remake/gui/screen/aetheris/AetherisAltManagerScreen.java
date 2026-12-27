package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.alt.Account;
import io.github.sst.remake.data.alt.AccountBan;
import io.github.sst.remake.data.alt.AccountCompareType;
import io.github.sst.remake.data.alt.AccountSorter;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.shader.ShaderUtils;
import io.github.sst.remake.util.system.io.audio.SoundUtils;
import io.github.sst.remake.gui.screen.holder.JelloMainMenuHolder;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import org.newdawn.slick.opengl.texture.Texture;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Jello Next (Aetheris) Frosted-Glass Alt Manager:
 * - Matches AetherisClickGuiScreen's exact Win11 Fluent Acrylic Gaussian-blur window aesthetic & animations
 * - Preserves 100% of existing AccountManager / AccountStorage / AccountSorter / Microsoft Web Login logic
 * - Strictly isolated to Jello Next mode (Classic Jello keeps its original AltManagerScreen untouched)
 */
public class AetherisAltManagerScreen extends Screen implements IMinecraft {
    private static final class HitBox {
        final float x, y, w, h;
        final Runnable onLeftClick;
        final Runnable onRightClick;

        HitBox(float x, float y, float w, float h, Runnable onLeftClick) {
            this(x, y, w, h, onLeftClick, null);
        }

        HitBox(float x, float y, float w, float h, Runnable onLeftClick, Runnable onRightClick) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.onLeftClick = onLeftClick;
            this.onRightClick = onRightClick;
        }

        boolean contains(float mx, float my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private static final AccountCompareType[] SORT_TYPES = {
            AccountCompareType.ADDED,
            AccountCompareType.ALPHABETICAL,
            AccountCompareType.LAST_USED,
            AccountCompareType.USE_COUNT,
            AccountCompareType.BANS
    };
    private static final String[] SORT_LABELS = {
            "Date Added", "Alphabetical", "Last Used", "Use Count", "Bans"
    };
    private static final SimpleDateFormat DATE_FMT = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);

    private long lastFrameNs = 0L;
    private float openProgress = 0.0F;
    private boolean closing = false;
    private float caretTime = 0.0F;

    private int sortIndex = 0;
    private float activeSortPillY = -1.0F;
    private String searchQuery = "";
    private boolean searchFocused = false;
    private float searchFocusAnim = 0.0F;

    private float scrollY = 0.0F;
    private float targetScrollY = 0.0F;
    private float maxScrollY = 0.0F;

    private List<Account> displayedAccounts = new ArrayList<>();
    private Account selectedAccount = null;
    private volatile Account loggingInAccount = null;
    private String statusMessage = "";
    private boolean statusError = false;
    private long statusUntilMs = 0L;

    // Modals: Add Account (Microsoft Web Login + Offline quick-add) & Delete Confirm
    private boolean addModalOpen = false;
    private float addModalAnim = 0.0F;
    private String offlineInput = "";
    private boolean offlineInputFocused = false;

    private Account pendingDeleteAccount = null;
    private float deleteModalAnim = 0.0F;

    private final Map<Account, Float> rowHoverAnims = new HashMap<>();
    private final List<HitBox> chromeHitBoxes = new ArrayList<>();
    private final List<HitBox> listHitBoxes = new ArrayList<>();
    private final List<HitBox> modalHitBoxes = new ArrayList<>();

    private float listClipX, listClipY, listClipW, listClipH;
    private float modalBoxX, modalBoxY, modalBoxW, modalBoxH;

    public AetherisAltManagerScreen() {
        super("AetherisAltManager");
        ShaderUtils.applyBlurShader();
        ShaderUtils.setShaderRadiusRounded(0.0F);
        refreshAccounts();
        if (Client.INSTANCE.accountStorage != null && Client.INSTANCE.accountStorage.currentAccount != null) {
            selectedAccount = Client.INSTANCE.accountStorage.currentAccount;
        } else if (!displayedAccounts.isEmpty()) {
            selectedAccount = displayedAccounts.get(0);
        }
    }

    private void refreshAccounts() {
        AccountCompareType type = SORT_TYPES[MathHelper.clamp(sortIndex, 0, SORT_TYPES.length - 1)];
        displayedAccounts = new ArrayList<>(AccountSorter.sortByInputAltAccounts(type, "", searchQuery));
        if (selectedAccount != null && !displayedAccounts.contains(selectedAccount)) {
            selectedAccount = displayedAccounts.isEmpty() ? null : displayedAccounts.get(0);
        }
    }

    private void setStatus(String msg, boolean error) {
        this.statusMessage = msg != null ? msg : "";
        this.statusError = error;
        this.statusUntilMs = System.currentTimeMillis() + 3400L;
    }

    private void loginAccount(Account account) {
        if (account == null || loggingInAccount != null) return;
        loggingInAccount = account;
        selectedAccount = account;
        setStatus("Logging into " + account.name + "...", false);
        Client.INSTANCE.accountManager.getAuthExecutor().execute(() -> {
            boolean success = Client.INSTANCE.accountManager.login(account);
            this.addRunnable(() -> {
                loggingInAccount = null;
                if (success) {
                    account.lastUsed = System.currentTimeMillis();
                    Client.INSTANCE.accountStorage.saveAlts();
                    SoundUtils.play("connect");
                    setStatus("Logged in as " + account.name, false);
                    refreshAccounts();
                } else {
                    SoundUtils.play("error");
                    String reason = (account.tokenValidationMessage != null && !account.tokenValidationMessage.isBlank())
                            ? account.tokenValidationMessage
                            : "Authentication failed";
                    setStatus(reason, true);
                }
            });
        });
    }

    private void triggerWebLogin() {
        addModalOpen = false;
        offlineInputFocused = false;
        setStatus("Opened Microsoft web login in browser...", false);
        SoundUtils.play("clicksound");
        Client.INSTANCE.accountManager.processWebLogin(() -> {
            refreshAccounts();
            if (Client.INSTANCE.accountStorage != null && !Client.INSTANCE.accountStorage.accounts.isEmpty()) {
                selectedAccount = Client.INSTANCE.accountStorage.accounts.get(Client.INSTANCE.accountStorage.accounts.size() - 1);
            }
            setStatus("Microsoft account added!", false);
            SoundUtils.play("connect");
        });
    }

    private void addOfflineAccount() {
        String trimmed = offlineInput.trim();
        if (trimmed.isEmpty()) {
            SoundUtils.play("error");
            setStatus("Enter a username first", true);
            return;
        }
        Account acc = new Account(trimmed, "", Account.STEVE_UUID);
        Client.INSTANCE.accountStorage.add(acc);
        Client.INSTANCE.accountStorage.saveAlts();
        offlineInput = "";
        offlineInputFocused = false;
        addModalOpen = false;
        refreshAccounts();
        selectedAccount = acc;
        loginAccount(acc);
    }

    private void requestCloseToMenu() {
        if (!closing) {
            closing = true;
            SoundUtils.play("clicksound");
        }
    }

    @Override
    public void onScroll(float scroll) {
        if (closing || addModalOpen || pendingDeleteAccount != null) return;
        targetScrollY = MathHelper.clamp(targetScrollY - scroll * 38.0F, 0.0F, Math.max(0.0F, maxScrollY));
    }

    @Override
    public boolean onMouseDown(int mouseX, int mouseY, int mouseButton) {
        if (closing) return true;
        if (mouseButton != 0 && mouseButton != 1) return super.onMouseDown(mouseX, mouseY, mouseButton);

        // 1) Active modal captures input first
        if ((addModalOpen && addModalAnim > 0.15F) || (pendingDeleteAccount != null && deleteModalAnim > 0.15F)) {
            if (mouseX >= modalBoxX && mouseX <= modalBoxX + modalBoxW && mouseY >= modalBoxY && mouseY <= modalBoxY + modalBoxH) {
                offlineInputFocused = false;
                for (HitBox hb : modalHitBoxes) {
                    if (hb.contains(mouseX, mouseY)) {
                        if (mouseButton == 0 && hb.onLeftClick != null) hb.onLeftClick.run();
                        return true;
                    }
                }
                return true;
            } else {
                addModalOpen = false;
                pendingDeleteAccount = null;
                offlineInputFocused = false;
                return true;
            }
        }

        searchFocused = false;

        // 2) Scrollable account list hitboxes
        if (mouseX >= listClipX && mouseX <= listClipX + listClipW && mouseY >= listClipY && mouseY <= listClipY + listClipH) {
            for (HitBox hb : listHitBoxes) {
                if (hb.contains(mouseX, mouseY)) {
                    if (mouseButton == 0 && hb.onLeftClick != null) hb.onLeftClick.run();
                    else if (mouseButton == 1 && hb.onRightClick != null) hb.onRightClick.run();
                    return true;
                }
            }
        }

        // 3) Chrome & details hitboxes
        for (HitBox hb : chromeHitBoxes) {
            if (hb.contains(mouseX, mouseY)) {
                if (mouseButton == 0 && hb.onLeftClick != null) hb.onLeftClick.run();
                else if (mouseButton == 1 && hb.onRightClick != null) hb.onRightClick.run();
                return true;
            }
        }
        return true;
    }

    @Override
    public void keyPressed(int keyCode) {
        if (closing) return;
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (addModalOpen || pendingDeleteAccount != null) {
                addModalOpen = false;
                pendingDeleteAccount = null;
                offlineInputFocused = false;
                return;
            }
            if (searchFocused && !searchQuery.isEmpty()) {
                searchQuery = "";
                refreshAccounts();
                return;
            }
            requestCloseToMenu();
            return;
        }
        if (addModalOpen && offlineInputFocused) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !offlineInput.isEmpty()) {
                offlineInput = offlineInput.substring(0, offlineInput.length() - 1);
            } else if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                addOfflineAccount();
            }
            return;
        }
        if (searchFocused) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !searchQuery.isEmpty()) {
                searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                refreshAccounts();
            } else if (keyCode == GLFW.GLFW_KEY_ENTER) {
                searchFocused = false;
            }
            return;
        }
        super.keyPressed(keyCode);
    }

    @Override
    public void charTyped(char typed) {
        if (closing || typed < 32 || typed == 127) return;
        if (addModalOpen && offlineInputFocused) {
            if (offlineInput.length() < 16 && (Character.isLetterOrDigit(typed) || typed == '_')) {
                offlineInput += typed;
            }
            return;
        }
        if (searchFocused) {
            if (searchQuery.length() < 28) {
                searchQuery += typed;
                refreshAccounts();
            }
        }
    }

    @Override
    public void draw(float partialTicks) {
        long nowNs = System.nanoTime();
        float dt = lastFrameNs == 0L ? 0.016F : MathHelper.clamp((nowNs - lastFrameNs) / 1_000_000_000.0F, 0.001F, 0.08F);
        lastFrameNs = nowNs;
        caretTime += dt;

        openProgress = AetherisPalette.approach(openProgress, closing ? 0.0F : 1.0F, closing ? 15.0F : 12.0F, dt);
        if (closing && openProgress <= 0.02F) {
            ShaderUtils.resetShader();
            client.setScreen(new JelloMainMenuHolder());
            return;
        }

        float ease = AetherisPalette.fluentEase(openProgress);
        ShaderUtils.setShaderRadiusRounded(18.0F * ease);

        searchFocusAnim = AetherisPalette.approach(searchFocusAnim, searchFocused ? 1.0F : 0.0F, 14.0F, dt);
        addModalAnim = AetherisPalette.approach(addModalAnim, addModalOpen ? 1.0F : 0.0F, 14.0F, dt);
        deleteModalAnim = AetherisPalette.approach(deleteModalAnim, pendingDeleteAccount != null ? 1.0F : 0.0F, 14.0F, dt);
        scrollY = AetherisPalette.approach(scrollY, targetScrollY, 15.0F, dt);

        int winW = Math.max(1, this.getWidth());
        int winH = Math.max(1, this.getHeight());
        int mx = this.getMouseX();
        int my = this.getMouseY();

        chromeHitBoxes.clear();
        listHitBoxes.clear();
        modalHitBoxes.clear();

        // 1) Active Jello Next wallpaper + atmospheric dark scrim (identical backdrop harmony to MainMenu & ClickGUI)
        MenuBackgroundManager.BackgroundPreset bgPreset = MenuBackgroundManager.INSTANCE.activePreset();
        Texture bgTex = bgPreset != null ? bgPreset.fullTexture() : null;
        if (bgTex != null) {
            float tw = Math.max(1.0F, bgTex.getImageWidth());
            float th = Math.max(1.0F, bgTex.getImageHeight());
            float cover = Math.max((float) winW / tw, (float) winH / th);
            float dw = tw * cover;
            float dh = th * cover;
            RenderUtils.drawImage((winW - dw) * 0.5F, (winH - dh) * 0.5F, dw, dh, bgTex, 0xFFFFFFFF);
        } else {
            RenderUtils.drawRect(0.0F, 0.0F, winW, winH, 0xFF0E1117);
        }
        RenderUtils.drawRect(0.0F, 0.0F, winW, winH, AetherisPalette.rgba(0x090B10, 0.48F * ease));

        // 2) Main ClickGUI-styled Win11 Fluent Acrylic Frosted Glass Shell
        float shellW = Math.min(920.0F, winW - 64.0F);
        float shellH = Math.min(580.0F, winH - 64.0F);
        float shellX = Math.round((winW - shellW) * 0.5F);
        float shellY = Math.round((winH - shellH) * 0.5F);
        float scale = 0.96F + 0.04F * AetherisPalette.easeOutBackSoft(openProgress);

        StateManager.pushMatrix();
        StateManager.translatef(winW * 0.5F, winH * 0.5F, 0.0F);
        StateManager.scalef(scale, scale, 1.0F);
        StateManager.translatef(-winW * 0.5F, -winH * 0.5F, 0.0F);

        AetherisPalette.drawAcrylicPanel(shellX, shellY, shellW, shellH, AetherisPalette.RADIUS_MD,
                VisualThemeModule.hudBgRgb(), Math.max(0.60F, VisualThemeModule.hudBgAlphaFactor()) * ease,
                0, 0.0F, 0.0F, 0.44F * ease, true);

        float railW = 186.0F;
        float headerH = 60.0F;

        // Left Rail darker smoked backdrop
        RenderUtils.beginRoundedStencil(shellX, shellY, shellW, shellH, AetherisPalette.RADIUS_MD);
        try {
            RenderUtils.drawRect(shellX, shellY, railW, shellH, AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.48F * ease));
            RenderUtils.drawRect(shellX + railW, shellY, 1.0F, shellH, AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.24F * ease));
            RenderUtils.drawRect(shellX + railW, shellY + headerH, shellW - railW, 1.0F, AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.24F * ease));
        } finally {
            RenderUtils.endRoundedStencil();
        }

        drawLeftRail(shellX, shellY, railW, shellH, mx, my, ease, dt);
        drawHeaderBar(shellX + railW, shellY, shellW - railW, headerH, mx, my, ease);

        float bodyX = shellX + railW + 18.0F;
        float bodyY = shellY + headerH + 16.0F;
        float bodyW = shellW - railW - 36.0F;
        float bodyH = shellH - headerH - 32.0F;

        float listW = Math.round(bodyW * 0.58F);
        float detailGap = 16.0F;
        float detailX = bodyX + listW + detailGap;
        float detailW = bodyW - listW - detailGap;

        drawAccountList(bodyX, bodyY, listW, bodyH, mx, my, ease, dt);
        drawDetailPanel(detailX, bodyY, detailW, bodyH, mx, my, ease);

        StateManager.popMatrix();

        // 3) Modals on top
        if (addModalAnim > 0.015F) {
            drawAddAccountModal(winW, winH, mx, my, AetherisPalette.fluentEase(addModalAnim) * ease);
        } else if (deleteModalAnim > 0.015F && pendingDeleteAccount != null) {
            drawDeleteConfirmModal(winW, winH, mx, my, AetherisPalette.fluentEase(deleteModalAnim) * ease);
        }
    }

    private void drawLeftRail(float rx, float ry, float rw, float rh, int mx, int my, float alpha, float dt) {
        // Brand Header
        CharacterStandeeManager.Character ch = CharacterStandeeManager.INSTANCE.resolveActiveCharacter();
        if (ch != null) {
            BocchiVectorIcons.drawCharacterEmblem(rx + 28.0F, ry + 30.0F, 22.0F, ch, alpha);
        }
        RenderUtils.drawString(AetherisPalette.headlineMd(), rx + 48.0F, ry + 30.0F, "Jello",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        // Sort section label
        RenderUtils.drawString(AetherisPalette.labelSm(), rx + 18.0F, ry + 76.0F, "SORT BY",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.65F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        float itemH = 34.0F;
        float itemGap = 4.0F;
        float startY = ry + 92.0F;
        float targetPillY = startY + sortIndex * (itemH + itemGap);
        activeSortPillY = activeSortPillY < 0.0F ? targetPillY : AetherisPalette.approach(activeSortPillY, targetPillY, 16.0F, dt);

        // Gliding active tab highlight + accent rail pill
        RenderUtils.drawSmoothRoundedRect(rx + 12.0F, activeSortPillY, rw - 24.0F, itemH, 8.0F,
                AetherisPalette.rgba(AetherisPalette.surfaceHigh(), 0.62F * alpha));
        RenderUtils.drawSmoothRoundedRect(rx + 12.0F, activeSortPillY + 9.0F, 3.0F, itemH - 18.0F, 1.5F,
                AetherisPalette.rgba(AetherisPalette.primary(), alpha));

        for (int i = 0; i < SORT_LABELS.length; i++) {
            float iy = startY + i * (itemH + itemGap);
            boolean active = (i == sortIndex);
            boolean hover = mx >= rx + 12.0F && mx <= rx + rw - 12.0F && my >= iy && my <= iy + itemH;
            if (!active && hover) {
                RenderUtils.drawSmoothRoundedRect(rx + 12.0F, iy, rw - 24.0F, itemH, 8.0F,
                        AetherisPalette.rgba(AetherisPalette.surfaceContainer(), 0.42F * alpha));
            }
            RenderUtils.drawString(AetherisPalette.bodyMd(), rx + 26.0F, iy + itemH * 0.5F, SORT_LABELS[i],
                    AetherisPalette.rgba(active || hover ? AetherisPalette.ON_SURFACE : AetherisPalette.ON_SURFACE_VARIANT, alpha),
                    FontAlignment.LEFT, FontAlignment.CENTER);
            final int idx = i;
            chromeHitBoxes.add(new HitBox(rx + 12.0F, iy, rw - 24.0F, itemH, () -> {
                if (sortIndex != idx) {
                    sortIndex = idx;
                    refreshAccounts();
                    SoundUtils.play("clicksound");
                }
            }));
        }

        // Active Session card at bottom above Back button
        float backH = 34.0F;
        float backY = ry + rh - 16.0F - backH;
        float sessH = 48.0F;
        float sessY = backY - 10.0F - sessH;

        RenderUtils.drawSmoothRoundedRect(rx + 12.0F, sessY, rw - 24.0F, sessH, 9.0F,
                AetherisPalette.rgba(AetherisPalette.surfaceContainer(), 0.58F * alpha));
        RenderUtils.drawString(AetherisPalette.labelSm(), rx + 22.0F, sessY + 15.0F, "ACTIVE SESSION",
                AetherisPalette.rgba(AetherisPalette.primary(), 0.85F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        String curUser = (client.getSession() != null && client.getSession().getUsername() != null)
                ? client.getSession().getUsername() : "Offline";
        RenderUtils.drawString(AetherisPalette.labelLg(), rx + 22.0F, sessY + 33.0F, curUser,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        // Back to Main Menu button
        boolean backHover = mx >= rx + 12.0F && mx <= rx + rw - 12.0F && my >= backY && my <= backY + backH;
        RenderUtils.drawSmoothRoundedRect(rx + 12.0F, backY, rw - 24.0F, backH, 9.0F,
                AetherisPalette.rgba(backHover ? AetherisPalette.surfaceHigh() : AetherisPalette.surfaceContainer(), (backHover ? 0.82F : 0.58F) * alpha));
        RenderUtils.drawString(AetherisPalette.bodyMd(), rx + rw * 0.5F, backY + backH * 0.5F, "Back to Menu",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
        chromeHitBoxes.add(new HitBox(rx + 12.0F, backY, rw - 24.0F, backH, this::requestCloseToMenu));
    }

    private void drawHeaderBar(float hx, float hy, float hw, float hh, int mx, int my, float alpha) {
        float midY = hy + hh * 0.5F;
        RenderUtils.drawString(AetherisPalette.headlineMd(), hx + 20.0F, midY, "Alt Manager",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        String countTag = displayedAccounts.size() + " alts";
        float tagX = hx + 20.0F + AetherisPalette.headlineMd().getWidth("Alt Manager") + 10.0F;
        float tagW = AetherisPalette.labelSm().getWidth(countTag) + 14.0F;
        RenderUtils.drawSmoothRoundedRect(tagX, midY - 10.0F, tagW, 20.0F, 10.0F,
                AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.72F * alpha));
        RenderUtils.drawString(AetherisPalette.labelSm(), tagX + tagW * 0.5F, midY, countTag,
                AetherisPalette.rgba(AetherisPalette.primary(), 0.90F * alpha), FontAlignment.CENTER, FontAlignment.CENTER);

        // Add Account smoke button on right
        float addW = 108.0F;
        float addH = 30.0F;
        float addX = hx + hw - 18.0F - addW;
        float addY = midY - addH * 0.5F;
        boolean addHover = mx >= addX && mx <= addX + addW && my >= addY && my <= addY + addH;
        AetherisPalette.drawSmokePillWithTextZone(addX, addY, addW, addH, addH * 0.5F, AetherisPalette.primary(),
                (addHover ? 0.98F : 0.86F) * alpha, 1.4F, 0.14F, 0.22F, 0.86F, 0.78F);
        RenderUtils.drawString(AetherisPalette.labelLg(), addX + addW * 0.5F, midY, "+ Add Alt",
                AetherisPalette.rgba(0xFFFFFF, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
        chromeHitBoxes.add(new HitBox(addX, addY, addW, addH, () -> {
            addModalOpen = true;
            pendingDeleteAccount = null;
            offlineInputFocused = false;
            SoundUtils.play("clicksound");
        }));

        // Pill Search Box
        float searchW = Math.min(220.0F, Math.max(130.0F, addX - (tagX + tagW + 22.0F)));
        float searchH = 30.0F;
        float searchX = addX - 12.0F - searchW;
        float searchY = midY - searchH * 0.5F;
        RenderUtils.drawSmoothRoundedRect(searchX, searchY, searchW, searchH, searchH * 0.5F,
                AetherisPalette.rgba(AetherisPalette.surfaceLowest(), (0.68F + 0.16F * searchFocusAnim) * alpha));
        if (searchFocusAnim > 0.05F) {
            RenderUtils.drawSmoothRoundedOutline(searchX, searchY, searchW, searchH, searchH * 0.5F, 1.0F,
                    AetherisPalette.rgba(AetherisPalette.primary(), 0.55F * searchFocusAnim * alpha));
        }

        String shown = searchQuery.isEmpty() && !searchFocused ? "Search accounts..." : searchQuery;
        int txtCol = searchQuery.isEmpty() && !searchFocused
                ? AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.65F * alpha)
                : AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha);
        RenderUtils.drawString(AetherisPalette.labelSm(), searchX + 14.0F, midY, shown, txtCol,
                FontAlignment.LEFT, FontAlignment.CENTER);
        if (searchFocused && ((int) (caretTime * 2.0F) % 2 == 0)) {
            float cx = searchX + 14.0F + AetherisPalette.labelSm().getWidth(searchQuery) + 1.0F;
            RenderUtils.drawRect(cx, midY - 6.0F, 1.2F, 12.0F, AetherisPalette.rgba(AetherisPalette.primary(), alpha));
        }
        chromeHitBoxes.add(new HitBox(searchX, searchY, searchW, searchH, () -> {
            searchFocused = true;
            SoundUtils.play("clicksound");
        }));
    }

    private void drawAccountList(float x, float y, float w, float h, int mx, int my, float alpha, float dt) {
        listClipX = x;
        listClipY = y;
        listClipW = w;
        listClipH = h;

        ScissorUtils.startScissorRect(x, y, w, h);
        try {
            if (displayedAccounts.isEmpty()) {
                RenderUtils.drawString(AetherisPalette.bodyMd(), x + w * 0.5F, y + h * 0.45F,
                        searchQuery.isEmpty() ? "No accounts saved yet" : "No matching accounts",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.78F * alpha),
                        FontAlignment.CENTER, FontAlignment.CENTER);
                RenderUtils.drawString(AetherisPalette.labelSm(), x + w * 0.5F, y + h * 0.45F + 22.0F,
                        "Click '+ Add Alt' to sign in with Microsoft or add an offline username",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.52F * alpha),
                        FontAlignment.CENTER, FontAlignment.CENTER);
                maxScrollY = 0.0F;
                return;
            }

            float rowH = 62.0F;
            float rowGap = 8.0F;
            float curY = Math.round(y - scrollY);
            Account currentAcc = Client.INSTANCE.accountStorage != null ? Client.INSTANCE.accountStorage.currentAccount : null;

            for (Account acc : displayedAccounts) {
                if (curY + rowH >= y - 10.0F && curY <= y + h + 10.0F) {
                    boolean hovered = mx >= x && mx <= x + w && my >= curY && my <= curY + rowH
                            && my >= y && my <= y + h && !addModalOpen && pendingDeleteAccount == null;
                    float hAnim = AetherisPalette.approach(rowHoverAnims.getOrDefault(acc, 0.0F), hovered ? 1.0F : 0.0F, 14.0F, dt);
                    rowHoverAnims.put(acc, hAnim);

                    boolean isSelected = (acc == selectedAccount);
                    boolean isCurrent = (acc == currentAcc);
                    boolean isLoading = (acc == loggingInAccount);

                    int cardBg = isSelected ? AetherisPalette.surfaceHigh() : AetherisPalette.surfaceContainer();
                    float cardA = (isSelected ? 0.74F : (0.50F + 0.14F * hAnim)) * alpha;
                    RenderUtils.drawSmoothRoundedRect(x, curY, w, rowH, AetherisPalette.RADIUS_CARD,
                            AetherisPalette.rgba(cardBg, cardA));

                    if (isSelected) {
                        RenderUtils.drawSmoothRoundedRect(x + 4.0F, curY + 14.0F, 3.0F, rowH - 28.0F, 1.5F,
                                AetherisPalette.rgba(AetherisPalette.primary(), alpha));
                    }

                    // Head Avatar
                    float avSize = 38.0F;
                    float avX = x + 15.0F;
                    float avY = curY + (rowH - avSize) * 0.5F;
                    Texture headTex = acc.setHeadTexture();
                    RenderUtils.beginRoundedStencil(avX, avY, avSize, avSize, 8.0F);
                    try {
                        if (headTex != null) {
                            RenderUtils.drawImage(avX, avY, avSize, avSize, headTex, AetherisPalette.rgba(0xFFFFFF, alpha));
                        } else {
                            RenderUtils.drawRect(avX, avY, avSize, avSize, AetherisPalette.rgba(AetherisPalette.surfaceLowest(), alpha));
                        }
                    } finally {
                        RenderUtils.endRoundedStencil();
                    }

                    // Username + Account Type subtitle
                    float tx = avX + avSize + 12.0F;
                    RenderUtils.drawString(AetherisPalette.titleSm(), tx, curY + 22.0F, acc.name,
                            AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

                    boolean offline = acc.token == null || acc.token.isBlank();
                    String sub = isLoading ? "Signing in..."
                            : (acc.invalidToken ? "Token expired"
                            : (offline ? "Offline Account" : "Microsoft Account"));
                    int subRgb = acc.invalidToken ? 0xEB848E
                            : (isCurrent ? AetherisPalette.STATUS_ACTIVE : AetherisPalette.ON_SURFACE_VARIANT);
                    RenderUtils.drawString(AetherisPalette.labelSm(), tx, curY + 42.0F, sub,
                            AetherisPalette.rgba(subRgb, 0.88F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);

                    // Active badge on right
                    if (isCurrent) {
                        String tag = "ACTIVE";
                        float tw = AetherisPalette.labelSm().getWidth(tag) + 14.0F;
                        float px = x + w - 14.0F - tw;
                        float py = curY + (rowH - 20.0F) * 0.5F;
                        RenderUtils.drawSmoothRoundedRect(px, py, tw, 20.0F, 10.0F,
                                AetherisPalette.rgba(AetherisPalette.STATUS_ACTIVE, 0.24F * alpha));
                        RenderUtils.drawString(AetherisPalette.labelSm(), px + tw * 0.5F, py + 10.0F, tag,
                                AetherisPalette.rgba(0x9DE8B8, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
                    }

                    final Account targetAcc = acc;
                    listHitBoxes.add(new HitBox(x, curY, w, rowH,
                            () -> {
                                selectedAccount = targetAcc;
                                loginAccount(targetAcc);
                            },
                            () -> {
                                pendingDeleteAccount = targetAcc;
                                addModalOpen = false;
                                SoundUtils.play("clicksound");
                            }));
                }
                curY += rowH + rowGap;
            }

            float totalH = displayedAccounts.size() * (rowH + rowGap) - rowGap;
            maxScrollY = Math.max(0.0F, totalH - h);
            targetScrollY = MathHelper.clamp(targetScrollY, 0.0F, maxScrollY);
        } finally {
            ScissorUtils.restoreScissor();
        }
    }

    private void drawDetailPanel(float x, float y, float w, float h, int mx, int my, float alpha) {
        RenderUtils.drawSmoothRoundedRect(x, y, w, h, AetherisPalette.RADIUS_CARD,
                AetherisPalette.rgba(AetherisPalette.surfaceContainer(), 0.54F * alpha));

        if (selectedAccount == null) {
            RenderUtils.drawString(AetherisPalette.bodyMd(), x + w * 0.5F, y + h * 0.48F, "Select an account",
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.72F * alpha),
                    FontAlignment.CENTER, FontAlignment.CENTER);
            drawStatusBanner(x, y + h - 38.0F, w, alpha);
            return;
        }

        Account acc = selectedAccount;
        float pad = 18.0F;
        float avSize = 58.0F;
        float avX = x + (w - avSize) * 0.5F;
        float avY = y + 22.0F;

        Texture headTex = acc.setHeadTexture();
        RenderUtils.beginRoundedStencil(avX, avY, avSize, avSize, 12.0F);
        try {
            if (headTex != null) {
                RenderUtils.drawImage(avX, avY, avSize, avSize, headTex, AetherisPalette.rgba(0xFFFFFF, alpha));
            }
        } finally {
            RenderUtils.endRoundedStencil();
        }

        RenderUtils.drawString(AetherisPalette.headlineMd(), x + w * 0.5F, avY + avSize + 18.0F, acc.name,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.CENTER, FontAlignment.CENTER);

        boolean offline = acc.token == null || acc.token.isBlank();
        String badge = offline ? "Offline / Cracked" : (acc.invalidToken ? "Token Expired" : "Microsoft OAuth");
        int badgeRgb = acc.invalidToken ? 0xEB848E : AetherisPalette.primary();
        RenderUtils.drawString(AetherisPalette.labelSm(), x + w * 0.5F, avY + avSize + 36.0F, badge,
                AetherisPalette.rgba(badgeRgb, 0.90F * alpha), FontAlignment.CENTER, FontAlignment.CENTER);

        // Metadata rows
        float infoY = avY + avSize + 58.0F;
        RenderUtils.drawRect(x + pad, infoY - 6.0F, w - pad * 2.0F, 1.0F,
                AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.22F * alpha));

        infoY = drawMetaRow(x + pad, infoY + 8.0F, w - pad * 2.0F, "Uses", String.valueOf(acc.useCount), alpha);
        String lastUsedStr = acc.lastUsed > 0L ? DATE_FMT.format(new Date(acc.lastUsed)) : "Never";
        infoY = drawMetaRow(x + pad, infoY, w - pad * 2.0F, "Last Used", lastUsedStr, alpha);
        infoY = drawMetaRow(x + pad, infoY, w - pad * 2.0F, "Bans", String.valueOf(acc.bans.size()), alpha);

        if (!acc.bans.isEmpty()) {
            infoY += 4.0F;
            int shown = 0;
            for (AccountBan ban : acc.bans) {
                if (shown++ >= 3) break;
                RenderUtils.drawString(AetherisPalette.labelSm(), x + pad, infoY, "• " + ban.address,
                        AetherisPalette.rgba(0xEB848E, 0.85F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);
                infoY += 16.0F;
            }
        }

        // Bottom Action Buttons: Login (smoke pill) & Delete
        float btnH = 34.0F;
        float delY = y + h - pad - btnH;
        float loginY = delY - 8.0F - btnH;

        boolean loginHover = mx >= x + pad && mx <= x + w - pad && my >= loginY && my <= loginY + btnH;
        AetherisPalette.drawSmokePillWithTextZone(x + pad, loginY, w - pad * 2.0F, btnH, btnH * 0.5F, AetherisPalette.primary(),
                (loginHover ? 0.98F : 0.88F) * alpha, 2.2F, 0.16F, 0.22F, 0.84F, 0.78F);
        String loginLabel = (loggingInAccount == acc) ? "Logging in..." : "Login Account";
        RenderUtils.drawString(AetherisPalette.labelLg(), x + w * 0.5F, loginY + btnH * 0.5F, loginLabel,
                AetherisPalette.rgba(0xFFFFFF, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
        chromeHitBoxes.add(new HitBox(x + pad, loginY, w - pad * 2.0F, btnH, () -> loginAccount(acc)));

        boolean delHover = mx >= x + pad && mx <= x + w - pad && my >= delY && my <= delY + btnH;
        RenderUtils.drawSmoothRoundedRect(x + pad, delY, w - pad * 2.0F, btnH, btnH * 0.5F,
                AetherisPalette.rgba(delHover ? 0x6B2D35 : AetherisPalette.surfaceLowest(), (delHover ? 0.86F : 0.66F) * alpha));
        RenderUtils.drawString(AetherisPalette.labelLg(), x + w * 0.5F, delY + btnH * 0.5F, "Delete Alt",
                AetherisPalette.rgba(delHover ? 0xFFFFFF : 0xEB848E, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
        chromeHitBoxes.add(new HitBox(x + pad, delY, w - pad * 2.0F, btnH, () -> {
            pendingDeleteAccount = acc;
            addModalOpen = false;
            SoundUtils.play("clicksound");
        }));

        drawStatusBanner(x + pad, loginY - 26.0F, w - pad * 2.0F, alpha);
    }

    private float drawMetaRow(float x, float y, float w, String label, String value, float alpha) {
        RenderUtils.drawString(AetherisPalette.labelSm(), x, y, label,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.78F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.monoSm(), x + w, y, value,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, 0.94F * alpha), FontAlignment.RIGHT, FontAlignment.CENTER);
        return y + 22.0F;
    }

    private void drawStatusBanner(float x, float y, float w, float alpha) {
        if (statusMessage.isEmpty() || System.currentTimeMillis() > statusUntilMs) return;
        int col = statusError ? 0xEB848E : AetherisPalette.primary();
        RenderUtils.drawString(AetherisPalette.labelSm(), x + w * 0.5F, y, statusMessage,
                AetherisPalette.rgba(col, 0.92F * alpha), FontAlignment.CENTER, FontAlignment.CENTER);
    }

    private void drawAddAccountModal(int winW, int winH, int mx, int my, float alpha) {
        RenderUtils.drawRect(0.0F, 0.0F, winW, winH, AetherisPalette.rgba(0x05070B, 0.52F * alpha));
        modalBoxW = 340.0F;
        modalBoxH = 228.0F;
        modalBoxX = Math.round((winW - modalBoxW) * 0.5F);
        modalBoxY = Math.round((winH - modalBoxH) * 0.5F + (1.0F - alpha) * 14.0F);

        AetherisPalette.drawAcrylicPanel(modalBoxX, modalBoxY, modalBoxW, modalBoxH, AetherisPalette.RADIUS_MD,
                VisualThemeModule.hudBgRgb(), 0.88F * alpha, 0, 0.0F, 0.0F, 0.45F * alpha, true);

        float pad = 20.0F;
        RenderUtils.drawString(AetherisPalette.headlineMd(), modalBoxX + pad, modalBoxY + 26.0F, "Add Account",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        // Microsoft Web Login button (exact existing AccountManager.processWebLogin)
        float msY = modalBoxY + 54.0F;
        float btnH = 36.0F;
        boolean msHover = mx >= modalBoxX + pad && mx <= modalBoxX + modalBoxW - pad && my >= msY && my <= msY + btnH;
        AetherisPalette.drawSmokePillWithTextZone(modalBoxX + pad, msY, modalBoxW - pad * 2.0F, btnH, btnH * 0.5F,
                AetherisPalette.primary(), (msHover ? 0.98F : 0.88F) * alpha, 3.1F, 0.14F, 0.22F, 0.86F, 0.78F);
        RenderUtils.drawString(AetherisPalette.labelLg(), modalBoxX + modalBoxW * 0.5F, msY + btnH * 0.5F,
                "Microsoft Web Login", AetherisPalette.rgba(0xFFFFFF, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
        modalHitBoxes.add(new HitBox(modalBoxX + pad, msY, modalBoxW - pad * 2.0F, btnH, this::triggerWebLogin));

        // Divider + Offline username quick-add
        float divY = msY + btnH + 18.0F;
        RenderUtils.drawString(AetherisPalette.labelSm(), modalBoxX + modalBoxW * 0.5F, divY, "OR OFFLINE ACCOUNT",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.62F * alpha), FontAlignment.CENTER, FontAlignment.CENTER);

        float inpY = divY + 14.0F;
        float inpH = 32.0F;
        RenderUtils.drawSmoothRoundedRect(modalBoxX + pad, inpY, modalBoxW - pad * 2.0F, inpH, 8.0F,
                AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.82F * alpha));
        if (offlineInputFocused) {
            RenderUtils.drawSmoothRoundedOutline(modalBoxX + pad, inpY, modalBoxW - pad * 2.0F, inpH, 8.0F, 1.0F,
                    AetherisPalette.rgba(AetherisPalette.primary(), 0.65F * alpha));
        }
        String shown = offlineInput.isEmpty() && !offlineInputFocused ? "Enter offline username..." : offlineInput;
        int inpCol = offlineInput.isEmpty() && !offlineInputFocused
                ? AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.60F * alpha)
                : AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha);
        RenderUtils.drawString(AetherisPalette.bodyMd(), modalBoxX + pad + 10.0F, inpY + inpH * 0.5F, shown, inpCol,
                FontAlignment.LEFT, FontAlignment.CENTER);
        if (offlineInputFocused && ((int) (caretTime * 2.0F) % 2 == 0)) {
            float cx = modalBoxX + pad + 10.0F + AetherisPalette.bodyMd().getWidth(offlineInput) + 1.0F;
            RenderUtils.drawRect(cx, inpY + 9.0F, 1.2F, 14.0F, AetherisPalette.rgba(AetherisPalette.primary(), alpha));
        }
        modalHitBoxes.add(new HitBox(modalBoxX + pad, inpY, modalBoxW - pad * 2.0F, inpH, () -> offlineInputFocused = true));

        float offBtnY = inpY + inpH + 12.0F;
        float halfW = (modalBoxW - pad * 2.0F - 10.0F) * 0.5F;
        boolean cancelHover = mx >= modalBoxX + pad && mx <= modalBoxX + pad + halfW && my >= offBtnY && my <= offBtnY + 32.0F;
        RenderUtils.drawSmoothRoundedRect(modalBoxX + pad, offBtnY, halfW, 32.0F, 16.0F,
                AetherisPalette.rgba(cancelHover ? AetherisPalette.surfaceHigh() : AetherisPalette.surfaceContainer(), 0.80F * alpha));
        RenderUtils.drawString(AetherisPalette.labelLg(), modalBoxX + pad + halfW * 0.5F, offBtnY + 16.0F, "Cancel",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
        modalHitBoxes.add(new HitBox(modalBoxX + pad, offBtnY, halfW, 32.0F, () -> {
            addModalOpen = false;
            offlineInputFocused = false;
        }));

        float addOffX = modalBoxX + pad + halfW + 10.0F;
        boolean addOffHover = mx >= addOffX && mx <= addOffX + halfW && my >= offBtnY && my <= offBtnY + 32.0F;
        RenderUtils.drawSmoothRoundedRect(addOffX, offBtnY, halfW, 32.0F, 16.0F,
                AetherisPalette.rgba(addOffHover ? AetherisPalette.primary() : AetherisPalette.surfaceHigh(), 0.86F * alpha));
        RenderUtils.drawString(AetherisPalette.labelLg(), addOffX + halfW * 0.5F, offBtnY + 16.0F, "Add Offline",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
        modalHitBoxes.add(new HitBox(addOffX, offBtnY, halfW, 32.0F, this::addOfflineAccount));
    }

    private void drawDeleteConfirmModal(int winW, int winH, int mx, int my, float alpha) {
        RenderUtils.drawRect(0.0F, 0.0F, winW, winH, AetherisPalette.rgba(0x05070B, 0.52F * alpha));
        modalBoxW = 300.0F;
        modalBoxH = 148.0F;
        modalBoxX = Math.round((winW - modalBoxW) * 0.5F);
        modalBoxY = Math.round((winH - modalBoxH) * 0.5F + (1.0F - alpha) * 12.0F);

        AetherisPalette.drawAcrylicPanel(modalBoxX, modalBoxY, modalBoxW, modalBoxH, AetherisPalette.RADIUS_MD,
                VisualThemeModule.hudBgRgb(), 0.90F * alpha, 0, 0.0F, 0.0F, 0.44F * alpha, true);

        float pad = 20.0F;
        RenderUtils.drawString(AetherisPalette.headlineMd(), modalBoxX + modalBoxW * 0.5F, modalBoxY + 32.0F, "Delete Account?",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.bodyMd(), modalBoxX + modalBoxW * 0.5F, modalBoxY + 62.0F,
                "Remove '" + pendingDeleteAccount.name + "' from saved alts?",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.88F * alpha), FontAlignment.CENTER, FontAlignment.CENTER);

        float btnY = modalBoxY + modalBoxH - pad - 32.0F;
        float halfW = (modalBoxW - pad * 2.0F - 10.0F) * 0.5F;
        RenderUtils.drawSmoothRoundedRect(modalBoxX + pad, btnY, halfW, 32.0F, 16.0F,
                AetherisPalette.rgba(AetherisPalette.surfaceContainer(), 0.82F * alpha));
        RenderUtils.drawString(AetherisPalette.labelLg(), modalBoxX + pad + halfW * 0.5F, btnY + 16.0F, "Cancel",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
        modalHitBoxes.add(new HitBox(modalBoxX + pad, btnY, halfW, 32.0F, () -> pendingDeleteAccount = null));

        float delX = modalBoxX + pad + halfW + 10.0F;
        RenderUtils.drawSmoothRoundedRect(delX, btnY, halfW, 32.0F, 16.0F,
                AetherisPalette.rgba(0x7A2F39, 0.92F * alpha));
        RenderUtils.drawString(AetherisPalette.labelLg(), delX + halfW * 0.5F, btnY + 16.0F, "Delete",
                AetherisPalette.rgba(0xFFFFFF, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
        modalHitBoxes.add(new HitBox(delX, btnY, halfW, 32.0F, () -> {
            Account toRemove = pendingDeleteAccount;
            pendingDeleteAccount = null;
            if (toRemove != null) {
                Client.INSTANCE.accountStorage.remove(toRemove);
                Client.INSTANCE.accountStorage.saveAlts();
                if (selectedAccount == toRemove) selectedAccount = null;
                refreshAccounts();
                SoundUtils.play("clicksound");
                setStatus("Deleted " + toRemove.name, false);
            }
        }));
    }
}
