package io.github.sst.remake.util.game.world.path;

import net.minecraft.util.math.Vec3i;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class Pathfinder {
    public PathGoal goal;
    public Vec3i currentDirection;
    public PathPosition currentPosition;
    public PathNode currentNode;
    public PathfinderTask currentTask;
    public int iterationCount = 0;

    public List<PathNode> getSuccessors(PathNode node, PathfinderTask task) {
        this.currentNode = node;
        this.currentPosition = node.position;
        this.currentPosition.sourceNode = node;

        boolean headSpaceClear = this.currentPosition.offset(0.0F, 2.0F, 0.0F).isWalkable();
        List<PathNode> successors = new ArrayList<>();
        List<PathDirection> directions = task.allowVerticalMovement
                ? PathDirection.allDirections()
                : PathDirection.horizontalDirections();
        int jumpCost = 8;
        int fallCost = 5;
        int breakCost = task.blockBreakCost;

        if (!task.allowVerticalMovement) {
            if (task.canBreakBlocks) {
                PathPosition posUp1 = this.currentPosition.offset(0.0F, 1, 0.0F);
                PathPosition posUp2 = this.currentPosition.offset(0.0F, 2, 0.0F);
                if (!posUp1.isWalkable() && !posUp1.isInLiquidOrFallingBlock()
                        && !posUp1.isUnbreakable() && !posUp2.isUnbreakable()) {
                    successors.add(new PathNode(posUp1, breakCost, MovementType.JUMP)
                            .markBreak(posUp1, true)
                            .markBreak(posUp2, false));
                }
            }

            for (PathDirection direction : directions) {
                this.currentDirection = direction.vector;

                PathPosition posUp1 = this.offsetCurrentPosition(0.0F, 1);
                PathPosition posForward1Up1 = this.offsetCurrentPosition(1.0F, 1);
                PathPosition posForward1 = this.offsetCurrentPosition(1.0F, 0);
                PathPosition posDown1 = this.offsetCurrentPosition(0.0F, -1);
                boolean groundBelow = posDown1.isSolid();

                if (task.canBreakBlocks) {
                    PathPosition posDown2 = this.offsetCurrentPosition(0.0F, -2);
                    if (posDown1.isSolid() && !posDown1.isUnbreakable() && posDown2.isSolid()) {
                        successors.add(new PathNode(posDown1, breakCost, MovementType.WALK).markBreak(posDown1, false));
                    }
                }

                if (!posForward1.isWalkable() && posForward1Up1.isWalkable() && posUp1.isWalkable() && groundBelow) {
                    if (posForward1.isSolid()) {
                        PathPosition posForward1Up1Check = this.offsetCurrentPosition(1.0F, 1);
                        if (posForward1Up1Check.isWalkable()) {
                            successors.add(new PathNode(posForward1Up1, jumpCost, MovementType.JUMP));
                        }
                    }
                } else {
                    if (task.canBreakBlocks) {
                        PathPosition posUp2 = this.offsetCurrentPosition(0.0F, 2);
                        PathPosition posForward1Up1Again = this.offsetCurrentPosition(1.0F, 1);
                        PathPosition posForward1Again = this.offsetCurrentPosition(1.0F, 0);

                        if (groundBelow
                                && posForward1Again.isSolid()
                                && (posForward1Again.isSolid() || posForward1Up1Again.isSolid() || posUp2.isSolid())
                                && !posForward1Up1Again.isUnbreakable()
                                && !posUp1.isUnbreakable()) {
                            int solidCount = (posForward1Again.isSolid() ? 1 : 0)
                                    + (posForward1Up1Again.isSolid() ? 1 : 0)
                                    + (posUp2.isSolid() ? 1 : 0);
                            successors.add(new PathNode(posForward1Up1Again, breakCost + solidCount * 7, MovementType.JUMP)
                                    .markBreak(posForward1Up1Again, true)
                                    .markBreak(posUp2, false));
                        }
                    }

                    PathPosition posForward1Down1 = this.offsetCurrentPosition(1.0F, -1);
                    if (posForward1Down1.isSolid() && posForward1.isWalkable()) {
                        int cost = 1;
                        if (this.currentNode.parent != null
                                && this.currentNode.parent.movementType == MovementType.WALK
                                && direction != this.currentNode.parent.direction) {
                            cost = 0;
                        }
                        successors.add(new PathNode(posForward1, cost, MovementType.WALK, direction));
                    } else {
                        if (task.canBreakBlocks && groundBelow && !posForward1.isInLiquidOrFallingBlock()
                                && !posForward1.isUnbreakable() && !posForward1.isWalkable() && posForward1Down1.isSolid()) {
                            successors.add(new PathNode(posForward1, breakCost, MovementType.WALK)
                                    .markBreak(posForward1, true));
                        }

                        if (posForward1.isWalkable()) {
                            PathPosition posForward1Down2 = this.offsetCurrentPosition(1.0F, -2);
                            if (posForward1Down1.isWalkable()) {
                                if (!posForward1Down2.isSolid()) {
                                    if (posForward1Down2.isWalkable() && groundBelow) {
                                        PathPosition posForward1Down3 = this.offsetCurrentPosition(1.0F, -3);
                                        if (!posForward1Down3.isSolid()) {
                                            if (posForward1Down3.isWalkable()) {
                                                PathPosition posForward1Down4 = this.offsetCurrentPosition(1.0F, -4);
                                                if (posForward1Down4.isSolid()) {
                                                    successors.add(new PathNode(posForward1Down3, fallCost));
                                                }
                                            }
                                        } else {
                                            successors.add(new PathNode(posForward1Down2, fallCost));
                                        }
                                    }
                                } else {
                                    successors.add(new PathNode(posForward1Down1, fallCost));
                                }
                            }

                            PathPosition posForward1Up2 = this.offsetCurrentPosition(1.0F, 2);
                            PathPosition posForward2Up2 = this.offsetCurrentPosition(2.0F, 2);
                            PathPosition posForward2Up1 = this.offsetCurrentPosition(2.0F, 1);
                            PathPosition posForward2 = this.offsetCurrentPosition(2.0F, 0);
                            PathPosition posForward2Down1 = this.offsetCurrentPosition(2.0F, -1);
                            PathPosition posForward2Down2 = this.offsetCurrentPosition(2.0F, -2);

                            boolean addedTwoBlockGap = false;
                            if (posForward2Up1.isWalkable() && posForward2.isWalkable()
                                    && posForward2Down1.isWalkable() && posForward2Down2.isSolid()) {
                                addedTwoBlockGap = true;
                                successors.add(new PathNode(posForward2Down1, fallCost));
                            }

                            boolean addedThreeBlockGap = false;
                            if (posForward1Down2.isWalkable()) {
                                PathPosition posForward2Down3 = this.offsetCurrentPosition(2.0F, -3);
                                if (posForward2.isWalkable() && posForward2Down1.isWalkable()
                                        && posForward2Down2.isWalkable() && posForward2Down3.isSolid()) {
                                    addedThreeBlockGap = true;
                                    successors.add(new PathNode(posForward2Down2, fallCost));
                                }

                                PathPosition posForward2Down4 = this.offsetCurrentPosition(2.0F, -4);
                                if (posForward2Down1.isWalkable() && posForward2Down2.isWalkable()
                                        && posForward2Down3.isWalkable() && posForward2Down4.isSolid()) {
                                    successors.add(new PathNode(posForward2Down3, fallCost));
                                }
                            }

                            boolean canJumpTwo = headSpaceClear && posForward1Up2.isWalkable() && posForward2Up2.isWalkable();
                            if (canJumpTwo && posForward2Up1.isWalkable() && posForward2.isSolid() && groundBelow) {
                                successors.add(new PathNode(posForward2Up1, jumpCost, MovementType.JUMP));
                            }

                            boolean canJumpThree = canJumpTwo && posForward2.isWalkable() && posForward2Up1.isWalkable();
                            if (canJumpThree && posForward2Down1.isSolid() && groundBelow) {
                                successors.add(new PathNode(posForward2, jumpCost, MovementType.JUMP));
                                canJumpThree = false;
                            }

                            if (canJumpThree && groundBelow) {
                                PathPosition posForward3Up1 = this.offsetCurrentPosition(3.0F, 1);
                                PathPosition posForward3 = this.offsetCurrentPosition(3.0F, 0);
                                PathPosition posForward3Down1 = this.offsetCurrentPosition(3.0F, -1);

                                if (posForward3.isSolid() && posForward3Up1.isWalkable()) {
                                    successors.add(new PathNode(posForward3Up1, jumpCost + 2, MovementType.FALL));
                                    continue;
                                }

                                if (posForward3Up1.isWalkable() && posForward3.isWalkable() && posForward3Down1.isSolid()) {
                                    successors.add(new PathNode(posForward3, jumpCost + 4, MovementType.FALL));
                                    continue;
                                }

                                PathPosition posForward3Down2 = this.offsetCurrentPosition(3.0F, -2);
                                if (!addedTwoBlockGap && posForward3.isWalkable() && posForward3Down1.isWalkable()
                                        && posForward3Down2.isSolid()) {
                                    successors.add(new PathNode(posForward3Down1, jumpCost + 4, MovementType.FALL));
                                    continue;
                                }

                                PathPosition posForward3Down3 = this.offsetCurrentPosition(3.0F, -3);
                                if (!addedThreeBlockGap && posForward3Down1.isWalkable() && posForward3Down2.isWalkable()
                                        && posForward3Down3.isSolid()) {
                                    successors.add(new PathNode(posForward3Down2, jumpCost + 4, MovementType.FALL));
                                    continue;
                                }

                                PathPosition posForward4 = this.offsetCurrentPosition(4.0F, 0);
                                PathPosition posForward4Down1 = this.offsetCurrentPosition(4.0F, -1);
                                if (this.offsetCurrentPosition(3.0F, 1).hasTwoBlockClearance()
                                        && posForward4Down1.isSolid() && posForward4.isWalkable()) {
                                    successors.add(new PathNode(posForward4, jumpCost + 2, MovementType.FALL));
                                }
                            }

                            if (task.canPlaceBlocks && !posForward1Down1.isSolid() && posForward1.isWalkable()) {
                                successors.add(new PathNode(posForward1, 60, MovementType.PLACE, direction)
                                        .markPlace(posForward1Down1));
                            }
                        }
                    }
                }
            }
        } else {
            for (PathDirection direction : directions) {
                this.currentDirection = direction.vector;
                PathPosition posVertical = this.offsetCurrentPosition(1.0F, this.currentDirection.getY());
                if (posVertical.isWalkable()) {
                    successors.add(new PathNode(posVertical, Math.abs(this.currentDirection.getY())));
                }
            }
        }

        return successors;
    }

    private PathPosition offsetCurrentPosition(float forwardMultiplier, int y) {
        return this.currentPosition.offset(
                (float) this.currentDirection.getX() * forwardMultiplier,
                (float) y,
                (float) this.currentDirection.getZ() * forwardMultiplier);
    }

    public List<PathNode> findPath(PathfinderTask task) {
        Set<PathNode> openSet = new HashSet<>();
        Set<PathNode> closedSet = new HashSet<>();
        this.currentTask = task;
        this.goal = task.goal;

        task.startNode.heuristic = (float) this.goal.costToGoal(task.startNode.position);
        task.startNode.totalCost = task.startNode.heuristic;
        openSet.add(task.startNode);
        this.iterationCount = 0;

        while (true) {
            if (this.iterationCount > task.maxIterations) {
                throw new RuntimeException("canceled");
            }
            if (Thread.interrupted()) {
                throw new RuntimeException("canceled");
            }
            if (openSet.isEmpty()) {
                throw new RuntimeException("no route");
            }

            PathNode current = null;
            for (PathNode node : openSet) {
                if (node.blocksToBreak.isEmpty()) {
                    current = node;
                    break;
                }
            }

            for (PathNode node : openSet) {
                if (current == null || node.totalCost < current.totalCost
                        && (this.iterationCount > node.processedIteration || node.blocksToBreak.isEmpty())) {
                    current = node;
                }
            }

            if (current.blocksToBreak.isEmpty()) {
                current.processedIteration = this.iterationCount + 2500;
            } else {
                current.processedIteration = this.iterationCount;
                for (PathNode node : openSet) {
                    if (node.totalCost < current.totalCost) {
                        current = node;
                    }
                }
            }

            if (this.goal.isAtGoal(current.position)) {
                List<PathNode> path = new ArrayList<>();
                for (PathNode node = current; node.parent != null; node = node.parent) {
                    path.add(node);
                }
                path.add(task.startNode);
                return task.simplifyPath ? simplifyPath(path) : path;
            }

            openSet.remove(current);
            closedSet.add(current);

            for (PathNode successor : this.getSuccessors(current, task)) {
                if (successor == null) {
                    continue;
                }
                int newCost = current.costFromStart + successor.stepCost;
                if (!openSet.contains(successor) && !closedSet.contains(successor)) {
                    successor.costFromStart = newCost;
                    successor.heuristic = (float) (this.goal.costToGoal(successor.position) * 0.95F);
                    successor.totalCost = (float) successor.costFromStart + successor.heuristic;
                    successor.parent = current;
                    successor.brokenBlocks.addAll(current.brokenBlocks);
                    successor.blocksToPlace.addAll(current.blocksToPlace);
                    successor.processedIteration = current.processedIteration;
                    openSet.add(successor);
                }
            }

            this.iterationCount++;
        }
    }

    public static List<PathNode> simplifyPath(List<PathNode> path) {
        int maxSkipDistance = 6;
        PathNode previousOutput = null;
        PathNode lastKept = null;
        List<PathNode> simplified = new ArrayList<>();

        for (int i = 0; i < path.size(); i++) {
            PathNode node = path.get(i);
            MovementType nextMovement = MovementType.WALK;
            if (i + 1 < path.size()) {
                nextMovement = path.get(i).movementType;
            }

            if (i != 0 && i != path.size() - 1) {
                boolean canSkip = true;
                if (lastKept.movementType == node.movementType
                        && (nextMovement == MovementType.WALK || nextMovement == MovementType.PLACE
                        || node.movementType == MovementType.BREAK)) {
                    if (node.movementType == MovementType.WALK
                            && node.position.squaredDistanceTo(lastKept.position) <= (double) (maxSkipDistance * maxSkipDistance)) {
                        double minX = Math.min(lastKept.position.getX(), node.position.getX());
                        double minY = Math.min(lastKept.position.getY(), node.position.getY());
                        double minZ = Math.min(lastKept.position.getZ(), node.position.getZ());
                        double maxX = Math.max(lastKept.position.getX(), node.position.getX());
                        double maxY = Math.max(lastKept.position.getY(), node.position.getY());
                        double maxZ = Math.max(lastKept.position.getZ(), node.position.getZ());

                        skipCheck:
                        for (int x = (int) minX; (double) x <= maxX; x++) {
                            for (int y = (int) minY; (double) y <= maxY; y++) {
                                for (int z = (int) minZ; (double) z <= maxZ; z++) {
                                    if (!new PathPosition(x, y, z, node).hasSolidGround()) {
                                        canSkip = false;
                                        break skipCheck;
                                    }
                                }
                            }
                        }
                    } else {
                        canSkip = false;
                    }
                } else {
                    canSkip = false;
                }

                if (!canSkip) {
                    simplified.add(previousOutput);
                    lastKept = previousOutput;
                }
            } else {
                if (previousOutput != null) {
                    simplified.add(previousOutput);
                }
                simplified.add(node);
                lastKept = node;
            }

            previousOutput = node;
        }

        return simplified;
    }
}
