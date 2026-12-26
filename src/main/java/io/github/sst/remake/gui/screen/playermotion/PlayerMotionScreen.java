package io.github.sst.remake.gui.screen.playermotion;

import com.google.gson.JsonObject;
import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.module.impl.render.PlayerMotionModule;
import io.github.sst.remake.storage.impl.PlayerMotionStorage;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.playermotion.EmoteDefinition;
import io.github.sst.remake.util.playermotion.PlayerMotionLibrary;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.shader.ShaderUtils;
import org.lwjgl.glfw.GLFW;
import org.newdawn.slick.opengl.font.TrueTypeFont;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Wheel editor for PlayerMotion: click one of the 8 wheel sectors on the right
 * (or "Clear Slot"), then click an emote from the searchable list on the left
 * to assign it. Changes are written to jello-remake/playermotion.json right away.
 */
public class PlayerMotionScreen extends Screen implements IMinecraft {
    private static final int ROW_HEIGHT = 28;
    private static final int ACCENT = -14047489;

    private int panelX, panelY, panelW, panelH, leftW;
    private int searchX, searchY, searchW, searchH;
    private int listX, listY, listW, listH;
    private int wheelCx, wheelCy, wheelR;
    private int clearX, clearY, clearW, clearH;
    private int doneX, doneY, doneW, doneH;
    private int visibleRows;

    private String query = "";
    private int scrollRow;
    private int selectedSlot;
    private int pointerX, pointerY;

    private final List<EmoteDefinition> filtered = new ArrayList<>();

    public PlayerMotionScreen() {
        super("PlayerMotion");
        layout();
        ShaderUtils.applyBlurShader();
    }

    @Override
    public JsonObject toPersistedConfig(JsonObject config) {
        ShaderUtils.resetShader();
        return super.toPersistedConfig(config);
    }

    private void layout() {
        panelW = Math.clamp(this.width - 80, 620, 900);
        panelH = Math.clamp(this.height - 80, 360, 560);
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        leftW = (int) (panelW * 0.52F);

        searchX = panelX + 24;
        searchY = panelY + 84;
        searchW = leftW - 48;
        searchH = 30;

        listX = searchX;
        listY = searchY + searchH + 12;
        listW = searchW;
        listH = panelY + panelH - 24 - listY;
        visibleRows = Math.max(1, listH / ROW_HEIGHT);

        wheelCx = panelX + leftW + (panelW - leftW) / 2;
        wheelCy = panelY + 84 + (panelH - 84 - 64) / 2;
        wheelR = Math.clamp((int) Math.min((panelW - leftW) * 0.36F, (panelH - 190) * 0.42F), 80, 175);

        clearX = wheelCx - 138;
        clearY = panelY + panelH - 56;
        clearW = 130;
        clearH = 30;

        doneX = wheelCx + 8;
        doneY = clearY;
        doneW = 130;
        doneH = 30;
    }

    private void rebuildFiltered() {
        filtered.clear();
        String q = query.trim().toLowerCase(Locale.ROOT);
        for (EmoteDefinition e : PlayerMotionLibrary.INSTANCE.emotes()) {
            if (q.isEmpty()
                    || e.name.toLowerCase(Locale.ROOT).contains(q)
                    || e.displayName.toLowerCase(Locale.ROOT).contains(q)
                    || e.author.toLowerCase(Locale.ROOT).contains(q)) {
                filtered.add(e);
            }
        }
        int maxScroll = Math.max(0, filtered.size() - visibleRows);
        scrollRow = Math.clamp(scrollRow, 0, maxScroll);
    }

    @Override
    public void draw(float partialTicks) {
        rebuildFiltered();

        int dark = ColorHelper.applyAlpha(ClientColors.BLACK, 0.9F);
        int muted = ColorHelper.applyAlpha(ClientColors.BLACK, 0.5F);
        int accent = ColorHelper.applyAlpha(ACCENT, 1.0F);

        RenderUtils.drawRoundedRect(0, 0, this.width, this.height, ColorHelper.applyAlpha(ClientColors.BLACK, 0.5F));
        RenderUtils.drawRoundedRect(panelX, panelY, panelW, panelH, 12.0F, ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.97F));

        RenderUtils.drawString(FontUtils.HELVETICA_MEDIUM_40, panelX + 24, panelY + 14, "PlayerMotion", dark);
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, panelX + 26, panelY + 60,
                "Click a wheel slot, then click an emote to assign it. Hold the module keybind in game to open the wheel.", muted);

        // Search field
        RenderUtils.drawRoundedRect(searchX, searchY, searchW, searchH, 8.0F, ColorHelper.applyAlpha(ClientColors.BLACK, 0.10F));
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, searchX + 10, searchY + 6,
                query.isEmpty() ? "Search emotes..." : query, query.isEmpty() ? muted : dark);

        // Emote list
        int[] slots = Client.INSTANCE.playerMotionStorage.getSlots();
        int rows = Math.min(visibleRows, Math.max(0, filtered.size() - scrollRow));
        for (int r = 0; r < rows; r++) {
            EmoteDefinition emote = filtered.get(scrollRow + r);
            int ry = listY + r * ROW_HEIGHT;
            boolean hover = inside(pointerX, pointerY, listX, ry, listW, ROW_HEIGHT - 2);
            if (hover) {
                RenderUtils.drawRoundedRect(listX, ry, listW, ROW_HEIGHT - 2, 6.0F, ColorHelper.applyAlpha(ClientColors.BLACK, 0.10F));
            }
            int assignedSlot = slotOf(slots, emote.id);
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, listX + 10, ry + 4, emote.displayName,
                    assignedSlot >= 0 ? accent : dark);
            if (assignedSlot >= 0) {
                String tag = "Slot " + (assignedSlot + 1);
                RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14,
                        listX + listW - FontUtils.HELVETICA_LIGHT_14.getWidth(tag) - 10, ry + 6, tag, accent);
            }
        }
        if (filtered.isEmpty()) {
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, listX + 10, listY + 6, "No emotes found", muted);
        }

        // Wheel preview (8 slots)
        RenderUtils.drawFilledArc(wheelCx, wheelCy, wheelR, ColorHelper.applyAlpha(ClientColors.BLACK, 0.12F));
        float halfSector = 180.0F / PlayerMotionStorage.MAX_SLOTS;
        float selectedAngle = selectedSlot * (360.0F / PlayerMotionStorage.MAX_SLOTS);
        PlayerMotionModule.drawWedge(wheelCx, wheelCy, wheelR - 2.0F, selectedAngle - halfSector, selectedAngle + halfSector,
                ColorHelper.applyAlpha(ACCENT, 0.22F));
        PlayerMotionModule.drawRing(wheelCx, wheelCy, wheelR, ColorHelper.applyAlpha(ClientColors.BLACK, 0.25F));
        PlayerMotionModule.drawDividers(wheelCx, wheelCy, wheelR, PlayerMotionStorage.MAX_SLOTS, ColorHelper.applyAlpha(ClientColors.BLACK, 0.18F));

        TrueTypeFont slotFont = FontUtils.HELVETICA_LIGHT_14;
        int maxLabelWidth = (int) (2.0F * (float) Math.PI * wheelR * 0.62F / PlayerMotionStorage.MAX_SLOTS) + 10;
        for (int i = 0; i < PlayerMotionStorage.MAX_SLOTS; i++) {
            double rad = Math.toRadians(i * (360.0F / PlayerMotionStorage.MAX_SLOTS));
            float px = wheelCx + (float) Math.sin(rad) * wheelR * 0.62F;
            float py = wheelCy - (float) Math.cos(rad) * wheelR * 0.62F;
            EmoteDefinition emote = PlayerMotionLibrary.INSTANCE.byId(slots[i]);
            boolean selected = i == selectedSlot;
            String label = PlayerMotionModule.fit(slotFont, emote != null ? emote.displayName : "Empty", maxLabelWidth);
            RenderUtils.drawString(slotFont, px, py, label,
                    emote == null ? muted : (selected ? accent : dark),
                    FontAlignment.CENTER, FontAlignment.CENTER);
        }

        // Selected slot caption under the wheel
        String slotCaption = "Editing slot " + (selectedSlot + 1)
                + (Client.INSTANCE.playerMotionStorage.getSlot(selectedSlot) > 0 ? "" : " (empty)");
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, wheelCx - FontUtils.HELVETICA_LIGHT_14.getWidth(slotCaption) / 2.0F,
                wheelCy + wheelR + 10, slotCaption, muted);

        drawButton(clearX, clearY, clearW, clearH, "Clear Slot", ColorHelper.applyAlpha(ClientColors.BLACK, 0.75F));
        drawButton(doneX, doneY, doneW, doneH, "Done", accent);

        super.draw(partialTicks);
    }

    private static void drawButton(int x, int y, int w, int h, String label, int color) {
        RenderUtils.drawRoundedRect(x, y, w, h, 8.0F, color);
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_20, x + w / 2.0F, y + h / 2.0F, label,
                ClientColors.LIGHT_GRAY, FontAlignment.CENTER, FontAlignment.CENTER);
    }

    private static int slotOf(int[] slots, int emoteId) {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == emoteId) return i;
        }
        return -1;
    }

    private static boolean inside(int px, int py, int x, int y, int w, int h) {
        return px >= x && px <= x + w && py >= y && py <= y + h;
    }

    @Override
    public void updatePanelDimensions(int mouseX, int mouseY) {
        pointerX = mouseX;
        pointerY = mouseY;
        super.updatePanelDimensions(mouseX, mouseY);
    }

    @Override
    public boolean onMouseDown(int mouseX, int mouseY, int mouseButton) {
        pointerX = mouseX;
        pointerY = mouseY;
        if (mouseButton != 0) return false;

        if (inside(mouseX, mouseY, doneX, doneY, doneW, doneH)) {
            closeScreen();
            return true;
        }
        if (inside(mouseX, mouseY, clearX, clearY, clearW, clearH)) {
            Client.INSTANCE.playerMotionStorage.clearSlot(selectedSlot);
            return true;
        }

        float dx = mouseX - wheelCx;
        float dy = mouseY - wheelCy;
        if (dx * dx + dy * dy <= (float) wheelR * wheelR) {
            float angle = (float) Math.toDegrees(Math.atan2(dx, -dy));
            if (angle < 0.0F) angle += 360.0F;
            selectedSlot = Math.round(angle / (360.0F / PlayerMotionStorage.MAX_SLOTS)) % PlayerMotionStorage.MAX_SLOTS;
            return true;
        }

        if (inside(mouseX, mouseY, listX, listY, listW, listH)) {
            rebuildFiltered();
            int row = scrollRow + (mouseY - listY) / ROW_HEIGHT;
            if (row >= 0 && row < filtered.size()) {
                Client.INSTANCE.playerMotionStorage.setSlot(selectedSlot, filtered.get(row).id);
                return true;
            }
        }
        return false;
    }

    @Override
    public void onScroll(float scroll) {
        scrollRow -= (int) Math.signum(scroll);
    }

    @Override
    public void keyPressed(int keyCode) {
        super.keyPressed(keyCode);
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            closeScreen();
        } else if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (!query.isEmpty()) {
                query = query.substring(0, query.length() - 1);
                scrollRow = 0;
            }
        } else if (keyCode == GLFW.GLFW_KEY_ENTER) {
            rebuildFiltered();
            if (!filtered.isEmpty()) {
                Client.INSTANCE.playerMotionStorage.setSlot(selectedSlot, filtered.get(0).id);
            }
        }
    }

    @Override
    public void charTyped(char ch) {
        if (ch >= 32 && ch != 127 && query.length() < 24) {
            query += ch;
            scrollRow = 0;
        }
    }

    private void closeScreen() {
        client.setScreen(null);
    }
}
