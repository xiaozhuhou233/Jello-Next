package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.client.IChatHudAccessor;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.ScoreboardEntry;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.Team;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.newdawn.slick.opengl.font.TrueTypeFont;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Moon-inspired Custom Scoreboard & Custom Chat integrated directly into Jello Next HUD:
 * - Strictly shares unified HUD BG Color, HUD BG Alpha, Blur Strength, Shadow, Bloom, and HUD Scale
 * - Smooth spring enter/height animations for Chat & Scoreboard
 * - Full Minecraft RGB/formatting color support with crisp client TrueType font + on-demand CJK Unicode glyph cache
 */
public final class AetherisCustomHudExtras implements IMinecraft {
    public static volatile boolean smokePreviewScoreboard = false;

    // Exact Moon CustomMinecraft.java + Inter-Medium.json typography proportions:
    //   Inter-Medium.json: emSize = 1.0, unicode 32 (' ') advance = 0.26491477, lineHeight = 1.21022727
    //   CustomMinecraft.java: scale = 9.0F (scoreboard & chat), scoreboard padding = 3.0F (3/9 = 0.3333 * em),
    //   chat padY total = 5.0F (5/9 = 0.5556 * em), MsdfFontRenderer shadow offset = +0.5F
    public static final float MOON_SPACE_ADVANCE_RATIO = 0.26491477F;
    public static final float MOON_LINE_HEIGHT_RATIO = 1.21022727F;
    public static final float MOON_SCOREBOARD_PAD_RATIO = 3.0F / 9.0F;
    public static final float MOON_CHAT_PAD_X_RATIO = 5.0F / 9.0F;
    public static final float MOON_CHAT_PAD_Y_TOTAL_RATIO = 5.0F / 9.0F;
    private static final float MOON_EM_PX = 12.0F; // chatBody logical em size (matches Moon 9.0F @ 2x -> 12-13px crisp)
    private static final float MOON_SHADOW_OFFSET = 0.55F;

    private float scoreboardAnim = 0.0F;
    private float chatContainerAnim = 0.0F;
    private float chatAnimatedH = 0.0F;
    private float chatAnimatedW = 0.0F;
    private final Map<ChatHudLine.Visible, Float> chatLineSlideAnims = new java.util.IdentityHashMap<>();

    // Lightweight LRU cache for non-ASCII (e.g. CJK) glyphs so Chinese servers render crisply alongside SF-UI-Display
    private static final class UnicodeGlyph {
        final int texId;
        final float drawW;
        final float drawH;

        UnicodeGlyph(int texId, float drawW, float drawH) {
            this.texId = texId;
            this.drawW = drawW;
            this.drawH = drawH;
        }
    }

    private static final Map<Long, UnicodeGlyph> UNICODE_CACHE = new LinkedHashMap<>(128, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, UnicodeGlyph> eldest) {
            if (size() > 512) {
                GL11.glDeleteTextures(eldest.getValue().texId);
                return true;
            }
            return false;
        }
    };
    private static Font fallbackUnicodeFont12;
    private static Font fallbackUnicodeFont14;

    private static final class ColorSpan {
        final String text;
        final int rgb;

        ColorSpan(String text, int rgb) {
            this.text = text;
            this.rgb = rgb;
        }
    }

    private static final class ScoreLine {
        final List<ColorSpan> nameSpans;
        final String scoreNum;
        final float nameW;
        final float scoreW;

        ScoreLine(List<ColorSpan> nameSpans, String scoreNum, float nameW, float scoreW) {
            this.nameSpans = nameSpans;
            this.scoreNum = scoreNum;
            this.nameW = nameW;
            this.scoreW = scoreW;
        }
    }

    // -------------------------------------------------------------------------
    // 1. Moon-style Custom Scoreboard (Unified Frosted Glass + Draggable HUD)
    // -------------------------------------------------------------------------
    public void renderCustomScoreboard(int winW, int winH, float themeAlpha, boolean previewMode, float dt) {
        if (!VisualThemeModule.shouldUseCustomScoreboard() || client.world == null) {
            scoreboardAnim = AetherisPalette.approach(scoreboardAnim, 0.0F, 14.0F, dt);
            return;
        }

        Scoreboard scoreboard = client.world.getScoreboard();
        ScoreboardObjective objective = scoreboard != null
                ? scoreboard.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR)
                : null;

        boolean hideNumbers = VisualThemeModule.shouldHideScoreboardNumbers();
        // Moon CustomMinecraft uses the EXACT same font scale (9.0F) for both Scoreboard title and lines!
        TrueTypeFont scoreFont = AetherisPalette.chatBody();

        List<ColorSpan> titleSpans;
        List<ScoreLine> lines = new ArrayList<>();

        if (objective != null) {
            titleSpans = extractSpans(objective.getDisplayName().asOrderedText());
            Collection<ScoreboardEntry> rawEntries = scoreboard.getScoreboardEntries(objective);
            List<ScoreboardEntry> sorted = new ArrayList<>();
            for (ScoreboardEntry entry : rawEntries) {
                if (!entry.hidden()) {
                    sorted.add(entry);
                }
            }
            sorted.sort(Comparator.comparingInt(ScoreboardEntry::value).reversed()
                    .thenComparing(ScoreboardEntry::owner, String.CASE_INSENSITIVE_ORDER));
            if (sorted.size() > 15) {
                sorted = sorted.subList(0, 15);
            }
            for (ScoreboardEntry entry : sorted) {
                Team team = scoreboard.getScoreHolderTeam(entry.owner());
                Text decorated = Team.decorateName(team, entry.name());
                List<ColorSpan> spans = extractSpans(decorated.asOrderedText());
                String numStr = hideNumbers ? "" : String.valueOf(entry.value());
                float nw = measureMoonSpans(scoreFont, spans, MOON_EM_PX);
                float sw = numStr.isEmpty() ? 0.0F : measureMoonAscii(scoreFont, numStr, MOON_EM_PX);
                lines.add(new ScoreLine(spans, numStr, nw, sw));
            }
        } else if (previewMode || smokePreviewScoreboard) {
            titleSpans = List.of(new ColorSpan("SKYWARS", 0xF5D26B));
            addPreviewLine(lines, scoreFont, hideNumbers, List.of(new ColorSpan("12/25/26 ", 0x9AA3B2), new ColorSpan("m142B", 0x7A8392)), 9);
            addPreviewLine(lines, scoreFont, hideNumbers, List.of(new ColorSpan(" ", 0xFFFFFF)), 8);
            addPreviewLine(lines, scoreFont, hideNumbers, List.of(new ColorSpan("Next Event:", 0xE6ECF5)), 7);
            addPreviewLine(lines, scoreFont, hideNumbers, List.of(new ColorSpan("Refill ", 0xA9E8B7), new ColorSpan("01:24", 0xE6ECF5)), 6);
            addPreviewLine(lines, scoreFont, hideNumbers, List.of(new ColorSpan("Players: ", 0xE6ECF5), new ColorSpan("8/12", 0x8CE0AE)), 5);
            addPreviewLine(lines, scoreFont, hideNumbers, List.of(new ColorSpan("Kills: ", 0xE6ECF5), new ColorSpan("4", 0x8CE0AE)), 4);
            addPreviewLine(lines, scoreFont, hideNumbers, List.of(new ColorSpan("Map: ", 0xE6ECF5), new ColorSpan("Shire", 0x9FD2EC)), 3);
            addPreviewLine(lines, scoreFont, hideNumbers, List.of(new ColorSpan(" ", 0xFFFFFF)), 2);
            addPreviewLine(lines, scoreFont, hideNumbers, List.of(new ColorSpan("play.hypixel.net", 0xF5D26B)), 1);
        } else {
            scoreboardAnim = AetherisPalette.approach(scoreboardAnim, 0.0F, 14.0F, dt);
            return;
        }

        if (lines.isEmpty()) {
            scoreboardAnim = AetherisPalette.approach(scoreboardAnim, 0.0F, 14.0F, dt);
            return;
        }

        scoreboardAnim = AetherisPalette.approach(scoreboardAnim, 1.0F, 11.0F, dt);
        float ease = AetherisPalette.fluentEase(scoreboardAnim) * themeAlpha;
        if (ease <= 0.015F) return;

        // Exact Moon CustomMinecraft.java ratios: lineHeight = em * 1.210227, padding = em * (3/9), height = (N + 1) * lineHeight + 2 * pad
        float lineH = MOON_EM_PX * MOON_LINE_HEIGHT_RATIO;
        float pad = Math.max(4.0F, MOON_EM_PX * MOON_SCOREBOARD_PAD_RATIO);
        float padX = pad + 2.0F;
        float colonGap = measureMoonAscii(scoreFont, ": ", MOON_EM_PX);

        float maxW = Math.max(76.0F, measureMoonSpans(scoreFont, titleSpans, MOON_EM_PX));
        for (ScoreLine line : lines) {
            float lw = line.nameW + (line.scoreW > 0.0F ? (colonGap + line.scoreW) : 0.0F);
            maxW = Math.max(maxW, lw);
        }

        float cardW = (float) Math.ceil(maxW + padX * 2.0F);
        float cardH = (float) Math.ceil((lines.size() + 1) * lineH + pad * 2.0F);

        int defaultX = Math.max(12, winW - Math.round(cardW) - 16);
        int defaultY = Math.round(winH * 0.42F - cardH * 0.5F);
        int[] pos = Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                "AetherisScoreboard", Math.round(cardW), Math.round(cardH), defaultX, defaultY
        );
        float x = Math.round(pos[0] + (1.0F - ease) * 20.0F);
        float y = Math.round(pos[1]);

        AetherisPalette.drawAcrylicPanel(x, y, cardW, cardH, AetherisPalette.RADIUS_SM,
                VisualThemeModule.hudBgRgb(), VisualThemeModule.hudBgAlphaFactor() * ease,
                0, 0.0F, 0.0F, 0.34F * ease, true);

        // Centered Title Header on row 0 (exact same lineH as body rows, matching Moon CustomMinecraft)
        float titleW = measureMoonSpans(scoreFont, titleSpans, MOON_EM_PX);
        float titleX = x + padX + (maxW - titleW) * 0.5F;
        float titleMidY = y + pad + lineH * 0.5F;
        drawMoonSpans(scoreFont, titleX, titleMidY, titleSpans, ease, MOON_EM_PX);

        float curY = y + pad + lineH;
        for (ScoreLine line : lines) {
            float midY = curY + lineH * 0.5F;
            drawMoonSpans(scoreFont, x + padX, midY, line.nameSpans, ease, MOON_EM_PX);
            if (!line.scoreNum.isEmpty()) {
                float sx = (x + cardW - padX) - line.scoreW;
                drawMoonAscii(scoreFont, sx, midY, line.scoreNum, 0xEB6B73, 0.96F * ease, MOON_EM_PX, true);
            }
            curY += lineH;
        }
    }

    private void addPreviewLine(List<ScoreLine> out, TrueTypeFont font, boolean hideNumbers,
                                List<ColorSpan> spans, int value) {
        String num = hideNumbers ? "" : String.valueOf(value);
        out.add(new ScoreLine(spans, num, measureMoonSpans(font, spans, MOON_EM_PX),
                num.isEmpty() ? 0.0F : measureMoonAscii(font, num, MOON_EM_PX)));
    }

    // -------------------------------------------------------------------------
    // 2. Moon-style Custom Chat (Unified Frosted Glass + Smooth Slide-In Lines)
    // -------------------------------------------------------------------------
    public void renderCustomChat(int winW, int winH, float themeAlpha, float dt) {
        if (!VisualThemeModule.shouldUseCustomChat() || client.inGameHud == null) {
            chatContainerAnim = AetherisPalette.approach(chatContainerAnim, 0.0F, 14.0F, dt);
            return;
        }
        ChatHud chatHud = client.inGameHud.getChatHud();
        if (!(chatHud instanceof IChatHudAccessor accessor) || accessor.jello$isChatHidden()) {
            chatContainerAnim = AetherisPalette.approach(chatContainerAnim, 0.0F, 14.0F, dt);
            return;
        }

        List<ChatHudLine.Visible> visible = accessor.jello$getVisibleMessages();
        int scrolled = Math.max(0, accessor.jello$getScrolledLines());
        boolean chatFocused = chatHud.isChatFocused();
        // Normal (unfocused) Chat displays at most 5 lines to stay compact; full history unlocks when ChatScreen is open.
        int maxLines = chatFocused
                ? Math.max(1, chatHud.getVisibleLineCount())
                : Math.min(5, Math.max(1, chatHud.getVisibleLineCount()));
        int currentTick = client.inGameHud.getTicks();

        TrueTypeFont chatFont = AetherisPalette.chatBody();
        List<ChatHudLine.Visible> activeLines = new ArrayList<>();
        List<Float> lineAlphas = new ArrayList<>();
        List<List<ColorSpan>> lineSpans = new ArrayList<>();

        float maxTextW = 140.0F;
        int totalVisible = visible.size();
        for (int i = 0; i + scrolled < totalVisible && i < maxLines; i++) {
            ChatHudLine.Visible line = visible.get(i + scrolled);
            if (line == null) continue;
            int age = Math.max(0, currentTick - line.addedTime());
            if (!chatFocused && age >= 200) continue;

            float lineAlpha;
            if (chatFocused) {
                lineAlpha = 1.0F;
            } else {
                double p = MathHelper.clamp((1.0 - (age / 200.0)) * 10.0, 0.0, 1.0);
                lineAlpha = (float) (p * p);
            }
            if (lineAlpha <= 0.02F) continue;

            List<ColorSpan> spans = extractSpans(line.content());
            float w = measureMoonSpans(chatFont, spans, MOON_EM_PX);
            maxTextW = Math.max(maxTextW, w);
            activeLines.add(line);
            lineAlphas.add(lineAlpha);
            lineSpans.add(spans);
        }

        // Prune stale slide states
        if (chatLineSlideAnims.size() > 160) {
            chatLineSlideAnims.keySet().retainAll(visible);
        }

        boolean hasContent = !activeLines.isEmpty();
        chatContainerAnim = AetherisPalette.approach(chatContainerAnim, hasContent ? 1.0F : 0.0F,
                hasContent ? 12.0F : 10.0F, dt);
        float boxEase = AetherisPalette.fluentEase(chatContainerAnim) * themeAlpha;
        if (!hasContent || boxEase <= 0.015F) {
            return;
        }

        // Exact Moon CustomMinecraft.java Chat spacing: lineHeight = em * 1.210227, total vert pad = em * (5/9)
        float lineH = MOON_EM_PX * MOON_LINE_HEIGHT_RATIO;
        float padX = Math.max(6.0F, MOON_EM_PX * MOON_CHAT_PAD_X_RATIO);
        float padY = Math.max(3.5F, (MOON_EM_PX * MOON_CHAT_PAD_Y_TOTAL_RATIO) * 0.5F);
        float configuredMaxW = Math.max(220.0F, Math.min(winW * 0.44F, accessor.jello$getChatWidth() * 1.45F));
        float targetW = Math.min(configuredMaxW, Math.max(152.0F, (float) Math.ceil(maxTextW + padX * 2.0F + 4.0F)));
        float targetH = (float) Math.ceil(activeLines.size() * lineH + padY * 2.0F);

        if (chatAnimatedH <= 1.0F) chatAnimatedH = targetH;
        else chatAnimatedH = AetherisPalette.approach(chatAnimatedH, targetH, 20.0F, dt);

        if (chatAnimatedW <= 1.0F) chatAnimatedW = targetW;
        else chatAnimatedW = AetherisPalette.approach(chatAnimatedW, targetW, 22.0F, dt);

        float boxW = Math.round(chatAnimatedW);
        float boxH = Math.round(chatAnimatedH);
        float bottomMargin = chatFocused ? 62.0F : 56.0F;
        float x = 14.0F;
        float y = Math.round(winH - bottomMargin - boxH);

        // Unified frosted-glass Chat card (exact same BG Color, Alpha, Blur Strength, Shadow & Bloom as all other HUDs!)
        AetherisPalette.drawAcrylicPanel(x, y, boxW, boxH, AetherisPalette.RADIUS_SM,
                VisualThemeModule.hudBgRgb(), VisualThemeModule.hudBgAlphaFactor() * boxEase,
                0, 0.0F, 0.0F, 0.34F * boxEase, true);

        ScissorUtils.startScissorRect(x + 2.0F, y + 2.0F, boxW - 4.0F, boxH - 4.0F);
        try {
            // Render bottom-to-top (index 0 = newest message at bottom, matching Moon & Minecraft Chat)
            for (int i = 0; i < activeLines.size(); i++) {
                ChatHudLine.Visible line = activeLines.get(i);
                float slide = chatLineSlideAnims.getOrDefault(line, 0.0F);
                slide = AetherisPalette.approach(slide, 1.0F, 14.0F, dt);
                chatLineSlideAnims.put(line, slide);
                float slideEase = AetherisPalette.fluentEase(slide);

                float alpha = lineAlphas.get(i) * slideEase * boxEase;
                if (alpha <= 0.02F) continue;

                float lineY = y + boxH - padY - (i + 0.5F) * lineH;
                float lineX = x + padX - (1.0F - slideEase) * 18.0F;
                drawMoonSpans(chatFont, lineX, lineY, lineSpans.get(i), alpha, MOON_EM_PX);
            }
        } finally {
            ScissorUtils.restoreScissor();
        }

        // Sleek left scroll indicator when scrolled up while ChatScreen is open
        if (chatFocused && totalVisible > maxLines) {
            float trackH = Math.max(14.0F, boxH - 14.0F);
            float thumbH = Math.max(14.0F, trackH * ((float) maxLines / (float) totalVisible));
            float scrollRatio = MathHelper.clamp((float) scrolled / (float) Math.max(1, totalVisible - maxLines), 0.0F, 1.0F);
            float thumbY = y + 7.0F + (trackH - thumbH) * (1.0F - scrollRatio);
            RenderUtils.drawSmoothRoundedRect(x + 3.5F, thumbY, 2.5F, thumbH, 1.25F,
                    AetherisPalette.rgba(AetherisPalette.primary(), 0.72F * boxEase));
        }
    }

    // -------------------------------------------------------------------------
    // Colored OrderedText Span Extraction & Hybrid SF-UI + CJK Unicode Renderer
    // -------------------------------------------------------------------------
    private static List<ColorSpan> extractSpans(OrderedText text) {
        List<ColorSpan> spans = new ArrayList<>();
        if (text == null) return spans;
        StringBuilder sb = new StringBuilder();
        int[] curRgb = {0xF3F5FA};
        text.accept((idx, style, codePoint) -> {
            int rgb = (style != null && style.getColor() != null)
                    ? (style.getColor().getRgb() & 0x00FFFFFF)
                    : 0xF3F5FA;
            if (sb.length() > 0 && rgb != curRgb[0]) {
                spans.add(new ColorSpan(sb.toString(), curRgb[0]));
                sb.setLength(0);
            }
            curRgb[0] = rgb;
            sb.appendCodePoint(codePoint);
            return true;
        });
        if (sb.length() > 0) {
            spans.add(new ColorSpan(sb.toString(), curRgb[0]));
        }
        return spans;
    }

    /**
     * Exact Moon CustomMinecraft space-proportional span measurement:
     * Every ASCII space (' ') strictly advances by {@code emSize * MOON_SPACE_ADVANCE_RATIO} (0.264915 * em,
     * straight from Moon's Inter-Medium.json), preventing Slick TrueTypeFont's integer space drift across spans!
     */
    public static float measureMoonAscii(TrueTypeFont font, String text, float emSize) {
        if (text == null || text.isEmpty()) return 0.0F;
        float spaceW = emSize * MOON_SPACE_ADVANCE_RATIO;
        float w = 0.0F;
        int len = text.length();
        int i = 0;
        while (i < len) {
            if (text.charAt(i) == ' ') {
                w += spaceW;
                i++;
            } else {
                int start = i;
                while (i < len && text.charAt(i) != ' ') i++;
                w += measureAsciiExact(font, text.substring(start, i));
            }
        }
        return w;
    }

    private static float measureMoonSpans(TrueTypeFont font, List<ColorSpan> spans, float emSize) {
        float w = 0.0F;
        for (ColorSpan span : spans) {
            w += measureMoonHybrid(font, span.text, emSize);
        }
        return w;
    }

    private static float measureMoonHybrid(TrueTypeFont font, String text, float emSize) {
        if (text == null || text.isEmpty()) return 0.0F;
        float w = 0.0F;
        StringBuilder asciiBuf = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            if (cp <= 255) {
                asciiBuf.append((char) cp);
            } else {
                if (asciiBuf.length() > 0) {
                    w += measureMoonAscii(font, asciiBuf.toString(), emSize);
                    asciiBuf.setLength(0);
                }
                UnicodeGlyph g = getOrBakeUnicodeGlyph(cp, false);
                w += (g != null ? g.drawW : 10.0F);
            }
            i += charCount;
        }
        if (asciiBuf.length() > 0) {
            w += measureMoonAscii(font, asciiBuf.toString(), emSize);
        }
        return w;
    }

    private static void drawMoonSpans(TrueTypeFont font, float x, float midY, List<ColorSpan> spans, float alpha, float emSize) {
        float cx = x;
        for (ColorSpan span : spans) {
            cx += drawMoonHybrid(font, cx, midY, span.text, span.rgb, alpha, emSize);
        }
    }

    private static float drawMoonHybrid(TrueTypeFont font, float x, float midY, String text, int rgb, float alpha, float emSize) {
        if (text == null || text.isEmpty()) return 0.0F;
        float cx = x;
        StringBuilder asciiBuf = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            if (cp <= 255) {
                asciiBuf.append((char) cp);
            } else {
                if (asciiBuf.length() > 0) {
                    String s = asciiBuf.toString();
                    asciiBuf.setLength(0);
                    cx += drawMoonAscii(font, cx, midY, s, rgb, alpha, emSize, true);
                }
                UnicodeGlyph g = getOrBakeUnicodeGlyph(cp, false);
                if (g != null) {
                    drawUnicodeGlyph(g, cx + MOON_SHADOW_OFFSET, midY - g.drawH * 0.5F + MOON_SHADOW_OFFSET, 0x000000, 0.52F * alpha);
                    drawUnicodeGlyph(g, cx, midY - g.drawH * 0.5F, rgb, 0.98F * alpha);
                    cx += g.drawW;
                }
            }
            i += charCount;
        }
        if (asciiBuf.length() > 0) {
            cx += drawMoonAscii(font, cx, midY, asciiBuf.toString(), rgb, alpha, emSize, true);
        }
        return cx - x;
    }

    private static float drawMoonAscii(TrueTypeFont font, float x, float midY, String text, int rgb, float alpha, float emSize, boolean shadow) {
        if (text == null || text.isEmpty()) return 0.0F;
        float spaceW = emSize * MOON_SPACE_ADVANCE_RATIO;
        int mainCol = AetherisPalette.rgba(rgb, 0.98F * alpha);
        int shadowCol = AetherisPalette.rgba(0x000000, 0.52F * alpha);
        float cx = x;
        int len = text.length();
        int i = 0;
        while (i < len) {
            if (text.charAt(i) == ' ') {
                cx += spaceW;
                i++;
            } else {
                int start = i;
                while (i < len && text.charAt(i) != ' ') i++;
                String token = text.substring(start, i);
                if (shadow) {
                    drawAsciiDirect(font, cx + MOON_SHADOW_OFFSET, midY + MOON_SHADOW_OFFSET, token, shadowCol, false);
                }
                drawAsciiDirect(font, cx, midY, token, mainCol, false);
                cx += measureAsciiExact(font, token);
            }
        }
        return cx - x;
    }

    private static float measureSpans(TrueTypeFont font, List<ColorSpan> spans) {
        float w = 0.0F;
        for (ColorSpan span : spans) {
            w += measureHybrid(font, span.text);
        }
        return w;
    }

    private static void drawSpansWithShadow(TrueTypeFont font, float x, float midY, List<ColorSpan> spans, float alpha) {
        float cx = x;
        for (ColorSpan span : spans) {
            cx += drawHybrid(font, cx, midY, span.text, span.rgb, alpha);
        }
    }

    /**
     * Measures an ASCII string using the EXACT same font atlas (1x vs 2x HiDPI) that RenderUtils.drawString uses,
     * eliminating space/span drift across color boundaries in Chat and Scoreboard!
     */
    private static float measureAsciiExact(TrueTypeFont font, String s) {
        if (s == null || s.isEmpty()) return 0.0F;
        float effScale = Client.INSTANCE.screenProcessor.scaleFactor * io.github.sst.remake.processor.impl.HudProcessor.currentHudScale();
        if (font.shouldPreferHiDpi() || effScale > 1.05F) {
            TrueTypeFont hi = font.getHiDpiPartner() != null ? font.getHiDpiPartner() : io.github.sst.remake.util.render.font.FontUtils.hiDpiCounterpart(font);
            if (hi != null) {
                return hi.getWidth(s) * 0.5F;
            }
        }
        return font.getWidth(s);
    }

    public static float measureHybrid(TrueTypeFont font, String text) {
        if (text == null || text.isEmpty()) return 0.0F;
        boolean pureAscii = true;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 255) {
                pureAscii = false;
                break;
            }
        }
        if (pureAscii) return measureAsciiExact(font, text);

        float w = 0.0F;
        StringBuilder asciiBuf = new StringBuilder();
        boolean bold = (font == AetherisPalette.googleSansMd() || font == AetherisPalette.labelLg()
                || font == AetherisPalette.chatBold() || font == AetherisPalette.titleSm() || font == AetherisPalette.headlineMd());
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            if (cp <= 255) {
                asciiBuf.append((char) cp);
            } else {
                if (asciiBuf.length() > 0) {
                    w += measureAsciiExact(font, asciiBuf.toString());
                    asciiBuf.setLength(0);
                }
                UnicodeGlyph g = getOrBakeUnicodeGlyph(cp, bold);
                w += (g != null ? g.drawW : 10.0F);
            }
            i += charCount;
        }
        if (asciiBuf.length() > 0) {
            w += measureAsciiExact(font, asciiBuf.toString());
        }
        return w;
    }

    public static float drawHybrid(TrueTypeFont font, float x, float midY, String text, int rgb, float alpha) {
        return drawHybridInternal(font, x, midY, text, rgb, alpha, true);
    }

    /** Sub-pixel Y hybrid renderer (smooth vertical micro-lift for word-by-word NetEase lyrics). */
    public static float drawHybridSmoothY(TrueTypeFont font, float x, float midY, String text, int rgb, float alpha) {
        return drawHybridInternal(font, x, midY, text, rgb, alpha, false);
    }

    private static float drawHybridInternal(TrueTypeFont font, float x, float midY, String text, int rgb, float alpha, boolean snapY) {
        if (text == null || text.isEmpty()) return 0.0F;
        boolean pureAscii = true;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 255) {
                pureAscii = false;
                break;
            }
        }
        int mainCol = AetherisPalette.rgba(rgb, 0.98F * alpha);
        if (pureAscii) {
            if (!text.isBlank()) {
                drawAsciiDirect(font, x, midY, text, mainCol, snapY);
            }
            return measureAsciiExact(font, text);
        }

        float cx = x;
        StringBuilder asciiBuf = new StringBuilder();
        boolean bold = (font == AetherisPalette.googleSansMd() || font == AetherisPalette.labelLg()
                || font == AetherisPalette.chatBold() || font == AetherisPalette.titleSm() || font == AetherisPalette.headlineMd());
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            if (cp <= 255) {
                asciiBuf.append((char) cp);
            } else {
                if (asciiBuf.length() > 0) {
                    String s = asciiBuf.toString();
                    asciiBuf.setLength(0);
                    if (!s.isBlank()) {
                        drawAsciiDirect(font, cx, midY, s, mainCol, snapY);
                    }
                    cx += measureAsciiExact(font, s);
                }
                UnicodeGlyph g = getOrBakeUnicodeGlyph(cp, bold);
                if (g != null) {
                    drawUnicodeGlyph(g, cx, midY - g.drawH * 0.5F, rgb, 0.98F * alpha);
                    cx += g.drawW;
                }
            }
            i += charCount;
        }
        if (asciiBuf.length() > 0) {
            String s = asciiBuf.toString();
            if (!s.isBlank()) {
                drawAsciiDirect(font, cx, midY, s, mainCol, snapY);
            }
            cx += measureAsciiExact(font, s);
        }
        return cx - x;
    }

    public static void drawMiniMusicNote(float cx, float cy, int color) {
        RenderUtils.drawSmoothRoundedRect(cx - 4.0F, cy + 1.5F, 3.6F, 2.8F, 1.4F, color);
        RenderUtils.drawSmoothRoundedRect(cx + 0.8F, cy + 0.4F, 3.6F, 2.8F, 1.4F, color);
        RenderUtils.drawRect(cx - 1.2F, cy - 4.6F, 1.3F, 6.8F, color);
        RenderUtils.drawRect(cx + 3.4F, cy - 5.6F, 1.3F, 6.8F, color);
        RenderUtils.drawRect(cx - 1.2F, cy - 5.4F, 5.9F, 1.7F, color);
    }

    /**
     * Draws an ASCII span without per-span integer x-snapping (which caused space misalignment between adjacent colored spans!).
     */
    private static void drawAsciiDirect(TrueTypeFont font, float x, float midY, String text, int color, boolean snapY) {
        if (text == null || text.isEmpty()) return;
        float effScale = Client.INSTANCE.screenProcessor.scaleFactor * io.github.sst.remake.processor.impl.HudProcessor.currentHudScale();
        TrueTypeFont renderFont = font;
        boolean hiDpi = false;
        if (font.shouldPreferHiDpi() || effScale > 1.05F) {
            TrueTypeFont hi = font.getHiDpiPartner() != null ? font.getHiDpiPartner() : io.github.sst.remake.util.render.font.FontUtils.hiDpiCounterpart(font);
            if (hi != null) {
                renderFont = hi;
                hiDpi = true;
            }
        }
        float a = ((color >>> 24) & 0xFF) / 255.0F;
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        if (a <= 0.004F) return;

        float drawY = snapY ? Math.round(midY) : midY;
        StateManager.pushMatrix();
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.enableTexture();
        org.newdawn.slick.opengl.texture.TextureImpl.unbind();
        if (renderFont.fontTexture != null) {
            renderFont.fontTexture.bind();
            int filter = (hiDpi || !snapY) ? GL11.GL_LINEAR : GL11.GL_NEAREST;
            StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
            StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        }
        if (hiDpi) {
            StateManager.translatef(x, drawY, 0.0F);
            StateManager.scalef(0.5F, 0.5F, 1.0F);
            renderFont.drawString(0.0F, -renderFont.getHeight() * 0.5F, text, new org.newdawn.slick.util.math.Color(r, g, b, a));
        } else {
            renderFont.drawString(x, drawY - renderFont.getHeight() * 0.5F, text, new org.newdawn.slick.util.math.Color(r, g, b, a));
        }
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        StateManager.popMatrix();
    }

    private static UnicodeGlyph getOrBakeUnicodeGlyph(int codePoint, boolean large) {
        long key = ((long) codePoint << 1) | (large ? 1L : 0L);
        UnicodeGlyph cached = UNICODE_CACHE.get(key);
        if (cached != null) return cached;

        if (fallbackUnicodeFont12 == null) {
            fallbackUnicodeFont12 = new Font("Microsoft YaHei", Font.PLAIN, 24);
            fallbackUnicodeFont14 = new Font("Microsoft YaHei", Font.BOLD, 28);
        }
        Font awtFont = large ? fallbackUnicodeFont14 : fallbackUnicodeFont12;
        String ch = new String(Character.toChars(codePoint));

        BufferedImage tmp = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D tg = tmp.createGraphics();
        tg.setFont(awtFont);
        FontMetrics fm = tg.getFontMetrics();
        int w = Math.max(4, fm.stringWidth(ch) + 2);
        int h = Math.max(4, fm.getAscent() + fm.getDescent() + 2);
        int ascent = fm.getAscent();
        tg.dispose();

        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setFont(awtFont);
        g.setColor(Color.WHITE);
        g.drawString(ch, 1, ascent + 1);
        g.dispose();

        ByteBuffer buf = BufferUtils.createByteBuffer(w * h * 4);
        int[] pixels = new int[w * h];
        img.getRGB(0, 0, w, h, pixels, 0, w);
        for (int p : pixels) {
            buf.put((byte) ((p >> 16) & 0xFF));
            buf.put((byte) ((p >> 8) & 0xFF));
            buf.put((byte) (p & 0xFF));
            buf.put((byte) ((p >> 24) & 0xFF));
        }
        buf.flip();

        int texId = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texId);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);

        UnicodeGlyph glyph = new UnicodeGlyph(texId, w * 0.5F, h * 0.5F);
        UNICODE_CACHE.put(key, glyph);
        return glyph;
    }

    private static void drawUnicodeGlyph(UnicodeGlyph g, float x, float y, int rgb, float alpha) {
        StateManager.enableTexture();
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.bindTexture(GL11.GL_TEXTURE_2D, g.texId);
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float gr = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        StateManager.color4f(r, gr, b, MathHelper.clamp(alpha, 0.0F, 1.0F));
        StateManager.begin(GL11.GL_QUADS);
        StateManager.texCoord2f(0.0F, 0.0F);
        StateManager.vertex2f(x, y);
        StateManager.texCoord2f(0.0F, 1.0F);
        StateManager.vertex2f(x, y + g.drawH);
        StateManager.texCoord2f(1.0F, 1.0F);
        StateManager.vertex2f(x + g.drawW, y + g.drawH);
        StateManager.texCoord2f(1.0F, 0.0F);
        StateManager.vertex2f(x + g.drawW, y);
        StateManager.end();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        org.newdawn.slick.opengl.texture.TextureImpl.unbind();
    }
}
