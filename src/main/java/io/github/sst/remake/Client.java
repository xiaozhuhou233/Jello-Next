package io.github.sst.remake;

import io.github.sst.remake.data.bus.EventBus;
import io.github.sst.remake.manager.impl.*;
import io.github.sst.remake.processor.impl.*;
import io.github.sst.remake.storage.impl.*;
import io.github.sst.remake.util.IMinecraft;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class Client implements IMinecraft {
    public static final Logger LOGGER = LogManager.getLogger("Sigma");
    public static final String VERSION = "1.1.1+mc1.21.11";
    public static final Client INSTANCE = new Client();
    public static final EventBus BUS = new EventBus();

    public final ScreenProcessor screenProcessor = new ScreenProcessor();
    public final TextureStorage textureStorage = new TextureStorage();
    public final HudProcessor hudProcessor = new HudProcessor();
    public final ConfigManager configManager = new ConfigManager();
    public final RpcProcessor rpcProcessor = new RpcProcessor();
    public final ModuleManager moduleManager = new ModuleManager();
    public final CommandManager commandManager = new CommandManager();
    public final BindProcessor bindProcessor = new BindProcessor();
    public final AccountStorage accountStorage = new AccountStorage();
    public final AccountManager accountManager = new AccountManager();
    public final NotificationProcessor notificationProcessor = new NotificationProcessor();
    public final WaypointStorage waypointStorage = new WaypointStorage();
    public final PlayerMotionStorage playerMotionStorage = new PlayerMotionStorage();
    public final CosmeticStorage cosmeticStorage = new CosmeticStorage();
    public final MapProcessor mapProcessor = new MapProcessor();
    public final MusicStorage musicStorage = new MusicStorage();
    public final MusicProcessor musicProcessor = new MusicProcessor(musicStorage);
    public final PathProcessor pathProcessor = new PathProcessor();
    public final ExecutionProcessor executionProcessor = new ExecutionProcessor();
    public final BanProcessor banProcessor = new BanProcessor();

    public boolean started;
    public boolean loaded = false;

    public void start() {
        LOGGER.info("Starting Sigma Remake {}...", VERSION);

        if (!Boolean.getBoolean("jello.disableRpc")) rpcProcessor.init();

        accountStorage.init();
        accountManager.init();
        banProcessor.init();
        notificationProcessor.init();
        playerMotionStorage.init();
        cosmeticStorage.init();

        moduleManager.init();
        commandManager.init();
        configManager.init();
        bindProcessor.init();
        executionProcessor.init();

        textureStorage.init();
        screenProcessor.init();
        hudProcessor.init();

        musicStorage.init();
        musicProcessor.init();
        waypointStorage.init();
        mapProcessor.init();
        pathProcessor.init();

        started = true;
        LOGGER.info("Everything has been initialised.");
    }

    public void shutdown() {
        if (!started) return;
        started = false;
        LOGGER.info("Shutting down...");

        hudProcessor.shutdown();
        screenProcessor.shutdown();
        textureStorage.shutdown();

        musicProcessor.shutdown();
        musicStorage.shutdown();
        pathProcessor.shutdown();
        mapProcessor.shutdown();
        waypointStorage.shutdown();
        notificationProcessor.shutdown();
        executionProcessor.shutdown();

        bindProcessor.shutdown();
        commandManager.shutdown();
        moduleManager.shutdown();

        configManager.shutdown();
        accountManager.shutdown();
        accountStorage.shutdown();
        banProcessor.shutdown();

        rpcProcessor.shutdown();
        io.github.sst.remake.gui.screen.aetheris.VideoBackgroundPlayer.stopActive();

        io.github.sst.remake.util.porting.CoreRenderer.close();
        LOGGER.info("Everything saved.");
    }
}
