package io.github.sst.remake.util.game.world.path;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3i;

public class BlockOffset {
    public double x;
    public double y;
    public double z;

    public BlockOffset(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public BlockOffset(BlockPos pos) {
        this.x = pos.getX();
        this.y = pos.getY();
        this.z = pos.getZ();
    }

    public double getX() {
        return this.x;
    }

    public double getY() {
        return this.y;
    }

    public double getZ() {
        return this.z;
    }

    public BlockOffset add(double x, double y, double z) {
        return new BlockOffset(this.x + x, this.y + y, this.z + z);
    }

    public BlockOffset floor() {
        return new BlockOffset(Math.floor(this.x), Math.floor(this.y), Math.floor(this.z));
    }

    public BlockPos toBlockPos() {
        return BlockPos.ofFloored(Math.floor(this.x), Math.floor(this.y), Math.floor(this.z));
    }

    public double distanceSquared(BlockOffset other) {
        double dx = other.x - this.x;
        double dy = other.y - this.y;
        double dz = other.z - this.z;
        return dx * dx + dy * dy + dz * dz;
    }

    public BlockOffset addVector(BlockOffset other) {
        return this.add(other.getX(), other.getY(), other.getZ());
    }

    public Vec3i toVector3i() {
        return BlockPos.ofFloored(this.x, this.y, this.z);
    }

    @Override
    public String toString() {
        return "[" + this.x + ";" + this.y + ";" + this.z + "]";
    }

    public BlockOffset subtract(BlockOffset other) {
        return this.add(-other.getX(), -other.getY(), -other.getZ());
    }

    public BlockOffset crossProduct(BlockOffset other) {
        return new BlockOffset(
                this.y * other.z - this.z * other.y,
                this.z * other.x - this.x * other.z,
                this.x * other.y - this.y * other.x
        );
    }

    public BlockOffset normalize() {
        double length = Math.sqrt(this.x * this.x + this.y * this.y + this.z * this.z);
        return length < 1.0E-4
                ? new BlockOffset(0.0, 0.0, 0.0)
                : new BlockOffset(this.x / length, this.y / length, this.z / length);
    }
}
