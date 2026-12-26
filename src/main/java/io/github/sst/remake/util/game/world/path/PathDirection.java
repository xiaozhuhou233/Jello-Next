package io.github.sst.remake.util.game.world.path;

import net.minecraft.util.math.Vec3i;

import java.util.Arrays;
import java.util.List;

public enum PathDirection {
    NONE(null),
    WEST(new Vec3i(-1, 0, 0)),
    EAST(new Vec3i(1, 0, 0)),
    NORTH(new Vec3i(0, 0, -1)),
    SOUTH(new Vec3i(0, 0, 1)),
    CENTER(new Vec3i(0, 0, 0)),
    UP(new Vec3i(0, 1, 0)),
    DOWN(new Vec3i(0, -1, 0));

    public final Vec3i vector;

    PathDirection(Vec3i vector) {
        this.vector = vector;
    }

    public static List<PathDirection> allDirections() {
        return Arrays.asList(WEST, EAST, NORTH, SOUTH, UP, DOWN);
    }

    public static List<PathDirection> horizontalDirections() {
        return Arrays.asList(WEST, EAST, NORTH, SOUTH);
    }
}
