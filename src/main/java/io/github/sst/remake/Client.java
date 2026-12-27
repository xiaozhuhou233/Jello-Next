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
        io.github.sst.remake.record.ClientRecorderManager.INSTANCE.init();

        started = true;
        LOGGER.info("Everything has been initialised.");
    }

    public void shutdown() {
        if (!started) return;
        started = false;
        LOGGER.info("Shutting down...");

        safeShutdown("hudProcessor", hudProcessor::shutdown);
        safeShutdown("screenProcessor", screenProcessor::shutdown);
        safeShutdown("textureStorage", textureStorage::shutdown);

        safeShutdown("musicProcessor", musicProcessor::shutdown);
        safeShutdown("musicStorage", musicStorage::shutdown);
        safeShutdown("pathProcessor", pathProcessor::shutdown);
        safeShutdown("mapProcessor", mapProcessor::shutdown);
        safeShutdown("waypointStorage", waypointStorage::shutdown);
        safeShutdown("notificationProcessor", notificationProcessor::shutdown);
        safeShutdown("executionProcessor", executionProcessor::shutdown);

        safeShutdown("bindProcessor", bindProcessor::shutdown);
        safeShutdown("commandManager", commandManager::shutdown);
        safeShutdown("moduleManager", moduleManager::shutdown);

        safeShutdown("configManager", configManager::shutdown);
        safeShutdown("accountManager", accountManager::shutdown);
        safeShutdown("accountStorage", accountStorage::shutdown);
        safeShutdown("banProcessor", banProcessor::shutdown);

        safeShutdown("rpcProcessor", rpcProcessor::shutdown);
        safeShutdown("recorder", io.github.sst.remake.record.ClientRecorderManager.INSTANCE::shutdown);
        safeShutdown("videoBackground", io.github.sst.remake.gui.screen.aetheris.VideoBackgroundPlayer::stopActive);

        LOGGER.info("Everything saved.");
    }

    /** Called from MinecraftClient.close() HEAD after all final frames finish rendering and before GL teardown. */
    public void closeGlResources() {
        safeShutdown("CoreRenderer", io.github.sst.remake.util.porting.CoreRenderer::close);
    }

    private static void safeShutdown(String name, Runnable task) {
        try {
            task.run();
        } catch (Throwable t) {
            LOGGER.warn("Ignoring error during {} shutdown", name, t);
        }
    }
}
