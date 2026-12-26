package io.github.sst.remake.processor.impl;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.processor.Processor;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.client.ConfigUtils;
import io.github.sst.remake.util.game.world.WaypointUtils;
import io.github.sst.remake.util.game.world.data.MapRegion;
import io.github.sst.remake.util.game.world.data.RegionPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Iterator;
import java.util.Map;

public final class MapProcessor extends Processor implements IMinecraft {
    public String mapRegionIdentifier;
    public int pendingChunkSaveCount = 0;

    @Override
    public void init() {
        int color = -7687425;

        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                WaypointUtils.defaultChunkBuffer.put((byte) (color >> 16 & 0xFF));
                WaypointUtils.defaultChunkBuffer.put((byte) (color >> 8 & 0xFF));
                WaypointUtils.defaultChunkBuffer.put((byte) (color & 0xFF));
            }
        }

        ((Buffer) WaypointUtils.defaultChunkBuffer).flip();

        super.init();
    }

    @Override
    public void shutdown() {
        try {
            saveModifiedRegions();
        } catch (IOException e) {
            Client.LOGGER.warn("Failed to save map on shutdown", e);
        } finally {
            super.shutdown();
        }
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        try {
            Client.INSTANCE.waypointStorage.save();
            saveModifiedRegions();
        } catch (IOException e) {
            Client.LOGGER.error("Failed to save waypoints", e);
        }

        this.mapRegionIdentifier = this.getFormattedIdentifier();
        Client.INSTANCE.waypointStorage.setLogicalIdentifier(this.getFormattedIdentifier());
        WaypointUtils.regionCache.clear();
        WaypointUtils.processedChunks.clear();
        WaypointUtils.borderChunks.clear();
        WaypointUtils.missingRegionFiles.clear();
        WaypointUtils.markMapDataDirty();
        Client.INSTANCE.waypointStorage.reset();
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        if (client.world != null) {
            if (this.mapRegionIdentifier != null) {
                if (client.player.age % 120 == 0) {
                    WaypointUtils.processedChunks.clear();
                }

                if (client.player.age % 140 == 0) {
                    RegionPos playerRegion = RegionPos.fromChunkPos(client.world.getChunk(client.player.getBlockPos()).getPos());
                    Iterator<Map.Entry<Long, MapRegion>> regionIterator = WaypointUtils.regionCache.entrySet().iterator();

                    while (regionIterator.hasNext()) {
                        Map.Entry<Long, MapRegion> entry = regionIterator.next();
                        RegionPos regionPos = new RegionPos(entry.getKey());
                        double deltaX = playerRegion.x - regionPos.x;
                        double deltaZ = playerRegion.z - regionPos.z;
                        double distance = Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
                        if (distance > 2.0) {
                            try {
                                ObjectOutputStream out = new ObjectOutputStream(
                                        new FileOutputStream(WaypointUtils.getRegionFilePath(this.mapRegionIdentifier, entry.getValue()))
                                );
                                entry.getValue().write(out);
                                out.close();
                            } catch (IOException e) {
                                Client.LOGGER.warn("Failed to write region", e);
                            }

                            this.pendingChunkSaveCount = Math.max(0, this.pendingChunkSaveCount - entry.getValue().chunkData.size());
                            regionIterator.remove();
                        }
                    }
                }

                String id = this.mapRegionIdentifier;
                int processedChunksCount = 0;

                for (int i = 0; i < client.world.getChunkManager().chunks.chunks.length(); i++) {
                    WorldChunk chunk = client.world.getChunkManager().chunks.chunks.get(i);
                    if (chunk != null) {
                        boolean isProcessed = WaypointUtils.processedChunks.contains(chunk.getPos());
                        boolean isBorder = WaypointUtils.borderChunks.contains(chunk.getPos());
                        if ((!isProcessed || isBorder)
                                && !chunk.isEmpty()
                                && client.world.getChunkManager().isChunkLoaded(chunk.getPos().x, chunk.getPos().z)
                                && client.world.getRegistryKey() == World.OVERWORLD) {
                            if (!isProcessed) {
                                WaypointUtils.processedChunks.add(chunk.getPos());
                            }

                            boolean neighborsLoaded = WaypointUtils.areNeighborsLoaded(chunk);
                            if (!neighborsLoaded && !isBorder) {
                                WaypointUtils.borderChunks.add(chunk.getPos());
                            } else if (neighborsLoaded && isBorder) {
                                WaypointUtils.borderChunks.remove(chunk.getPos());
                            } else if (!neighborsLoaded && isBorder) {
                                continue;
                            }

                            new Thread(() -> {
                                try {
                                    new File(id).mkdirs();
                                    File regionFile = new File(WaypointUtils.getRegionFilePath(id, chunk));
                                    RegionPos regionPos = RegionPos.fromChunkPos(chunk.getPos());
                                    MapRegion mapRegion = WaypointUtils.regionCache.get(regionPos.toLong());
                                    ByteBuffer chunkMap = WaypointUtils.generateChunkMap(chunk, WaypointUtils.areNeighborsLoaded(chunk));
                                    boolean updated = false;
                                    if (mapRegion != null) {
                                        synchronized (mapRegion) {
                                            mapRegion.setChunkData(chunkMap, chunk.getPos());
                                        }
                                        updated = true;
                                    } else if (!regionFile.exists()) {
                                        mapRegion = new MapRegion(regionPos.x, regionPos.z);
                                        synchronized (mapRegion) {
                                            mapRegion.setChunkData(chunkMap, chunk.getPos());
                                        }
                                        WaypointUtils.regionCache.put(regionPos.toLong(), mapRegion);
                                        WaypointUtils.missingRegionFiles.clear();
                                        updated = true;
                                    } else if (WaypointUtils.loadRegionFromFile(regionPos)) {
                                        mapRegion = WaypointUtils.regionCache.get(regionPos.toLong());
                                        synchronized (mapRegion) {
                                            mapRegion.setChunkData(chunkMap, chunk.getPos());
                                        }
                                        updated = true;
                                    }

                                    if (updated) {
                                        WaypointUtils.markMapDataDirty();
                                    }

                                    this.pendingChunkSaveCount++;
                                } catch (IOException e) {
                                    Client.LOGGER.warn("Failed to process chunk for map", e);
                                }
                            }).start();
                            if (++processedChunksCount > 6) {
                                break;
                            }
                        }
                    }
                }

                if (this.pendingChunkSaveCount > 32) {
                    this.pendingChunkSaveCount = 0;

                    try {
                        this.saveModifiedRegions();
                    } catch (IOException e) {
                        Client.LOGGER.warn("Failed to save modified regions", e);
                    }
                }
            }
        }
    }

    public void saveModifiedRegions() throws IOException {
        if (this.mapRegionIdentifier == null) {
            return;
        }

        for (Map.Entry<Long, MapRegion> entry : WaypointUtils.regionCache.entrySet()) {
            MapRegion region = entry.getValue();
            if (region == null) {
                continue;
            }

            String path = WaypointUtils.getRegionFilePath(this.mapRegionIdentifier, region);

            synchronized (region) {
                try (ObjectOutputStream out = new ObjectOutputStream(
                        Files.newOutputStream(Paths.get(path))
                )) {
                    region.write(out);
                }
            }
        }
    }

    private String getFormattedIdentifier() {
        return new File(ConfigUtils.WAYPOINTS_FOLDER, WaypointUtils.getWorldIdentifier()).getAbsolutePath();
    }
}
