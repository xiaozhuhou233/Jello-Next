package io.github.sst.remake.module;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public enum Category {
    RENDER("Render"),
    WORLD_RENDER("World Render"),
    PLAYER("Player"),
    COMBAT("Combat"),
    WORLD("World"),
    MISC("Misc"),
    EXPLOIT("Exploit"),
    MOVEMENT("Movement"),
    GUI("Gui"),
    ITEM("Item");

    public final String name;

    /** Shared visual categories that remain available in both HVH and Bypass modes. */
    public boolean isVisualShared() {
        return this == RENDER || this == GUI || this == WORLD_RENDER;
    }

    @Override
    public String toString() {
        return name;
    }
}
