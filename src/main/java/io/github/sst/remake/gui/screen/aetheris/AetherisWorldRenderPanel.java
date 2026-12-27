package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.render.MonetModule;
import io.github.sst.remake.module.impl.render.WorldEffectModule;
import io.github.sst.remake.module.impl.world.WeatherModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ColorSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.porting.CoreRenderer;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.system.io.audio.SoundUtils;
import net.minecraft.util.math.MathHelper;

import java.util.Locale;
import java.util.function.BiConsumer;

/**
 * Interactive Real-Scene Atmosphere Studio for Jello Next's World Render tab:
 * - Live procedural diorama reacting in real time to Sky/Time, Weather/Drizzle, Line Glyphs,
 *   Fog Blur & Floating Mist, Haze Filter, Rain Reflections, and Monet Dynamic Color Sync.
 * - Clickable glowing hotspot dots placed directly on the scene elements — clicking a dot
 *   opens a clean focused inspector dock underneath with zero performance overhead when closed.
 */
public final class AetherisWorldRenderPanel {

    public enum Hotspot {
        SKY("Sky & Time", "Time of day, day-cycle speed & sky lighting", 0.78F, 0.22F),
        WEATHER("Weather & Drizzle", "Rain, Snow, Thunder, Lightning & White Drizzle", 0.21F, 0.24F),
        GLYPHS("Line Glyphs", "Floating 3D geometric lines & sky nodes", 0.50F, 0.20F),
        FOG("Fog & Mist", "Radial depth Fog Blur & volumetric Floating Fog", 0.27F, 0.55F),
        HAZE("Haze Filter", "Dreamy chromatic dispersion, bloom & soft haze", 0.69F, 0.51F),
        REFLECT("Reflections", "Glossy wet-ground puddles & rain ripples", 0.48F, 0.80F),
        MONET("Monet Sync", "Dynamic album-cover color palette extraction", 0.84F, 0.77F);

        public final String title;
        public final String subtitle;
        public final float u;
        public final float v;

        Hotspot(String title, String subtitle, float u, float v) {
            this.title = title;
            this.subtitle = subtitle;
            this.u = u;
            this.v = v;
        }
    }

    private static Hotspot activeHotspot = Hotspot.FOG;
    private static final float[] hotspotHover = new float[Hotspot.values().length];
    private static float sceneTimeSec = 0.0F;
    private static float inspectorSwapAnim = 1.0F;

    private AetherisWorldRenderPanel() {}

    public static void selectHotspot(Hotspot hs) {
        if (hs != null && hs != activeHotspot) {
            activeHotspot = hs;
            inspectorSwapAnim = 0.0F;
        }
    }

    public static Hotspot getActiveHotspot() {
        return activeHotspot;
    }

    /** Smoothly pans the live Minecraft camera when the user drags on the real-game viewport. */
    public static void handleCameraLookDrag(float dx, float dy) {
        var mc = net.minecraft.client.MinecraftClient.getInstance();
        if (mc == null || mc.player == null) return;
        if (Math.abs(dx) < 0.01F && Math.abs(dy) < 0.01F) return;
        mc.player.setYaw(mc.player.getYaw() + dx * 0.36F);
        mc.player.setPitch(MathHelper.clamp(mc.player.getPitch() + dy * 0.28F, -85.0F, 85.0F));
    }

    public static void handleDrag(String dragId, float ratio) {
        float r = MathHelper.clamp(ratio, 0.0F, 1.0F);
        WorldEffectModule we = Client.INSTANCE.moduleManager.getModule(WorldEffectModule.class);
        WeatherModule wm = Client.INSTANCE.moduleManager.getModule(WeatherModule.class);
        MonetModule mm = Client.INSTANCE.moduleManager.getModule(MonetModule.class);
        switch (dragId) {
            case "wr_time" -> { if (wm != null) { if (!wm.enabled) wm.setEnabled(true); wm.timePreset.setValue("Custom"); applySlider(wm.time, r); } }
            case "wr_time_speed" -> { if (wm != null) { if (!wm.enabled) wm.setEnabled(true); applySlider(wm.timeSpeed, r); } }
            case "wr_rain" -> { if (wm != null) { if (!wm.enabled) wm.setEnabled(true); if ("Clear".equals(wm.mode.value)) wm.mode.setValue("Rain"); applySlider(wm.rainStrength, r); } }
            case "wr_snow" -> { if (wm != null) { if (!wm.enabled) wm.setEnabled(true); if ("Clear".equals(wm.mode.value)) wm.mode.setValue("Snow"); applySlider(wm.snowStrength, r); } }
            case "wr_thunder" -> { if (wm != null) { if (!wm.enabled) wm.setEnabled(true); if ("Clear".equals(wm.mode.value)) wm.mode.setValue("Thunder"); applySlider(wm.thunderStrength, r); } }
            case "wr_drizzle_dens" -> { enableWeFeature(we, we != null ? we.whiteDrizzle : null); applySlider(we != null ? we.drizzleDensity : null, r); }
            case "wr_drizzle_op" -> { enableWeFeature(we, we != null ? we.whiteDrizzle : null); applySlider(we != null ? we.drizzleOpacity : null, r); }
            case "wr_drizzle_len" -> { enableWeFeature(we, we != null ? we.whiteDrizzle : null); applySlider(we != null ? we.drizzleLength : null, r); }
            case "wr_drizzle_breeze" -> { enableWeFeature(we, we != null ? we.whiteDrizzle : null); applySlider(we != null ? we.drizzleBreeze : null, r); }
            case "wr_glyph_cnt" -> { enableWeFeature(we, we != null ? we.lineGlyphs : null); applySlider(we != null ? we.glyphsCount : null, r); }
            case "wr_glyph_op" -> { enableWeFeature(we, we != null ? we.lineGlyphs : null); applySlider(we != null ? we.glyphsOpacity : null, r); }
            case "wr_fog_dist" -> { enableWeFeature(we, we != null ? we.fogBlur : null); applySlider(we != null ? we.fogDistance : null, r); }
            case "wr_fog_fade" -> { enableWeFeature(we, we != null ? we.fogBlur : null); applySlider(we != null ? we.fogFade : null, r); }
            case "wr_fog_tint" -> { enableWeFeature(we, we != null ? we.fogBlur : null); applySlider(we != null ? we.fogTint : null, r); }
            case "wr_drift_dens" -> { enableWeFeature(we, we != null ? we.floatingFog : null); applySlider(we != null ? we.driftDensity : null, r); }
            case "wr_drift_range" -> { enableWeFeature(we, we != null ? we.floatingFog : null); applySlider(we != null ? we.driftRange : null, r); }
            case "wr_drift_speed" -> { enableWeFeature(we, we != null ? we.floatingFog : null); applySlider(we != null ? we.driftSpeed : null, r); }
            case "wr_haze_int" -> { enableWeFeature(we, we != null ? we.hazeFilter : null); applySlider(we != null ? we.hazeIntensity : null, r); }
            case "wr_haze_disp" -> { enableWeFeature(we, we != null ? we.hazeFilter : null); applySlider(we != null ? we.hazeDispersion : null, r); }
            case "wr_haze_over" -> { enableWeFeature(we, we != null ? we.hazeFilter : null); applySlider(we != null ? we.hazeOverexposure : null, r); }
            case "wr_haze_soft" -> { enableWeFeature(we, we != null ? we.hazeFilter : null); applySlider(we != null ? we.hazeSoftness : null, r); }
            case "wr_monet_str" -> { if (mm != null) { if (!mm.enabled) mm.setEnabled(true); applySlider(mm.strength, r); } }
            case "wr_monet_boost" -> { if (mm != null) { if (!mm.enabled) mm.setEnabled(true); applySlider(mm.colorBoost, r); } }
            case "wr_monet_sec" -> { if (mm != null) { if (!mm.enabled) mm.setEnabled(true); applySlider(mm.seconds, r); } }
            default -> {}
        }
    }

    private static void enableWeFeature(WorldEffectModule we, BooleanSetting feat) {
        if (we == null) return;
        if (!we.enabled) we.setEnabled(true);
        if (feat != null && !feat.value) feat.setValue(true);
    }

    private static void applySlider(SliderSetting s, float ratio) {
        if (s == null) return;
        float raw = s.min + ratio * (s.max - s.min);
        float snapped = s.increment > 0.0F ? (Math.round(raw / s.increment) * s.increment) : raw;
        s.setValue(MathHelper.clamp(snapped, s.min, s.max));
    }

    public static float render(float x, float y, float fullW, int mx, int my, float alpha, float dt,
                               AetherisMusicPanel.HitRegistrar hits,
                               BiConsumer<ColorSetting, float[]> openColorPicker) {
        sceneTimeSec += dt;
        inspectorSwapAnim = AetherisPalette.approach(inspectorSwapAnim, 1.0F, 12.0F, dt);

        WorldEffectModule we = Client.INSTANCE.moduleManager.getModule(WorldEffectModule.class);
        WeatherModule wm = Client.INSTANCE.moduleManager.getModule(WeatherModule.class);
        MonetModule mm = Client.INSTANCE.moduleManager.getModule(MonetModule.class);

        float curY = y;

        // =====================================================================
        // 1. LIVE REAL IN-GAME MINECRAFT WORLD VIEWPORT (Click Dots / Drag to Look!)
        // =====================================================================
        float sceneH = 286.0F;
        float sceneR = AetherisPalette.RADIUS_MD;

        // Subtle dark outer frame
        CoreRenderer.drawAcrylicGlassSDF(x, curY, fullW, sceneH, sceneR,
                0x0A0E12, 0.78F * alpha, 1.0F, 0xFFFFFF, 0.07F * alpha, false);

        float sx = x + 1.5F;
        float sy = curY + 1.5F;
        float sw = fullW - 3.0F;
        float sh = sceneH - 3.0F;
        boolean hasLiveWorld = CoreRenderer.hasWorldPreview();

        if (hasLiveWorld) {
            // Compute aspect-preserving cover UV crop + OpenGL Y-flip (vTop -> vBot)
            float srcAspect = (float) CoreRenderer.getWorldPreviewWidth() / Math.max(1.0F, CoreRenderer.getWorldPreviewHeight());
            float dstAspect = sw / Math.max(1.0F, sh);
            float u0 = 0.0F, u1 = 1.0F, vTop = 1.0F, vBot = 0.0F;
            if (dstAspect > srcAspect) {
                float visibleV = MathHelper.clamp(srcAspect / dstAspect, 0.25F, 1.0F);
                float centerV = 0.53F;
                vTop = Math.min(1.0F, centerV + visibleV * 0.5F);
                vBot = Math.max(0.0F, vTop - visibleV);
            } else {
                float visibleU = MathHelper.clamp(dstAspect / srcAspect, 0.25F, 1.0F);
                u0 = 0.5F - visibleU * 0.5F;
                u1 = 0.5F + visibleU * 0.5F;
            }
            // Single-pass SDF-AA rounded live Minecraft world texture (ZERO stencil, ZERO jaggedness!)
            CoreRenderer.drawRoundedTextureSDF(sx, sy, sw, sh, sceneR - 1.5F,
                    CoreRenderer.getWorldPreviewTexId(), u0, vTop, u1, vBot, alpha);
            // Subtle edge scrim so top pills & hotspot labels remain crisp against bright noon skies
            CoreRenderer.drawRoundedOutlineSDF(x, curY, fullW, sceneH, sceneR, 1.25F,
                    AetherisPalette.rgba(0xFFFFFF, 0.11F * alpha));
            // Register background camera look-drag hitbox FIRST (hotspot dots & chips added later win click priority)
            hits.addDrag(sx, sy, sw, sh, "wr_camera", sx, sw);
        } else {
            // Fallback preview only when no Minecraft world is loaded
            RenderUtils.beginRoundedStencil(sx, sy, sw, sh, sceneR - 1.5F);
            ScissorUtils.startScissorRect(sx, sy, sw, sh);
            try {
                drawLiveDioramaScene(sx, sy, sw, sh, we, wm, mm, alpha);
            } finally {
                ScissorUtils.restoreScissor();
                RenderUtils.endRoundedStencil();
            }
            CoreRenderer.drawRoundedOutlineSDF(x, curY, fullW, sceneH, sceneR, 2.4F,
                    AetherisPalette.rgba(0x0E1115, 0.90F * alpha));
            CoreRenderer.drawRoundedOutlineSDF(x, curY, fullW, sceneH, sceneR, 1.15F,
                    AetherisPalette.rgba(0xFFFFFF, 0.095F * alpha));
        }

        // Top-left live status badge + Top-right quick master toggles (WorldEffect | Weather | Monet)
        String badgeText = hasLiveWorld ? "Click the dot hey " : "Scene Preview · Join world for Live";
        float badgeW = AetherisPalette.labelSm().getWidth(badgeText) + 28.0F;
        RenderUtils.drawSmoothRoundedRect(x + 12.0F, curY + 10.0F, badgeW, 22.0F, 11.0F,
                AetherisPalette.rgba(0x090C10, 0.72F * alpha));
        float livePulse = 0.55F + 0.45F * (float) Math.sin(sceneTimeSec * 3.6F);
        RenderUtils.drawSmoothRoundedRect(x + 20.0F, curY + 18.0F, 6.0F, 6.0F, 3.0F,
                AetherisPalette.rgba(hasLiveWorld ? 0x6EE7B7 : 0xFBBF24, livePulse * alpha));
        RenderUtils.drawString(AetherisPalette.labelSm(), x + 31.0F, curY + 21.0F, badgeText,
                AetherisPalette.rgba(0xEEF3FA, 0.94F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        float pillRight = x + fullW - 12.0F;
        if (mm != null) {
            float wMon = 62.0F;
            pillRight -= wMon;
            drawSceneChip(pillRight, curY + 10.0F, wMon, 22.0F, "Monet", mm.enabled, mx, my, alpha, hits, () -> {
                mm.toggle();
                SoundUtils.play("clicksound");
            });
            pillRight -= 5.0F;
        }
        if (wm != null) {
            float wWea = 68.0F;
            pillRight -= wWea;
            drawSceneChip(pillRight, curY + 10.0F, wWea, 22.0F, "Weather", wm.enabled, mx, my, alpha, hits, () -> {
                wm.toggle();
                SoundUtils.play("clicksound");
            });
            pillRight -= 5.0F;
        }
        if (we != null) {
            float wFx = 82.0F;
            pillRight -= wFx;
            drawSceneChip(pillRight, curY + 10.0F, wFx, 22.0F, "WorldEffect", we.enabled, mx, my, alpha, hits, () -> {
                we.toggle();
                SoundUtils.play("clicksound");
            });
        }

        // Draw the 7 interactive glowing hotspot dots on top of the scene!
        Hotspot[] allSpots = Hotspot.values();
        for (int i = 0; i < allSpots.length; i++) {
            Hotspot hs = allSpots[i];
            float hx = sx + sw * hs.u;
            float hy = sy + sh * hs.v;
            boolean selected = (hs == activeHotspot);
            boolean featureOn = isHotspotActive(hs, we, wm, mm);
            boolean hov = Math.hypot(mx - hx, my - hy) <= 17.0F;
            hotspotHover[i] = AetherisPalette.approach(hotspotHover[i], (hov || selected) ? 1.0F : 0.0F, 14.0F, dt);

            float pulse = 0.5F + 0.5F * (float) Math.sin(sceneTimeSec * 3.1F + i * 1.1F);
            int dotRgb = (selected || featureOn) ? AetherisPalette.primary() : 0xD2DAE6;

            // Expanding soft radar pulse ring
            float ringR = (selected ? 12.5F : 9.5F) + pulse * 4.5F + hotspotHover[i] * 2.0F;
            CoreRenderer.drawRoundedOutlineSDF(hx - ringR, hy - ringR, ringR * 2.0F, ringR * 2.0F, ringR, 1.3F,
                    AetherisPalette.rgba(dotRgb, (selected ? 0.65F : (featureOn ? 0.42F : 0.24F)) * (1.0F - pulse * 0.45F) * alpha));

            // Translucent glass halo disk (crisp high-contrast ring over bright sky / haze)
            float haloR = 8.0F + hotspotHover[i] * 2.2F;
            RenderUtils.drawSmoothRoundedRect(hx - haloR, hy - haloR, haloR * 2.0F, haloR * 2.0F, haloR,
                    AetherisPalette.rgba(0x090D12, (0.80F + 0.14F * hotspotHover[i]) * alpha));
            CoreRenderer.drawRoundedOutlineSDF(hx - haloR, hy - haloR, haloR * 2.0F, haloR * 2.0F, haloR, 1.0F,
                    AetherisPalette.rgba(0xFFFFFF, (0.28F + 0.24F * hotspotHover[i]) * alpha));

            // Glowing inner dot
            float coreR = selected ? 4.4F : (3.4F + hotspotHover[i] * 0.8F);
            RenderUtils.drawSmoothRoundedRect(hx - coreR, hy - coreR, coreR * 2.0F, coreR * 2.0F, coreR,
                    AetherisPalette.rgba(selected ? 0xFFFFFF : dotRgb, (0.92F + 0.08F * hotspotHover[i]) * alpha));

            // Floating frosted label pill (always crisp & legible even against bright bloom/sky)
            float lblAlpha = (selected ? 0.98F : (0.76F + 0.22F * hotspotHover[i])) * alpha;
            float lblW = AetherisPalette.labelSm().getWidth(hs.title) + 14.0F;
            float lblH = 19.0F;
            float lblX = MathHelper.clamp(hx - lblW * 0.5F, sx + 8.0F, sx + sw - lblW - 8.0F);
            float lblY = (hy + 14.0F + lblH < sy + sh - 6.0F) ? (hy + 13.0F) : (hy - 13.0F - lblH);
            RenderUtils.drawSmoothRoundedRect(lblX, lblY, lblW, lblH, lblH * 0.5F,
                    AetherisPalette.rgba(selected ? AetherisPalette.primary() : 0x090D12,
                            (selected ? 0.88F : 0.78F) * lblAlpha));
            RenderUtils.drawString(AetherisPalette.labelSm(), lblX + lblW * 0.5F, lblY + lblH * 0.5F, hs.title,
                    AetherisPalette.rgba(selected ? 0xFFFFFF : 0xEEF3FA, lblAlpha),
                    FontAlignment.CENTER, FontAlignment.CENTER);

            hits.addClick(hx - 18.0F, hy - 18.0F, 36.0F, 36.0F, () -> {
                selectHotspot(hs);
                SoundUtils.play("clicksound");
            });
            hits.addClick(lblX, lblY, lblW, lblH, () -> {
                selectHotspot(hs);
                SoundUtils.play("clicksound");
            });
        }

        curY += sceneH + 14.0F;

        // =====================================================================
        // 2. FOCUSED HOTSPOT INSPECTOR CARD (Only settings for the clicked dot!)
        // =====================================================================
        float inspEase = AetherisPalette.fluentEase(inspectorSwapAnim);
        float inspAlpha = alpha * (0.45F + 0.55F * inspEase);
        float inspY = curY + (1.0F - inspEase) * 6.0F;
        float inspH = renderHotspotInspector(x, inspY, fullW, mx, my, inspAlpha, we, wm, mm, hits, openColorPicker);
        curY += inspH + 10.0F;

        return curY - y;
    }

    private static boolean isHotspotActive(Hotspot hs, WorldEffectModule we, WeatherModule wm, MonetModule mm) {
        return switch (hs) {
            case SKY -> wm != null && wm.enabled && (!"Custom".equals(wm.timePreset.value) || wm.time.value > 0.0F);
            case WEATHER -> (wm != null && wm.enabled && !"Clear".equals(wm.mode.value))
                    || (we != null && we.enabled && we.whiteDrizzle.value);
            case GLYPHS -> we != null && we.enabled && we.lineGlyphs.value;
            case FOG -> we != null && we.enabled && (we.fogBlur.value || we.floatingFog.value);
            case HAZE -> we != null && we.enabled && we.hazeFilter.value;
            case REFLECT -> we != null && we.enabled && we.rainReflections.value;
            case MONET -> mm != null && mm.enabled;
        };
    }

    private static void drawLiveDioramaScene(float x, float y, float w, float h,
                                             WorldEffectModule we, WeatherModule wm, MonetModule mm, float alpha) {
        // Resolve time-of-day palette (Sunrise / Noon / Sunset / Midnight)
        float hour = 13.0F;
        if (wm != null && wm.enabled) {
            hour = switch (wm.timePreset.value) {
                case "Sunrise" -> 6.0F;
                case "Noon" -> 12.5F;
                case "Sunset" -> 18.2F;
                case "Midnight" -> 0.5F;
                default -> wm.time.value > 0.01F ? wm.time.value : 13.0F;
            };
        }
        boolean isNight = hour < 5.2F || hour > 19.6F;
        boolean isSunset = (hour >= 16.8F && hour <= 19.6F) || (hour >= 5.2F && hour <= 7.4F);

        int skyTop = isNight ? 0x090F1E : (isSunset ? 0x1E203C : 0x22466E);
        int skyBot = isNight ? 0x18253E : (isSunset ? 0x8F5364 : 0x76A4C6);
        int groundTop = isNight ? 0x111A24 : (isSunset ? 0x201E28 : 0x1E3328);
        int groundBot = isNight ? 0x090D14 : (isSunset ? 0x111018 : 0x121F1A);

        // Apply Monet / active palette tint softly into sky atmosphere
        if (mm != null && mm.enabled) {
            float mBlend = MathHelper.clamp(mm.strength.value * 0.42F, 0.0F, 0.50F);
            int accent = AetherisPalette.primary();
            skyTop = AetherisPalette.lerpRgba(skyTop, accent, mBlend * 0.45F, 1.0F) & 0x00FFFFFF;
            skyBot = AetherisPalette.lerpRgba(skyBot, accent, mBlend * 0.65F, 1.0F) & 0x00FFFFFF;
        }

        // Apply Fog tint softly toward horizon when Fog Blur is enabled
        boolean fogOn = we != null && we.enabled && we.fogBlur.value;
        boolean driftOn = we != null && we.enabled && we.floatingFog.value;
        boolean hazeOn = we != null && we.enabled && we.hazeFilter.value;
        boolean reflectOn = we != null && we.enabled && we.rainReflections.value;
        boolean glyphsOn = we != null && we.enabled && we.lineGlyphs.value;

        if (fogOn && we.fogClientColor.value) {
            int fCol = we.fogColor.value & 0x00FFFFFF;
            skyBot = AetherisPalette.lerpRgba(skyBot, fCol, MathHelper.clamp(we.fogTint.value * 0.65F, 0.1F, 0.65F), 1.0F) & 0x00FFFFFF;
        }

        float horizonY = y + h * 0.62F;

        // 1) Sky Gradient
        RenderUtils.drawVerticalGradientRect(Math.round(x), Math.round(y), Math.round(x + w), Math.round(horizonY),
                AetherisPalette.rgba(skyTop, 0.96F * alpha), AetherisPalette.rgba(skyBot, 0.96F * alpha));

        // 2) Twinkling stars at night
        if (isNight) {
            for (int s = 0; s < 22; s++) {
                float sx = x + ((s * 97 + 23) % 100) * 0.01F * w;
                float sy = y + ((s * 53 + 11) % 45) * 0.01F * h;
                float tw = 0.35F + 0.65F * (float) Math.sin(sceneTimeSec * 2.4F + s * 1.7F);
                RenderUtils.drawSmoothRoundedRect(sx, sy, 2.2F, 2.2F, 1.1F, AetherisPalette.rgba(0xF2F6FF, tw * 0.85F * alpha));
            }
        }

        // 3) Sun / Moon Orb
        float orbX = x + w * 0.78F;
        float orbY = y + h * 0.22F;
        int orbCol = isNight ? 0xDCE6FF : (isSunset ? 0xFFD4A8 : 0xFFF4D4);
        RenderUtils.drawSmoothRoundedRect(orbX - 24.0F, orbY - 24.0F, 48.0F, 48.0F, 24.0F,
                AetherisPalette.rgba(orbCol, (hazeOn ? 0.28F : 0.14F) * alpha));
        RenderUtils.drawSmoothRoundedRect(orbX - 11.0F, orbY - 11.0F, 22.0F, 22.0F, 11.0F,
                AetherisPalette.rgba(orbCol, 0.92F * alpha));

        // 4) Floating Geometric Line Glyphs in Sky
        if (glyphsOn) {
            float gAlpha = MathHelper.clamp(we.glyphsOpacity.value, 0.25F, 1.0F) * alpha;
            float speedMul = we.glyphsSlowSpeed.value ? 0.35F : 0.85F;
            int gCount = Math.min(8, Math.max(3, Math.round(we.glyphsCount.value / 22.0F)));
            int gCol = AetherisPalette.rgba(AetherisPalette.primary(), 0.75F * gAlpha);
            int nodeCol = AetherisPalette.rgba(0xFFFFFF, 0.90F * gAlpha);
            for (int g = 0; g < gCount; g++) {
                float gx = x + w * (0.28F + (g * 0.11F) % 0.48F) + (float) Math.sin(sceneTimeSec * speedMul + g * 1.4F) * 14.0F;
                float gy = y + h * (0.14F + ((g * 37) % 24) * 0.01F) + (float) Math.cos(sceneTimeSec * speedMul * 0.8F + g) * 6.0F;
                float rad = 10.0F + (g % 3) * 5.0F;
                float ang = sceneTimeSec * speedMul * 0.6F + g * 0.9F;
                float x1 = gx + (float) Math.cos(ang) * rad;
                float y1 = gy + (float) Math.sin(ang) * rad * 0.6F;
                float x2 = gx + (float) Math.cos(ang + 2.1F) * rad;
                float y2 = gy + (float) Math.sin(ang + 2.1F) * rad * 0.6F;
                float x3 = gx + (float) Math.cos(ang + 4.2F) * rad;
                float y3 = gy + (float) Math.sin(ang + 4.2F) * rad * 0.6F;
                AetherisPalette.drawVectorStroke(new float[]{x1, y1, x2, y2, x3, y3}, true, 1.2F, gCol);
                RenderUtils.drawSmoothRoundedRect(x1 - 1.5F, y1 - 1.5F, 3.0F, 3.0F, 1.5F, nodeCol);
                RenderUtils.drawSmoothRoundedRect(x2 - 1.5F, y2 - 1.5F, 3.0F, 3.0F, 1.5F, nodeCol);
            }
        }

        // 5) Layered Distant Mountain Silhouettes (blocky stylized hills)
        int farHill = AetherisPalette.lerpRgba(skyBot, 0x101824, 0.52F, 1.0F) & 0x00FFFFFF;
        int nearHill = AetherisPalette.lerpRgba(groundTop, 0x0D131B, 0.42F, 1.0F) & 0x00FFFFFF;
        float[] ridgeH = {0.13F, 0.20F, 0.16F, 0.24F, 0.18F, 0.15F, 0.22F, 0.12F};
        float segW = w / ridgeH.length;
        for (int i = 0; i < ridgeH.length; i++) {
            float mh = h * ridgeH[i];
            RenderUtils.drawSmoothRoundedRect(x + i * segW - 6.0F, horizonY - mh, segW + 12.0F, mh + 12.0F, 10.0F,
                    AetherisPalette.rgba(farHill, 0.85F * alpha));
            float nh = mh * 0.56F;
            RenderUtils.drawSmoothRoundedRect(x + i * segW + 10.0F, horizonY - nh, segW + 8.0F, nh + 12.0F, 8.0F,
                    AetherisPalette.rgba(nearHill, 0.90F * alpha));
        }

        // 6) Volumetric Fog Blur & Floating Drift Mist Bands
        if (fogOn || driftOn) {
            int mistCol = fogOn ? (we.fogColor.value & 0x00FFFFFF) : (we.driftColor.value & 0x00FFFFFF);
            float fogA = fogOn ? MathHelper.clamp((1.0F - we.fogDistance.value / 280.0F) * 0.62F, 0.18F, 0.64F) : 0.25F;
            RenderUtils.drawVerticalGradientRect(Math.round(x), Math.round(horizonY - h * 0.26F),
                    Math.round(x + w), Math.round(horizonY + h * 0.12F),
                    AetherisPalette.rgba(mistCol, 0.0F), AetherisPalette.rgba(mistCol, fogA * alpha));
            if (driftOn) {
                float dSpd = Math.max(0.2F, we.driftSpeed.value / 80.0F);
                int motes = Math.min(20, Math.max(6, Math.round(we.driftDensity.value / 6.0F)));
                for (int m = 0; m < motes; m++) {
                    float mxP = x + ((sceneTimeSec * 18.0F * dSpd + m * 57.0F) % w);
                    float myP = horizonY - 34.0F + (float) Math.sin(sceneTimeSec * 1.4F + m) * 18.0F;
                    RenderUtils.drawSmoothRoundedRect(mxP, myP, 26.0F, 7.0F, 3.5F,
                            AetherisPalette.rgba(mistCol, 0.24F * alpha));
                }
            }
        }

        // 7) Ground & Glossy Wet Rain Reflection Pond
        RenderUtils.drawVerticalGradientRect(Math.round(x), Math.round(horizonY), Math.round(x + w), Math.round(y + h),
                AetherisPalette.rgba(groundTop, 0.98F * alpha), AetherisPalette.rgba(groundBot, 0.98F * alpha));

        float pondX = x + w * 0.22F;
        float pondW = w * 0.52F;
        float pondY = horizonY + 10.0F;
        float pondH = (y + h - pondY) - 10.0F;
        int pondBase = reflectOn ? skyBot : 0x16222E;
        float reflAlpha = reflectOn ? ("Cinematic SSR".equals(we.reflectionQuality.value) ? 0.56F : 0.36F) : 0.16F;
        RenderUtils.drawSmoothRoundedRect(pondX, pondY, pondW, pondH, pondH * 0.45F,
                AetherisPalette.rgba(pondBase, reflAlpha * alpha));
        if (reflectOn) {
            // Subtle specular sheen + expanding raindrop ripples
            RenderUtils.drawSmoothRoundedRect(pondX + pondW * 0.18F, pondY + pondH * 0.18F, pondW * 0.64F, pondH * 0.30F, 8.0F,
                    AetherisPalette.rgba(orbCol, 0.18F * alpha));
            for (int r = 0; r < 3; r++) {
                float cycle = (sceneTimeSec * 0.75F + r * 0.33F) % 1.0F;
                float rx = pondX + pondW * (0.25F + r * 0.25F);
                float ry = pondY + pondH * (0.45F + (r % 2) * 0.22F);
                float rw = 10.0F + cycle * 34.0F;
                float rh = 4.0F + cycle * 11.0F;
                CoreRenderer.drawRoundedOutlineSDF(rx - rw * 0.5F, ry - rh * 0.5F, rw, rh, rh * 0.5F, 1.1F,
                        AetherisPalette.rgba(0xE8F2FF, (1.0F - cycle) * 0.42F * alpha));
            }
        }

        // 8) Live Weather Precipitation (Rain / Snow / Thunder / White Drizzle)
        boolean drizzleOn = we != null && we.enabled && we.whiteDrizzle.value;
        boolean weatherActive = wm != null && wm.enabled && !"Clear".equals(wm.mode.value);
        if (weatherActive || drizzleOn) {
            boolean isSnow = weatherActive && "Snow".equals(wm.mode.value) && !drizzleOn;
            int pRgb = 0xD8E6F8;
            if (we != null && we.enabled && we.weatherColor.value) {
                int customCol = (isSnow ? we.snowColor.value : we.rainColor.value) & 0x00FFFFFF;
                if (customCol != 0xFFFFFF) pRgb = customCol;
            }
            if (drizzleOn) pRgb = 0xF5F8FF;

            float strength = isSnow ? (wm != null ? wm.snowStrength.value : 1.0F)
                    : (drizzleOn ? (we.drizzleDensity.value / 100.0F) : (wm != null ? wm.rainStrength.value : 1.0F));
            int count = Math.min(34, Math.max(8, Math.round(18.0F * strength)));
            float breeze = drizzleOn ? we.drizzleBreeze.value * 10.0F : 4.0F;
            for (int p = 0; p < count; p++) {
                float seed = p * 37.3F;
                float t = (sceneTimeSec * (isSnow ? 0.28F : 1.35F) + p * 0.097F) % 1.0F;
                float px = x + ((seed * 19.0F + t * breeze * 8.0F) % w);
                float py = y + t * h;
                if (isSnow) {
                    float drift = (float) Math.sin(sceneTimeSec * 2.5F + p) * 6.0F;
                    RenderUtils.drawSmoothRoundedRect(px + drift, py, 3.6F, 3.6F, 1.8F,
                            AetherisPalette.rgba(pRgb, 0.82F * alpha));
                } else {
                    float len = drizzleOn ? (12.0F * we.drizzleLength.value) : 13.0F;
                    float op = drizzleOn ? (we.drizzleOpacity.value / 100.0F) : 0.58F;
                    AetherisPalette.drawVectorStroke(new float[]{px, py, px - breeze * 0.45F, py + len}, false, 1.1F,
                            AetherisPalette.rgba(pRgb, op * alpha));
                }
            }
            // Subtle Thunder flash shimmer
            if (weatherActive && "Thunder".equals(wm.mode.value)) {
                float flashCycle = (sceneTimeSec * 0.42F) % 1.0F;
                if (flashCycle < 0.06F) {
                    float fA = (1.0F - flashCycle / 0.06F) * 0.24F * Math.min(1.5F, wm.thunderStrength.value) * alpha;
                    RenderUtils.drawRect(x, y, w, h, AetherisPalette.rgba(0xEEF4FF, fA));
                }
            }
        }

        // 9) Dreamy Haze Filter Overexposure Wash
        if (hazeOn) {
            float hA = MathHelper.clamp(we.hazeIntensity.value * we.hazeOverexposure.value * 0.26F, 0.04F, 0.28F) * alpha;
            RenderUtils.drawVerticalGradientRect(Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h),
                    AetherisPalette.rgba(0xFFF6EB, hA), AetherisPalette.rgba(AetherisPalette.primary(), hA * 0.45F));
        }

        // 10) Monet Color Prism Accent Indicator (lower-right crystal)
        float prismX = x + w * 0.84F;
        float prismY = y + h * 0.77F;
        if (mm != null && mm.enabled) {
            AetherisPalette.drawSmokePill(prismX - 18.0F, prismY - 6.0F, 36.0F, 12.0F, 6.0F, 0, 0.52F * alpha, 1.4F);
        }
    }

    private static float renderHotspotInspector(float x, float y, float fullW, int mx, int my, float alpha,
                                                WorldEffectModule we, WeatherModule wm, MonetModule mm,
                                                AetherisMusicPanel.HitRegistrar hits,
                                                BiConsumer<ColorSetting, float[]> openColorPicker) {
        float pad = 16.0F;
        float innerX = x + pad;
        float innerW = fullW - pad * 2.0F;
        float halfW = (innerW - 22.0F) * 0.5F;

        // Compute exact height dynamically per hotspot so card hugs its controls cleanly
        float bodyH = switch (activeHotspot) {
            case SKY -> 88.0F;
            case WEATHER -> 156.0F;
            case GLYPHS -> 84.0F;
            case FOG -> 154.0F;
            case HAZE -> 114.0F;
            case REFLECT -> 64.0F;
            case MONET -> 108.0F;
        };
        float cardH = 48.0F + bodyH;

        CoreRenderer.drawAcrylicGlassSDF(x, y, fullW, cardH, AetherisPalette.RADIUS_CARD,
                0x11161B, 0.58F * alpha, 1.0F, 0xFFFFFF, 0.055F * alpha, false);

        // Inspector Header
        RenderUtils.drawString(AetherisPalette.titleSm(), innerX, y + 18.0F, activeHotspot.title,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.labelSm(), innerX, y + 34.0F, activeHotspot.subtitle,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, 0.84F * alpha), FontAlignment.LEFT, FontAlignment.CENTER);

        // Quick hotspot selector pills along top-right of inspector header for fast keyboardless switching
        float rx = innerX + innerW;
        Hotspot[] spots = Hotspot.values();
        for (int i = spots.length - 1; i >= 0; i--) {
            Hotspot hs = spots[i];
            String shortTag = hs.title.split(" ")[0];
            float tw = Math.max(42.0F, AetherisPalette.labelSm().getWidth(shortTag) + 12.0F);
            rx -= tw;
            if (rx >= innerX + 220.0F) {
                drawSceneChip(rx, y + 11.0F, tw, 20.0F, shortTag, hs == activeHotspot, mx, my, alpha, hits, () -> {
                    selectHotspot(hs);
                    SoundUtils.play("clicksound");
                });
            }
            rx -= 4.0F;
        }

        RenderUtils.drawRect(innerX, y + 45.0F, innerW, 1.0F,
                AetherisPalette.rgba(0xFFFFFF, 0.06F * alpha));

        float cy = y + 54.0F;
        switch (activeHotspot) {
            case SKY -> {
                if (wm != null) {
                    drawModeRow(innerX, cy, innerW, "Time Preset", wm.timePreset, mx, my, alpha, hits, () -> {
                        if (!wm.enabled) wm.setEnabled(true);
                    });
                    cy += 30.0F;
                    drawSettingSlider(innerX, cy, halfW, wm.time, "wr_time", mx, my, alpha, hits);
                    drawSettingSlider(innerX + halfW + 22.0F, cy, halfW, wm.timeSpeed, "wr_time_speed", mx, my, alpha, hits);
                }
            }
            case WEATHER -> {
                if (wm != null) {
                    drawModeRow(innerX, cy, innerW, "Weather", wm.mode, mx, my, alpha, hits, () -> {
                        if (!wm.enabled) wm.setEnabled(true);
                    });
                    cy += 28.0F;
                    drawSettingSlider(innerX, cy, halfW, wm.rainStrength, "wr_rain", mx, my, alpha, hits);
                    drawSettingSlider(innerX + halfW + 22.0F, cy, halfW, wm.snowStrength, "wr_snow", mx, my, alpha, hits);
                    cy += 34.0F;
                    drawSettingSlider(innerX, cy, halfW, wm.thunderStrength, "wr_thunder", mx, my, alpha, hits);
                    drawModeRow(innerX + halfW + 22.0F, cy + 4.0F, halfW, "Storm", wm.lightning, mx, my, alpha, hits, null);
                    cy += 36.0F;
                }
                if (we != null) {
                    float tx = innerX;
                    tx += drawToggleChip(tx, cy, "White Drizzle", we.whiteDrizzle, we, mx, my, alpha, hits) + 6.0F;
                    tx += drawToggleChip(tx, cy, "Weather Color", we.weatherColor, we, mx, my, alpha, hits) + 8.0F;
                    if (we.weatherColor.value) {
                        tx += drawColorChip(tx, cy, "Rain Tint", we.rainColor, mx, my, alpha, hits, openColorPicker) + 6.0F;
                        drawColorChip(tx, cy, "Snow Tint", we.snowColor, mx, my, alpha, hits, openColorPicker);
                    }
                    cy += 28.0F;
                    if (we.whiteDrizzle.value) {
                        drawSettingSlider(innerX, cy, halfW, we.drizzleDensity, "wr_drizzle_dens", mx, my, alpha, hits);
                        drawSettingSlider(innerX + halfW + 22.0F, cy, halfW, we.drizzleBreeze, "wr_drizzle_breeze", mx, my, alpha, hits);
                    }
                }
            }
            case GLYPHS -> {
                if (we != null) {
                    float tx = innerX;
                    tx += drawToggleChip(tx, cy, "Line Glyphs", we.lineGlyphs, we, mx, my, alpha, hits) + 8.0F;
                    drawToggleChip(tx, cy, "Slow Growth", we.glyphsSlowSpeed, we, mx, my, alpha, hits);
                    cy += 30.0F;
                    drawSettingSlider(innerX, cy, halfW, we.glyphsCount, "wr_glyph_cnt", mx, my, alpha, hits);
                    drawSettingSlider(innerX + halfW + 22.0F, cy, halfW, we.glyphsOpacity, "wr_glyph_op", mx, my, alpha, hits);
                }
            }
            case FOG -> {
                if (we != null) {
                    float tx = innerX;
                    tx += drawToggleChip(tx, cy, "Fog Blur", we.fogBlur, we, mx, my, alpha, hits) + 6.0F;
                    tx += drawToggleChip(tx, cy, "Floating Fog", we.floatingFog, we, mx, my, alpha, hits) + 6.0F;
                    tx += drawToggleChip(tx, cy, "Dust Motes", we.floatingParticles, we, mx, my, alpha, hits) + 8.0F;
                    tx += drawColorChip(tx, cy, "Fog Color", we.fogColor, mx, my, alpha, hits, openColorPicker) + 6.0F;
                    drawColorChip(tx, cy, "Drift Color", we.driftColor, mx, my, alpha, hits, openColorPicker);
                    cy += 30.0F;
                    drawSettingSlider(innerX, cy, halfW, we.fogDistance, "wr_fog_dist", mx, my, alpha, hits);
                    drawSettingSlider(innerX + halfW + 22.0F, cy, halfW, we.fogFade, "wr_fog_fade", mx, my, alpha, hits);
                    cy += 36.0F;
                    drawSettingSlider(innerX, cy, halfW, we.fogTint, "wr_fog_tint", mx, my, alpha, hits);
                    drawSettingSlider(innerX + halfW + 22.0F, cy, halfW, we.driftDensity, "wr_drift_dens", mx, my, alpha, hits);
                    cy += 36.0F;
                    drawSettingSlider(innerX, cy, halfW, we.driftRange, "wr_drift_range", mx, my, alpha, hits);
                    drawSettingSlider(innerX + halfW + 22.0F, cy, halfW, we.driftSpeed, "wr_drift_speed", mx, my, alpha, hits);
                }
            }
            case HAZE -> {
                if (we != null) {
                    float tx = innerX;
                    tx += drawToggleChip(tx, cy, "Haze Filter", we.hazeFilter, we, mx, my, alpha, hits) + 8.0F;
                    drawToggleChip(tx, cy, "Terrain Adaptive", we.hazeAdaptive, we, mx, my, alpha, hits);
                    cy += 30.0F;
                    drawSettingSlider(innerX, cy, halfW, we.hazeIntensity, "wr_haze_int", mx, my, alpha, hits);
                    drawSettingSlider(innerX + halfW + 22.0F, cy, halfW, we.hazeDispersion, "wr_haze_disp", mx, my, alpha, hits);
                    cy += 36.0F;
                    drawSettingSlider(innerX, cy, halfW, we.hazeOverexposure, "wr_haze_over", mx, my, alpha, hits);
                    drawSettingSlider(innerX + halfW + 22.0F, cy, halfW, we.hazeSoftness, "wr_haze_soft", mx, my, alpha, hits);
                }
            }
            case REFLECT -> {
                if (we != null) {
                    float tx = innerX;
                    tx += drawToggleChip(tx, cy, "Rain Reflections", we.rainReflections, we, mx, my, alpha, hits) + 12.0F;
                    drawModeRow(tx, cy, innerX + innerW - tx, "Quality", we.reflectionQuality, mx, my, alpha, hits, () -> {
                        if (!we.enabled) we.setEnabled(true);
                        we.rainReflections.setValue(true);
                    });
                }
            }
            case MONET -> {
                if (mm != null) {
                    float tx = innerX;
                    float onW = 92.0F;
                    drawSceneChip(tx, cy, onW, 22.0F, mm.enabled ? "Monet: ON" : "Monet: OFF", mm.enabled, mx, my, alpha, hits, () -> {
                        mm.toggle();
                        SoundUtils.play("clicksound");
                    });
                    drawModeRow(tx + onW + 12.0F, cy, innerX + innerW - (tx + onW + 12.0F), "Engine", mm.colorSystem, mx, my, alpha, hits, null);
                    cy += 32.0F;
                    drawSettingSlider(innerX, cy, halfW, mm.strength, "wr_monet_str", mx, my, alpha, hits);
                    drawSettingSlider(innerX + halfW + 22.0F, cy, halfW, mm.colorBoost, "wr_monet_boost", mx, my, alpha, hits);
                    cy += 34.0F;
                    drawSettingSlider(innerX, cy, halfW, mm.seconds, "wr_monet_sec", mx, my, alpha, hits);
                }
            }
        }
        return cardH;
    }

    private static float drawToggleChip(float x, float y, String label, BooleanSetting setting,
                                        WorldEffectModule autoEnable, int mx, int my, float alpha,
                                        AetherisMusicPanel.HitRegistrar hits) {
        float w = Math.max(76.0F, AetherisPalette.labelSm().getWidth(label) + 20.0F);
        drawSceneChip(x, y, w, 22.0F, label, setting.value, mx, my, alpha, hits, () -> {
            boolean next = !setting.value;
            setting.setValue(next);
            if (next && autoEnable != null && !autoEnable.enabled) {
                autoEnable.setEnabled(true);
            }
            SoundUtils.play("clicksound");
        });
        return w;
    }

    private static float drawColorChip(float x, float y, String label, ColorSetting setting,
                                       int mx, int my, float alpha, AetherisMusicPanel.HitRegistrar hits,
                                       BiConsumer<ColorSetting, float[]> openColorPicker) {
        float w = Math.max(74.0F, AetherisPalette.labelSm().getWidth(label) + 32.0F);
        float h = 22.0F;
        boolean hov = mx >= x && mx <= x + w && my >= y && my <= y + h;
        RenderUtils.drawSmoothRoundedRect(x, y, w, h, h * 0.5F,
                AetherisPalette.rgba(0x0B0E12, (hov ? 0.88F : 0.72F) * alpha));
        RenderUtils.drawSmoothRoundedRect(x + 5.0F, y + 5.0F, 12.0F, 12.0F, 6.0F,
                AetherisPalette.rgba(setting.value & 0x00FFFFFF, alpha));
        RenderUtils.drawString(AetherisPalette.labelSm(), x + 22.0F, y + h * 0.5F, label,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        hits.addClick(x, y, w, h, () -> {
            if (openColorPicker != null) {
                openColorPicker.accept(setting, new float[]{x + w * 0.5F, y + h});
                SoundUtils.play("clicksound");
            }
        });
        return w;
    }

    private static void drawModeRow(float x, float y, float maxW, String label, ModeSetting setting,
                                    int mx, int my, float alpha, AetherisMusicPanel.HitRegistrar hits,
                                    Runnable onPicked) {
        RenderUtils.drawString(AetherisPalette.labelSm(), x, y + 11.0F, label,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        float cx = x + AetherisPalette.labelSm().getWidth(label) + 10.0F;
        for (String mode : setting.modes) {
            float mw = Math.max(38.0F, AetherisPalette.labelSm().getWidth(mode) + 13.0F);
            if (cx + mw > x + maxW + 2.0F) break;
            boolean active = mode.equals(setting.value);
            drawSceneChip(cx, y, mw, 22.0F, mode, active, mx, my, alpha, hits, () -> {
                setting.setValue(mode);
                if (onPicked != null) onPicked.run();
                SoundUtils.play("clicksound");
            });
            cx += mw + 4.0F;
        }
    }

    private static void drawSettingSlider(float x, float y, float w, SliderSetting setting, String dragId,
                                          int mx, int my, float alpha, AetherisMusicPanel.HitRegistrar hits) {
        if (setting == null) return;
        float ratio = (setting.max > setting.min)
                ? MathHelper.clamp((setting.value - setting.min) / (setting.max - setting.min), 0.0F, 1.0F)
                : 0.0F;
        String valTxt = setting.increment >= 1.0F
                ? String.valueOf(Math.round(setting.value))
                : String.format(Locale.US, "%.2f", setting.value);
        RenderUtils.drawString(AetherisPalette.labelSm(), x, y + 6.0F, setting.name,
                AetherisPalette.rgba(AetherisPalette.ON_SURFACE_VARIANT, alpha), FontAlignment.LEFT, FontAlignment.CENTER);
        RenderUtils.drawString(AetherisPalette.monoSm(), x + w, y + 6.0F, valTxt,
                AetherisPalette.rgba(AetherisPalette.primary(), alpha), FontAlignment.RIGHT, FontAlignment.CENTER);
        boolean hov = mx >= x - 4.0F && mx <= x + w + 4.0F && my >= y + 12.0F && my <= y + 28.0F;
        AetherisPalette.drawFluentSlider(x, y + 16.5F, w, ratio, hov ? 1.0F : 0.0F, alpha);
        hits.addDrag(x - 4.0F, y + 12.0F, w + 8.0F, 18.0F, dragId, x, w);
    }

    private static void drawSceneChip(float x, float y, float w, float h, String label, boolean active,
                                      int mx, int my, float alpha, AetherisMusicPanel.HitRegistrar hits,
                                      Runnable onClick) {
        boolean hov = mx >= x && mx <= x + w && my >= y && my <= y + h;
        if (active) {
            AetherisPalette.drawSmokePill(x, y, w, h, h * 0.5F, 0, (0.88F + (hov ? 0.10F : 0.0F)) * alpha, x * 0.03F);
        } else {
            RenderUtils.drawSmoothRoundedRect(x, y, w, h, h * 0.5F,
                    AetherisPalette.lerpRgba(0x0B0E12, AetherisPalette.primary(),
                            hov ? 0.16F : 0.0F, (hov ? 0.84F : 0.68F) * alpha));
        }
        RenderUtils.drawString(AetherisPalette.labelSm(), x + w * 0.5F, y + h * 0.5F, label,
                AetherisPalette.rgba(active ? 0xFFFFFF : AetherisPalette.ON_SURFACE_VARIANT, alpha),
                FontAlignment.CENTER, FontAlignment.CENTER);
        hits.addClick(x, y, w, h, onClick);
    }
}
