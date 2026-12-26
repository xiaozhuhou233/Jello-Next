package io.github.sst.remake.module.impl.render;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Priority;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.client.RenderClient2DEvent;
import io.github.sst.remake.event.impl.game.EndTickEvent;
import io.github.sst.remake.event.impl.window.KeyEvent;
import io.github.sst.remake.gui.screen.holder.PlayerMotionHolder;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ButtonSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import io.github.sst.remake.storage.impl.PlayerMotionStorage;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.playermotion.EmoteDefinition;
import io.github.sst.remake.util.playermotion.PlayerMotionLibrary;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import net.minecraft.client.option.Perspective;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.font.TrueTypeFont;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * PlayerMotion: plays the bundled Lunar Client BOBJ emotes on the local player.
 *
 * Hold the module keybind in game to open the direction wheel overlay. The
 * camera keeps working normally; the direction you turn away from the opening
 * view picks the sector. Releasing the key plays the selected emote.
 */
public final class PlayerMotionModule extends Module {
    private static final float DEAD_ZONE_DEGREES = 14.0F;
    private static final float WHEEL_FADE_MS = 90.0F;

    public final SliderSetting slots = new SliderSetting("Slots", "How many wheel sectors are active (4-8).", 8, 4, 8, 1);
    public final BooleanSetting autoThirdPerson = new BooleanSetting("Auto Third Person", "Show the emote in third person, then return to first person.", true);
    public final BooleanSetting random = new BooleanSetting("Random", "Continuously play random emotes from the wheel.", false);
    public final SliderSetting randomDelay = new SliderSetting("Random Delay", "Seconds between random wheel emotes.", 10, 3, 120, 1)
            .hide(() -> !random.value);
    public final ButtonSetting editWheel = new ButtonSetting("Wheel", "Assign emotes to the wheel slots.", "Edit Wheel...", this::openEditor);

    private boolean wheelOpen;
    private long wheelOpenNs;
    private float startYaw;
    private float startPitch;
    private int hoveredSlot = -1;

    private EmoteDefinition activeEmote;
    private long emoteStartNs;
    private boolean autoThirdPersonApplied;
    private long nextRandomMs;

    public PlayerMotionModule() {
        super(Category.RENDER, "PlayerMotion", "Lunar emotes on a hold-key direction wheel.");
    }

    @Override
    public void onEnable() {
        if (!Client.INSTANCE.started || client.player == null) return;
        if (Client.INSTANCE.moduleManager.isToggleSoundSuppressed()) return;
        openEditor();
    }

    @Override
    public void onDisable() {
        this.wheelOpen = false;
        this.hoveredSlot = -1;
        this.activeEmote = null;
        this.nextRandomMs = 0;
        restorePerspective();
    }

    /** While enabled the key is held for the wheel instead of toggling the module. */
    @Override
    public boolean suppressKeybindToggle() {
        return this.enabled;
    }

    public void openEditor() {
        if (client == null || client.player == null) return;
        client.send(() -> client.setScreen(new PlayerMotionHolder(Text.literal("PlayerMotion"))));
    }

    public EmoteDefinition activeEmote() {
        return activeEmote;
    }

    public boolean isWheelOpen() {
        return wheelOpen;
    }

    public float currentFrame() {
        if (activeEmote == null) return 0.0F;
        long elapsedMs = (System.nanoTime() - emoteStartNs) / 1_000_000L;
        if (activeEmote.looping) {
            elapsedMs %= activeEmote.clipLengthMs();
        }
        return elapsedMs / 50.0F;
    }

    public void play(EmoteDefinition emote) {
        if (emote == null) return;
        PlayerMotionLibrary.INSTANCE.action(emote);
        this.activeEmote = emote;
        this.emoteStartNs = System.nanoTime();
        applyThirdPerson();
    }

    public void stopEmote() {
        this.activeEmote = null;
        restorePerspective();
    }

    /** Switches to third person (back) for the emote when the player is in first person. */
    private void applyThirdPerson() {
        if (!autoThirdPerson.value || client.options == null) return;
        if (client.options.getPerspective() == Perspective.FIRST_PERSON) {
            client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
            autoThirdPersonApplied = true;
        }
    }

    /** Returns to first person after an auto-switched emote ends. */
    private void restorePerspective() {
        if (!autoThirdPersonApplied) return;
        autoThirdPersonApplied = false;
        if (client.options != null && client.options.getPerspective() == Perspective.THIRD_PERSON_BACK) {
            client.options.setPerspective(Perspective.FIRST_PERSON);
        }
    }

    private void playRandomWheelEmote() {
        int count = slotCount();
        int currentId = activeEmote == null ? 0 : activeEmote.id;
        List<Integer> candidates = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int id = Client.INSTANCE.playerMotionStorage.getSlot(i);
            if (id <= 0 || PlayerMotionLibrary.INSTANCE.byId(id) == null) continue;
            candidates.add(id);
        }
        if (candidates.isEmpty()) return;
        if (candidates.size() > 1) candidates.removeIf(id -> id == currentId);
        int chosen = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        EmoteDefinition emote = PlayerMotionLibrary.INSTANCE.byId(chosen);
        if (emote != null) play(emote);
    }

    private int slotCount() {
        return Math.clamp(Math.round(slots.value), 4, PlayerMotionStorage.MAX_SLOTS);
    }

    @Subscribe(priority = Priority.HIGHEST)
    public void onKeyEvent(KeyEvent event) {
        if (this.keycode == 0 || event.key != this.keycode) return;
        if (client.player == null || client.currentScreen != null) return;

        if (event.action == 1) {
            if (!wheelOpen) openWheel();
            event.cancel();
        } else if (event.action == 2) {
            event.cancel();
        } else if (event.action == 0) {
            if (wheelOpen) {
                finishWheel();
                event.cancel();
            }
        }
    }

    private void openWheel() {
        this.wheelOpen = true;
        this.wheelOpenNs = System.nanoTime();
        this.startYaw = client.player.getYaw();
        this.startPitch = client.player.getPitch();
        this.hoveredSlot = -1;
    }

    private void updateHoveredSlot() {
        if (!wheelOpen || client.player == null) return;
        float dyaw = MathHelper.wrapDegrees(client.player.getYaw() - startYaw);
        float dpitch = client.player.getPitch() - startPitch;
        float dx = dyaw;
        float dy = -dpitch;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < DEAD_ZONE_DEGREES) {
            hoveredSlot = -1;
            return;
        }
        float angle = (float) Math.toDegrees(Math.atan2(dx, dy));
        if (angle < 0.0F) angle += 360.0F;
        int count = slotCount();
        hoveredSlot = Math.round(angle / (360.0F / count)) % count;
    }

    private void finishWheel() {
        updateHoveredSlot();
        int index = hoveredSlot;
        wheelOpen = false;
        hoveredSlot = -1;
        if (index < 0) return;
        int id = Client.INSTANCE.playerMotionStorage.getSlot(index);
        if (id <= 0) return;
        EmoteDefinition emote = PlayerMotionLibrary.INSTANCE.byId(id);
        if (emote != null) play(emote);
    }

    @Subscribe
    public void onTick(EndTickEvent event) {
        if (client.player == null) {
            wheelOpen = false;
            hoveredSlot = -1;
            activeEmote = null;
            nextRandomMs = 0;
            restorePerspective();
            return;
        }

        if (wheelOpen) {
            if (client.currentScreen != null) {
                wheelOpen = false;
                hoveredSlot = -1;
            } else {
                updateHoveredSlot();
            }
        }

        if (activeEmote != null) {
            long elapsedMs = (System.nanoTime() - emoteStartNs) / 1_000_000L;
            if (!activeEmote.looping && elapsedMs >= activeEmote.playLengthMs()) {
                activeEmote = null;
                restorePerspective();
            } else if (activeEmote.stopOnMove && isMoving()) {
                activeEmote = null;
                restorePerspective();
            }
        }
        if (!autoThirdPerson.value) restorePerspective();

        if (random.value && client.currentScreen == null && !wheelOpen) {
            long now = System.currentTimeMillis();
            if (nextRandomMs == 0L) {
                nextRandomMs = now + Math.round(randomDelay.value) * 1000L;
            } else if (now >= nextRandomMs) {
                nextRandomMs = now + Math.round(randomDelay.value) * 1000L;
                playRandomWheelEmote();
            }
        } else {
            nextRandomMs = 0L;
        }
    }

    private boolean isMoving() {
        var player = client.player;
        if (player == null) return false;
        if (player.input != null) {
            var movement = player.input.getMovementInput();
            if (movement != null && movement.x * movement.x + movement.y * movement.y > 1.0E-4F) return true;
        }
        var velocity = player.getVelocity();
        return velocity.x * velocity.x + velocity.z * velocity.z > 4.0E-4;
    }

    @Subscribe
    public void onRender(RenderClient2DEvent event) {
        if (!wheelOpen || client.player == null || client.options.hudHidden) return;
        renderWheel();
    }

    private void renderWheel() {
        int screenW = io.github.sst.remake.processor.impl.HudProcessor.hudWidth();
        int screenH = io.github.sst.remake.processor.impl.HudProcessor.hudHeight();
        float cx = screenW / 2.0F;
        float cy = screenH / 2.0F;
        float radius = Math.clamp(Math.min(screenW, screenH) * 0.24F, 96.0F, 190.0F);

        long elapsedMs = (System.nanoTime() - wheelOpenNs) / 1_000_000L;
        float alpha = Math.clamp(elapsedMs / WHEEL_FADE_MS, 0.0F, 1.0F);
        if (alpha <= 0.0F) return;

        int count = slotCount();
        int white = ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, alpha);
        int dim = ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.5F * alpha);
        int accent = ColorHelper.applyAlpha(ClientColors.AQUA, alpha);

        RenderUtils.drawFilledArc(cx, cy, radius, ColorHelper.applyAlpha(ClientColors.BLACK, 0.55F * alpha));

        if (hoveredSlot >= 0) {
            float halfSector = 180.0F / count;
            float centerAngle = hoveredSlot * (360.0F / count);
            drawWedge(cx, cy, radius - 2.0F, centerAngle - halfSector, centerAngle + halfSector,
                    ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.18F * alpha));
        }

        drawRing(cx, cy, radius, ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.28F * alpha));

        if (count > 1) {
            drawDividers(cx, cy, radius, count, ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.18F * alpha));
        }

        PlayerMotionStorage storage = Client.INSTANCE.playerMotionStorage;
        PlayerMotionLibrary library = PlayerMotionLibrary.INSTANCE;
        TrueTypeFont slotFont = FontUtils.HELVETICA_LIGHT_18;
        int maxLabelWidth = (int) (radius * 0.9F);

        for (int i = 0; i < count; i++) {
            double rad = Math.toRadians(i * (360.0F / count));
            float px = cx + (float) Math.sin(rad) * radius * 0.64F;
            float py = cy - (float) Math.cos(rad) * radius * 0.64F;
            EmoteDefinition emote = library.byId(storage.getSlot(i));
            boolean selected = i == hoveredSlot;
            String label = fit(slotFont, emote != null ? emote.displayName : "Empty", maxLabelWidth);
            RenderUtils.drawString(
                    slotFont, px, py, label,
                    emote == null ? dim : (selected ? accent : white),
                    FontAlignment.CENTER, FontAlignment.CENTER
            );
        }

        if (hoveredSlot >= 0) {
            EmoteDefinition emote = library.byId(storage.getSlot(hoveredSlot));
            if (emote != null) {
                String caption = emote.displayName;
                TrueTypeFont font = FontUtils.HELVETICA_LIGHT_20;
                int textW = font.getWidth(caption);
                float boxW = textW + 22.0F;
                float boxX = cx - boxW / 2.0F;
                float boxY = cy - radius - 40.0F;
                RenderUtils.drawRoundedRect(boxX, boxY, boxW, 26.0F, 13.0F,
                        ColorHelper.applyAlpha(ClientColors.BLACK, 0.72F * alpha));
                RenderUtils.drawString(font, cx, boxY + 13.0F, caption, white,
                        FontAlignment.CENTER, FontAlignment.CENTER);
            }
        }
    }

    public static void drawWedge(float cx, float cy, float radius, float startDeg, float endDeg, int color) {
        int steps = Math.max(4, Math.round((endDeg - startDeg) / 4.0F));
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        float a = ((color >> 24) & 0xFF) / 255.0F;

        StateManager.disableTexture();
        StateManager.enableBlend();
        StateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        StateManager.color4f(r, g, b, a);
        StateManager.begin(GL11.GL_TRIANGLE_FAN);
        StateManager.vertex2f(cx, cy);
        for (int i = 0; i <= steps; i++) {
            double rad = Math.toRadians(startDeg + (endDeg - startDeg) * i / steps);
            StateManager.vertex2f(cx + (float) Math.sin(rad) * radius, cy - (float) Math.cos(rad) * radius);
        }
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    public static void drawRing(float cx, float cy, float radius, int color) {
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        float a = ((color >> 24) & 0xFF) / 255.0F;
        int steps = 72;

        StateManager.disableTexture();
        StateManager.enableBlend();
        StateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        StateManager.color4f(r, g, b, a);
        StateManager.begin(GL11.GL_LINE_LOOP);
        for (int i = 0; i < steps; i++) {
            double rad = Math.toRadians(i * 360.0F / steps);
            StateManager.vertex2f(cx + (float) Math.sin(rad) * radius, cy - (float) Math.cos(rad) * radius);
        }
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    public static void drawDividers(float cx, float cy, float radius, int count, int color) {
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        float a = ((color >> 24) & 0xFF) / 255.0F;

        StateManager.disableTexture();
        StateManager.enableBlend();
        StateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        StateManager.color4f(r, g, b, a);
        StateManager.begin(GL11.GL_LINES);
        for (int i = 0; i < count; i++) {
            double rad = Math.toRadians((i + 0.5F) * (360.0F / count));
            StateManager.vertex2f(cx, cy);
            StateManager.vertex2f(cx + (float) Math.sin(rad) * radius, cy - (float) Math.cos(rad) * radius);
        }
        StateManager.end();
        StateManager.enableTexture();
        StateManager.disableBlend();
    }

    public static String fit(TrueTypeFont font, String text, int maxWidth) {
        if (text == null) return "";
        if (font.getWidth(text) <= maxWidth) return text;
        String trimmed = text;
        while (trimmed.length() > 1 && font.getWidth(trimmed + "..") > maxWidth) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed + "..";
    }
}
