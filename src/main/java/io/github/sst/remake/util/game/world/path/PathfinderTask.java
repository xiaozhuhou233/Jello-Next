package io.github.sst.remake.util.game.world.path;

public class PathfinderTask {
    public int maxIterations = 7000;
    public boolean allowVerticalMovement = false;
    public boolean unusedFlag = false;
    public boolean canBreakBlocks = false;
    public boolean simplifyPath = false;
    public boolean canPlaceBlocks = false;
    public int blockBreakCost = 100;
    public PathNode startNode;
    public PathGoal goal;

    public PathfinderTask(PathNode startNode, PathGoal goal) {
        this.startNode = startNode;
        this.goal = goal;
    }

    public PathfinderTask(PathNode startNode, PathNode targetNode) {
        this(startNode, new BlockPosGoal(targetNode.position, false));
    }
}
