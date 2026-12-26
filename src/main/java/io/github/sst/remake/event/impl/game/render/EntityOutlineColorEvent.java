package io.github.sst.remake.event.impl.game.render;

import io.github.sst.remake.event.Event;
import lombok.AllArgsConstructor;
import net.minecraft.entity.Entity;

@AllArgsConstructor
public class EntityOutlineColorEvent extends Event {
    public final Entity entity;
    public int color;
}