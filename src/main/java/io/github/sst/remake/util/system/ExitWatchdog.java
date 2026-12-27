package io.github.sst.remake.util.system;

import io.github.sst.remake.Client;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fail-safe JVM exit watchdog ensuring Minecraft / Jello NEVER leaves a lingering background
 * {@code java.exe} / {@code javaw.exe} process in Task Manager after clicking Quit Game or closing the window,
 * even if third-party native JNI threads (Discord RPC, OpenAL, Netty, JavaSound, shutdown hooks) hang.
 */
public final class ExitWatchdog {
    private static final AtomicBoolean STOP_WATCHDOG_ARMED = new AtomicBoolean(false);
    private static final AtomicBoolean FINAL_HALT_ARMED = new AtomicBoolean(false);

    private ExitWatchdog() {}

    /**
     * Armed at the very start of {@code MinecraftClient.stop()} so even if world disconnect,
     * sound shutdown, executor teardown, or {@code close()} throws/blocks, the JVM cannot hang indefinitely.
     */
    public static void armStopWatchdog(long timeoutMs) {
        if (!STOP_WATCHDOG_ARMED.compareAndSet(false, true)) return;
        spawnWatchdog("Jello-Stop-Watchdog", timeoutMs);
    }

    /**
     * Armed right after {@code MinecraftClient.close()} completes (worlds, configs, and window are already closed)
     * so any hung JVM shutdown hook during {@code System.exit(0)} is cleanly cut off within ~0.5s.
     */
    public static void armFinalHaltWatchdog(long timeoutMs) {
        if (!FINAL_HALT_ARMED.compareAndSet(false, true)) return;
        spawnWatchdog("Jello-Final-Halt", timeoutMs);
    }

    /** Forcibly terminates any spawned helper subprocesses (FFmpeg, PowerShell desktop hooks) without blocking. */
    public static void killAllChildProcesses() {
        try {
            io.github.sst.remake.gui.screen.aetheris.VideoBackgroundPlayer.stopActive();
        } catch (Throwable ignored) {}
        try {
            io.github.sst.remake.record.ClientRecorderManager.INSTANCE.forceKillProcesses();
        } catch (Throwable ignored) {}
        try {
            io.github.sst.remake.util.spotify.SpotifyDesktop.INSTANCE.close();
        } catch (Throwable ignored) {}
        try {
            io.github.sst.remake.util.netease.NeteaseDesktop.INSTANCE.close();
        } catch (Throwable ignored) {}
    }

    private static void spawnWatchdog(String threadName, long timeoutMs) {
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(Math.max(150L, timeoutMs));
            } catch (InterruptedException ignored) {
            }
            killAllChildProcesses();
            try {
                Client.LOGGER.info("ExitWatchdog ({}) forcing clean process halt(0) to prevent lingering JVM.", threadName);
            } catch (Throwable ignored) {}
            Runtime.getRuntime().halt(0);
        }, threadName);
        watchdog.setDaemon(true);
        watchdog.start();
    }
}
