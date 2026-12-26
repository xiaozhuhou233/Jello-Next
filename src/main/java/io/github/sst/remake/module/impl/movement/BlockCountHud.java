package io.github.sst.remake.module.impl.movement;

import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.game.world.BlockUtils;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import io.github.sst.remake.util.math.anim.AnimationUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.Resources;

final class BlockCountHud implements IMinecraft {
    private final AnimationUtils blockCountAnim = new AnimationUtils(114, 114, AnimationUtils.Direction.FORWARDS);
    private int cachedBlockCount = 0;

    void hide() { blockCountAnim.changeDirection(AnimationUtils.Direction.FORWARDS); }
    void update() { cachedBlockCount = countPlaceableBlocks(); }

    void drawCount(boolean visible) {
        if (io.github.sst.remake.module.impl.gui.VisualThemeModule.isAetheris()) {
            var theme = io.github.sst.remake.module.impl.gui.VisualThemeModule.instance();
            if (theme == null || (theme.clientNameHud.value && !"Classic Pill".equalsIgnoreCase(theme.islandStyle.value))) {
                return;
            }
        }
        blockCountAnim.changeDirection(AnimationUtils.Direction.BACKWARDS);
        if (blockCountAnim.calcPercent() != 0.0f && visible) {
            renderBlockCountJello(
                    client.getWindow().getWidth() / 2,
                    client.getWindow().getHeight() - 138
                            - (int) (25.0F * AnimationUtils.easeOutCubic(blockCountAnim.calcPercent(), 0.0F,
                            1.0F, 1.0F)),
                    blockCountAnim.calcPercent());
        }
    }

    static int countPlaceableBlocks() {
        int total = 0;

        for (int slotIndex = 9; slotIndex < 45; slotIndex++) {
            Slot slot = client.player.playerScreenHandler.getSlot(slotIndex);
            if (!slot.hasStack()) {
                continue;
            }

            ItemStack stack = slot.getStack();
            if (BlockUtils.isPlacableBlockItem(stack.getItem())) {
                total += stack.getCount();
            }
        }

        return total;
    }

    private void renderBlockCountJello(int x, int y, float alphaPercent) {
        int width = 0;

        int numberWidth = FontUtils.HELVETICA_LIGHT_18.getWidth(cachedBlockCount + "") + 3;
        width += numberWidth;
        width += FontUtils.HELVETICA_LIGHT_14.getWidth("Blocks");

        int boxWidth = width + 20;
        int boxHeight = 32;

        x -= boxWidth / 2;

        StateManager.pushMatrix();
        RenderUtils.drawFloatingPanel(x, y, boxWidth, boxHeight, ColorHelper.applyAlpha(-15461356, 0.8F * alphaPercent));

        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_18,
                (float) (x + 10),
                (float) (y + 4),
                cachedBlockCount + "",
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, alphaPercent));

        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_14,
                (float) (x + 10 + numberWidth),
                (float) (y + 8),
                "Blocks",
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.6F * alphaPercent));

        int arrowX = x + 11 + boxWidth / 2;
        int arrowY = y + boxHeight;

        StateManager.pushMatrix();
        StateManager.translatef((float) arrowX, (float) arrowY, 0.0F);
        StateManager.rotatef(90.0F, 0.0F, 0.0F, 1.0F);
        StateManager.translatef((float) (-arrowX), (float) (-arrowY), 0.0F);

        RenderUtils.drawImage(
                (float) arrowX,
                (float) arrowY,
                9.0F,
                23.0F,
                Resources.SELECTED_ICON,
                ColorHelper.applyAlpha(-15461356, 0.8F * alphaPercent));

        StateManager.popMatrix();
        StateManager.popMatrix();
    }
}