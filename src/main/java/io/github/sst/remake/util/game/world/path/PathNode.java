package io.github.sst.remake.util.game.world.path;

import java.util.HashSet;
import java.util.Set;

public class PathNode {
    public PathPosition position;
    public int extraCost;
    public int costFromStart;
    public Float heuristic;
    public Float totalCost = 0.0F;
    public int stepCost = 1;
    public int processedIteration = 2500;
    public PathNode parent;
    public MovementType movementType = MovementType.WALK;
    public PathDirection direction = PathDirection.NONE;
    public Set<Long> blocksToBreak = new HashSet<>();
    public Set<Long> noCollisionBlocks = new HashSet<>();
    public Set<Long> brokenBlocks = new HashSet<>();
    public Set<Long> blocksToPlace = new HashSet<>();

    public PathNode(PathPosition position, int extraCost, Float heuristic) {
        this.position = position;
        this.extraCost = extraCost;
        this.heuristic = heuristic;
    }

    public PathNode(PathPosition position) {
        this.position = position;
    }

    public PathNode(PathPosition position, int stepCost) {
        this.position = position;
        this.stepCost += stepCost;
    }

    public PathNode(PathPosition position, int stepCost, MovementType movementType) {
        this(position, stepCost);
        this.movementType = movementType;
    }

    public PathNode(PathPosition position, int stepCost, MovementType movementType, PathDirection direction) {
        this(position, stepCost, movementType);
        this.direction = direction;
    }

    public PathNode markBreak(PathPosition position, boolean includeBlockAbove) {
        long posLong = position.toBlockPos().asLong();
        if (includeBlockAbove) {
            long aboveLong = position.toBlockPos().up().asLong();
            this.brokenBlocks.add(aboveLong);
            this.blocksToBreak.add(aboveLong);
            this.blocksToPlace.remove(aboveLong);
        }

        this.brokenBlocks.add(posLong);
        this.blocksToBreak.add(posLong);
        this.blocksToPlace.remove(posLong);
        return this;
    }

    public PathNode markPlace(PathPosition position) {
        long posLong = position.toBlockPos().asLong();
        this.brokenBlocks.remove(posLong);
        this.blocksToPlace.add(posLong);
        return this;
    }

    public PathNode markNoCollision(PathPosition position) {
        this.noCollisionBlocks.add(position.toBlockPos().asLong());
        return this;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null || this.getClass() != obj.getClass()) {
            return false;
        }
        PathNode other = (PathNode) obj;
        return this.position.getX() == other.position.getX()
                && this.position.getY() == other.position.getY()
                && this.position.getZ() == other.position.getZ();
    }

    @Override
    public int hashCode() {
        int result = (int) ((long) this.position.getX() ^ (long) this.position.getX() >>> 32);
        result = 31 * result + (int) ((long) this.position.getY() ^ (long) this.position.getY() >>> 32);
        return 31 * result + (int) ((long) this.position.getZ() ^ (long) this.position.getZ() >>> 32);
    }
}
