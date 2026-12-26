package io.github.sst.remake.module;

import lombok.RequiredArgsConstructor;

/**
 * Top-level client play modes selectable before entering the Jello main menu.
 * Visual categories (Render, GUI, World Render) remain shared across all modes,
 * while gameplay modules are strictly isolated per mode.
 */
@RequiredArgsConstructor
public enum ClientPlayMode {
    HVH("HVH", "FULL SUITE", "Full Combat, Movement, Player, Item & World modules", "Default"),
    BYPASS("Bypass", "ISOLATED", "Clean isolated workspace for custom Bypass modules", "Bypass_Default");

    public final String displayName;
    public final String badge;
    public final String description;
    public final String defaultProfileName;
}
