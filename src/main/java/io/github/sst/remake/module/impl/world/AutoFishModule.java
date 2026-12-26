package io.github.sst.remake.module.impl.world;

import io.github.sst.remake.Client;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.gui.screen.notifications.Notification;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.util.render.image.Resources;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.item.FishingRodItem;
import net.minecraft.util.Hand;

public class AutoFishModule extends Module {
    private boolean lastCaught;
    private int recastDelay;
    private boolean isReeling;

    public AutoFishModule() {
        super("AutoFish", "Automatically catches fish for you.", Category.WORLD);
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        if (client.player == null) return;
        if (client.player.getMainHandStack() == null) return;
        if (!(client.player.getMainHandStack().getItem() instanceof FishingRodItem)) return;

        if (recastDelay > 0) {
            recastDelay--;
            if (recastDelay == 0) {
                client.interactionManager.interactItem(client.player, Hand.MAIN_HAND);
                isReeling = false;
            }
            return;
        }

        FishingBobberEntity hook = client.player.fishHook;

        if (hook == null) {
            lastCaught = false;
            isReeling = false;
            return;
        }

        boolean caught = hook.getDataTracker().get(FishingBobberEntity.CAUGHT_FISH);

        if (caught && !lastCaught && !isReeling) {
            client.interactionManager.interactItem(client.player, Hand.MAIN_HAND);
            isReeling = true;
            recastDelay = 15;

            Client.INSTANCE.notificationProcessor.send(new Notification("AutoFish", "We caught something!", Resources.DONE_ICON));
        }

        lastCaught = caught;
    }

    @Override
    public void onDisable() {
        lastCaught = false;
        isReeling = false;
        recastDelay = 0;
    }
}