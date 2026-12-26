package io.github.sst.remake.command.impl;

import io.github.sst.remake.Client;
import io.github.sst.remake.command.Command;
import io.github.sst.remake.util.client.waypoint.Waypoint;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public class GotoCommand extends Command {
    public GotoCommand() {
        super("goto", "Walk to the given coordinates or a saved waypoint.");
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 0) {
            sendUsage();
            return;
        }

        if (args.length == 3) {
            try {
                float x = Float.parseFloat(args[0]);
                float y = Float.parseFloat(args[1]);
                float z = Float.parseFloat(args[2]);

                if (client.player == null || client.world == null) {
                    addChatMessage("&cCannot compute a path while not in a world.");
                    return;
                }

                addChatMessage("&aGoing to &b" + x + ", " + y + ", " + z + "&a.");
                Client.INSTANCE.pathProcessor.setPath(x, y, z);
                return;
            } catch (NumberFormatException ignored) {
            }
        }

        String waypointName = String.join(" ", args);
        Waypoint waypoint = findWaypoint(waypointName);
        if (waypoint == null) {
            addChatMessage("&cWaypoint '&e" + waypointName + "' &cnot found in this world.");
            sendUsage();
            return;
        }

        if (client.player == null || client.world == null) {
            addChatMessage("&cCannot compute a path while not in a world.");
            return;
        }

        addChatMessage("&aGoing to waypoint &b" + waypoint.name + " &7(" + waypoint.x + ", " + waypoint.z + ")&a.");
        Client.INSTANCE.pathProcessor.setPath(waypoint.x, waypoint.y, waypoint.z);
    }

    private void sendUsage() {
        addChatMessage("&cUsage: .goto <x> <y> <z> &7or &c.goto <waypoint>");
    }

    private Waypoint findWaypoint(String name) {
        for (Waypoint waypoint : Client.INSTANCE.waypointStorage.getWaypoints()) {
            if (waypoint.name != null && waypoint.name.equalsIgnoreCase(name)) {
                return waypoint;
            }
        }
        return null;
    }

    @Override
    public List<String> tab(String[] args) {
        if (args.length >= 1 && args[0].matches("-?\\d+(\\.\\d*)?")) { // User is typing coordinates.
            return new ArrayList<>();
        }

        String prefix = String.join(" ", args).toLowerCase(Locale.ROOT);
        return Client.INSTANCE.waypointStorage.getWaypoints().stream()
                .map(waypoint -> waypoint.name)
                .filter(name -> name != null && name.toLowerCase(Locale.ROOT).startsWith(prefix))
                .collect(Collectors.toList());
    }
}