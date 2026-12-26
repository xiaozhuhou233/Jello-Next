package io.github.sst.remake.processor.impl;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent;
import io.github.sst.remake.processor.Processor;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public class ExecutionProcessor extends Processor {
    private final Queue<Runnable> runnables = new ConcurrentLinkedQueue<>();

    public void runLater(Runnable runnable) {
        if (runnable != null) {
            runnables.add(runnable);
        }
    }

    @Subscribe
    public void onTick(ClientPlayerTickEvent event) {
        Runnable runnable;
        while ((runnable = runnables.poll()) != null) {
            runnable.run();
        }
    }
}