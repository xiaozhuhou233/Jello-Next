package io.github.sst.remake.util.game.combat.data;

import lombok.AllArgsConstructor;

@AllArgsConstructor
public class Rotation {
    public float yaw, pitch;

    public float[] asArray() {
        return new float[] {yaw, pitch};
    }

    public void set(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }
}
