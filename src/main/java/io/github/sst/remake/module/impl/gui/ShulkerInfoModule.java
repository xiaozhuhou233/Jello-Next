package io.github.sst.remake.module.impl.gui;

import com.google.common.collect.Lists;
import io.github.sst.remake.Client;
import io.github.sst.remake.command.impl.PeekCommand;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.render.Render3DEvent;
import io.github.sst.remake.event.impl.game.render.RenderScreenEvent;
import io.github.sst.remake.event.impl.window.MouseScrollEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.util.game.combat.RotationUtils;
import io.github.sst.remake.util.game.world.EntityUtils;
import io.github.sst.remake.util.game.world.WorldUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.font.TrueTypeFont;
import org.newdawn.slick.opengl.texture.TextureImpl;

import java.util.ArrayList;
import java.util.List;

public class ShulkerInfoModule extends Module {
    private static final int SLOT_SIZE = 16;
    private static final int SLOT_SPACING = 1;
    private static final int PANEL_PADDING = 12;

    private double scrollOffset;
    private int selectedItemIndex = -1;

    public ShulkerInfoModule() {
        super("ShulkerInfo", "Shows shulker information.", Category.GUI);
    }

    @Subscribe
    public void onMouseScroll(MouseScrollEvent event) {
        this.scrollOffset -= event.vertical;
    }

    @Subscribe
    public void onRenderScreen(RenderScreenEvent event) {
        if (!(client.currentScreen instanceof HandledScreen)) {
            return;
        }

        HandledScreen<?> screen = (HandledScreen<?>) client.currentScreen;
        Slot slot = screen.focusedSlot;

        if (slot == null || !slot.hasStack()) {
            this.resetState();
            return;
        }

        ItemStack stack = slot.getStack();
        if (!(stack.getItem() instanceof BlockItem)
                || !(((BlockItem) stack.getItem()).getBlock() instanceof ShulkerBoxBlock)) {
            this.resetState();
            return;
        }

        List<ItemStack> contents = this.getShulkerContents(stack);
        int scroll = Math.max(-1, Math.min(1, this.consumeScrollOffset()));

        if (scroll != 0 || this.selectedItemIndex != -1) {
            this.selectedItemIndex = Math.max(0, Math.min(contents.size() - 1, this.selectedItemIndex - scroll));
        }

        StateManager.pushMatrix();
        StateManager.translatef(0.0F, 0.0F, 1000.0F);

        float guiScale = this.getGuiScaleFactor();
        StateManager.scalef(1.0F / guiScale, 1.0F / guiScale, 0.0F);

        int slotSize = Math.round((float) SLOT_SIZE * guiScale);
        double mouseScale = Client.INSTANCE.screenProcessor.scaleFactor;
        int panelX = (int) (client.mouse.getX() * mouseScale
                - (double) (9 * (slotSize + SLOT_SPACING))
                - (double) (PANEL_PADDING * 3));
        int panelY = (int) (client.mouse.getY() * mouseScale - 33.0);

        this.drawContentsPanel(panelX, panelY, contents, stack.toHoverableText().getString(), true);

        StateManager.popMatrix();

        StateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);

        StateManager.disableDepthTest();
        StateManager.enableBlend();

    }

    @Subscribe
    public void onRender3D(Render3DEvent event) {
        if (client.world == null || client.player == null) {
            return;
        }

        for (Entity entity : WorldUtils.getEntitiesInWorld()) {
            if (!(entity instanceof ItemEntity)) {
                continue;
            }

            ItemEntity itemEntity = (ItemEntity) entity;
            ItemStack stack = itemEntity.getStack();

            if (!(stack.getItem() instanceof BlockItem)
                    || !(((BlockItem) stack.getItem()).getBlock() instanceof ShulkerBoxBlock)) {
                continue;
            }

            Vec3d position = EntityUtils.getEntityPosition(entity);
            this.renderShulkerContents3D(
                    position.x,
                    position.y + (double) entity.getHeight(),
                    position.z,
                    entity,
                    0.8F);

            if (this.isItemWithinAngle(itemEntity)) {
                Vec3d relative = EntityUtils.getRelativePosition(entity);
                float halfSize = 0.3F;

                Box box = new Box(
                        relative.x - (double) halfSize,
                        relative.y + 0.01F,
                        relative.z - (double) halfSize,
                        relative.x + (double) halfSize,
                        relative.y + (double) (halfSize * 2.0F),
                        relative.z + (double) halfSize);

                StateManager.enable(GL11.GL_BLEND);

                StateManager.enable(GL11.GL_LINE_SMOOTH);

                RenderUtils.render3DColoredBox(box, ColorHelper.applyAlpha(ClientColors.BLACK, 0.1F));
                RenderUtils.renderWireframeBox(box, 3.0F, ColorHelper.applyAlpha(ClientColors.BLACK, 0.3F));

                StateManager.disable(GL11.GL_BLEND);

                if (client.options.useKey.isPressed()) {
                    client.options.useKey.setPressed(false);
                    PeekCommand.peekContainerItem(stack);
                }
            }

            StateManager.color3f(1.0F, 1.0F, 1.0F);
        }

        TextureImpl.unbind();
    }

    private boolean isItemWithinAngle(ItemEntity item) {
        if (client.player == null || item == null) {
            return false;
        }

        if (client.player.distanceTo(item) > 5.0F) {
            return false;
        }

        double distanceSq = EntityUtils.calculateDistanceSquared(item);
        if (distanceSq <= 0.0) {
            return false;
        }

        float maxAngleDegrees = 10.0F * (float) Math.sqrt(6.0 / distanceSq);

        double deltaX = item.getX() - client.player.getX();
        double deltaY = item.getY() - client.player.getY() - (double) client.player.getHeight() + 0.4F;
        double deltaZ = item.getZ() - client.player.getZ();
        double horizontalDist = Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);

        float targetYaw = wrap(
                client.player.yaw,
                (float) (Math.atan2(deltaZ, deltaX) * 180.0 / Math.PI) - 90.0F
        );
        float targetPitch = wrap(
                client.player.pitch,
                (float) (-Math.atan2(deltaY, horizontalDist) * 180.0 / Math.PI)
        );

        float yawDiff = RotationUtils.getWrappedAngleDifference(client.player.yaw, targetYaw);
        float pitchDiff = RotationUtils.getWrappedAngleDifference(client.player.pitch, targetPitch);

        return yawDiff <= maxAngleDegrees && pitchDiff <= maxAngleDegrees;
    }

    private float wrap(float start, float end) {
        return start + MathHelper.wrapDegrees(end - start);
    }

    private int consumeScrollOffset() {
        int offset = !(this.scrollOffset > 0.0)
                ? (int) Math.floor(this.scrollOffset / 5.0)
                : (int) Math.ceil(this.scrollOffset / 5.0);
        this.scrollOffset = 0.0;
        return offset;
    }

    private List<String> getItemTooltip(ItemStack stack) {
        List<Text> tooltip = stack.getTooltip(net.minecraft.item.Item.TooltipContext.create(client.world),
                client.player,
                client.options.advancedItemTooltips ? TooltipType.Default.ADVANCED : TooltipType.BASIC);

        List<String> lines = Lists.newArrayList();

        for (Text line : tooltip) {
            lines.add(line.getString());
        }

        return lines;
    }

    private List<ItemStack> getShulkerContents(ItemStack stack) {
        List<ItemStack> contents = new ArrayList<>();
        var items = PeekCommand.contents(stack);

        for (ItemStack item : items) {
            if (item.isEmpty()) {
                continue;
            }

            boolean merged = false;

            for (ItemStack existing : contents) {
                if (ItemStack.areItemsAndComponentsEqual(existing, item)) {
                    existing.setCount(item.getCount() + existing.getCount());
                    merged = true;
                    break;
                }
            }

            if (!merged) {
                contents.add(item);
            }
        }

        return contents;
    }

    private void drawContentsPanel(int x, int y, List<ItemStack> contents, String title, boolean inGui) {
        int titleHeight = FontUtils.HELVETICA_LIGHT_25.getHeight();
        int slotSize = Math.round((float) SLOT_SIZE * this.getGuiScaleFactor());
        int panelHeight = (int) Math.ceil((float) contents.size() / 9.0F)
                * (slotSize + SLOT_SPACING)
                + PANEL_PADDING * 2
                + titleHeight;
        int panelWidth = 9 * (slotSize + SLOT_SPACING) + PANEL_PADDING * 2;


        if (!inGui) {
            RenderUtils.drawRect(
                    (float) x,
                    (float) y,
                    (float) panelWidth,
                    (float) panelHeight,
                    ColorHelper.applyAlpha(ColorHelper.shiftTowardsOther(ClientColors.LIGHT_GRAY,
                            ClientColors.BLACK, 75.0F), 0.7F));
            RenderUtils.drawRoundedRect((float) x, (float) y, (float) panelWidth, (float) panelHeight, 10.0F, 0.5F);
        } else {
            RenderUtils.drawFloatingPanelScaled(x, y, panelWidth, panelHeight,
                    ColorHelper.applyAlpha(ClientColors.BLACK, 0.94F));
        }

        RenderUtils.drawString(
                FontUtils.HELVETICA_LIGHT_25,
                (float) (x + PANEL_PADDING),
                (float) (y + PANEL_PADDING - 3),
                title,
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.8F));

        for (int i = 0; i < contents.size(); i++) {
            ItemStack stack = contents.get(i);
            int itemY = y + titleHeight + PANEL_PADDING + i / 9 * (slotSize + SLOT_SPACING);
            int itemX = x + PANEL_PADDING + i % 9 * (slotSize + SLOT_SPACING);

            if (i == this.selectedItemIndex && inGui) {
                RenderUtils.drawRect((float) itemX, (float) itemY, (float) slotSize, (float) slotSize,
                        ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.15F));
            }

            RenderUtils.renderItemStack(stack, itemX, itemY, slotSize, slotSize);

            if (stack.getCount() > 1) {
                int countWidth = slotSize - FontUtils.HELVETICA_LIGHT_20.getWidth("" + stack.getCount());
                int countTextWidth = FontUtils.HELVETICA_LIGHT_20.getWidth("" + stack.getCount());


                RenderUtils.drawImage(
                        (float) (itemX + countWidth - 17 - countTextWidth / 4),
                        (float) (itemY + 7),
                        (float) (40 + countTextWidth),
                        40.0F,
                        Resources.SHADOW,
                        ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.7F),
                        false);

                RenderUtils.drawString(
                        FontUtils.HELVETICA_LIGHT_20,
                        (float) (itemX + countWidth),
                        (float) (itemY + 13),
                        "" + stack.getCount(),
                        ClientColors.LIGHT_GRAY);

            }

        }

        for (int i = 0; i < contents.size(); i++) {
            if (i != this.selectedItemIndex || !inGui) {
                continue;
            }

            ItemStack stack = contents.get(i);
            int itemY = y + titleHeight + PANEL_PADDING + i / 9 * (slotSize + SLOT_SPACING);
            int itemX = x + PANEL_PADDING + i % 9 * (slotSize + SLOT_SPACING);

            int tooltipWidth = client.textRenderer.getWidth(stack.toHoverableText().getString());
            List<String> tooltip = this.getItemTooltip(stack);

            for (String line : tooltip) {
                tooltipWidth = Math.max(tooltipWidth, client.textRenderer.getWidth(line));
            }

            float guiScale = this.getGuiScaleFactor();
            int scaledTooltipWidth = (int) ((float) tooltipWidth * guiScale);
            int tooltipHeight = tooltip.size();

            RenderUtils.drawRect(
                    (float) itemX,
                    (float) (itemY + slotSize),
                    (float) scaledTooltipWidth + 9.0F * guiScale,
                    10.0F * guiScale * (float) tooltipHeight + 7.0F * guiScale,
                    ColorHelper.applyAlpha(ClientColors.BLACK, 0.8F));

            StateManager.pushMatrix();
            StateManager.scalef(guiScale, guiScale, 0.0F);

            float scaledX = (float) itemX / guiScale;
            float scaledY = (float) itemY / guiScale;
            float scaledSlotSize = (float) slotSize / guiScale;

            for (int line = 0; line < tooltip.size(); line++) {
                StateManager.drawText(tooltip.get(line), scaledX + 5, scaledY + scaledSlotSize + 5 + line * 10, ClientColors.LIGHT_GRAY);
            }

            StateManager.popMatrix();

        }
    }

    private void renderShulkerContents3D(double x, double y, double z, Entity entity, float scale) {
        TrueTypeFont font = FontUtils.HELVETICA_LIGHT_25;
        String name = entity.getName().getString();
        Vec3d camera = client.gameRenderer.getCamera().getCameraPos();

        float renderX = (float) (x - camera.getX());
        float renderY = (float) (y - camera.getY());
        float renderZ = (float) (z - camera.getZ());

        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        StateManager.enable(GL11.GL_BLEND);
        StateManager.enable(GL11.GL_LINE_SMOOTH);
        StateManager.disable(GL11.GL_TEXTURE_2D);
        StateManager.disable(GL11.GL_DEPTH_TEST);
        StateManager.disable(GL11.GL_LIGHTING);
        StateManager.depthMask(false);
        StateManager.pushMatrix();

        StateManager.translated(renderX, renderY + 0.6F - 0.33333334F * (1.0F - scale), renderZ);
        StateManager.rotatef(client.gameRenderer.getCamera().getYaw(), 0.0F, -1.0F, 0.0F);
        StateManager.rotatef(client.gameRenderer.getCamera().getPitch(), 1.0F, 0.0F, 0.0F);
        StateManager.scalef(-0.009F * scale, -0.009F * scale, -0.009F * scale);
        StateManager.translated(-(double) (font.getWidth(name) / 2), 0.0, 0.0);

        ItemStack stack = ((ItemEntity) entity).getStack();
        List<ItemStack> contents = this.getShulkerContents(stack);
        this.drawContentsPanel(-87, -70, contents, stack.getName().getString(), false);

        StateManager.popMatrix();
        StateManager.enable(GL11.GL_DEPTH_TEST);
        StateManager.enable(GL11.GL_LIGHTING);
        StateManager.disable(GL11.GL_LINE_SMOOTH);
        StateManager.depthMask(true);
        StateManager.disable(GL11.GL_BLEND);
    }

    private void resetState() {
        this.selectedItemIndex = -1;
        this.scrollOffset = 0.0;
    }

    private float getGuiScaleFactor() {
        return (float) client.getWindow().getScaleFactor();
    }
}
