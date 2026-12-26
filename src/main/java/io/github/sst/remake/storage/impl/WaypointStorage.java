package io.github.sst.remake.storage.impl;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sst.remake.Client;
import io.github.sst.remake.storage.Storage;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.client.waypoint.Waypoint;
import io.github.sst.remake.util.game.world.WaypointUtils;
import io.github.sst.remake.util.system.io.FileUtils;
import io.github.sst.remake.util.system.io.GsonUtils;

import java.util.ArrayList;
import java.util.List;

public final class WaypointStorage extends Storage {
    private List<Waypoint> waypoints;
    private String logicalIdentifier;
    private boolean loaded = false;

    @Override
    public void init() {
        waypoints = new ArrayList<>();

        if (!ConfigUtils.WAYPOINTS_FOLDER.exists()) {
            ConfigUtils.WAYPOINTS_FOLDER.mkdirs();
        }

        load();
    }

    public List<Waypoint> getWaypoints() {
        if (!loaded) {
            load();
        }

        return waypoints;
    }

    public void add(Waypoint waypoint) {
        this.waypoints.add(waypoint);
        save();
    }

    public void reset() {
        this.waypoints.clear();
        this.loaded = false;
    }

    public void setLogicalIdentifier(String logicalIdentifier) {
        this.logicalIdentifier = logicalIdentifier;
    }

    public void save() {
        try {
            if (this.logicalIdentifier == null) return;

            String fileContent = FileUtils.readFile(ConfigUtils.WAYPOINTS_FILE);
            JsonObject allWaypointsObject = fileContent.trim().isEmpty() ? new JsonObject() : new JsonParser().parse(fileContent).getAsJsonObject();

            JsonArray currentWorldWaypointsArray = new JsonArray();
            for (Waypoint waypoint : this.waypoints) {
                JsonObject waypointObject = new JsonObject();
                waypointObject.addProperty("name", waypoint.name);
                waypointObject.addProperty("color", waypoint.color);
                waypointObject.addProperty("x", waypoint.x);
                waypointObject.addProperty("z", waypoint.z);
                currentWorldWaypointsArray.add(waypointObject);
            }

            allWaypointsObject.add(this.logicalIdentifier, currentWorldWaypointsArray);

            GsonUtils.save(allWaypointsObject, ConfigUtils.WAYPOINTS_FILE);
        } catch (Exception e) {
            Client.LOGGER.error("Failed to save waypoints", e);
        }
    }

    public void load() {
        try {
            this.waypoints.clear();
            this.logicalIdentifier = WaypointUtils.getWorldIdentifier();

            String fileContent = FileUtils.readFile(ConfigUtils.WAYPOINTS_FILE);
            if (fileContent.trim().isEmpty()) {
                this.loaded = true;
                return;
            }

            JsonObject allWaypointsObject = new JsonParser().parse(fileContent).getAsJsonObject();

            if (allWaypointsObject.has(this.logicalIdentifier)) {
                JsonArray waypointsArray = allWaypointsObject.getAsJsonArray(this.logicalIdentifier);
                for (int i = 0; i < waypointsArray.size(); i++) {
                    JsonObject waypointJson = waypointsArray.get(i).getAsJsonObject();
                    this.waypoints.add(new Waypoint(waypointJson, this.logicalIdentifier));
                }
            }

            this.loaded = true;
        } catch (Exception e) {
            Client.LOGGER.error("Failed to load waypoints from file", e);
        }
    }
}
