package io.github.sst.remake.util.game.world.path;

public abstract class PathGoal {
    public abstract boolean isAtGoal(PathPosition position);

    public abstract double costToGoal(PathPosition position);
}
