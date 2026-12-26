package io.github.sst.remake.module.impl.render.esp;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.render.Render3DEvent;
import io.github.sst.remake.module.SubModule;
import io.github.sst.remake.module.impl.render.ESPModule;

@SuppressWarnings("unused")
public class ShadowESP extends SubModule {
    public ShadowESP() {
        super("Shadow");
    }

    @Override
    public ESPModule getParent() { return (ESPModule) super.parent; }

    @Subscribe
    public void onRender3D(Render3DEvent event) {
        getParent().renderShadowSprites();
    }
}
