package io.github.sst.remake.gui.screen.cosmetics;

import com.google.gson.JsonObject;
import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.Screen;
import io.github.sst.remake.storage.impl.CosmeticStorage;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.cosmetics.CosmeticDefinition;
import io.github.sst.remake.util.cosmetics.CosmeticLibrary;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.shader.ShaderUtils;
import org.lwjgl.glfw.GLFW;
import org.newdawn.slick.opengl.texture.Texture;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Cosmetics picker: browse the newest Lunar cloaks, wings, headwear, pets and
 * companions, search them, and equip/unequip one per category. Choices are
 * saved immediately to jello-remake/cosmetics.json.
 */
public class CosmeticsScreen extends Screen implements IMinecraft {
    private static final int ROW_HEIGHT = 38;
    private static final int ACCENT = -14047489;
    private static final String[] TABS = {"cloaks", "wings", "headwear", "pets", "companions"};
    private static final String[] TAB_LABELS = {"Cloaks", "Wings", "Headwear", "Pets", "Companions"};

    private int panelX, panelY, panelW, panelH;
    private int tabY, tabH;
    private final int[] tabXs = new int[TABS.length];
    private final int[] tabWs = new int[TABS.length];
    private int searchX, searchY, searchW, searchH;
    private int listX, listY, listW, listH, visibleRows;
    private int previewX, previewY, previewW, previewH;
    private int equipX, equipY, equipW, equipH;
    private int doneX, doneY, doneW, doneH;

    private String category = "cloaks";
    private String query = "";
    private int scrollRow;
    private String selectedSlug;
    private int pointerX, pointerY;

    private final List<CosmeticDefinition> filtered = new ArrayList<>();

    public CosmeticsScreen() {
        super("Cosmetics");
        layout();
        ShaderUtils.applyBlurShader();
    }

    @Override
    public JsonObject toPersistedConfig(JsonObject config) {
        ShaderUtils.resetShader();
        return super.toPersistedConfig(config);
    }

    private void layout() {
        int maxW = Math.max(360, this.width - 40);
        int maxH = Math.max(280, this.height - 40);
        panelW = Math.min(maxW, Math.clamp(this.width - 80, Math.min(720, maxW), 1000));
        panelH = Math.min(maxH, Math.clamp(this.height - 80, Math.min(420, maxH), 600));
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        tabY = panelY + 76;
        tabH = 30;
        int tx = panelX + 24;
        for (int i = 0; i < TABS.length; i++) {
            int w = FontUtils.HELVETICA_LIGHT_20.getWidth(TAB_LABELS[i]) + 30;
            tabXs[i] = tx;
            tabWs[i] = w;
            tx += w + 8;
        }

        searchX = panelX + 24;
        searchY = tabY + tabH + 10;
        searchW = (int) (panelW * 0.50F) - 32;
        searchH = 30;

        listX = searchX;
        listY = searchY + searchH + 10;
        listW = searchW;
        listH = panelY + panelH - 66 - listY;
        visibleRows = Math.max(1, listH / ROW_HEIGHT);

        int infoX = panelX + (int) (panelW * 0.50F) + 8;
        int infoW = panelX + panelW - 24 - infoX;
        previewX = infoX;
        previewY = searchY;
        previewW = infoW;
        previewH = Math.min(190, panelH - 230);

        equipW = 140;
        equipH = 32;
        equipX = panelX + panelW - 24 - equipW;
        equipY = panelY + panelH - 52;
        doneW = 100;
        doneX = equipX - 12 - doneW;
        doneY = equipY;
        doneH = equipH;
    }

    public void selectCategoryForTest(String cat) {
        if (cat != null && !cat.equals(category)) {
            category = cat;
            scrollRow = 0;
            selectedSlug = null;
            rebuildFiltered();
        }
    }

    private void rebuildFiltered() {
        filtered.clear();
        String q = query.trim().toLowerCase(Locale.ROOT);
        for (CosmeticDefinition def : CosmeticLibrary.INSTANCE.byCategory(category)) {
            if (q.isEmpty()
                    || def.name.toLowerCase(Locale.ROOT).contains(q)
                    || def.slug.toLowerCase(Locale.ROOT).contains(q)
                    || def.type.toLowerCase(Locale.ROOT).contains(q)) {
                filtered.add(def);
            }
        }
        int maxScroll = Math.max(0, filtered.size() - visibleRows);
        scrollRow = Math.clamp(scrollRow, 0, maxScroll);

        if (selectedSlug == null || filtered.stream().noneMatch(d -> d.slug.equals(selectedSlug))) {
            String equipped = Client.INSTANCE.cosmeticStorage.get(category);
            CosmeticDefinition pick = null;
            if (equipped != null) {
                for (CosmeticDefinition d : filtered) {
                    if (d.slug.equals(equipped)) {
                        pick = d;
                        break;
                    }
                }
            }
            if (pick == null && !filtered.isEmpty()) pick = filtered.get(0);
            selectedSlug = pick != null ? pick.slug : null;
        }
    }

    private CosmeticDefinition selected() {
        if (selectedSlug == null) return null;
        for (CosmeticDefinition d : filtered) {
            if (d.slug.equals(selectedSlug)) return d;
        }
        return null;
    }

    @Override
    public void draw(float partialTicks) {
        rebuildFiltered();

        int dark = ColorHelper.applyAlpha(ClientColors.BLACK, 0.9F);
        int muted = ColorHelper.applyAlpha(ClientColors.BLACK, 0.5F);
        int accent = ColorHelper.applyAlpha(ACCENT, 1.0F);

        RenderUtils.drawRoundedRect(0, 0, this.width, this.height, ColorHelper.applyAlpha(ClientColors.BLACK, 0.5F));
        RenderUtils.drawRoundedRect(panelX, panelY, panelW, panelH, 12.0F,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.97F));

        RenderUtils.drawString(FontUtils.HELVETICA_MEDIUM_40, panelX + 24, panelY + 12, "Cosmetics", dark);
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, panelX + 26, panelY + 58,
                "Lunar cloaks, animated wings, headwear, pets & companions. Pick one per category, then Done.",
                muted);

        // Tabs
        for (int i = 0; i < TABS.length; i++) {
            boolean active = TABS[i].equals(category);
            boolean hover = inside(pointerX, pointerY, tabXs[i], tabY, tabWs[i], tabH);
            if (active) {
                RenderUtils.drawRoundedRect(tabXs[i], tabY, tabWs[i], tabH, 8.0F,
                        ColorHelper.applyAlpha(ACCENT, 0.16F));
            } else if (hover) {
                RenderUtils.drawRoundedRect(tabXs[i], tabY, tabWs[i], tabH, 8.0F,
                        ColorHelper.applyAlpha(ClientColors.BLACK, 0.08F));
            }
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_20, tabXs[i] + tabWs[i] / 2.0F,
                    tabY + tabH / 2.0F, TAB_LABELS[i], active ? accent : (hover ? dark : muted),
                    FontAlignment.CENTER, FontAlignment.CENTER);
        }

        // Search
        RenderUtils.drawRoundedRect(searchX, searchY, searchW, searchH, 8.0F,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.10F));
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, searchX + 10, searchY + 6,
                query.isEmpty() ? "Search " + category + "..." : query, query.isEmpty() ? muted : dark);

        // List
        String equipped = Client.INSTANCE.cosmeticStorage.get(category);
        int rows = Math.min(visibleRows, Math.max(0, filtered.size() - scrollRow));
        for (int r = 0; r < rows; r++) {
            CosmeticDefinition def = filtered.get(scrollRow + r);
            int ry = listY + r * ROW_HEIGHT;
            boolean hover = inside(pointerX, pointerY, listX, ry, listW, ROW_HEIGHT - 2);
            boolean sel = def.slug.equals(selectedSlug);
            if (sel) {
                RenderUtils.drawRoundedRect(listX, ry, listW, ROW_HEIGHT - 2, 6.0F,
                        ColorHelper.applyAlpha(ACCENT, 0.14F));
            } else if (hover) {
                RenderUtils.drawRoundedRect(listX, ry, listW, ROW_HEIGHT - 2, 6.0F,
                        ColorHelper.applyAlpha(ClientColors.BLACK, 0.10F));
            }
            drawThumb(def, listX + 6, ry + 4, 28);
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, listX + 42, ry + 8, def.name,
                    sel ? accent : dark);
            if (def.slug.equals(equipped)) {
                String tag = "Equipped";
                RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14,
                        listX + listW - FontUtils.HELVETICA_LIGHT_14.getWidth(tag) - 10, ry + 11, tag, accent);
            } else {
                String tag = def.type;
                RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14,
                        listX + listW - FontUtils.HELVETICA_LIGHT_14.getWidth(tag) - 10, ry + 11, tag, muted);
            }
        }
        if (filtered.isEmpty()) {
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, listX + 10, listY + 8, "Nothing found", muted);
        } else if (filtered.size() > visibleRows) {
            String count = (scrollRow + 1) + "-" + Math.min(filtered.size(), scrollRow + visibleRows)
                    + " / " + filtered.size();
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14,
                    listX + listW - FontUtils.HELVETICA_LIGHT_14.getWidth(count) - 4, listY + listH + 4,
                    count, muted);
        }

        // Right panel
        RenderUtils.drawRoundedRect(previewX, previewY, previewW, previewH, 10.0F,
                ColorHelper.applyAlpha(ClientColors.BLACK, 0.08F));
        CosmeticDefinition sel = selected();
        if (sel != null) {
            drawThumbBox(sel, previewX + 12, previewY + 12, previewW - 24, previewH - 24);

            int infoY = previewY + previewH + 16;
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_28, previewX + 2, infoY, sel.name, dark);
            String meta = prettyCategory(sel.category) + "  ·  " + sel.type
                    + (sel.releasedAt != null && sel.releasedAt.length() >= 10 ? "  ·  " + sel.releasedAt.substring(0, 10) : "");
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, previewX + 4, infoY + 38, meta, muted);
            boolean isEquipped = sel.slug.equals(equipped);
            if (isEquipped) {
                RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, previewX + 4, infoY + 60, "Currently equipped", accent);
            }
            String desc = sel.description == null ? "" : sel.description.trim();
            if (!desc.isEmpty()) {
                drawWrapped(desc, previewX + 4, infoY + (isEquipped ? 84 : 62), previewW - 8,
                        Math.max(1, (equipY - 16 - (infoY + 62)) / 18), 14, muted);
            }

            boolean hoverEquip = inside(pointerX, pointerY, equipX, equipY, equipW, equipH);
            drawButton(equipX, equipY, equipW, equipH, isEquipped ? "Unequip" : "Equip",
                    isEquipped ? ColorHelper.applyAlpha(ClientColors.BLACK, 0.75F)
                            : ColorHelper.applyAlpha(ACCENT, hoverEquip ? 1.0F : 0.9F));
        } else {
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_18, previewX + previewW / 2.0F,
                    previewY + previewH / 2.0F, "Select a cosmetic", muted,
                    FontAlignment.CENTER, FontAlignment.CENTER);
        }

        drawButton(doneX, doneY, doneW, doneH, "Done", accent);

        super.draw(partialTicks);
    }

    private void drawThumb(CosmeticDefinition def, int x, int y, int size) {
        Texture tex = CosmeticLibrary.INSTANCE.thumbnail(def);
        if (tex == null) {
            RenderUtils.drawRoundedRect(x, y, size, size, 4.0F, ColorHelper.applyAlpha(ClientColors.BLACK, 0.15F));
            return;
        }
        float tw = Math.max(1, tex.getImageWidth());
        float th = Math.max(1, tex.getImageHeight());
        float scale = Math.min(size / tw, size / th);
        float dw = tw * scale;
        float dh = th * scale;
        float dx = x + (size - dw) * 0.5F;
        float dy = y + (size - dh) * 0.5F;
        RenderUtils.drawImage(dx, dy, dw, dh, tex, -1, 0.0F, 0.0F, tw, th, false);
    }

    private void drawThumbBox(CosmeticDefinition def, int x, int y, int w, int h) {
        Texture tex = CosmeticLibrary.INSTANCE.thumbnail(def);
        if (tex == null) return;
        float tw = Math.max(1, tex.getImageWidth());
        float th = Math.max(1, tex.getImageHeight());
        float scale = Math.min(w / tw, h / th);
        float dw = tw * scale;
        float dh = th * scale;
        float dx = x + (w - dw) / 2.0F;
        float dy = y + (h - dh) / 2.0F;
        RenderUtils.drawImage(dx, dy, dw, dh, tex, -1, 0.0F, 0.0F, tw, th, false);
    }

    private static String prettyCategory(String cat) {
        return switch (cat) {
            case "cloaks" -> "Cloak";
            case "wings" -> "Wings";
            case "headwear" -> "Headwear";
            case "pets" -> "Pets";
            case "companions" -> "Companion";
            default -> cat;
        };
    }

    private static void drawWrapped(String text, int x, int y, int maxWidth, int maxLines, int lineHeight, int color) {
        String[] words = text.replace('\n', ' ').split("\\s+");
        StringBuilder line = new StringBuilder();
        int lineIndex = 0;
        for (String word : words) {
            String trial = line.length() == 0 ? word : line + " " + word;
            if (FontUtils.HELVETICA_LIGHT_14.getWidth(trial) > maxWidth && line.length() > 0) {
                RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, x, y + lineIndex * lineHeight, line.toString(), color);
                lineIndex++;
                line.setLength(0);
                if (lineIndex >= maxLines) return;
                line.append(word);
            } else {
                line.setLength(0);
                line.append(trial);
            }
        }
        if (line.length() > 0 && lineIndex < maxLines) {
            String last = line.toString();
            while (FontUtils.HELVETICA_LIGHT_14.getWidth(last) > maxWidth && last.length() > 4) {
                last = last.substring(0, last.length() - 4) + "...";
            }
            RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_14, x, y + lineIndex * lineHeight, last, color);
        }
    }

    private static void drawButton(int x, int y, int w, int h, String label, int color) {
        RenderUtils.drawRoundedRect(x, y, w, h, 8.0F, color);
        RenderUtils.drawString(FontUtils.HELVETICA_LIGHT_20, x + w / 2.0F, y + h / 2.0F, label,
                ClientColors.LIGHT_GRAY, FontAlignment.CENTER, FontAlignment.CENTER);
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
        for (int i = 0; i < TABS.length; i++) {
            if (inside(mouseX, mouseY, tabXs[i], tabY, tabWs[i], tabH)) {
                if (!TABS[i].equals(category)) {
                    category = TABS[i];
                    scrollRow = 0;
                    selectedSlug = null;
                    rebuildFiltered();
                }
                return true;
            }
        }
        CosmeticDefinition sel = selected();
        if (sel != null && inside(mouseX, mouseY, equipX, equipY, equipW, equipH)) {
            toggleEquip(sel);
            return true;
        }
        if (inside(mouseX, mouseY, listX, listY, listW, listH)) {
            rebuildFiltered();
            int row = scrollRow + (mouseY - listY) / ROW_HEIGHT;
            if (row >= 0 && row < filtered.size()) {
                CosmeticDefinition def = filtered.get(row);
                if (def.slug.equals(selectedSlug)) {
                    toggleEquip(def);
                } else {
                    selectedSlug = def.slug;
                }
                return true;
            }
        }
        return false;
    }

    private void toggleEquip(CosmeticDefinition def) {
        CosmeticStorage storage = Client.INSTANCE.cosmeticStorage;
        if (def.slug.equals(storage.get(def.category))) {
            storage.clear(def.category);
        } else {
            storage.set(def.category, def.slug);
        }
    }

    @Override
    public void onScroll(float scroll) {
        scrollRow -= (int) Math.signum(scroll) * 2;
        int maxScroll = Math.max(0, filtered.size() - visibleRows);
        scrollRow = Math.clamp(scrollRow, 0, maxScroll);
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
            CosmeticDefinition sel = selected();
            if (sel != null) toggleEquip(sel);
        }
    }

    @Override
    public void charTyped(char ch) {
        if (ch >= 32 && ch != 127 && query.length() < 28) {
            query += ch;
            scrollRow = 0;
        }
    }

    private void closeScreen() {
        client.setScreen(null);
    }
}
