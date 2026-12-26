package io.github.sst.remake.gui.screen.maps;

import io.github.sst.remake.Client;
import io.github.sst.remake.gui.framework.core.GuiComponent;
import io.github.sst.remake.gui.framework.core.InteractiveWidget;
import io.github.sst.remake.gui.framework.widget.Button;
import io.github.sst.remake.util.math.anim.AnimationUtils;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontAlignment;
import io.github.sst.remake.util.render.font.FontUtils;

public class WaypointContextMenu extends InteractiveWidget {
    private static final int MENU_WIDTH = 130;
    private static final int ROW_HEIGHT = 26;
    private static final int PADDING = 6;
    private static final int CORNER_RADIUS = 8;
    private static final int OPTION_COUNT = 3;

    private final WaypointList waypointList;
    private final AnimationUtils openAnimation;

    public WaypointContextMenu(GuiComponent parent, WaypointRow row, WaypointList waypointList, int x, int y) {
        super(parent, "waypointContextMenu-" + System.nanoTime(), x, y, MENU_WIDTH, PADDING * 2 + ROW_HEIGHT * OPTION_COUNT, false);

        this.waypointList = waypointList;
        this.openAnimation = new AnimationUtils(120, 120);
        this.openAnimation.changeDirection(AnimationUtils.Direction.BACKWARDS);
        this.setReAddChildren(true);
        this.setListening(false);

        addOption("Go to", 0, () -> Client.INSTANCE.pathProcessor.setPath(
                row.position.getX(),
                row.position.getY() - 1,
                row.position.getZ()
        ));

        addOption("Center", 1, () -> {
            MapPanel mapPanel = (MapPanel) waypointList.getParent();
            mapPanel.worldMapView.centerOn(row.position.getX(), row.position.getZ());
        });

        addOption("Delete", 2, () -> waypointList.removeWaypointRow(row));
    }

    private void addOption(String label, int index, Runnable action) {
        Button button = new Button(
                this,
                label,
                PADDING,
                PADDING + index * ROW_HEIGHT,
                MENU_WIDTH - PADDING * 2,
                ROW_HEIGHT,
                new ColorHelper(
                        ClientColors.LIGHT_GRAY,
                        -1381654,
                        ClientColors.BLACK,
                        FontAlignment.LEFT,
                        FontAlignment.CENTER
                ),
                label,
                FontUtils.HELVETICA_LIGHT_18
        );
        button.setTextOffsetX(10);
        button.onClick((parent, mouseButton) -> {
            action.run();
            close();
        });
        this.addToList(button);
    }

    public void close() {
        this.setSelfVisible(false);
        if (this.parent != null) {
            this.parent.addRunnable(() -> this.parent.queueChildRemoval(this));
        }
        if (this.waypointList != null) {
            this.waypointList.onContextMenuClosed(this);
        }
    }

    @Override
    public void draw(float partialTicks) {
        float progress = this.openAnimation.calcPercent();
        if (progress == 0.0F && !this.isSelfVisible()) {
            return;
        }

        RenderUtils.drawRoundedRect(
                (float) this.x,
                (float) this.y,
                (float) (this.x + this.width),
                (float) (this.y + this.height),
                ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, progress)
        );
        RenderUtils.drawRoundedRect(
                (float) this.x,
                (float) this.y,
                (float) this.width,
                (float) this.height,
                (float) CORNER_RADIUS,
                progress * 0.2F
        );

        StateManager.pushMatrix();
        super.draw(partialTicks);
        StateManager.popMatrix();
    }
}