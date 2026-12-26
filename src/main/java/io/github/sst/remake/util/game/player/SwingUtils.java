package io.github.sst.remake.util.game.player;

public final class SwingUtils {
    private static boolean suppressed;
    private static boolean tickScopedSuppression;

    private SwingUtils() {
    }

    public static void runWithoutSwing(Runnable action) {
        boolean previous = suppressed;
        suppressed = true;

        try {
            action.run();
        } finally {
            suppressed = previous;
        }
    }

    public static void suppressForTick() {
        suppressed = true;
        tickScopedSuppression = true;
    }

    public static boolean isSuppressed() {
        return suppressed;
    }

    public static void endTick() {
        if (!tickScopedSuppression) return;

        suppressed = false;
        tickScopedSuppression = false;
    }
}
