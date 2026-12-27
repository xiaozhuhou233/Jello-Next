package io.github.sst.remake.module.impl.render;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.screen.aetheris.ClientColorPalette;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.gui.VisualThemeModule;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.util.monet.AlbumPalette;
import io.github.sst.remake.util.monet.AlbumPalette.Role;
import io.github.sst.remake.util.monet.NgMonetPalette;
import io.github.sst.remake.util.monet.PaletteFade;
import net.minecraft.util.math.MathHelper;

import java.awt.image.BufferedImage;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Color provider for World Render and Jello Next (NG) UI/Smoke/Dynamic Island palettes. */
public final class MonetModule extends Module {
    public final ModeSetting colorSystem = new ModeSetting("Color System", "Dynamic album color extraction engine", 0,
            "Google Monet", "Passion Fruit");
    public final SliderSetting seconds = new SliderSetting("Transition", "Fade time in seconds", 2.4f, .4f, 6, .1f);
    public final SliderSetting strength = new SliderSetting("Strength", "Album color blend", 1, 0, 1, .05f);
    public final SliderSetting colorBoost = new SliderSetting("Color Boost", "Intensify each album tone and its atmospheric lighting", 50, 0, 100, 1);
    private static final Role[] ROLES = Role.values();
    private final int[] inputs = new int[ROLES.length], colors = new int[ROLES.length];
    private float appliedBoost = -1;
    private static MonetModule instance;
    private final PaletteFade fade = new PaletteFade();
    private BufferedImage requested;
    private AlbumPalette.ColorSystem requestedSystem;
    private CompletableFuture<ExtractedBundle> job;
    private float weight;
    private long missingSince;

    // Smoothly interpolated Jello Next (NG) album palette
    private NgMonetPalette ngFrom;
    private NgMonetPalette ngTarget;
    private long ngFadeStartNs;
    private long ngFadeDurationNs = 1_000_000_000L;
    private float ngFadeT = 1.0F;
    private volatile BufferedImage smokePreviewCover;

    private record ExtractedBundle(AlbumPalette world, NgMonetPalette ng) {}

    public MonetModule() {
        super("Monet", "Use soft album colors for weather, mist, smoke bars and Jello Next UI.", Category.WORLD_RENDER);
        instance = this;
    }

    public static AlbumPalette.ColorSystem activeColorSystem() {
        return instance == null
                ? AlbumPalette.ColorSystem.GOOGLE_MONET
                : AlbumPalette.ColorSystem.fromName(instance.colorSystem.value);
    }

    public static void setSmokePreviewCover(BufferedImage cover) {
        if (instance != null) {
            instance.smokePreviewCover = cover;
            if (cover == null) {
                // Immediately clear preview Monet so smoke tests and palette fallback reflect no-music state cleanly
                long now = System.nanoTime();
                instance.requested = null;
                instance.requestedSystem = null;
                instance.missingSince = 0L;
                if (instance.job != null) {
                    instance.job.cancel(false);
                    instance.job = null;
                }
                instance.fade.change(null, now, 1L);
                instance.fade.update(now);
                instance.ngFrom = null;
                instance.ngTarget = null;
                instance.ngFadeT = 1.0F;
                instance.weight = 0.0F;
            }
            instance.update(System.nanoTime());
            io.github.sst.remake.gui.screen.aetheris.AetherisPalette.invalidateTokenCache();
        }
    }

    // One snapshot per world frame, before vanilla precipitation and all post effects.
    public static void beginFrame() {
        if (instance == null || !Client.INSTANCE.started) return;
        instance.update(System.nanoTime());
    }

    private void update(long now) {
        boolean playingNow = (smokePreviewCover != null)
                || (Client.INSTANCE.musicProcessor != null && Client.INSTANCE.musicProcessor.isActivelyPlaying());
        BufferedImage image = null;
        if (enabled && playingNow) {
            if (smokePreviewCover != null) {
                image = smokePreviewCover;
            } else if (Client.INSTANCE.musicProcessor != null) {
                image = Client.INSTANCE.musicProcessor.currentPlayingArtwork();
            }
        }
        long duration = (long)(seconds.value * 1_000_000_000L);
        // When music stops or pauses, fall back smoothly & briskly to the selected color palette preset
        long fadeOutDuration = Math.min(duration, 650_000_000L);
        if (image != null) missingSince = 0;
        if (image == null && requested != null && missingSince == 0) missingSince = now;
        // Brief gaps only while actively playing (e.g. track-to-track artwork swap); when no song is playing, turn off right away!
        boolean readyToClear = !enabled || !playingNow || (now - missingSince >= 1_200_000_000L);
        AlbumPalette.ColorSystem activeSys = AlbumPalette.ColorSystem.fromName(colorSystem.value);
        boolean systemChanged = image != null && activeSys != requestedSystem;
        if ((requested != image || systemChanged) && (image != null || readyToClear)) {
            requested = image;
            requestedSystem = image != null ? activeSys : null;
            if (job != null) job.cancel(false);
            job = null;
            if (image == null) {
                fade.change(null, now, fadeOutDuration);
                changeNgPalette(null, now, fadeOutDuration);
            } else {
                BufferedImage imgRef = image;
                AlbumPalette.ColorSystem sysRef = activeSys;
                if (smokePreviewCover != null && imgRef == smokePreviewCover) {
                    // Synchronous fast-path for smoke preview so immediate screenshot has extracted colors ready
                    ExtractedBundle bundle = new ExtractedBundle(
                            AlbumPalette.extract(imgRef, sysRef),
                            NgMonetPalette.extract(imgRef, sysRef));
                    fade.change(bundle.world(), now, 1L);
                    changeNgPalette(bundle.ng(), now, 1L);
                } else {
                    job = CompletableFuture.supplyAsync(() -> new ExtractedBundle(
                            AlbumPalette.extract(imgRef, sysRef),
                            NgMonetPalette.extract(imgRef, sysRef)
                    ));
                }
            }
        }
        if (job != null && job.isDone()) {
            try {
                ExtractedBundle bundle = job.join();
                if (enabled && playingNow && bundle != null) {
                    fade.change(bundle.world(), now, duration);
                    changeNgPalette(bundle.ng(), now, duration);
                } else {
                    fade.change(null, now, fadeOutDuration);
                    changeNgPalette(null, now, fadeOutDuration);
                }
            } catch (CompletionException failed) {
                fade.change(null, now, fadeOutDuration);
                changeNgPalette(null, now, fadeOutDuration);
                Client.LOGGER.warn("Could not extract the album palette", failed);
            }
            job = null;
        }
        float prevWeight = weight;
        float prevNgFade = ngFadeT;
        fade.update(now);
        updateNgFade(now);
        if (ngTarget == null && ngFadeT >= 0.999F) {
            ngFrom = null;
        }
        weight = fade.amount() * strength.value;
        if (Math.abs(weight - prevWeight) > 0.0005F || Math.abs(ngFadeT - prevNgFade) > 0.0005F) {
            io.github.sst.remake.gui.screen.aetheris.AetherisPalette.invalidateTokenCache();
        }
        if (weight <= 0.002F) {
            weight = 0.0F;
            return;
        }
        float boost = Math.clamp(colorBoost.value, 0f, 100f);
        // Only solve HCT when an interpolated color or the slider has changed.
        for (Role role : ROLES) {
            int i = role.ordinal(), input = fade.color(role);
            if (boost == appliedBoost && inputs[i] == input) continue;
            inputs[i] = input;
            colors[i] = AlbumPalette.boost(input, boost);
        }
        appliedBoost = boost;
    }

    private void changeNgPalette(NgMonetPalette next, long now, long durationNs) {
        this.ngFrom = this.ngTarget;
        this.ngTarget = next;
        this.ngFadeStartNs = now;
        this.ngFadeDurationNs = Math.max(1L, durationNs);
        this.ngFadeT = (durationNs <= 1L) ? 1.0F : 0.0F;
    }

    private void updateNgFade(long now) {
        if (ngFadeT >= 1.0F) return;
        float raw = MathHelper.clamp((float) (now - ngFadeStartNs) / (float) Math.max(1L, ngFadeDurationNs), 0.0F, 1.0F);
        ngFadeT = raw * raw * (3.0F - 2.0F * raw);
    }

    public static float amount() { return instance == null ? 0 : instance.weight; }
    public static float boost() { return amount() <= 0 ? 0 : instance.appliedBoost * .01f; }
    public static int color(Role role) { return instance == null ? 0 : instance.colors[role.ordinal()]; }

    /** True when Jello Next is active, Monet is enabled, and an album-cover NG palette is active. */
    public static boolean isNgMonetActive() {
        return instance != null && instance.enabled && VisualThemeModule.isAetheris()
                && instance.weight > 0.005F && (instance.ngTarget != null || instance.ngFrom != null);
    }

    public static float ngBlendAmount() {
        if (!isNgMonetActive()) return 0.0F;
        return MathHelper.clamp(instance.weight, 0.0F, 1.0F);
    }

    public static ClientColorPalette.MorandiTokens ngTokens() {
        if (!isNgMonetActive()) return null;
        NgMonetPalette a = instance.ngFrom;
        NgMonetPalette b = instance.ngTarget;
        if (b == null) return a != null ? a.tokens : null;
        if (a == null || instance.ngFadeT >= 0.999F) return b.tokens;
        return NgMonetPalette.lerpTokens(a.tokens, b.tokens, instance.ngFadeT);
    }

    /**
     * Returns the interpolated 3-stop NG Monet smoke colors [deep, mid, crest] with the user's
     * Smoke Saturation multiplier respected cleanly.
     */
    public static int[] ngSmokeStops(float satMultiplier) {
        if (!isNgMonetActive()) return null;
        float boost01 = boost();
        NgMonetPalette a = instance.ngFrom;
        NgMonetPalette b = instance.ngTarget;
        if (b == null) return a != null ? a.resolveSmokeStops(satMultiplier, boost01) : null;
        int[] sb = b.resolveSmokeStops(satMultiplier, boost01);
        if (a == null || instance.ngFadeT >= 0.999F) return sb;
        int[] sa = a.resolveSmokeStops(satMultiplier, boost01);
        float t = instance.ngFadeT;
        return new int[]{
                NgMonetPalette.lerpRgb(sa[0], sb[0], t),
                NgMonetPalette.lerpRgb(sa[1], sb[1], t),
                NgMonetPalette.lerpRgb(sa[2], sb[2], t)
        };
    }

    public static int ngPrimaryAccent() {
        if (!isNgMonetActive()) return 0;
        NgMonetPalette a = instance.ngFrom;
        NgMonetPalette b = instance.ngTarget;
        if (b == null) return a != null ? a.primaryAccent : 0;
        if (a == null || instance.ngFadeT >= 0.999F) return b.primaryAccent;
        return NgMonetPalette.lerpRgb(a.primaryAccent, b.primaryAccent, instance.ngFadeT);
    }

    public static int ngSecondaryAccent() {
        if (!isNgMonetActive()) return 0;
        NgMonetPalette a = instance.ngFrom;
        NgMonetPalette b = instance.ngTarget;
        if (b == null) return a != null ? a.secondaryAccent : 0;
        if (a == null || instance.ngFadeT >= 0.999F) return b.secondaryAccent;
        return NgMonetPalette.lerpRgb(a.secondaryAccent, b.secondaryAccent, instance.ngFadeT);
    }

    public static int tint(Role role, int original) {
        float w = amount();
        if (w <= 0) return original;
        int rgb = color(role);
        if (w >= 1) return original & 0xff000000 | rgb & 0xffffff;
        int result = original & 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = (original >> shift) & 255, b = (rgb >> shift) & 255;
            result |= Math.round(a + (b - a) * w) << shift;
        }
        return result;
    }
}
