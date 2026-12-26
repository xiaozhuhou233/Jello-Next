package io.github.sst.remake.module.impl.movement;

import io.github.sst.remake.storage.impl.RotationStorage;
import io.github.sst.remake.util.IMinecraft;
import io.github.sst.remake.util.game.combat.RotationUtils;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.*;
import net.minecraft.world.RaycastContext;

/** Finds the next reachable face on the bridge plane, including a corner step when moving diagonally. */
final class BridgePlanner implements IMinecraft {
    record Placement(BlockHitResult hit, float yaw, float pitch, double cost) {}
    private final Vec3d eye = client.player.getEyePos();
    private final double reach = client.player.getBlockInteractionRange();
    private final String mode;
    private final float shrink;
    private final boolean strict;

    BridgePlanner(String mode, float shrink, boolean strict) {
        this.mode = mode;
        this.shrink = shrink;
        this.strict = strict;
    }

    Placement plan(BlockPos goal) {
        // Prefer the destination. If only a diagonal support exists, bridge the intervening cell first.
        for (int radius = 0; radius <= 2; radius++) {
            Placement best = null;
            boolean adjacentSupport = false;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.abs(dx) + Math.abs(dz) != radius) continue;
                    BlockPos cell = goal.add(dx, 0, dz);
                    if (!client.world.getBlockState(cell).isReplaceable()
                            || client.player.getBoundingBox().intersects(new Box(cell))) continue;
                    for (Direction offset : Direction.values()) {
                        if (offset == Direction.UP || (radius != 0 && offset == Direction.DOWN)) continue;
                        BlockPos support = cell.offset(offset);
                        if (radius > 0 && support.getManhattanDistance(goal) <= radius) continue;
                        var state = client.world.getBlockState(support);
                        if (state.isReplaceable() || state.hasBlockEntity()
                                || state.getCollisionShape(client.world, support).isEmpty()) continue;
                        if (radius == 0) adjacentSupport = true;
                        Placement candidate = aim(support, offset.getOpposite());
                        if (candidate != null && (best == null || candidate.cost < best.cost)) best = candidate;
                    }
                }
            }
            // A temporarily obscured face is not a missing support. Do not widen the bridge.
            if (best != null || adjacentSupport) return best;
        }
        return null;
    }

    private Placement aim(BlockPos support, Direction face) {
        Vec3d normal = Vec3d.of(face.getVector());
        Vec3d center = support.toCenterPos().add(normal.multiply(.5));
        Vec3d delta = eye.subtract(center);
        if (delta.dotProduct(normal) <= .001) return null;
        // Aim on the exposed plane, not inside the block where the ray would enter another face.
        double edge = mode.equals("Nearest") ? .5 - Math.max(.03, shrink) : .38;
        var axis = face.getAxis();
        Vec3d nearest = center.add(axis == Direction.Axis.X ? 0 : Math.clamp(delta.x, -edge, edge),
                axis == Direction.Axis.Y ? 0 : Math.clamp(delta.y, -edge, edge),
                axis == Direction.Axis.Z ? 0 : Math.clamp(delta.z, -edge, edge));
        Vec3d preferred = switch (mode) {
            case "Nearest" -> nearest;
            case "Hit Vec" -> center.lerp(nearest, .8);
            case "Facing" -> center;
            default -> center.lerp(nearest, .45);
        };
        Placement fallback = null;
        for (Vec3d point : new Vec3d[]{preferred, center, nearest}) {
            Vec3d d = point.subtract(eye);
            if (d.lengthSquared() > reach * reach) continue;
            float yaw = d.horizontalLengthSquared() < .000001 ? RotationStorage.yaw
                    : (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90;
            float pitch = (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalLength()));
            var snapped = RotationUtils.applyGcdFix(RotationStorage.yaw, RotationStorage.pitch, yaw, pitch);
            var ray = trace(snapped.yaw, snapped.pitch);
            double cost = d.lengthSquared() + .003 * Math.abs(MathHelper.wrapDegrees(yaw - RotationStorage.yaw));
            if (matches(ray, support, face)) return new Placement(ray, yaw, pitch, cost);
            if (!strict && fallback == null)
                fallback = new Placement(new BlockHitResult(point, face, support, false), yaw, pitch, cost + 100);
        }
        return fallback;
    }

    static BlockHitResult trace(float yaw, float pitch) {
        Vec3d from = client.player.getEyePos();
        Vec3d to = from.add(Vec3d.fromPolar(pitch, yaw).multiply(client.player.getBlockInteractionRange()));
        return client.world.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, client.player));
    }

    static boolean matches(BlockHitResult ray, BlockPos support, Direction face) {
        return ray.getType() == HitResult.Type.BLOCK && ray.getBlockPos().equals(support) && ray.getSide() == face;
    }
}
