package io.github.sst.remake.processor;

import io.github.sst.remake.Client;

public abstract class Processor {
    public void init() {
        Client.BUS.register(this);
    }

    public void shutdown() {
        Client.BUS.unregister(this);
    }
}
