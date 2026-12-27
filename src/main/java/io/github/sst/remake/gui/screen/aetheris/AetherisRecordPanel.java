package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.record.BlurMath;
import io.github.sst.remake.record.ClientRecorderManager;
import io.github.sst.remake.record.FfmpegLocator;
import io.github.sst.remake.record.RecordClip;
import io.github.sst.remake.record.RecordSettings;
import io.github.sst.remake.util.client.BindUtils;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.system.io.audio.SoundUtils;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import org.newdawn.slick.opengl.texture.Texture;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Streamlined Jello Next (NG) Record Studio tab (last category in ClickGUI):
 * - Compact hero recorder bar (Resolution, FPS, Game-Only Audio, Hotkey, Record/Stop) + collapsible Advanced drawer.
 * - Compact Export & Render bar with independent collapsible [Blur] and [Filters] drawers so settings stay decluttered.
 * - Immediately visible 2-column Recordings & Renders gallery right beneath the compact header bars.
 */
public final class AetherisRecordPanel {

    private enum LibraryFilter { ALL, RAW, RENDERED }

    private static LibraryFilter activeFilter = LibraryFilter.ALL;
    private static boolean bindingHotkey = false;
    private static float recPulsePhase = 0.0F;
    private static float renderProgressSmooth = 0.0F;

    // Collapsible sections (all cleanly collapsed by default so the GUI stays minimal & Library is immediately visible)
    private static boolean captureAdvancedOpen = false;
    private static boolean blurDrawerOpen = false;
    private static boolean filtersDrawerOpen = false;

    private static float captureAdvAnim = 0.0F;
    private static float blurDrawerAnim = 0.0F;
    private static float filtersDrawerAnim = 0.0F;

    private static final int REC_CRIMSON = 0xE06C75;

    private AetherisRecordPanel() {}

    public static boolean isBindingHotkey() {
        return bindingHotkey;
    }

    public static void setDrawersOpenForSmoke(boolean captureAdv, boolean blur, boolean filters) {
        captureAdvancedOpen = captureAdv;
        blurDrawerOpen = blur;
        filtersDrawerOpen = filters;
        captureAdvAnim = captureAdv ? 1.0F : 0.0F;
        blurDrawerAnim = blur ? 1.0F : 0.0F;
        filtersDrawerAnim = filters ? 1.0F : 0.0F;
    }

    public static boolean handleKeyPressed(int keyCode) {
        if (!bindingHotkey) return false;
        ClientRecorderManager mgr = ClientRecorderManager.INSTANCE;
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_DELETE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            mgr.settings.toggleKeyCode = 0;
        } else {
            mgr.settings.toggleKeyCode = keyCode;
        }
        mgr.saveSettings();
        bindingHotkey = false;
        SoundUtils.play("clicksound");
        return true;
    }

    public static void handleDrag(String dragId, float ratio) {
        float r = MathHelper.clamp(ratio, 0.0F, 1.0F);
        RecordSettings s = ClientRecorderManager.INSTANCE.settings;
        switch (dragId) {
            case "rec_blur_amount" -> {
                s.blurAmount = Math.round((0.20F + r * 1.80F) * 20.0F) / 20.0F;
                s.markBlurCustom();
            }
            case "rec_blur_stddev" -> {
                s.gaussianStdDev = Math.round((0.40F + r * 2.10F) * 20.0F) / 20.0F;
                s.markBlurCustom();
            }
            case "rec_fx_bright" -> s.brightness = Math.round((-0.25F + r * 0.50F) * 100.0F) / 100.0F;
            case "rec_fx_contrast" -> s.contrast = Math.round((0.75F + r * 0.70F) * 50.0F) / 50.0F;
            case "rec_fx_sat" -> s.saturation = Math.round((r * 1.80F) * 50.0F) / 50.0F;
            case "rec_fx_glow" -> s.glowStrength = Math.round((0.15F + r * 0.70F) * 100.0F) / 100.0F;
            default -> {}
        }
        ClientRecorderManager.INSTANCE.saveSettings();
    }

    public static float render(float x, float y, float fullW, int mx, int my, float alpha, float dt,
                               String searchQuery, AetherisMusicPanel.HitRegistrar hits) {
        ClientRecorderManager mgr = ClientRecorderManager.INSTANCE;
        RecordSettings s = mgr.settings;
        recPulsePhase += dt * 4.2F;
        renderProgressSmooth = AetherisPalette.approach(renderProgressSmooth,
                mgr.isRendering() ? mgr.getRenderProgress() : 0.0F, 12.0F, dt);

        captureAdvAnim = AetherisPalette.approach(captureAdvAnim, captureAdvancedOpen ? 1.0F : 0.0F, 14.0F, dt);
        blurDrawerAnim = AetherisPalette.approach(blurDrawerAnim, blurDrawerOpen ? 1.0F : 0.0F, 14.0F, dt);
        filtersDrawerAnim = AetherisPalette.approach(filtersDrawerAnim, filtersDrawerOpen ? 1.0F : 0.0F, 14.0F, dt);

        float curY = y;
        float pad = 13.0F;
        float innerX = x + pad;
        float innerW = fullW - pad * 2.0F;

        // =====================================================================
        // 1. COMPACT NATIVE RECORDER CARD (Advanced settings collapse cleanly)
        // =====================================================================
        boolean isRec = mgr.isRecording();
        boolean hasFfmpeg = FfmpegLocator.isAvailable();
        FfmpegLocator.EncoderBackend activeEnc = FfmpegLocator.selectEncoder(s.encoderChoice);

        float advEase = AetherisPalette.fluentEase(captureAdvAnim);
        float advExtraH = 38.0F * advEase;
        float recCardH = 82.0F + advExtraH;

        AetherisPalette.drawAcrylicPanel(x, curY, fullW, recCardH, AetherisPalette.RADIUS_CARD,
                0x11161B, 0.58F * alpha, 0xFFFFFF, 0.055F * alpha, 0.0F, 0.0F, false);

        float rowY = curY + 12.0F;
        float pulse = isRec ? (0.55F + 0.45F * (float) Math.sin(recPulsePhase)) : 1.0F;
        int dotColor = isRec ? REC_CRIMSON : (hasFfmpeg ? AetherisPalette.primary() : 0xD19A66);
        RenderUtils.drawSmoothRoundedRect(innerX, rowY + 4.0F, 8.5F, 8.5F, 4.25F,
                AetherisPalette.rgba(dotColor, pulse * alpha));

        String statusHeadline;
        if (isRec) {
            float elapsed = mgr.getRecordingElapsedSec();
            int mm = (int) (elapsed / 60.0F);
            int ss = (int) (elapsed % 60.0F);
            int liveFps = Math.round(mgr.getLiveCaptureFps());
            statusHeadline = String.format(Locale.US, "REC %02d:%02d · %d FPS · %s",
                    mm, ss, liveFps > 0 ? liveFps : mgr.getActiveCaptureTargetFps(), mgr.getActiveResolutionLabel());
        } else if (!hasFfmpeg) {
            statusHeadline = "FFmpeg Missing";
        } else {
            String notice = mgr.getStatusNotice();
            statusHeadline = !notice.isEmpty()
                    ? truncate(notice, 42)
                    : ("Recorder · " + activeEnc.label + (s.recordGameAudio ? " · Game Audio" : " · Muted"));
        }
        RenderUtils.drawString(AetherisPalette.titleSm(), innerX + 15.0F, rowY + 8.5F, statusHeadline,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        // Top-right controls: [Folder] [F9] [Record / Stop]
        float btnH = 25.0F;
        float recBtnW = isRec ? 86.0F : 90.0F;
        float recBtnX = innerX + innerW - recBtnW;
        float recBtnY = rowY - 4.0F;
        boolean recHover = mx >= recBtnX && mx <= recBtnX + recBtnW && my >= recBtnY && my <= recBtnY + btnH;

        if (isRec) {
            RenderUtils.drawSmoothRoundedRect(recBtnX, recBtnY, recBtnW, btnH, btnH * 0.5F,
                    AetherisPalette.rgba(REC_CRIMSON, (0.84F + 0.14F * (recHover ? 1.0F : 0.0F)) * alpha));
            RenderUtils.drawSmoothRoundedRect(recBtnX + 11.0F, recBtnY + 8.5F, 8.0F, 8.0F, 2.0F,
                    AetherisPalette.rgba(0xFFFFFF, alpha));
            RenderUtils.drawString(AetherisPalette.labelSm(), recBtnX + 24.0F, recBtnY + btnH * 0.5F, "Stop",
                    AetherisPalette.rgba(0xFFFFFF, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        } else {
            AetherisPalette.drawSmokePill(recBtnX, recBtnY, recBtnW, btnH, btnH * 0.5F, 0,
                    (0.84F + 0.14F * (recHover ? 1.0F : 0.0F)) * alpha, 1.3F);
            RenderUtils.drawSmoothRoundedRect(recBtnX + 11.0F, recBtnY + 8.5F, 8.0F, 8.0F, 4.0F,
                    AetherisPalette.rgba(REC_CRIMSON, alpha));
            RenderUtils.drawString(AetherisPalette.labelSm(), recBtnX + 24.0F, recBtnY + btnH * 0.5F, "Record",
                    AetherisPalette.rgba(0xFFFFFF, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        }
        hits.addClick(recBtnX, recBtnY, recBtnW, btnH, () -> {
            mgr.toggleRecording();
            SoundUtils.play("clicksound");
        });

        String keyLabel = bindingHotkey
                ? "Key..."
                : (s.toggleKeyCode == 0 ? "Unbound" : BindUtils.getKeyName(s.toggleKeyCode));
        float keyBtnW = Math.max(44.0F, AetherisPalette.labelSm().getWidth(keyLabel) + 16.0F);
        float keyBtnX = recBtnX - 5.0F - keyBtnW;
        drawChip(keyBtnX, recBtnY, keyBtnW, btnH, keyLabel, bindingHotkey, mx, my, alpha, hits, () -> {
            bindingHotkey = !bindingHotkey;
            SoundUtils.play("clicksound");
        });

        float folderW = 54.0F;
        float folderX = keyBtnX - 5.0F - folderW;
        drawChip(folderX, recBtnY, folderW, btnH, "Folder", false, mx, my, alpha, hits, () -> {
            mgr.openRecordingsFolder();
            SoundUtils.play("clicksound");
        });

        // Compact Essentials Row: [Native|1080p|2K]  [60|120|180|240|360]  [Game Audio]  [More ▾]
        float essY = curY + 47.0F;
        float ex = innerX;
        for (RecordSettings.ResolutionPreset rp : RecordSettings.ResolutionPreset.values()) {
            float cw = Math.max(42.0F, AetherisPalette.labelSm().getWidth(rp.label) + 14.0F);
            ex += drawChip(ex, essY, cw, 22.0F, rp.label, s.captureResolution == rp, mx, my, alpha, hits, () -> {
                s.captureResolution = rp;
                mgr.saveSettings();
                SoundUtils.play("clicksound");
            }) + 4.0F;
        }

        ex += 6.0F;
        for (int fpsOpt : RecordSettings.CAPTURE_FPS_OPTIONS) {
            String lbl = String.valueOf(fpsOpt);
            float cw = Math.max(33.0F, AetherisPalette.monoSm().getWidth(lbl) + 12.0F);
            ex += drawChip(ex, essY, cw, 22.0F, lbl, s.captureFps == fpsOpt, mx, my, alpha, hits, () -> {
                s.captureFps = fpsOpt;
                mgr.saveSettings();
                SoundUtils.play("clicksound");
            }) + 3.5F;
        }

        float moreW = 58.0F;
        float moreX = innerX + innerW - moreW;
        drawChip(moreX, essY, moreW, 22.0F, captureAdvancedOpen ? "More ▲" : "More ▼",
                captureAdvancedOpen, mx, my, alpha, hits, () -> {
                    captureAdvancedOpen = !captureAdvancedOpen;
                    SoundUtils.play("clicksound");
                });

        float audioW = 82.0F;
        float audioX = moreX - 5.0F - audioW;
        if (audioX >= ex + 4.0F) {
            drawChip(audioX, essY, audioW, 22.0F, "Game Audio", s.recordGameAudio, mx, my, alpha, hits, () -> {
                s.recordGameAudio = !s.recordGameAudio;
                mgr.saveSettings();
                SoundUtils.play("clicksound");
            });
        }

        // Collapsible Advanced Capture Drawer (Quality + Encoder)
        if (advEase > 0.02F) {
            float drawerY = curY + 78.0F;
            float drawerAlpha = alpha * advEase;
            ScissorUtils.startScissorRect(innerX - 2.0F, drawerY - 2.0F, innerW + 4.0F, advExtraH + 6.0F);
            try {
                RenderUtils.drawRect(innerX, drawerY, innerW, 1.0F,
                        AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.22F * drawerAlpha));
                float ry = drawerY + 8.0F;
                float qx = innerX;
                RenderUtils.drawString(AetherisPalette.labelSm(), qx, ry + 11.0F, "Quality",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, drawerAlpha), FontAlignment.LEFT, FontAlignment.CENTER);
                qx += 48.0F;
                String[] qualLabels = {"Balanced", "High", "Ultra"};
                for (int qi = 0; qi < qualLabels.length; qi++) {
                    final int qVal = qi;
                    float cw = Math.max(46.0F, AetherisPalette.labelSm().getWidth(qualLabels[qi]) + 14.0F);
                    qx += drawChip(qx, ry, cw, 22.0F, qualLabels[qi], s.captureQuality == qVal, mx, my, drawerAlpha, hits, () -> {
                        s.captureQuality = qVal;
                        mgr.saveSettings();
                        SoundUtils.play("clicksound");
                    }) + 4.0F;
                }
                qx += 6.0F;
                RenderUtils.drawString(AetherisPalette.labelSm(), qx, ry + 11.0F, "Enc",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, drawerAlpha), FontAlignment.LEFT, FontAlignment.CENTER);
                qx += 24.0F;
                for (RecordSettings.EncoderChoice ec : RecordSettings.EncoderChoice.values()) {
                    float cw = Math.max(32.0F, AetherisPalette.labelSm().getWidth(ec.label) + 9.0F);
                    if (qx + cw <= innerX + innerW + 2.0F) {
                        qx += drawChip(qx, ry, cw, 22.0F, ec.label, s.encoderChoice == ec, mx, my, drawerAlpha, hits, () -> {
                            s.encoderChoice = ec;
                            mgr.saveSettings();
                            SoundUtils.play("clicksound");
                        }) + 3.0F;
                    }
                }
            } finally {
                ScissorUtils.restoreScissor();
            }
        }

        curY += recCardH + 12.0F;

        // =====================================================================
        // 2. COMPACT EXPORT / MOTION BLUR / FILTERS STUDIO (2 Collapsible Drawers)
        // =====================================================================
        RecordClip selClip = mgr.getSelectedClip();
        boolean isRendering = mgr.isRendering();

        float blurEase = AetherisPalette.fluentEase(blurDrawerAnim);
        float fxEase = AetherisPalette.fluentEase(filtersDrawerAnim);
        float blurSectionH = 160.0F * blurEase;
        float fxSectionH = 140.0F * fxEase;
        float studioCardH = 54.0F + blurSectionH + fxSectionH;

        AetherisPalette.drawAcrylicPanel(x, curY, fullW, studioCardH, AetherisPalette.RADIUS_CARD,
                0x11161B, 0.58F * alpha, 0xFFFFFF, 0.055F * alpha, 0.0F, 0.0F, false);

        float sy = curY + 14.0F;
        String studioTitle = selClip != null
                ? ("Export · " + truncate(selClip.name, 22))
                : "Export & Post-FX";
        RenderUtils.drawString(AetherisPalette.titleSm(), innerX, sy + 4.0F, studioTitle,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        String fxSummary = s.describePostEffects() + " · " + s.exportOutputFps + "fps";
        RenderUtils.drawString(AetherisPalette.labelSm(), innerX, sy + 20.0F, truncate(fxSummary, 40),
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.82F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        // Right-aligned buttons: [Blur ▾] [Filters ▾] [Render & Export / Progress]
        float expBtnH = 26.0F;
        float expBtnY = curY + 14.0F;
        float leftOfAction;
        if (isRendering) {
            float cancelW = 58.0F;
            float cancelX = innerX + innerW - cancelW;
            drawChip(cancelX, expBtnY, cancelW, expBtnH, "Cancel", false, mx, my, alpha, hits, () -> {
                mgr.cancelRender();
                SoundUtils.play("clicksound");
            });

            float progW = 148.0F;
            float progX = cancelX - 6.0F - progW;
            RenderUtils.drawSmoothRoundedRect(progX, expBtnY, progW, expBtnH, expBtnH * 0.5F,
                    AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.84F * alpha));
            float fillW = Math.max(expBtnH, progW * MathHelper.clamp(renderProgressSmooth, 0.04F, 1.0F));
            AetherisPalette.drawSmokePill(progX, expBtnY, fillW, expBtnH, expBtnH * 0.5F, 0, 0.94F * alpha, 2.7F);
            String pctTxt = String.format(Locale.US, "Rendering %d%%", Math.round(renderProgressSmooth * 100.0F));
            RenderUtils.drawString(AetherisPalette.labelSm(), progX + progW * 0.5F, expBtnY + expBtnH * 0.5F, pctTxt,
                    AetherisPalette.rgba(0xFFFFFF, alpha), FontAlignment.CENTER, FontAlignment.CENTER);
            leftOfAction = progX - 6.0F;
        } else {
            float expBtnW = 104.0F;
            float expBtnX = innerX + innerW - expBtnW;
            boolean expHov = mx >= expBtnX && mx <= expBtnX + expBtnW && my >= expBtnY && my <= expBtnY + expBtnH;
            if (selClip != null) {
                AetherisPalette.drawSmokePill(expBtnX, expBtnY, expBtnW, expBtnH, expBtnH * 0.5F, 0,
                        (0.84F + 0.14F * (expHov ? 1.0F : 0.0F)) * alpha, 2.1F);
            } else {
                RenderUtils.drawSmoothRoundedRect(expBtnX, expBtnY, expBtnW, expBtnH, expBtnH * 0.5F,
                        AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.55F * alpha));
            }
            RenderUtils.drawString(AetherisPalette.labelSm(), expBtnX + expBtnW * 0.5F, expBtnY + expBtnH * 0.5F,
                    "Export",
                    AetherisPalette.rgba(selClip != null ? 0xFFFFFF : AetherisPalette.ON_SURFACE_VARIANT, alpha),
                    FontAlignment.CENTER, FontAlignment.CENTER);
            if (selClip != null) {
                final RecordClip targetClip = selClip;
                hits.addClick(expBtnX, expBtnY, expBtnW, expBtnH, () -> {
                    mgr.startRender(targetClip);
                    SoundUtils.play("clicksound");
                });
            }
            leftOfAction = expBtnX - 6.0F;
        }

        float fxBtnW = 70.0F;
        float fxBtnX = leftOfAction - fxBtnW;
        drawChip(fxBtnX, expBtnY, fxBtnW, expBtnH, filtersDrawerOpen ? "Filters ▲" : "Filters ▼",
                filtersDrawerOpen, mx, my, alpha, hits, () -> {
                    filtersDrawerOpen = !filtersDrawerOpen;
                    SoundUtils.play("clicksound");
                });

        float blurBtnW = 62.0F;
        float blurBtnX = fxBtnX - 5.0F - blurBtnW;
        drawChip(blurBtnX, expBtnY, blurBtnW, expBtnH, blurDrawerOpen ? "Blur ▲" : "Blur ▼",
                blurDrawerOpen, mx, my, alpha, hits, () -> {
                    blurDrawerOpen = !blurDrawerOpen;
                    SoundUtils.play("clicksound");
                });

        float drawerCursorY = curY + 52.0F;
        float halfW = (innerW - 18.0F) * 0.5F;

        // Collapsible Drawer A: blur.exe Motion Blur Engine
        if (blurEase > 0.02F) {
            float bAlpha = alpha * blurEase;
            ScissorUtils.startScissorRect(innerX - 2.0F, drawerCursorY, innerW + 4.0F, blurSectionH + 2.0F);
            try {
                RenderUtils.drawRect(innerX, drawerCursorY, innerW, 1.0F,
                        AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.22F * bAlpha));

                // Row 0 (Very Front): 3 One-Click blur.exe v2.42 Presets
                float py = drawerCursorY + 8.0F;
                RenderUtils.drawString(AetherisPalette.labelSm(), innerX, py + 11.0F, "Preset",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, bAlpha), FontAlignment.LEFT, FontAlignment.CENTER);
                float px = innerX + 44.0F;
                RecordSettings.BlurPreset[] blurPresets = {
                        RecordSettings.BlurPreset.VEGAS_60,
                        RecordSettings.BlurPreset.LOW_FPS_31,
                        RecordSettings.BlurPreset.HIGH_FPS_31
                };
                for (RecordSettings.BlurPreset bp : blurPresets) {
                    float cw = Math.max(66.0F, AetherisPalette.labelSm().getWidth(bp.label) + 16.0F);
                    px += drawChip(px, py, cw, 22.0F, bp.label, s.activeBlurPreset == bp, mx, my, bAlpha, hits, () -> {
                        s.applyBlurPreset(bp);
                        mgr.saveSettings();
                        SoundUtils.play("clicksound");
                    }) + 5.0F;
                }
                if (s.activeBlurPreset != RecordSettings.BlurPreset.CUSTOM && !s.activeBlurPreset.specHint.isEmpty()) {
                    float hintW = AetherisPalette.monoSm().getWidth(s.activeBlurPreset.specHint);
                    if (innerX + innerW - hintW >= px + 8.0F) {
                        RenderUtils.drawString(AetherisPalette.monoSm(), innerX + innerW, py + 11.0F,
                                s.activeBlurPreset.specHint,
                                AetherisPalette.rgba(AetherisPalette.primary(), 0.90F * bAlpha),
                                FontAlignment.RIGHT, FontAlignment.CENTER);
                    }
                }

                // Row 1: Blur Toggle, Output FPS (31 / 60 / 120), Resolution, Linear Light
                float by = py + 28.0F;
                float bx = innerX;
                bx += drawChip(bx, by, 68.0F, 22.0F, s.blurEnabled ? "Blur: ON" : "Blur: OFF", s.blurEnabled, mx, my, bAlpha, hits, () -> {
                    s.blurEnabled = !s.blurEnabled;
                    mgr.saveSettings();
                    SoundUtils.play("clicksound");
                }) + 5.0F;

                for (int ofps : RecordSettings.EXPORT_FPS_OPTIONS) {
                    String fLbl = ofps + "fps";
                    float fw = Math.max(40.0F, AetherisPalette.labelSm().getWidth(fLbl) + 12.0F);
                    bx += drawChip(bx, by, fw, 22.0F, fLbl, s.exportOutputFps == ofps, mx, my, bAlpha, hits, () -> {
                        s.exportOutputFps = ofps;
                        s.markBlurCustom();
                        mgr.saveSettings();
                        SoundUtils.play("clicksound");
                    }) + 3.5F;
                }

                bx += 5.0F;
                for (RecordSettings.ResolutionPreset erp : RecordSettings.ResolutionPreset.values()) {
                    String elbl = erp == RecordSettings.ResolutionPreset.NATIVE ? "Source" : erp.label;
                    float cw = Math.max(38.0F, AetherisPalette.labelSm().getWidth(elbl) + 12.0F);
                    bx += drawChip(bx, by, cw, 22.0F, elbl, s.exportResolution == erp, mx, my, bAlpha, hits, () -> {
                        s.exportResolution = erp;
                        mgr.saveSettings();
                        SoundUtils.play("clicksound");
                    }) + 3.5F;
                }

                float linW = 74.0F;
                if (innerX + innerW - linW >= bx + 4.0F) {
                    drawChip(innerX + innerW - linW, by, linW, 22.0F, "Linear Light", s.linearLight, mx, my, bAlpha, hits, () -> {
                        s.linearLight = !s.linearLight;
                        s.markBlurCustom();
                        mgr.saveSettings();
                        SoundUtils.play("clicksound");
                    });
                }

                // Row 2: Weighting curves (f0e/blur)
                float wy = by + 28.0F;
                RenderUtils.drawString(AetherisPalette.labelSm(), innerX, wy + 11.0F, "Curve",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, bAlpha), FontAlignment.LEFT, FontAlignment.CENTER);
                float wx = innerX + 44.0F;
                for (BlurMath.Weighting w : BlurMath.Weighting.values()) {
                    float cw = Math.max(44.0F, AetherisPalette.labelSm().getWidth(w.label) + 12.0F);
                    if (wx + cw > innerX + innerW + 2.0F) break;
                    wx += drawChip(wx, wy, cw, 22.0F, w.label, s.blurWeighting == w, mx, my, bAlpha, hits, () -> {
                        s.blurWeighting = w;
                        s.markBlurCustom();
                        mgr.saveSettings();
                        SoundUtils.play("clicksound");
                    }) + 4.0F;
                }

                // Row 3: Sliders: Blur Amount + StdDev
                float slY = wy + 30.0F;
                drawMiniSlider(innerX, slY, halfW, "Blur Amount",
                        String.format(Locale.US, "%.2fx", s.blurAmount),
                        (s.blurAmount - 0.20F) / 1.80F, "rec_blur_amount", mx, my, bAlpha, hits);
                drawMiniSlider(innerX + halfW + 18.0F, slY, halfW, "Gaussian StdDev",
                        String.format(Locale.US, "%.2f", s.gaussianStdDev),
                        (s.gaussianStdDev - 0.40F) / 2.10F, "rec_blur_stddev", mx, my, bAlpha, hits);

                // Row 4: Frame Interp + GPU Hardware Decode toggle (NVDEC CUDA / D3D11)
                float iy = slY + 32.0F;
                RenderUtils.drawString(AetherisPalette.labelSm(), innerX, iy + 11.0F, "Interp",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, bAlpha), FontAlignment.LEFT, FontAlignment.CENTER);
                float ix = innerX + 44.0F;
                for (RecordSettings.InterpMode im : RecordSettings.InterpMode.values()) {
                    float cw = Math.max(48.0F, AetherisPalette.labelSm().getWidth(im.label) + 14.0F);
                    ix += drawChip(ix, iy, cw, 22.0F, im.label, s.interpMode == im, mx, my, bAlpha, hits, () -> {
                        s.interpMode = im;
                        s.markBlurCustom();
                        mgr.saveSettings();
                        SoundUtils.play("clicksound");
                    }) + 4.0F;
                }
                FfmpegLocator.HwDecodeBackend hwDec = FfmpegLocator.getHwDecodeBackend();
                String gpuLbl = s.gpuDecode && hwDec != FfmpegLocator.HwDecodeBackend.CPU
                        ? ("GPU: " + hwDec.label) : "GPU Decode";
                float gpuW = Math.max(78.0F, AetherisPalette.labelSm().getWidth(gpuLbl) + 14.0F);
                if (innerX + innerW - gpuW >= ix + 4.0F) {
                    drawChip(innerX + innerW - gpuW, iy, gpuW, 22.0F, gpuLbl,
                            s.gpuDecode && hwDec != FfmpegLocator.HwDecodeBackend.CPU, mx, my, bAlpha, hits, () -> {
                                s.gpuDecode = !s.gpuDecode;
                                mgr.saveSettings();
                                SoundUtils.play("clicksound");
                            });
                }
            } finally {
                ScissorUtils.restoreScissor();
            }
            drawerCursorY += blurSectionH;
        }

        // Collapsible Drawer B: Stackable Post-Processing Filters
        if (fxEase > 0.02F) {
            float fAlpha = alpha * fxEase;
            ScissorUtils.startScissorRect(innerX - 2.0F, drawerCursorY, innerW + 4.0F, fxSectionH + 2.0F);
            try {
                RenderUtils.drawRect(innerX, drawerCursorY, innerW, 1.0F,
                        AetherisPalette.rgba(AetherisPalette.OUTLINE_VARIANT, 0.22F * fAlpha));

                float fy = drawerCursorY + 8.0F;
                RenderUtils.drawString(AetherisPalette.labelSm(), innerX, fy + 11.0F, "Grade",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, fAlpha), FontAlignment.LEFT, FontAlignment.CENTER);
                float gx = innerX + 46.0F;
                for (RecordSettings.ColorGradePreset cp : RecordSettings.ColorGradePreset.values()) {
                    float cw = Math.max(44.0F, AetherisPalette.labelSm().getWidth(cp.label) + 13.0F);
                    gx += drawChip(gx, fy, cw, 22.0F, cp.label, s.colorPreset == cp, mx, my, fAlpha, hits, () -> {
                        s.colorPreset = cp;
                        mgr.saveSettings();
                        SoundUtils.play("clicksound");
                    }) + 4.0F;
                }
                float resetW = 58.0F;
                drawChip(innerX + innerW - resetW, fy, resetW, 22.0F, "Reset", false, mx, my, fAlpha, hits, () -> {
                    s.colorPreset = RecordSettings.ColorGradePreset.NONE;
                    s.brightness = 0.0F;
                    s.contrast = 1.0F;
                    s.saturation = 1.0F;
                    s.glowEnabled = false;
                    s.glowStrength = 0.36F;
                    s.casSharpen = false;
                    s.vignette = false;
                    s.filmGrain = false;
                    mgr.saveSettings();
                    SoundUtils.play("clicksound");
                });

                float chipY = fy + 28.0F;
                RenderUtils.drawString(AetherisPalette.labelSm(), innerX, chipY + 11.0F, "Stack",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, fAlpha), FontAlignment.LEFT, FontAlignment.CENTER);
                float cx = innerX + 46.0F;
                cx += drawChip(cx, chipY, 82.0F, 22.0F, "Glow / Bloom", s.glowEnabled, mx, my, fAlpha, hits, () -> {
                    s.glowEnabled = !s.glowEnabled;
                    mgr.saveSettings();
                    SoundUtils.play("clicksound");
                }) + 5.0F;
                cx += drawChip(cx, chipY, 80.0F, 22.0F, "CAS Sharpen", s.casSharpen, mx, my, fAlpha, hits, () -> {
                    s.casSharpen = !s.casSharpen;
                    mgr.saveSettings();
                    SoundUtils.play("clicksound");
                }) + 5.0F;
                cx += drawChip(cx, chipY, 62.0F, 22.0F, "Vignette", s.vignette, mx, my, fAlpha, hits, () -> {
                    s.vignette = !s.vignette;
                    mgr.saveSettings();
                    SoundUtils.play("clicksound");
                }) + 5.0F;
                drawChip(cx, chipY, 68.0F, 22.0F, "Film Grain", s.filmGrain, mx, my, fAlpha, hits, () -> {
                    s.filmGrain = !s.filmGrain;
                    mgr.saveSettings();
                    SoundUtils.play("clicksound");
                });

                float fxSlY1 = chipY + 30.0F;
                drawMiniSlider(innerX, fxSlY1, halfW, "Brightness",
                        String.format(Locale.US, "%+.2f", s.brightness),
                        (s.brightness + 0.25F) / 0.50F, "rec_fx_bright", mx, my, fAlpha, hits);
                drawMiniSlider(innerX + halfW + 18.0F, fxSlY1, halfW, "Contrast",
                        String.format(Locale.US, "%.2f", s.contrast),
                        (s.contrast - 0.75F) / 0.70F, "rec_fx_contrast", mx, my, fAlpha, hits);

                float fxSlY2 = fxSlY1 + 31.0F;
                drawMiniSlider(innerX, fxSlY2, halfW, "Saturation",
                        String.format(Locale.US, "%.2f", s.saturation),
                        s.saturation / 1.80F, "rec_fx_sat", mx, my, fAlpha, hits);
                drawMiniSlider(innerX + halfW + 18.0F, fxSlY2, halfW, "Glow Strength",
                        String.format(Locale.US, "%d%%", Math.round(s.glowStrength * 100.0F)),
                        (s.glowStrength - 0.15F) / 0.70F, "rec_fx_glow", mx, my, fAlpha, hits);
            } finally {
                ScissorUtils.restoreScissor();
            }
        }

        curY += studioCardH + 14.0F;

        // =====================================================================
        // 3. RECORDED PRODUCTS & RENDERED OUTPUTS GALLERY (Front & Center!)
        // =====================================================================
        List<RecordClip> allClips = mgr.getClips();
        List<RecordClip> shown = new ArrayList<>();
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        for (RecordClip c : allClips) {
            if (activeFilter == LibraryFilter.RAW && c.rendered) continue;
            if (activeFilter == LibraryFilter.RENDERED && !c.rendered) continue;
            if (!q.isEmpty() && !c.name.toLowerCase(Locale.ROOT).contains(q)
                    && !c.effectsSummary.toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            shown.add(c);
        }

        float libHeaderH = 28.0F;
        RenderUtils.drawString(AetherisPalette.titleSm(), x + 2.0F, curY + 13.0F,
                "Recordings & Renders (" + shown.size() + ")",
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        float refW = 58.0F;
        float refX = x + fullW - refW;
        drawChip(refX, curY + 2.0F, refW, 22.0F, "Refresh", false, mx, my, alpha, hits, () -> {
            mgr.refreshClips();
            SoundUtils.play("clicksound");
        });

        float filterRight = refX - 7.0F;
        LibraryFilter[] filters = {LibraryFilter.RENDERED, LibraryFilter.RAW, LibraryFilter.ALL};
        String[] filterLabels = {"Rendered", "Raw", "All"};
        for (int i = 0; i < filters.length; i++) {
            final LibraryFilter lf = filters[i];
            float fw = Math.max(40.0F, AetherisPalette.labelSm().getWidth(filterLabels[i]) + 15.0F);
            filterRight -= fw;
            drawChip(filterRight, curY + 2.0F, fw, 22.0F, filterLabels[i], activeFilter == lf, mx, my, alpha, hits, () -> {
                activeFilter = lf;
                SoundUtils.play("clicksound");
            });
            filterRight -= 4.0F;
        }

        curY += libHeaderH + 8.0F;

        if (shown.isEmpty()) {
            float emptyH = 84.0F;
            AetherisPalette.drawAcrylicPanel(x, curY, fullW, emptyH, AetherisPalette.RADIUS_CARD,
                    0x11161B, 0.56F * alpha, 0xFFFFFF, 0.055F * alpha, 0.0F, 0.0F, false);
            RenderUtils.drawString(AetherisPalette.labelLg(), x + fullW * 0.5F, curY + 32.0F,
                    "No recordings yet",
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE, 0.85F * alpha), FontAlignment.CENTER, FontAlignment.CENTER);
            RenderUtils.drawString(AetherisPalette.labelSm(), x + fullW * 0.5F, curY + 52.0F,
                    "Press " + (s.toggleKeyCode == 0 ? "Record" : BindUtils.getKeyName(s.toggleKeyCode))
                            + " anywhere (Main Menu or In-Game) · Captures Game Audio only",
                    AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.80F * alpha), FontAlignment.CENTER, FontAlignment.CENTER);
            curY += emptyH;
        } else {
            float cardGap = 14.0F;
            float cardW = (float) Math.floor((fullW - cardGap) * 0.5F);
            float thumbH = Math.round(cardW * 0.48F);
            float cardH = thumbH + 74.0F;

            for (int i = 0; i < shown.size(); i++) {
                RecordClip clip = shown.get(i);
                int col = i & 1;
                int row = i >> 1;
                float cxCard = x + col * (cardW + cardGap);
                float cyCard = curY + row * (cardH + cardGap);
                boolean isSelected = selClip != null && selClip.videoFile.equals(clip.videoFile);
                drawClipCard(clip, cxCard, cyCard, cardW, cardH, thumbH, isSelected, mx, my, alpha, hits);
            }
            int rows = (shown.size() + 1) / 2;
            curY += rows * cardH + Math.max(0, rows - 1) * cardGap;
        }

        return (curY - y) + 12.0F;
    }

    private static void drawClipCard(RecordClip clip, float x, float y, float w, float h, float thumbH,
                                     boolean selected, int mx, int my, float alpha, AetherisMusicPanel.HitRegistrar hits) {
        boolean hovered = mx >= x && mx <= x + w && my >= y && my <= y + h;
        int fillRgb = selected ? AetherisPalette.primaryContainer() : 0x11161B;
        float fillAlpha = selected ? 0.36F : (hovered ? 0.66F : 0.56F);

        AetherisPalette.drawAcrylicPanel(x, y, w, h, AetherisPalette.RADIUS_CARD,
                fillRgb, fillAlpha * alpha, 0xFFFFFF, (selected ? 0.14F : 0.055F) * alpha, 0.0F, 0.0F, false);

        float tPad = 6.0F;
        float tx = x + tPad;
        float ty = y + tPad;
        float tw = w - tPad * 2.0F;
        float th = thumbH - tPad;
        RenderUtils.beginRoundedStencil(tx, ty, tw, th, AetherisPalette.RADIUS_SM);
        try {
            Texture tex = clip.getOrLoadThumb();
            if (tex != null) {
                RenderUtils.drawImage(tx, ty, tw, th, tex, AetherisPalette.rgba(0xFFFFFF, alpha), false);
            } else {
                RenderUtils.drawRect(tx, ty, tw, th, AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.90F * alpha));
                RenderUtils.drawString(AetherisPalette.monoSm(), tx + tw * 0.5F, ty + th * 0.5F,
                        clip.formatResolutionTag() + " · " + Math.round(clip.fps) + " FPS",
                        AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.80F * alpha),
                        FontAlignment.CENTER, FontAlignment.CENTER);
            }
            RenderUtils.drawVerticalGradientRect(Math.round(tx), Math.round(ty + th - 30.0F),
                    Math.round(tx + tw), Math.round(ty + th),
                    0x00000000, AetherisPalette.rgba(0x0B0C0F, 0.76F * alpha));
        } finally {
            RenderUtils.endRoundedStencil();
        }

        String badge = clip.rendered ? "BLUR" : "RAW";
        float bw = clip.rendered ? 42.0F : 38.0F;
        if (clip.rendered) {
            AetherisPalette.drawSmokePill(tx + 6.0F, ty + 6.0F, bw, 17.0F, 8.5F, 0, 0.92F * alpha, 3.1F);
        } else {
            RenderUtils.drawSmoothRoundedRect(tx + 6.0F, ty + 6.0F, bw, 17.0F, 8.5F,
                    AetherisPalette.rgba(AetherisPalette.surfaceLowest(), 0.84F * alpha));
        }
        RenderUtils.drawString(AetherisPalette.monoSm(), tx + 6.0F + bw * 0.5F, ty + 14.5F, badge,
                AetherisPalette.rgba(0xFFFFFF, alpha), FontAlignment.CENTER, FontAlignment.CENTER);

        String spec = clip.formatResolutionTag() + " · " + Math.round(clip.fps) + "fps · " + clip.formatDuration();
        RenderUtils.drawString(AetherisPalette.monoSm(), tx + tw - 7.0F, ty + th - 10.0F, spec,
                AetherisPalette.rgba(0xF3F4F6, 0.94F * alpha), FontAlignment.RIGHT, FontAlignment.CENTER);

        hits.addClick(tx, ty, tw, th, () -> {
            ClientRecorderManager.INSTANCE.setSelectedClip(clip);
            SoundUtils.play("clicksound");
        });

        float infoY = ty + th + 10.0F;
        RenderUtils.drawString(AetherisPalette.labelLg(), tx + 2.0F, infoY, truncate(clip.name, 28),
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        String sub = clip.formatFileSize()
                + (clip.effectsSummary.isEmpty() ? "" : (" · " + truncate(clip.effectsSummary, 24)));
        RenderUtils.drawString(AetherisPalette.labelSm(), tx + 2.0F, infoY + 15.0F, sub,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.82F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        float actY = y + h - 27.0F;
        float actH = 20.0F;
        float ax = tx;
        ax += drawChip(ax, actY, 54.0F, actH, "Render", false, mx, my, alpha, hits, () -> {
            ClientRecorderManager.INSTANCE.setSelectedClip(clip);
            ClientRecorderManager.INSTANCE.startRender(clip);
            SoundUtils.play("clicksound");
        }) + 4.0F;
        ax += drawChip(ax, actY, 44.0F, actH, "Play", false, mx, my, alpha, hits, () -> {
            ClientRecorderManager.INSTANCE.openClip(clip);
            SoundUtils.play("clicksound");
        }) + 4.0F;
        ax += drawChip(ax, actY, 52.0F, actH, "Reveal", false, mx, my, alpha, hits, () -> {
            ClientRecorderManager.INSTANCE.revealClipInFolder(clip);
            SoundUtils.play("clicksound");
        }) + 4.0F;

        float delW = 36.0F;
        float delX = x + w - tPad - delW;
        if (delX >= ax) {
            drawChip(delX, actY, delW, actH, "Del", false, mx, my, alpha, hits, () -> {
                ClientRecorderManager.INSTANCE.deleteClip(clip);
                SoundUtils.play("clicksound");
            });
        }
    }

    private static float drawChip(float x, float y, float w, float h, String label, boolean active,
                                  int mx, int my, float alpha, AetherisMusicPanel.HitRegistrar hits, Runnable onClick) {
        boolean hov = mx >= x && mx <= x + w && my >= y && my <= y + h;
        if (active) {
            AetherisPalette.drawSmokePill(x, y, w, h, h * 0.5F, 0, (0.86F + (hov ? 0.10F : 0.0F)) * alpha, x * 0.03F);
        } else {
            RenderUtils.drawSmoothRoundedRect(x, y, w, h, h * 0.5F,
                    AetherisPalette.lerpRgba(AetherisPalette.surfaceLowest(), AetherisPalette.primary(),
                            hov ? 0.16F : 0.0F, (hov ? 0.78F : 0.56F) * alpha));
        }
        RenderUtils.drawString(AetherisPalette.labelSm(), x + w * 0.5F, y + h * 0.5F, label,
                AetherisPalette.rgba(active ? 0xFFFFFF : AetherisPalette.ON_SURFACE_VARIANT, alpha),
                FontAlignment.CENTER, FontAlignment.CENTER);
        hits.addClick(x, y, w, h, onClick);
        return w;
    }

    private static void drawMiniSlider(float x, float y, float w, String label, String valueText,
                                       float ratio, String dragId, int mx, int my, float alpha,
                                       AetherisMusicPanel.HitRegistrar hits) {
        float r = MathHelper.clamp(ratio, 0.0F, 1.0F);
        RenderUtils.drawString(AetherisPalette.labelSm(), x, y + 6.0F, label,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.monoSm(), x + w, y + 6.0F, valueText,
                AetherisPalette.rgba(AetherisPalette.primary(), alpha), FontAlignment.RIGHT, FontAlignment.CENTER);
        boolean hov = mx >= x - 4.0F && mx <= x + w + 4.0F && my >= y + 12.0F && my <= y + 28.0F;
        AetherisPalette.drawFluentSlider(x, y + 17.0F, w, r, hov ? 1.0F : 0.0F, alpha);
        hits.addDrag(x - 4.0F, y + 12.0F, w + 8.0F, 18.0F, dragId, x, w);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : (s.substring(0, Math.max(1, max - 1)) + "…");
    }
}
