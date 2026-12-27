package io.github.sst.remake.gui.screen.aetheris;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.combat.KillAuraModule;
import io.github.sst.remake.module.impl.combat.TargetStrafeModule;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.module.impl.item.ChestStealerModule;
import io.github.sst.remake.module.impl.item.InvManagerModule;
import io.github.sst.remake.module.impl.movement.BlockFlyModule;
import io.github.sst.remake.module.impl.movement.FlyModule;
import io.github.sst.remake.processor.impl.HudProcessor;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.game.world.BlockUtils;
import io.github.sst.remake.util.porting.CoreRenderer;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.ScissorUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.image.ImageUtils;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.font.TrueTypeFont;
import org.newdawn.slick.opengl.texture.Texture;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Jello Next Dynamic Island Watermark (Bundled 3D Flip + Exact-ms Sync + Concentric Flowing Badge):
 * - Anti-aliased high-segment (28 segs/corner) dark obsidian smoked-glass stadium pill with icon-dyed top rim.
 * - Bundled 3D Flip Morph: the Island pill itself (glass body, concentric flowing badge, artistic kinetic text,
 *   and items) flips together in 1:1 lock-step with the perched Bocchi animated GIF (0° -> 88° -> swap -> -88° -> 0°).
 * - Exact-ms Simultaneous Spawn: a single per-frame millisecond clock + instant lead-frame readiness guarantees
 *   the Island pill and perched GIF ALWAYS appear and swap at the exact same millisecond (zero pop-in lag!).
 * - Concentric Flowing Theme Capsule: Standby ("Jello"), Effect ("Regeneration" / "Speed II"), Inventory ("Sorting"),
 *   and empty Chest ("Looted") nest a mathematically concentric rounded capsule (R_in = R_out - 4px) filled with
 *   flowing multi-stop Morandi theme gradients + scrolling Kessoku diagonal weave + drifting liquid-light caustics,
 *   crowned with kinetic artistic typography (Yeseva One) featuring per-glyph wave & traveling specular gleam!
 * - Exact 1:1 Effect Handoff: during Effect -> Next outgoing flip, Effect HUD fades IN identically as the Effect
 *   pill fades OUT (pillVisibility + syncedEffectHudAlpha == 1.0F), then the new Island + GIF flip IN together!
 */
public final class AetherisDynamicIsland implements IMinecraft {

    public enum IslandState {
        STANDBY("standby", 0xD898B2, 3, 3),      // Soft Bocchi sakura pink (6 GIFs)
        SCAFFOLD("scaffold", 0xDEC07C, 3, 3),    // Warm Nijika golden ochre (6 GIFs)
        CHEST("chest", 0x86AEE0, 2, 3),          // Calm Ryo misty blue (5 GIFs)
        INVENTORY("inv", 0xD8868E, 3, 3),        // Soft Kita dusty rose (6 GIFs)
        MOTION("motion", 0xDC98BA, 3, 3),        // TargetStrafe speed & win rate
        MUSIC("music", 0xC8B4DC, 3, 3),          // Track switch 4-second alert with right-side cover avatar
        EFFECT("effect", 0xB8C6DC, 3, 4);        // Cool Kessoku mist silver-blue (7 GIFs)

        final String fileKey;
        final int accentRgb;
        final int bandVariants;
        final int chibiVariants;

        IslandState(String fileKey, int accentRgb, int bandVariants, int chibiVariants) {
            this.fileKey = fileKey;
            this.accentRgb = accentRgb;
            this.bandVariants = bandVariants;
            this.chibiVariants = chibiVariants;
        }
    }

    private enum HandoffPhase {
        NONE,
        ENTERING_EFFECT,    // Newly acquired effect: smoothly hide Effect HUD (1 -> 0) on outgoing flip
        LEAVING_EFFECT      // Effect 2.0s ended: outgoing flip mirrors Effect HUD (0->1) vs pill (1->0), incoming blooms pill+icon together!
    }

    private static final class DecodedGifData {
        final List<BufferedImage> images;
        final List<Integer> delaysMs;
        final int width;
        final int height;
        final String texPrefix;
        final int dominantRgb;

        DecodedGifData(List<BufferedImage> images, List<Integer> delaysMs, int width, int height,
                       String texPrefix, int dominantRgb) {
            this.images = images;
            this.delaysMs = delaysMs;
            this.width = Math.max(1, width);
            this.height = Math.max(1, height);
            this.texPrefix = texPrefix;
            this.dominantRgb = dominantRgb;
        }
    }

    private static final class AnimatedGifIcon {
        final List<Texture> frames = new ArrayList<>();
        final List<Integer> delaysMs = new ArrayList<>();
        DecodedGifData pendingData;
        final int width;
        final int height;
        final int dominantRgb;
        int uploadedCount = 0;

        AnimatedGifIcon(DecodedGifData data) {
            this.pendingData = data;
            this.width = data.width;
            this.height = data.height;
            this.dominantRgb = data.dominantRgb;
        }

        void attachFullAnimation(DecodedGifData fullData) {
            if (fullData == null || fullData.images.isEmpty()) return;
            // Frame 0 is already uploaded; queue frames 1..N for progressive zero-stutter GPU upload
            this.pendingData = fullData;
            this.uploadedCount = Math.min(1, fullData.images.size());
            if (!fullData.images.isEmpty()) {
                fullData.images.set(0, null);
                if (!delaysMs.isEmpty()) {
                    delaysMs.set(0, fullData.delaysMs.get(0));
                }
            }
        }

        void uploadNextBatch(int maxPerFrame) {
            if (pendingData == null) return;
            int uploaded = 0;
            while (uploadedCount < pendingData.images.size() && uploaded < maxPerFrame) {
                BufferedImage img = pendingData.images.get(uploadedCount);
                int delay = pendingData.delaysMs.get(uploadedCount);
                if (img != null) {
                    try {
                        Texture tex = ImageUtils.createTexture(pendingData.texPrefix + "_f" + uploadedCount, img);
                        if (tex != null) {
                            frames.add(tex);
                            delaysMs.add(delay);
                        }
                    } catch (Exception ignored) {
                    }
                    pendingData.images.set(uploadedCount, null);
                }
                uploadedCount++;
                uploaded++;
            }
        }

        boolean isReady() {
            return !frames.isEmpty();
        }

        Texture frameAt(long elapsedMs) {
            if (frames.isEmpty()) return null;
            if (frames.size() == 1) return frames.get(0);
            int sum = 0;
            for (int d : delaysMs) sum += d;
            int t = (int) Math.floorMod(elapsedMs, Math.max(1, sum));
            int acc = 0;
            for (int i = 0; i < frames.size(); i++) {
                acc += delaysMs.get(i);
                if (t < acc) return frames.get(i);
            }
            return frames.get(frames.size() - 1);
        }
    }

    private static final class ResolvedState {
        final IslandState state;
        final String badgeText;
        final String detailText;
        final float progress;
        final List<ItemStack> chestItems;
        final ItemStack scaffoldBlock;
        final int scaffoldCount;

        ResolvedState(IslandState state, String badgeText, String detailText, float progress,
                      List<ItemStack> chestItems, ItemStack scaffoldBlock, int scaffoldCount) {
            this.state = state;
            this.badgeText = badgeText != null ? badgeText : "";
            this.detailText = detailText != null ? detailText : "";
            this.progress = progress;
            this.chestItems = chestItems;
            this.scaffoldBlock = scaffoldBlock;
            this.scaffoldCount = scaffoldCount;
        }
    }

    private static final class FlipPose {
        final boolean inOutgoing;
        final float yawDeg;
        final float iconRollDeg;
        final float pillRollDeg;
        final float iconScaleX;
        final float iconScaleY;
        final float pillScaleX;
        final float pillScaleY;
        final float iconLiftY;
        final float pillLiftY;
        final float iconAlphaMul;
        final float pillAlphaMul;
        final float morphFlash;

        FlipPose(boolean inOutgoing, float yawDeg, float iconRollDeg, float pillRollDeg,
                 float iconScaleX, float iconScaleY, float pillScaleX, float pillScaleY,
                 float iconLiftY, float pillLiftY, float iconAlphaMul, float pillAlphaMul, float morphFlash) {
            this.inOutgoing = inOutgoing;
            this.yawDeg = yawDeg;
            this.iconRollDeg = iconRollDeg;
            this.pillRollDeg = pillRollDeg;
            this.iconScaleX = iconScaleX;
            this.iconScaleY = iconScaleY;
            this.pillScaleX = pillScaleX;
            this.pillScaleY = pillScaleY;
            this.iconLiftY = iconLiftY;
            this.pillLiftY = pillLiftY;
            this.iconAlphaMul = iconAlphaMul;
            this.pillAlphaMul = pillAlphaMul;
            this.morphFlash = morphFlash;
        }
    }

    // Per-clip async GIF cache (30 authentic Bocchi the Rock! GIFs + instant frame-0 lead guarantee)
    private final Map<String, AnimatedGifIcon> clipCache = new HashMap<>();
    private final Map<String, CompletableFuture<DecodedGifData>> pendingClips = new ConcurrentHashMap<>();
    private final Map<IslandState, String> lastClipByState = new EnumMap<>(IslandState.class);
    private final Random variantRng = new Random();

    private String currentStyleMode = "All Bocchi";
    private String activeClipKey = "band/standby_0";
    private String previousClipKey = "band/standby_0";
    private long frameNowMs = System.currentTimeMillis();
    private long lastStandbyRotateMs = frameNowMs;
    private static final long STANDBY_ROTATE_INTERVAL_MS = 16000L;

    // Status-effect acquisition tracking + exact 1:1 lock-step Effect HUD handoff
    private static final long EFFECT_ALERT_DURATION_MS = 2000L;
    private static final long MUSIC_ALERT_DURATION_MS = 4000L;
    private final Map<RegistryEntry<StatusEffect>, int[]> trackedEffects = new HashMap<>();
    private long effectBannerUntilMs = 0L;
    private String effectBannerBadge = "";
    private String effectBannerTimer = "";
    private int effectBannerTintRgb = IslandState.EFFECT.accentRgb;
    private float effectBannerProgress = 1.0F;

    // Music track-switch 4.0-second Island alert + persistent concentric right-side album cover avatar + sub-row lyrics
    private String lastTrackedMusicKey = "";
    private long musicBannerUntilMs = 0L;
    private boolean musicPlayingActive = false;
    private boolean smokePersistentCover = false;
    private String musicBannerTitle = "";
    private String musicBannerArtist = "";
    private BufferedImage musicBannerCoverImg = null;
    private Texture musicBannerCoverTex = null;
    private Texture prevMusicBannerCoverTex = null;
    private float coverCrossfade = 1.0F;
    private static final float COVER_FADE_DURATION_SEC = 0.22F;
    private float lyricRowAnim = 0.0F;
    private float animatedLyricW = 140.0F;
    private String activeLyricLine = "";
    private String outgoingLyricLine = "";
    private LyricsManager.LyricLine activeLyricData = null;
    private LyricsManager.LyricLine outgoingLyricData = null;
    private long outgoingLyricPosMs = 0L;
    private float outgoingLyricScrollPx = 0.0F;
    private float lyricSwapProgress = 1.0F;
    private float lyricScrollElapsedSec = 0.0F;
    private float currentLyricScrollPx = 0.0F;
    private float lastActiveWordLiftPx = 0.0F;
    private float lastNextWordTugPx = 0.0F;
    private static final float LYRIC_SWAP_DURATION_SEC = 0.30F;
    private final float[] badgeHsbBuf = new float[3];

    // Curated crisp single-character Bocchi the Rock! chibi GIFs (always-visible frame 0) for ClickGUI brand icon
    private static final String[] SINGLE_CHIBI_KEYS = {
            "chibi/standby_0", "chibi/standby_1", "chibi/standby_2",
            "chibi/scaffold_0", "chibi/scaffold_1", "chibi/scaffold_2",
            "chibi/inv_0", "chibi/inv_1", "chibi/inv_2",
            "chibi/effect_0", "chibi/effect_1", "chibi/effect_3"
    };

    private HandoffPhase handoffPhase = HandoffPhase.NONE;
    private float pillVisibility = 1.0F;
    private float syncedEffectHudAlpha = 1.0F;
    private boolean tickedThisFrame = false;

    // State & bundled 3D flip morph animation (shared between Island pill & perched GIF!)
    private IslandState activeState = IslandState.STANDBY;
    private IslandState previousState = IslandState.STANDBY;
    private ResolvedState latestResolved = null;
    private ResolvedState previousSnapshot = null;
    private float morphProgress = 1.0F;
    private long stateEnteredMs = frameNowMs;
    private long prevStateEnteredMs = frameNowMs;
    private float animatedPillW = 148.0F;
    private float previousPillW = 148.0F;
    private float animatedProgress = -1.0F;
    private float animatedBlockRatio = 1.0F;
    private float[] glowRgb = {0.84F, 0.60F, 0.70F};
    private boolean glowInit = false;

    // Optional automated showcase overrides
    private IslandState forcedDemoState = null;
    private String forcedDemoBadge = null;
    private String forcedDemoDetail = null;
    private float forcedDemoProgress = -1.0F;
    private List<ItemStack> forcedDemoChestItems = null;
    private ItemStack forcedDemoScaffoldBlock = null;
    private int forcedDemoScaffoldCount = -1;
    private float smoothedStrafeBps = 0.0F;
    private float smoothedFlyBps = 0.0F;
    private int smoothedStrafeWinPct = 50;

    private static final float MORPH_DURATION_SEC = 0.54F;
    private static final float MORPH_SWAP_T = 0.36F;
    private static final float FLIP_SWAP_T = 0.50F;
    private static final float IMPACT_START_T = 0.58F;

    private static float activeSwapT() {
        return VisualThemeModule.isIslandFlipAnim() ? FLIP_SWAP_T : MORPH_SWAP_T;
    }

    public void setDemoStateForSmoke(IslandState state, String text, float progress) {
        this.forcedDemoState = state;
        if (text != null && text.contains("  ")) {
            int idx = text.indexOf("  ");
            this.forcedDemoBadge = text.substring(0, idx).trim();
            this.forcedDemoDetail = text.substring(idx + 2).trim();
        } else {
            this.forcedDemoBadge = text;
            this.forcedDemoDetail = "";
        }
        this.forcedDemoProgress = progress;
    }

    public void setDemoChestItemsForSmoke(List<ItemStack> items) {
        this.forcedDemoChestItems = items;
    }

    public void setDemoScaffoldForSmoke(ItemStack blockStack, int count) {
        this.forcedDemoScaffoldBlock = blockStack;
        this.forcedDemoScaffoldCount = count;
    }

    public void setDemoStrafeForSmoke(float bps, int winPct) {
        this.forcedDemoState = IslandState.MOTION;
        this.forcedDemoBadge = String.format(Locale.US, "%.1f b/s", bps);
        this.forcedDemoDetail = MathHelper.clamp(winPct, 1, 99) + "% Win";
        this.forcedDemoProgress = MathHelper.clamp(winPct / 100.0F, 0.0F, 1.0F);
    }

    public void setDemoFlyForSmoke(float bps) {
        this.forcedDemoState = IslandState.MOTION;
        this.forcedDemoBadge = "Fly";
        this.forcedDemoDetail = String.format(Locale.US, "%.1f b/s", Math.max(0.0F, bps));
        this.forcedDemoProgress = MathHelper.clamp(bps / 24.0F, 0.0F, 1.0F);
    }

    public void triggerMusicAlertForSmoke(String title, String artist, BufferedImage cover, long durationMs) {
        this.forcedDemoState = null;
        this.musicBannerTitle = (title == null || title.isBlank()) ? "Now Playing" : title.trim();
        this.musicBannerArtist = artist == null ? "" : artist.trim();
        this.smokePersistentCover = (cover != null);
        this.musicPlayingActive = true;
        updateMusicCoverTexture(cover);
        this.musicBannerUntilMs = System.currentTimeMillis() + Math.max(1000L, durationMs);
    }

    public void expireMusicAlertKeepCoverForSmoke() {
        this.musicBannerUntilMs = 0L;
    }

    public void clearMusicAlertForSmoke() {
        this.musicBannerUntilMs = 0L;
        this.smokePersistentCover = false;
        this.musicPlayingActive = false;
        if (this.prevMusicBannerCoverTex != null) {
            try { this.prevMusicBannerCoverTex.release(); } catch (Exception ignored) {}
            this.prevMusicBannerCoverTex = null;
        }
        this.coverCrossfade = 1.0F;
        this.activeLyricLine = "";
        this.outgoingLyricLine = "";
        this.activeLyricData = null;
        this.outgoingLyricData = null;
        this.outgoingLyricPosMs = 0L;
        this.lyricSwapProgress = 1.0F;
        this.lyricScrollElapsedSec = 0.0F;
        this.currentLyricScrollPx = 0.0F;
        this.lastActiveWordLiftPx = 0.0F;
        this.lastNextWordTugPx = 0.0F;
    }

    public float getCurrentLyricScrollPx() {
        return currentLyricScrollPx;
    }

    public float getLyricSwapProgress() {
        return lyricSwapProgress;
    }

    public float getCoverCrossfade() {
        return coverCrossfade;
    }

    public float getLastActiveWordLiftPx() {
        return lastActiveWordLiftPx;
    }

    public float getLastNextWordTugPx() {
        return lastNextWordTugPx;
    }

    private boolean hasPersistentMusicCover() {
        return (musicPlayingActive || smokePersistentCover) && musicBannerCoverTex != null;
    }

    public String pickRandomSingleChibiKey() {
        return SINGLE_CHIBI_KEYS[variantRng.nextInt(SINGLE_CHIBI_KEYS.length)];
    }

    /**
     * Renders a looping single-character Bocchi the Rock! chibi GIF centered at (cx, cy) within size x size.
     * Used by ClickGUI's top-left Jello brand badge.
     */
    public void drawSingleChibiIcon(String clipKey, float cx, float cy, float size, float alpha) {
        if (alpha <= 0.01F) return;
        String key = (clipKey == null || clipKey.isBlank()) ? SINGLE_CHIBI_KEYS[0] : clipKey;
        ensureClipLeadFrameReady(key);
        AnimatedGifIcon icon = getClipIcon(key);
        if (icon == null || !icon.isReady()) return;
        icon.uploadNextBatch(6);
        Texture tex = icon.frameAt(System.currentTimeMillis());
        if (tex == null) return;
        // Slight 1.12x cover fit so transparent GIF padding never shrinks the character inside the 30x30 badge
        float sc = Math.min(size / icon.width, size / icon.height) * 1.12F;
        float dw = icon.width * sc;
        float dh = icon.height * sc;
        RenderUtils.drawImage(cx - dw * 0.5F, cy - dh * 0.5F, dw, dh, tex,
                AetherisPalette.rgba(0xFFFFFF, alpha), false);
    }

    public void cycleActiveVariantForSmoke() {
        String nextClip = pickFreshClipKey(currentStyleMode, activeState, activeClipKey);
        if (!nextClip.equals(activeClipKey)) {
            ensureClipLeadFrameReady(nextClip);
            previousClipKey = activeClipKey;
            previousState = activeState;
            previousSnapshot = latestResolved;
            previousPillW = animatedPillW;
            prevStateEnteredMs = stateEnteredMs;
            activeClipKey = nextClip;
            lastClipByState.put(activeState, nextClip);
            stateEnteredMs = frameNowMs;
            morphProgress = 0.0F;
        }
    }

    public void triggerEffectAlertForSmoke(String label, int tintRgb, long durationMs) {
        if (label != null && label.contains("  ")) {
            int idx = label.indexOf("  ");
            this.effectBannerBadge = label.substring(0, idx).trim();
            this.effectBannerTimer = label.substring(idx + 2).trim();
        } else {
            this.effectBannerBadge = label != null ? label : "Effect";
            this.effectBannerTimer = "00:20";
        }
        this.effectBannerTintRgb = tintRgb;
        this.effectBannerProgress = 1.0F;
        this.effectBannerUntilMs = System.currentTimeMillis() + Math.max(200L, durationMs);
        this.forcedDemoState = null;
    }

    public void clearDemoStateForSmoke() {
        this.forcedDemoState = null;
        this.forcedDemoBadge = null;
        this.forcedDemoDetail = null;
        this.forcedDemoProgress = -1.0F;
        this.forcedDemoChestItems = null;
        this.forcedDemoScaffoldBlock = null;
        this.forcedDemoScaffoldCount = -1;
        this.effectBannerUntilMs = 0L;
        this.handoffPhase = HandoffPhase.NONE;
        this.pillVisibility = 1.0F;
        this.syncedEffectHudAlpha = 1.0F;
    }

    /**
     * Reusable Google Figure 2 anti-aliased smoked-glass pill + icon-dyed top rim renderer
     * (shared with AetherisMainMenuScreen's Dynamic Island hover dock!).
     */
    public void renderExternalFigure2Pill(float x, float y, float w, float h, float centerX,
                                          float[] tintRgb, float alpha) {
        if (w <= 4.0F || h <= 4.0F || alpha <= 0.01F) return;
        float prevR = glowRgb[0], prevG = glowRgb[1], prevB = glowRgb[2];
        if (tintRgb != null && tintRgb.length >= 3) {
            glowRgb[0] = tintRgb[0];
            glowRgb[1] = tintRgb[1];
            glowRgb[2] = tintRgb[2];
        }
        try {
            float timeSec = (System.nanoTime() % 86_400_000_000_000L) / 1_000_000_000.0F;
            float breath = 0.88F + 0.12F * (float) Math.sin(timeSec * 2.3F);
            drawFigure2GlassPill(x, y, w, h, centerX, breath, 0.0F, false, alpha);
        } finally {
            glowRgb[0] = prevR;
            glowRgb[1] = prevG;
            glowRgb[2] = prevB;
        }
    }

    /**
     * Renders a standalone perched animated Bocchi GIF (e.g. for AetherisMainMenuScreen's Dynamic Island dock)
     * with instant lead-frame readiness and soft ambient halo.
     */
    public float[] renderExternalMenuIcon(String clipKey, float centerX, float feetY, float maxW, float maxH,
                                          float scaleMul, float tiltDeg, float alpha) {
        ensureClipLeadFrameReady(clipKey);
        pumpPendingClipUploads();
        AnimatedGifIcon gif = getClipIconWithFallback(clipKey);
        if (gif == null) return new float[]{0.85F, 0.60F, 0.72F};
        Texture tex = gif.frameAt(System.currentTimeMillis());
        if (tex == null) return new float[]{0.85F, 0.60F, 0.72F};

        float sc = Math.min(maxW / gif.width, maxH / gif.height) * scaleMul;
        float drawW = gif.width * sc;
        float drawH = gif.height * sc;
        float iconCenterY = feetY - drawH * 0.5F;

        int dom = gif.dominantRgb != 0 ? gif.dominantRgb : 0xD898B2;
        float[] domRgb = {
                ((dom >> 16) & 0xFF) / 255.0F,
                ((dom >> 8) & 0xFF) / 255.0F,
                (dom & 0xFF) / 255.0F
        };

        drawRadialGlow(centerX, iconCenterY + drawH * 0.16F, Math.max(46.0F, drawW * 0.55F), 34.0F,
                domRgb[0], domRgb[1], domRgb[2], 0.30F * alpha);
        drawPerspective3DTexture(tex, centerX, iconCenterY, drawW, drawH, 0.0F, tiltDeg, 1.0F, 1.0F, alpha);
        return domRgb;
    }

    public static void drawStandaloneRadialGlow(float cx, float cy, float rx, float ry,
                                                float r, float g, float b, float peakAlpha) {
        drawRadialGlow(cx, cy, rx, ry, r, g, b, peakAlpha);
    }

    public IslandState getActiveState() {
        return activeState;
    }

    public String getActiveClipKey() {
        return activeClipKey;
    }

    public float getMorphProgress() {
        return morphProgress;
    }

    public float getPillVisibility() {
        return pillVisibility;
    }

    public float getSyncedEffectHudAlpha() {
        return syncedEffectHudAlpha;
    }

    public boolean isInEffectHandoff() {
        return handoffPhase == HandoffPhase.LEAVING_EFFECT && morphProgress < activeSwapT();
    }

    /**
     * True while the Dynamic Island is actively presenting the 2.0-second newly acquired effect alert,
     * keeping the left-side Effect HUD tucked away until the synchronized handoff begins.
     */
    public boolean isSuppressingEffectHud() {
        return System.currentTimeMillis() < effectBannerUntilMs
                || forcedDemoState == IslandState.EFFECT;
    }

    /**
     * MUST be invoked at the start of AetherisHudRenderer.render(...) BEFORE computing Effect HUD or
     * Dynamic Island visibility so both widgets read the EXACT same frame-locked clock (frameNowMs)
     * and synchronized handoff scalars!
     */
    public void tick(String styleName, float dt) {
        tickedThisFrame = true;
        frameNowMs = System.currentTimeMillis();

        String resolvedStyle = (styleName == null || styleName.isBlank()) ? "All Bocchi" : styleName;
        boolean styleChanged = !resolvedStyle.equalsIgnoreCase(currentStyleMode);
        currentStyleMode = resolvedStyle;

        // 0) Poll live player status effects, music track switches & synced lyrics
        pollPlayerStatusEffects();
        pollMusicTrackSwitch();
        LyricsManager.INSTANCE.tick();

        // 1) Resolve live state + content
        ResolvedState resolved = resolveLiveState();
        if (latestResolved == null) {
            latestResolved = resolved;
            previousSnapshot = resolved;
            ensureClipLeadFrameReady(activeClipKey);
            animatedPillW = computeTargetPillWidth(resolved, getClipIcon(activeClipKey));
            previousPillW = animatedPillW;
        }

        if (resolved.state != activeState) {
            boolean leavingEffect = (activeState == IslandState.EFFECT && resolved.state != IslandState.EFFECT);
            boolean enteringEffect = (resolved.state == IslandState.EFFECT && activeState != IslandState.EFFECT);

            previousState = activeState;
            previousClipKey = activeClipKey;
            previousSnapshot = latestResolved;
            previousPillW = animatedPillW;
            prevStateEnteredMs = stateEnteredMs;

            activeState = resolved.state;
            activeClipKey = pickFreshClipKey(currentStyleMode, activeState, lastClipByState.get(activeState));
            lastClipByState.put(activeState, activeClipKey);
            // Guarantee frame 0 is on GPU BEFORE the flip starts so icon & island ALWAYS swap on the exact same ms!
            ensureClipLeadFrameReady(activeClipKey);

            stateEnteredMs = frameNowMs;
            lastStandbyRotateMs = frameNowMs;
            morphProgress = 0.0F;

            if (leavingEffect) {
                handoffPhase = HandoffPhase.LEAVING_EFFECT;
                pillVisibility = 1.0F;
                syncedEffectHudAlpha = 0.0F;
            } else if (enteringEffect) {
                handoffPhase = HandoffPhase.ENTERING_EFFECT;
                pillVisibility = 1.0F;
            } else {
                handoffPhase = HandoffPhase.NONE;
            }
        } else if (styleChanged) {
            String nextClip = pickFreshClipKey(currentStyleMode, activeState, activeClipKey);
            ensureClipLeadFrameReady(nextClip);
            previousClipKey = activeClipKey;
            previousState = activeState;
            previousSnapshot = latestResolved;
            previousPillW = animatedPillW;
            prevStateEnteredMs = stateEnteredMs;
            activeClipKey = nextClip;
            lastClipByState.put(activeState, nextClip);
            stateEnteredMs = frameNowMs;
            morphProgress = 0.0F;
        } else if (activeState == IslandState.STANDBY
                && forcedDemoState == null
                && morphProgress >= 0.999F
                && frameNowMs - lastStandbyRotateMs >= STANDBY_ROTATE_INTERVAL_MS) {
            String nextClip = pickFreshClipKey(currentStyleMode, IslandState.STANDBY, activeClipKey);
            if (!nextClip.equals(activeClipKey)) {
                ensureClipLeadFrameReady(nextClip);
                previousClipKey = activeClipKey;
                previousState = IslandState.STANDBY;
                previousSnapshot = latestResolved;
                previousPillW = animatedPillW;
                prevStateEnteredMs = stateEnteredMs;
                activeClipKey = nextClip;
                lastClipByState.put(IslandState.STANDBY, nextClip);
                stateEnteredMs = frameNowMs;
                morphProgress = 0.0F;
            }
            lastStandbyRotateMs = frameNowMs;
        }
        latestResolved = resolved;

        // Ensure current & previous clips are ready on GPU on exact millisecond 0
        ensureClipLeadFrameReady(activeClipKey);
        if (!previousClipKey.equals(activeClipKey)) {
            ensureClipLeadFrameReady(previousClipKey);
        }

        // 2) Advance bundled 3D flip morph progress (drives BOTH Island pill AND perched GIF identically!)
        if (morphProgress < 1.0F) {
            morphProgress = Math.min(1.0F, morphProgress + dt / MORPH_DURATION_SEC);
        }

        // 2b) Advance fast circular album-cover crossfade & release outgoing GL texture cleanly on completion
        if (coverCrossfade < 1.0F) {
            coverCrossfade = Math.min(1.0F, coverCrossfade + dt / COVER_FADE_DURATION_SEC);
            if (coverCrossfade >= 1.0F && prevMusicBannerCoverTex != null) {
                try { prevMusicBannerCoverTex.release(); } catch (Exception ignored) {}
                prevMusicBannerCoverTex = null;
            }
        }

        // 3) Advance exact 1:1 lock-step Effect HUD <-> Island Pill handoff synced directly to morphProgress!
        float swapT = activeSwapT();
        switch (handoffPhase) {
            case ENTERING_EFFECT -> {
                float uOut = MathHelper.clamp(morphProgress / swapT, 0.0F, 1.0F);
                syncedEffectHudAlpha = 1.0F - smoothstep(uOut);
                pillVisibility = 1.0F;
                if (morphProgress >= swapT) {
                    syncedEffectHudAlpha = 0.0F;
                    handoffPhase = HandoffPhase.NONE;
                }
            }
            case LEAVING_EFFECT -> {
                if (morphProgress < swapT) {
                    // Outgoing half: EXACT 1:1 mirror — Effect HUD fades IN == Effect pill fades OUT!
                    float uOut = MathHelper.clamp(morphProgress / swapT, 0.0F, 1.0F);
                    float s = smoothstep(uOut);
                    syncedEffectHudAlpha = s;
                    pillVisibility = 1.0F - s;
                } else {
                    // Incoming half: Effect HUD stays at 1.0 while new Standby pill + GIF appear together!
                    syncedEffectHudAlpha = 1.0F;
                    float uIn = MathHelper.clamp((morphProgress - swapT) / (1.0F - swapT), 0.0F, 1.0F);
                    pillVisibility = smoothstep(Math.min(1.0F, uIn * 1.25F));
                    if (morphProgress >= 0.999F) {
                        pillVisibility = 1.0F;
                        handoffPhase = HandoffPhase.NONE;
                    }
                }
            }
            case NONE -> {
                syncedEffectHudAlpha = isSuppressingEffectHud() ? 0.0F : 1.0F;
                pillVisibility = 1.0F;
            }
        }

        // 4) Background prewarm & progressive multi-frame GPU uploads (zero frame stutter)
        prewarmOneIdleClip();
        pumpPendingClipUploads();
    }

    public void render(int winW, int winH, float anim, String styleName, float dt) {
        if (!tickedThisFrame) {
            tick(styleName, dt);
        }
        tickedThisFrame = false;

        float ease = AetherisPalette.fluentEase(anim);
        if (ease <= 0.01F) return;

        // Exact-ms simultaneous visibility gate: never render the Island pill without its perched GIF ready!
        boolean flipMode = VisualThemeModule.isIslandFlipAnim();
        float swapT = flipMode ? FLIP_SWAP_T : MORPH_SWAP_T;
        boolean inOutgoing = morphProgress < swapT;
        String shownClipKey = inOutgoing ? previousClipKey : activeClipKey;
        AnimatedGifIcon shownIcon = getClipIconWithFallback(shownClipKey);
        if (shownIcon == null) return;
        long iconAnimStart = inOutgoing ? prevStateEnteredMs : stateEnteredMs;
        Texture iconTex = shownIcon.frameAt(frameNowMs - iconAnimStart);
        if (iconTex == null) return;

        ResolvedState liveResolved = latestResolved != null ? latestResolved : resolveLiveState();
        ResolvedState shownResolved = (inOutgoing && previousSnapshot != null) ? previousSnapshot : liveResolved;

        // Smooth ambient glow color interpolation — dyed by the perched GIF's real dominant color!
        int baseStateRgb = (shownResolved.state == IslandState.EFFECT) ? effectBannerTintRgb : shownResolved.state.accentRgb;
        int iconDyedRgb = (shownIcon.dominantRgb != 0)
                ? (AetherisPalette.lerpRgba(baseStateRgb, shownIcon.dominantRgb, 0.62F, 1.0F) & 0x00FFFFFF)
                : baseStateRgb;
        int targetRgb = blendWithPalette(iconDyedRgb, 0.20F);
        if (io.github.sst.remake.module.impl.render.MonetModule.isNgMonetActive()) {
            int monetAccent = io.github.sst.remake.module.impl.render.MonetModule.ngPrimaryAccent();
            if (monetAccent != 0) {
                targetRgb = AetherisPalette.lerpRgba(targetRgb, monetAccent,
                        io.github.sst.remake.module.impl.render.MonetModule.ngBlendAmount() * 0.85F, 1.0F) & 0x00FFFFFF;
            }
        }
        float tr = ((targetRgb >> 16) & 0xFF) / 255.0F;
        float tg = ((targetRgb >> 8) & 0xFF) / 255.0F;
        float tb = (targetRgb & 0xFF) / 255.0F;
        if (!glowInit) {
            glowRgb[0] = tr;
            glowRgb[1] = tg;
            glowRgb[2] = tb;
            glowInit = true;
        } else {
            float cLerp = 1.0F - (float) Math.exp(-9.0 * dt);
            glowRgb[0] += (tr - glowRgb[0]) * cLerp;
            glowRgb[1] += (tg - glowRgb[1]) * cLerp;
            glowRgb[2] += (tb - glowRgb[2]) * cLerp;
        }

        // Smooth progress tracking
        if (liveResolved.progress >= 0.0F) {
            if (animatedProgress < 0.0F) animatedProgress = liveResolved.progress;
            else animatedProgress = AetherisPalette.approach(animatedProgress, liveResolved.progress, 12.0F, dt);
        } else {
            animatedProgress = AetherisPalette.approach(animatedProgress, -0.05F, 10.0F, dt);
        }

        if (liveResolved.state == IslandState.SCAFFOLD) {
            float targetRatio = MathHelper.clamp(liveResolved.scaffoldCount / 64.0F, 0.0F, 1.0F);
            animatedBlockRatio = AetherisPalette.approach(animatedBlockRatio, targetRatio, 13.0F, dt);
        }

        // Compute adaptive target pill width (smoothly glides across state switches without waiting for swap!)
        float targetPillW = computeTargetPillWidth(liveResolved, getClipIconWithFallback(activeClipKey));
        animatedPillW = AetherisPalette.approach(animatedPillW, targetPillW, 13.5F, dt);
        float displayPillW = Math.round(animatedPillW);
        float pillH = (shownResolved.state == IslandState.CHEST && !shownResolved.chestItems.isEmpty()) ? 40.0F : 38.0F;
        float iconHeadroom = 52.0F;
        float totalBoxW = Math.max(displayPillW, 168.0F);
        float totalBoxH = iconHeadroom + pillH;

        int defaultX = Math.round((winW - totalBoxW) * 0.5F);
        int defaultY = 10;
        int[] pos = Client.INSTANCE.hudProcessor.hudLayoutManager.resolvePosition(
                "AetherisIsland", Math.round(totalBoxW), Math.round(totalBoxH), defaultX, defaultY
        );

        float centerX = Math.round(pos[0] + totalBoxW * 0.5F);
        float pillY = Math.round(pos[1] + iconHeadroom - (1.0F - ease) * 16.0F);
        float timeSec = (frameNowMs % 86_400_000L) / 1000.0F;
        float breath = 0.88F + 0.12F * (float) Math.sin(timeSec * 2.3F);

        // Compute active Island switch choreography: Bounce (subtle downward dip) OR Flip (bundled 3D coin flip)
        FlipPose pose = computeBundledFlipPose(timeSec);

        // Pill visibility: locked to exact-ms shared ease & Effect handoff mirror
        float pillVisEase = MathHelper.clamp(pillVisibility, 0.0F, 1.0F);
        float pillAlpha = ease * pillVisEase * pose.pillAlphaMul;
        float iconAlpha = ease * pose.iconAlphaMul;
        float contentAlpha = flipMode ? pillAlpha : (pillAlpha * computeContentCrossfadeAlpha(morphProgress));

        // Soft focused icon halo behind perched character & upper glass curve
        drawRadialGlow(centerX, pillY - 12.0F, 54.0F, 42.0F, 0.03F, 0.04F, 0.06F, 0.28F * ease);
        drawRadialGlow(centerX, pillY - 5.0F + pose.pillLiftY, 68.0F + pose.morphFlash * 16.0F, 50.0F + pose.morphFlash * 11.0F,
                glowRgb[0], glowRgb[1], glowRgb[2], (0.28F * breath + 0.20F * pose.morphFlash) * ease);

        // 1) Draw Figure 2 Smoked-Glass Island Pill — applies either Bounce impact squash or 3D Flip foreshortening!
        if (pillAlpha > 0.015F) {
            float drawPillX = centerX - displayPillW * 0.5F;
            float drawPillY = pillY + pose.pillLiftY;
            float pivotX = centerX;
            float pivotY = drawPillY + pillH * 0.5F;
            boolean transformPill = morphProgress < 0.998F && (
                    Math.abs(pose.pillScaleX - 1.0F) > 0.001F
                            || Math.abs(pose.pillScaleY - 1.0F) > 0.001F
                            || Math.abs(pose.pillRollDeg) > 0.05F);

            StateManager.pushMatrix();
            if (transformPill) {
                StateManager.translatef(pivotX, pivotY, 0.0F);
                if (Math.abs(pose.pillRollDeg) > 0.05F) {
                    StateManager.rotatef(pose.pillRollDeg, 0.0F, 0.0F, 1.0F);
                }
                StateManager.scalef(pose.pillScaleX, pose.pillScaleY, 1.0F);
                StateManager.translatef(-pivotX, -pivotY, 0.0F);
            }

            drawFigure2GlassPill(drawPillX, drawPillY, displayPillW, pillH, centerX, breath, pose.morphFlash, false, pillAlpha);
            if (contentAlpha > 0.02F) {
                drawPillInterior(shownResolved, drawPillX, drawPillY, displayPillW, pillH, centerX, timeSec,
                        flipMode ? pose.pillScaleX : 1.0F, contentAlpha);
            }

            StateManager.popMatrix();
        }

        // 1.5) Compact single-line Lyrics sub-row directly underneath the Dynamic Island (rides subtle impact dip smoothly!)
        String activeLyric = LyricsManager.INSTANCE.currentLyricLine();
        boolean showLyric = !activeLyric.isBlank();
        lyricRowAnim = AetherisPalette.approach(lyricRowAnim, showLyric ? 1.0F : 0.0F, showLyric ? 13.0F : 15.0F, dt);
        float lyricEase = AetherisPalette.fluentEase(lyricRowAnim) * ease * pillVisEase;
        if (showLyric && lyricEase > 0.015F) {
            drawIslandLyricsSubRow(centerX, pillY + pose.pillLiftY * 0.72F + pillH + 5.0F, activeLyric,
                    LyricsManager.INSTANCE.currentLyricLineData(),
                    LyricsManager.INSTANCE.currentPlaybackPositionMs(),
                    lyricEase, dt);
        } else if (!showLyric && lyricEase <= 0.015F) {
            activeLyricLine = "";
            outgoingLyricLine = "";
            activeLyricData = null;
            outgoingLyricData = null;
            lyricSwapProgress = 1.0F;
            lyricScrollElapsedSec = 0.0F;
            currentLyricScrollPx = 0.0F;
            lastActiveWordLiftPx = 0.0F;
            lastNextWordTugPx = 0.0F;
        }

        // 2) Draw perched transparent animated Bocchi GIF with coordinated hop-out / drop-in / impact-squash animation!
        drawMorphingAnimatedIcon(shownIcon, iconTex, centerX, pillY, pose, iconAlpha);
    }

    private static float computeContentCrossfadeAlpha(float progress) {
        if (progress >= 0.998F) return 1.0F;
        if (progress < MORPH_SWAP_T) {
            float u = MathHelper.clamp((progress - 0.14F) / (MORPH_SWAP_T - 0.14F), 0.0F, 1.0F);
            return 1.0F - u * u * (3.0F - 2.0F * u);
        }
        float v = MathHelper.clamp((progress - MORPH_SWAP_T) / 0.22F, 0.0F, 1.0F);
        return v * v * (3.0F - 2.0F * v);
    }

    /**
     * Evaluates the coordinated subtle drop-bounce choreography (inspired by the reference recording,
     * calibrated to a refined, smaller amplitude):
     * - Phase 1 [0.00..0.36]: Outgoing Bocchi GIF gently hops up (-4.2px), tucks & fades out; pill stays calm (no flip!).
     * - Phase 2 [0.36..0.58]: Incoming Bocchi GIF appears at apex (-5.0px), fades/scales in and drops onto the island deck.
     * - Phase 3 [0.58..1.00]: Coordinated landing impact — the island pill gently dips downward (+3.0px max, subtle
     *   2.2% squash) together with the perched GIF and springs smoothly back to rest with zero jitter.
     */
    public static float[] evaluateDropBounceSample(float progress) {
        FlipPose p = computeDropBouncePose(progress, 0.0F);
        return new float[]{p.iconLiftY, p.pillLiftY, p.pillScaleX, p.pillScaleY, p.pillRollDeg, p.iconScaleX, p.iconScaleY};
    }

    /**
     * Evaluates the classic bundled 3D Flip choreography (Island pill + perched Bocchi GIF flip
     * in lock-step 0° -> 88° -> swap at 0.50 -> -88° -> 0° with elastic settle).
     */
    public static float[] evaluateFlipModeSample(float progress) {
        FlipPose p = computeFlipModePose(progress, 0.0F);
        return new float[]{p.yawDeg, p.pillScaleX, p.pillScaleY, p.pillRollDeg, p.iconLiftY, p.pillLiftY, p.morphFlash};
    }

    private FlipPose computeBundledFlipPose(float timeSec) {
        return VisualThemeModule.isIslandFlipAnim()
                ? computeFlipModePose(morphProgress, timeSec)
                : computeDropBouncePose(morphProgress, timeSec);
    }

    private static FlipPose computeFlipModePose(float progress, float timeSec) {
        float idleBob = (float) Math.sin(timeSec * 2.5F) * 1.25F;
        float idleTilt = (float) Math.sin(timeSec * 1.45F) * 1.5F;

        if (progress >= 0.998F) {
            return new FlipPose(false, 0.0F, idleTilt, 0.0F,
                    1.0F, 1.0F, 1.0F, 1.0F,
                    idleBob, 0.0F, 1.0F, 1.0F, 0.0F);
        }

        float morphFlash = (float) Math.exp(-Math.pow((progress - FLIP_SWAP_T) / 0.12F, 2.0)) * 0.85F;
        if (progress < FLIP_SWAP_T) {
            float u = MathHelper.clamp(progress / FLIP_SWAP_T, 0.0F, 1.0F);
            float easeIn = u * u * (2.0F - u);
            float yawDeg = easeIn * 88.0F;
            float cosYaw = Math.max(0.06F, (float) Math.cos(Math.toRadians(yawDeg)));
            float liftY = -(float) Math.sin(u * Math.PI * 0.5F) * 3.8F;
            float rollDeg = easeIn * 4.2F;
            float scaleY = 1.0F + 0.04F * (float) Math.sin(u * Math.PI);
            float edgeFade = MathHelper.clamp(cosYaw * 1.35F + 0.12F, 0.14F, 1.0F);
            return new FlipPose(true, yawDeg, idleTilt * (1.0F - u) + rollDeg * 1.3F, rollDeg * 0.55F,
                    1.0F, scaleY, cosYaw, scaleY,
                    idleBob * (1.0F - u) + liftY, liftY * 0.45F, edgeFade, edgeFade, morphFlash);
        }

        float v = MathHelper.clamp((progress - FLIP_SWAP_T) / (1.0F - FLIP_SWAP_T), 0.0F, 1.0F);
        // Smooth damped spring landing from -88° -> 0° with subtle elastic overshoot
        float spring = 1.0F - (float) (Math.exp(-5.5 * v) * Math.cos(v * Math.PI * 1.25));
        float yawDeg = -88.0F * MathHelper.clamp(1.0F - spring, -0.08F, 1.0F);
        float cosYaw = Math.max(0.06F, (float) Math.cos(Math.toRadians(Math.min(88.0F, Math.abs(yawDeg)))));
        float liftY = -(1.0F - v) * 3.2F;
        float rollDeg = -(1.0F - v) * 3.8F;
        float scaleY = 1.0F + (float) Math.sin(v * Math.PI) * 0.035F;
        float edgeFade = MathHelper.clamp(cosYaw * 1.35F + 0.12F, 0.14F, 1.0F);
        return new FlipPose(false, yawDeg, idleTilt * v + rollDeg * 1.2F, rollDeg * 0.55F,
                1.0F, scaleY, cosYaw, scaleY,
                idleBob * v + liftY, liftY * 0.45F, edgeFade, edgeFade, morphFlash);
    }

    private static FlipPose computeDropBouncePose(float progress, float timeSec) {
        float idleBob = (float) Math.sin(timeSec * 2.5F) * 1.25F;
        float idleTilt = (float) Math.sin(timeSec * 1.45F) * 1.5F;
        float morphFlash = (progress < 1.0F)
                ? (float) Math.exp(-Math.pow((progress - MORPH_SWAP_T) / 0.14F, 2.0)) * 0.72F
                : 0.0F;

        if (progress >= 0.998F) {
            return new FlipPose(false, 0.0F, idleTilt, 0.0F,
                    1.0F, 1.0F, 1.0F, 1.0F,
                    idleBob, 0.0F, 1.0F, 1.0F, 0.0F);
        }

        // Phase 1: Outgoing Bocchi GIF light hop-off & dissolve while pill stays calm and level
        if (progress < MORPH_SWAP_T) {
            float u = MathHelper.clamp(progress / MORPH_SWAP_T, 0.0F, 1.0F);
            float easeIn = u * u;
            float hopUp = -(float) Math.sin(u * Math.PI * 0.65F) * 4.2F;
            float iconSX = 1.0F - 0.18F * easeIn;
            float iconSY = 1.0F + 0.05F * (float) Math.sin(u * Math.PI) - 0.14F * easeIn;
            float yawDeg = easeIn * 36.0F;
            float iconRoll = idleTilt * (1.0F - u) + 5.0F * easeIn;
            float iconAlpha = MathHelper.clamp(1.0F - u * u * u, 0.0F, 1.0F);
            float pillAnticipationY = -(float) Math.sin(u * Math.PI) * 0.45F;
            return new FlipPose(true, yawDeg, iconRoll, 0.0F,
                    iconSX, iconSY, 1.0F, 1.0F,
                    idleBob * (1.0F - u) + hopUp, pillAnticipationY, iconAlpha, 1.0F, morphFlash);
        }

        // Phase 2: Incoming Bocchi GIF spawns at apex and drops briskly onto the island top deck
        if (progress < IMPACT_START_T) {
            float d = MathHelper.clamp((progress - MORPH_SWAP_T) / (IMPACT_START_T - MORPH_SWAP_T), 0.0F, 1.0F);
            float dropAccel = d * d;
            float dropY = -5.0F * (1.0F - dropAccel);
            float scaleBase = 0.82F + 0.20F * AetherisPalette.fluentEase(d);
            float stretch = (float) Math.sin(d * Math.PI) * 0.045F;
            float iconSX = scaleBase - stretch;
            float iconSY = scaleBase + stretch;
            float yawDeg = -32.0F * (1.0F - AetherisPalette.fluentEase(d));
            float iconRoll = -4.5F * (1.0F - d);
            float iconAlpha = MathHelper.clamp(0.22F + d * 1.15F, 0.0F, 1.0F);
            return new FlipPose(false, yawDeg, iconRoll, 0.0F,
                    iconSX, iconSY, 1.0F, 1.0F,
                    dropY, 0.0F, iconAlpha, 1.0F, morphFlash);
        }

        // Phase 3: Coordinated subtle downward impact dip + soft critically-damped spring settle
        float k = MathHelper.clamp((progress - IMPACT_START_T) / (1.0F - IMPACT_START_T), 0.0F, 1.0F);
        float impactWave = (float) (Math.exp(-4.6 * k) * Math.sin(k * Math.PI * 1.75));
        float positiveImpact = Math.max(0.0F, impactWave);

        // Refined subtle bounce: max ~2.8px downward dip, gentle -0.24px spring settle, zero jitter
        float pillDipY = impactWave * 7.6F;
        float pillSX = 1.0F + positiveImpact * 0.052F;
        float pillSY = 1.0F - positiveImpact * 0.080F;

        // Perched Bocchi GIF rides the exact same downward dip + soft landing cushion
        float iconDipY = idleBob * k + pillDipY + positiveImpact * 1.5F;
        float iconSX = 1.0F + impactWave * 0.12F;
        float iconSY = 1.0F - impactWave * 0.13F;
        float iconRoll = idleTilt * k;

        return new FlipPose(false, 0.0F, iconRoll, 0.0F,
                iconSX, iconSY, pillSX, pillSY,
                iconDipY, pillDipY, 1.0F, 1.0F, morphFlash * (1.0F - k));
    }

    private static float computeIconDrawWidth(AnimatedGifIcon gif) {
        if (gif == null) return 64.0F;
        boolean isWideBand = gif.width > gif.height * 1.85F;
        float maxW = isWideBand ? 126.0F : 64.0F;
        float maxH = isWideBand ? 52.0F : 60.0F;
        float sc = Math.min(maxW / gif.width, maxH / gif.height);
        return gif.width * sc;
    }

    private float computeTargetPillWidth(ResolvedState resolved, AnimatedGifIcon icon) {
        float pillH = (resolved.state == IslandState.CHEST && !resolved.chestItems.isEmpty()) ? 40.0F : 38.0F;
        // Guarantee the flat dark top deck (pillW - pillH) is wider than the perched GIF's full footprint + 28px margin
        // so even the widest 4-girl Kessoku Band GIF stands 100% solidly ON the flat black island surface!
        float iconDrawW = computeIconDrawWidth(icon);
        float islandDeckMinW = Math.max(158.0F, iconDrawW + pillH + 28.0F);

        float coverExtraW = (resolved.state != IslandState.MUSIC && hasPersistentMusicCover())
                ? ((pillH - 8.0F) + 8.0F) : 0.0F;

        if (resolved.state == IslandState.CHEST && !resolved.chestItems.isEmpty()) {
            int count = resolved.chestItems.size();
            float cell = 24.0F;
            float gap = 4.0F;
            float padX = 18.0F;
            float contentW = padX * 2.0F + count * cell + (count - 1) * gap + coverExtraW;
            return MathHelper.clamp(Math.max(contentW, islandDeckMinW), 144.0F, 356.0F);
        }
        if (resolved.state == IslandState.SCAFFOLD) {
            return MathHelper.clamp(Math.max(146.0F + coverExtraW, islandDeckMinW), 146.0F, 280.0F);
        }
        if (resolved.state == IslandState.MUSIC) {
            float inset = 4.0F;
            float coverSize = pillH - inset * 2.0F; // 30px -> R_in = 15px matches R_out (19px) - inset (4px)!
            float badgeW = Math.max(54.0F, measureArtisticWidth(resolved.badgeText) + 22.0F);
            float titleW = Math.min(136.0F, AetherisCustomHudExtras.measureHybrid(AetherisPalette.labelLg(), resolved.detailText));
            float contentW = inset + badgeW + 10.0F + Math.max(46.0F, titleW) + 10.0F + coverSize + inset;
            return MathHelper.clamp(Math.max(contentW, islandDeckMinW), 192.0F, 336.0F);
        }
        // Concentric inner swirling-smoke theme capsule + live metric on the right (+ optional persistent cover avatar!)
        float inset = 4.0F;
        float badgeTextW = measureArtisticWidth(resolved.badgeText);
        float badgeW = Math.max(58.0F, badgeTextW + 26.0F);
        float contentW;
        if (resolved.detailText.isEmpty()) {
            contentW = inset * 2.0F + badgeW + 18.0F + coverExtraW;
        } else {
            float detailW = AetherisPalette.titleSm().getWidth(resolved.detailText);
            contentW = inset + badgeW + 14.0F + detailW + (coverExtraW > 0.0F ? (10.0F + coverExtraW) : 20.0F);
        }
        return MathHelper.clamp(Math.max(contentW, islandDeckMinW), 158.0F, 360.0F);
    }

    private void drawPillInterior(ResolvedState resolved, float pillX, float pillY, float pillW, float pillH,
                                  float centerX, float timeSec, float flipScaleX, float alpha) {
        float midY = Math.round(pillY + pillH * 0.5F);
        float coverInset = 4.0F;
        float coverSize = pillH - coverInset * 2.0F;
        boolean persistentCover = (resolved.state != IslandState.MUSIC) && hasPersistentMusicCover();
        float rightCoverReserve = persistentCover ? (coverSize + coverInset + 6.0F) : 0.0F;

        // 1) CHEST (with wanted items): dark glass row of wanted item icons only (no trash, no count badges)
        if (resolved.state == IslandState.CHEST && !resolved.chestItems.isEmpty()) {
            List<ItemStack> items = resolved.chestItems;
            float cell = 24.0F;
            float gap = 4.0F;
            float rowW = items.size() * cell + (items.size() - 1) * gap;
            float usableW = pillW - rightCoverReserve;
            float startX = pillX + Math.max(10.0F, (usableW - rowW) * 0.5F);
            float cellY = midY - cell * 0.5F;

            for (int i = 0; i < items.size(); i++) {
                float sx = startX + i * (cell + gap);
                RenderUtils.drawSmoothRoundedRect(sx, cellY, cell, cell, 6.5F,
                        AetherisPalette.rgba(0xFFFFFF, 0.08F * alpha));
                if (alpha > 0.35F && flipScaleX >= 0.24F) {
                    int iconSize = 18;
                    int ix = Math.round(sx + (cell - iconSize) * 0.5F);
                    int iy = Math.round(cellY + (cell - iconSize) * 0.5F);
                    CoreRenderer.drawItem(items.get(i), ix, iy, iconSize, iconSize);
                }
            }
            if (persistentCover) {
                drawRightConcentricCover(pillX, pillY, pillW, pillH, flipScaleX, alpha);
            }
            return;
        }

        // 2) SCAFFOLD: concentric rounded block icon badge on left + short remaining-blocks bar on right
        if (resolved.state == IslandState.SCAFFOLD) {
            float inset = 4.0F;
            float badgeSize = pillH - inset * 2.0F; // 30px -> exact concentric R_in = 15px!
            float badgeX = pillX + inset;
            float badgeY = pillY + inset;
            drawConcentricFlowingBadge(badgeX, badgeY, badgeSize, badgeSize, timeSec, alpha * 0.92F);
            if (alpha > 0.35F && flipScaleX >= 0.24F && resolved.scaffoldBlock != null && !resolved.scaffoldBlock.isEmpty()) {
                int iconSize = 18;
                int ix = Math.round(badgeX + (badgeSize - iconSize) * 0.5F);
                int iy = Math.round(badgeY + (badgeSize - iconSize) * 0.5F);
                CoreRenderer.drawItem(resolved.scaffoldBlock, ix, iy, iconSize, iconSize);
            }

            float barX = badgeX + badgeSize + 10.0F;
            float barRight = pillX + pillW - (persistentCover ? (rightCoverReserve + 6.0F) : 14.0F);
            float barW = Math.max(36.0F, barRight - barX);
            float barH = 6.5F;
            float barY = midY - barH * 0.5F;
            float ratio = MathHelper.clamp(animatedBlockRatio, 0.0F, 1.0F);
            boolean lowBlocks = resolved.scaffoldCount <= 12;
            int fillRgb = lowBlocks ? AetherisPalette.STATUS_CAUTION : blendWithPalette(IslandState.SCAFFOLD.accentRgb, 0.22F);

            RenderUtils.drawSmoothRoundedRect(barX, barY, barW, barH, barH * 0.5F,
                    AetherisPalette.rgba(0x050608, 0.80F * alpha));
            if (ratio > 0.01F) {
                float fillW = Math.max(barH, barW * ratio);
                AetherisPalette.drawSmokePill(barX, barY, fillW, barH, barH * 0.5F, fillRgb, 0.96F * alpha, 2.4F);
            }
            if (persistentCover) {
                drawRightConcentricCover(pillX, pillY, pillW, pillH, flipScaleX, alpha);
            }
            return;
        }

        // 2.5) MUSIC (4s track switch alert): left concentric smoke badge + crisp bold song title + right concentric circular cover avatar!
        if (resolved.state == IslandState.MUSIC) {
            float inset = 4.0F;
            float badgeH = pillH - inset * 2.0F; // 30px -> R_in = 15px matches R_out (19px) - inset (4px)!
            float badgeX = pillX + inset;
            float badgeY = pillY + inset;
            float musicBadgeTextW = measureArtisticWidth(resolved.badgeText);
            float badgeW = Math.max(54.0F, musicBadgeTextW + 22.0F);

            float textFrac = MathHelper.clamp((musicBadgeTextW + 6.0F) / Math.max(1.0F, badgeW), 0.18F, 0.90F);
            float textU0 = (1.0F - textFrac) * 0.5F;
            float textU1 = 1.0F - textU0;
            drawConcentricFlowingBadge(badgeX, badgeY, badgeW, badgeH, timeSec, alpha, textU0, 0.22F, textU1, 0.78F);
            drawDynamicArtisticText(resolved.badgeText, badgeX + badgeW * 0.5F, badgeY + badgeH * 0.5F, timeSec, alpha);

            float coverX = pillX + pillW - inset - badgeH;
            drawRightConcentricCover(pillX, pillY, pillW, pillH, flipScaleX, alpha);

            // Middle track title (supports ASCII + CJK cleanly, ellipsized to fit between badge and right cover)
            float textLeft = badgeX + badgeW + 9.0F;
            float textMaxW = Math.max(24.0F, (coverX - 9.0F) - textLeft);
            String titleStr = ellipsizeHybrid(AetherisPalette.labelLg(), resolved.detailText, textMaxW);
            float tw = AetherisCustomHudExtras.measureHybrid(AetherisPalette.labelLg(), titleStr);
            float tx = textLeft + Math.max(0.0F, (textMaxW - tw) * 0.5F);
            AetherisCustomHudExtras.drawHybrid(AetherisPalette.labelLg(), tx, midY, titleStr, 0xF5F7FC, alpha);
            return;
        }

        // 3) ALL TEXT STATES (STANDBY "Jello", EFFECT "Regeneration"/"Speed II", INVENTORY "Sorting", CHEST "Looted", MOTION):
        //    Exact concentric rounded GPU swirling-smoke theme capsule + kinetic artistic font + live metric + persistent right cover!
        float inset = 4.0F;
        float badgeH = pillH - inset * 2.0F; // 30px -> R_in = 15px == R_out (19px) - inset (4px) -> EXACT CONCENTRIC CURVE!
        float badgeX = pillX + inset;
        float badgeY = pillY + inset;

        boolean hasDetail = !resolved.detailText.isEmpty();
        float badgeTextW = measureArtisticWidth(resolved.badgeText);
        float usableW = pillW - rightCoverReserve;
        float maxBadgeW = hasDetail
                ? Math.max(58.0F, usableW - inset - 12.0F - AetherisPalette.titleSm().getWidth(resolved.detailText) - 14.0F)
                : Math.max(58.0F, usableW - inset * 2.0F);
        float badgeW = hasDetail
                ? MathHelper.clamp(badgeTextW + 28.0F, 58.0F, maxBadgeW)
                : Math.max(58.0F, usableW - inset * 2.0F);

        float textFrac = MathHelper.clamp((badgeTextW + 6.0F) / Math.max(1.0F, badgeW), 0.18F, 0.90F);
        float textU0 = (1.0F - textFrac) * 0.5F;
        float textU1 = 1.0F - textU0;
        drawConcentricFlowingBadge(badgeX, badgeY, badgeW, badgeH, timeSec, alpha, textU0, 0.22F, textU1, 0.78F);

        // Dynamic kinetic artistic wordmark centered cleanly inside the concentric flowing capsule!
        float badgeCenterX = badgeX + badgeW * 0.5F;
        float badgeCenterY = badgeY + badgeH * 0.5F;
        drawDynamicArtisticText(resolved.badgeText, badgeCenterX, badgeCenterY, timeSec, alpha);

        // Right-side live metric with gentle synchronized traveling luminance pulse
        if (hasDetail) {
            float detailAreaLeft = badgeX + badgeW + 4.0F;
            float detailAreaRight = pillX + usableW - (persistentCover ? 4.0F : 10.0F);
            float detailCenterX = (detailAreaLeft + detailAreaRight) * 0.5F;
            drawDynamicMetricText(resolved.detailText, detailCenterX, midY, timeSec, alpha);
        }
        if (persistentCover) {
            drawRightConcentricCover(pillX, pillY, pillW, pillH, flipScaleX, alpha);
        }
    }

    private void drawRightConcentricCover(float pillX, float pillY, float pillW, float pillH,
                                          float flipScaleX, float alpha) {
        float inset = 4.0F;
        float coverSize = pillH - inset * 2.0F; // exact concentric R_in = R_out - 4px!
        float coverRad = coverSize * 0.5F;
        float coverX = pillX + pillW - inset - coverSize;
        float coverY = pillY + inset;
        if ((musicBannerCoverTex != null || prevMusicBannerCoverTex != null) && alpha > 0.12F && flipScaleX >= 0.22F) {
            float fadeEase = smoothstep(coverCrossfade);
            RenderUtils.beginRoundedStencil(coverX, coverY, coverSize, coverSize, coverRad);
            try {
                if (prevMusicBannerCoverTex != null && fadeEase < 0.999F) {
                    // Draw outgoing cover at full alpha underneath, then incoming cover at fadeEase * alpha on top
                    // for a mathematically seamless crossfade with zero dark dip at midpoint!
                    RenderUtils.drawImage(coverX, coverY, coverSize, coverSize, prevMusicBannerCoverTex,
                            AetherisPalette.rgba(0xFFFFFF, alpha), false);
                }
                if (musicBannerCoverTex != null && fadeEase > 0.005F) {
                    RenderUtils.drawImage(coverX, coverY, coverSize, coverSize, musicBannerCoverTex,
                            AetherisPalette.rgba(0xFFFFFF, alpha * fadeEase), false);
                }
            } finally {
                RenderUtils.endRoundedStencil();
            }
        } else {
            AetherisPalette.drawSmokePill(coverX, coverY, coverSize, coverSize, coverRad, 0, 0.90F * alpha, 3.3F);
        }
    }

    /**
     * Compact single-line frosted acrylic lyric bar nestled neatly directly underneath the Dynamic Island:
     * - Auto horizontal scroll when a single line overflows the pill width (follows active singing word on YRC,
     *   or smooth hold -> pan -> return marquee on standard LRC)
     * - Whole-row upward slide swap when advancing to a new lyric line (outgoing slides up + fades out,
     *   incoming slides up from bottom + fades in), cleanly clipped inside the pill
     * - Authentic NetEase Cloud Music word-by-word (YRC) karaoke animation: smooth luminance depth shift
     *   (muted unsung -> radiant white sung) + ultra-subtle wave upward lift (max 1.55px) that gently tugs
     *   the next upcoming word up (~0.52px) as the melody approaches it.
     */
    private void drawIslandLyricsSubRow(float centerX, float topY, String lyric,
                                        LyricsManager.LyricLine lineData, long playbackPosMs,
                                        float alpha, float dt) {
        TrueTypeFont font = AetherisPalette.labelSm();
        final float rowH = 22.0F;
        final float padX = 10.0F;
        final float noteBlockW = 14.0F;
        final float maxPillW = 328.0F;
        final float maxViewportW = maxPillW - padX * 2.0F - noteBlockW - 2.0F;

        // Detect lyric line change -> trigger whole-row upward slide swap & reset horizontal marquee
        if (!lyric.equals(activeLyricLine)) {
            if (!activeLyricLine.isEmpty()) {
                outgoingLyricLine = activeLyricLine;
                outgoingLyricData = activeLyricData;
                outgoingLyricPosMs = playbackPosMs;
                outgoingLyricScrollPx = currentLyricScrollPx;
                lyricSwapProgress = 0.0F;
            } else {
                outgoingLyricLine = "";
                outgoingLyricData = null;
                outgoingLyricScrollPx = 0.0F;
                lyricSwapProgress = 1.0F;
            }
            activeLyricLine = lyric;
            activeLyricData = lineData;
            lyricScrollElapsedSec = 0.0F;
            currentLyricScrollPx = 0.0F;
        } else {
            activeLyricData = lineData;
        }

        if (lyricSwapProgress < 1.0F) {
            lyricSwapProgress = Math.min(1.0F, lyricSwapProgress + dt / LYRIC_SWAP_DURATION_SEC);
            if (lyricSwapProgress >= 1.0F) {
                outgoingLyricLine = "";
                outgoingLyricData = null;
            }
        }

        boolean hasWords = activeLyricData != null && activeLyricData.hasWordTimings();
        float fullTextW = hasWords
                ? measureWordLineWidth(font, activeLyricData)
                : AetherisCustomHudExtras.measureHybrid(font, activeLyricLine);
        float visibleTextW = Math.min(fullTextW, maxViewportW);
        float targetW = MathHelper.clamp((float) Math.ceil(padX * 2.0F + noteBlockW + visibleTextW + 2.0F), 86.0F, maxPillW);
        animatedLyricW = AetherisPalette.approach(animatedLyricW, targetW, 18.0F, dt);

        float rowW = Math.round(animatedLyricW);
        float rx = Math.round(centerX - rowW * 0.5F);
        float ry = Math.round(topY - (1.0F - alpha) * 4.0F);
        float midY = Math.round(ry + rowH * 0.5F) + 0.5F;

        // Compute smooth auto horizontal scroll offset whenever the line overflows the inner text viewport
        float currentViewportW = Math.max(24.0F, rowW - padX * 2.0F - noteBlockW - 2.0F);
        float overflow = Math.max(0.0F, fullTextW - currentViewportW);
        if (overflow > 2.0F) {
            float maxTravel = overflow + 6.0F;
            if (hasWords) {
                // On word-by-word YRC lyrics, smoothly follow the active singing word across the pill!
                float activeWordCenterX = computeActiveWordCenterX(font, activeLyricData, playbackPosMs);
                float desiredScroll = MathHelper.clamp(activeWordCenterX - currentViewportW * 0.44F, 0.0F, maxTravel);
                currentLyricScrollPx = AetherisPalette.approach(currentLyricScrollPx, desiredScroll, 7.5F, dt);
            } else {
                lyricScrollElapsedSec += dt;
                float holdStartSec = 0.75F;
                float panSec = MathHelper.clamp(maxTravel / 42.0F, 1.25F, 5.20F);
                float holdEndSec = 0.85F;
                float returnSec = 0.75F;
                float cycleSec = holdStartSec + panSec + holdEndSec + returnSec;
                float tCycle = lyricScrollElapsedSec % cycleSec;
                if (tCycle < holdStartSec) {
                    currentLyricScrollPx = 0.0F;
                } else if (tCycle < holdStartSec + panSec) {
                    float u = (tCycle - holdStartSec) / panSec;
                    float ease = 0.5F - 0.5F * (float) Math.cos(u * Math.PI);
                    currentLyricScrollPx = maxTravel * ease;
                } else if (tCycle < holdStartSec + panSec + holdEndSec) {
                    currentLyricScrollPx = maxTravel;
                } else {
                    float u = (tCycle - holdStartSec - panSec - holdEndSec) / returnSec;
                    float ease = 0.5F - 0.5F * (float) Math.cos(u * Math.PI);
                    currentLyricScrollPx = maxTravel * (1.0F - ease);
                }
            }
        } else {
            lyricScrollElapsedSec = 0.0F;
            currentLyricScrollPx = 0.0F;
        }

        AetherisPalette.drawAcrylicPanel(rx, ry, rowW, rowH, rowH * 0.5F,
                VisualThemeModule.hudBgRgb(), VisualThemeModule.hudBgAlphaFactor() * 0.92F * alpha,
                0, 0.0F, 0.0F, 0.24F * alpha, true);

        // Outer vertical+horizontal pill clip so upward line swap enters cleanly from bottom & exits out top
        ScissorUtils.startScissorRect(rx + 4.0F, ry + 1.0F, Math.max(1.0F, rowW - 8.0F), rowH - 2.0F);
        try {
            boolean swapping = lyricSwapProgress < 0.999F && !outgoingLyricLine.isEmpty();
            float swapEase = 1.0F - (float) Math.pow(1.0F - lyricSwapProgress, 3.0);

            if (swapping) {
                float outY = midY - swapEase * 14.0F;
                float outAlpha = alpha * MathHelper.clamp(1.0F - lyricSwapProgress * 1.35F, 0.0F, 1.0F);
                if (outAlpha > 0.015F) {
                    drawSingleLyricLineContent(font, outgoingLyricLine, outgoingLyricData, outgoingLyricPosMs,
                            rx, ry, rowW, rowH, padX, noteBlockW, outY, outgoingLyricScrollPx, outAlpha, false);
                }
            }

            float inY = swapping ? (midY + (1.0F - swapEase) * 14.0F) : midY;
            float inAlpha = swapping
                    ? alpha * MathHelper.clamp(lyricSwapProgress * 1.25F, 0.0F, 1.0F)
                    : alpha;
            if (inAlpha > 0.015F) {
                drawSingleLyricLineContent(font, activeLyricLine, activeLyricData, playbackPosMs,
                        rx, ry, rowW, rowH, padX, noteBlockW, inY, currentLyricScrollPx, inAlpha, true);
            }
        } finally {
            ScissorUtils.restoreScissor();
        }
    }

    private float measureWordLineWidth(TrueTypeFont font, LyricsManager.LyricLine line) {
        float w = 0.0F;
        for (LyricsManager.LyricWord word : line.words) {
            w += AetherisCustomHudExtras.measureHybrid(font, word.text);
        }
        return w;
    }

    private float computeActiveWordCenterX(TrueTypeFont font, LyricsManager.LyricLine line, long posMs) {
        float cx = 0.0F;
        for (LyricsManager.LyricWord word : line.words) {
            float ww = AetherisCustomHudExtras.measureHybrid(font, word.text);
            long dur = Math.max(85L, word.durationMs);
            if (posMs < word.startMs) {
                return cx;
            }
            if (posMs <= word.startMs + dur) {
                float p = MathHelper.clamp((float) (posMs - word.startMs) / (float) dur, 0.0F, 1.0F);
                return cx + ww * p;
            }
            cx += ww;
        }
        return cx;
    }

    private void drawSingleLyricLineContent(TrueTypeFont font, String text,
                                            LyricsManager.LyricLine lineData, long posMs,
                                            float rx, float ry, float rowW, float rowH,
                                            float padX, float noteBlockW, float lineMidY,
                                            float scrollPx, float lineAlpha, boolean trackMetrics) {
        boolean hasWords = lineData != null && lineData.hasWordTimings();
        float fullW = hasWords
                ? measureWordLineWidth(font, lineData)
                : AetherisCustomHudExtras.measureHybrid(font, text);
        float viewportW = Math.max(24.0F, rowW - padX * 2.0F - noteBlockW - 2.0F);
        boolean overflows = fullW > viewportW + 1.5F;

        float startX = overflows
                ? Math.round(rx + padX)
                : Math.round(rx + (rowW - (noteBlockW + fullW)) * 0.5F);

        AetherisCustomHudExtras.drawMiniMusicNote(startX + 4.5F, lineMidY,
                AetherisPalette.rgba(AetherisPalette.primary(), 0.96F * lineAlpha));

        float textViewportX = startX + noteBlockW;
        if (overflows) {
            ScissorUtils.startScissorRect(textViewportX, ry + 1.0F, viewportW, rowH - 2.0F);
            try {
                if (hasWords) {
                    drawWordByWordLyric(font, lineData, posMs, textViewportX - scrollPx, lineMidY, lineAlpha, trackMetrics);
                } else {
                    AetherisCustomHudExtras.drawHybrid(font, textViewportX - scrollPx, lineMidY, text, 0xF5F7FC, lineAlpha);
                }
            } finally {
                ScissorUtils.restoreScissor();
            }
        } else {
            if (hasWords) {
                drawWordByWordLyric(font, lineData, posMs, textViewportX, lineMidY, lineAlpha, trackMetrics);
            } else {
                AetherisCustomHudExtras.drawHybrid(font, textViewportX, lineMidY, text, 0xF5F7FC, lineAlpha);
            }
        }
    }

    /**
     * Renders NetEase Cloud Music word-by-word (YRC) lyrics with:
     * 1) Smooth color & luminance depth transition (muted translucent slate -> luminous bright white as sung)
     * 2) Ultra-subtle upward wave lift (max 1.55px) that gently tugs the next word up (~0.52px) in lock-step
     *    before handing off seamlessly into the next word's own lift!
     */
    private void drawWordByWordLyric(TrueTypeFont font, LyricsManager.LyricLine line, long posMs,
                                     float startX, float baseMidY, float lineAlpha, boolean trackMetrics) {
        List<LyricsManager.LyricWord> words = line.words;
        int n = words.size();
        if (n == 0) return;

        float cx = startX;
        float maxActiveLift = 0.0F;
        float maxNextTug = 0.0F;
        int unsungRgb = 0xAEB8CA;
        int sungRgb = 0xFFFFFF;

        for (int i = 0; i < n; i++) {
            LyricsManager.LyricWord w = words.get(i);
            long dur = Math.max(85L, w.durationMs);
            float ownP = MathHelper.clamp((float) (posMs - w.startMs) / (float) dur, 0.0F, 1.0F);
            float prevP = 0.0F;
            if (i > 0) {
                LyricsManager.LyricWord prev = words.get(i - 1);
                prevP = MathHelper.clamp((float) (posMs - prev.startMs) / (float) Math.max(85L, prev.durationMs), 0.0F, 1.0F);
            }

            // Linked subtle upward wave lift (capped at 1.55px so movement always stays refined & minimal!)
            float liftPx;
            float tug = (i > 0 && prevP > 0.15F) ? smoothstep((prevP - 0.15F) / 0.85F) : 0.0F;
            if (posMs < w.startMs) {
                // Gently tugged upward by the preceding word as the melody approaches this word (~0.52px max)
                liftPx = 0.52F * tug;
                if (tug > 0.01F) maxNextTug = Math.max(maxNextTug, liftPx);
            } else if (posMs <= w.startMs + dur) {
                // Seamless handoff from 0.52px pre-tug -> 1.55px gentle crest -> 1.10px warm release
                float entryBase = (i > 0) ? 0.52F : 0.0F;
                if (ownP < 0.52F) {
                    liftPx = MathHelper.lerp(smoothstep(ownP / 0.52F), entryBase, 1.55F);
                } else {
                    liftPx = MathHelper.lerp(smoothstep((ownP - 0.52F) / 0.48F), 1.55F, 1.10F);
                }
                maxActiveLift = Math.max(maxActiveLift, liftPx);
            } else {
                // Softly settle from 1.10px down to a subtle 0.32px sung elevation over 420ms
                float afterT = MathHelper.clamp((float) (posMs - (w.startMs + dur)) / 420.0F, 0.0F, 1.0F);
                liftPx = MathHelper.lerp(smoothstep(afterT), 1.10F, 0.32F);
            }

            // Smooth luminance & color depth shift (dim/shallow unsung -> vivid bright sung)
            float lit;
            if (posMs < w.startMs) {
                lit = 0.14F * tug; // Next word subtly catches light as it rises slightly with the current word
            } else if (posMs <= w.startMs + dur) {
                lit = 0.14F + 0.86F * smoothstep(ownP);
            } else {
                lit = 1.0F;
            }
            int wordRgb = AetherisPalette.lerpRgba(unsungRgb, sungRgb, lit, 1.0F) & 0x00FFFFFF;
            float wordAlpha = lineAlpha * MathHelper.lerp(lit, 0.46F, 1.00F);

            float drawnW = AetherisCustomHudExtras.drawHybridSmoothY(font, cx, baseMidY - liftPx, w.text, wordRgb, wordAlpha);
            cx += drawnW;
        }

        if (trackMetrics) {
            lastActiveWordLiftPx = maxActiveLift;
            lastNextWordTugPx = maxNextTug;
        }
    }

    /**
     * Draws a mathematically concentric inner rounded pill (R_in = badgeH / 2 = R_out - 4px)
     * powered by our real-time GPU domain-warped FBM swirling smoke shader (OpenGL 3.3 Core mode == 3):
     * - Deep dark-tinted theme crevices, lush curling Morandi smoke plumes, and luminous gossamer mist wisps
     * - Soft periodic glass sheen sweep + silky anti-aliased feathered edge (zero corner jaggies!)
     */
    private void drawConcentricFlowingBadge(float x, float y, float w, float h, float timeSec, float alpha) {
        drawConcentricFlowingBadge(x, y, w, h, timeSec, alpha, 0.14F, 0.22F, 0.86F, 0.78F);
    }

    private void drawConcentricFlowingBadge(float x, float y, float w, float h, float timeSec, float alpha,
                                            float textU0, float textV0, float textU1, float textV1) {
        if (w <= 4.0F || h <= 4.0F || alpha <= 0.015F) return;
        float r = h * 0.5F;

        int segs = 24;
        int totalPts = (segs + 1) * 4;
        float[] px = new float[totalPts];
        float[] py = new float[totalPts];
        float[] nx = new float[totalPts];
        float[] ny = new float[totalPts];
        buildStadiumPerimeter(x, y, w, h, r, segs, px, py, nx, ny);

        // Exact Passion-Fruit analogous 3-stop optical liquid-smoke curve (deep slate-theme -> luminous mid -> radiant pastel-white crest!)
        int iconRgb = rgbFloatsToArgb(glowRgb, 1.0F) & 0x00FFFFFF;
        int themeHarm = AetherisPalette.lerpRgba(AetherisPalette.primary(), iconRgb, 0.45F, 1.0F) & 0x00FFFFFF;
        float[] hsb = java.awt.Color.RGBtoHSB((themeHarm >> 16) & 0xFF, (themeHarm >> 8) & 0xFF, themeHarm & 0xFF, badgeHsbBuf);
        float h0 = hsb[0];
        float satMul = VisualThemeModule.smokeSaturationFactor();
        float spdMul = VisualThemeModule.smokeSpeedFactor();
        int smokeDark = java.awt.Color.HSBtoRGB((h0 + 0.025F) % 1.0F, MathHelper.clamp(0.64F * satMul, 0.0F, 1.0F), 0.45F) & 0x00FFFFFF;
        int smokeMid = java.awt.Color.HSBtoRGB(h0, MathHelper.clamp(0.50F * satMul, 0.0F, 1.0F), 0.84F) & 0x00FFFFFF;
        int palSec = AetherisPalette.primaryContainer();
        java.awt.Color.RGBtoHSB((palSec >> 16) & 0xFF, (palSec >> 8) & 0xFF, palSec & 0xFF, badgeHsbBuf);
        int smokeLight = java.awt.Color.HSBtoRGB(badgeHsbBuf[0], MathHelper.clamp(0.24F * satMul, 0.0F, 0.78F), 0.96F) & 0x00FFFFFF;

        // When Jello Next Monet is enabled, blend the live album-art NG Monet 3-stop smoke palette into the Dynamic Island
        // while still honoring the user's Smoke Saturation multiplier!
        if (io.github.sst.remake.module.impl.render.MonetModule.isNgMonetActive()) {
            int[] mStops = io.github.sst.remake.module.impl.render.MonetModule.ngSmokeStops(satMul);
            if (mStops != null) {
                float mw = io.github.sst.remake.module.impl.render.MonetModule.ngBlendAmount();
                smokeDark = io.github.sst.remake.util.monet.NgMonetPalette.lerpRgb(smokeDark, mStops[0], mw);
                smokeMid = io.github.sst.remake.util.monet.NgMonetPalette.lerpRgb(smokeMid, mStops[1], mw);
                smokeLight = io.github.sst.remake.util.monet.NgMonetPalette.lerpRgb(smokeLight, mStops[2], mw);
            }
        }
        // Modulate the live system secondary crest with user's Smoke Highlight lightness/neutrality
        // (preserving the dynamic Monet/Palette secondary hue so track switches always shift the secondary color!)
        smokeLight = VisualThemeModule.resolveFluidSecondaryRgb(smokeLight);

        float inset = 0.80F;
        if (w > inset * 3.0F && h > inset * 3.0F) {
            RenderUtils.beginRoundedStencil(x + inset, y + inset, w - inset * 2.0F, h - inset * 2.0F, Math.max(1.0F, r - inset));
            try {
                // Real-time GPU procedural fluid shader with text-safe highlight moderation inside letter bounds!
                CoreRenderer.drawSmokeQuad(x, y, w, h, smokeDark, smokeMid, smokeLight, 0.94F * alpha, timeSec * spdMul, 0.85F,
                        textU0, textV0, textU1, textV1);

                // Subtle periodic diagonal glass sheen gliding across the smoke capsule every ~3.4s
                float sweepCycle = (timeSec * 0.30F) % 1.0F;
                if (sweepCycle < 0.50F) {
                    float st = sweepCycle / 0.50F;
                    float sweepX = x - 18.0F + (w + 36.0F) * st;
                    float sheenA = (float) Math.sin(st * Math.PI) * 0.16F * alpha;
                    StateManager.enableBlend();
                    StateManager.defaultBlendFunc();
                    StateManager.disableTexture();
                    StateManager.begin(GL11.GL_QUADS);
                    StateManager.color4f(1.0F, 1.0F, 1.0F, 0.0F);
                    StateManager.vertex2f(sweepX - 10.0F, y);
                    StateManager.vertex2f(sweepX - 18.0F, y + h);
                    StateManager.color4f(1.0F, 1.0F, 1.0F, sheenA);
                    StateManager.vertex2f(sweepX - 3.0F, y + h);
                    StateManager.vertex2f(sweepX + 5.0F, y);

                    StateManager.color4f(1.0F, 1.0F, 1.0F, sheenA);
                    StateManager.vertex2f(sweepX + 5.0F, y);
                    StateManager.vertex2f(sweepX - 3.0F, y + h);
                    StateManager.color4f(1.0F, 1.0F, 1.0F, 0.0F);
                    StateManager.vertex2f(sweepX + 8.0F, y + h);
                    StateManager.vertex2f(sweepX + 16.0F, y);
                    StateManager.end();
                    StateManager.enableTexture();
                    StateManager.disableBlend();
                }
            } finally {
                RenderUtils.endRoundedStencil();
            }
        }

        // Silky anti-aliased outer edge feather + delicate top-lip glass specular rim on the concentric smoke badge!
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();
        float br = ((smokeMid >> 16) & 0xFF) / 255.0F;
        float bg = ((smokeMid >> 8) & 0xFF) / 255.0F;
        float bb = (smokeMid & 0xFF) / 255.0F;
        StateManager.begin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= totalPts; i++) {
            int k = i % totalPts;
            float up = MathHelper.clamp(-ny[k], 0.0F, 1.0F);
            float rimA = (0.14F + 0.22F * up * up) * alpha;
            float rr = MathHelper.lerp(up * 0.65F, br, 1.0F);
            float rg = MathHelper.lerp(up * 0.65F, bg, 1.0F);
            float rb = MathHelper.lerp(up * 0.65F, bb, 1.0F);
            StateManager.color4f(rr, rg, rb, rimA);
            StateManager.vertex2f(px[k] - nx[k] * 0.35F, py[k] - ny[k] * 0.35F);
            StateManager.color4f(rr, rg, rb, 0.0F);
            StateManager.vertex2f(px[k] + nx[k] * 0.80F, py[k] + ny[k] * 0.80F);
        }
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static float measureArtisticWidth(String text) {
        if (text == null || text.isEmpty()) return 0.0F;
        TrueTypeFont font = AetherisPalette.islandArt();
        float total = 0.0F;
        for (int i = 0; i < text.length(); i++) {
            total += font.getWidth(String.valueOf(text.charAt(i)));
        }
        return total;
    }

    /**
     * Renders kinetic artistic typography (Yeseva One) character-by-character inside the concentric capsule:
     * - Gentle harmonic living wave per glyph + staggered elastic flip-in settle
     * - Soft dark depth shadow for crisp legibility on every Morandi theme palette
     * - Traveling luminous specular sheen sweeping cleanly letter-by-letter across the word!
     */
    private void drawDynamicArtisticText(String text, float centerX, float centerY, float timeSec, float alpha) {
        if (text == null || text.isEmpty() || alpha <= 0.02F) return;
        TrueTypeFont font = AetherisPalette.islandArt();
        int len = text.length();
        float[] charW = new float[len];
        float totalW = 0.0F;
        for (int i = 0; i < len; i++) {
            charW[i] = font.getWidth(String.valueOf(text.charAt(i)));
            totalW += charW[i];
        }

        // Flip-in kinetic cascade settle (0 when at rest, staggered elastic spring while landing)
        float settleEnergy = (morphProgress < 0.99F && morphProgress >= MORPH_SWAP_T)
                ? (1.0F - AetherisPalette.fluentEase((morphProgress - MORPH_SWAP_T) / (1.0F - MORPH_SWAP_T)))
                : 0.0F;

        // Traveling luminous gleam cursor sweeping cleanly left-to-right across the artistic word
        float gleamPos = ((timeSec * 0.62F) % 1.55F) * (len + 3.0F) - 1.5F;
        int tintRgb = AetherisPalette.lerpRgba(AetherisPalette.primary(), rgbFloatsToArgb(glowRgb, 1.0F) & 0x00FFFFFF, 0.55F, 1.0F) & 0x00FFFFFF;
        int silkTint = AetherisPalette.lerpRgba(0xDCE4F2, tintRgb, 0.34F, 1.0F) & 0x00FFFFFF;
        float curX = centerX - totalW * 0.5F;

        for (int i = 0; i < len; i++) {
            String ch = String.valueOf(text.charAt(i));
            float gx = curX + charW[i] * 0.5F;
            curX += charW[i];
            if (ch.equals(" ")) continue;

            // Staggered spring settle on flip-in; razor-sharp stable baseline at rest with living color & gleam flow
            float cascadeY = settleEnergy * (3.2F + (i % 3) * 1.1F);
            float gy = centerY - 0.5F + cascadeY;

            float dist = Math.abs(i - gleamPos);
            float gleam = (float) Math.exp(-dist * dist * 0.50);
            float harmonic = 0.5F + 0.5F * (float) Math.sin(timeSec * 2.8F - i * 0.62F);

            // Soft theme-dark depth backing for high contrast on every flowing capsule hue
            RenderUtils.drawString(font, gx, gy + 1.0F, ch,
                    AetherisPalette.rgba(0x090B10, 0.60F * alpha),
                    FontAlignment.CENTER, FontAlignment.CENTER);

            // Dynamic living ink: gentle Morandi silk wave across characters + radiant pearl-white gleam crest!
            int baseInk = AetherisPalette.lerpRgba(silkTint, 0xF4F7FC, harmonic, 1.0F) & 0x00FFFFFF;
            int glyphColor = AetherisPalette.lerpRgba(baseInk, 0xFFFFFF, gleam, (0.94F + 0.06F * gleam) * alpha);
            RenderUtils.drawString(font, gx, gy, ch, glyphColor,
                    FontAlignment.CENTER, FontAlignment.CENTER);

            // Soft luminous specular bloom as the traveling light wave crests over each letter
            if (gleam > 0.30F) {
                int crestRgb = AetherisPalette.lerpRgba(tintRgb, 0xFFFFFF, 0.68F, 1.0F) & 0x00FFFFFF;
                drawRadialGlow(gx, gy, 9.5F, 9.5F,
                        ((crestRgb >> 16) & 0xFF) / 255.0F,
                        ((crestRgb >> 8) & 0xFF) / 255.0F,
                        (crestRgb & 0xFF) / 255.0F,
                        0.24F * gleam * alpha);
            }
        }
    }

    /** Renders the live secondary metric (fps / ping / timer / percentage) with subtle synchronized shimmer. */
    private void drawDynamicMetricText(String text, float centerX, float midY, float timeSec, float alpha) {
        if (text == null || text.isEmpty() || alpha <= 0.02F) return;
        TrueTypeFont font = AetherisPalette.titleSm();
        float pulse = 0.5F + 0.5F * (float) Math.sin(timeSec * 2.2F - 1.2F);
        int col = AetherisPalette.lerpRgba(0xDFE5F0, 0xF8FAFF, pulse, 0.95F * alpha);
        RenderUtils.drawString(font, centerX, midY, text, col, FontAlignment.CENTER, FontAlignment.CENTER);
    }

    /**
     * Renders the Google Figure 2 translucent obsidian smoked-glass stadium pill with ZERO jagged corners:
     * 1) Inset 24-seg blur stencil (hidden 1.25px inside the AA rim so binary stencil never causes jaggies!).
     * 2) 112-vertex anti-aliased dark obsidian smoked-glass body + 1.35px feathered outer AA skirt.
     * 3) Soft focused refracted icon-color light pool inside upper-center glass beneath the perched icon.
     * 4) Whisper-thin anti-aliased 1.25px translucent glass rim around the entire stadium whose TOP curve
     *    directly beneath the perched icon is gently dyed & illuminated by the icon's real colors!
     */
    private void drawFigure2GlassPill(float x, float y, float w, float h, float centerX,
                                      float breath, float morphFlash, boolean showBottomBar, float alpha) {
        float radius = h * 0.5F;

        VisualThemeModule.drawAlignedShadow(x, y + 1.5F, w, h, radius, 0.58F * alpha);

        int segsPerCorner = 28;
        int totalPts = (segsPerCorner + 1) * 4;
        float[] px = new float[totalPts];
        float[] py = new float[totalPts];
        float[] nx = new float[totalPts];
        float[] ny = new float[totalPts];
        buildStadiumPerimeter(x, y, w, h, radius, segsPerCorner, px, py, nx, ny);

        // Pass 1: Single-pass analytical SDF AA frosted blur (zero binary stencil!)
        if (w > 4.0F && h > 4.0F && Client.INSTANCE.configManager.hqBlur) {
            CoreRenderer.drawAcrylicGlassSDF(x, y, w, h, radius, 0x0A0C10, 0.0F, alpha, 0, 0.0F, true);
        }

        // Pass 2: Silky anti-aliased dark obsidian smoked-glass body (drawn OUTSIDE stencil with 1.35px AA feather!)
        drawAntiAliasedSmokedGlassBody(x, y, w, h, px, py, nx, ny, alpha);

        // Pass 3: Focused refracted icon light pool & subtle recessed progress bar inside the glass
        float inset = 1.25F;
        if (w > inset * 2.5F && h > inset * 2.5F) {
            RenderUtils.beginRoundedStencil(x + inset, y + inset, w - inset * 2.0F, h - inset * 2.0F,
                    Math.max(1.0F, radius - inset));
            try {
                drawRadialGlow(centerX, y + 3.5F, Math.min(w * 0.42F, 64.0F) + morphFlash * 16.0F, h * 0.72F,
                        glowRgb[0], glowRgb[1], glowRgb[2], (0.28F * breath + 0.24F * morphFlash) * alpha);

                drawRadialGlow(centerX, y + 0.5F, Math.min(w * 0.36F, 52.0F), 7.5F,
                        MathHelper.lerp(0.45F, glowRgb[0], 1.0F),
                        MathHelper.lerp(0.45F, glowRgb[1], 1.0F),
                        MathHelper.lerp(0.45F, glowRgb[2], 1.0F),
                        (0.24F * breath + 0.20F * morphFlash) * alpha);
            } finally {
                RenderUtils.endRoundedStencil();
            }
        }

        // Pass 4: Google Figure 2 whisper-thin anti-aliased translucent glass rim, gently dyed on top by perched icon!
        drawIconDyedGlassRim(x, y, w, h, centerX, px, py, nx, ny, breath, morphFlash, alpha);
    }

    private static void buildStadiumPerimeter(float x, float y, float w, float h, float r, int segs,
                                              float[] px, float[] py, float[] nx, float[] ny) {
        float[][] corners = {
                {x + w - r, y + r, -90.0F, 0.0F},
                {x + w - r, y + h - r, 0.0F, 90.0F},
                {x + r, y + h - r, 90.0F, 180.0F},
                {x + r, y + r, 180.0F, 270.0F}
        };
        int idx = 0;
        for (float[] c : corners) {
            float cx = c[0];
            float cy = c[1];
            float start = c[2];
            float end = c[3];
            for (int i = 0; i <= segs; i++) {
                double rad = Math.toRadians(start + (end - start) * ((double) i / segs));
                float cos = (float) Math.cos(rad);
                float sin = (float) Math.sin(rad);
                px[idx] = cx + cos * r;
                py[idx] = cy + sin * r;
                nx[idx] = cos;
                ny[idx] = sin;
                idx++;
            }
        }
    }

    private static void drawAntiAliasedSmokedGlassBody(float x, float y, float w, float h,
                                                       float[] px, float[] py, float[] nx, float[] ny,
                                                       float alpha) {
        int n = px.length;
        float cx = x + w * 0.5F;
        float cy = y + h * 0.5F;

        // Unified HUD BG Color & Alpha driven live by VisualThemeModule (Theme -> HUD BG Color / HUD BG Alpha)
        int bgRgb = VisualThemeModule.hudBgRgb();
        float bgAlpha = VisualThemeModule.hudBgAlphaFactor();
        float baseR = ((bgRgb >> 16) & 0xFF) / 255.0F;
        float baseG = ((bgRgb >> 8) & 0xFF) / 255.0F;
        float baseB = (bgRgb & 0xFF) / 255.0F;
        float topR = Math.min(1.0F, baseR * 1.18F + 0.015F);
        float topG = Math.min(1.0F, baseG * 1.18F + 0.015F);
        float topB = Math.min(1.0F, baseB * 1.18F + 0.015F);
        float topA = MathHelper.clamp(bgAlpha * 0.94F, 0.04F, 0.96F) * alpha;
        float botR = baseR * 0.68F;
        float botG = baseG * 0.68F;
        float botB = baseB * 0.68F;
        float botA = MathHelper.clamp(bgAlpha * 1.14F, 0.06F, 0.98F) * alpha;
        float midR = (topR + botR) * 0.5F;
        float midG = (topG + botG) * 0.5F;
        float midB = (topB + botB) * 0.5F;
        float midA = (topA + botA) * 0.5F;

        float innerOff = -0.45F;
        float outerOff = 0.90F;

        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();

        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        StateManager.color4f(midR, midG, midB, midA);
        StateManager.vertex2f(cx, cy);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            float vx = px[k] + nx[k] * innerOff;
            float vy = py[k] + ny[k] * innerOff;
            float vT = MathHelper.clamp((vy - y) / Math.max(1.0F, h), 0.0F, 1.0F);
            StateManager.color4f(
                    MathHelper.lerp(vT, topR, botR),
                    MathHelper.lerp(vT, topG, botG),
                    MathHelper.lerp(vT, topB, botB),
                    MathHelper.lerp(vT, topA, botA));
            StateManager.vertex2f(vx, vy);
        }
        StateManager.end();

        StateManager.begin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            float ix = px[k] + nx[k] * innerOff;
            float iy = py[k] + ny[k] * innerOff;
            float ox = px[k] + nx[k] * outerOff;
            float oy = py[k] + ny[k] * outerOff;
            float vT = MathHelper.clamp((iy - y) / Math.max(1.0F, h), 0.0F, 1.0F);
            float r = MathHelper.lerp(vT, topR, botR);
            float g = MathHelper.lerp(vT, topG, botG);
            float b = MathHelper.lerp(vT, topB, botB);
            float a = MathHelper.lerp(vT, topA, botA);
            StateManager.color4f(r, g, b, a);
            StateManager.vertex2f(ix, iy);
            StateManager.color4f(r, g, b, 0.0F);
            StateManager.vertex2f(ox, oy);
        }
        StateManager.end();

        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void drawIconDyedGlassRim(float x, float y, float w, float h, float centerX,
                                      float[] px, float[] py, float[] nx, float[] ny,
                                      float breath, float morphFlash, float alpha) {
        int n = px.length;
        float[] rimR = new float[n];
        float[] rimG = new float[n];
        float[] rimB = new float[n];
        float[] rimA = new float[n];

        float baseR = 0.78F, baseG = 0.82F, baseB = 0.90F;
        float dyeR = MathHelper.lerp(0.32F, glowRgb[0], 1.0F);
        float dyeG = MathHelper.lerp(0.32F, glowRgb[1], 1.0F);
        float dyeB = MathHelper.lerp(0.32F, glowRgb[2], 1.0F);
        float halfSpan = Math.max(22.0F, w * 0.44F);

        for (int i = 0; i < n; i++) {
            float upFactor = MathHelper.clamp(-ny[i], 0.0F, 1.0F);
            float topMask = (float) Math.pow(upFactor, 1.15);
            float dx = (px[i] - centerX) / halfSpan;
            float iconDye = topMask * (float) Math.exp(-dx * dx * 1.45F);
            float botSubtle = MathHelper.clamp(ny[i], 0.0F, 1.0F) * 0.03F;

            rimR[i] = MathHelper.lerp(iconDye, baseR, dyeR);
            rimG[i] = MathHelper.lerp(iconDye, baseG, dyeG);
            rimB[i] = MathHelper.lerp(iconDye, baseB, dyeB);
            rimA[i] = MathHelper.clamp(
                    (0.115F + botSubtle + iconDye * (0.40F * breath + 0.24F * morphFlash)) * alpha,
                    0.0F, 0.82F);
        }

        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();

        StateManager.begin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            StateManager.color4f(rimR[k], rimG[k], rimB[k], rimA[k]);
            StateManager.vertex2f(px[k], py[k]);
            StateManager.color4f(rimR[k], rimG[k], rimB[k], 0.0F);
            StateManager.vertex2f(px[k] + nx[k] * 0.85F, py[k] + ny[k] * 0.85F);
        }
        StateManager.end();

        StateManager.begin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            StateManager.color4f(rimR[k], rimG[k], rimB[k], 0.0F);
            StateManager.vertex2f(px[k] - nx[k] * 1.15F, py[k] - ny[k] * 1.15F);
            StateManager.color4f(rimR[k], rimG[k], rimB[k], rimA[k]);
            StateManager.vertex2f(px[k], py[k]);
        }
        StateManager.end();

        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void drawMorphingAnimatedIcon(AnimatedGifIcon gif, Texture tex, float centerX, float pillY,
                                          FlipPose pose, float iconAlpha) {
        boolean isWideBand = gif.width > gif.height * 1.85F;
        float maxW = isWideBand ? 126.0F : 64.0F;
        float maxH = isWideBand ? 52.0F : 60.0F;
        float sc = Math.min(maxW / gif.width, maxH / gif.height);
        float drawW = gif.width * sc;
        float drawH = gif.height * sc;

        float iconCenterX = centerX;
        // Ground character feet cleanly ON the flat dark top deck of the island!
        float iconCenterY = pillY - drawH * 0.5F + 6.5F + pose.iconLiftY;

        if (pose.morphFlash > 0.02F) {
            drawRadialGlow(iconCenterX, iconCenterY, 34.0F + pose.morphFlash * 16.0F, 34.0F + pose.morphFlash * 16.0F,
                    MathHelper.lerp(0.45F, glowRgb[0], 1.0F),
                    MathHelper.lerp(0.45F, glowRgb[1], 1.0F),
                    MathHelper.lerp(0.45F, glowRgb[2], 1.0F),
                    0.46F * pose.morphFlash * iconAlpha);
        }

        drawPerspective3DTexture(tex, iconCenterX, iconCenterY, drawW, drawH,
                pose.yawDeg, pose.iconRollDeg, pose.iconScaleX, pose.iconScaleY, iconAlpha);
    }

    private static void drawPerspective3DTexture(Texture texture, float cx, float cy, float w, float h,
                                                 float yawDeg, float rollDeg, float scaleX, float scaleY, float alpha) {
        if (texture == null || alpha <= 0.01F) return;

        float hw = w * 0.5F;
        float hh = h * 0.5F;
        double yawRad = Math.toRadians(yawDeg);
        double rollRad = Math.toRadians(rollDeg);
        float cosY = (float) Math.cos(yawRad);
        float sinY = (float) Math.sin(yawRad);
        float cosR = (float) Math.cos(rollRad);
        float sinR = (float) Math.sin(rollRad);
        float focal = 210.0F;

        float[][] corners = {{-hw, -hh}, {-hw, hh}, {hw, hh}, {hw, -hh}};
        float[] px = new float[4];
        float[] py = new float[4];

        for (int i = 0; i < 4; i++) {
            float sx = corners[i][0] * scaleX;
            float sy = corners[i][1] * scaleY;
            float rx = sx * cosR - sy * sinR;
            float ry = sx * sinR + sy * cosR;
            float x3 = rx * cosY;
            float z3 = rx * sinY;
            float persp = focal / Math.max(40.0F, focal - z3);
            px[i] = cx + x3 * persp;
            py[i] = cy + ry * persp;
        }

        float uMax = (float) texture.getImageWidth() / (float) texture.getTextureWidth();
        float vMax = (float) texture.getImageHeight() / (float) texture.getTextureHeight();

        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.enable(GL11.GL_TEXTURE_2D);
        texture.bind();
        StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        StateManager.texParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        StateManager.color4f(1.0F, 1.0F, 1.0F, MathHelper.clamp(alpha, 0.0F, 1.0F));

        StateManager.begin(GL11.GL_QUADS);
        StateManager.texCoord2f(0.0F, 0.0F);
        StateManager.vertex2f(px[0], py[0]);
        StateManager.texCoord2f(0.0F, vMax);
        StateManager.vertex2f(px[1], py[1]);
        StateManager.texCoord2f(uMax, vMax);
        StateManager.vertex2f(px[2], py[2]);
        StateManager.texCoord2f(uMax, 0.0F);
        StateManager.vertex2f(px[3], py[3]);
        StateManager.end();

        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        StateManager.disableBlend();
    }

    private static void drawRadialGlow(float cx, float cy, float rx, float ry,
                                       float r, float g, float b, float peakAlpha) {
        if (peakAlpha <= 0.004F || rx <= 1.0F || ry <= 1.0F) return;
        int segs = 32;
        StateManager.enableBlend();
        StateManager.defaultBlendFunc();
        StateManager.disableTexture();

        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        StateManager.color4f(r, g, b, MathHelper.clamp(peakAlpha, 0.0F, 1.0F));
        StateManager.vertex2f(cx, cy);
        StateManager.color4f(r, g, b, 0.0F);
        for (int i = 0; i <= segs; i++) {
            double ang = (Math.PI * 2.0 * i) / segs;
            StateManager.vertex2f(cx + (float) Math.cos(ang) * rx, cy + (float) Math.sin(ang) * ry);
        }
        StateManager.end();

        StateManager.enableTexture();
        StateManager.disableBlend();
        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    // -------------------------------------------------------------------------
    // Player Status Effect Acquisition Tracker (Triggers 2.0s Dynamic Island Alert)
    // -------------------------------------------------------------------------
    private void pollPlayerStatusEffects() {
        if (client.player == null || client.world == null) {
            trackedEffects.clear();
            return;
        }
        Set<RegistryEntry<StatusEffect>> currentTypes = new HashSet<>();
        StatusEffectInstance newlyAcquired = null;

        for (StatusEffectInstance inst : client.player.getStatusEffects()) {
            RegistryEntry<StatusEffect> type = inst.getEffectType();
            currentTypes.add(type);
            int amp = inst.getAmplifier();
            int dur = inst.isInfinite() ? Integer.MAX_VALUE : inst.getDuration();

            int[] prev = trackedEffects.get(type);
            if (prev == null || amp > prev[0] || (dur != Integer.MAX_VALUE && prev[1] != Integer.MAX_VALUE && dur > prev[1] + 15)) {
                newlyAcquired = inst;
            }
            trackedEffects.put(type, new int[]{amp, dur});
        }
        trackedEffects.keySet().retainAll(currentTypes);

        if (newlyAcquired != null) {
            String baseName = newlyAcquired.getEffectType().value().getName().getString();
            int amp = newlyAcquired.getAmplifier();
            effectBannerBadge = amp > 0 ? (baseName + " " + toRoman(amp + 1)) : baseName;
            effectBannerTimer = newlyAcquired.isInfinite() ? "Inf" : formatTicks(newlyAcquired.getDuration());
            int rawColor = newlyAcquired.getEffectType().value().getColor() & 0x00FFFFFF;
            effectBannerTintRgb = AetherisPalette.lerpRgba(AetherisPalette.primary(), rawColor, 0.50F, 1.0F) & 0x00FFFFFF;
            effectBannerUntilMs = frameNowMs + EFFECT_ALERT_DURATION_MS;
            effectBannerProgress = 1.0F;
        }

        long remaining = effectBannerUntilMs - frameNowMs;
        if (remaining > 0L) {
            effectBannerProgress = MathHelper.clamp((float) remaining / (float) EFFECT_ALERT_DURATION_MS, 0.0F, 1.0F);
        }
    }

    // -------------------------------------------------------------------------
    // Live Client State Resolver (Priority: 2s Effect Alert -> Chest -> Inv -> Scaffold -> Standby; Speed excluded!)
    // -------------------------------------------------------------------------
    private ResolvedState resolveLiveState() {
        if (forcedDemoState != null) {
            List<ItemStack> cItems = (forcedDemoState == IslandState.CHEST && forcedDemoChestItems != null)
                    ? forcedDemoChestItems : Collections.emptyList();
            ItemStack sBlock = (forcedDemoState == IslandState.SCAFFOLD)
                    ? (forcedDemoScaffoldBlock != null ? forcedDemoScaffoldBlock : Items.WHITE_WOOL.getDefaultStack())
                    : ItemStack.EMPTY;
            int sCount = (forcedDemoState == IslandState.SCAFFOLD && forcedDemoScaffoldCount >= 0)
                    ? forcedDemoScaffoldCount : 48;
            String badge = (forcedDemoBadge != null && !forcedDemoBadge.isEmpty()) ? forcedDemoBadge : forcedDemoState.name();
            String detail = forcedDemoDetail != null ? forcedDemoDetail : "";
            return new ResolvedState(forcedDemoState, badge, detail, forcedDemoProgress, cItems, sBlock, sCount);
        }

        // 1. Newly gained / refreshed Status Effect (2.0-second Island alert before lock-step handoff to left Effect HUD)
        long effectRem = effectBannerUntilMs - frameNowMs;
        if (effectRem > 0L && !effectBannerBadge.isEmpty()) {
            float ratio = MathHelper.clamp((float) effectRem / (float) EFFECT_ALERT_DURATION_MS, 0.0F, 1.0F);
            return new ResolvedState(IslandState.EFFECT, effectBannerBadge, effectBannerTimer, ratio,
                    Collections.emptyList(), ItemStack.EMPTY, 0);
        }

        // 1.5 Track switch 4.0-second Music alert (left smoke badge + bold song title + far-right concentric circular cover)
        long musicRem = musicBannerUntilMs - frameNowMs;
        if (musicRem > 0L && !musicBannerTitle.isEmpty()) {
            float ratio = MathHelper.clamp((float) musicRem / (float) MUSIC_ALERT_DURATION_MS, 0.0F, 1.0F);
            return new ResolvedState(IslandState.MUSIC, "Music", musicBannerTitle, ratio,
                    Collections.emptyList(), ItemStack.EMPTY, 0);
        }

        if (Client.INSTANCE.moduleManager != null && client.player != null) {
            // 2. ChestStealer: horizontal wanted-items icon strip (or concentric "Looted" badge when cleared)
            ChestStealerModule stealer = Client.INSTANCE.moduleManager.getModule(ChestStealerModule.class);
            if (stealer != null && stealer.enabled && stealer.isIslandStealingActive()) {
                List<ItemStack> wanted = stealer.getIslandWantedChestItems();
                return new ResolvedState(IslandState.CHEST, "Looted", "", -1.0F, wanted, ItemStack.EMPTY, 0);
            }

            // 3. InvManager active sorting / trash cleaning -> concentric "Sorting" badge + "78%"
            InvManagerModule invMgr = Client.INSTANCE.moduleManager.getModule(InvManagerModule.class);
            if (invMgr != null && invMgr.enabled && invMgr.isIslandSortingActive()) {
                float pct = invMgr.getIslandSortProgress();
                return new ResolvedState(IslandState.INVENTORY, "Sorting",
                        String.format(Locale.US, "%d%%", Math.round(pct * 100.0F)), pct,
                        Collections.emptyList(), ItemStack.EMPTY, 0);
            }

            // 3.5 Fly enabled with Speed Display: show concentric "Fly" smoke badge + live speed in b/s!
            FlyModule fly = Client.INSTANCE.moduleManager.getModule(FlyModule.class);
            if (fly != null && fly.isSpeedDisplayActive()) {
                double rawFlyBps = fly.computeLiveBps();
                smoothedFlyBps = smoothedFlyBps <= 0.05F
                        ? (float) rawFlyBps
                        : (smoothedFlyBps + ((float) rawFlyBps - smoothedFlyBps) * 0.24F);
                String flySpeedLabel = String.format(Locale.US, "%.1f b/s", Math.max(0.0F, smoothedFlyBps));
                return new ResolvedState(IslandState.MOTION, "Fly", flySpeedLabel,
                        MathHelper.clamp(smoothedFlyBps / 24.0F, 0.0F, 1.0F),
                        Collections.emptyList(), ItemStack.EMPTY, 0);
            } else {
                smoothedFlyBps = 0.0F;
            }

            // 4. Scaffold (BlockFly): current bridging block icon on left + short remaining-blocks bar on right
            BlockFlyModule blockFly = Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class);
            if (blockFly != null && blockFly.enabled) {
                ItemStack activeBlock = findActiveBridgeBlock();
                int blocks = countPlaceableBlocks();
                return new ResolvedState(IslandState.SCAFFOLD, "Scaffold", blocks + " Blocks",
                        MathHelper.clamp(blocks / 64.0F, 0.0F, 1.0F),
                        Collections.emptyList(), activeBlock, blocks);
            }

            // 5. TargetStrafe active: show live horizontal speed (b/s) in smoke badge + estimated combat Win Rate!
            TargetStrafeModule strafe = Client.INSTANCE.moduleManager.getModule(TargetStrafeModule.class);
            if (strafe != null && strafe.active()) {
                double rawBps = Math.hypot(client.player.getX() - client.player.lastX,
                        client.player.getZ() - client.player.lastZ) * 20.0;
                smoothedStrafeBps = smoothedStrafeBps <= 0.05F
                        ? (float) rawBps
                        : (smoothedStrafeBps + ((float) rawBps - smoothedStrafeBps) * 0.22F);

                int targetWinPct = computeCombatWinRate(rawBps);
                smoothedStrafeWinPct = Math.round(smoothedStrafeWinPct + (targetWinPct - smoothedStrafeWinPct) * 0.20F);
                String speedLabel = String.format(Locale.US, "%.1f b/s", Math.max(0.0F, smoothedStrafeBps));
                String winLabel = MathHelper.clamp(smoothedStrafeWinPct, 5, 99) + "% Win";
                return new ResolvedState(IslandState.MOTION, speedLabel, winLabel,
                        MathHelper.clamp(smoothedStrafeWinPct / 100.0F, 0.0F, 1.0F),
                        Collections.emptyList(), ItemStack.EMPTY, 0);
            }
        }

        // 6. Default Standby: Concentric flowing "Jello" capsule + live fps / ping (Speed alone stays OFF Island!)
        int fps = Math.max(1, client.getCurrentFps());
        int ping = resolvePingMs();
        String detail = ping > 0 ? (fps + " fps · " + ping + " ms") : (fps + " fps");
        return new ResolvedState(IslandState.STANDBY, "Jello", detail, -1.0F, Collections.emptyList(), ItemStack.EMPTY, 0);
    }

    private int computeCombatWinRate(double bps) {
        if (client.player == null || Client.INSTANCE.moduleManager == null) return 50;
        KillAuraModule ka = Client.INSTANCE.moduleManager.getModule(KillAuraModule.class);
        if (ka == null || !(ka.target instanceof net.minecraft.entity.LivingEntity enemy)) return 50;

        float myHp = client.player.getHealth() + client.player.getAbsorptionAmount();
        float enemyHp = enemy.getHealth() + enemy.getAbsorptionAmount();
        float myArmor = client.player.getArmor();
        float enemyArmor = enemy.getArmor();

        float hpScore = (myHp - enemyHp) / Math.max(10.0F, myHp + enemyHp);
        float armorScore = (myArmor - enemyArmor) / 24.0F;
        float speedEdge = bps > 5.0 ? 0.10F : 0.04F;
        float advantage = MathHelper.clamp(hpScore * 0.78F + armorScore * 0.30F + speedEdge, -0.92F, 0.92F);
        return MathHelper.clamp(Math.round(50.0F + advantage * 46.0F), 5, 99);
    }

    private ItemStack findActiveBridgeBlock() {
        if (client.player == null) return ItemStack.EMPTY;
        ItemStack main = client.player.getMainHandStack();
        if (isPlaceableBlock(main)) return main;

        ItemStack best = ItemStack.EMPTY;
        for (int i = 0; i < 9; i++) {
            ItemStack st = client.player.getInventory().getStack(i);
            if (isPlaceableBlock(st) && st.getCount() > best.getCount()) {
                best = st;
            }
        }
        if (!best.isEmpty()) return best;
        for (int i = 9; i < 36; i++) {
            ItemStack st = client.player.getInventory().getStack(i);
            if (isPlaceableBlock(st) && st.getCount() > best.getCount()) {
                best = st;
            }
        }
        return best;
    }

    private static boolean isPlaceableBlock(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && stack.getItem() instanceof BlockItem bi
                && !BlockUtils.INVALID_BLOCKS.contains(bi.getBlock());
    }

    private int countPlaceableBlocks() {
        if (client.player == null) return 0;
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = client.player.getInventory().getStack(i);
            if (isPlaceableBlock(stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    // -------------------------------------------------------------------------
    // 30-GIF Multi-Variant Pool + Instant Frame-0 Lead Guarantee (Exact-ms Sync!)
    // -------------------------------------------------------------------------
    private void pollMusicTrackSwitch() {
        if (Client.INSTANCE == null || Client.INSTANCE.musicProcessor == null || Client.INSTANCE.musicStorage == null) {
            return;
        }
        String key = "";
        String title = "";
        String artist = "";
        BufferedImage cover = null;
        boolean playing = false;

        var remote = Client.INSTANCE.musicProcessor.spotifySource();
        if (remote != null) {
            var tr = remote.poll();
            if (tr != null && tr.connected() && tr.playing() && tr.title() != null && !tr.title().isBlank()) {
                playing = true;
                title = tr.title().trim();
                artist = tr.artist() == null ? "" : tr.artist().trim();
                cover = tr.cover();
                key = remote.sourceId() + ":" + artist + "|" + title;
            }
        } else if (Client.INSTANCE.musicStorage.playing && Client.INSTANCE.musicStorage.currentPlayingSongData != null) {
            var song = Client.INSTANCE.musicStorage.currentPlayingSongData;
            if (song.title != null && !song.title.isBlank()) {
                playing = true;
                title = song.title.trim();
                cover = Client.INSTANCE.musicProcessor.currentArtwork();
                key = "yt:" + (song.id != null ? song.id : title);
            }
        }

        if (!playing || key.isEmpty()) {
            lastTrackedMusicKey = "";
            if (!smokePersistentCover) {
                musicPlayingActive = false;
            }
            return;
        }

        musicPlayingActive = true;
        if (!key.equals(lastTrackedMusicKey)) {
            lastTrackedMusicKey = key;
            musicBannerTitle = title;
            musicBannerArtist = artist;
            musicBannerUntilMs = frameNowMs + MUSIC_ALERT_DURATION_MS;
            updateMusicCoverTexture(cover);
        } else if (cover != null && cover != musicBannerCoverImg) {
            updateMusicCoverTexture(cover);
        }
    }

    private void updateMusicCoverTexture(BufferedImage cover) {
        if (cover == musicBannerCoverImg && musicBannerCoverTex != null) return;
        musicBannerCoverImg = cover;
        Texture nextTex = null;
        if (cover != null) {
            try {
                BufferedImage compat = ImageUtils.toCompatibleImageType(cover);
                RenderUtils.resetGlUnpackState();
                nextTex = ImageUtils.createTexture("island-music-cover-" + System.nanoTime(), compat);
            } catch (Exception ignored) {
            }
        }
        // Release any older outgoing texture still in flight before replacing
        if (prevMusicBannerCoverTex != null) {
            try { prevMusicBannerCoverTex.release(); } catch (Exception ignored) {}
            prevMusicBannerCoverTex = null;
        }
        if (musicBannerCoverTex != null && nextTex != null) {
            // Fast 220ms crossfade from outgoing album cover to incoming album cover
            prevMusicBannerCoverTex = musicBannerCoverTex;
            musicBannerCoverTex = nextTex;
            coverCrossfade = 0.0F;
        } else {
            if (musicBannerCoverTex != null) {
                try { musicBannerCoverTex.release(); } catch (Exception ignored) {}
            }
            musicBannerCoverTex = nextTex;
            coverCrossfade = (nextTex != null) ? 0.0F : 1.0F;
        }
    }

    private static String ellipsizeHybrid(TrueTypeFont font, String text, float maxW) {
        if (text == null || text.isEmpty()) return "";
        if (AetherisCustomHudExtras.measureHybrid(font, text) <= maxW) return text;
        String ell = "…";
        float ellW = AetherisCustomHudExtras.measureHybrid(font, ell);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int cc = Character.charCount(cp);
            String cand = sb + new String(Character.toChars(cp));
            if (AetherisCustomHudExtras.measureHybrid(font, cand) + ellW > maxW) break;
            sb.appendCodePoint(cp);
            i += cc;
        }
        return sb.toString().trim() + ell;
    }

    private List<String> buildPoolFor(String styleName, IslandState state) {
        IslandState effective = (state == IslandState.MOTION || state == IslandState.MUSIC)
                ? IslandState.STANDBY : state;
        boolean wantBand = !"Chibi Actions".equalsIgnoreCase(styleName);
        boolean wantChibi = !"Kessoku Band".equalsIgnoreCase(styleName);
        List<String> pool = new ArrayList<>();
        if (wantBand) {
            for (int i = 0; i < effective.bandVariants; i++) {
                pool.add("band/" + effective.fileKey + "_" + i);
            }
        }
        if (wantChibi) {
            for (int i = 0; i < effective.chibiVariants; i++) {
                pool.add("chibi/" + effective.fileKey + "_" + i);
            }
        }
        if (pool.isEmpty()) {
            pool.add("band/standby_0");
        }
        return pool;
    }

    private String pickFreshClipKey(String styleName, IslandState state, String avoidKey) {
        List<String> pool = buildPoolFor(styleName, state);
        if (pool.size() == 1) return pool.get(0);
        List<String> candidates = new ArrayList<>();
        for (String key : pool) {
            if (!key.equals(avoidKey)) {
                candidates.add(key);
            }
        }
        if (candidates.isEmpty()) return pool.get(0);
        return candidates.get(variantRng.nextInt(candidates.size()));
    }

    /**
     * Guarantees frame 0 of clipKey is decoded and uploaded to GPU immediately (~4-8ms once per clip)
     * while offloading frames 1..N to a background thread, so the Island pill and its perched GIF
     * ALWAYS appear and swap at the exact same millisecond (zero pop-in lag!).
     */
    private void ensureClipLeadFrameReady(String clipKey) {
        if (clipKey == null) return;
        AnimatedGifIcon existing = clipCache.get(clipKey);
        if (existing != null && existing.isReady()) {
            return;
        }
        String resourcePath = "/assets/sigma/jello/island/" + clipKey + ".gif";
        String texPrefix = "island_" + clipKey.replace('/', '_');
        DecodedGifData lead = decodeLeadFrameOnly(resourcePath, texPrefix);
        if (lead != null) {
            AnimatedGifIcon icon = new AnimatedGifIcon(lead);
            icon.uploadNextBatch(1);
            clipCache.put(clipKey, icon);
        }
        requestFullClipDecodeAsync(clipKey);
    }

    private void requestFullClipDecodeAsync(String clipKey) {
        if (clipKey == null || pendingClips.containsKey(clipKey)) return;
        AnimatedGifIcon existing = clipCache.get(clipKey);
        if (existing != null && existing.pendingData != null && existing.pendingData.images.size() > 1) {
            return;
        }
        String resourcePath = "/assets/sigma/jello/island/" + clipKey + ".gif";
        String texPrefix = "island_" + clipKey.replace('/', '_');
        pendingClips.put(clipKey, CompletableFuture.supplyAsync(() ->
                decodeAnimatedGifOffThread(resourcePath, texPrefix)));
    }

    private void prewarmOneIdleClip() {
        if (pendingClips.size() >= 2) return;
        IslandState[] order = {IslandState.STANDBY, IslandState.EFFECT, IslandState.CHEST, IslandState.SCAFFOLD, IslandState.INVENTORY};
        for (IslandState st : order) {
            List<String> pool = buildPoolFor(currentStyleMode, st);
            for (String key : pool) {
                if (!clipCache.containsKey(key) && !pendingClips.containsKey(key)) {
                    requestFullClipDecodeAsync(key);
                    return;
                }
            }
        }
    }

    private void pumpPendingClipUploads() {
        Iterator<Map.Entry<String, CompletableFuture<DecodedGifData>>> it = pendingClips.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, CompletableFuture<DecodedGifData>> entry = it.next();
            CompletableFuture<DecodedGifData> fut = entry.getValue();
            if (fut.isDone()) {
                it.remove();
                if (!fut.isCompletedExceptionally()) {
                    DecodedGifData decoded = fut.join();
                    if (decoded != null) {
                        AnimatedGifIcon existing = clipCache.get(entry.getKey());
                        if (existing != null && existing.isReady()) {
                            existing.attachFullAnimation(decoded);
                        } else {
                            AnimatedGifIcon icon = new AnimatedGifIcon(decoded);
                            icon.uploadNextBatch(3);
                            clipCache.put(entry.getKey(), icon);
                        }
                    }
                }
            }
        }

        AnimatedGifIcon active = clipCache.get(activeClipKey);
        if (active != null && active.pendingData != null && active.uploadedCount < active.pendingData.images.size()) {
            active.uploadNextBatch(4);
            return;
        }
        AnimatedGifIcon prev = clipCache.get(previousClipKey);
        if (prev != null && prev.pendingData != null && prev.uploadedCount < prev.pendingData.images.size()) {
            prev.uploadNextBatch(3);
            return;
        }
        for (AnimatedGifIcon icon : clipCache.values()) {
            if (icon != null && icon.pendingData != null && icon.uploadedCount < icon.pendingData.images.size()) {
                icon.uploadNextBatch(2);
                break;
            }
        }
    }

    private AnimatedGifIcon getClipIcon(String clipKey) {
        AnimatedGifIcon icon = clipCache.get(clipKey);
        return (icon != null && icon.isReady()) ? icon : null;
    }

    private AnimatedGifIcon getClipIconWithFallback(String clipKey) {
        AnimatedGifIcon direct = getClipIcon(clipKey);
        if (direct != null) return direct;
        for (String key : buildPoolFor(currentStyleMode, activeState)) {
            AnimatedGifIcon alt = getClipIcon(key);
            if (alt != null) return alt;
        }
        for (AnimatedGifIcon any : clipCache.values()) {
            if (any != null && any.isReady()) return any;
        }
        return null;
    }

    private static DecodedGifData decodeLeadFrameOnly(String resourcePath, String texPrefix) {
        try (InputStream raw = AetherisDynamicIsland.class.getResourceAsStream(resourcePath)) {
            if (raw == null) return null;
            try (ImageInputStream iis = ImageIO.createImageInputStream(raw)) {
                Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
                if (!readers.hasNext()) return null;
                ImageReader reader = readers.next();
                reader.setInput(iis, false);

                int canvasW = 0, canvasH = 0;
                IIOMetadata streamMeta = reader.getStreamMetadata();
                if (streamMeta != null) {
                    Node root = streamMeta.getAsTree("javax_imageio_gif_stream_1.0");
                    NodeList nl = root.getChildNodes();
                    for (int i = 0; i < nl.getLength(); i++) {
                        if ("LogicalScreenDescriptor".equals(nl.item(i).getNodeName())) {
                            NamedNodeMap attrs = nl.item(i).getAttributes();
                            canvasW = Integer.parseInt(attrs.getNamedItem("logicalScreenWidth").getNodeValue());
                            canvasH = Integer.parseInt(attrs.getNamedItem("logicalScreenHeight").getNodeValue());
                        }
                    }
                }

                BufferedImage first = reader.read(0);
                if (canvasW <= 0) canvasW = first.getWidth();
                if (canvasH <= 0) canvasH = first.getHeight();

                int ox = 0, oy = 0, delayMs = 60;
                IIOMetadata meta = reader.getImageMetadata(0);
                if (meta != null) {
                    Node root = meta.getAsTree("javax_imageio_gif_image_1.0");
                    NodeList nl = root.getChildNodes();
                    for (int k = 0; k < nl.getLength(); k++) {
                        Node n = nl.item(k);
                        if ("ImageDescriptor".equals(n.getNodeName())) {
                            NamedNodeMap a = n.getAttributes();
                            ox = Integer.parseInt(a.getNamedItem("imageLeftPosition").getNodeValue());
                            oy = Integer.parseInt(a.getNamedItem("imageTopPosition").getNodeValue());
                        } else if ("GraphicControlExtension".equals(n.getNodeName())) {
                            NamedNodeMap a = n.getAttributes();
                            if (a.getNamedItem("delayTime") != null) {
                                int dt = Integer.parseInt(a.getNamedItem("delayTime").getNodeValue()) * 10;
                                if (dt >= 20) delayMs = dt;
                            }
                        }
                    }
                }
                reader.dispose();

                BufferedImage canvas = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
                Graphics2D cg = canvas.createGraphics();
                cg.setComposite(AlphaComposite.SrcOver);
                cg.drawImage(first, ox, oy, null);
                cg.dispose();

                List<BufferedImage> imgs = new ArrayList<>(1);
                List<Integer> delays = new ArrayList<>(1);
                imgs.add(canvas);
                delays.add(Math.max(35, Math.min(220, delayMs)));
                return new DecodedGifData(imgs, delays, canvasW, canvasH, texPrefix, extractDominantIconRgb(canvas));
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static DecodedGifData decodeAnimatedGifOffThread(String resourcePath, String texPrefix) {
        try (InputStream raw = AetherisDynamicIsland.class.getResourceAsStream(resourcePath)) {
            if (raw == null) return null;
            try (ImageInputStream iis = ImageIO.createImageInputStream(raw)) {
                Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
                if (!readers.hasNext()) return null;
                ImageReader reader = readers.next();
                reader.setInput(iis, false);

                int numFrames = reader.getNumImages(true);
                if (numFrames <= 0) {
                    reader.dispose();
                    return null;
                }

                int canvasW = 0, canvasH = 0;
                IIOMetadata streamMeta = reader.getStreamMetadata();
                if (streamMeta != null) {
                    Node root = streamMeta.getAsTree("javax_imageio_gif_stream_1.0");
                    NodeList nl = root.getChildNodes();
                    for (int i = 0; i < nl.getLength(); i++) {
                        if ("LogicalScreenDescriptor".equals(nl.item(i).getNodeName())) {
                            NamedNodeMap attrs = nl.item(i).getAttributes();
                            canvasW = Integer.parseInt(attrs.getNamedItem("logicalScreenWidth").getNodeValue());
                            canvasH = Integer.parseInt(attrs.getNamedItem("logicalScreenHeight").getNodeValue());
                        }
                    }
                }

                BufferedImage first = reader.read(0);
                if (canvasW <= 0) canvasW = first.getWidth();
                if (canvasH <= 0) canvasH = first.getHeight();

                int stride = numFrames > 26 ? Math.max(2, (int) Math.ceil(numFrames / 24.0)) : 1;

                BufferedImage canvas = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
                Graphics2D cg = canvas.createGraphics();
                cg.setComposite(AlphaComposite.SrcOver);

                List<BufferedImage> images = new ArrayList<>();
                List<Integer> delays = new ArrayList<>();
                int accDelay = 0;

                for (int i = 0; i < numFrames; i++) {
                    BufferedImage frame = (i == 0) ? first : reader.read(i);
                    IIOMetadata meta = reader.getImageMetadata(i);
                    int ox = 0, oy = 0, delayMs = 60;
                    String disposal = "none";
                    if (meta != null) {
                        Node root = meta.getAsTree("javax_imageio_gif_image_1.0");
                        NodeList nl = root.getChildNodes();
                        for (int k = 0; k < nl.getLength(); k++) {
                            Node n = nl.item(k);
                            if ("ImageDescriptor".equals(n.getNodeName())) {
                                NamedNodeMap a = n.getAttributes();
                                ox = Integer.parseInt(a.getNamedItem("imageLeftPosition").getNodeValue());
                                oy = Integer.parseInt(a.getNamedItem("imageTopPosition").getNodeValue());
                            } else if ("GraphicControlExtension".equals(n.getNodeName())) {
                                NamedNodeMap a = n.getAttributes();
                                if (a.getNamedItem("disposalMethod") != null) {
                                    disposal = a.getNamedItem("disposalMethod").getNodeValue();
                                }
                                if (a.getNamedItem("delayTime") != null) {
                                    int dt = Integer.parseInt(a.getNamedItem("delayTime").getNodeValue()) * 10;
                                    if (dt >= 20) delayMs = dt;
                                }
                            }
                        }
                    }

                    BufferedImage backup = "restoreToPrevious".equals(disposal) ? copyImage(canvas) : null;
                    cg.drawImage(frame, ox, oy, null);
                    accDelay += delayMs;

                    if (i % stride == 0) {
                        images.add(copyImage(canvas));
                        delays.add(Math.max(35, Math.min(220, accDelay)));
                        accDelay = 0;
                    }

                    if ("restoreToBackgroundColor".equals(disposal)) {
                        Composite prev = cg.getComposite();
                        cg.setComposite(AlphaComposite.Clear);
                        cg.fillRect(ox, oy, frame.getWidth(), frame.getHeight());
                        cg.setComposite(prev);
                    } else if ("restoreToPrevious".equals(disposal) && backup != null) {
                        Composite prev = cg.getComposite();
                        cg.setComposite(AlphaComposite.Src);
                        cg.drawImage(backup, 0, 0, null);
                        cg.setComposite(prev);
                    }
                }
                cg.dispose();
                reader.dispose();
                if (images.isEmpty()) return null;

                int dominantRgb = extractDominantIconRgb(images.get(0));
                return new DecodedGifData(images, delays, canvasW, canvasH, texPrefix, dominantRgb);
            }
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to decode Dynamic Island GIF {}", resourcePath, e);
            return null;
        }
    }

    private static int extractDominantIconRgb(BufferedImage img) {
        if (img == null) return 0;
        int w = img.getWidth();
        int h = img.getHeight();
        int step = Math.max(1, Math.min(w, h) / 28);
        double rSum = 0.0, gSum = 0.0, bSum = 0.0, wSum = 0.0;
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                int argb = img.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                if (a < 140) continue;
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                int max = Math.max(r, Math.max(g, b));
                int min = Math.min(r, Math.min(g, b));
                float sat = max > 0 ? (float) (max - min) / (float) max : 0.0F;
                float lum = (r * 0.299F + g * 0.587F + b * 0.114F) / 255.0F;
                if (lum < 0.14F || lum > 0.94F) continue;
                double weight = 0.15 + sat * sat * 3.2;
                rSum += r * weight;
                gSum += g * weight;
                bSum += b * weight;
                wSum += weight;
            }
        }
        if (wSum < 1.0) return 0;
        int r = MathHelper.clamp((int) Math.round(rSum / wSum), 55, 245);
        int g = MathHelper.clamp((int) Math.round(gSum / wSum), 55, 245);
        int b = MathHelper.clamp((int) Math.round(bSum / wSum), 55, 245);
        float[] hsb = java.awt.Color.RGBtoHSB(r, g, b, null);
        float tunedSat = MathHelper.clamp(hsb[1] * 0.78F, 0.22F, 0.62F);
        float tunedBri = MathHelper.clamp(Math.max(hsb[2], 0.80F), 0.78F, 0.94F);
        return java.awt.Color.HSBtoRGB(hsb[0], tunedSat, tunedBri) & 0x00FFFFFF;
    }

    private static BufferedImage copyImage(BufferedImage src) {
        BufferedImage copy = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = copy.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return copy;
    }

    private static float smoothstep(float t) {
        float x = MathHelper.clamp(t, 0.0F, 1.0F);
        return x * x * (3.0F - 2.0F * x);
    }

    private static int blendWithPalette(int stateRgb, float paletteWeight) {
        return AetherisPalette.lerpRgba(stateRgb, AetherisPalette.primary(), paletteWeight, 1.0F) & 0x00FFFFFF;
    }

    private static int rgbFloatsToArgb(float[] rgb, float alpha) {
        int a = MathHelper.clamp(Math.round(alpha * 255.0F), 0, 255);
        int r = MathHelper.clamp(Math.round(rgb[0] * 255.0F), 0, 255);
        int g = MathHelper.clamp(Math.round(rgb[1] * 255.0F), 0, 255);
        int b = MathHelper.clamp(Math.round(rgb[2] * 255.0F), 0, 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private int resolvePingMs() {
        if (client.player == null || client.getNetworkHandler() == null) return 0;
        PlayerListEntry entry = client.getNetworkHandler().getPlayerListEntry(client.player.getUuid());
        return entry != null ? Math.max(0, entry.getLatency()) : 0;
    }

    private static String formatTicks(int ticks) {
        int totalSec = Math.max(0, ticks / 20);
        return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60);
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
