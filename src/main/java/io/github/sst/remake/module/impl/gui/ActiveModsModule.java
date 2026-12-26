package io.github.sst.remake.module.impl.gui;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.render.RenderScoreboardEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.util.math.anim.AnimationUtils;
import io.github.sst.remake.util.math.anim.ease.QuadraticEasing;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.ScoreboardEntry;
import net.minecraft.scoreboard.Team;
import org.newdawn.slick.opengl.font.TrueTypeFont;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;

@SuppressWarnings("deprecation")
public class ActiveModsModule extends Module {
    private final HashMap<Module, AnimationUtils> scaleInAnimations = new HashMap<>();
    private final List<Module> activeModules = new ArrayList<>();

    private final ModeSetting fontSize = new ModeSetting("Size", "The font size", 0, "Normal", "Small", "Tiny");
    private final BooleanSetting animations = new BooleanSetting("Animations", "Scale in animation", true);
    public final BooleanSetting toggleSound = new BooleanSetting("Sound", "Toggle sound", true);
    private final BooleanSetting excludeRender = new BooleanSetting("Exclude Render", "Hide Render category modules from the list.", true);

    public ActiveModsModule() {
        super(Category.GUI, "ActiveMods", "Renders active modules.");
        fontSize.addListener(sett -> setFontSize());
    }

    private TrueTypeFont font = FontUtils.HELVETICA_LIGHT_20;
    private int totalHeight;

    @Override
    public void onEnable() {
        setFontSize();
    }

    @Override
    public void onInit() {
        super.onInit();
        refreshModules();
    }

    public void refreshModules() {
        this.activeModules.clear();
        this.scaleInAnimations.clear();

        for (Module module : Client.INSTANCE.moduleManager.modules) {
            if (module.category != Category.GUI) {
                this.activeModules.add(module);
                this.scaleInAnimations.put(module, new AnimationUtils(150, 150, AnimationUtils.Direction.FORWARDS));

                if (!this.animations.value) {
                    continue;
                }
                this.scaleInAnimations.get(module).changeDirection(!module.enabled ? AnimationUtils.Direction.FORWARDS : AnimationUtils.Direction.BACKWARDS);
            }
        }

        this.activeModules.sort((a, b) -> {
            int aLength = FontUtils.HELVETICA_LIGHT_20.getWidth(a.name);
            int bLength = FontUtils.HELVETICA_LIGHT_20.getWidth(b.name);
            if (aLength <= bLength) {
                return aLength != bLength ? 1 : 0;
            } else {
                return -1;
            }
        });
    }

    @Subscribe
    public void onRenderScoreboard(RenderScoreboardEvent event) {
        if (client.world == null) return;
        if (VisualThemeModule.isAetheris()) return;

        if (event.post) {
            event.context.getMatrices().popMatrix();
            return;
        }

        event.context.getMatrices().pushMatrix();
        Collection<ScoreboardEntry> scores = getScores();
        int offset = 0;

        for (Module module : this.activeModules) {
            if (module.enabled && !isExcluded(module)) {
                offset++;
            }
        }

        int y = 23 + offset * (this.font.getHeight() + 1);
        int totalScores = scores.size();

        int windowHeight = io.github.sst.remake.processor.impl.HudProcessor.hudHeight();
        int windowCenterY = windowHeight / 2 - (9 + 5) * (totalScores - 3 + 2);

        if (y <= windowCenterY) {
            this.totalHeight = 0;
        } else {
            this.totalHeight = (y - windowCenterY) / 2;
            event.context.getMatrices().translate(0, (float) totalHeight / client.getWindow().getScaleFactor());
        }
    }

    @Subscribe
    public void onRender(RenderClient2DEvent ignoredEvent) {
        if (client.options.hudHidden || client.player == null) return;
        if (VisualThemeModule.isAetheris()) return;
        if (io.github.sst.remake.module.impl.render.MvpOutroModule.shouldHideHud()) return;

        for (Module module : this.scaleInAnimations.keySet()) {
            if (animations.value) {
                this.scaleInAnimations.get(module).changeDirection(!module.enabled ? AnimationUtils.Direction.FORWARDS : AnimationUtils.Direction.BACKWARDS);
            }
        }

        int margin = 10;
        float scale = 1;
        int screenWidth = io.github.sst.remake.processor.impl.HudProcessor.hudWidth();
        int defaultTopY = margin - 4;

        if (fontSize.value.equals("Tiny")) {
            margin -= 3;
        }

        if (client.getDebugHud().shouldShowDebugHud()) {
            defaultTopY = (int) ((double) (12 * 9) * client.getWindow().getScaleFactor() + 7.0);
        }

        int measuredW = 90;
        int measuredH = 0;
        for (Module module : this.activeModules) {
            if (isExcluded(module)) continue;
            float t = animations.value ? this.scaleInAnimations.get(module).calcPercent() : (module.enabled ? 1.0F : 0.0F);
            if (t <= 0.0F) continue;
            measuredW = Math.max(measuredW, this.font.getWidth(module.name) + 6);
            measuredH += (int) ((this.font.getHeight() + scale) * QuadraticEasing.easeInOutQuad(t, 0.0F, 1.0F, 1.0F));
        }
        int boxH = Math.max(24, measuredH);
        int defaultX = Math.max(10, screenWidth - margin - measuredW);
        int[] pos = Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                "ActiveMods", measuredW, boxH, defaultX, defaultTopY
        );
        boolean alignLeft = Client.INSTANCE.hudProcessor.hudLayoutManager.isDockedLeft("ActiveMods");
        int rightEdge = pos[0] + measuredW;
        int screenHeight = pos[1];

        int color = ColorHelper.applyAlpha(-1, 0.95F);

        for (Module module : this.activeModules) {
            if (isExcluded(module)) {
                continue;
            }

            float animationScale = 1.0F;
            float transparency = 1.0F;

            if (animations.value) {
                AnimationUtils animation = this.scaleInAnimations.get(module);
                if (animation.calcPercent() == 0.0F) {
                    continue;
                }

                transparency = animation.calcPercent();
                animationScale = 0.86F + 0.14F * transparency;
            } else {
                if (!module.enabled) {
                    continue;
                }
            }

            String moduleName = module.name;
            int nameWidth = this.font.getWidth(moduleName);

            StateManager.pushMatrix();

            float textX = alignLeft ? (float) pos[0] : (float) (rightEdge - nameWidth);
            int xPos = Math.round(textX + nameWidth * 0.5F);
            int yPos = screenHeight + 12;

            StateManager.translatef((float) xPos, (float) yPos, 0.0F);
            StateManager.scalef(animationScale, animationScale, 1.0F);
            StateManager.translatef((float) (-xPos), (float) (-yPos), 0.0F);

            float textY = (float) screenHeight;
            float scaleFactor = (float) Math.sqrt(Math.min(1.2F, (float) nameWidth / 63.0F));
            float baseShadowAlpha = 0.36F * transparency * scaleFactor * Math.min(1.8F, VisualThemeModule.shadowStrengthFactor() / 0.65F);
            float shadowDx = FadeModule.shadowOffsetX(textX, textY);
            float shadowDy = FadeModule.shadowOffsetY(textX, textY);
            float shadowAlpha = FadeModule.shadowAlpha(baseShadowAlpha, textX, textY);

            if (shadowAlpha > 0.004F) {
                RenderUtils.drawImage(
                        textX - nameWidth * 0.5F - 20.0F + shadowDx,
                        (float) (screenHeight - 20) + shadowDy + VisualThemeModule.shadowOffsetYPx(),
                        (float) nameWidth * 3.0F,
                        this.font.getHeight() + scale + 40,
                        Resources.SHADOW,
                        ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, Math.min(0.95F, shadowAlpha))
                );
            }
            float bloomMult = VisualThemeModule.bloomStrengthFactor();
            if (bloomMult > 0.005F) {
                RenderUtils.drawImage(
                        textX - nameWidth * 0.25F - 12.0F,
                        (float) (screenHeight - 10),
                        (float) nameWidth * 1.5F + 24.0F,
                        this.font.getHeight() + scale + 20,
                        Resources.SHADOW,
                        ColorHelper.applyAlpha(-1, Math.min(0.45F, 0.14F * transparency * bloomMult))
                );
            }
            int textColor = FadeModule.isActive()
                    ? FadeModule.whiteColor(-1, textX, textY, transparency * 0.95F)
                    : (transparency != 1.0F ? ColorHelper.applyAlpha(-1, transparency * 0.95F) : color);
            RenderUtils.drawString(
                    this.font, textX, textY, moduleName, textColor
            );
            StateManager.popMatrix();
            screenHeight = (int) ((float) screenHeight + (this.font.getHeight() + scale) * QuadraticEasing.easeInOutQuad(transparency, 0.0F, 1.0F, 1.0F));
        }
    }

    private boolean isExcluded(Module module) {
        return excludeRender.value && (module.category == Category.RENDER || module.category == Category.WORLD_RENDER);
    }

    private void setFontSize() {
        switch (fontSize.value) {
            case "Normal":
                this.font = FontUtils.HELVETICA_LIGHT_20;
                break;
            case "Small":
                this.font = FontUtils.HELVETICA_LIGHT_18;
                break;
            default:
                this.font = FontUtils.HELVETICA_LIGHT_14;
        }
    }

    private Collection<ScoreboardEntry> getScores() {
        Scoreboard scoreboard = client.world.getScoreboard();
        ScoreboardObjective scoreobjective = null;
        Team playerTeam = scoreboard.getScoreHolderTeam(client.player.getNameForScoreboard());

        if (playerTeam != null) {
            int colorIndex = playerTeam.getColor().getColorIndex();
            if (colorIndex >= 0) {
                scoreobjective = scoreboard.getObjectiveForSlot(net.minecraft.scoreboard.ScoreboardDisplaySlot.fromFormatting(playerTeam.getColor()));
            }
        }

        ScoreboardObjective scoreObjective = scoreobjective != null ? scoreobjective : scoreboard.getObjectiveForSlot(net.minecraft.scoreboard.ScoreboardDisplaySlot.SIDEBAR);
        return scoreObjective == null ? java.util.List.of() : scoreboard.getScoreboardEntries(scoreObjective);
    }
}