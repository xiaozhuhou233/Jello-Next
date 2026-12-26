package io.github.sst.remake.util.game.world.path;

public class BlockPosGoal extends PathGoal {
    public final PathPosition targetPos;
    public final boolean exact;

    public BlockPosGoal(PathPosition targetPos, boolean exact) {
        this.targetPos = targetPos;
        this.exact = exact;
    }

    @Override
    public boolean isAtGoal(PathPosition position) {
        return !this.exact
                ? position.manhattanDistanceTo(this.targetPos) == 0.0
                : position.manhattanDistanceTo(this.targetPos) == 1.0;
    }

    @Override
    public double costToGoal(PathPosition position) {
        return this.targetPos.squaredDistanceTo(position);
    }
}
