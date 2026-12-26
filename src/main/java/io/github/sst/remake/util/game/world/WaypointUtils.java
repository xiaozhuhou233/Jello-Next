package io.github.sst.remake.util.game.world;

import io.github.sst.remake.Client;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.game.world.data.Chunk;
import io.github.sst.remake.util.game.world.data.MapRegion;
import io.github.sst.remake.util.game.world.data.RegionPos;
import io.github.sst.remake.util.math.color.ColorHelper;
import net.minecraft.block.Blocks;
import net.minecraft.block.MapColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.state.property.Properties;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.WorldChunk;
import org.lwjgl.BufferUtils;

import java.awt.*;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

public class WaypointUtils implements IMinecraft {
    public static final ConcurrentHashMap<Long, MapRegion> regionCache = new ConcurrentHashMap<>();

    public static final List<ChunkPos> processedChunks = new CopyOnWriteArrayList<>();
    public static final List<ChunkPos> borderChunks = new CopyOnWriteArrayList<>();
    public static final List<RegionPos> missingRegionFiles = new CopyOnWriteArrayList<>();
    private static final AtomicLong mapDataVersion = new AtomicLong(0L);

    public static ByteBuffer defaultChunkBuffer = BufferUtils.createByteBuffer(10 * 16 * 10 * 16 * 3);

    public static void markMapDataDirty() {
        mapDataVersion.incrementAndGet();
    }

    public static long getMapDataVersion() {
        return mapDataVersion.get();
    }

    public static String getRegionFilePath(String baseDir, WorldChunk chunk) {
        RegionPos regionPos = RegionPos.fromChunkPos(chunk.getPos());
        return baseDir + "/" + regionPos.x + "c" + regionPos.z + ConfigUtils.WAYPOINT_EXTENSION;
    }

    public static String getRegionFilePath(String baseDir, MapRegion region) {
        return baseDir + "/" + region.regionX + "c" + region.regionZ + ConfigUtils.WAYPOINT_EXTENSION;
    }

    public static String getRegionFilePath(String baseDir, RegionPos regionPos) {
        return baseDir + "/" + regionPos.x + "c" + regionPos.z + ConfigUtils.WAYPOINT_EXTENSION;
    }

    public static String getWorldIdentifier() {
        if (client.getServer() != null) {
            return "local/" + getLocalWorldDirectoryName(client.getServer());
        }

        if (client.getCurrentServerEntry() != null) {
            return "server/" + client.getCurrentServerEntry().address.replaceAll("[^A-Za-z0-9._-]", "_");
        }

        return "local/local";
    }

    private static String getLocalWorldDirectoryName(MinecraftServer server) {
        Path worldDirectory = server.getSavePath(WorldSavePath.LEVEL_DAT).getParent();
        Path directoryName = worldDirectory == null ? null : worldDirectory.getFileName();

        if (directoryName != null) {
            return directoryName.toString();
        }

        return server.getSaveProperties().getLevelName();
    }

    public static boolean areNeighborsLoaded(WorldChunk chunk) {
        WorldChunk oneChunkForward = client.world.getChunk(chunk.getPos().x, chunk.getPos().z + 1);
        WorldChunk oneChunkBackward = client.world.getChunk(chunk.getPos().x, chunk.getPos().z - 1);
        return oneChunkForward != null && !oneChunkForward.isEmpty() && oneChunkBackward != null && !oneChunkBackward.isEmpty();
    }

    public static ByteBuffer generateChunkMap(WorldChunk chunk, boolean shade) {
        ByteBuffer chunkBuffer = BufferUtils.createByteBuffer(768);
        int x16 = chunk.getPos().x * 16;
        int z16 = chunk.getPos().z * 16;

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                BlockPos pos = new BlockPos(x16 + x, 64, z16 + z);
                int height = getWaypointHeight(
                        new BlockPos(pos.getX(), chunk.getHeightmap(Heightmap.Type.WORLD_SURFACE).get(x, z) - 1, pos.getZ()), shade
                );
                chunkBuffer.put((byte) (height >> 16 & 0xFF));
                chunkBuffer.put((byte) (height >> 8 & 0xFF));
                chunkBuffer.put((byte) (height & 0xFF));
            }
        }

        ((Buffer) chunkBuffer).flip();
        return chunkBuffer;
    }

    public static Chunk createMapTexture(ChunkPos chunkPos, int size) {
        List<ChunkPos> chunkPositions = new ArrayList<>();

        for (int i = -size / 2; i < size / 2; i++) {
            for (int j = -size / 2; j < size / 2; j++) {
                chunkPositions.add(new ChunkPos(chunkPos.x + i, chunkPos.z + j));
            }
        }

        ByteBuffer buffer = BufferUtils.createByteBuffer(size * 16 * size * 16 * 3);
        int i = 0;
        int bufferPos = buffer.position();

        for (ChunkPos pos : chunkPositions) {
            ByteBuffer chunkBuffer = defaultChunkBuffer.duplicate();
            ((Buffer) chunkBuffer).position(0);
            RegionPos regionPos = RegionPos.fromChunkPos(pos);
            MapRegion mapRegion = regionCache.get(regionPos.toLong());
            if (mapRegion != null) {
                ByteBuffer data = mapRegion.getChunkData(pos);
                if (data != null) {
                    chunkBuffer = data.duplicate();
                }
            } else {
                try {
                    if (loadRegionFromFile(regionPos)) {
                        mapRegion = regionCache.get(regionPos.toLong());
                        ByteBuffer data = mapRegion.getChunkData(pos);
                        if (data != null) {
                            chunkBuffer = data.duplicate();
                        }
                    }
                } catch (IOException e) {
                    Client.LOGGER.warn("Failed to create map texture", e);
                }
            }

            int currentPos = buffer.position();
            int pos2 = buffer.position();

            for (int j = 0; j < 16; j++) {
                for (int k = 0; k < 16; k++) {
                    buffer.put(chunkBuffer.get());
                    buffer.put(chunkBuffer.get());
                    buffer.put(chunkBuffer.get());
                }

                currentPos += 16 * size * 3;
                if (currentPos < buffer.limit()) {
                    ((Buffer) buffer).position(currentPos);
                }
            }

            bufferPos += 48;
            if (pos2 + 48 < buffer.limit()) {
                ((Buffer) buffer).position(pos2 + 48);
            }

            if (i != bufferPos / (48 * size)) {
                i = bufferPos / (48 * size);
                if (256 * size * 3 * i < buffer.limit()) {
                    ((Buffer) buffer).position(256 * size * 3 * i);
                }
            }

            ((Buffer) chunkBuffer).position(0);
        }

        ((Buffer) buffer).position(16 * size * 16 * size * 3);
        ((Buffer) buffer).flip();
        return new Chunk(buffer, 16 * size, 16 * size);
    }

    public static boolean loadRegionFromFile(final RegionPos regionPos) throws IOException {
        if (missingRegionFiles.contains(regionPos)) {
            return false;
        }

        final String identifier = Client.INSTANCE.mapProcessor.mapRegionIdentifier;
        final File file = new File(getRegionFilePath(identifier, regionPos));

        if (!file.exists()) {
            missingRegionFiles.add(regionPos);
            return false;
        }

        final long key = regionPos.toLong();

        MapRegion existing = regionCache.get(key);
        if (existing != null) {
            return true;
        }

        MapRegion loaded = regionCache.computeIfAbsent(key, k -> {
            try (FileInputStream fis = new FileInputStream(file);
                 ObjectInputStream ois = new ObjectInputStream(fis)) {

                MapRegion region = new MapRegion(regionPos.x, regionPos.z);
                synchronized (region) {
                    region.read(ois);
                }
                return region;

            } catch (IOException e) {
                Client.LOGGER.warn("Failed to load region file", e);
                missingRegionFiles.add(regionPos);
                return null;
            }
        });

        return loaded != null;
    }

    public static int getWaypointHeight(BlockPos pos, boolean shadeChunkBorders) {
        if (client.world.getBlockState(pos).getBlock() == Blocks.AIR) {
            pos = pos.down();
        }

        MapColor mapColor = client.world.getBlockState(pos).getMapColor(client.world, pos);
        int blockColor = mapColor.color;

        var materialAbove = client.world.getBlockState(pos.up()).getBlock();

        if (materialAbove != Blocks.SNOW_BLOCK) {
            if (materialAbove == Blocks.LAVA) {
                blockColor = MapColor.BRIGHT_RED.color;
            }
        } else {
            blockColor = -1;
        }

        if (client.world.getBlockState(pos).getOrEmpty(Properties.WATERLOGGED).orElse(false)) {
            blockColor = MapColor.WATER_BLUE.color;
        }

        int red = (blockColor & 0xFF0000) >> 16;
        int green = (blockColor & 0xFF00) >> 8;
        int blue = blockColor & 0xFF;

        blockColor = new Color(red, green, blue).getRGB();

        boolean isNotChunkBorder =
                Math.abs(pos.getZ() % 16) != 15 &&
                        Math.abs(pos.getZ() % 16) != 0;

        if (pos.getZ() < 0) {
            isNotChunkBorder =
                    Math.abs(pos.getZ() % 16) != 16 &&
                            Math.abs(pos.getZ() % 16) != 0;
        }

        if (shadeChunkBorders || isNotChunkBorder) {
            var northMaterial = client.world.getBlockState(pos.north()).getBlock();
            var southMaterial = client.world.getBlockState(pos.south()).getBlock();

            if (northMaterial == Blocks.AIR || northMaterial == Blocks.SNOW_BLOCK) {
                blockColor = ColorHelper
                        .blendColor(new Color(blockColor, true), Color.BLACK, 0.6F)
                        .getRGB();
            } else if (southMaterial == Blocks.AIR || southMaterial == Blocks.SNOW_BLOCK) {
                blockColor = ColorHelper
                        .blendColor(new Color(blockColor, true), Color.WHITE, 0.6F)
                        .getRGB();
            }
        }

        if (blockColor != -16777216) {
            blockColor = new Color(blockColor, true).getRGB();
        } else {
            blockColor = -7687425;
        }

        return blockColor;
    }
}
