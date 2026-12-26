package io.github.sst.remake.util.monet;

import io.github.sst.remake.util.monet.AlbumPalette.Role;
import io.github.sst.remake.util.monet.material.utils.ColorUtils;

/** One clock for all weather passes. New songs interrupt from the visible Lab colors. */
public final class PaletteFade {
    private static final Role[] ROLES = Role.values();
    private final int[] current = new int[ROLES.length];
    private final double[][] from = new double[ROLES.length][], to = new double[ROLES.length][];
    private AlbumPalette target;
    private long start, duration;
    private float initial, amount;

    public int color(Role role) { return current[role.ordinal()]; }
    public float amount() { return amount; }

    public void change(AlbumPalette palette, long now, long nanos) {
        update(now);
        initial = amount;
        target = palette;
        start = now;
        duration = Math.max(1L, nanos);
        for (Role role : ROLES) {
            int i = role.ordinal();
            int end = palette == null ? current[i] : palette.color(role);
            if (amount == 0) current[i] = end;
            from[i] = ColorUtils.labFromArgb(current[i]);
            to[i] = ColorUtils.labFromArgb(end);
        }
    }

    public void update(long now) {
        if (duration == 0) return;
        double t = Math.clamp((double)(now - start) / duration, 0, 1);
        double eased = t * t * (3 - 2 * t);
        amount = (float)(initial + ((target == null ? 0 : 1) - initial) * eased);
        if (t >= 1) {
            if (target != null) for (Role role : ROLES) current[role.ordinal()] = target.color(role);
            duration = 0;
            return;
        }
        if (target == null || initial == 0) return;
        for (Role role : ROLES) {
            int i = role.ordinal();
            double[] a = from[i], b = to[i];
            current[i] = ColorUtils.argbFromLab(a[0] + (b[0] - a[0]) * eased,
                    a[1] + (b[1] - a[1]) * eased, a[2] + (b[2] - a[2]) * eased);
        }
    }
}
