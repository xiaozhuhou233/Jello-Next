package io.github.sst.remake.util.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.window.MouseButtonEvent;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Manages draggable HUD widget positions while ChatScreen is open, including:
 * - Free positioning anywhere on screen.
 * - Magnetic left-edge snapping aligned with the Sigma Jello watermark column (x = 10, starting at y = 99).
 * - Smooth vertical reordering of any widgets docked in the left column.
 * - Persistence in client config.json under "HudLayout".
 */
public final class HudLayoutManager implements IMinecraft {
    public static final int LEFT_DOCK_X = 10;
    public static final int LEFT_DOCK_TOP_Y = 99;
    public static final int DOCK_GAP = 10;
    public static final int SNAP_ENTER_THRESHOLD_X = 16;
    public static final int SNAP_EXIT_THRESHOLD_X = 28;
    private static final int CHAT_INPUT_GUARD_PX = 42;

    public static final class WidgetSlot {
        public final String id;
        public boolean dockedLeft;
        public int dockOrder;
        public boolean hasCustomPos;
        public float freeX;
        public float freeY;
        public boolean hasNormPos;
        public float normX;
        public float normY;

        // Per-frame runtime layout state
        public int lastX;
        public int lastY;
        public int lastW;
        public int lastH;
        public float animatedY;
        public boolean animatedYInit;
        public long visibleFrame = -100L;
        public long stackComputedFrame = -100L;
        public int computedStackY;

        WidgetSlot(String id, boolean defaultDockedLeft, int defaultDockOrder) {
            this.id = id;
            this.dockedLeft = defaultDockedLeft;
            this.dockOrder = defaultDockOrder;
        }
    }

    private final Map<String, WidgetSlot> slots = new LinkedHashMap<>();

    private long frameCounter = 0L;
    private long lastFrameNs = 0L;
    private int currentWinW = 1280;
    private int currentWinH = 720;
    private float currentHudScale = 1.0F;
    private int nextNewDockY = LEFT_DOCK_TOP_Y;

    private String draggingId = null;
    private float dragGrabOffsetX = 0.0F;
    private float dragGrabOffsetY = 0.0F;
    private boolean dragSnappedLeft = false;
    private int snapPreviewY = LEFT_DOCK_TOP_Y;
    private float snapRailAlpha = 0.0F;

    public HudLayoutManager() {
        registerDefault("MiniMap", true, 0);
        registerDefault("TabGui", true, 1);
        registerDefault("KeyStrokes", true, 2);
        registerDefault("Coords", true, 3);
        registerDefault("TargetHUD", false, 10);
        registerDefault("Compass", false, 11);
        registerDefault("RearView", false, 12);
        registerDefault("ActiveMods", false, 13);
    }

    private void registerDefault(String id, boolean dockedLeft, int dockOrder) {
        slots.put(id, new WidgetSlot(id, dockedLeft, dockOrder));
    }

    public WidgetSlot getOrCreateSlot(String id) {
        return slots.computeIfAbsent(id, key -> new WidgetSlot(key, false, slots.size() + 20));
    }

    public boolean isDockedLeft(String id) {
        WidgetSlot slot = slots.get(id);
        return slot != null && slot.dockedLeft;
    }

    public boolean hasCustomPosition(String id) {
        WidgetSlot slot = slots.get(id);
        return slot != null && (slot.hasCustomPos || slot.dockedLeft);
    }

    public boolean isDragging() {
        return draggingId != null;
    }

    public String getDraggingId() {
        return draggingId;
    }

    public void resetWidget(String id) {
        WidgetSlot slot = slots.get(id);
        if (slot == null) return;
        slot.hasCustomPos = false;
        slot.hasNormPos = false;
        slot.dockedLeft = "MiniMap".equals(id) || "TabGui".equals(id) || "KeyStrokes".equals(id) || "Coords".equals(id);
    }

    public void beginFrame(int winW, int winH) {
        beginFrame(winW, winH, 1.0F);
    }

    public void beginFrame(int winW, int winH, float hudScale) {
        frameCounter++;
        currentHudScale = MathHelper.clamp(hudScale, 0.50F, 1.80F);
        currentWinW = Math.max(1, winW);
        currentWinH = Math.max(1, winH);

        long nowNs = System.nanoTime();
        float dt = lastFrameNs == 0L
                ? 0.016F
                : MathHelper.clamp((nowNs - lastFrameNs) / 1_000_000_000.0F, 0.001F, 0.08F);
        lastFrameNs = nowNs;

        boolean inChat = client.currentScreen instanceof ChatScreen;
        if (!inChat && draggingId != null) {
            finishDrag(true);
        }

        if (inChat && draggingId != null) {
            float mouseX = (float) client.mouse.getX() / currentHudScale;
            float mouseY = (float) client.mouse.getY() / currentHudScale;
            updateDragPosition(draggingId, mouseX - dragGrabOffsetX, mouseY - dragGrabOffsetY);
        }

        computeDockedStack(dt);

        float targetRailAlpha = (inChat && draggingId != null && dragSnappedLeft) ? 1.0F : 0.0F;
        float railLerp = 1.0F - (float) Math.exp(-16.0 * dt);
        snapRailAlpha += (targetRailAlpha - snapRailAlpha) * railLerp;
    }

    private void updateDragPosition(String id, float rawX, float rawY) {
        WidgetSlot dragged = getOrCreateSlot(id);
        int w = Math.max(24, dragged.lastW);
        int h = Math.max(20, dragged.lastH);

        float clampedX = MathHelper.clamp(rawX, 0.0F, Math.max(0.0F, currentWinW - w));
        float clampedY = MathHelper.clamp(rawY, 0.0F, Math.max(0.0F, currentWinH - h));

        // Left watermark column dock is optional and only applies in classic Jello mode below the watermark.
        // Dragging horizontally past x > 38, upward into y < 85, or anywhere in Jello Next releases freely!
        boolean allowWatermarkDock = !io.github.sst.remake.module.impl.gui.VisualThemeModule.isAetheris()
                && !id.startsWith("Aetheris");
        boolean inVerticalDockZone = clampedY >= LEFT_DOCK_TOP_Y - 14.0F;

        if (!allowWatermarkDock || !inVerticalDockZone) {
            dragSnappedLeft = false;
        } else if (dragSnappedLeft) {
            if (Math.abs(rawX - LEFT_DOCK_X) > SNAP_EXIT_THRESHOLD_X) {
                dragSnappedLeft = false;
            }
        } else {
            if (Math.abs(rawX - LEFT_DOCK_X) <= SNAP_ENTER_THRESHOLD_X) {
                dragSnappedLeft = true;
            }
        }

        if (dragSnappedLeft) {
            dragged.dockedLeft = true;
            dragged.hasCustomPos = true;
            dragged.hasNormPos = false;
            dragged.freeX = LEFT_DOCK_X;
            dragged.freeY = clampedY;
            reorderDockedByVerticalPosition(dragged);
        } else {
            dragged.dockedLeft = false;
            dragged.hasCustomPos = true;
            dragged.freeX = clampedX;
            dragged.freeY = clampedY;
            float availW = Math.max(1.0F, currentWinW - w);
            float availH = Math.max(1.0F, currentWinH - h);
            dragged.normX = MathHelper.clamp(clampedX / availW, 0.0F, 1.0F);
            dragged.normY = MathHelper.clamp(clampedY / availH, 0.0F, 1.0F);
            dragged.hasNormPos = true;
        }
    }

    private void reorderDockedByVerticalPosition(WidgetSlot dragged) {
        List<WidgetSlot> others = new ArrayList<>();
        for (WidgetSlot slot : slots.values()) {
            if (slot == dragged) continue;
            if (!slot.dockedLeft) continue;
            if (slot.visibleFrame >= frameCounter - 2L) {
                others.add(slot);
            }
        }
        others.sort(Comparator.comparingInt(s -> s.dockOrder));

        int draggedH = Math.max(20, dragged.lastH);
        float draggedAnchorY = dragged.freeY + Math.min(draggedH * 0.25F, 28.0F);
        int insertIndex = 0;
        int cursorY = LEFT_DOCK_TOP_Y;
        for (WidgetSlot other : others) {
            int otherH = Math.max(20, other.lastH);
            float otherMidY = cursorY + otherH * 0.5F;
            if (draggedAnchorY > otherMidY) {
                insertIndex++;
            }
            cursorY += otherH + DOCK_GAP;
        }

        List<WidgetSlot> ordered = new ArrayList<>(others.size() + 1);
        ordered.addAll(others);
        ordered.add(MathHelper.clamp(insertIndex, 0, ordered.size()), dragged);

        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).dockOrder = i;
        }

        // Push hidden docked widgets after visible ones, preserving their relative order
        int nextOrder = ordered.size();
        List<WidgetSlot> hiddenDocked = new ArrayList<>();
        for (WidgetSlot slot : slots.values()) {
            if (slot.dockedLeft && !ordered.contains(slot)) {
                hiddenDocked.add(slot);
            }
        }
        hiddenDocked.sort(Comparator.comparingInt(s -> s.dockOrder));
        for (WidgetSlot slot : hiddenDocked) {
            slot.dockOrder = nextOrder++;
        }
    }

    private void computeDockedStack(float dt) {
        List<WidgetSlot> activeDocked = new ArrayList<>();
        for (WidgetSlot slot : slots.values()) {
            if (!slot.dockedLeft) continue;
            if (slot.visibleFrame >= frameCounter - 2L || slot.id.equals(draggingId)) {
                activeDocked.add(slot);
            }
        }
        activeDocked.sort(Comparator.comparingInt(s -> s.dockOrder));

        float smoothLerp = 1.0F - (float) Math.exp(-18.0 * dt);
        int cursorY = LEFT_DOCK_TOP_Y;

        for (WidgetSlot slot : activeDocked) {
            int h = Math.max(20, slot.lastH);
            slot.computedStackY = cursorY;
            slot.stackComputedFrame = frameCounter;

            if (slot.id.equals(draggingId) && dragSnappedLeft) {
                snapPreviewY = cursorY;
                slot.animatedY = cursorY;
                slot.animatedYInit = true;
            } else if (!slot.animatedYInit) {
                slot.animatedY = cursorY;
                slot.animatedYInit = true;
            } else {
                slot.animatedY += (cursorY - slot.animatedY) * smoothLerp;
                if (Math.abs(cursorY - slot.animatedY) < 0.35F) {
                    slot.animatedY = cursorY;
                }
            }

            cursorY += h + DOCK_GAP;
        }

        nextNewDockY = cursorY;
    }

    /**
     * Resolves the on-screen (x, y) top-left position for a HUD widget in GLFW window pixels.
     */
    public int[] resolvePosition(String id, int width, int height, int defaultX, int defaultY) {
        WidgetSlot slot = getOrCreateSlot(id);
        int safeW = Math.max(16, width);
        int safeH = Math.max(16, height);
        slot.lastW = safeW;
        slot.lastH = safeH;
        slot.visibleFrame = frameCounter;

        int outX;
        int outY;

        if (slot.dockedLeft) {
            outX = LEFT_DOCK_X;
            if (slot.id.equals(draggingId) && dragSnappedLeft) {
                outY = Math.round(slot.freeY);
            } else if (slot.stackComputedFrame == frameCounter) {
                outY = Math.round(slot.animatedY);
            } else {
                outY = nextNewDockY;
                slot.animatedY = outY;
                slot.animatedYInit = true;
                slot.computedStackY = outY;
                slot.stackComputedFrame = frameCounter;
                nextNewDockY += safeH + DOCK_GAP;
            }
        } else if (slot.hasCustomPos) {
            if (slot.hasNormPos && !slot.id.equals(draggingId)) {
                outX = Math.round(slot.normX * Math.max(0, currentWinW - safeW));
                outY = Math.round(slot.normY * Math.max(0, currentWinH - safeH));
                slot.freeX = outX;
                slot.freeY = outY;
            } else {
                outX = Math.round(slot.freeX);
                outY = Math.round(slot.freeY);
            }
        } else {
            outX = defaultX;
            outY = defaultY;
        }

        outX = MathHelper.clamp(outX, 0, Math.max(0, currentWinW - safeW));
        outY = MathHelper.clamp(outY, 0, Math.max(0, currentWinH - safeH));

        slot.lastX = outX;
        slot.lastY = outY;
        return new int[]{outX, outY};
    }

    /**
     * Draws subtle monochrome Jello drag outlines, hover tags, and the left-edge watermark
     * magnetic alignment rail while ChatScreen is open.
     */
    public void renderChatOverlay(int winW, int winH) {
        if (!(client.currentScreen instanceof ChatScreen)) {
            return;
        }
        if (client.options.hudHidden || io.github.sst.remake.module.impl.render.MvpOutroModule.shouldHideHud()) {
            return;
        }

        float mouseX = (float) client.mouse.getX() / currentHudScale;
        float mouseY = (float) client.mouse.getY() / currentHudScale;

        // 1. Magnetic left-edge alignment rail (aligned to x = 10 right below Sigma Jello watermark)
        if (snapRailAlpha > 0.01F) {
            float railTop = LEFT_DOCK_TOP_Y - 10.0F;
            float railBottom = Math.max(railTop + 120.0F, Math.min(winH - 54.0F, nextNewDockY + 40.0F));
            RenderUtils.drawSmoothRoundedRect(
                    LEFT_DOCK_X - 4.0F,
                    railTop,
                    2.0F,
                    railBottom - railTop,
                    1.0F,
                    ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.55F * snapRailAlpha)
            );
            RenderUtils.drawSmoothRoundedRect(
                    LEFT_DOCK_X - 6.0F,
                    railTop,
                    6.0F,
                    railBottom - railTop,
                    3.0F,
                    ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.12F * snapRailAlpha)
            );

            // Drop-slot preview ghost box at the snapped dock Y (borderless soft frost)
            WidgetSlot dragged = draggingId != null ? slots.get(draggingId) : null;
            if (dragged != null && dragSnappedLeft) {
                float pw = Math.max(40.0F, dragged.lastW);
                float ph = Math.max(20.0F, dragged.lastH);
                RenderUtils.drawSmoothRoundedRect(
                        LEFT_DOCK_X,
                        snapPreviewY,
                        pw,
                        ph,
                        7.0F,
                        ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.18F * snapRailAlpha)
                );
            }
        }

        // 2. Clean borderless hover/drag highlights around visible HUD widgets (no idle faint outlines)
        WidgetSlot hovered = findHitWidget(mouseX, mouseY);
        for (WidgetSlot slot : slots.values()) {
            if (slot.visibleFrame != frameCounter) continue;
            boolean isDragged = slot.id.equals(draggingId);
            boolean isHovered = slot == hovered && draggingId == null;

            float x = slot.lastX;
            float y = slot.lastY;
            float w = slot.lastW;
            float h = slot.lastH;

            if (isDragged) {
                RenderUtils.drawSmoothRoundedRect(
                        x - 2.0F, y - 2.0F, w + 4.0F, h + 4.0F, 7.5F,
                        ColorHelper.applyAlpha(-1, 0.14F)
                );
                drawWidgetTag(slot.id, x, y, w, true);
            } else if (isHovered) {
                RenderUtils.drawSmoothRoundedRect(
                        x - 2.0F, y - 2.0F, w + 4.0F, h + 4.0F, 7.0F,
                        ColorHelper.applyAlpha(-1, 0.09F)
                );
                drawWidgetTag(slot.id, x, y, w, false);
            }
        }
    }

    private void drawWidgetTag(String label, float x, float y, float w, boolean active) {
        int textW = FontUtils.HELVETICA_LIGHT_14.getWidth(label);
        float pillW = textW + 12.0F;
        float pillH = 18.0F;
        float pillX = MathHelper.clamp(x, 6.0F, Math.max(6.0F, currentWinW - pillW - 6.0F));
        float pillY = y >= pillH + 8.0F ? y - pillH - 4.0F : y + 4.0F;

        RenderUtils.drawSmoothRoundedRect(
                pillX, pillY, pillW, pillH, 5.0F,
                ColorHelper.applyAlpha(ClientColors.BLACK, active ? 0.62F : 0.46F)
        );
        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_14,
                pillX + pillW * 0.5F,
                pillY + pillH * 0.5F - 0.5F,
                label,
                ColorHelper.applyAlpha(-1, active ? 0.96F : 0.84F),
                FontAlignment.CENTER,
                FontAlignment.CENTER
        );
    }

    private WidgetSlot findHitWidget(float mouseX, float mouseY) {
        WidgetSlot match = null;
        for (WidgetSlot slot : slots.values()) {
            if (slot.visibleFrame < frameCounter - 1L) continue;
            if (mouseX >= slot.lastX - 4 && mouseX <= slot.lastX + slot.lastW + 4
                    && mouseY >= slot.lastY - 4 && mouseY <= slot.lastY + slot.lastH + 4) {
                match = slot;
            }
        }
        return match;
    }

    @Subscribe
    public void onMouseButton(MouseButtonEvent event) {
        if (event.button != 0) return;

        if (event.action == 1) {
            if (!(client.currentScreen instanceof ChatScreen)) return;
            if (client.options.hudHidden) return;

            float rawMouseY = (float) client.mouse.getY();
            if (rawMouseY >= client.getWindow().getHeight() - CHAT_INPUT_GUARD_PX) {
                return;
            }
            float mouseX = (float) client.mouse.getX() / currentHudScale;
            float mouseY = rawMouseY / currentHudScale;

            WidgetSlot hit = findHitWidget(mouseX, mouseY);
            if (hit != null) {
                draggingId = hit.id;
                dragGrabOffsetX = mouseX - hit.lastX;
                dragGrabOffsetY = mouseY - hit.lastY;
                dragSnappedLeft = hit.dockedLeft;
                snapPreviewY = hit.lastY;
                hit.freeX = hit.lastX;
                hit.freeY = hit.lastY;
                event.cancel();
            }
        } else if (event.action == 0) {
            if (draggingId != null) {
                finishDrag(true);
                event.cancel();
            }
        }
    }

    private void finishDrag(boolean saveConfig) {
        if (draggingId == null) return;
        WidgetSlot dragged = slots.get(draggingId);
        if (dragged != null && dragSnappedLeft) {
            dragged.dockedLeft = true;
            dragged.animatedY = dragged.computedStackY;
            dragged.animatedYInit = true;
        }
        draggingId = null;
        dragSnappedLeft = false;
        if (saveConfig && Client.INSTANCE.configManager != null) {
            Client.INSTANCE.configManager.saveClientConfig();
        }
    }

    /**
     * Deterministic programmatic drag helper used by automated smoke tests.
     */
    public void dragWidgetForTest(String id, float targetX, float targetY, int winW, int winH) {
        currentWinW = Math.max(1, winW);
        currentWinH = Math.max(1, winH);
        WidgetSlot slot = getOrCreateSlot(id);
        draggingId = id;
        dragSnappedLeft = slot.dockedLeft;
        updateDragPosition(id, targetX, targetY);
        computeDockedStack(1.0F);
        finishDrag(false);
        computeDockedStack(1.0F);
    }

    public JsonObject save() {
        JsonObject root = new JsonObject();
        for (WidgetSlot slot : slots.values()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("dockedLeft", slot.dockedLeft);
            entry.addProperty("dockOrder", slot.dockOrder);
            entry.addProperty("hasCustomPos", slot.hasCustomPos);
            entry.addProperty("freeX", slot.freeX);
            entry.addProperty("freeY", slot.freeY);
            if (slot.hasNormPos) {
                entry.addProperty("normX", slot.normX);
                entry.addProperty("normY", slot.normY);
            }
            root.add(slot.id, entry);
        }
        return root;
    }

    public void load(JsonObject root) {
        if (root == null) return;
        for (Map.Entry<String, JsonElement> item : root.entrySet()) {
            if (!item.getValue().isJsonObject()) continue;
            JsonObject entry = item.getValue().getAsJsonObject();
            WidgetSlot slot = getOrCreateSlot(item.getKey());
            if (entry.has("dockedLeft")) {
                slot.dockedLeft = entry.get("dockedLeft").getAsBoolean();
            }
            if (entry.has("dockOrder")) {
                slot.dockOrder = entry.get("dockOrder").getAsInt();
            }
            if (entry.has("hasCustomPos")) {
                slot.hasCustomPos = entry.get("hasCustomPos").getAsBoolean();
            }
            if (entry.has("freeX")) {
                slot.freeX = entry.get("freeX").getAsFloat();
            }
            if (entry.has("freeY")) {
                slot.freeY = entry.get("freeY").getAsFloat();
            }
            if (entry.has("normX") && entry.has("normY")) {
                slot.normX = MathHelper.clamp(entry.get("normX").getAsFloat(), 0.0F, 1.0F);
                slot.normY = MathHelper.clamp(entry.get("normY").getAsFloat(), 0.0F, 1.0F);
                slot.hasNormPos = true;
            }
            slot.animatedYInit = false;
        }
    }
}
