package io.github.sst.remake.event.impl.game.player;

import io.github.sst.remake.event.Cancellable;
import net.minecraft.util.math.Vec3d;


public class MoveEvent extends Cancellable {
    public Vec3d movement;

    public MoveEvent(Vec3d movement) { this.movement = movement; }

    public double getX() {
        return movement.x;
    }

    public double getY() {
        return movement.y;
    }

    public double getZ() {
        return movement.z;
    }

    public void setX(double x) {
        movement = new Vec3d(x, movement.y, movement.z);
    }

    public void setY(double y) {
        movement = new Vec3d(movement.x, y, movement.z);
    }

    public void setZ(double z) {
        movement = new Vec3d(movement.x, movement.y, z);
    }
}