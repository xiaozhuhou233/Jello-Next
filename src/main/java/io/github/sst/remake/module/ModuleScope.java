package io.github.sst.remake.module;

/**
 * Visibility and activation scope for a module under {@link ClientPlayMode} isolation.
 */
public enum ModuleScope {
    /** Available in both HVH and Bypass modes (Render, GUI, World Render). */
    SHARED,
    /** Available only in HVH mode. */
    HVH,
    /** Available only in Bypass mode. */
    BYPASS;

    public boolean matches(ClientPlayMode mode) {
        if (this == SHARED) return true;
        return (this == HVH && mode == ClientPlayMode.HVH)
                || (this == BYPASS && mode == ClientPlayMode.BYPASS);
    }
}
