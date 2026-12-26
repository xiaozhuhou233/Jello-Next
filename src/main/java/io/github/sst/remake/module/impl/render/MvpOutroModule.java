package io.github.sst.remake.module.impl.render;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.InputEvent;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.EndTickEvent;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.player.JumpEvent;
import io.github.sst.remake.event.impl.game.player.MoveEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.module.impl.player.AutoPlayModule;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ButtonSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.storage.impl.PlayerMotionStorage;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.monet.AlbumPalette;
import io.github.sst.remake.util.playermotion.EmoteDefinition;
import io.github.sst.remake.util.playermotion.PlayerMotionLibrary;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.client.option.Perspective;
import net.minecraft.component.type.FireworkExplosionComponent;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.MathHelper;

import java.awt.*;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * MVP Outro cinematic camera + PlayerMotion emote showcase.
 *
 * Performs a smooth FreeLook-style 3D orbital camera sweep from behind the player around
 * the side to a low-angle hero framing in front of the player, triggers the selected
 * PlayerMotion BOBJ emote upon arrival, glides with subtle parallax/dolly-in during the
 * emote, and completes a smooth orbital sweep back to the player's original perspective.
 */
public final class MvpOutroModule extends Module {
    public enum Phase {
        IDLE,
        SWEEP_IN,
        SHOWCASE,
        SWEEP_OUT
    }

    public static final class CameraShot {
        public final float yaw;
        public final float pitch;
        public final float distance;
        public final float pivotYOffset;
        public final float verticalOffset;
        public final float lateralOffset;
        public final float fovOffset;
        public final float cinemaWeight;

        CameraShot(float yaw, float pitch, float distance, float pivotYOffset,
                   float verticalOffset, float lateralOffset, float fovOffset, float cinemaWeight) {
            this.yaw = yaw;
            this.pitch = pitch;
            this.distance = distance;
            this.pivotYOffset = pivotYOffset;
            this.verticalOffset = verticalOffset;
            this.lateralOffset = lateralOffset;
            this.fovOffset = fovOffset;
            this.cinemaWeight = cinemaWeight;
        }
    }

    private static final long VICTORY_CORRELATION_WINDOW_MS = 12_000L;
    private static final long TRIGGER_COOLDOWN_MS = 8_000L;
    private static final String[] VICTORY_KEYWORDS = {
            "victory", "胜利", "获胜", "吃鸡"
    };
    private static final String[] FALLBACK_EMOTE_SLUGS = {
            "superhero-landing", "fireworks", "aura-farmer", "siuu",
            "break-dance", "back-flip", "power", "salute"
    };

    public final ModeSetting emotePreset = new ModeSetting(
            "Emote",
            "MVP celebration emote (Random Wheel picks randomly from your PlayerMotion wheel)",
            0,
            "Random Wheel", "Superhero Landing", "Fireworks", "Aura Farmer", "SIUU",
            "Break Dance", "Backflip", "Power", "Salute"
    );
    public final ModeSetting orbitDirection = new ModeSetting("Orbit Side", "Camera sweep side around the player", 0, "Right", "Left");
    public final ModeSetting motionCurve = new ModeSetting("Curve", "Non-linear camera speed-ramp easing curve", 0, "Cinema Ramp", "Quintic", "Expo", "Quartic");
    public final SliderSetting cameraSpeed = new SliderSetting("Camera Speed", "Overall cinematic camera speed multiplier", 1.0f, 0.25f, 3.0f, 0.05f);
    public final SliderSetting sweepSeconds = new SliderSetting("Sweep Time", "Base seconds to orbit from behind to front", 2.40f, 1.0f, 4.5f, 0.05f);
    public final SliderSetting showcaseCap = new SliderSetting("Max Emote Time", "Maximum seconds for looping emotes", 5.5f, 2.5f, 12.0f, 0.5f);
    public final SliderSetting heroDistance = new SliderSetting("Hero Distance", "Front showcase camera distance", 3.85f, 2.0f, 5.5f, 0.1f);
    public final BooleanSetting cinematicHud = new BooleanSetting("MVP Banner", "Show the centered top MVP victory title", true);
    public final BooleanSetting victoryFireworks = new BooleanSetting("Fireworks", "Launch client-side celebration fireworks around the player", true);
    public final BooleanSetting autoTrigger = new BooleanSetting("Auto Victory", "Trigger when AutoPlay detects game end + Victory text", true);
    public final BooleanSetting playOnEnable = new BooleanSetting("Play On Enable", "Start the MVP camera immediately when enabled", false);
    public final ButtonSetting previewButton = new ButtonSetting("Preview", "Play the MVP camera animation right now", "Play Now", this::triggerPreview);

    private Phase phase = Phase.IDLE;
    private long phaseStartNs;
    private long emoteStartNs;
    private long lastAutoTriggerMs;
    private long lastAutoPlaySignalMs;
    private long lastVictorySignalMs;
    private int lastPickedEmoteId;

    private float anchorYaw;
    private float startPitch;
    private float orbitSign = 1.0f;
    private Perspective savedPerspective;

    private EmoteDefinition pendingEmote;
    private EmoteDefinition playingEmote;
    private long showcaseDurationMs = 3500L;

    /* Pure client-side celebration fireworks */
    private static final int[][] FIREWORK_PALETTES = {
            {0xFFD54F, 0xFFF8E1, 0xFFAB00}, // Championship gold & warm white
            {0x40C4FF, 0x80D8FF, 0xFFFFFF}, // Electric sky cyan & ice
            {0xFF5286, 0xFF80AB, 0xFFF0F6}, // Rose pink & magenta
            {0x69F0AE, 0x00E676, 0xE8FFF4}, // Emerald mint & sparkle
            {0xFF7043, 0xFFCA28, 0xFFF3E0}, // Sunset orange & amber
            {0xB388FF, 0x7C4DFF, 0xEDE7F6}  // Royal violet & starlight
    };
    private static final int[][] FIREWORK_FADES = {
            {0xFFFFFF, 0xFFE082},
            {0xE1F5FE, 0x82B1FF},
            {0xFCE4EC, 0xFFD180},
            {0xFFFFFF, 0xB9F6CA},
            {0xFFF8E1, 0xFF8A65},
            {0xFFFFFF, 0x80D8FF}
    };
    private static final FireworkExplosionComponent.Type[] FIREWORK_SHAPES = {
            FireworkExplosionComponent.Type.LARGE_BALL,
            FireworkExplosionComponent.Type.STAR,
            FireworkExplosionComponent.Type.BURST,
            FireworkExplosionComponent.Type.SMALL_BALL
    };

    private static final class ClientFirework {
        double x, y, z;
        double vx, vy, vz;
        int ageTicks;
        final int fuseTicks;
        final int paletteIdx;
        final FireworkExplosionComponent.Type shape;
        final boolean doubleBurst;

        ClientFirework(double x, double y, double z, double vx, double vy, double vz,
                       int fuseTicks, int paletteIdx, FireworkExplosionComponent.Type shape, boolean doubleBurst) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.fuseTicks = fuseTicks;
            this.paletteIdx = paletteIdx;
            this.shape = shape;
            this.doubleBurst = doubleBurst;
        }
    }

    private final List<ClientFirework> activeFireworks = new ArrayList<>();
    private int nextFireworkCooldownTicks;
    private int fireworkSequence;
    private int fireworksLaunchedTotal;
    private int fireworksBurstTotal;

    public MvpOutroModule() {
        super(Category.RENDER, "MVP", "FreeLook-style orbital camera sweep into a random PlayerMotion wheel emote on victory.");
    }

    public static MvpOutroModule active() {
        if (!Client.INSTANCE.started || Client.INSTANCE.moduleManager == null) return null;
        return Client.INSTANCE.moduleManager.getModule(MvpOutroModule.class);
    }

    public static boolean isActiveCamera() {
        MvpOutroModule mod = active();
        return mod != null && mod.isCameraActive();
    }

    public static boolean shouldHideHud() {
        MvpOutroModule mod = active();
        return mod != null && mod.isCameraActive() && mod.cinematicHud.value;
    }

    @Override
    public void onEnable() {
        if (!Client.INSTANCE.started || client.player == null) return;
        if (Client.INSTANCE.moduleManager.isToggleSoundSuppressed()) return;
        if (playOnEnable.value && client.currentScreen == null) {
            trigger();
        }
    }

    @Override
    public void onDisable() {
        clearVictorySignals();
        stopCinematic(true);
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        clearVictorySignals();
        stopCinematic(true);
    }

    private void clearVictorySignals() {
        this.lastAutoPlaySignalMs = 0L;
        this.lastVictorySignalMs = 0L;
    }

    /** Closes ClickGUI (if open) and starts the MVP outro immediately. */
    public void triggerPreview() {
        if (client == null || client.player == null) return;
        client.send(() -> {
            if (client.currentScreen != null) client.setScreen(null);
            if (!enabled) setEnabled(true);
            trigger();
        });
    }

    /** Starts the full behind -> front sweep + emote showcase + sweep-out outro. */
    public boolean trigger() {
        return trigger(resolveSelectedEmote());
    }

    public boolean trigger(EmoteDefinition emote) {
        if (client == null || client.player == null || emote == null) return false;

        // Preload action & props right away so there is zero hitch when the camera reaches the front.
        PlayerMotionLibrary.INSTANCE.action(emote);
        for (EmoteDefinition.Prop prop : emote.props) {
            PlayerMotionLibrary.INSTANCE.prop(prop);
        }

        if (phase == Phase.IDLE && client.options != null) {
            savedPerspective = client.options.getPerspective();
        }
        if (client.options != null && client.options.getPerspective() == Perspective.FIRST_PERSON) {
            client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
        }

        // Align body yaw cleanly so front-view (anchorYaw + 180) looks straight at the player's face.
        float yaw = client.player.getYaw();
        client.player.setBodyYaw(yaw);
        client.player.lastBodyYaw = yaw;
        client.player.setHeadYaw(yaw);
        client.player.lastHeadYaw = yaw;

        long startNs = System.nanoTime();
        long sweepInMs = effectiveSweepInMs();
        this.anchorYaw = yaw;
        this.startPitch = MathHelper.clamp(client.player.getPitch(), -20.0f, 35.0f);
        this.orbitSign = orbitDirection.value.equals("Left") ? -1.0f : 1.0f;
        this.pendingEmote = emote;
        // Start the emote synchronously with the camera sweep so motion begins immediately.
        this.playingEmote = emote;
        this.lastPickedEmoteId = emote.id;
        long remainingNonLoopMs = Math.max(0L, emote.playLengthMs() - sweepInMs);
        this.showcaseDurationMs = emote.looping
                ? Math.round(showcaseCap.value * 1000.0f)
                : Math.max(600L, Math.min(remainingNonLoopMs, Math.round(showcaseCap.value * 1000.0f)));
        this.phase = Phase.SWEEP_IN;
        this.phaseStartNs = startNs;
        this.emoteStartNs = startNs;
        this.activeFireworks.clear();
        this.fireworkSequence = 0;
        this.nextFireworkCooldownTicks = 10;
        if (victoryFireworks.value && client.world != null) {
            // Immediate opening twin-flank celebration salvo
            launchClientFirework(-1);
            launchClientFirework(1);
        }
        return true;
    }

    public void stopCinematic(boolean restorePerspective) {
        this.phase = Phase.IDLE;
        this.pendingEmote = null;
        this.playingEmote = null;
        this.emoteStartNs = 0L;
        this.activeFireworks.clear();
        this.nextFireworkCooldownTicks = 0;
        if (restorePerspective && savedPerspective != null && client != null && client.options != null) {
            client.options.setPerspective(savedPerspective);
        }
        savedPerspective = null;
    }

    public int fireworksLaunchedCount() {
        return fireworksLaunchedTotal;
    }

    public int fireworksBurstCount() {
        return fireworksBurstTotal;
    }

    public boolean isCameraActive() {
        return phase != Phase.IDLE && client != null && client.player != null;
    }

    public Phase currentPhase() {
        return phase;
    }

    public EmoteDefinition activeEmote() {
        return playingEmote;
    }

    public float currentEmoteFrame() {
        if (playingEmote == null || emoteStartNs == 0L) return 0.0f;
        long elapsedMs = Math.max(0L, (System.nanoTime() - emoteStartNs) / 1_000_000L);
        if (playingEmote.looping) {
            elapsedMs %= playingEmote.clipLengthMs();
        } else {
            elapsedMs = Math.min(elapsedMs, Math.max(0L, playingEmote.playLengthMs() - 1L));
        }
        return elapsedMs / 50.0f;
    }

    @Subscribe(priority = Priority.HIGH)
    public void onPacket(ReceivePacketEvent event) {
        if (!enabled || !autoTrigger.value || phase != Phase.IDLE || client.player == null) return;

        long now = System.currentTimeMillis();
        boolean updated = false;

        if (event.packet instanceof GameMessageS2CPacket msg && !msg.overlay() && msg.content() != null) {
            if (AutoPlayModule.findPlayCommand(msg.content()) != null) {
                lastAutoPlaySignalMs = now;
                updated = true;
            }
            if (matchesVictoryText(msg.content().getString())) {
                lastVictorySignalMs = now;
                updated = true;
            }
        } else if (event.packet instanceof TitleS2CPacket title && title.text() != null) {
            if (matchesVictoryText(title.text().getString())) {
                lastVictorySignalMs = now;
                updated = true;
            }
        } else if (event.packet instanceof SubtitleS2CPacket sub && sub.text() != null) {
            if (matchesVictoryText(sub.text().getString())) {
                lastVictorySignalMs = now;
                updated = true;
            }
        } else if (event.packet instanceof OverlayMessageS2CPacket overlay && overlay.text() != null) {
            if (matchesVictoryText(overlay.text().getString())) {
                lastVictorySignalMs = now;
                updated = true;
            }
        }

        if (!updated) return;

        boolean hasGameEnd = lastAutoPlaySignalMs > 0L && (now - lastAutoPlaySignalMs) <= VICTORY_CORRELATION_WINDOW_MS;
        boolean hasVictory = lastVictorySignalMs > 0L && (now - lastVictorySignalMs) <= VICTORY_CORRELATION_WINDOW_MS;
        if (!hasGameEnd || !hasVictory) return;

        if (now - lastAutoTriggerMs < TRIGGER_COOLDOWN_MS) return;
        lastAutoTriggerMs = now;
        clearVictorySignals();
        client.execute(this::trigger);
    }

    @Subscribe(priority = Priority.LOWEST)
    public void onInput(InputEvent event) {
        if (!isCameraActive()) return;
        event.forward = 0.0F;
        event.strafe = 0.0F;
        event.jumping = false;
        event.sneaking = false;
    }

    @Subscribe(priority = Priority.LOWEST)
    public void onMove(MoveEvent event) {
        if (!isCameraActive()) return;
        event.setX(0.0D);
        event.setZ(0.0D);
        if (event.getY() > 0.0D) {
            event.setY(0.0D);
        }
    }

    @Subscribe(priority = Priority.LOWEST)
    public void onJump(JumpEvent event) {
        if (!isCameraActive()) return;
        event.cancel();
    }

    @Subscribe
    public void onTick(EndTickEvent event) {
        if (phase == Phase.IDLE) return;
        if (client.player == null || !client.player.isAlive()) {
            stopCinematic(true);
            return;
        }
        // Lock player horizontal movement and body facing cleanly while MVP outro is playing.
        client.player.setSprinting(false);
        var vel = client.player.getVelocity();
        if (vel.x != 0.0D || vel.z != 0.0D || vel.y > 0.0D) {
            client.player.setVelocity(0.0D, Math.min(0.0D, vel.y), 0.0D);
        }
        client.player.setBodyYaw(anchorYaw);
        advanceTimeline(System.nanoTime());
        if (phase != Phase.IDLE) {
            tickClientFireworks();
        }
    }

    private void tickClientFireworks() {
        if (client == null || client.world == null || client.player == null) {
            activeFireworks.clear();
            return;
        }

        if (victoryFireworks.value && (phase == Phase.SWEEP_IN || phase == Phase.SHOWCASE)) {
            if (nextFireworkCooldownTicks <= 0) {
                if (activeFireworks.size() < 3) {
                    int side = (fireworkSequence & 1) == 0 ? -1 : 1;
                    launchClientFirework(side);
                }
                nextFireworkCooldownTicks = ThreadLocalRandom.current().nextInt(12, 19);
            } else {
                nextFireworkCooldownTicks--;
            }
        }

        Iterator<ClientFirework> it = activeFireworks.iterator();
        while (it.hasNext()) {
            ClientFirework fw = it.next();
            fw.ageTicks++;
            fw.x += fw.vx;
            fw.y += fw.vy;
            fw.z += fw.vz;
            fw.vy = Math.min(0.46D, fw.vy * 1.035D);

            // Sparkling rising rocket trail
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            for (int i = 0; i < 2; i++) {
                client.world.addParticleClient(
                        ParticleTypes.FIREWORK,
                        fw.x + (rng.nextDouble() - 0.5D) * 0.08D,
                        fw.y - i * 0.10D,
                        fw.z + (rng.nextDouble() - 0.5D) * 0.08D,
                        (rng.nextDouble() - 0.5D) * 0.04D,
                        -0.06D - rng.nextDouble() * 0.04D,
                        (rng.nextDouble() - 0.5D) * 0.04D
                );
            }
            if ((fw.ageTicks & 1) == 0) {
                client.world.addParticleClient(
                        ParticleTypes.END_ROD,
                        fw.x, fw.y, fw.z,
                        (rng.nextDouble() - 0.5D) * 0.025D,
                        -0.03D,
                        (rng.nextDouble() - 0.5D) * 0.025D
                );
            }

            if (fw.ageTicks >= fw.fuseTicks) {
                burstClientFirework(fw);
                it.remove();
            }
        }
    }

    private void launchClientFirework(int sideHint) {
        if (client == null || client.world == null || client.player == null) return;
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        double yawRad = Math.toRadians(anchorYaw);
        // Forward is the direction player faces; back is behind the player (visible behind them in front hero camera)
        double fwdX = -Math.sin(yawRad);
        double fwdZ = Math.cos(yawRad);
        double rightX = -fwdZ;
        double rightZ = fwdX;

        double backDist = 6.8D + rng.nextDouble() * 3.4D;
        double lateral = sideHint == 0
                ? (rng.nextDouble() - 0.5D) * 4.0D
                : sideHint * (3.6D + rng.nextDouble() * 3.6D);

        double startX = client.player.getX() - fwdX * backDist + rightX * lateral;
        double startY = client.player.getY() + 0.40D;
        double startZ = client.player.getZ() - fwdZ * backDist + rightZ * lateral;

        int fuseTicks = rng.nextInt(12, 17);
        // Frame explosions cleanly on left/right flanks behind the player without obscuring the top title
        double targetRise = 3.6D + rng.nextDouble() * 2.4D;
        double vy = targetRise / (fuseTicks * 1.22D);
        double vx = (rng.nextDouble() - 0.5D) * 0.05D + rightX * (sideHint * 0.035D);
        double vz = (rng.nextDouble() - 0.5D) * 0.05D + rightZ * (sideHint * 0.035D);

        int paletteIdx = (fireworkSequence + rng.nextInt(FIREWORK_PALETTES.length)) % FIREWORK_PALETTES.length;
        FireworkExplosionComponent.Type shape = FIREWORK_SHAPES[(fireworkSequence + 1) % FIREWORK_SHAPES.length];
        boolean doubleBurst = (fireworkSequence % 3 == 0);
        fireworkSequence++;
        fireworksLaunchedTotal++;

        activeFireworks.add(new ClientFirework(startX, startY, startZ, vx, vy, vz, fuseTicks, paletteIdx, shape, doubleBurst));
        client.world.playSoundClient(
                startX, startY, startZ,
                SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH,
                SoundCategory.AMBIENT,
                0.35f,
                0.95f + rng.nextFloat() * 0.25f,
                false
        );
    }

    private void burstClientFirework(ClientFirework fw) {
        if (client == null || client.world == null) return;
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int[] primary = FIREWORK_PALETTES[fw.paletteIdx];
        int[] fade = FIREWORK_FADES[fw.paletteIdx];

        List<FireworkExplosionComponent> explosions = new ArrayList<>(2);
        explosions.add(new FireworkExplosionComponent(
                fw.shape,
                IntList.of(primary),
                IntList.of(fade),
                true,
                true
        ));
        if (fw.doubleBurst) {
            int secondaryIdx = (fw.paletteIdx + 2) % FIREWORK_PALETTES.length;
            explosions.add(new FireworkExplosionComponent(
                    FireworkExplosionComponent.Type.SMALL_BALL,
                    IntList.of(FIREWORK_PALETTES[secondaryIdx]),
                    IntList.of(0xFFFFFF),
                    true,
                    true
            ));
        }

        client.world.addFireworkParticle(
                fw.x, fw.y, fw.z,
                fw.vx * 0.25D, fw.vy * 0.15D, fw.vz * 0.25D,
                explosions
        );
        fireworksBurstTotal++;

        boolean large = fw.shape == FireworkExplosionComponent.Type.LARGE_BALL
                || fw.shape == FireworkExplosionComponent.Type.STAR;
        client.world.playSoundClient(
                fw.x, fw.y, fw.z,
                large ? SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST : SoundEvents.ENTITY_FIREWORK_ROCKET_BLAST,
                SoundCategory.AMBIENT,
                0.55f,
                0.92f + rng.nextFloat() * 0.22f,
                false
        );
        client.world.playSoundClient(
                fw.x, fw.y, fw.z,
                SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE,
                SoundCategory.AMBIENT,
                0.42f,
                1.05f + rng.nextFloat() * 0.20f,
                false
        );
    }

    private long effectiveSweepInMs() {
        float scale = Math.max(0.25f, cameraSpeed.value);
        return Math.max(300L, Math.round((sweepSeconds.value * 1000.0f) / scale));
    }

    private long effectiveSweepOutMs() {
        return Math.max(350L, Math.round(effectiveSweepInMs() * 0.90f));
    }

    private void advanceTimeline(long nowNs) {
        if (phase == Phase.IDLE) return;
        long elapsedMs = Math.max(0L, (nowNs - phaseStartNs) / 1_000_000L);
        long sweepInMs = effectiveSweepInMs();
        long sweepOutMs = effectiveSweepOutMs();

        if (phase == Phase.SWEEP_IN) {
            if (playingEmote == null && pendingEmote != null) {
                playingEmote = pendingEmote;
                emoteStartNs = phaseStartNs;
            }
            if (elapsedMs >= sweepInMs) {
                phase = Phase.SHOWCASE;
                phaseStartNs = nowNs;
            }
        } else if (phase == Phase.SHOWCASE) {
            // End immediately once the emote showcase finishes — no post-emote SWEEP_OUT return orbit!
            if (elapsedMs >= showcaseDurationMs) {
                stopCinematic(true);
            }
        } else if (phase == Phase.SWEEP_OUT) {
            stopCinematic(true);
        }
    }

    /**
     * Evaluates the smooth frame-rate-independent camera pose for {@link io.github.sst.remake.mixin.MixinCamera}.
     */
    public CameraShot sampleCamera() {
        if (phase == Phase.IDLE || client == null || client.player == null) return null;
        long nowNs = System.nanoTime();
        advanceTimeline(nowNs);
        if (phase == Phase.IDLE) return null;

        long elapsedMs = Math.max(0L, (nowNs - phaseStartNs) / 1_000_000L);
        long sweepInMs = effectiveSweepInMs();
        long sweepOutMs = effectiveSweepOutMs();

        float frontDist = heroDistance.value;
        float startDist = 4.25f;
        float heroPitch = -1.5f;
        float heroPivotY = -0.38f;
        float showcaseStartDeg = 168.0f;
        float showcaseEndDeg = 196.0f;

        return switch (phase) {
            case SWEEP_IN -> {
                float t = MathHelper.clamp((float) elapsedMs / (float) sweepInMs, 0.0f, 1.0f);
                float ease = evalSweepCurve(t, true);
                float speedPulse = sampleCurveSpeed(t, true); // Peaks during the mid-orbit whip pass
                float arcBump = (float) Math.sin(ease * Math.PI);

                float orbitDeg = MathHelper.lerp(ease, 0.0f, showcaseStartDeg);
                float yaw = anchorYaw + orbitSign * orbitDeg;
                float pitch = MathHelper.lerp(ease, startPitch, heroPitch) + arcBump * 4.2f;
                float dist = MathHelper.lerp(ease, startDist, frontDist) + arcBump * (0.58f + speedPulse * 0.22f);
                float pivotY = MathHelper.lerp(ease, 0.0f, heroPivotY);
                float vertical = arcBump * 0.15f;
                float lateral = orbitSign * arcBump * (0.12f + speedPulse * 0.08f);
                float fovOffset = MathHelper.lerp(ease, 0.0f, -7.5f) + speedPulse * 2.2f;
                float barWeight = cubicBezier(0.25f, 0.10f, 0.25f, 1.0f, t);
                yield new CameraShot(yaw, pitch, dist, pivotY, vertical, lateral, fovOffset, barWeight);
            }
            case SHOWCASE -> {
                float speedScale = Math.max(0.25f, cameraSpeed.value);
                float t = MathHelper.clamp(((float) elapsedMs / (float) Math.max(1L, showcaseDurationMs)) * speedScale, 0.0f, 1.0f);
                // Non-linear ease-out drift: carries soft inertia from SWEEP_IN, then slows into a dramatic hero hover.
                float drift = cubicBezier(0.18f, 0.82f, 0.26f, 1.0f, t);
                float breathe = (float) Math.sin(t * Math.PI);

                float orbitDeg = MathHelper.lerp(drift, showcaseStartDeg, showcaseEndDeg);
                float yaw = anchorYaw + orbitSign * orbitDeg;
                float pitch = heroPitch - breathe * 2.6f;
                float dist = MathHelper.lerp(drift, frontDist, Math.max(2.60f, frontDist - 0.42f));
                float pivotY = heroPivotY - breathe * 0.05f;
                float vertical = -breathe * 0.04f;
                float lateral = 0.0f;
                float fovOffset = -7.5f - breathe * 2.4f;
                yield new CameraShot(yaw, pitch, dist, pivotY, vertical, lateral, fovOffset, 1.0f);
            }
            case SWEEP_OUT -> {
                float t = MathHelper.clamp((float) elapsedMs / (float) sweepOutMs, 0.0f, 1.0f);
                float ease = evalSweepCurve(t, false);
                float speedPulse = sampleCurveSpeed(t, false);
                float arcBump = (float) Math.sin(ease * Math.PI);

                // Non-linear exit ramp: gently detaches, accelerates around the back flank, and softly locks behind.
                float orbitDeg = MathHelper.lerp(ease, showcaseEndDeg, 360.0f);
                float yaw = anchorYaw + orbitSign * orbitDeg;
                float pitch = MathHelper.lerp(ease, heroPitch, startPitch) + arcBump * 3.4f;
                float dist = MathHelper.lerp(ease, Math.max(2.60f, frontDist - 0.42f), startDist) + arcBump * (0.45f + speedPulse * 0.18f);
                float pivotY = MathHelper.lerp(ease, heroPivotY, 0.0f);
                float vertical = arcBump * 0.11f;
                float lateral = -orbitSign * arcBump * (0.10f + speedPulse * 0.06f);
                float fovOffset = MathHelper.lerp(ease, -7.5f, 0.0f) + speedPulse * 1.6f;
                float barWeight = 1.0f - cubicBezier(0.45f, 0.0f, 0.25f, 1.0f, t);
                yield new CameraShot(yaw, pitch, dist, pivotY, vertical, lateral, fovOffset, barWeight);
            }
            case IDLE -> null;
        };
    }

    public float currentFovOffset() {
        CameraShot shot = sampleCamera();
        return shot == null ? 0.0f : shot.fovOffset;
    }

    @Subscribe
    public void onRender2D(RenderClient2DEvent event) {
        if (!cinematicHud.value || !isCameraActive() || client.options.hudHidden) return;
        CameraShot shot = sampleCamera();
        if (shot == null || shot.cinemaWeight <= 0.01f) return;

        int w = io.github.sst.remake.processor.impl.HudProcessor.hudWidth();
        float weight = MathHelper.clamp(shot.cinemaWeight, 0.0f, 1.0f);

        int accent = MonetModule.amount() > 0.01f
                ? MonetModule.color(AlbumPalette.Role.GLOW)
                : new Color(245, 200, 88).getRGB();

        float titleAlpha = phase == Phase.SHOWCASE
                ? MathHelper.clamp((System.nanoTime() - phaseStartNs) / 420_000_000.0f, 0.0f, 1.0f)
                : (phase == Phase.SWEEP_OUT ? MathHelper.clamp(weight * 1.4f - 0.4f, 0.0f, 1.0f) : MathHelper.clamp((weight - 0.68f) / 0.32f, 0.0f, 1.0f));
        if (titleAlpha <= 0.02f) return;

        String playerName = client.player.getName().getString();
        String emoteTitle = (playingEmote != null ? playingEmote : pendingEmote) != null
                ? (playingEmote != null ? playingEmote.displayName : pendingEmote.displayName)
                : "Victory";

        float reveal = easeOutCubic(titleAlpha);
        float centerX = w * 0.5f;
        float topY = 26.0f - (1.0f - reveal) * 14.0f;

        // Top-center original layout (no black letterbox bars):
        // Row 1: [MVP]  VICTORY · <EMOTE>
        // Row 2: <PlayerName>
        String badgeText = "MVP";
        String subText = "VICTORY  ·  " + emoteTitle.toUpperCase(Locale.ROOT);
        int badgeTextW = FontUtils.HELVETICA_LIGHT_18.getWidth(badgeText);
        int badgeW = badgeTextW + 18;
        int badgeH = 24;
        int gap = 12;
        int subW = FontUtils.HELVETICA_LIGHT_20.getWidth(subText);
        float row1TotalW = badgeW + gap + subW;
        float row1StartX = centerX - row1TotalW * 0.5f;

        // Soft translucent gold pill for "MVP"
        RenderUtils.drawSmoothRoundedRect(
                row1StartX,
                topY,
                (float) badgeW,
                (float) badgeH,
                5.0f,
                ColorHelper.applyAlpha(accent, 0.24f * titleAlpha)
        );
        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_18,
                row1StartX + badgeW * 0.5f + 0.8f,
                topY + badgeH * 0.5f + 0.8f,
                badgeText,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.42f * titleAlpha),
                FontAlignment.CENTER,
                FontAlignment.CENTER
        );
        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_18,
                row1StartX + badgeW * 0.5f,
                topY + badgeH * 0.5f,
                badgeText,
                ColorHelper.applyAlpha(accent, 0.96f * titleAlpha),
                FontAlignment.CENTER,
                FontAlignment.CENTER
        );

        // "VICTORY · <EMOTE>" next to the MVP pill
        float subX = row1StartX + badgeW + gap;
        float subCenterY = topY + badgeH * 0.5f;
        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_20,
                subX + 1.0f,
                subCenterY + 1.0f,
                subText,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.45f * titleAlpha),
                FontAlignment.LEFT,
                FontAlignment.CENTER
        );
        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_20,
                subX,
                subCenterY,
                subText,
                ColorHelper.applyAlpha(new Color(238, 242, 248).getRGB(), 0.90f * titleAlpha),
                FontAlignment.LEFT,
                FontAlignment.CENTER
        );

        // Row 2: Crisp enlarged client-font Player Name centered right below Row 1
        float nameY = topY + badgeH + 26.0f;
        float nameScale = 1.65f * (1.08f - 0.08f * reveal);
        StateManager.pushMatrix();
        StateManager.translatef(centerX, nameY, 0.0f);
        StateManager.scalef(nameScale, nameScale, 1.0f);
        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_25,
                1.2f,
                1.4f,
                playerName,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.45f * titleAlpha),
                FontAlignment.CENTER,
                FontAlignment.CENTER
        );
        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_25,
                0.0f,
                0.0f,
                playerName,
                ColorHelper.applyAlpha(new Color(252, 253, 255).getRGB(), titleAlpha),
                FontAlignment.CENTER,
                FontAlignment.CENTER
        );
        StateManager.popMatrix();
    }

    public EmoteDefinition resolveSelectedEmote() {
        PlayerMotionLibrary library = PlayerMotionLibrary.INSTANCE;
        if (emotePreset.value.equals("Random Wheel")) {
            EmoteDefinition fromWheel = pickRandomWheelEmote(library);
            if (fromWheel != null) return fromWheel;
        }
        String slug = switch (emotePreset.value) {
            case "Superhero Landing" -> "superhero-landing";
            case "Fireworks" -> "fireworks";
            case "Aura Farmer" -> "aura-farmer";
            case "SIUU" -> "siuu";
            case "Break Dance" -> "break-dance";
            case "Backflip" -> "back-flip";
            case "Power" -> "power";
            case "Salute" -> "salute";
            default -> null;
        };
        if (slug != null) {
            EmoteDefinition emote = library.bySlug(slug);
            if (emote != null) return emote;
        }
        return pickRandomFallbackEmote(library);
    }

    private EmoteDefinition pickRandomWheelEmote(PlayerMotionLibrary library) {
        if (Client.INSTANCE.playerMotionStorage == null) return null;
        PlayerMotionModule pm = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(PlayerMotionModule.class)
                : null;
        int slotCount = pm != null
                ? Math.clamp(Math.round(pm.slots.value), 4, PlayerMotionStorage.MAX_SLOTS)
                : PlayerMotionStorage.MAX_SLOTS;

        List<EmoteDefinition> candidates = new ArrayList<>();
        for (int i = 0; i < slotCount; i++) {
            int id = Client.INSTANCE.playerMotionStorage.getSlot(i);
            if (id <= 0) continue;
            EmoteDefinition def = library.byId(id);
            if (def != null && !candidates.contains(def)) {
                candidates.add(def);
            }
        }
        if (candidates.isEmpty()) return null;
        if (candidates.size() > 1 && lastPickedEmoteId > 0) {
            candidates.removeIf(e -> e.id == lastPickedEmoteId);
        }
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    private EmoteDefinition pickRandomFallbackEmote(PlayerMotionLibrary library) {
        List<EmoteDefinition> candidates = new ArrayList<>();
        for (String slug : FALLBACK_EMOTE_SLUGS) {
            EmoteDefinition def = library.bySlug(slug);
            if (def != null) candidates.add(def);
        }
        if (candidates.isEmpty()) return library.bySlug("break-dance");
        if (candidates.size() > 1 && lastPickedEmoteId > 0) {
            candidates.removeIf(e -> e.id == lastPickedEmoteId);
        }
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    private static boolean matchesVictoryText(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String lower = raw.toLowerCase(Locale.ROOT);
        for (String key : VICTORY_KEYWORDS) {
            if (lower.contains(key)) return true;
        }
        return false;
    }

    private float evalSweepCurve(float t, boolean sweepIn) {
        return switch (motionCurve.value) {
            case "Quintic" -> easeInOutQuint(t);
            case "Expo" -> easeInOutExpo(t);
            case "Quartic" -> easeInOutQuart(t);
            default -> sweepIn
                    ? cubicBezier(0.82f, 0.0f, 0.12f, 1.0f, t)
                    : cubicBezier(0.76f, 0.0f, 0.18f, 1.0f, t);
        };
    }

    /** Normalized [0..1] instantaneous angular velocity impulse for speed-coupled FOV & arc sway. */
    private float sampleCurveSpeed(float t, boolean sweepIn) {
        float dt = 0.015f;
        float a = evalSweepCurve(MathHelper.clamp(t - dt, 0.0f, 1.0f), sweepIn);
        float b = evalSweepCurve(MathHelper.clamp(t + dt, 0.0f, 1.0f), sweepIn);
        float deriv = (b - a) / (2.0f * dt);
        return MathHelper.clamp((deriv - 0.4f) / 2.8f, 0.0f, 1.0f);
    }

    private static float cubicBezier(float x1, float y1, float x2, float y2, float x) {
        if (x <= 0.0f) return 0.0f;
        if (x >= 1.0f) return 1.0f;
        float lo = 0.0f;
        float hi = 1.0f;
        for (int i = 0; i < 14; i++) {
            float mid = 0.5f * (lo + hi);
            if (evalBezier1D(x1, x2, mid) < x) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return evalBezier1D(y1, y2, 0.5f * (lo + hi));
    }

    private static float evalBezier1D(float p1, float p2, float u) {
        float inv = 1.0f - u;
        return 3.0f * inv * inv * u * p1 + 3.0f * inv * u * u * p2 + u * u * u;
    }

    private static float easeInOutQuint(float t) {
        return t < 0.5f ? 16.0f * t * t * t * t * t : 1.0f - (float) Math.pow(-2.0f * t + 2.0f, 5.0) / 2.0f;
    }

    private static float easeInOutQuart(float t) {
        return t < 0.5f ? 8.0f * t * t * t * t : 1.0f - (float) Math.pow(-2.0f * t + 2.0f, 4.0) / 2.0f;
    }

    private static float easeInOutExpo(float t) {
        if (t <= 0.0f) return 0.0f;
        if (t >= 1.0f) return 1.0f;
        return t < 0.5f
                ? (float) Math.pow(2.0, 20.0 * t - 10.0) * 0.5f
                : (2.0f - (float) Math.pow(2.0, -20.0 * t + 10.0)) * 0.5f;
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0f - t;
        return 1.0f - inv * inv * inv;
    }
}
