package io.github.sst.remake.util.game.world.path;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FallingBlock;
import net.minecraft.block.FenceBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;

public class PathPosition {
    private static final MinecraftClient client = MinecraftClient.getInstance();
    private static final BlockOffset[] NEIGHBOR_OFFSETS = new BlockOffset[]{
            new BlockOffset(1.0, 0.0, 0.0),
            new BlockOffset(-1.0, 0.0, 0.0),
            new BlockOffset(0.0, 0.0, 1.0),
            new BlockOffset(0.0, 0.0, -1.0),
            new BlockOffset(0.0, -1.0, 0.0),
            new BlockOffset(0.0, 1.0, 0.0)
    };

    private double x;
    private double y;
    private double z;
    public PathNode sourceNode;

    public PathPosition(double x, double y, double z, PathNode sourceNode) {
        this.set(x, y, z);
        this.sourceNode = sourceNode;
    }

    public PathPosition(double x, double y, double z) {
        this.set(x, y, z);
    }

    public PathPosition(BlockPos pos) {
        this.set(pos.getX(), pos.getY(), pos.getZ());
    }

    public void set(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public PathPosition add(double x, double y, double z) {
        return new PathPosition(this.x + x, this.y + y, this.z + z);
    }

    public void setX(float x) {
        this.x = x;
    }

    public void setY(float y) {
        this.y = y;
    }

    public void setZ(float z) {
        this.z = z;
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

    public Vec3d toCenteredVector() {
        return new Vec3d(this.getX(), this.getY(), this.getZ()).add(0.5, 0.0, 0.5);
    }

    public double horizontalDistanceTo(Vec3d vec) {
        double deltaX = vec.x - this.getX() - 0.5;
        double deltaZ = vec.z - this.getZ() - 0.5;
        return Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
    }

    public float distanceTo(Entity entity) {
        double deltaX = entity.getX() - this.getX();
        double deltaY = entity.getY() - this.getY();
        double deltaZ = entity.getZ() - this.getZ();
        return (float) Math.sqrt(deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ);
    }

    public float distanceTo(PathPosition other) {
        double deltaX = other.getX() - this.getX();
        double deltaY = other.getY() - this.getY();
        double deltaZ = other.getZ() - this.getZ();
        return (float) Math.sqrt(deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ);
    }

    public double squaredDistanceTo(PathPosition other) {
        double deltaX = other.getX() - this.getX();
        double deltaY = other.getY() - this.getY();
        double deltaZ = other.getZ() - this.getZ();
        return deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ;
    }

    public PathPosition offset(float x, float y, float z) {
        return new PathPosition(this.getX() + x, this.getY() + y, this.getZ() + z, this.sourceNode);
    }

    public double manhattanDistanceTo(PathPosition other) {
        double deltaX = other.getX() - this.getX();
        double deltaY = other.getY() - this.getY();
        double deltaZ = other.getZ() - this.getZ();
        return Math.abs(deltaX) + Math.abs(deltaY) + Math.abs(deltaZ);
    }

    public BlockPos toBlockPos() {
        return BlockPos.ofFloored(this.getX(), this.getY(), this.getZ());
    }

    public boolean isWalkable() {
        BlockPos pos = this.toBlockPos();
        BlockState state = client.world.getBlockState(pos);
        if (state.getBlock() == Blocks.LAVA) {
            return false;
        }
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        if (client.world.getBlockState(pos.down()).getBlock() instanceof FenceBlock) {
            return false;
        }
        return this.isPassable(pos) && this.isPassable(pos.up());
    }

    public boolean hasTwoBlockClearance() {
        return this.isWalkable() && this.isPassable(this.toBlockPos().up(2));
    }

    public boolean hasThreeBlockClearance() {
        return this.hasTwoBlockClearance() && this.isPassable(this.toBlockPos().up(3));
    }

    public boolean hasSolidGround() {
        return this.isWalkable() && this.isSolidBlock(this.toBlockPos().down());
    }

    public static boolean isAdjacentToLiquid(BlockPos pos) {
        for (BlockOffset offset : NEIGHBOR_OFFSETS) {
            BlockState state = client.world.getBlockState(pos.add(BlockPos.ofFloored(offset.x, offset.y, offset.z)));
            if (state.getBlock() == Blocks.WATER || state.getBlock() == Blocks.LAVA) {
                return true;
            }
        }
        return false;
    }

    public static boolean isEnclosedByBlocks(BlockPos pos) {
        for (BlockOffset offset : NEIGHBOR_OFFSETS) {
            BlockState state = client.world.getBlockState(pos.add(BlockPos.ofFloored(offset.x, offset.y, offset.z)));
            if (state.isAir()) {
                return false;
            }
        }
        return true;
    }

    public boolean isInLiquidOrFallingBlock() {
        BlockPos pos = this.toBlockPos();
        for (BlockOffset offset : NEIGHBOR_OFFSETS) {
            BlockState state = client.world.getBlockState(pos.add(BlockPos.ofFloored(offset.x, offset.y, offset.z)));
            if (state.getBlock() == Blocks.WATER || state.getBlock() == Blocks.LAVA) {
                return true;
            }
        }

        for (BlockOffset offset : NEIGHBOR_OFFSETS) {
            BlockState state = client.world.getBlockState(pos.add(BlockPos.ofFloored(offset.x, offset.y + 1.0, offset.z)));
            if (state.getBlock() == Blocks.WATER || state.getBlock() == Blocks.LAVA) {
                return true;
            }
        }

        return client.world.getBlockState(pos.up(2)).getBlock() instanceof FallingBlock
                && !this.sourceNode.brokenBlocks.contains(pos.up(2).asLong());
    }

    public boolean isUnbreakable() {
        BlockPos pos = this.toBlockPos();
        BlockState state = client.world.getBlockState(pos);
        BlockState aboveState = client.world.getBlockState(pos.up());
        return this.isInLiquidOrFallingBlock()
                || state.getHardness(client.world, pos) < 0.0F
                || aboveState.getHardness(client.world, pos.up()) < 0.0F;
    }

    public boolean isPassable(BlockPos pos) {
        if (this.sourceNode.brokenBlocks.contains(pos.asLong())) {
            return true;
        }
        return client.world.getBlockState(pos).getCollisionShape(client.world, pos).isEmpty();
    }

    public boolean isSolid() {
        return this.isSolidBlock(this.toBlockPos());
    }

    public boolean isSolidBlock(BlockPos pos) {
        if (this.sourceNode.brokenBlocks.contains(this.toBlockPos().asLong())) {
            return false;
        }
        VoxelShape shape = client.world.getBlockState(pos).getCollisionShape(client.world, pos);
        if (shape.isEmpty()) {
            return false;
        }
        Box boundingBox = shape.getBoundingBox();
        return boundingBox.getLengthY() >= 0.9 && boundingBox.getLengthY() <= 1.0;
    }
}
