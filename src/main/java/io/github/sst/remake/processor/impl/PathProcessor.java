package io.github.sst.remake.processor.impl;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.RotateEvent;
import io.github.sst.remake.event.impl.game.player.SafeWalkEvent;
import io.github.sst.remake.event.impl.game.player.TickNewAiEvent;
import io.github.sst.remake.event.impl.game.render.Render3DEvent;
import io.github.sst.remake.gui.screen.notifications.Notification;
import io.github.sst.remake.module.impl.movement.BlockFlyModule;
import io.github.sst.remake.processor.Processor;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.game.combat.RotationUtils;
import io.github.sst.remake.util.game.combat.data.Rotation;
import io.github.sst.remake.util.game.player.MovementUtils;
import io.github.sst.remake.util.game.world.BlockUtils;
import io.github.sst.remake.util.game.world.RaytraceUtils;
import io.github.sst.remake.util.game.world.WorldUtils;
import io.github.sst.remake.util.game.world.path.*;
import io.github.sst.remake.util.math.color.ClientColors;
import io.github.sst.remake.util.math.color.ColorHelper;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.RenderUtils;
import io.github.sst.remake.util.render.font.FontUtils;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.block.StairsBlock;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.font.TrueTypeFont;

import java.util.ArrayList;
import java.util.List;

@SuppressWarnings("DataFlowIssue")
public class PathProcessor extends Processor implements IMinecraft {
    private static final Rotation NO_ROTATION = new Rotation(-999.0f, -999.0f);
    private static final int MAX_PATH_ITERATIONS = 100000;
    private static final int MAX_SEGMENT_LENGTH = 96;

    private static final boolean DEBUG = false;
    private static final int DEBUG_STATE_INTERVAL = 20;

    private int debugTickCounter = 0;
    private String lastDebugState = "";

    private List<PathNode> path = new ArrayList<>();
    public Rotation rotation = new Rotation(-999.0f, -999.0f);
    public BlockPos currentBreakTarget;
    public boolean paused = true;
    public PathNode previousNode;

    private volatile Vec3d finalGoal;
    private volatile Vec3d originalGoal;
    private volatile List<PathNode> pendingSegment;
    private volatile Thread pathfinderThread;

    private static void debug(String message, Object... args) {
        if (DEBUG) {
            Client.LOGGER.info("[PathProcessor] " + message, args);
        }
    }

    private static String debugCaller() {
        StackTraceElement[] stack = new Throwable().getStackTrace();
        if (stack.length > 2) {
            StackTraceElement caller = stack[2];
            return caller.getClassName() + "." + caller.getMethodName() + ":" + caller.getLineNumber();
        }
        return "unknown";
    }

    private String stateSummary() {
        return "paused=" + paused
                + " path=" + (path == null ? "null" : path.size())
                + " pending=" + (pendingSegment == null ? "null" : pendingSegment.size())
                + " finalGoal=" + finalGoal
                + " originalGoal=" + originalGoal
                + " breakTarget=" + currentBreakTarget
                + " thread=" + (pathfinderThread == null ? "none" : pathfinderThread.getName());
    }

    private void debugState(String context) {
        if (!DEBUG) {
            return;
        }
        String state = context + " | " + stateSummary();
        if (!state.equals(lastDebugState)) {
            lastDebugState = state;
            Client.LOGGER.info("[PathProcessor] {}", state);
        }
    }

    public void clearPath() {
        debug("clearPath() called from {} ({})", debugCaller(), stateSummary());
        this.path.clear();
        rotation = NO_ROTATION;
        Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class).setEnabled(false);
        //Client.INSTANCE.moduleManager.getModule(FlightModule.class).setEnabled(false);
        this.finalGoal = null;
        this.originalGoal = null;
        this.pendingSegment = null;
        this.paused = true;
        stopPathfinderThread();
    }

    public void setPath(List<PathNode> path) {
        debug("setPath(List) called with {} nodes", path == null ? "null" : path.size());
        setActivePath(path);
        this.finalGoal = null;
        this.originalGoal = null;
        this.pendingSegment = null;
        stopPathfinderThread();
        debugState("setPath(List) done");
    }

    private void setActivePath(List<PathNode> path) {
        debug("setActivePath() called with {} nodes", path == null ? "null" : path.size());
        this.path.clear();
        rotation = NO_ROTATION;
        Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class).setEnabled(false);
        paused = false;
        if (path == null || this.path.isEmpty()) {
            previousNode = null;
        }
        this.path = path;
        debugState("setActivePath() done");
    }

    public void setPath(float x, float y, float z) {
        debug("setPath(x,y,z) requested: ({}, {}, {})", x, y, z);

        if (client.player == null || client.world == null) {
            debug("setPath(x,y,z) aborted: player={} world={}", client.player, client.world);
            return;
        }

        debug("setPath(x,y,z): player is at {}", client.player.getEntityPos());

        clearPath();
        Vec3d requestedGoal = new Vec3d(x, y, z);
        this.originalGoal = requestedGoal;
        this.finalGoal = resolveGoal(requestedGoal);

        this.paused = false;
        Client.INSTANCE.notificationProcessor.send(new Notification("Jello AI", "Computing path...", Resources.DIRECTION_ICON));
        debug("setPath(x,y,z): starting pathfinder from {} to {} (requested {})",
                client.player.getEntityPos(), this.finalGoal, requestedGoal);
        startPathfinderThread(client.player.getEntityPos(), this.finalGoal);
    }

    private Vec3d resolveGoal(Vec3d requestedGoal) {
        BlockPos requested = BlockPos.ofFloored(requestedGoal);

        Vec3d exactColumn = resolveStandingPosition(requested.getX(), requested.getZ(), requested.getY());
        if (exactColumn != null) {
            debug("resolveGoal: resolved {} to standable position {}", requestedGoal, exactColumn);
            return exactColumn;
        }

        Vec3d best = null;
        double bestDistanceSq = Double.MAX_VALUE;
        for (int radius = 1; radius <= 8; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }

                    Vec3d candidate = resolveStandingPosition(
                            requested.getX() + dx, requested.getZ() + dz, requested.getY());
                    if (candidate == null) {
                        continue;
                    }

                    double distanceSq = (candidate.x - requestedGoal.x) * (candidate.x - requestedGoal.x)
                            + (candidate.z - requestedGoal.z) * (candidate.z - requestedGoal.z);
                    if (distanceSq < bestDistanceSq) {
                        bestDistanceSq = distanceSq;
                        best = candidate;
                    }
                }
            }

            if (best != null) {
                debug("resolveGoal: column {} is not standable, using nearest standable position {} (radius {})",
                        requested, best, radius);
                return best;
            }
        }

        debug("resolveGoal: no standable position near {}, keeping requested goal", requestedGoal);
        return requestedGoal;
    }

    private Vec3d resolveStandingPosition(int x, int z, int preferredY) {
        int surfaceY = preferredY;
        try {
            surfaceY = client.world.getTopY(Heightmap.Type.WORLD_SURFACE, x, z);
        } catch (Exception e) {
            debug("resolveStandingPosition: getTopY failed at {},{}: {}", x, z, e.toString());
        }
        if (surfaceY <= 0) {
            surfaceY = preferredY;
        }

        int maxY = Math.min(255, surfaceY + 4);
        int minY = Math.max(0, surfaceY - 16);
        for (int y = maxY; y >= minY; y--) {
            PathNode sourceNode = new PathNode(new PathPosition(BlockPos.ofFloored(x, y, z)));
            PathPosition position = new PathPosition(x, y, z, sourceNode);
            if (position.isWalkable() && position.hasSolidGround()) {
                return new Vec3d(x, y, z);
            }
        }

        return null;
    }

    private Vec3d computeSegmentGoal(Vec3d startPos, Vec3d finalGoal, int maxLength) {
        double distance = startPos.distanceTo(finalGoal);
        if (distance <= maxLength) {
            return finalGoal;
        }
        double ratio = maxLength / distance;
        return new Vec3d(
                startPos.x + (finalGoal.x - startPos.x) * ratio,
                startPos.y + (finalGoal.y - startPos.y) * ratio,
                startPos.z + (finalGoal.z - startPos.z) * ratio
        );
    }

    private Vec3d findSegmentTarget(Vec3d startPos, Vec3d finalGoal, int maxLength) {
        Vec3d segmentGoal = computeSegmentGoal(startPos, finalGoal, maxLength);
        BlockPos pos = BlockPos.ofFloored(segmentGoal);
        PathNode sourceNode = new PathNode(new PathPosition(pos));
        boolean walkable = new PathPosition(pos.getX(), pos.getY(), pos.getZ(), sourceNode).isWalkable();
        debug("findSegmentTarget: maxLength={} segmentGoal={} walkable={}", maxLength, segmentGoal, walkable);
        if (walkable) {
            return segmentGoal;
        }

        // Prefer adjusting only the Y of the requested column so the path does not
        // drift sideways away from the actual destination.
        Vec3d standing = resolveStandingPosition(pos.getX(), pos.getZ(), pos.getY());
        if (standing != null) {
            debug("findSegmentTarget: segment goal {} not walkable, using standable position in the same column {}",
                    pos, standing);
            return standing;
        }

        // Only if the whole column is unusable, move to the nearest standable column.
        Vec3d best = null;
        double bestDistanceSq = Double.MAX_VALUE;
        for (int radius = 1; radius <= 5; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }

                    Vec3d candidate = resolveStandingPosition(pos.getX() + dx, pos.getZ() + dz, pos.getY());
                    if (candidate == null) {
                        continue;
                    }

                    double distanceSq = (candidate.x - segmentGoal.x) * (candidate.x - segmentGoal.x)
                            + (candidate.z - segmentGoal.z) * (candidate.z - segmentGoal.z);
                    if (distanceSq < bestDistanceSq) {
                        bestDistanceSq = distanceSq;
                        best = candidate;
                    }
                }
            }

            if (best != null) {
                debug("findSegmentTarget: segment goal {} not walkable, using nearest standable position {} (radius {})",
                        pos, best, radius);
                return best;
            }
        }

        debug("findSegmentTarget: no standable position near {}, falling back to it anyway", pos);
        return segmentGoal;
    }

    private List<PathNode> findPathWithRetry(Vec3d startPos, Vec3d finalGoal) {
        debug("findPathWithRetry: start={} finalGoal={} distance={}", startPos, finalGoal, startPos.distanceTo(finalGoal));
        for (int segmentLength = MAX_SEGMENT_LENGTH; segmentLength >= 16; segmentLength /= 2) {
            Vec3d segmentTarget = findSegmentTarget(startPos, finalGoal, segmentLength);
            long startedAt = System.nanoTime();
            List<PathNode> segment = computePath(startPos, segmentTarget);
            long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L;
            debug("findPathWithRetry: segmentLength={} target={} -> {} nodes in {} ms",
                    segmentLength, segmentTarget, segment == null ? "null" : segment.size(), elapsedMs);
            if (segment != null && segment.size() > 1) {
                return segment;
            }
        }
        debug("findPathWithRetry: all attempts failed from {} to {}", startPos, finalGoal);
        return null;
    }

    private List<PathNode> computePath(Vec3d startPos, Vec3d targetPos) {
        debug("computePath: start={} target={}", startPos, targetPos);
        PathNode startNode = new PathNode(new PathPosition(BlockPos.ofFloored(startPos)));
        PathNode targetNode = new PathNode(new PathPosition(BlockPos.ofFloored(targetPos)));

        PathfinderTask task = new PathfinderTask(startNode, targetNode);
        task.maxIterations = MAX_PATH_ITERATIONS;
        task.canBreakBlocks = true;
        task.canPlaceBlocks = true;
        task.blockBreakCost = 14;
        task.simplifyPath = true;

        try {
            Pathfinder pathfinder = new Pathfinder();
            List<PathNode> result = pathfinder.findPath(task);
            debug("computePath: success from {} to {} -> {} nodes after {} iterations",
                    startPos, targetPos, result == null ? "null" : result.size(), pathfinder.iterationCount);
            return result;
        } catch (Exception e) {
            // Previously silently thrown out, which made fails impossible to figure out.
            debug("computePath: FAILED from {} to {}: {}: {}", startPos, targetPos,
                    e.getClass().getSimpleName(), e.getMessage());
            Client.LOGGER.info("[PathProcessor] computePath stack trace", e);
            return null;
        }
    }

    private void startPathfinderThread(Vec3d startPos, Vec3d goal) {
        debug("startPathfinderThread: start={} goal={} ({})", startPos, goal, stateSummary());
        stopPathfinderThread();

        final Vec3d start = startPos;
        final Vec3d finalGoal = goal;

        this.pathfinderThread = new Thread(() -> {
            String threadName = Thread.currentThread().getName();
            debug("{} started: start={} goal={}", threadName, start, finalGoal);
            try {
                List<PathNode> segment = findPathWithRetry(start, finalGoal);
                debug("{} finished search: segment={}", threadName, segment == null ? "null" : segment.size() + " nodes");
                if (segment != null && segment.size() > 1) {
                    this.pendingSegment = segment;
                    debug("{} published pendingSegment ({} nodes); finalGoal={}", threadName, segment.size(), this.finalGoal);
                    BlockPos reachedPos = segment.get(0).position.toBlockPos();
                    BlockPos goalPos = BlockPos.ofFloored(finalGoal);
                    double goalHorizontalDistance = segment.get(0).position.horizontalDistanceTo(finalGoal);
                    if (reachedPos.equals(goalPos) || goalHorizontalDistance < 0.75) {
                        this.finalGoal = null;
                        debug("{} reached final goal {} (horizontalDistance={}), cleared finalGoal",
                                threadName, reachedPos, goalHorizontalDistance);
                    }
                } else {
                    this.pendingSegment = null;
                    Client.LOGGER.warn("Failed to compute path segment from {}, {}, {} to final goal", start.x, start.y, start.z);
                }
            } catch (Exception e) {
                Client.LOGGER.warn("Pathfinder thread failed", e);
                debug("{} failed: {}", threadName, e.toString());
                this.pendingSegment = null;
            } finally {
                this.pathfinderThread = null;
                debug("{} exited ({})", threadName, stateSummary());
            }
        }, "PathfinderThread-" + System.nanoTime());
        this.pathfinderThread.start();
    }

    private void scheduleNextSegment() {
        if (this.finalGoal == null || this.pathfinderThread != null || this.path == null || this.path.isEmpty()) {
            debug("scheduleNextSegment: skipped ({})", stateSummary());
            return;
        }

        Vec3d segmentStart = this.path.get(0).position.toCenteredVector();
        debug("scheduleNextSegment: from {} to {}", segmentStart, this.finalGoal);
        startPathfinderThread(segmentStart, this.finalGoal);
    }

    private void stopPathfinderThread() {
        if (this.pathfinderThread != null) {
            debug("stopPathfinderThread: interrupting {} from {}", this.pathfinderThread.getName(), debugCaller());
            this.pathfinderThread.interrupt();
            this.pathfinderThread = null;
        }
    }

    @Subscribe
    public void onAction(TickNewAiEvent event) {
        debugTickCounter++;
        // Only log periodically while a path/search is actually in progress. If a request
        // failed and left finalGoal set with no path or thread, don't spam every 20 ticks.
        if (DEBUG && (hasPath() || pendingSegment != null || pathfinderThread != null)
                && debugTickCounter % DEBUG_STATE_INTERVAL == 0) {
            debug("onAction tick #{}: {}", debugTickCounter, stateSummary());
        }

        if (!isActive() || currentBreakTarget != null) {
            debugState("onAction: not active (isActive=" + isActive() + ", breakTarget=" + currentBreakTarget + ")");
            if (!this.paused && this.pendingSegment != null && !this.pendingSegment.isEmpty()) {
                debug("onAction: consuming pendingSegment ({} nodes)", this.pendingSegment.size());
                setActivePath(this.pendingSegment);
                this.pendingSegment = null;
                if (this.originalGoal != null) {
                    Client.INSTANCE.notificationProcessor.send(new Notification("Jello AI", "Travelling to " + (int) this.originalGoal.x + ", " + (int) this.originalGoal.z, Resources.DIRECTION_ICON));
                }
                scheduleNextSegment();
                debugState("onAction: pending segment applied");
            } else if (this.pendingSegment != null) {
                debugState("onAction: pendingSegment is waiting because paused=true (it will never start)");
            }
            return;
        }

        double horizontalSpeed = Math.sqrt(
                client.player.getVelocity().x * client.player.getVelocity().x
                        + client.player.getVelocity().z * client.player.getVelocity().z);
        boolean onGroundStable = WorldUtils.isAboveBounds(client.player, 0.02F);

        int targetIndex = path.size() - 1;
        PathNode targetNode = path.get(targetIndex);
        MovementType movementType = targetNode.movementType;
        double horizontalDistance = targetNode.position.horizontalDistanceTo(client.player.getEntityPos());
        double arrivalThreshold = 0.25;

        boolean verticalMovement = false;
        if (previousNode != null) {
            verticalMovement = targetNode.position.getY() - previousNode.position.getY() != 0.0;
            verticalMovement |= movementType == MovementType.JUMP || movementType == MovementType.FALL;
        }

        BlockPos playerBlockPos = client.player.getBlockPos();
        if (client.player.getEntityPos().y % 1.0 >= 0.93) {
            playerBlockPos = playerBlockPos.up();
        }

        boolean atTarget = targetNode.position.toBlockPos().equals(playerBlockPos);
        if (verticalMovement && client.player.fallDistance < 2.0F) {
            atTarget |= targetNode.position.toBlockPos().up().equals(playerBlockPos);
        }

        if (client.player.isOnGround()
                || (previousNode != null && previousNode.movementType == MovementType.JUMP)) {
            PathNode previousNode = getPreviousNode();
            if (previousNode != null && !previousNode.noCollisionBlocks.isEmpty()) {
                atTarget = atTarget && horizontalDistance < 0.1;
            }

            if (getPreviousMovementType() == MovementType.FALL
                    && getPreviousNode().position.squaredDistanceTo(targetNode.position) > 16.0) {
                atTarget = atTarget && horizontalDistance < 0.1;
            } else if (movementType == MovementType.JUMP && getPreviousMovementType() == MovementType.WALK) {
                atTarget = atTarget && horizontalDistance < 0.4;
            } else {
                atTarget = atTarget && horizontalDistance < arrivalThreshold;
            }
        }

        if (movementType == MovementType.PLACE
                && client.world.getBlockState(targetNode.position.toBlockPos().down()).isAir()) {
            atTarget = false;
        }

        boolean needsFly = (getPreviousMovementType() == MovementType.JUMP
                || getPreviousMovementType() == MovementType.FALL
                || getPreviousMovementType() == MovementType.PLACE)
                && !onGroundStable;

        if (atTarget && !needsFly) {
            debug("onAction: reached node {} ({}) at player {}, {} nodes left",
                    targetNode.position.toBlockPos(), movementType, client.player.getEntityPos(), path.size() - 1);
            previousNode = path.get(targetIndex);
            path.remove(targetIndex);
            if (path.isEmpty()) {
                if (this.pendingSegment != null && !this.pendingSegment.isEmpty()) {
                    debug("onAction: segment finished, applying next pendingSegment ({} nodes)", this.pendingSegment.size());
                    setActivePath(this.pendingSegment);
                    this.pendingSegment = null;
                    scheduleNextSegment();
                    return;
                }
                debug("onAction: path complete, clearing path");
                MovementUtils.setPlayerXMotion(client.player.getVelocity().x * 0.5);
                MovementUtils.setPlayerZMotion(client.player.getVelocity().z * 0.5);
                clearPath();
                return;
            }

            targetIndex = path.size() - 1;
            targetNode = path.get(targetIndex);
            movementType = targetNode.movementType;

            float yawToNext = RotationUtils.getRotationsBetween(client.player.getEntityPos(), targetNode.position.toCenteredVector()).yaw;
            float yawOfMotion = RotationUtils.getRotationsBetween(new Vec3d(0.0, 0.0, 0.0), client.player.getVelocity().normalize()).yaw;
            float angleDelta = Math.abs(RotationUtils.getNormalizedAngleDelta(yawOfMotion, yawToNext));

            if ((!client.player.isOnGround() && angleDelta > 60.0F)
                    || (!client.player.isOnGround() && angleDelta > 45.0F && client.player.getVelocity().length() > 0.24)
                    || angleDelta > 110.0F) {
                MovementUtils.setPlayerXMotion(client.player.getVelocity().x * 0.25);
                MovementUtils.setPlayerZMotion(client.player.getVelocity().z * 0.25);
            }
        }

        if (horizontalDistance < arrivalThreshold
                && (verticalMovement || (!targetNode.blocksToBreak.isEmpty()
                && client.player.getBlockPos().getY() > targetNode.position.getY()))) {
            MovementUtils.setPlayerXMotion(client.player.getVelocity().x * 0.5);
            MovementUtils.setPlayerZMotion(client.player.getVelocity().z * 0.5);
        }

        float targetYaw = RotationUtils.getRotationsBetween(client.player.getEntityPos(), targetNode.position.toCenteredVector()).yaw;
        this.rotation.yaw = targetYaw;

        double yawCos = Math.cos(Math.toRadians(client.player.yaw - targetYaw));
        double yawSin = Math.sin(Math.toRadians(client.player.yaw - targetYaw));
        boolean areaAir = PathHelper.isAreaAir(targetNode);
        client.player.setSprinting(targetNode.blocksToBreak.isEmpty());
        double moveMultiplier = Math.min(1.0 / Math.abs(yawCos), 1.0 / Math.abs(yawSin));

        boolean collidedWithWall = !client.player.isOnGround() && client.player.horizontalCollision && movementType == MovementType.JUMP;
        if (!collidedWithWall) {
            client.player.input.movementVector = new net.minecraft.util.math.Vec2f((float) (yawSin * moveMultiplier), (float) (yawCos * moveMultiplier));
        } else {
            if (client.player.isSprinting()) {
                MovementUtils.setPlayerXMotion(client.player.getVelocity().x * 0.9);
                MovementUtils.setPlayerZMotion(client.player.getVelocity().z * 0.9);
            }

            client.player.input.movementVector = new net.minecraft.util.math.Vec2f(0.0F, 0.0F);
        }

        double strafeX = Math.cos(Math.toRadians(targetYaw + 90.0F)) * horizontalSpeed;
        double strafeZ = Math.sin(Math.toRadians(targetYaw + 90.0F)) * horizontalSpeed;
        boolean canJump = PathHelper.canJump();

        boolean gapAhead = !client.world
                .getBlockCollisions(client.player, client.player.getBoundingBox().offset(strafeX, -1.0, strafeZ)).iterator().hasNext();

        boolean placeBlock = false;
        boolean enableFly = false;

        float originalYaw = client.player.yaw;
        client.player.yaw = targetYaw;

        switch (movementType) {
            case JUMP:
                boolean shouldJump = true;
                if (targetNode.direction == PathDirection.CENTER) {
                    shouldJump = horizontalDistance < 1.14;
                    if (previousNode != null) {
                        shouldJump &= client.player.getBlockPos().getY() - targetNode.position.getY() != 0.0;
                    }
                }

                boolean straightUpJump = targetNode.position.getY() > client.player.getEntityPos().y + 0.5 && horizontalDistance < 0.5;
                if (areaAir && canJump && (horizontalDistance > 0.75 || straightUpJump) && shouldJump) {
                    if (client.world.getBlockState(targetNode.position.toBlockPos().down()).getBlock() instanceof StairsBlock
                            && horizontalDistance < 1.1) {
                        addChatMessage("YA" + horizontalDistance);
                    } else {
                        client.player.jump();
                    }
                }
                break;

            case FALL:
                client.player.setSprinting(true);
                if (areaAir && canJump && gapAhead) {
                    client.player.jump();
                }
                break;

            case BREAK:
                enableFly = true;
                break;

            case PLACE:
                placeBlock = true;
                break;
        }

        client.player.yaw = originalYaw;

        /*
        if (enableFly && !client.player.isOnGround()
                && !Client.INSTANCE.moduleManager.getModule(FlightModule.class).isEnabled()) {
            MovementUtils.setPlayerXMotion(0.0);
            MovementUtils.setPlayerZMotion(0.0);
        } else {
            if (Client.INSTANCE.moduleManager.getModule(FlightModule.class).isEnabled()
                    && !WorldUtils.isAboveBounds(client.player, 5.0F)) {
                enableFly = true;
            }

            Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class).setEnabled(placeBlock);
            Client.INSTANCE.moduleManager.getModule(FlightModule.class).setEnabled(enableFly);

            if (!needsFly || !atTarget) {
                if (targetNode.position.toCenteredVector().distanceTo(client.player.getEntityPos()) > 10.0) {
                    clearPath();
                }
            }
        }
        */

        Client.INSTANCE.moduleManager.getModule(BlockFlyModule.class).setEnabled(placeBlock);

        if (!needsFly || !atTarget) {
            double distanceToTarget = targetNode.position.toCenteredVector().distanceTo(client.player.getEntityPos());
            if (distanceToTarget > 10.0) {
                debug("onAction: target {} is {} blocks away (>10), clearing path", targetNode.position.toBlockPos(), distanceToTarget);
                clearPath();
            }
        }
    }

    @Subscribe
    public void onRender(Render3DEvent event) {
        if (!isActive() || client.player == null || client.world == null) {
            return;
        }

        for (PathNode node : path) {
            renderDebugText(node.position.getX(), node.position.getY(), node.position.getZ(), node.movementType.name());
        }

        BlockPos rayTracePos = RaytraceUtils.rayTraceBlockPos(client.player.yaw, client.player.pitch, 100.0f);
        if (rayTracePos != null && !path.isEmpty()) {
            int breakColor = ColorHelper.applyAlpha(ClientColors.LIGHT_RED, 0.05f);
            int placeColor = ColorHelper.applyAlpha(ClientColors.TOXIC_GREEN, 0.02f);

            StateManager.pushMatrix();
            StateManager.disable(GL11.GL_DEPTH_TEST);

            for (Long posLong : path.get(0).brokenBlocks) {
                BlockPos pos = BlockPos.fromLong(posLong);
                if (!client.world.getBlockState(pos).isAir()) {
                    double x = pos.getX() - client.gameRenderer.getCamera().getCameraPos().getX();
                    double y = pos.getY() - client.gameRenderer.getCamera().getCameraPos().getY();
                    double z = pos.getZ() - client.gameRenderer.getCamera().getCameraPos().getZ();
                    Box box = new Box(x, y, z, x + 1.0, y + 1.0, z + 1.0);
                    RenderUtils.render3DColoredBox(box, breakColor);
                }
            }

            for (Long posLong : path.get(0).blocksToPlace) {
                BlockPos pos = BlockPos.fromLong(posLong);
                if (client.world.getBlockState(pos).isAir()) {
                    double x = pos.getX() - client.gameRenderer.getCamera().getCameraPos().getX();
                    double y = pos.getY() - client.gameRenderer.getCamera().getCameraPos().getY();
                    double z = pos.getZ() - client.gameRenderer.getCamera().getCameraPos().getZ();
                    Box box = new Box(x, y, z, x + 1.0, y + 1.0, z + 1.0);
                    RenderUtils.render3DColoredBox(box, placeColor);
                }
            }

            StateManager.enable(GL11.GL_DEPTH_TEST);
            StateManager.popMatrix();
        }
    }

    @Subscribe
    public void onRotate(RotateEvent event) {
        if (!isActive() || client.player == null || client.world == null) {
            return;
        }

        int targetIndex = path.size() - 1;
        PathNode targetNode = path.get(targetIndex);

        List<BlockPos> breakTargets = new ArrayList<>();
        for (long posLong : targetNode.blocksToBreak) {
            BlockPos pos = BlockPos.fromLong(posLong);
            if (client.player.getEntityPos().squaredDistanceTo(pos.getX(), pos.getY(), pos.getZ()) < 9.0
                    && !PathPosition.isEnclosedByBlocks(pos)
                    && !client.world.getBlockState(pos).isAir()
                    && client.world.getBlockState(pos).getHardness(client.world, pos) >= 0.0F) {
                breakTargets.add(pos);
            }
        }

        BlockUtils.sortBlockPositionsByDistanceToPlayer(breakTargets);

        if (breakTargets.isEmpty()) {
            currentBreakTarget = null;
        } else if (currentBreakTarget != null) {
            if (client.world.getBlockState(currentBreakTarget).isAir()
                    || client.world.getBlockState(currentBreakTarget).getHardness(client.world, currentBreakTarget) < 0.0F
                    || client.player.squaredDistanceTo(
                    (double) currentBreakTarget.getX() + 0.5,
                    (double) currentBreakTarget.getY() + 0.5,
                    (double) currentBreakTarget.getZ() + 0.5) > 36.0) {
                currentBreakTarget = breakTargets.get(0);
            }

            breakBlock(currentBreakTarget, event, false);
        } else {
            currentBreakTarget = breakTargets.get(0);
            breakBlock(this.currentBreakTarget, event, true);
        }

        if (targetNode.movementType != MovementType.PLACE) {
            rotation.set(event.yaw, event.pitch);
        }
    }

    @Subscribe
    public void onSafeWalk(SafeWalkEvent event) {
        if (!isActive() || !client.player.isOnGround()) {
            return;
        }

        int targetIndex = path.size() - 1;
        PathNode targetNode = path.get(targetIndex);

        if (targetNode.movementType == MovementType.PLACE) {
            event.setSafe(true);
        }
    }

    public boolean hasPath() {
        return path != null && !path.isEmpty();
    }

    private boolean isActive() {
        return hasPath() && !paused;
    }

    public float getAdjustedYaw() {
        return isActive() ? rotation.yaw : NO_ROTATION.yaw;
    }

    public MovementType getPreviousMovementType() {
        PathNode previous = getPreviousNode();
        return previous == null ? MovementType.WALK : previous.movementType;
    }

    public PathNode getPreviousNode() {
        return previousNode;
    }

    private void renderDebugText(double x, double y, double z, String text) {
        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        StateManager.enable(GL11.GL_BLEND);
        StateManager.enable(GL11.GL_LINE_SMOOTH);
        StateManager.disable(GL11.GL_TEXTURE_2D);
        StateManager.disable(GL11.GL_DEPTH_TEST);
        StateManager.disable(GL11.GL_LIGHTING);
        StateManager.depthMask(false);

        StateManager.pushMatrix();

        StateManager.translated(
                x - client.gameRenderer.getCamera().getCameraPos().getX() + 0.5,
                y - client.gameRenderer.getCamera().getCameraPos().getY() + 0.5,
                z - client.gameRenderer.getCamera().getCameraPos().getZ() + 0.5);

        StateManager.rotatef(client.gameRenderer.getCamera().getYaw(), 0.0F, -1.0F, 0.0F);
        StateManager.rotatef(client.gameRenderer.getCamera().getPitch(), 1.0F, 0.0F, 0.0F);

        TrueTypeFont font = FontUtils.HELVETICA_LIGHT_25;

        StateManager.pushMatrix();
        StateManager.scalef(-0.01f, -0.01f, -0.01f);

        int bgColor = ColorHelper.applyAlpha(
                ColorHelper.blendColors(ClientColors.LIGHT_GRAY, ClientColors.BLACK, 75.0F),
                0.5F
        );

        RenderUtils.drawColoredRect(
                (float) (-font.getWidth(text) / 2 - 14),
                -5.0F,
                (float) font.getWidth(text) / 2.0F + 14.0F,
                (float) (font.getHeight() + 7),
                bgColor
        );

        RenderUtils.drawRoundedRect(
                (float) (-font.getWidth(text) / 2 - 14),
                -5.0F,
                (float) (font.getWidth(text) + 28),
                (float) (font.getHeight() + 12),
                20.0F,
                0.5F
        );

        StateManager.translated(-font.getWidth(text) / 2f, 0.0, 0.0);
        RenderUtils.drawString(font, 0.0f, 0.0f, text, ColorHelper.applyAlpha(ClientColors.LIGHT_GRAY, 0.8F));

        StateManager.popMatrix();
        StateManager.popMatrix();
        StateManager.enable(GL11.GL_TEXTURE_2D);
        StateManager.enable(GL11.GL_DEPTH_TEST);
        StateManager.disable(GL11.GL_LINE_SMOOTH);
        StateManager.depthMask(true);
        StateManager.disable(GL11.GL_BLEND);
    }

    private void breakBlock(BlockPos pos, RotateEvent event, boolean firstClick) {
        if (client.world.getBlockState(pos).getHardness(client.world, pos) < 0.0F) {
            return;
        }

        Direction direction = RotationUtils.getCardinalDirectionToBlock(pos);
        Rotation rotations = RotationUtils.getBlockPlacementRotations(pos, direction);
        event.set(rotations.yaw, rotations.pitch);

        client.player.swingHand(Hand.MAIN_HAND);
        client.interactionManager.updateBlockBreakingProgress(pos, direction);
    }
}