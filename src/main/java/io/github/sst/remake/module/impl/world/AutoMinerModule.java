package io.github.sst.remake.module.impl.world;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.render.Render3DEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.gui.screen.notifications.Notification;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BlockListSetting;
import io.github.sst.remake.util.game.world.BlockUtils;
import io.github.sst.remake.util.game.world.path.*;
import io.github.sst.remake.util.porting.StateManager;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.block.Block;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import java.util.*;

@SuppressWarnings("DataFlowIssue")
public class AutoMinerModule extends Module {
    private static final int CHUNK_SCAN_RADIUS = 4;
    private static final int MAX_CHUNK_DISTANCE = 7;
    private static final int MIN_TARGET_SPACING = 4;
    private static final int MAX_TARGET_Y = 100;
    private static final int MAX_PATH_ITERATIONS = 30000;
    private static final int PATH_TIMEOUT_MILLIS = 1000;

    private final BlockListSetting blocks = new BlockListSetting("Blocks", "Blocks to mine.", true,
            "minecraft:coal_ore",
            "minecraft:iron_ore",
            "minecraft:gold_ore",
            "minecraft:diamond_ore",
            "minecraft:emerald_ore",
            "minecraft:lapis_ore",
            "minecraft:redstone_ore",
            "minecraft:nether_gold_ore",
            "minecraft:nether_quartz_ore",
            "minecraft:ancient_debris");

    private final List<OreChunk> scannedChunks = new ArrayList<>();
    private List<PathPosition> previousPath = new ArrayList<>();
    private List<PathPosition> currentPath = new ArrayList<>();
    private final Set<ChunkPos> dirtyChunks = new HashSet<>();
    private Thread computationThread;
    private Pathfinder pathfinder;

    public AutoMinerModule() {
        super("AutoMiner", "Automatically mines blocks.", Category.WORLD);
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        if (client.player.age < 20) {
            this.scannedChunks.clear();
            return;
        }

        List<ChunkPos> nearbyChunks = new ArrayList<>();
        for (int dx = -CHUNK_SCAN_RADIUS; dx < CHUNK_SCAN_RADIUS; dx++) {
            for (int dz = -CHUNK_SCAN_RADIUS; dz < CHUNK_SCAN_RADIUS; dz++) {
                nearbyChunks.add(new ChunkPos(client.player.getChunkPos().x + dx, client.player.getChunkPos().z + dz));
            }
        }

        ChunkPos playerChunk = new ChunkPos(client.player.getChunkPos().x, client.player.getChunkPos().z);
        this.scannedChunks.removeIf(chunk -> chunk.distanceToChunk(playerChunk) > MAX_CHUNK_DISTANCE || this.dirtyChunks.contains(chunk.getChunkPos()));
        this.dirtyChunks.clear();

        boolean addedNewChunk = false;
        chunkLoop:
        for (ChunkPos chunkPos : nearbyChunks) {
            for (OreChunk chunk : this.scannedChunks) {
                if (chunk.matchesChunk(chunkPos)) {
                    continue chunkLoop;
                }
            }

            this.scannedChunks.add(new OreChunk(chunkPos.x, chunkPos.z, this.scanChunkForTargets(chunkPos)));
            addedNewChunk = true;
            break;
        }

        if (!addedNewChunk && client.player.isOnGround() && !Client.INSTANCE.pathProcessor.hasPath()
                && this.computationThread == null) {
            List<BlockPos> targets = this.collectOreTargets();
            Client.INSTANCE.notificationProcessor.send(new Notification("AutoMiner", "Computing...", Resources.DIRECTION_ICON));
            this.computationThread = new Thread(() -> this.computePaths(targets));
            this.computationThread.start();
        }

        if (this.pathfinder != null && this.computationThread != null) {
            if (client.player.age % 20 == 0) {
                this.previousPath = this.currentPath;
                this.currentPath = this.reconstructPath();
            }

            Client.INSTANCE.notificationProcessor
                    .send(new Notification("AutoMiner", "Computing... (" + this.pathfinder.iterationCount + ")",
                            Resources.DIRECTION_ICON));
        }
    }

    @Subscribe
    public void onReceive(ReceivePacketEvent event) {
        if (event.packet instanceof BlockUpdateS2CPacket) {
            markChunkDirty(client.world.getChunk(((BlockUpdateS2CPacket) event.packet).getPos()).getPos());
        } else if (event.packet instanceof ChunkDeltaUpdateS2CPacket) {
            markChunkDirty(new ChunkPos(
                    ((ChunkDeltaUpdateS2CPacket) event.packet).sectionPos.getX(),
                    ((ChunkDeltaUpdateS2CPacket) event.packet).sectionPos.getY()
            ));
        } else if (event.packet instanceof ChunkDataS2CPacket && client.world != null) {
            markChunkDirty(new ChunkPos(
                    ((ChunkDataS2CPacket) event.packet).getChunkX(),
                    ((ChunkDataS2CPacket) event.packet).getChunkZ()
            ));
        }
    }

    @Subscribe
    public void onRender(Render3DEvent event) {
        if (pathfinder == null || computationThread == null) {
            currentPath.clear();
            return;
        }

        renderSelection();
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        scannedChunks.clear();
        dirtyChunks.clear();
    }

    @Override
    public void onEnable() {
        stopComputation();
        scannedChunks.clear();
        dirtyChunks.clear();
        currentPath.clear();
        previousPath.clear();
        Client.INSTANCE.pathProcessor.clearPath();
        Client.INSTANCE.notificationProcessor.send(new Notification("AutoMiner", "Scanning Terrain..."));
    }

    @Override
    public void onDisable() {
        stopComputation();
        scannedChunks.clear();
        dirtyChunks.clear();
        Client.INSTANCE.pathProcessor.clearPath();
    }

    private void computePaths(List<BlockPos> targets) {
        boolean pathFound = false;

        for (BlockPos target : targets) {
            try {
                pathfinder = new Pathfinder();
                PathNode startNode = new PathNode(new PathPosition(client.player.getBlockPos()));
                PathNode targetNode = new PathNode(new PathPosition(target));
                double distance = targetNode.position.distanceTo(startNode.position);
                int maxIterations = (int) Math.min(MAX_PATH_ITERATIONS, 5000.0 + distance * 100.0);
                PathfinderTask task = new PathfinderTask(startNode, targetNode);
                task.maxIterations = maxIterations;
                task.canBreakBlocks = true;
                task.blockBreakCost = 14;
                task.simplifyPath = true;

                List<PathNode> path = pathfinder.findPath(task);
                if (path.size() > 1) {
                    Client.INSTANCE.pathProcessor.setPath(path);
                    Client.INSTANCE.notificationProcessor.send(new Notification("AutoMiner", "Solved in " + path.size() + " steps! (" + pathfinder.iterationCount + ":" + maxIterations + ")", Resources.DIRECTION_ICON));
                    pathFound = true;
                    break;
                }
            } catch (Exception e) {
                Client.LOGGER.warn("Failed to compute a path", e);
            }
        }

        try {
            if (!pathFound) {
                Client.INSTANCE.notificationProcessor.send(new Notification("AutoMiner", "Could not find any safe path. (" + targets.size() + ")", Resources.DIRECTION_ICON));
                Thread.sleep(PATH_TIMEOUT_MILLIS);
            }
        } catch (InterruptedException ignored) {
        }

        computationThread = null;
    }

    private void renderSelection() {
        StateManager.pushMatrix();
        StateManager.enable(GL11.GL_LINE_SMOOTH);
        StateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        StateManager.enable(GL11.GL_BLEND);
        StateManager.disable(GL11.GL_TEXTURE_2D);
        StateManager.disable(GL11.GL_DEPTH_TEST);
        StateManager.enable(GL13.GL_MULTISAMPLE);
        StateManager.lineWidth(1.4f);
        StateManager.color4d(1.0, 1.0, 1.0, 0.44f);
        StateManager.begin(GL11.GL_LINE_STRIP);

        float progress = Math.min(1.0F, ((float) (client.player.age % 20) + client.getRenderTickCounter().getTickProgress(false)) / 20.0f);
        int nodesToDraw = (int) ((float) currentPath.size() * progress);

        for (int i = 0; i < nodesToDraw; i++) {
            PathPosition current = currentPath.get(i);
            PathPosition previous = i < previousPath.size() ? previousPath.get(i) : current;

            double x = previous.getX() + (current.getX() - previous.getX());
            double y = previous.getY() + (current.getY() - previous.getY());
            double z = previous.getZ() + (current.getZ() - previous.getZ());

            StateManager.vertex3d(
                    x - client.gameRenderer.getCamera().getCameraPos().getX() + 0.5,
                    y - client.gameRenderer.getCamera().getCameraPos().getY(),
                    z - client.gameRenderer.getCamera().getCameraPos().getZ() + 0.5);
        }

        StateManager.end();
        StateManager.pushMatrix();
        StateManager.translated(
                client.gameRenderer.getCamera().getCameraPos().getX(),
                client.gameRenderer.getCamera().getCameraPos().getY(),
                client.gameRenderer.getCamera().getCameraPos().getZ());
        StateManager.popMatrix();
        StateManager.disable(GL11.GL_BLEND);
        StateManager.enable(GL11.GL_TEXTURE_2D);
        StateManager.enable(GL11.GL_DEPTH_TEST);
        StateManager.disable(GL13.GL_MULTISAMPLE);
        StateManager.disable(GL11.GL_LINE_SMOOTH);
        StateManager.popMatrix();
    }

    private List<BlockPos> collectOreTargets() {
        List<BlockPos> targets = new ArrayList<>();

        for (OreChunk chunk : scannedChunks) {
            targets.addAll(chunk.orePositions);
        }

        BlockUtils.sortBlockPositionsByDistanceToPlayer(targets);

        if (targets.size() <= 1) {
            return targets;
        }

        List<BlockPos> spacedTargets = new ArrayList<>();
        spacedTargets.add(targets.get(0));

        for (BlockPos target : targets) {
            BlockPos lastTarget = spacedTargets.get(spacedTargets.size() - 1);
            double distance = Math.sqrt(target.getSquaredDistance(lastTarget));
            if (distance > MIN_TARGET_SPACING && !PathPosition.isAdjacentToLiquid(target)) {
                spacedTargets.add(target);
            }
        }

        return spacedTargets;
    }

    private List<BlockPos> scanChunkForTargets(ChunkPos chunkPos) {
        List<BlockPos> targetPositions = new ArrayList<>();
        Set<Block> targetBlocks = this.getTargetBlocks();

        if (targetBlocks.isEmpty()) {
            return targetPositions;
        }

        int startX = chunkPos.x * 16;
        int startZ = chunkPos.z * 16;
        int endX = startX + 15;
        int endZ = startZ + 15;

        for (int y = 1; y <= MAX_TARGET_Y; y++) {
            for (int x = startX; x <= endX; x++) {
                for (int z = startZ; z <= endZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (targetBlocks.contains(client.world.getBlockState(pos).getBlock())) {
                        targetPositions.add(pos);
                    }
                }
            }
        }

        return targetPositions;
    }

    private Set<Block> getTargetBlocks() {
        Set<Block> targetBlocks = new HashSet<>();
        for (String id : this.blocks.value) {
            Identifier identifier = Identifier.of(id);
            if (net.minecraft.registry.Registries.BLOCK.containsId(identifier)) {
                targetBlocks.add(net.minecraft.registry.Registries.BLOCK.get(identifier));
            }
        }
        return targetBlocks;
    }

    private List<PathPosition> reconstructPath() {
        List<PathPosition> path = new ArrayList<>();
        for (PathNode node = pathfinder.currentNode; node != null; node = node.parent) {
            path.add(node.position);
        }
        Collections.reverse(path);
        return path;
    }

    private void markChunkDirty(ChunkPos chunkPos) {
        for (OreChunk chunk : scannedChunks) {
            if (chunk.matchesChunk(chunkPos)) {
                dirtyChunks.add(chunk.getChunkPos());
            }
        }
    }

    private void stopComputation() {
        if (computationThread != null) {
            computationThread.interrupt();
        }
        computationThread = null;
    }
}