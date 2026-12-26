package io.github.sst.remake.storage.impl;

import io.github.sst.remake.storage.Storage;
import io.github.sst.remake.util.IMinecraft;

public final class RotationStorage extends Storage implements IMinecraft {
    public static float yaw, pitch;
    public static float lastYaw, lastPitch;
    public static boolean renderingGui;
    public static boolean active, wasActive;
}