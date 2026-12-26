package io.github.sst.remake.gui.screen.maps;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.GuiComponent;
import io.github.sst.remake.gui.framework.widget.ScrollablePanel;
import io.github.sst.remake.util.client.waypoint.Waypoint;
import io.github.sst.remake.util.math.anim.AnimationUtils;
import io.github.sst.remake.util.math.anim.ease.QuadraticEasing;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.Vec3i;

import java.util.ArrayList;
import java.util.List;

public class WaypointList extends ScrollablePanel {
    private static final int TRASHCAN_PADDING = 10;
    private static final int TRASHCAN_HITBOX_SIZE = 40;
    private static final int TRASHCAN_ICON_WIDTH = 22;
    private static final int TRASHCAN_ICON_HEIGHT = 26;
    private static final int TRASHCAN_ICON_OFFSET_X = 18;
    private static final int TRASHCAN_ICON_OFFSET_Y = 46;
    private static final int ROW_TOP_PADDING = 5;

    private static final int WAYPOINT_HEIGHT = 70;

    private final List<WaypointRow> waypointRows = new ArrayList<>();
    private WaypointContextMenu activeContextMenu;

    public AnimationUtils trashcanAnimation = new AnimationUtils(300, 300);
    public boolean isMouseOverTrashcan;
    public WaypointRow pendingTrashcanDeleteRow;

    public WaypointList(GuiComponent parent, String name, int x, int y, int width, int height) {
        super(parent, name, x, y, width, height);
        this.trashcanAnimation.changeDirection(AnimationUtils.Direction.FORWARDS);
        this.allowBottomOverflow = true;
        this.setListening(false);
        this.attachScreenClickListener();
    }

    public void addWaypoint(String displayName, Vec3i position, int color) {
        String waypointRowId = buildWaypointRowId(position);
        if (this.content.getChildByName(waypointRowId) != null) {
            return;
        }

        int rowY = this.getChildren().get(0).getChildren().size() * WAYPOINT_HEIGHT;
        WaypointRow waypointRow = new WaypointRow(
                this,
                waypointRowId,
                this.x,
                rowY,
                this.width,
                WAYPOINT_HEIGHT,
                displayName,
                position,
                color
        );

        waypointRow.targetY = waypointRow.getY();
        this.waypointRows.add(waypointRow);
        this.addToList(waypointRow);

        waypointRow.onClick((rowParent, mouseButton) -> {
            if (mouseButton != 1) {
                MapPanel mapPanel = (MapPanel) this.getParent();
                mapPanel.worldMapView.centerOn(waypointRow.position.getX(), waypointRow.position.getZ());
            }
        });

        waypointRow.setRightClickListener(this::openContextMenu);

        waypointRow.onPress(interactiveWidget -> removeWaypointRow(waypointRow));
    }

    @Override
    public void updatePanelDimensions(int mouseX, int mouseY) {
        super.updatePanelDimensions(mouseX, mouseY);

        this.waypointRows.sort((a, b) -> a.targetY < b.targetY + a.getHeight() / 2 ? -1 : 1);

        if (shouldTriggerTrashcanDelete()) {
            this.pendingTrashcanDeleteRow.startDeleteAnimation();
            this.pendingTrashcanDeleteRow = null;
            this.isMouseOverTrashcan = false;
        }

        layoutWaypointRows();
        updateTrashcanState(mouseX, mouseY);
    }

    @Override
    public void draw(float partialTicks) {
        animateNonDraggingRows();

        super.draw(partialTicks);

        int trashcanOffset = Math.round(
                QuadraticEasing.easeInQuad(
                        1.0F - this.trashcanAnimation.calcPercent(),
                        0.0F,
                        1.0F,
                        1.0F
                ) * 30.0F
        );

        RenderUtils.drawImage(
                (float) (this.x - trashcanOffset + TRASHCAN_ICON_OFFSET_X),
                (float) (this.height - TRASHCAN_ICON_OFFSET_Y),
                (float) TRASHCAN_ICON_WIDTH,
                (float) TRASHCAN_ICON_HEIGHT,
                Resources.TRASHCAN,
                ColorHelper.applyAlpha(
                        !this.isMouseOverTrashcan
                                ? ClientColors.BLACK
                                : ClientColors.LIGHT_RED,
                        this.trashcanAnimation.calcPercent() * 0.5F
                ),
                false
        );
    }

    private static String buildWaypointRowId(Vec3i position) {
        return "waypoint x" + position.getX() + " z" + position.getZ();
    }

    void removeWaypointRow(WaypointRow row) {
        Client.INSTANCE.waypointStorage.getWaypoints().remove(
                new Waypoint(
                        row.name,
                        row.position.getX(),
                        row.position.getZ(),
                        row.color
                )
        );

        Client.INSTANCE.waypointStorage.save();
        this.content.queueChildRemoval(row);
        this.waypointRows.remove(row);
    }

    public void onContextMenuClosed(WaypointContextMenu menu) {
        if (this.activeContextMenu == menu) {
            this.activeContextMenu = null;
        }
    }

    private void openContextMenu(WaypointRow row, int mouseX, int mouseY) {
        if (this.activeContextMenu != null) {
            this.activeContextMenu.close();
        }

        GuiComponent screen = this.getScreen();
        WaypointContextMenu menu = new WaypointContextMenu(screen, row, this, mouseX, mouseY);
        this.activeContextMenu = menu;
        screen.addRunnable(() -> screen.addToList(menu));
    }

    private void attachScreenClickListener() {
        GuiComponent screen = this.getScreen();
        screen.addMouseListener((screenComponent, mouseButton) -> {
            if (this.activeContextMenu == null || !this.activeContextMenu.isSelfVisible()) {
                return;
            }
            if (!this.activeContextMenu.isMouseOverComponent(screenComponent.getMouseX(), screenComponent.getMouseY())) {
                this.activeContextMenu.close();
            }
        });
    }

    private GuiComponent getScreen() {
        GuiComponent current = this;
        while (current.getParent() != null) {
            current = current.getParent();
        }
        return current;
    }

    private boolean shouldTriggerTrashcanDelete() {
        return this.pendingTrashcanDeleteRow != null
                && !this.pendingTrashcanDeleteRow.isDragging()
                && this.isMouseOverTrashcan;
    }

    private void layoutWaypointRows() {
        int currentY = 0;

        for (WaypointRow row : this.waypointRows) {
            if (!row.isDragging() && row.deleteSlideAnimation.direction == AnimationUtils.Direction.FORWARDS) {
                row.targetY = currentY + ROW_TOP_PADDING;
            } else {
                row.targetY = row.getY();
            }
            currentY += row.getHeight();
        }
    }

    private void updateTrashcanState(int mouseX, int mouseY) {
        boolean draggingAnyRow = false;

        for (WaypointRow row : this.waypointRows) {
            if (!row.isDragging()) {
                continue;
            }

            draggingAnyRow = true;
            this.trashcanAnimation.changeDirection(AnimationUtils.Direction.BACKWARDS);

            if (isMouseOverTrashcanArea(mouseX, mouseY)) {
                this.isMouseOverTrashcan = true;
                this.pendingTrashcanDeleteRow = row;
            } else {
                this.isMouseOverTrashcan = false;
                this.pendingTrashcanDeleteRow = null;
            }
            break;
        }

        if (!draggingAnyRow) {
            this.trashcanAnimation.changeDirection(AnimationUtils.Direction.FORWARDS);
        }
    }

    private void animateNonDraggingRows() {
        float animationSpeed = Math.min(1.0F, 0.21F * (60.0F / (float) Math.max(1, MinecraftClient.getInstance().getCurrentFps())));

        for (WaypointRow row : this.waypointRows) {
            if (row.isDragging()) {
                continue;
            }

            float deltaY = (float) (row.getY() - row.targetY) * animationSpeed;
            if (Math.round(deltaY) == 0 && deltaY > 0.0F) {
                deltaY = 1.0F;
            } else if (Math.round(deltaY) == 0 && deltaY < 0.0F) {
                deltaY = -1.0F;
            }

            row.setY(Math.round((float) row.getY() - deltaY));
        }
    }

    private boolean isMouseOverTrashcanArea(int mouseX, int mouseY) {
        int left = this.getAbsoluteX() + TRASHCAN_PADDING;
        int right = this.getAbsoluteX() + TRASHCAN_PADDING + TRASHCAN_HITBOX_SIZE;

        int bottom = this.getAbsoluteY() + this.getHeight() - TRASHCAN_PADDING;
        int top = bottom - TRASHCAN_HITBOX_SIZE;

        return mouseX > left && mouseX < right && mouseY < bottom && mouseY > top;
    }
}