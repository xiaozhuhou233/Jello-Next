package io.github.sst.remake.util.game.world.path;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.List;

public class OreChunk {
    public final int chunkX;
    public final int chunkZ;
    public final List<BlockPos> orePositions;

    public OreChunk(int chunkX, int chunkZ, List<BlockPos> orePositions) {
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.orePositions = orePositions;
    }

    public boolean matchesChunk(ChunkPos chunkPos) {
        return chunkPos.x == this.chunkX && chunkPos.z == this.chunkZ;
    }

    public int distanceToChunk(ChunkPos chunkPos) {
        int deltaX = chunkPos.x - this.chunkX;
        int deltaZ = chunkPos.z - this.chunkZ;
        return (int) Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
    }

    public ChunkPos getChunkPos() {
        return new ChunkPos(this.chunkX, this.chunkZ);
    }
}
