package io.github.sst.remake.module.impl.gui;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.Resources;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CompassModule extends Module {
    private static final Map<String, String> DIRECTIONS = new HashMap<String, String>() {{
        put("0", "S");
        put("90", "W");
        put("180", "N");
        put("270", "E");
        put("45", "SW");
        put("135", "NW");
        put("225", "NE");
        put("315", "SE");
    }};

    public CompassModule() {
        super(Category.GUI, "Compass", "Self explanatory.");
    }

    @Subscribe
    public void onRender(RenderClient2DEvent ignoredEvent) {
        if (io.github.sst.remake.module.impl.render.MvpOutroModule.shouldHideHud()) return;
        if (VisualThemeModule.isAetheris()) return;
        if (client.player != null && !client.options.hudHidden) {
            int halfMarkers = 5;
            int markerSpacing = 60;
            int debugOffset = !client.getDebugHud().shouldShowDebugHud() ? 0 : 60;

            List<Integer> angles = this.generateCompassAngles((int) wrapDegrees(client.player.yaw), halfMarkers);
            int baseAngle = angles.get(halfMarkers);
            if (baseAngle == 0 && wrapDegrees(client.player.yaw) > 345.0F) {
                baseAngle = 360;
            }

            float angleOffset = 7.0F + wrapDegrees(client.player.yaw) - (float) baseAngle;
            double scrollOffset = angleOffset / 15.0F * (float) markerSpacing;

            int boxW = halfMarkers * markerSpacing * 2;
            int boxH = 64;
            int defaultX = io.github.sst.remake.processor.impl.HudProcessor.hudWidth() / 2 - boxW / 2;
            int defaultY = 24 + debugOffset;
            int[] pos = io.github.sst.remake.Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                    "Compass", boxW, boxH, defaultX, defaultY
            );

            float centerX = pos[0] + boxW * 0.5F;
            int markerBaseY = pos[1] + 6;
            float shadowBaseY = pos[1] - 64.0F;
            float shadowW = (float) boxW * 1.5F;
            float shadowH = (float) (220 + debugOffset);
            float shadowScale = Math.min(1.8F, VisualThemeModule.shadowStrengthFactor() / 0.65F);
            if (shadowScale > 0.005F) {
                if (FadeModule.isActive()) {
                    float dx1 = FadeModule.shadowOffsetX(centerX - 140.0F, markerBaseY) * 2.2F;
                    float dy1 = FadeModule.shadowOffsetY(centerX - 140.0F, markerBaseY) * 1.2F + VisualThemeModule.shadowOffsetYPx();
                    float a1 = Math.min(0.85F, FadeModule.shadowAlpha(0.16F * shadowScale, centerX - 140.0F, markerBaseY));

                    float dx2 = FadeModule.shadowOffsetX(centerX + 160.0F, markerBaseY + 60.0F) * -1.8F;
                    float dy2 = FadeModule.shadowOffsetY(centerX + 160.0F, markerBaseY + 60.0F) * 1.2F + VisualThemeModule.shadowOffsetYPx();
                    float a2 = Math.min(0.85F, FadeModule.shadowAlpha(0.14F * shadowScale, centerX + 160.0F, markerBaseY + 60.0F));

                    RenderUtils.drawImage(
                            centerX - shadowW * 0.5F + dx1 - 36.0F,
                            shadowBaseY + dy1,
                            shadowW * 0.92F,
                            shadowH,
                            Resources.SHADOW,
                            ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, a1)
                    );
                    RenderUtils.drawImage(
                            centerX - shadowW * 0.42F + dx2 + 36.0F,
                            shadowBaseY - 2.0F + dy2,
                            shadowW * 0.88F,
                            shadowH,
                            Resources.SHADOW,
                            ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, a2)
                    );
                } else {
                    RenderUtils.drawImage(
                            centerX - (float) (halfMarkers * markerSpacing) * 1.5F,
                            shadowBaseY + VisualThemeModule.shadowOffsetYPx(),
                            shadowW,
                            shadowH,
                            Resources.SHADOW,
                            ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, Math.min(0.85F, 0.25F * shadowScale))
                    );
                }
            }

            int index = 0;
            for (int angle : angles) {
                index++;
                double t1 = Math.max(0.0, Math.min(((double) (index * markerSpacing) - scrollOffset) / (double) ((float) (markerSpacing * halfMarkers)), 1.0));
                double t2 = Math.max(0.0, Math.min(2.25 - ((double) (index * markerSpacing) - scrollOffset) / (double) ((float) (markerSpacing * halfMarkers)), 1.0));
                float alphaFactor = (float) Math.min(t1, t2);
                this.renderCompassMarker(Math.round(centerX) + index * markerSpacing - (int) scrollOffset - (halfMarkers + 1) * markerSpacing - 2, markerBaseY, markerSpacing, angle, alphaFactor * 0.8F);
            }
        }
    }

    private void renderCompassMarker(int x, int y, int width, int angle, float alpha) {
        String label = DIRECTIONS.getOrDefault(angle + "", angle + "");
        float sampleX = x + width * 0.5F;

        if (!label.matches(".*\\d+.*")) {
            if (label.length() != 1) {
                RenderUtils.drawString(
                        FontUtils.HELVETICA_LIGHT_25,
                        (float) (x + (width - FontUtils.HELVETICA_LIGHT_25.getWidth(label)) / 2),
                        (float) (y + 20),
                        label,
                        FadeModule.whiteColor(ClientColors.LIGHT_GRAY, sampleX, y + 20, alpha)
                );
            } else {
                RenderUtils.drawString(
                        FontUtils.HELVETICA_MEDIUM_40,
                        (float) (x + (width - FontUtils.HELVETICA_MEDIUM_40.getWidth(label)) / 2),
                        (float) (y + 10),
                        label,
                        FadeModule.whiteColor(ClientColors.LIGHT_GRAY, sampleX, y + 10, alpha)
                );
            }
        } else {
            RenderUtils.drawRoundedRect(
                    (float) (x + width / 2 - 1),
                    (float) (y + 28),
                    (float) (x + width / 2 + 1),
                    (float) (y + 38),
                    FadeModule.whiteColor(ClientColors.LIGHT_GRAY, sampleX, y + 32, alpha * 0.5F)
            );
            RenderUtils.drawString(
                    FontUtils.HELVETICA_LIGHT_18,
                    (float) (x + (width - FontUtils.HELVETICA_LIGHT_18.getWidth(label)) / 2),
                    (float) (y + 40),
                    label,
                    FadeModule.whiteColor(ClientColors.LIGHT_GRAY, sampleX, y + 40, alpha)
            );
        }
    }

    private List<Integer> generateCompassAngles(int baseAngle, int halfMarkers) {
        int roundedBase = roundToNearest15(baseAngle);
        List<Integer> angles = new ArrayList<>();

        for (int i = roundedBase - 15 * halfMarkers; i < roundedBase; i += 15) {
            angles.add((int) wrapDegrees((float) i));
        }

        for (int i = roundedBase; i < roundedBase + 15 * (halfMarkers + 1); i += 15) {
            angles.add((int) wrapDegrees((float) i));
        }

        return angles;
    }

    private int roundToNearest15(int value) {
        return (value + 7) / 15 * 15;
    }

    private float wrapDegrees(float angle) {
        angle %= 360.0F;
        if (angle < 0.0F) {
            angle += 360.0F;
        }

        return angle;
    }
}