package io.github.sst.remake.processor.impl;

import dev.firstdark.rpc.DiscordRpc;
import dev.firstdark.rpc.enums.ErrorCode;
import dev.firstdark.rpc.exceptions.UnsupportedOsType;
import dev.firstdark.rpc.handlers.RPCEventHandler;
import dev.firstdark.rpc.models.DiscordRichPresence;
import dev.firstdark.rpc.models.User;
import io.github.sst.remake.Client;
import io.github.sst.remake.processor.Processor;

import static io.github.sst.remake.Client.LOGGER;

public class RpcProcessor extends Processor {
    private static final long TIMESTAMP = System.currentTimeMillis() / 1000L;
    private static final String STATE = "Playing Minecraft";
    private static final String DETAILS = "Jello for Fabric";
    private static final String LARGE_IMAGE_KEY = "jello";
    private static final String LARGE_IMAGE_DETAILS = "Sigma Remake " + Client.VERSION;

    private DiscordRpc rpc;

    @Override
    public void init() {
        this.rpc = new DiscordRpc();

        RPCEventHandler handler = new RPCEventHandler() {
            @Override
            public void ready(User user) {
                LOGGER.info("Initialised RPC for {}", user.getUsername());

                rpc.updatePresence(DiscordRichPresence.builder()
                        .startTimestamp(TIMESTAMP)
                        .largeImageKey(LARGE_IMAGE_KEY)
                        .largeImageText(LARGE_IMAGE_DETAILS)
                        .details(DETAILS)
                        .state(STATE).build());
            }

            @Override
            public void disconnected(ErrorCode errorCode, String message) {
                LOGGER.info("Disconnected RPC {} ({})", message, errorCode.name());
            }

            @Override
            public void errored(ErrorCode errorCode, String message) {
                LOGGER.info("RPC caught an error {} ({})", message, errorCode.name());
            }
        };

        try {
            rpc.init("1519777550711263282", handler, false);
        } catch (UnsupportedOsType e) {
            LOGGER.error("Discord RPC failed to initialize", e);
        }
    }

    @Override
    public void shutdown() {
        DiscordRpc current = this.rpc;
        this.rpc = null;
        if (current != null) {
            Thread stopper = new Thread(() -> {
                try {
                    current.shutdown();
                } catch (Throwable ignored) {
                }
            }, "Jello-RPC-Shutdown");
            stopper.setDaemon(true);
            stopper.start();
            try {
                stopper.join(600L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }
}