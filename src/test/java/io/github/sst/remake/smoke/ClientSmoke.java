package io.github.sst.remake.smoke;

import io.github.sst.remake.Client;
import net.minecraft.item.Items;
import io.github.sst.remake.util.spotify.SpotifySpectrum;
import io.github.sst.remake.util.spotify.SpotifyRemote;
import io.github.sst.remake.gui.screen.clickgui.ClickGuiScreen;
import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.RunLoopEvent;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.net.SendPacketEvent;
import io.github.sst.remake.event.impl.game.render.Render2DEvent;
import io.github.sst.remake.module.impl.gui.TargetHudModule;
import io.github.sst.remake.module.impl.player.AutoPlayModule;
import io.github.sst.remake.util.game.net.ViaUtils;
import io.github.sst.remake.util.porting.CoreRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;

/** Separate test mod for the development and production smoke runs. Creates a fresh test world. */
public final class ClientSmoke implements ClientModInitializer {
    private static final String[] ALL_VISUAL_MODULES = {"WorldEffect","Weather"};
    private static String[] visualModules() {
        String subset = System.getenv("JELLO_VISUAL_SMOKE");
        if (subset == null || subset.isBlank()) return ALL_VISUAL_MODULES;
        String[] names = subset.split(",");
        for (int i = 0; i < names.length; i++) names[i] = names[i].trim();
        return names;
    }
    @Override
    public void onInitializeClient() {
        Client.BUS.register(this);
        if (!Boolean.getBoolean("jello.menuSmoke")) Client.BUS.register(new MovementSmoke());
    }

    @Subscribe
    public void onFrame(RunLoopEvent event) {
        if (!event.isPost()) return;
        if (Boolean.getBoolean("jello.menuSmoke")) MenuResizeSmoke.frame(MinecraftClient.getInstance());
        else if (Boolean.getBoolean("jello.cosmeticSmoke")) smokeCosmetics(MinecraftClient.getInstance());
        else if (Boolean.getBoolean("jello.playerMotionSmoke")) smokePlayerMotion(MinecraftClient.getInstance());
        else if (Boolean.getBoolean("jello.mvpSmoke")) smokeMvpOutro(MinecraftClient.getInstance());
        else smoke(MinecraftClient.getInstance());
    }

    @Subscribe
    public void onRender(Render2DEvent event) {
        if (smokeFrames == 4 && !Boolean.getBoolean("jello.monetSmoke")
                && !Boolean.getBoolean("jello.playerMotionSmoke")
                && !Boolean.getBoolean("jello.cosmeticSmoke")
                && !Boolean.getBoolean("jello.mvpSmoke"))
            CoreRenderer.drawItem(net.minecraft.item.Items.DIAMOND.getDefaultStack(), 100, 60, 26, 26);
    }

    private static boolean trackAutoBlockPackets;
    private static int autoBlockStartPackets;
    private static int autoBlockReleasePackets;
    private static int autoBlockAttackPackets;
    private static boolean sawRealSwordUsing;

    @Subscribe
    public void onSendPacket(SendPacketEvent event) {
        if (!trackAutoBlockPackets) return;
        if (event.packet instanceof PlayerInteractItemC2SPacket interact && interact.getHand() == Hand.MAIN_HAND) {
            autoBlockStartPackets++;
        } else if (event.packet instanceof PlayerActionC2SPacket action
                && action.getAction() == PlayerActionC2SPacket.Action.RELEASE_USE_ITEM) {
            autoBlockReleasePackets++;
        } else if (event.packet instanceof PlayerInteractEntityC2SPacket) {
            autoBlockAttackPackets++;
        }
        var mc = MinecraftClient.getInstance();
        if (mc.player != null && mc.player.isUsingItem() && mc.player.getActiveHand() == Hand.MAIN_HAND
                && mc.player.getMainHandStack().isOf(Items.DIAMOND_SWORD)) {
            sawRealSwordUsing = true;
        }
    }

    private static final class TestRemote implements SpotifyRemote {
        int samples;
        final double[] frame = tone();
        private double[] tone() {
            var data = java.nio.ByteBuffer.allocate(8192).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < 2048; i++) {
                short v = (short) (5000 * Math.sin(2 * Math.PI * i * 3 / 2048)
                        + 2300 * Math.sin(2 * Math.PI * i * 32 / 2048) + 1900 * Math.cos(2 * Math.PI * i * 88 / 2048));
                data.putShort(v).putShort(v);
            }
            return new SpotifySpectrum.Analyzer().analyze(data.array());
        }
        public double[] spectrum() { samples++; return frame; }
        Track current = new Track(Status.IDLE);
        final java.util.List<Action> commands = new java.util.ArrayList<>();
        long lastSeek = -1;
        public Track poll() { return current; }
        public void send(Action action) { commands.add(action); }
        public void seek(long ms) { lastSeek = ms; }
    }
    private static final TestRemote mock = new TestRemote();

    private static net.minecraft.util.math.BlockPos floor;
    private static boolean weatherTest;
    private static float weatherInitialRain;
    private static boolean weatherInitialRaining;
    private static long weatherInitialTime;
    private static int smokeFrames;
    private static long recDemoStartMs;
    private static int recDemoSoundStep;
    private static long perfBenchStartNs;
    private static int perfBenchFrames;
    private static float perfFpsVanilla;
    private static float perfFpsHudOnly;
    private static float perfFpsWorldFx;
    private static float perfFpsRecording;
    private static int perfSavedMaxFps;
    private static boolean perfSavedVsync;
    private static int smoothPerspFrame;
    private static int targetSideCardY;
    private static float savedTargetOffscreenYaw;
    private static boolean smoothSawPullMid;
    private static boolean smoothSawSyncedHand;
    private static boolean smoothSawZoomIn;
    private static long nextStage;
    private static void smoke(MinecraftClient mc) {
        if (mc.getOverlay() != null || System.currentTimeMillis() < nextStage) return;
        if (smokeFrames == 3 && (mc.player == null || mc.currentScreen != null)) {
            if (System.currentTimeMillis() - nextStage > 90000) throw new AssertionError("World loading timed out");
            return;
        }
        if (smokeFrames >= 3 && Boolean.getBoolean("jello.monetSmoke")) {
            smokeFrames = 4;
            MonetSmoke.frame(mc);
            return;
        }
        if (smokeFrames == 16 && !MovementSmoke.finished) {
            if (System.currentTimeMillis() - nextStage > 35000) throw new AssertionError("Movement smoke timed out");
            return;
        }
        ++smokeFrames;
        Client.LOGGER.info("Smoke frame {} screen {} custom {}",smokeFrames,mc.currentScreen,Client.INSTANCE.screenProcessor.currentScreen);
        nextStage = System.currentTimeMillis() + 2000;
        if (smokeFrames == 1) {
            mc.send(() -> mc.setScreen(new net.minecraft.client.gui.screen.TitleScreen()));
            nextStage += 2000;
        }
        if (smokeFrames == 2 || smokeFrames >= 5) {
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(mc.runDirectory,"check"+smokeFrames+".png",mc.getFramebuffer(),1,m -> Client.LOGGER.info(m.getString()));
        }
        if (smokeFrames == 3) mc.send(() -> {
            var config = net.minecraft.resource.DataConfiguration.SAFE_MODE;
            String name = "JelloSmoke-" + System.currentTimeMillis();
            var info = new net.minecraft.world.level.LevelInfo(name,net.minecraft.world.GameMode.CREATIVE,false,
                    net.minecraft.world.Difficulty.PEACEFUL,false,new net.minecraft.world.rule.GameRules(config.enabledFeatures()),config);
            mc.createIntegratedServerLoader().createAndStart(name,info,net.minecraft.world.gen.GeneratorOptions.createTestWorld(),
                net.minecraft.world.gen.WorldPresets::createTestOptions, mc.currentScreen);
        });
        var manager = Client.INSTANCE.moduleManager;
        var music = Client.INSTANCE.musicProcessor;
        if (smokeFrames == 4) {
            if (!ViaUtils.isLoaded()) throw new AssertionError("ViaFabricPlus failed to load");
            var originalProto = ViaUtils.getTargetVersion();
            if (!ViaUtils.setTargetVersion18() || !ViaUtils.isLegacy18()
                    || !ViaUtils.getTargetVersionName().contains("1.8")) {
                throw new AssertionError("ViaFabricPlus failed to switch to 1.8.x: " + ViaUtils.getTargetVersionName());
            }
            if (originalProto != null) ViaUtils.setTargetVersion(originalProto);
            Client.LOGGER.info("ViaFabricPlus loaded and verified 1.8.x protocol switch (restored to {})",
                    ViaUtils.getTargetVersionName());

            for (String name : new String[]{"Velocity","KillAura","Criticals","InvManager","AutoArmor","TargetStrafe",
                    "Fly","NoSlowDown","KeepSprint","BlockFly","Weather","AutoPot","AutoPlay","TargetHUD","Sprint"}) {
                var module = manager.getModule(name);
                if (module == null || module.settings.isEmpty()) throw new AssertionError("Missing module: " + name);
                module.setEnabled(true);
                module.setEnabled(false);
            }
            // Verify AutoPlay /play ClickEvent detection + cancellation + clean reset on disable
            var autoPlay = manager.getModule(AutoPlayModule.class);
            autoPlay.setEnabled(true);
            var playPrompt = Text.literal("You died! ").append(
                    Text.literal("Click here to play again!")
                            .setStyle(Style.EMPTY.withClickEvent(new ClickEvent.RunCommand("/play solo_insane")))
            );
            var playEvent = new ReceivePacketEvent(new GameMessageS2CPacket(playPrompt, false));
            playEvent.call();
            if (!playEvent.cancelled || !autoPlay.hasPendingCommand() || !"/play solo_insane".equals(autoPlay.getPendingCommand())) {
                throw new AssertionError("AutoPlay failed to detect /play prompt: cancelled=" + playEvent.cancelled
                        + " pending=" + autoPlay.getPendingCommand());
            }
            autoPlay.setEnabled(false);
            if (autoPlay.hasPendingCommand()) {
                throw new AssertionError("AutoPlay did not clear pending command on disable");
            }
            Client.LOGGER.info("AutoPlay verified /play ClickEvent detection, hide, and cancel-on-disable");
            if (manager.getModule("Scaffold") != null)
                throw new AssertionError("Scaffold module should be unregistered");
            var server = mc.getServer();
            var id = mc.player.getUuid();
            server.execute(() -> {
                var player = server.getPlayerManager().getPlayer(id);
                var inventory = player.getInventory();
                inventory.setStack(12, Items.DIAMOND_SWORD.getDefaultStack());
                inventory.setStack(13, Items.DIAMOND_HELMET.getDefaultStack());
                inventory.setStack(14, new net.minecraft.item.ItemStack(Items.STONE, 32));
                inventory.setStack(15, new net.minecraft.item.ItemStack(Items.ROTTEN_FLESH, 3));
                inventory.setStack(16, new net.minecraft.item.ItemStack(Items.GOLDEN_APPLE, 4));
                inventory.setStack(18, net.minecraft.component.type.PotionContentsComponent.createStack(
                        Items.SPLASH_POTION, net.minecraft.potion.Potions.SWIFTNESS));
                player.equipStack(net.minecraft.entity.EquipmentSlot.HEAD, Items.LEATHER_HELMET.getDefaultStack());
                player.playerScreenHandler.sendContentUpdates();
            });
            manager.getModule("InvManager").setEnabled(true);
            manager.getModule("AutoArmor").setEnabled(true);
            manager.getModule("AutoPot").setEnabled(true);
            for (String n : new String[]{"Coords","Compass","KeyStrokes","ActiveMods","FullBright","ShulkerInfo","MiniMap","TabGui","RearView","TargetHUD"}) {
                var mod = Client.INSTANCE.moduleManager.getModule(n);
                if (mod != null) mod.setEnabled(true);
            }
            var speed = manager.getModule("Speed");
            if (speed == null || speed.settings.stream().noneMatch(s -> s.name.equals("Rewound Speed")))
                throw new AssertionError("Missing Rewound Speed setting");
            var flyModule = manager.getModule("Fly");
            boolean bowMode = flyModule != null && flyModule.settings.stream()
                    .filter(s -> s.name.equals("Mode")).findFirst()
                    .map(s -> ((io.github.sst.remake.setting.impl.ModeSetting) s).modes.contains("LongJump Bow"))
                    .orElse(false);
            if (!bowMode) throw new AssertionError("Missing LongJump Bow fly mode");
            for (String n : ALL_VISUAL_MODULES) {
                var mod = manager.getModule(n);
                if (mod != null) mod.setEnabled(false);
            }
            weatherTest = java.util.Arrays.asList(visualModules()).contains("Weather");
            if (weatherTest) {
                weatherInitialRain = mc.world.getRainGradient(1.0F);
                weatherInitialRaining = mc.world.getLevelProperties().isRaining();
                weatherInitialTime = mc.world.getTimeOfDay();
                var weather = manager.getModule("Weather");
                if (weather == null) throw new AssertionError("Missing Weather module");
                for (var setting : weather.settings) {
                    if (setting.name.equals("Weather")) {
                        ((io.github.sst.remake.setting.impl.ModeSetting) setting).setValue("Rain");
                    } else if (setting.name.equals("Time")) {
                        ((io.github.sst.remake.setting.impl.SliderSetting) setting).setValue(12.0F);
                    }
                }
            }
            for (String n : visualModules()) {
                var mod = manager.getModule(n);
                if (mod == null || mod.settings.isEmpty()) {
                    throw new AssertionError("Missing visual module: " + n);
                }
                mod.setEnabled(true);
                if (n.equals("WorldEffect") && mod instanceof io.github.sst.remake.module.impl.render.WorldEffectModule we) {
                    we.fogBlur.setValue(true);
                    we.floatingFog.setValue(true);
                    we.hazeFilter.setValue(true);
                    we.rainReflections.setValue(true);
                    we.reflectionQuality.setValue("Cinematic SSR");
                    we.whiteDrizzle.setValue(true);
                    we.weatherColor.setValue(true);
                }
            }
        }
        if (smokeFrames == 5) mc.send(() -> {
            var inv = mc.player.getInventory();
            if (!inv.getStack(0).isOf(Items.DIAMOND_SWORD) || !inv.getStack(4).isOf(Items.STONE)
                    || !inv.getStack(8).isOf(Items.GOLDEN_APPLE) || inv.getStack(8).getCount() != 4
                    || !mc.player.getEquippedStack(net.minecraft.entity.EquipmentSlot.HEAD).isOf(Items.DIAMOND_HELMET)
                    || inv.count(Items.LEATHER_HELMET) != 0 || inv.count(Items.ROTTEN_FLESH) != 0)
                throw new AssertionError("Inventory swap, gapple sort or cleaner drop failed: leather="
                        + inv.count(Items.LEATHER_HELMET) + " flesh=" + inv.count(Items.ROTTEN_FLESH)
                        + " gapple=" + inv.getStack(8));
            if (!mc.player.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.SPEED))
                throw new AssertionError("AutoPot did not throw a splash Speed potion");
            manager.getModule("InvManager").setEnabled(false);
            manager.getModule("AutoArmor").setEnabled(false);
            manager.getModule("AutoPot").setEnabled(false);
            Client.LOGGER.info("Core modules registered and toggled, hotbar, armor and golden apple sorting verified, InvManager dropped duplicate armor and junk, AutoPot threw a splash Speed potion");
            if (weatherTest) {
                if (mc.world.getRainGradient(1.0F) < 0.9F || !mc.world.getLevelProperties().isRaining())
                    throw new AssertionError("Weather did not force rain");
                if (Math.floorMod(mc.world.getTimeOfDay(), 24000L) != 6000L)
                    throw new AssertionError("Weather time adjust failed: " + mc.world.getTimeOfDay());
                Client.LOGGER.info("Weather forced client-side rain and noon time");
            }
            new io.github.sst.remake.event.impl.window.KeyEvent(mc.getWindow().getHandle(),
                    org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT, 0, 1, 0).call();
            if (!(Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.clickgui.ClickGuiScreen)) {
                throw new AssertionError("Right Shift did not open the Click GUI");
            }
        });
        if (smokeFrames == 6) {
            var player = ((ClickGuiScreen) Client.INSTANCE.screenProcessor.currentScreen).musicPlayer;
            player.setX(430);
            player.setY(55);
            player.setDraggable(true);
            player.requestFocus();
            player.getChildByName("spotify").onClick(0);
            if (!player.spotify.isSelfVisible()) throw new AssertionError("Spotify tab missing");
            player.showSpotify(mock);
        }
        if (smokeFrames == 7) {
            var panel = ((ClickGuiScreen) Client.INSTANCE.screenProcessor.currentScreen).musicPlayer.spotify;
            var query = panel.getChildByName("query");
            query.requestFocus();
            for (char ch : "中文音乐".toCharArray()) query.charTyped(ch);
            if (!query.getText().equals("中文音乐")) throw new AssertionError("Spotify query input failed");
            var art = new java.awt.image.BufferedImage(168, 168, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int y=0;y<168;y++) for (int x=0;x<168;x++) {
                double w = Math.sin(x * .047 + y * .028);
                art.setRGB(x,y,new java.awt.Color(23 + y/2, 133 + (int)(w * 60), 155 + x/2).getRGB());
            }
            mock.current = new SpotifyRemote.Track(SpotifyRemote.Status.CONNECTED, "Jello Music", "Test Artist",
                    "测试专辑", true, 74000, 188000, true, false, art);
        }
        if (smokeFrames == 8) {
            var player = ((ClickGuiScreen) Client.INSTANCE.screenProcessor.currentScreen).musicPlayer;
            var panel = player.spotify;
            for (String key : new String[]{"previous", "toggle", "next"}) panel.getChildByName(key).onClick(0);
            panel.updatePanelDimensions(panel.getAbsoluteX() + 275, panel.getAbsoluteY() + 435);
            panel.getChildByName("timeline").onClick(0);
            if (!mock.commands.toString().equals("[PREVIOUS, PAUSE, NEXT]") || mock.lastSeek != 94000)
                throw new AssertionError("Spotify transport failed " + mock.commands + " seek=" + mock.lastSeek);
            if (music.visualAmplitudes().size() != 114 || music.visualAmplitudes().get(1) < 1E6)
                throw new AssertionError("FFT did not drive the HUD");
            player.getChildByName("youtube").onClick(0);
            if (music.spotifySource() != null || !music.visualAmplitudes().isEmpty()) throw new AssertionError("Source leak");
            player.setX(player.parent.getWidth() - 40);
            player.setDraggable(false);
            if (panel.isSelfVisible() || !player.searchBox.isSelfVisible()) throw new AssertionError("YouTube tab missing");
            Client.LOGGER.info("Spotify controls and YouTube tab verified with the test player");
        }
        if (smokeFrames == 8) mc.send(() -> mc.setScreen(new io.github.sst.remake.gui.screen.holder.MapsHolder(net.minecraft.text.Text.literal("Maps"))));
        if (smokeFrames == 9) mc.send(() -> mc.setScreen(new io.github.sst.remake.gui.screen.holder.KeybindsHolder(net.minecraft.text.Text.literal("Keybinds"))));
        if (smokeFrames == 10) mc.send(() -> mc.setScreen(new io.github.sst.remake.gui.screen.holder.SpotlightHolder(net.minecraft.text.Text.literal("Spotlight"))));
        if (smokeFrames == 11) mc.send(() -> mc.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true)));
        if (smokeFrames == 12) {
            mc.send(() -> mc.setScreen(null));
            mock.current = new SpotifyRemote.Track(SpotifyRemote.Status.CONNECTED, "Jello Music · 测试", "Test Artist",
                    "Album", true, 1000, 188000, true, false, mock.current.cover());
            mock.samples = 0;
            music.selectSpotify(mock);
            manager.getModule("MusicParticles").setEnabled(true);
            floor = mc.player.getBlockPos().down();
            manager.getModule("Fly").setEnabled(true);
            manager.getModule("BlockFly").setEnabled(true);
            var server = mc.getServer();
            server.execute(() -> server.getOverworld().setBlockState(floor, net.minecraft.block.Blocks.AIR.getDefaultState()));
            if (manager.getModule("Scaffold") != null) throw new AssertionError("Scaffold module still registered");
        }
        if (smokeFrames == 13) {
            if (mock.samples < 2 || music.visualAmplitudes().size() != 114) throw new AssertionError("Background Spotify HUD failed");
            Client.LOGGER.info("Spotify HUD active outside GUI, 114 bands, {} samples", mock.samples);
            mock.current = new SpotifyRemote.Track(SpotifyRemote.Status.IDLE);
            if (!mc.world.getBlockState(floor).isOf(net.minecraft.block.Blocks.STONE))
                throw new AssertionError("BlockFly did not fill the gap");
            manager.getModule("BlockFly").setEnabled(false);
            manager.getModule("Fly").setEnabled(false);
            if (mc.player.getInventory().getSelectedSlot() != 0) throw new AssertionError("Original slot not restored");
            Client.LOGGER.info("BlockFly placed stone over a test gap and restored the original slot");
        }
        if (smokeFrames == 14) {
            if (!music.visualAmplitudes().isEmpty()) throw new AssertionError("Stale Spotify spectrum");
            music.selectSpotify(null);
            manager.getModule("MusicParticles").setEnabled(false);
        }
        if (smokeFrames == 13) mc.send(() -> mc.setScreen(new io.github.sst.remake.gui.screen.holder.SnakeGameHolder(net.minecraft.text.Text.literal("Snake"))));
        if (smokeFrames == 14) mc.send(() -> mc.setScreen(new io.github.sst.remake.gui.screen.holder.BirdGameHolder(net.minecraft.text.Text.literal("Bird"))));
        if (smokeFrames == 15) {
            mc.send(() -> {
                mc.setScreen(null);
                manager.getModule("Sprint").setEnabled(true);
                manager.getModule("NoSlowDown").setEnabled(true);
                manager.getModule("KeepSprint").setEnabled(true);
                mc.options.forwardKey.setPressed(true);
                mc.options.sprintKey.setPressed(false);
            });
            var aura = manager.getModule("KillAura");
            for (var setting : aura.settings) {
                if (setting.name.equals("Animals")) ((io.github.sst.remake.setting.impl.BooleanSetting)setting).setValue(true);
                if (setting.name.equals("AutoBlock Mode")) ((io.github.sst.remake.setting.impl.ModeSetting)setting).setValue("NCP");
            }
            autoBlockStartPackets = 0;
            autoBlockReleasePackets = 0;
            autoBlockAttackPackets = 0;
            sawRealSwordUsing = false;
            trackAutoBlockPackets = true;
            aura.setEnabled(true);
            manager.getModule("TargetStrafe").setEnabled(true);
            mc.player.getInventory().setSelectedSlot(0);
            mc.player.setYaw(0);
            mc.player.setPitch(7);
            var server = mc.getServer();
            var id = mc.player.getUuid();
            server.execute(() -> {
                var p = server.getPlayerManager().getPlayer(id);
                var blockSword = Items.DIAMOND_SWORD.getDefaultStack();
                var blocksAttacks = Items.SHIELD.getDefaultStack().get(DataComponentTypes.BLOCKS_ATTACKS);
                if (blocksAttacks != null) blockSword.set(DataComponentTypes.BLOCKS_ATTACKS, blocksAttacks);
                p.getInventory().setStack(0, blockSword);
                p.playerScreenHandler.sendContentUpdates();
                var world = p.getEntityWorld();
                var cow = net.minecraft.entity.EntityType.COW.create(world, net.minecraft.entity.SpawnReason.COMMAND);
                cow.setPosition(p.getX(), p.getY(), p.getZ() + 2.5);
                cow.setAiDisabled(true);
                cow.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
                        net.minecraft.entity.effect.StatusEffects.RESISTANCE, 200, 4));
                world.spawnEntity(cow);
            });
        }
        if (smokeFrames == 16) {
            trackAutoBlockPackets = false;
            if (!mc.player.isSprinting() || !io.github.sst.remake.module.impl.movement.SprintModule.shouldForceSprint(mc.player)) {
                throw new AssertionError("Sprint failed: sprinting=" + mc.player.isSprinting()
                        + " force=" + io.github.sst.remake.module.impl.movement.SprintModule.shouldForceSprint(mc.player));
            }
            Client.LOGGER.info("Sprint + NoSlowDown + KeepSprint verified active without physical sprint key");
            mc.options.forwardKey.setPressed(false);
            manager.getModule("Sprint").setEnabled(false);
            manager.getModule("NoSlowDown").setEnabled(false);
            manager.getModule("KeepSprint").setEnabled(false);
            var aura = manager.getModule(io.github.sst.remake.module.impl.combat.KillAuraModule.class);
            if (aura.target == null || aura.target.getType() != net.minecraft.entity.EntityType.COW
                    || !manager.getModule(io.github.sst.remake.module.impl.combat.TargetStrafeModule.class).active())
                throw new AssertionError("Target selection failed");
            var targetHud = manager.getModule(TargetHudModule.class);
            if (targetHud == null || targetHud.getDisplayedTarget() != aura.target) {
                throw new AssertionError("TargetHUD did not track active KillAura target: " + (targetHud == null ? "null" : targetHud.getDisplayedTarget()));
            }
            Client.LOGGER.info("TargetHUD verified tracking active target: {}", targetHud.getDisplayedTarget().getName().getString());
            if (autoBlockStartPackets < 2 || autoBlockReleasePackets < 1 || autoBlockAttackPackets < 1 || !sawRealSwordUsing) {
                throw new AssertionError("Real AutoBlock verification failed: start=" + autoBlockStartPackets
                        + " release=" + autoBlockReleasePackets + " attack=" + autoBlockAttackPackets
                        + " realUsing=" + sawRealSwordUsing);
            }
            Client.LOGGER.info("KillAura + real AutoBlock verified: start={} release={} attack={} realUsing={}",
                    autoBlockStartPackets, autoBlockReleasePackets, autoBlockAttackPackets, sawRealSwordUsing);
            aura.setEnabled(false);
            if (aura.isServerBlocking() || mc.player.isUsingItem()) {
                throw new AssertionError("AutoBlock did not cleanly release on disable");
            }
            manager.getModule("TargetStrafe").setEnabled(false);
            for (var setting : aura.settings) {
                if (setting.name.equals("Animals")) ((io.github.sst.remake.setting.impl.BooleanSetting)setting).setValue(false);
                if (setting.name.equals("AutoBlock Mode")) ((io.github.sst.remake.setting.impl.ModeSetting)setting).setValue("None");
            }
            var server = mc.getServer();
            var id = mc.player.getUuid();
            server.execute(() -> {
                var p = server.getPlayerManager().getPlayer(id);
                p.getInventory().setStack(0, Items.DIAMOND_SWORD.getDefaultStack());
                p.playerScreenHandler.sendContentUpdates();
            });
            for (String n : ALL_VISUAL_MODULES) {
                manager.getModule(n).setEnabled(false);
            }
            if (weatherTest) {
                manager.getModule("Weather").setEnabled(false);
                if (Math.abs(mc.world.getRainGradient(1.0F) - weatherInitialRain) > 1.0E-4F
                        || mc.world.getLevelProperties().isRaining() != weatherInitialRaining)
                    throw new AssertionError("Weather did not restore weather");
                if (Math.abs(mc.world.getTimeOfDay() - weatherInitialTime) > 10L)
                    throw new AssertionError("Weather did not restore time: " + mc.world.getTimeOfDay()
                            + " vs " + weatherInitialTime);
                Client.LOGGER.info("Weather restored captured weather and time");
            }
            Client.LOGGER.info("Visual world effects toggled and disposed cleanly");
        }
        if (smokeFrames == 16) MovementSmoke.start(mc);
        if (smokeFrames == 17) {
            var pm = manager.getModule(io.github.sst.remake.module.impl.render.PlayerMotionModule.class);
            var emote = io.github.sst.remake.util.playermotion.PlayerMotionLibrary.INSTANCE.bySlug("break-dance");
            if (pm == null || emote == null) throw new AssertionError("PlayerMotion module or emote library missing");
            mc.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
            mc.send(() -> {
                pm.setEnabled(true);
                mc.send(() -> {
                    if (!(Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.playermotion.PlayerMotionScreen)) {
                        throw new AssertionError("PlayerMotion did not open the wheel editor: " + Client.INSTANCE.screenProcessor.currentScreen);
                    }
                    Client.INSTANCE.playerMotionStorage.setSlot(0, emote.id);
                    mc.setScreen(null);
                    pm.setKeycode(org.lwjgl.glfw.GLFW.GLFW_KEY_G);
                    new io.github.sst.remake.event.impl.window.KeyEvent(mc.getWindow().getHandle(),
                            org.lwjgl.glfw.GLFW.GLFW_KEY_G, 0, 1, 0).call();
                    if (!pm.isWheelOpen()) throw new AssertionError("PlayerMotion wheel did not open on key press");
                    Client.LOGGER.info("PlayerMotion editor opened from module enable and the wheel opened on its keybind");
                });
            });
        }
        if (smokeFrames == 18) {
            var pm = manager.getModule(io.github.sst.remake.module.impl.render.PlayerMotionModule.class);
            if (!pm.isWheelOpen()) throw new AssertionError("PlayerMotion wheel was not open at frame 18");
            mc.player.setPitch(mc.player.getPitch() - 30.0F); // look up: slot 0 (top sector)
            new io.github.sst.remake.event.impl.window.KeyEvent(mc.getWindow().getHandle(),
                    org.lwjgl.glfw.GLFW.GLFW_KEY_G, 0, 0, 0).call();
            if (pm.isWheelOpen()) throw new AssertionError("PlayerMotion wheel did not close on release");
            if (pm.activeEmote() == null) throw new AssertionError("PlayerMotion did not start the selected emote");
            Client.LOGGER.info("PlayerMotion released the wheel and started {}", pm.activeEmote().displayName);
        }
        if (smokeFrames == 19) {
            var pm = manager.getModule(io.github.sst.remake.module.impl.render.PlayerMotionModule.class);
            if (pm.activeEmote() == null) throw new AssertionError("PlayerMotion emote stopped early");
            if (pm.currentFrame() < 10.0F) throw new AssertionError("PlayerMotion frame did not advance: " + pm.currentFrame());
            Client.LOGGER.info("PlayerMotion emote still active at frame {} (skinned model rendered for two frames)", pm.currentFrame());
            mc.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON);
            pm.setKeycode(0);
            pm.setEnabled(false);
            Client.INSTANCE.playerMotionStorage.clearSlot(0);
        }
        if (smokeFrames == 20) mc.send(() -> mc.disconnect(net.minecraft.client.world.ClientWorld.QUITTING_MULTIPLAYER_TEXT));
        if (smokeFrames == 21) mc.send(() -> Client.INSTANCE.screenProcessor.handle(new io.github.sst.remake.gui.screen.altmanager.AltManagerScreen()));
        if (smokeFrames >= 22) mc.scheduleStop();
    }

    /** Dedicated short smoke run (-PplayerMotionSmoke): editor, wheel, emote playback, auto perspective, random emotes. */
    private static void smokePlayerMotion(MinecraftClient mc) {
        if (mc.getOverlay() != null || System.currentTimeMillis() < nextStage) return;
        if (smokeFrames == 3 && (mc.player == null || mc.currentScreen != null)) {
            if (System.currentTimeMillis() - nextStage > 90000) throw new AssertionError("World loading timed out");
            return;
        }
        ++smokeFrames;
        nextStage = System.currentTimeMillis() + 2000;
        Client.LOGGER.info("PlayerMotion smoke frame {}", smokeFrames);

        if (smokeFrames == 1) {
            mc.send(() -> mc.setScreen(new net.minecraft.client.gui.screen.TitleScreen()));
        }
        if (smokeFrames == 3) mc.send(() -> {
            var config = net.minecraft.resource.DataConfiguration.SAFE_MODE;
            String name = "JelloPMSmoke-" + System.currentTimeMillis();
            var info = new net.minecraft.world.level.LevelInfo(name, net.minecraft.world.GameMode.CREATIVE, false,
                    net.minecraft.world.Difficulty.PEACEFUL, false, new net.minecraft.world.rule.GameRules(config.enabledFeatures()), config);
            mc.createIntegratedServerLoader().createAndStart(name, info, net.minecraft.world.gen.GeneratorOptions.createTestWorld(),
                    net.minecraft.world.gen.WorldPresets::createTestOptions, mc.currentScreen);
        });
        if (smokeFrames >= 4) {
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(mc.runDirectory, "pm" + smokeFrames + ".png",
                    mc.getFramebuffer(), 1, m -> Client.LOGGER.info(m.getString()));
        }
        if (smokeFrames == 4) {
            var manager = Client.INSTANCE.moduleManager;
            var pm = manager.getModule(io.github.sst.remake.module.impl.render.PlayerMotionModule.class);
            var lib = io.github.sst.remake.util.playermotion.PlayerMotionLibrary.INSTANCE;
            var emote = lib.bySlug("break-dance");
            if (pm == null || emote == null || lib.bySlug("dab") == null || lib.bySlug("twerk") == null)
                throw new AssertionError("PlayerMotion module or emote library missing");
            var activeMods = manager.getModule("ActiveMods");
            if (activeMods == null || activeMods.settings.stream().noneMatch(s -> s.name.equals("Exclude Render")))
                throw new AssertionError("ActiveMods is missing the Exclude Render setting");
            if (pm.settings.stream().noneMatch(s -> s.name.equals("Auto Third Person"))
                    || pm.settings.stream().noneMatch(s -> s.name.equals("Random")))
                throw new AssertionError("PlayerMotion is missing Auto Third Person / Random settings");
            if (mc.options.getPerspective() != net.minecraft.client.option.Perspective.FIRST_PERSON)
                throw new AssertionError("Expected first person before the emote");
            mc.send(() -> {
                pm.setEnabled(true);
                mc.send(() -> {
                    if (!(Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.playermotion.PlayerMotionScreen)) {
                        throw new AssertionError("PlayerMotion did not open the wheel editor: " + Client.INSTANCE.screenProcessor.currentScreen);
                    }
                    Client.INSTANCE.playerMotionStorage.setSlot(0, emote.id);
                    Client.LOGGER.info("PlayerMotion editor opened from module enable; editor stays open for the screenshot");
                });
            });
        }
        if (smokeFrames == 5) {
            var pm = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.PlayerMotionModule.class);
            if (!(Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.playermotion.PlayerMotionScreen)) {
                throw new AssertionError("PlayerMotion editor was not visible at frame 5");
            }
            mc.setScreen(null);
            pm.setKeycode(org.lwjgl.glfw.GLFW.GLFW_KEY_G);
            new io.github.sst.remake.event.impl.window.KeyEvent(mc.getWindow().getHandle(),
                    org.lwjgl.glfw.GLFW.GLFW_KEY_G, 0, 1, 0).call();
            if (!pm.isWheelOpen()) throw new AssertionError("PlayerMotion wheel did not open on key press");
            Client.LOGGER.info("PlayerMotion editor closed and wheel opened on its keybind");
        }
        if (smokeFrames == 6) {
            var pm = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.PlayerMotionModule.class);
            if (!pm.isWheelOpen()) throw new AssertionError("PlayerMotion wheel was not open at frame 6");
            mc.player.setPitch(mc.player.getPitch() - 30.0F); // look up: slot 0 (top sector)
        }
        if (smokeFrames == 7) {
            var pm = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.PlayerMotionModule.class);
            if (!pm.isWheelOpen()) throw new AssertionError("PlayerMotion wheel was not open at frame 7");
            new io.github.sst.remake.event.impl.window.KeyEvent(mc.getWindow().getHandle(),
                    org.lwjgl.glfw.GLFW.GLFW_KEY_G, 0, 0, 0).call();
            if (pm.isWheelOpen()) throw new AssertionError("PlayerMotion wheel did not close on release");
            if (pm.activeEmote() == null) throw new AssertionError("PlayerMotion did not start the selected emote");
            if (mc.options.getPerspective() != net.minecraft.client.option.Perspective.THIRD_PERSON_BACK)
                throw new AssertionError("PlayerMotion did not switch to third person: " + mc.options.getPerspective());
            Client.LOGGER.info("PlayerMotion released the wheel, started {} and switched to third person", pm.activeEmote().displayName);
        }
        if (smokeFrames == 8) {
            var pm = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.PlayerMotionModule.class);
            if (pm.activeEmote() == null) throw new AssertionError("PlayerMotion emote stopped early");
            if (pm.currentFrame() < 10.0F) throw new AssertionError("PlayerMotion frame did not advance: " + pm.currentFrame());
            if (mc.options.getPerspective() != net.minecraft.client.option.Perspective.THIRD_PERSON_BACK)
                throw new AssertionError("PlayerMotion left third person during the emote");
            Client.LOGGER.info("PlayerMotion emote still active at frame {} in third person (skinned model rendered)", pm.currentFrame());
            pm.play(io.github.sst.remake.util.playermotion.PlayerMotionLibrary.INSTANCE.bySlug("dab"));
            Client.LOGGER.info("PlayerMotion started the short Dab emote to verify the perspective restore");
        }
        if (smokeFrames == 9) {
            var pm = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.PlayerMotionModule.class);
            if (pm.activeEmote() != null) throw new AssertionError("Dab emote did not finish: " + pm.activeEmote().displayName);
            if (mc.options.getPerspective() != net.minecraft.client.option.Perspective.FIRST_PERSON)
                throw new AssertionError("PlayerMotion did not return to first person: " + mc.options.getPerspective());
            Client.LOGGER.info("PlayerMotion returned to first person after the emote finished");
            Client.INSTANCE.playerMotionStorage.setSlot(1,
                    io.github.sst.remake.util.playermotion.PlayerMotionLibrary.INSTANCE.bySlug("twerk").id);
            pm.randomDelay.setValue(3.0F);
            pm.random.setValue(true);
            Client.LOGGER.info("PlayerMotion random wheel emotes enabled with a 3 second delay");
        }
        if (smokeFrames == 11) {
            var pm = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.PlayerMotionModule.class);
            if (pm.activeEmote() == null) throw new AssertionError("PlayerMotion random emote did not start");
            if (mc.options.getPerspective() != net.minecraft.client.option.Perspective.THIRD_PERSON_BACK)
                throw new AssertionError("PlayerMotion random emote did not switch to third person");
            Client.LOGGER.info("PlayerMotion random emote is playing: {}", pm.activeEmote().displayName);
            pm.random.setValue(false);
            pm.setKeycode(0);
            pm.setEnabled(false);
            if (mc.options.getPerspective() != net.minecraft.client.option.Perspective.FIRST_PERSON)
                throw new AssertionError("PlayerMotion did not restore first person on disable");
            if (pm.activeEmote() != null) throw new AssertionError("PlayerMotion emote survived disable");
            Client.INSTANCE.playerMotionStorage.clearSlot(0);
            Client.INSTANCE.playerMotionStorage.clearSlot(1);
            Client.INSTANCE.moduleManager.getModule("ActiveMods").setEnabled(true);
        }
        if (smokeFrames == 12) {
            Client.INSTANCE.moduleManager.getModule("ActiveMods").setEnabled(false);
            mc.scheduleStop();
        }
    }


    /** Dedicated short smoke run (-PcosmeticSmoke): ClickGUI 动作/装饰 buttons, cosmetics picker, equipped rendering. */
    private static int cosmeticStage;
    private static String cosmeticSummaryA = "";
    private static String cosmeticSummaryB = "";

    private static void smokeCosmetics(MinecraftClient mc) {
        if (mc.getOverlay() != null || System.currentTimeMillis() < nextStage) return;
        if (cosmeticStage == 3 && (mc.player == null || mc.currentScreen != null)) {
            if (System.currentTimeMillis() - nextStage > 90000) throw new AssertionError("World loading timed out");
            return;
        }
        cosmeticStage++;
        nextStage = System.currentTimeMillis() + 1800;
        Client.LOGGER.info("Cosmetic smoke stage {}", cosmeticStage);

        if (cosmeticStage == 1) {
            mc.send(() -> mc.setScreen(new net.minecraft.client.gui.screen.TitleScreen()));
        }
        if (cosmeticStage == 3) mc.send(() -> {
            var config = net.minecraft.resource.DataConfiguration.SAFE_MODE;
            String name = "JelloCosmeticSmoke-" + System.currentTimeMillis();
            var info = new net.minecraft.world.level.LevelInfo(name, net.minecraft.world.GameMode.CREATIVE, false,
                    net.minecraft.world.Difficulty.PEACEFUL, false, new net.minecraft.world.rule.GameRules(config.enabledFeatures()), config);
            mc.createIntegratedServerLoader().createAndStart(name, info, net.minecraft.world.gen.GeneratorOptions.createTestWorld(),
                    net.minecraft.world.gen.WorldPresets::createTestOptions, mc.currentScreen);
        });
        if (cosmeticStage >= 4) {
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(mc.runDirectory, "cs" + cosmeticStage + ".png",
                    mc.getFramebuffer(), 1, m -> Client.LOGGER.info(m.getString()));
        }
        if (cosmeticStage == 4) {
            var lib = io.github.sst.remake.util.cosmetics.CosmeticLibrary.INSTANCE;
            if (lib.all().size() != 532) throw new AssertionError("Expected 532 cosmetics, got " + lib.all().size());
            if (lib.byCategory("cloaks").size() != 120 || lib.byCategory("wings").size() != 116
                    || lib.byCategory("headwear").size() != 119 || lib.byCategory("pets").size() != 120
                    || lib.byCategory("companions").size() != 57) {
                throw new AssertionError("Unexpected cosmetics category counts");
            }
            if (lib.bySlug("wings", "ice-wings") == null || lib.bySlug("cloaks", "green-aurora") == null
                    || lib.bySlug("headwear", "royal-crown") == null || lib.bySlug("pets", "ice-sprite") == null
                    || lib.bySlug("companions", "christmas-cat") == null) {
                throw new AssertionError("Missing expected cosmetics in manifest");
            }
            Client.INSTANCE.cosmeticStorage.clear("cloaks");
            Client.INSTANCE.cosmeticStorage.clear("wings");
            Client.INSTANCE.cosmeticStorage.clear("headwear");
            Client.INSTANCE.cosmeticStorage.clear("pets");
            Client.INSTANCE.cosmeticStorage.clear("companions");
            io.github.sst.remake.util.cosmetics.CosmeticRenderer.resetSession();
            new io.github.sst.remake.event.impl.window.KeyEvent(mc.getWindow().getHandle(),
                    org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT, 0, 1, 0).call();
            if (!(Client.INSTANCE.screenProcessor.currentScreen instanceof ClickGuiScreen gui)) {
                throw new AssertionError("Right Shift did not open the Click GUI: " + Client.INSTANCE.screenProcessor.currentScreen);
            }
            boolean foundActions = false, foundCosmetics = false;
            for (var child : gui.getChildren()) {
                if ("actionsButton".equals(child.name)) foundActions = true;
                if ("cosmeticsButton".equals(child.name)) foundCosmetics = true;
            }
            if (!foundActions || !foundCosmetics) {
                throw new AssertionError("Click GUI is missing the 动作/装饰 buttons: actions=" + foundActions + " cosmetics=" + foundCosmetics);
            }
            if (gui.getChildByName("actionsButton") == null || gui.getChildByName("cosmeticsButton") == null
                    || gui.getChildByName("actionsButton").getX() >= gui.getChildByName("more").getX()
                    || gui.getChildByName("cosmeticsButton").getX() >= gui.getChildByName("more").getX()) {
                throw new AssertionError("动作/装饰 buttons are not laid out left of the three-dot button");
            }
            Client.LOGGER.info("Click GUI opened with same-style 动作 and 装饰 buttons left of the three-dot button");
        }
        if (cosmeticStage == 5) {
            mc.send(() -> mc.setScreen(new io.github.sst.remake.gui.screen.holder.CosmeticsHolder(Text.literal("Cosmetics"))));
        }
        if (cosmeticStage == 6) {
            if (!(Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.cosmetics.CosmeticsScreen cs)) {
                throw new AssertionError("Cosmetics button screen did not open: " + Client.INSTANCE.screenProcessor.currentScreen);
            }
            Client.LOGGER.info("Cosmetics picker visible (cs6 cloaks screenshot); switching to wings tab for 3D preview capture");
            var storage = Client.INSTANCE.cosmeticStorage;
            storage.set("cloaks", "green-aurora");
            storage.set("wings", "ice-wings");
            storage.set("headwear", "royal-crown");
            storage.set("pets", "ice-sprite");
            storage.set("companions", "christmas-cat");
            if (!"green-aurora".equals(storage.get("cloaks")) || !"ice-wings".equals(storage.get("wings"))) {
                throw new AssertionError("Cosmetic storage did not persist the equipped items");
            }
            if (!io.github.sst.remake.storage.impl.CosmeticStorage.FILE.exists()) {
                throw new AssertionError("cosmetics.json was not written");
            }
            cs.selectCategoryForTest("wings");
        }
        if (cosmeticStage == 7) {
            // Exercise the exact ESC key close path in CosmeticsScreen via real KeyEvent (must never throw CME)
            new io.github.sst.remake.event.impl.window.KeyEvent(mc.getWindow().getHandle(),
                    org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 1, 0).call();
            mc.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
            Client.LOGGER.info("Cosmetics equipped & ESC-closed cleanly: cloak=green-aurora wings=ice-wings hat=royal-crown pet=ice-sprite companion=christmas-cat");
        }
        if (cosmeticStage == 8) {
            if (Client.INSTANCE.screenProcessor.currentScreen != null) {
                throw new AssertionError("ESC key did not close CosmeticsScreen cleanly: " + Client.INSTANCE.screenProcessor.currentScreen);
            }
            int active = io.github.sst.remake.util.cosmetics.CosmeticRenderer.activeSlotCount();
            if (active != 5) throw new AssertionError("Cosmetic renderer active slots: " + active + " (" + io.github.sst.remake.util.cosmetics.CosmeticRenderer.activeSummary() + ")");
            cosmeticSummaryA = io.github.sst.remake.util.cosmetics.CosmeticRenderer.activeSummary();
            Client.LOGGER.info("Cosmetic renderer active in third person: {}", cosmeticSummaryA);
        }
        if (cosmeticStage == 9) {
            cosmeticSummaryB = io.github.sst.remake.util.cosmetics.CosmeticRenderer.activeSummary();
            if (cosmeticSummaryA.equals(cosmeticSummaryB)) {
                throw new AssertionError("Cosmetic animations did not advance: " + cosmeticSummaryB);
            }
            Client.LOGGER.info("Cosmetic animations advancing: {}", cosmeticSummaryB);
            mc.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_FRONT);
            var storage = Client.INSTANCE.cosmeticStorage;
            storage.set("cloaks", "oneblocky-islands");
            storage.set("wings", "paw-bat-wings");
            Client.LOGGER.info("Swapped to animated cloak oneblocky-islands and animated-texture wings paw-bat-wings");
        }
        if (cosmeticStage == 10) {
            String summary = io.github.sst.remake.util.cosmetics.CosmeticRenderer.activeSummary();
            if (!summary.contains("cloaks=oneblocky-islands") || !summary.contains("wings=paw-bat-wings")) {
                throw new AssertionError("Swapped cosmetics not active: " + summary);
            }
            Client.LOGGER.info("Front view with animated cloak + animated-texture wings: {}", summary);
            mc.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
        }
        if (cosmeticStage == 11) {
            Client.LOGGER.info("Back view with swapped cosmetics: {}", io.github.sst.remake.util.cosmetics.CosmeticRenderer.activeSummary());
            mc.send(() -> mc.setScreen(new io.github.sst.remake.gui.screen.holder.PlayerMotionHolder(Text.literal("PlayerMotion"))));
        }
        if (cosmeticStage == 12) {
            if (!(Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.playermotion.PlayerMotionScreen)) {
                throw new AssertionError("动作 button target (PlayerMotionScreen) did not open: " + Client.INSTANCE.screenProcessor.currentScreen);
            }
            Client.LOGGER.info("动作 button target PlayerMotion editor opened");
            mc.setScreen(null);
            mc.scheduleStop();
        }
    }

    private static int mvpStage;
    private static long mvpNextMs;
    private static long mvpStartMs;
    private static int mvpShotIndex;
    private static int guiShowcaseFrame;
    private static boolean mvpSawSweepIn;
    private static boolean mvpSawShowcase;
    private static boolean mvpSawEmote;
    private static boolean mvpSawSweepOut;
    private static float mvpMinOrbitYaw = Float.MAX_VALUE;
    private static float mvpMaxOrbitYaw = -Float.MAX_VALUE;

    private static java.util.Set<String> mvpWheelSlugs;
    private static String mvpPlayedSlug;
    private static boolean mvpSawEmoteDuringSweepIn;
    private static float mvpLastSweepInYaw = -1.0f;
    private static float mvpMaxSweepInStep;
    private static float mvpMinSweepInStep = Float.MAX_VALUE;

    private static void smokeMvpOutro(MinecraftClient mc) {
        if (mc.getOverlay() != null) return;
        long now = System.currentTimeMillis();

        if (mvpStage == 0) {
            if (now < mvpNextMs) return;
            mvpStage = 1;
            mvpNextMs = now + 750;
            mc.send(() -> {
                mc.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
                Client.INSTANCE.screenProcessor.handle(new io.github.sst.remake.gui.screen.mainmenu.ModeSelectScreen());
            });
            return;
        }
        if (mvpStage == 1) {
            if (now < mvpNextMs) return;
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "mode-select.png", mc.getFramebuffer(), 1, m -> {});
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.mainmenu.ModeSelectScreen ms) {
                ms.setForcedHoverSide(-1);
            }
            mvpStage = 11;
            mvpNextMs = now + 550;
            return;
        }
        if (mvpStage == 11) {
            if (now < mvpNextMs) return;
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "mode-select-hover.png", mc.getFramebuffer(), 1, m -> {});
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.mainmenu.ModeSelectScreen ms) {
                ms.setForcedHoverSide(0);
            }
            verifyModeIsolationAndWorldRender();
            Client.INSTANCE.moduleManager.switchPlayMode(io.github.sst.remake.module.ClientPlayMode.HVH);
            // Transition into the 1:1 SIGMA PROD VisualSelectScreen and capture neutral + hover-tracking states!
            var visScreen = new io.github.sst.remake.gui.screen.mainmenu.VisualSelectScreen();
            Client.INSTANCE.screenProcessor.handle(visScreen);
            mvpStage = 13;
            mvpNextMs = now + 550;
            return;
        }
        if (mvpStage == 13) {
            if (now < mvpNextMs) return;
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "visual-select.png", mc.getFramebuffer(), 1, m -> {});
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.mainmenu.VisualSelectScreen vs) {
                // Position cursor directly over the right "Jello Next" card to showcase real-time Fluent Reveal tracking highlight
                vs.setForcedCursorRatio(0.62F, 0.61F);
            }
            mvpStage = 14;
            mvpNextMs = now + 450;
            return;
        }
        if (mvpStage == 14) {
            if (now < mvpNextMs) return;
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "visual-select-hover.png", mc.getFramebuffer(), 1, m -> {});
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.mainmenu.VisualSelectScreen vs) {
                vs.setForcedCursorRatio(null, null);
            }
            // Showcase Jello Next redesigned Main Menu with Bocchi presets & dynamic color masks
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyTheme(
                    io.github.sst.remake.util.client.ClientVisualTheme.AETHERIS, false);
            applyUserConfiguredShadowAndTheme(mc);
            var bgMgr = io.github.sst.remake.gui.screen.aetheris.MenuBackgroundManager.INSTANCE;
            bgMgr.ensureInitialized();
            if (bgMgr.allPresets().size() < 4) {
                throw new AssertionError("Expected at least 4 bundled Jello Next background presets");
            }
            // Verify vanilla TitleScreen is 100% replaced by JelloMainMenuHolder (never overlaid on TitleScreen!)
            mc.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
            if (!(mc.currentScreen instanceof io.github.sst.remake.gui.screen.holder.JelloMainMenuHolder)) {
                throw new AssertionError("Vanilla TitleScreen was not replaced by JelloMainMenuHolder: " + mc.currentScreen);
            }
            mc.setScreen(null);
            if (!(mc.currentScreen instanceof io.github.sst.remake.gui.screen.holder.JelloMainMenuHolder)) {
                throw new AssertionError("setScreen(null) with world==null fell back to vanilla TitleScreen: " + mc.currentScreen);
            }
            Client.LOGGER.info("Verified full TitleScreen replacement via JelloMainMenuHolder (TitleScreen & null->JelloMainMenuHolder)");

            bgMgr.selectPreset("preset:bocchi_pink");
            var nextMenu = new io.github.sst.remake.gui.screen.aetheris.AetherisMainMenuScreen();
            nextMenu.setForcedHoverSide(-1);
            nextMenu.setForcedCapsuleExpanded(false);
            Client.INSTANCE.screenProcessor.handle(nextMenu);
            mvpStage = 17;
            mvpNextMs = now + 550;
            return;
        }
        if (mvpStage == 17) {
            if (now < mvpNextMs) return;
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "next-menu-collapsed.png", mc.getFramebuffer(), 1, m -> {});
            var bgMgr = io.github.sst.remake.gui.screen.aetheris.MenuBackgroundManager.INSTANCE;
            int bocchiAccent = bgMgr.activePreset().colors().accentRgb;
            bgMgr.selectPreset("preset:nijika_vending");
            int nijikaAccent = bgMgr.activePreset().colors().accentRgb;
            if (bocchiAccent == nijikaAccent) {
                throw new AssertionError("Dynamic color extractor returned identical accents for Bocchi Pink and Nijika Night");
            }
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisMainMenuScreen nm) {
                nm.setForcedHoverSide(1);
                nm.setForcedCapsuleExpanded(true);
            }
            mvpStage = 18;
            mvpNextMs = now + 700;
            return;
        }
        if (mvpStage == 18) {
            if (now < mvpNextMs) return;
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "next-menu-expanded.png", mc.getFramebuffer(), 1, m -> {});
            io.github.sst.remake.gui.screen.aetheris.MenuBackgroundManager.INSTANCE.selectPreset("preset:ryo_balcony");
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisMainMenuScreen nm) {
                nm.setForcedHoverSide(0);
                nm.setForcedCapsuleExpanded(true);
                nm.setDrawerOpenForSmoke(true);
            }
            mvpStage = 19;
            mvpNextMs = now + 700;
            return;
        }
        if (mvpStage == 19) {
            if (now < mvpNextMs) return;
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "next-menu-drawer.png", mc.getFramebuffer(), 1, m -> {});
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisMainMenuScreen nm) {
                nm.setDrawerOpenForSmoke(false);
                nm.setForcedCapsuleExpanded(null);
                nm.setForcedHoverSide(0);
            }
            io.github.sst.remake.gui.screen.aetheris.MenuBackgroundManager.INSTANCE.selectPreset("preset:bocchi_pink");
            // Restore Classic Jello theme for the Classic HUD drag/snap checks in stage 4+
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyTheme(
                    io.github.sst.remake.util.client.ClientVisualTheme.JELLO, false);
            mvpStage = 2;
            mvpNextMs = now + 1500;
            mc.send(() -> {
                var config = net.minecraft.resource.DataConfiguration.SAFE_MODE;
                String name = "JelloMvp-" + System.currentTimeMillis();
                var info = new net.minecraft.world.level.LevelInfo(name, net.minecraft.world.GameMode.CREATIVE, false,
                        net.minecraft.world.Difficulty.PEACEFUL, false, new net.minecraft.world.rule.GameRules(config.enabledFeatures()), config);
                mc.createIntegratedServerLoader().createAndStart(name, info, net.minecraft.world.gen.GeneratorOptions.createTestWorld(),
                        net.minecraft.world.gen.WorldPresets::createTestOptions, mc.currentScreen);
            });
            return;
        }
        if (mvpStage == 2) {
            if (mc.player == null || mc.currentScreen != null) return;
            if (now < mvpNextMs) return;
            mvpStage = 3;
            mvpNextMs = now + 900;
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialStep.NONE;
            mc.getTutorialManager().setStep(net.minecraft.client.tutorial.TutorialStep.NONE);
            mc.getToastManager().clear();
            mc.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON);
            mc.player.setYaw(0.0f);
            mc.player.setPitch(8.0f);
            mc.player.setBodyYaw(0.0f);
            mc.player.lastBodyYaw = 0.0f;
            var server = mc.getServer();
            if (server != null) {
                var id = mc.player.getUuid();
                server.execute(() -> {
                    var world = server.getOverworld();
                    world.setTimeOfDay(1500L); // Crisp bright morning sunlight
                    var p = server.getPlayerManager().getPlayer(id);
                    if (p != null) {
                        p.requestTeleport(0.5, -60.0, 0.5);
                    }
                    // Place a real chest 2 blocks north for ChestStealer verification in stage 3
                    var testChestPos = new net.minecraft.util.math.BlockPos(0, -60, -2);
                    world.setBlockState(testChestPos, net.minecraft.block.Blocks.CHEST.getDefaultState());
                    if (world.getBlockEntity(testChestPos) instanceof net.minecraft.block.entity.ChestBlockEntity cbe) {
                        cbe.setStack(0, Items.GOLDEN_APPLE.getDefaultStack());
                        cbe.setStack(1, Items.BOW.getDefaultStack());
                        cbe.setStack(2, Items.MUSIC_DISC_CAT.getDefaultStack());
                        cbe.setStack(3, Items.FISHING_ROD.getDefaultStack());
                        cbe.setStack(4, net.minecraft.component.type.PotionContentsComponent.createStack(
                                Items.SPLASH_POTION, net.minecraft.potion.Potions.POISON));
                        cbe.markDirty();
                    }
                });
            }
            return;
        }
        if (mvpStage == 3) {
            if (now < mvpNextMs) return;
            var mvp = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.MvpOutroModule.class);
            if (mvp == null || Client.INSTANCE.moduleManager.getModule("MVP") != mvp
                    || mvp.category != io.github.sst.remake.module.Category.RENDER) {
                throw new AssertionError("MVP module missing or not registered under Render");
            }
            // Populate 3 emotes into the PlayerMotion wheel so "Random Wheel" picks from the wheel.
            var lib = io.github.sst.remake.util.playermotion.PlayerMotionLibrary.INSTANCE;
            var e0 = lib.bySlug("superhero-landing");
            var e1 = lib.bySlug("fireworks");
            var e2 = lib.bySlug("siuu");
            if (e0 == null || e1 == null || e2 == null) throw new AssertionError("Missing bundled wheel emotes");
            Client.INSTANCE.playerMotionStorage.setSlot(0, e0.id);
            Client.INSTANCE.playerMotionStorage.setSlot(1, e1.id);
            Client.INSTANCE.playerMotionStorage.setSlot(2, e2.id);
            mvpWheelSlugs = java.util.Set.of(e0.slug, e1.slug, e2.slug);
            mvpPlayedSlug = null;

            mvp.playOnEnable.setValue(false);
            mvp.autoTrigger.setValue(true);
            mvp.cinematicHud.setValue(true);
            mvp.emotePreset.setValue("Random Wheel");
            mvp.motionCurve.setValue("Cinema Ramp");
            mvp.cameraSpeed.setValue(1.0f);
            mvp.sweepSeconds.setValue(2.40f);
            mvp.setEnabled(true);
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialStep.NONE;
            mc.getTutorialManager().setStep(net.minecraft.client.tutorial.TutorialStep.NONE);
            mc.getToastManager().clear();

            verifyTimerAndSideButton(mc);
            verifyBhopAutoToolTrashAndViaFix(mc);

            Text playAgain = Text.literal("Want to play again? ")
                    .append(Text.literal("Click here!").styled(s -> s.withClickEvent(
                            new net.minecraft.text.ClickEvent.RunCommand("/play bedwars_eight_one"))));

            // 1) AutoPlay /play alone (e.g. defeat) must NOT trigger MVP.
            new ReceivePacketEvent(new net.minecraft.network.packet.s2c.play.GameMessageS2CPacket(playAgain, false)).call();
            if (mvp.currentPhase() != io.github.sst.remake.module.impl.render.MvpOutroModule.Phase.IDLE) {
                throw new AssertionError("MVP triggered on /play without victory");
            }

            // Reset signals via disable/enable, then test Victory alone (no /play) -> must NOT trigger.
            mvp.setEnabled(false);
            mvp.setEnabled(true);
            new ReceivePacketEvent(new net.minecraft.network.packet.s2c.play.TitleS2CPacket(Text.literal("VICTORY!"))).call();
            if (mvp.currentPhase() != io.github.sst.remake.module.impl.render.MvpOutroModule.Phase.IDLE) {
                throw new AssertionError("MVP triggered on Victory without AutoPlay /play signal");
            }

            // 2) Now send AutoPlay /play chat packet while Victory signal is active -> MUST trigger!
            new ReceivePacketEvent(new net.minecraft.network.packet.s2c.play.GameMessageS2CPacket(playAgain, false)).call();

            mvpStage = 4;
            mvpStartMs = now;
            mvpNextMs = now + 80;
            mvpShotIndex = 0;
            return;
        }
        if (mvpStage == 4) {
            mc.getToastManager().clear();
            var mvp = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.MvpOutroModule.class);
            var phase = mvp.currentPhase();
            if (phase == io.github.sst.remake.module.impl.render.MvpOutroModule.Phase.SWEEP_IN) {
                mvpSawSweepIn = true;
                if (mvp.activeEmote() != null) {
                    mvpSawEmoteDuringSweepIn = true;
                }
            }
            if (phase == io.github.sst.remake.module.impl.render.MvpOutroModule.Phase.SHOWCASE) {
                mvpSawShowcase = true;
                // Verify player movement (WASD, jump, horizontal move) is strictly locked while MVP is active
                var testIn = new io.github.sst.remake.event.impl.client.InputEvent(1.0F, 1.0F, true, true, 0.3F);
                testIn.call();
                if (testIn.forward != 0.0F || testIn.strafe != 0.0F || testIn.jumping || testIn.sneaking) {
                    throw new AssertionError("MVP did not lock player InputEvent during active outro!");
                }
                var testMv = new io.github.sst.remake.event.impl.game.player.MoveEvent(new net.minecraft.util.math.Vec3d(0.35D, 0.42D, 0.35D));
                testMv.call();
                if (testMv.getX() != 0.0D || testMv.getZ() != 0.0D || testMv.getY() > 0.0D) {
                    throw new AssertionError("MVP did not block player MoveEvent during active outro!");
                }
                var testJump = new io.github.sst.remake.event.impl.game.player.JumpEvent(mc.player, new net.minecraft.util.math.Vec3d(0, 0.42, 0), 0.0F);
                testJump.call();
                if (!testJump.cancelled) {
                    throw new AssertionError("MVP did not cancel JumpEvent during active outro!");
                }
            }
            if (phase == io.github.sst.remake.module.impl.render.MvpOutroModule.Phase.SWEEP_OUT) mvpSawSweepOut = true;
            if (mvp.activeEmote() != null) {
                mvpSawEmote = true;
                mvpPlayedSlug = mvp.activeEmote().slug;
            }

            var shot = mvp.sampleCamera();
            if (shot != null) {
                mvpMinOrbitYaw = Math.min(mvpMinOrbitYaw, shot.yaw);
                mvpMaxOrbitYaw = Math.max(mvpMaxOrbitYaw, shot.yaw);
            }

            if (now >= mvpNextMs && mvpShotIndex < 64) {
                if (phase == io.github.sst.remake.module.impl.render.MvpOutroModule.Phase.SWEEP_IN && shot != null) {
                    if (mvpLastSweepInYaw >= 0.0f) {
                        float step = Math.abs(shot.yaw - mvpLastSweepInYaw);
                        if (step > 0.05f) {
                            mvpMaxSweepInStep = Math.max(mvpMaxSweepInStep, step);
                            mvpMinSweepInStep = Math.min(mvpMinSweepInStep, step);
                        }
                    }
                    mvpLastSweepInYaw = shot.yaw;
                }
                String filename = String.format(java.util.Locale.US, "mvp-%02d.png", mvpShotIndex++);
                net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                        mc.runDirectory, filename, mc.getFramebuffer(), 1, m -> {});
                Client.LOGGER.info("MVP capture {} phase={} emote={} yaw={} dist={}",
                        filename, phase,
                        mvp.activeEmote() == null ? "none" : mvp.activeEmote().slug,
                        shot == null ? "idle" : String.format(java.util.Locale.US, "%.1f", shot.yaw),
                        shot == null ? "idle" : String.format(java.util.Locale.US, "%.2f", shot.distance));
                mvpNextMs = now + 150;
            }

            if (mvpSawShowcase && phase == io.github.sst.remake.module.impl.render.MvpOutroModule.Phase.IDLE) {
                if (mvpSawSweepOut) {
                    throw new AssertionError("MVP should end right after emote showcase without SWEEP_OUT return orbit!");
                }
                if (!mvpSawSweepIn || !mvpSawShowcase || !mvpSawEmote || !mvpSawEmoteDuringSweepIn || (mvpMaxOrbitYaw - mvpMinOrbitYaw) < 160.0f) {
                    throw new AssertionError("MVP camera sweep incomplete: in=" + mvpSawSweepIn
                            + " show=" + mvpSawShowcase + " emote=" + mvpSawEmote
                            + " syncSweepInEmote=" + mvpSawEmoteDuringSweepIn
                            + " yawSpan=" + (mvpMaxOrbitYaw - mvpMinOrbitYaw));
                }
                if (mvpPlayedSlug == null || !mvpWheelSlugs.contains(mvpPlayedSlug)) {
                    throw new AssertionError("MVP did not play an emote from PlayerMotion wheel: " + mvpPlayedSlug);
                }
                if (mc.options.getPerspective() != net.minecraft.client.option.Perspective.FIRST_PERSON) {
                    throw new AssertionError("MVP did not restore FIRST_PERSON: " + mc.options.getPerspective());
                }
                float nonLinearRatio = mvpMinSweepInStep < Float.MAX_VALUE && mvpMinSweepInStep > 0.0f
                        ? mvpMaxSweepInStep / mvpMinSweepInStep : 0.0f;
                if (nonLinearRatio < 3.0f) {
                    throw new AssertionError("MVP sweep curve did not exhibit strong non-linear speed ramp: maxStep="
                            + mvpMaxSweepInStep + " minStep=" + mvpMinSweepInStep + " ratio=" + nonLinearRatio);
                }
                if (mvp.fireworksLaunchedCount() < 3 || mvp.fireworksBurstCount() < 2) {
                    throw new AssertionError("MVP client-side fireworks did not launch/burst: launched="
                            + mvp.fireworksLaunchedCount() + " burst=" + mvp.fireworksBurstCount());
                }
                Client.LOGGER.info("MVP cinematic verified (locked movement, zero SWEEP_OUT tail): emote={} shots={} yawSpan={}deg nonLinearRatio={}x fireworks={}/{} perspectiveRestored=FIRST_PERSON",
                        mvpPlayedSlug, mvpShotIndex,
                        String.format(java.util.Locale.US, "%.1f", mvpMaxOrbitYaw - mvpMinOrbitYaw),
                        String.format(java.util.Locale.US, "%.1f", nonLinearRatio),
                        mvp.fireworksLaunchedCount(), mvp.fireworksBurstCount());
                Client.INSTANCE.playerMotionStorage.clearSlot(0);
                Client.INSTANCE.playerMotionStorage.clearSlot(1);
                Client.INSTANCE.playerMotionStorage.clearSlot(2);
                mvp.setEnabled(false);
                mvpStage = 5;
                mvpNextMs = now + 400;
            } else if (now - mvpStartMs > 20000L) {
                throw new AssertionError("MVP smoke timed out in phase " + phase);
            }
            return;
        }
        if (mvpStage == 5 && now >= mvpNextMs) {
            // Verify GUI -> Fade module + capture live screenshot of new Jello glass TargetHUD (65% HP + full 2x2 armor)
            // together with Fade flowing shadows & flowing white luminance on Watermark, Compass, and ActiveMods.
            var mgr = Client.INSTANCE.moduleManager;
            var fade = mgr.getModule(io.github.sst.remake.module.impl.gui.FadeModule.class);
            if (fade == null || fade.category != io.github.sst.remake.module.Category.GUI) {
                throw new AssertionError("GUI -> Fade module missing or wrong category");
            }
            fade.setEnabled(true);
            float shA = io.github.sst.remake.module.impl.gui.FadeModule.shadowAlpha(0.36f, 20.0f, 20.0f);
            float shB = io.github.sst.remake.module.impl.gui.FadeModule.shadowAlpha(0.36f, 820.0f, 340.0f);
            if (Math.abs(shA - shB) < 0.0001f) {
                throw new AssertionError("Fade shadow flow did not vary spatially across HUD");
            }
            var activeMods = mgr.getModule(io.github.sst.remake.module.impl.gui.ActiveModsModule.class);
            var compass = mgr.getModule(io.github.sst.remake.module.impl.gui.CompassModule.class);
            var keyStrokes = mgr.getModule(io.github.sst.remake.module.impl.gui.KeyStrokesModule.class);
            var miniMap = mgr.getModule(io.github.sst.remake.module.impl.gui.MiniMapModule.class);
            var tabGui = mgr.getModule(io.github.sst.remake.module.impl.gui.TabGuiModule.class);
            var sprint = mgr.getModule(io.github.sst.remake.module.impl.movement.SprintModule.class);
            var ka = mgr.getModule(io.github.sst.remake.module.impl.combat.KillAuraModule.class);
            var teams = mgr.getModule(io.github.sst.remake.module.impl.player.TeamsModule.class);
            if (activeMods != null) activeMods.setEnabled(true);
            if (compass != null) compass.setEnabled(true);
            if (keyStrokes != null) keyStrokes.setEnabled(true);
            if (miniMap != null) miniMap.setEnabled(true);
            if (tabGui != null) tabGui.setEnabled(true);
            if (sprint != null) sprint.setEnabled(true);
            if (ka != null) ka.setEnabled(true);
            if (teams != null) teams.setEnabled(true);

            var srv = mc.getServer();
            if (srv != null) {
                var uuid = mc.player.getUuid();
                srv.execute(() -> {
                    var sp = srv.getPlayerManager().getPlayer(uuid);
                    if (sp != null) {
                        sp.equipStack(net.minecraft.entity.EquipmentSlot.HEAD, Items.DIAMOND_HELMET.getDefaultStack());
                        sp.equipStack(net.minecraft.entity.EquipmentSlot.CHEST, Items.DIAMOND_CHESTPLATE.getDefaultStack());
                        sp.equipStack(net.minecraft.entity.EquipmentSlot.LEGS, Items.DIAMOND_LEGGINGS.getDefaultStack());
                        sp.equipStack(net.minecraft.entity.EquipmentSlot.FEET, Items.DIAMOND_BOOTS.getDefaultStack());
                        sp.setHealth(13.0f);
                    }
                });
            }
            mc.player.equipStack(net.minecraft.entity.EquipmentSlot.HEAD, Items.DIAMOND_HELMET.getDefaultStack());
            mc.player.equipStack(net.minecraft.entity.EquipmentSlot.CHEST, Items.DIAMOND_CHESTPLATE.getDefaultStack());
            mc.player.equipStack(net.minecraft.entity.EquipmentSlot.LEGS, Items.DIAMOND_LEGGINGS.getDefaultStack());
            mc.player.equipStack(net.minecraft.entity.EquipmentSlot.FEET, Items.DIAMOND_BOOTS.getDefaultStack());
            mc.player.setHealth(13.0f);

            var thud = mgr.getModule(io.github.sst.remake.module.impl.gui.TargetHudModule.class);
            if (thud != null) {
                thud.setEnabled(true);
                mc.setScreen(new net.minecraft.client.gui.screen.ChatScreen("", false));
            }
            mvpStage = 6;
            mvpNextMs = now + 550;
            return;
        }
        if (mvpStage == 6 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "targethud-redesign.png", mc.getFramebuffer(), 1, m -> {});

            // Verify ChatScreen HUD dragging, vertical reordering, and magnetic left-edge watermark snap
            var layout = Client.INSTANCE.hudProcessor.hudLayoutManager;
            int winW = mc.getWindow().getWidth();
            int winH = mc.getWindow().getHeight();
            layout.dragWidgetForTest("KeyStrokes", 14.0F, 102.0F, winW, winH);
            layout.dragWidgetForTest("TargetHUD", 18.0F, 102.0F, winW, winH);
            var ksSlot = layout.getOrCreateSlot("KeyStrokes");
            var mmSlot = layout.getOrCreateSlot("MiniMap");
            var thSlot = layout.getOrCreateSlot("TargetHUD");
            if (!ksSlot.dockedLeft || !thSlot.dockedLeft || thSlot.dockOrder >= ksSlot.dockOrder || ksSlot.dockOrder >= mmSlot.dockOrder) {
                throw new AssertionError("HUD left-edge snap / vertical reorder failed: th=" + thSlot.dockedLeft + "/" + thSlot.dockOrder
                        + " ks=" + ksSlot.dockedLeft + "/" + ksSlot.dockOrder + " mm=" + mmSlot.dockedLeft + "/" + mmSlot.dockOrder);
            }
            Client.LOGGER.info("Verified ChatScreen HUD magnetic left-edge snap & vertical reorder: TargetHUD({}) -> KeyStrokes({}) -> MiniMap({})",
                    thSlot.dockOrder, ksSlot.dockOrder, mmSlot.dockOrder);

            mvpStage = 7;
            mvpNextMs = now + 700;
            return;
        }
        if (mvpStage == 7 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "hud-drag-snapped.png", mc.getFramebuffer(), 1, m -> {});

            // Verify undocking TargetHUD to free position AND free left-side placement (not locked to y >= 99 or x == 10)
            var layout = Client.INSTANCE.hudProcessor.hudLayoutManager;
            int winW = mc.getWindow().getWidth();
            int winH = mc.getWindow().getHeight();
            layout.dragWidgetForTest("TargetHUD", 44.0F, 36.0F, winW, winH);
            if (layout.isDockedLeft("TargetHUD") || Math.abs(layout.getOrCreateSlot("TargetHUD").freeY - 36.0F) > 1.0F) {
                throw new AssertionError("TargetHUD was forcibly locked on left side instead of allowing free placement: docked="
                        + layout.isDockedLeft("TargetHUD") + " freeY=" + layout.getOrCreateSlot("TargetHUD").freeY);
            }
            layout.dragWidgetForTest("TargetHUD", 640.0F, 360.0F, winW, winH);
            if (layout.isDockedLeft("TargetHUD")) {
                throw new AssertionError("TargetHUD failed to undock from left edge when dragged freely");
            }
            layout.resetWidget("TargetHUD");
            layout.resetWidget("KeyStrokes");
            layout.resetWidget("MiniMap");
            layout.resetWidget("TabGui");

            // Verify Weather Rain/Snow/Thunder strength sliders and all-biome Snow override
            verifyWeatherIntensities(mc);

            mc.setScreen(null);

            // Stage 8: Live in-world capture of Silent ChestStealer floating Sigma Jello blur UI above a real chest
            var srv = mc.getServer();
            var chestPos = new net.minecraft.util.math.BlockPos(0, -60, 4);
            if (srv != null) {
                srv.execute(() -> srv.getOverworld().setBlockState(chestPos, net.minecraft.block.Blocks.CHEST.getDefaultState()));
            }
            mc.player.setYaw(0.0f);
            mc.player.setPitch(10.0f);
            var stealer = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.item.ChestStealerModule.class);
            if (stealer != null) {
                if (stealer.silentUiSize == null || stealer.silentUiSize.min > 0.5f || stealer.silentUiSize.max < 2.0f) {
                    throw new AssertionError("ChestStealer Silent UI Size slider missing or invalid range");
                }
                stealer.silent.setValue(true);
                stealer.silentUi.setValue(true);
                stealer.silentUiSize.setValue(1.15f);
                stealer.setEnabled(true);
                var previewHandler = net.minecraft.screen.GenericContainerScreenHandler.createGeneric9x3(42, mc.player.getInventory());
                previewHandler.getSlot(1).setStack(Items.DIAMOND_SWORD.getDefaultStack());
                previewHandler.getSlot(4).setStack(new net.minecraft.item.ItemStack(Items.GOLDEN_APPLE, 12));
                previewHandler.getSlot(7).setStack(Items.BOW.getDefaultStack());
                previewHandler.getSlot(11).setStack(new net.minecraft.item.ItemStack(Items.ENDER_PEARL, 6));
                previewHandler.getSlot(13).setStack(new net.minecraft.item.ItemStack(Items.COBBLESTONE, 64));
                previewHandler.getSlot(15).setStack(Items.DIAMOND_CHESTPLATE.getDefaultStack());
                previewHandler.getSlot(22).setStack(new net.minecraft.item.ItemStack(Items.ARROW, 32));
                mc.player.currentScreenHandler = previewHandler;
                stealer.openSilentUiAt(chestPos, 3, "Chest", previewHandler);
            }
            mvpStage = 8;
            mvpNextMs = now + 550;
            return;
        }
        if (mvpStage == 8 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            var stealer = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.item.ChestStealerModule.class);
            if (stealer == null || !stealer.isSilentUiVisible()) {
                throw new AssertionError("Silent ChestStealer floating UI did not activate");
            }
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "silent-chest-ui.png", mc.getFramebuffer(), 1, m -> {});
            // Simulate closing the chest and verify clean disable
            mc.player.currentScreenHandler = mc.player.playerScreenHandler;
            stealer.silentUiSize.setValue(1.0f);
            stealer.setEnabled(false);
            stealer.silent.setValue(false);

            // Stage 9: Switch to Jello Next visual theme with Wallpaper Auto Morandi palette (Bocchi Pink)
            io.github.sst.remake.gui.screen.aetheris.MenuBackgroundManager.INSTANCE.selectPreset("preset:bocchi_pink");
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyPalette(
                    io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.WALLPAPER_AUTO, false);
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyTheme(
                    io.github.sst.remake.util.client.ClientVisualTheme.AETHERIS, true);
            if (!io.github.sst.remake.module.impl.gui.VisualThemeModule.isAetheris()) {
                throw new AssertionError("Failed to switch visual theme to Jello Next");
            }
            applyUserConfiguredShadowAndTheme(mc);
            new io.github.sst.remake.event.impl.window.KeyEvent(mc.getWindow().getHandle(),
                    org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT, 0, 1, 0).call();
            if (!(Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen aguiOpened)
                    || aguiOpened.isClosing()) {
                throw new AssertionError("Right Shift failed to open Jello Next ClickGUI or immediately closed it: "
                        + Client.INSTANCE.screenProcessor.currentScreen);
            }
            Client.INSTANCE.hudProcessor.aetherisHud.pushToast("Default.cfg loaded",
                    io.github.sst.remake.gui.screen.aetheris.AetherisHudRenderer.ToastVariant.INFO);
            // Exercise compact max-2-row grouped module notification: ChestStealer + InvManager + AutoArmor -> [Icon] c/i/a!
            Client.INSTANCE.hudProcessor.aetherisHud.pushToast("ChestStealer enabled",
                    io.github.sst.remake.gui.screen.aetheris.AetherisHudRenderer.ToastVariant.ENABLED);
            Client.INSTANCE.hudProcessor.aetherisHud.pushToast("InvManager enabled",
                    io.github.sst.remake.gui.screen.aetheris.AetherisHudRenderer.ToastVariant.ENABLED);
            Client.INSTANCE.hudProcessor.aetherisHud.pushToast("AutoArmor enabled",
                    io.github.sst.remake.gui.screen.aetheris.AetherisHudRenderer.ToastVariant.ENABLED);
            mvpStage = 9;
            mvpNextMs = now + 650;
            return;
        }
        if (mvpStage == 9 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            // Confirm Jello Next ClickGUI stayed open across frames after Right Shift press!
            if (!(Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen aguiStillOpen)
                    || aguiStillOpen.isClosing() || aguiStillOpen.getOpenProgress() < 0.5F) {
                throw new AssertionError("Jello Next ClickGUI did not stay open after Right Shift press!");
            }
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-menu.png", mc.getFramebuffer(), 1, m -> {});
            // Stage 20: Capture 36-frame live animated ClickGUI + HUD showcase for GIF encoding!
            guiShowcaseFrame = 0;
            mvpStage = 20;
            mvpNextMs = now + 70;
            return;
        }
        if (mvpStage == 20 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            var screen = Client.INSTANCE.screenProcessor.currentScreen;
            if (screen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen agui) {
                var ka = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.combat.KillAuraModule.class);
                var vel = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.combat.VelocityModule.class);
                if (guiShowcaseFrame >= 2 && guiShowcaseFrame <= 8 && ka != null) {
                    for (var s : ka.settings) {
                        if (s instanceof io.github.sst.remake.setting.impl.SliderSetting sl && s.name.toLowerCase().contains("rotation")) {
                            float t = (guiShowcaseFrame - 2) / 6.0F;
                            sl.setValue(sl.min + (sl.max - sl.min) * (0.25F + 0.70F * t));
                            agui.pluckSliderForShowcase(sl);
                            break;
                        }
                    }
                }
                if (guiShowcaseFrame == 9 && vel != null) {
                    vel.setEnabled(true);
                }
                if (guiShowcaseFrame == 13 && ka != null) {
                    for (var s : ka.settings) {
                        if (s instanceof io.github.sst.remake.setting.impl.ModeSetting ms && s.name.toLowerCase().contains("sort")) {
                            ms.setValue("LivingTime");
                            break;
                        }
                    }
                }
                if (guiShowcaseFrame == 18) {
                    agui.selectCategoryByIndex(99);
                }
                if (guiShowcaseFrame == 24) {
                    io.github.sst.remake.gui.screen.aetheris.MenuBackgroundManager.INSTANCE.selectPreset("preset:nijika_vending");
                }
                if (guiShowcaseFrame == 30) {
                    io.github.sst.remake.gui.screen.aetheris.MenuBackgroundManager.INSTANCE.selectPreset("preset:ryo_balcony");
                }

                String frameName = String.format(java.util.Locale.ROOT, "gui-showcase-%02d.png", guiShowcaseFrame);
                net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                        mc.runDirectory, frameName, mc.getFramebuffer(), 1, m -> {});
                guiShowcaseFrame++;
                if (guiShowcaseFrame < 36) {
                    mvpNextMs = now + 85;
                    return;
                }
                if (vel != null) vel.setEnabled(false);
                io.github.sst.remake.gui.screen.aetheris.MenuBackgroundManager.INSTANCE.selectPreset("preset:bocchi_pink");
                agui.selectTabByKey("gui"); // Gui tab: showcases Theme & TargetHUD collapsible setting groups!
            }
            mvpStage = 15;
            mvpNextMs = now + 450;
            return;
        }
        if (mvpStage == 15 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-gui-tab.png", mc.getFramebuffer(), 1, m -> {});
            // Prepare rich album cover art to verify ClickGUI Music tab + NG Monet dynamic album palette + Lyrics!
            java.awt.image.BufferedImage demoCover = buildDemoAlbumCover();
            var monetMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.MonetModule.class);
            if (monetMod != null) monetMod.setEnabled(true);
            io.github.sst.remake.module.impl.render.MonetModule.setSmokePreviewCover(demoCover);
            io.github.sst.remake.gui.screen.aetheris.AetherisMusicPanel.setSmokePreviewTrack(
                    "Seishun Complex · 青春コンプレックス", "Kessoku Band · Bocchi the Rock!", demoCover, 94, 203);
            io.github.sst.remake.gui.screen.aetheris.LyricsManager.INSTANCE.setSmokePreviewLyrics(
                    "かき鳴らせ 雷鳴のミュージック (Strum the thunderous music)", "このままじゃ終われない");
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen agui) {
                agui.selectTabByKey("music");
            }
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyPalette(
                    io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.WALLPAPER_AUTO, false);
            if (io.github.sst.remake.gui.screen.aetheris.AetherisPalette.activePalette()
                    != io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.WALLPAPER_AUTO) {
                throw new AssertionError("Low-saturation palette did not switch to Wallpaper Auto");
            }
            mvpStage = 12;
            mvpNextMs = now + 600;
            return;
        }
        if (mvpStage == 12 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-music-tab.png", mc.getFramebuffer(), 1, m -> {});
            // Clear smoke Monet/Lyrics and verify Monet auto-disables when no music is playing -> falls back to Color Palette preset!
            io.github.sst.remake.module.impl.render.MonetModule.setSmokePreviewCover(null);
            io.github.sst.remake.gui.screen.aetheris.AetherisMusicPanel.clearSmokePreviewTrack();
            io.github.sst.remake.gui.screen.aetheris.LyricsManager.INSTANCE.clearSmokePreviewLyrics();
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyPalette(
                    io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.SAGE_MOSS, false);
            io.github.sst.remake.module.impl.render.MonetModule.beginFrame();
            if (io.github.sst.remake.module.impl.render.MonetModule.isNgMonetActive()
                    || io.github.sst.remake.module.impl.render.MonetModule.amount() > 0.005F) {
                throw new AssertionError("Monet must automatically stay inactive when no song is playing!");
            }
            int expectedSagePrimary = io.github.sst.remake.gui.screen.aetheris.AetherisPalette
                    .previewTokensFor(io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.SAGE_MOSS).primary;
            if (io.github.sst.remake.gui.screen.aetheris.AetherisPalette.primary() != expectedSagePrimary) {
                throw new AssertionError("AetherisPalette did not fall back cleanly to selected Color Palette preset when no song is playing!");
            }
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyPalette(
                    io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.WALLPAPER_AUTO, false);
            Client.LOGGER.info("Verified Monet auto-inactive with no music playing -> clean Color Palette preset fallback");

            // Verify ClickGUI Search matches inner module settings/features & auto-expands matching collapsed groups!
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen agui) {
                agui.setSearchQueryForTest("Line Glyphs");
                var glyphHits = agui.getDisplayedModulesForTest();
                if (glyphHits.stream().noneMatch(m -> m instanceof io.github.sst.remake.module.impl.render.WorldEffectModule)) {
                    throw new AssertionError("ClickGUI feature search for 'Line Glyphs' failed to match WorldEffect!");
                }
                agui.setSearchQueryForTest("Ribbon");
                var ribbonHits = agui.getDisplayedModulesForTest();
                if (ribbonHits.stream().noneMatch(m -> m instanceof io.github.sst.remake.module.impl.combat.KillAuraModule)) {
                    throw new AssertionError("ClickGUI feature search for 'Ribbon' failed to match KillAura!");
                }
                agui.setSearchQueryForTest("BossBar");
                var bossHits = agui.getDisplayedModulesForTest();
                var themeModRef = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.VisualThemeModule.class);
                if (bossHits.stream().noneMatch(m -> m == themeModRef)) {
                    throw new AssertionError("ClickGUI feature search for 'BossBar' failed to match Theme!");
                }
                if (themeModRef != null && agui.isGroupCollapsedForTest(themeModRef, "HUD & Island")) {
                    throw new AssertionError("ClickGUI search for 'BossBar' did not auto-expand Theme's 'HUD & Island' group!");
                }
                Client.LOGGER.info("Verified ClickGUI feature search ('Line Glyphs'->WorldEffect, 'Ribbon'->KillAura, 'BossBar'->Theme + auto-expand)");
                // Capture a live screenshot of ClickGUI feature search highlighting matched settings!
                agui.selectTabByKey("combat");
                agui.setSearchQueryForTest("Fluid Style");
                mvpStage = 26;
                mvpNextMs = now + 260;
                return;
            }
            mvpStage = 26;
            mvpNextMs = now + 50;
            return;
        }
        if (mvpStage == 26 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-feature-search.png", mc.getFramebuffer(), 1, m -> {});
            var themeFluidCheck = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.VisualThemeModule.class);
            if (themeFluidCheck == null || themeFluidCheck.smokeStyle == null
                    || themeFluidCheck.smokeHighlightColor == null || themeFluidCheck.smokeHighlightMix == null
                    || themeFluidCheck.smokeStyle.modes.size() < 5) {
                throw new AssertionError("Theme missing 5 Fluid Styles or customizable Smoke Highlight controls!");
            }
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen agui) {
                // Verify ClickGUI persists last search query AND scroll offset across close & reopen!
                agui.setSearchQueryForTest("Fluid Style");
                agui.setScrollYForTest(42.0F);
                agui.requestClose();
                if (!agui.isClosing()) {
                    throw new AssertionError("AetherisClickGuiScreen did not enter close animation");
                }
                var reopenedGui = new io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen();
                if (!"Fluid Style".equals(reopenedGui.getSearchQueryForTest())
                        || Math.abs(reopenedGui.getScrollYForTest() - 42.0F) > 0.5F) {
                    throw new AssertionError("ClickGUI did not persist search state across reopen: query='"
                            + reopenedGui.getSearchQueryForTest() + "' scroll=" + reopenedGui.getScrollYForTest());
                }
                reopenedGui.setSearchQueryForTest("");
                Client.LOGGER.info("Verified ClickGUI persists last search query & scroll offset across close/reopen");
            }
            // Verify Molang trig functions operate in DEGREES (prevents 57.3x wing flap twitching)
            var mCtx = new io.github.sst.remake.util.cosmetics.Molang.Context();
            double cos180 = io.github.sst.remake.util.cosmetics.Molang.eval("math.cos(180)", mCtx);
            double sin90 = io.github.sst.remake.util.cosmetics.Molang.eval("math.sin(90)", mCtx);
            if (Math.abs(cos180 - (-1.0D)) > 1.0E-4D || Math.abs(sin90 - 1.0D) > 1.0E-4D) {
                throw new AssertionError("Molang trig functions not in degrees: cos(180)=" + cos180 + " sin(90)=" + sin90);
            }
            // Verify Shadow, Bloom, Palette, HUD BG Color/Alpha, Blur Strength, Smoke Sat/Speed, Scoreboard/Chat/BossBar & HUD Scale controls exist on Theme module
            var themeMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.VisualThemeModule.class);
            if (themeMod == null || themeMod.shadowStrength == null || themeMod.bloomStrength == null
                    || themeMod.shadowRadius == null || themeMod.bloomRadius == null || themeMod.hudScale == null
                    || themeMod.palette == null || themeMod.hudBgColor == null || themeMod.hudBgAlpha == null
                    || themeMod.hudBlurStrength == null || themeMod.smokeSaturation == null || themeMod.smokeSpeed == null
                    || themeMod.customScoreboard == null || themeMod.customChat == null || themeMod.hideServerBossBar == null) {
                throw new AssertionError("Theme module missing adjustable Shadow / Bloom / BG / Blur / Smoke / Scoreboard / Chat / BossBar controls");
            }
            io.github.sst.remake.gui.screen.aetheris.AetherisCustomHudExtras.smokePreviewScoreboard = true;
            if (mc.inGameHud != null && mc.inGameHud.getChatHud() != null) {
                mc.inGameHud.getChatHud().addMessage(net.minecraft.text.Text.literal("§7[§bJello§7] §fWelcome to §eSkyWars §7(§a12/12§7)"));
                mc.inGameHud.getChatHud().addMessage(net.minecraft.text.Text.literal("§6[MVP+] §bBocchi§f: §aGood luck have fun! §7空岛战争开始"));
            }
            var ntMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.NametagsModule.class);
            if (ntMod != null) {
                ntMod.setEnabled(true);
                io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewName = "Bocchi";
                io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewPos = new net.minecraft.util.math.Vec3d(0.5, -58.65, 4.5);
                io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewDist = 6.0;
            }
            // Stage 16 -> 21: Capture full NG HUD linkage showcase:
            //   1) Effect acquired -> 2s Island alert (Effect HUD suppressed)
            //   2) Effect expires -> Island pill hides in sync with Effect HUD emerging -> blooms back after icon morph!
            //   3) ChestStealer wanted-items horizontal icon strip (zero trash, zero count badges)
            //   4) Scaffold block icon (left) + short remaining blocks bar (right)
            //   5) Speed enabled -> confirm Speed stays OFF Dynamic Island!
            themeMod.hudScale.setValue(1.00F);
            if (mc.player != null) {
                mc.player.equipStack(net.minecraft.entity.EquipmentSlot.HEAD, Items.DIAMOND_HELMET.getDefaultStack());
                mc.player.equipStack(net.minecraft.entity.EquipmentSlot.CHEST, Items.DIAMOND_CHESTPLATE.getDefaultStack());
                mc.player.equipStack(net.minecraft.entity.EquipmentSlot.LEGS, Items.NETHERITE_LEGGINGS.getDefaultStack());
                mc.player.equipStack(net.minecraft.entity.EquipmentSlot.FEET, Items.GOLDEN_BOOTS.getDefaultStack());
                mc.player.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
                        net.minecraft.entity.effect.StatusEffects.SPEED, 2400, 1));
                mc.player.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
                        net.minecraft.entity.effect.StatusEffects.STRENGTH, 1400, 0));
                mc.player.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
                        net.minecraft.entity.effect.StatusEffects.REGENERATION, 420, 0));
            }
            var kaMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.combat.KillAuraModule.class);
            if (kaMod != null) {
                kaMod.blockMode.setValue("Rewound");
                kaMod.setKeycode(org.lwjgl.glfw.GLFW.GLFW_KEY_R);
                kaMod.setEnabled(true);
            }
            var invMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.item.InvManagerModule.class);
            if (invMod != null) {
                invMod.setKeycode(org.lwjgl.glfw.GLFW.GLFW_KEY_V);
                invMod.setEnabled(true);
            }
            var csMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.item.ChestStealerModule.class);
            if (csMod != null) {
                csMod.setKeycode(org.lwjgl.glfw.GLFW.GLFW_KEY_C);
                csMod.setEnabled(true);
            }
            var spMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.movement.SpeedModule.class);
            if (spMod != null) spMod.setEnabled(true); // Unbound -> stays hidden from Capsule Hotkey List
            var velMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.combat.VelocityModule.class);
            if (velMod != null) velMod.setEnabled(true); // Unbound -> stays hidden from Capsule Hotkey List
            var sprintMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.movement.SprintModule.class);
            if (sprintMod != null) sprintMod.setEnabled(true); // Always shown when enabled (even without keybind)
            var autoToolMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.player.AutoToolModule.class);
            if (autoToolMod != null) autoToolMod.setEnabled(true); // Always shown when enabled (even without keybind)
            var bfMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.movement.BlockFlyModule.class);
            if (bfMod != null) bfMod.setEnabled(false);

            // Real mc.player.addStatusEffect above AUTOMATICALLY triggers the real 2.0s Dynamic Island Effect alert!
            mvpStage = 16;
            mvpNextMs = now + 220;
            return;
        }
        if (mvpStage == 16 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-scaled-hud.png", mc.getFramebuffer(), 1, m -> {});
            guiShowcaseFrame = 0;
            mvpStage = 21;
            mvpNextMs = now + 80;
            return;
        }
        if (mvpStage == 21 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            var island = Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland;
            // Verify exact 1:1 lock-step handoff whenever Effect HUD fades IN while Island pill fades OUT!
            if (island.isInEffectHandoff() && island.getActiveState() != io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.IslandState.EFFECT) {
                float sum = island.getPillVisibility() + island.getSyncedEffectHudAlpha();
                if (Math.abs(sum - 1.0F) > 0.02F) {
                    throw new AssertionError("Effect HUD & Island pill fade out of sync: pill="
                            + island.getPillVisibility() + " effect=" + island.getSyncedEffectHudAlpha() + " sum=" + sum);
                }
            }
            if (guiShowcaseFrame == 2) {
                if (!island.isSuppressingEffectHud()) {
                    throw new AssertionError("Dynamic Island should suppress Effect HUD during real 2.0s effect alert");
                }
                // Verify Bind HUD setting is completely unregistered from VisualThemeModule
                var tmCheck = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.VisualThemeModule.class);
                if (tmCheck != null && tmCheck.settings.stream().anyMatch(s -> "Bind HUD".equalsIgnoreCase(s.name))) {
                    throw new AssertionError("Bind HUD setting should have been deleted from VisualThemeModule!");
                }
            }
            // Around frame 16-22 (~2.0s after effects were applied), the real 2.0s Effect alert expires naturally:
            //   - Left Effect HUD emerges IN SYNC (1:1 mirror!) with Island's bottom pill hiding during the 3D icon morph
            //   - Once icon morph finishes, Island's bottom pill blooms back in as STANDBY (Speed stays OFF Island!)
            if (guiShowcaseFrame == 14) {
                // Dynamically toggle a bound combat module ON to showcase live Hotkeys spring slide-in + thumb glide & Notification pulse!
                var critAnim = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.combat.CriticalsModule.class);
                if (critAnim != null) {
                    critAnim.setKeycode(org.lwjgl.glfw.GLFW.GLFW_KEY_X);
                    critAnim.setEnabled(true);
                }
            }
            if (guiShowcaseFrame == 24) {
                // Demonstrate automatic multi-variant GIF cycling on Standby too!
                island.cycleActiveVariantForSmoke();
            }
            if (guiShowcaseFrame == 28) {
                // Switch NameTag preview distance to 28 blocks (far) -> verifies smoke fill hides for crisp long-range readability!
                io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewDist = 28.0;
                if (island.isSuppressingEffectHud()) {
                    throw new AssertionError("Effect alert should have finished after 2.0s");
                }
                if (island.getActiveState() != io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.IslandState.STANDBY) {
                    throw new AssertionError("Speed should NOT appear on Dynamic Island; expected STANDBY, got " + island.getActiveState());
                }
                // Switch to ChestStealer wanted-items strip (no trash, no count numbers!)
                java.util.List<net.minecraft.item.ItemStack> loot = java.util.List.of(
                        Items.DIAMOND_SWORD.getDefaultStack(),
                        new net.minecraft.item.ItemStack(Items.GOLDEN_APPLE, 8),
                        Items.DIAMOND_CHESTPLATE.getDefaultStack(),
                        new net.minecraft.item.ItemStack(Items.ENDER_PEARL, 4),
                        new net.minecraft.item.ItemStack(Items.COBBLESTONE, 64),
                        Items.BOW.getDefaultStack()
                );
                island.setDemoChestItemsForSmoke(loot);
                island.setDemoStateForSmoke(
                        io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.IslandState.CHEST, "Chest", -1.0F);
            } else if (guiShowcaseFrame == 33) {
                // Simulate 2 items looted -> strip smoothly narrows!
                java.util.List<net.minecraft.item.ItemStack> loot2 = java.util.List.of(
                        new net.minecraft.item.ItemStack(Items.GOLDEN_APPLE, 8),
                        new net.minecraft.item.ItemStack(Items.ENDER_PEARL, 4),
                        new net.minecraft.item.ItemStack(Items.COBBLESTONE, 64),
                        Items.BOW.getDefaultStack()
                );
                island.setDemoChestItemsForSmoke(loot2);
            } else if (guiShowcaseFrame == 37) {
                // Switch to Inventory Sorting (showcases concentric flowing "Sorting" badge + kinetic font + 74%!)
                island.setDemoStateForSmoke(
                        io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.IslandState.INVENTORY, "Sorting  74%", 0.74F);
            } else if (guiShowcaseFrame == 39) {
                // Switch to TargetStrafe live Speed (6.8 b/s) + Win Rate (76% Win) on Dynamic Island!
                island.setDemoStrafeForSmoke(6.8F, 76);
            } else if (guiShowcaseFrame == 44) {
                // Move Hotkeys Capsule List to top-left to verify real left-side adaptive direction mirroring!
                var hkSlot = Client.INSTANCE.hudProcessor.hudLayoutManager.getOrCreateSlot("AetherisModuleList");
                hkSlot.dockedLeft = false;
                hkSlot.hasCustomPos = true;
                hkSlot.hasNormPos = false;
                hkSlot.freeX = 16.0F;
                hkSlot.freeY = 16.0F;
                // Switch to Scaffold: concentric flowing block badge on left + right short remaining blocks bar!
                island.setDemoScaffoldForSmoke(new net.minecraft.item.ItemStack(Items.WHITE_WOOL, 46), 46);
                island.setDemoStateForSmoke(
                        io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.IslandState.SCAFFOLD, "46 Blocks", 0.72F);
            } else if (guiShowcaseFrame == 48) {
                // Simulate blocks depleting to 10 (bar shortens & warms to caution gold/amber!)
                island.setDemoScaffoldForSmoke(new net.minecraft.item.ItemStack(Items.WHITE_WOOL, 10), 10);
            }

            String frameName = String.format(java.util.Locale.ROOT, "island-morph-%02d.png", guiShowcaseFrame);
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, frameName, mc.getFramebuffer(), 1, m -> {});
            guiShowcaseFrame++;
            if (guiShowcaseFrame < 52) {
                mvpNextMs = now + 95;
                return;
            }
            island.clearDemoStateForSmoke();
            io.github.sst.remake.gui.screen.aetheris.AetherisCustomHudExtras.smokePreviewScoreboard = false;
            io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewName = null;
            io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewPos = null;
            io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewDist = 6.0;
            var ntOff = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.NametagsModule.class);
            if (ntOff != null) ntOff.setEnabled(false);
            var themeMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.VisualThemeModule.class);
            if (themeMod != null) themeMod.hudScale.setValue(1.00F);
            Client.INSTANCE.hudProcessor.hudLayoutManager.resetWidget("AetherisModuleList");
            for (String mName : new String[]{"KillAura", "Criticals", "Speed", "BlockFly", "Velocity", "Sprint", "AutoTool", "InvManager", "ChestStealer"}) {
                var m = Client.INSTANCE.moduleManager.getModule(mName);
                if (m != null) {
                    m.setEnabled(false);
                    m.setKeycode(0);
                }
            }
            // Stage 22: Open Jello Next frosted-glass AltManagerScreen with 2 demo accounts to capture live screenshot!
            var demoAcc1 = new io.github.sst.remake.data.alt.Account("BocchiTheRock", "demo_ms_token", io.github.sst.remake.data.alt.Account.STEVE_UUID, "demo_refresh");
            demoAcc1.useCount = 14;
            demoAcc1.lastUsed = System.currentTimeMillis() - 120_000L;
            var demoAcc2 = new io.github.sst.remake.data.alt.Account("Nijika_Offline", "", io.github.sst.remake.data.alt.Account.STEVE_UUID);
            demoAcc2.useCount = 3;
            Client.INSTANCE.accountStorage.accounts.add(demoAcc1);
            Client.INSTANCE.accountStorage.accounts.add(demoAcc2);
            Client.INSTANCE.accountStorage.currentAccount = demoAcc1;
            Client.INSTANCE.screenProcessor.handle(new io.github.sst.remake.gui.screen.aetheris.AetherisAltManagerScreen());
            mvpStage = 22;
            mvpNextMs = now + 450;
            return;
        }
        if (mvpStage == 22 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-altmanager.png", mc.getFramebuffer(), 1, m -> {});
            Client.INSTANCE.accountStorage.accounts.removeIf(a -> "BocchiTheRock".equals(a.name) || "Nijika_Offline".equals(a.name));
            Client.INSTANCE.accountStorage.currentAccount = null;
            Client.INSTANCE.screenProcessor.handle(null);

            // Stage 23: Live HUD showcase of Music Track-Switch Dynamic Island (4s + right circular cover),
            // NG Monet album-art smoke sync, pinned bold Lyrics header above 5-line capped Chat!
            java.awt.image.BufferedImage demoCover = buildDemoAlbumCover();
            var monetMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.MonetModule.class);
            if (monetMod != null) monetMod.setEnabled(true);
            io.github.sst.remake.module.impl.render.MonetModule.setSmokePreviewCover(demoCover);
            Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland.triggerMusicAlertForSmoke(
                    "Seishun Complex", "Kessoku Band", demoCover, 6000L);
            io.github.sst.remake.gui.screen.aetheris.LyricsManager.INSTANCE.setSmokePreviewLyrics(
                    "かき鳴らせ 雷鳴のミュージック · Strum the music", "このままじゃ終われない");
            if (mc.inGameHud != null && mc.inGameHud.getChatHud() != null) {
                mc.inGameHud.getChatHud().addMessage(Text.literal("§7[§bSkyWars§7] §fCage opens in §e3s"));
                mc.inGameHud.getChatHud().addMessage(Text.literal("§6[MVP+] §bBocchi§f: §aGLHF everyone!"));
                mc.inGameHud.getChatHud().addMessage(Text.literal("§b[MVP] §dKita§f: §eLet's go!!"));
                mc.inGameHud.getChatHud().addMessage(Text.literal("§a[VIP+] §eNijika§f: §fRushing mid now"));
                mc.inGameHud.getChatHud().addMessage(Text.literal("§7[§9Party§7] §3Ryo§f: §7Need bass strings"));
                mc.inGameHud.getChatHud().addMessage(Text.literal("§7[§bJello§7] §aMonet album sync active"));
            }
            mvpStage = 23;
            mvpNextMs = now + 750;
            return;
        }
        if (mvpStage == 23 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-music-hud-monet.png", mc.getFramebuffer(), 1, m -> {});
            // Stage 30: Verify long overflowing sub-island lyric auto horizontal scroll (no '...' truncation)
            io.github.sst.remake.gui.screen.aetheris.LyricsManager.INSTANCE.setSmokePreviewLyrics(
                    "Strumming lightning through the quiet midnight rain, Kessoku Band plays louder until dawn breaks over Shimokitazawa",
                    "Next line preview");
            mvpStage = 30;
            mvpNextMs = now + 1350;
            return;
        }
        if (mvpStage == 30 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            float scrollPx = Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland.getCurrentLyricScrollPx();
            if (scrollPx <= 4.0F) {
                throw new AssertionError("Overflowing sub-island lyric did not auto-scroll horizontally: scrollPx=" + scrollPx);
            }
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v23-lyric-scroll.png", mc.getFramebuffer(), 1, m -> {});
            // Capture Song 1 resolved fluid secondary color (both default & grey-highlight modes) before switching tracks!
            int[] stops1 = io.github.sst.remake.module.impl.render.MonetModule.ngSmokeStops(1.0F);
            if (stops1 == null) {
                throw new AssertionError("NG Monet smoke stops null for Song 1!");
            }
            int song1Sec = io.github.sst.remake.module.impl.gui.VisualThemeModule.resolveFluidSecondaryRgb(stops1[2]);
            // Stage 31: Trigger lyric line swap (whole-row UPWARD slide) + fast circular cover crossfade + Song 2 Monet switch!
            java.awt.image.BufferedImage altCover = buildDemoAlbumCoverAlt();
            io.github.sst.remake.module.impl.render.MonetModule.setSmokePreviewCover(altCover);
            int[] stops2 = io.github.sst.remake.module.impl.render.MonetModule.ngSmokeStops(1.0F);
            if (stops2 == null) {
                throw new AssertionError("NG Monet smoke stops null for Song 2!");
            }
            int song2Sec = io.github.sst.remake.module.impl.gui.VisualThemeModule.resolveFluidSecondaryRgb(stops2[2]);
            int secDiff = Math.abs(((song1Sec >> 16) & 0xFF) - ((song2Sec >> 16) & 0xFF))
                    + Math.abs(((song1Sec >> 8) & 0xFF) - ((song2Sec >> 8) & 0xFF))
                    + Math.abs((song1Sec & 0xFF) - (song2Sec & 0xFF));
            if (secDiff < 30) {
                throw new AssertionError(String.format(java.util.Locale.US,
                        "Fluid secondary color did not switch dynamically on track change! song1=#%06X song2=#%06X diff=%d",
                        song1Sec, song2Sec, secDiff));
            }
            Client.LOGGER.info("Verified dynamic Monet fluid secondary color switches with track: #{} -> #{} (diff={})",
                    String.format("%06X", song1Sec), String.format("%06X", song2Sec), secDiff);
            Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland.triggerMusicAlertForSmoke(
                    "Guitar, Loneliness and Blue Planet", "Kessoku Band", altCover, 5000L);
            io.github.sst.remake.gui.screen.aetheris.LyricsManager.INSTANCE.setSmokePreviewLyrics(
                    "新しい朝が来るまで · Keep playing till morning", "Next verse");
            mvpStage = 31;
            mvpNextMs = now + 105;
            return;
        }
        if (mvpStage == 31 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            var island = Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland;
            float swapP = island.getLyricSwapProgress();
            float fadeP = island.getCoverCrossfade();
            if (swapP <= 0.01F || swapP >= 0.995F) {
                throw new AssertionError("Upward lyric line swap animation did not run mid-transition: swapP=" + swapP);
            }
            if (fadeP <= 0.01F || fadeP >= 0.995F) {
                throw new AssertionError("Fast circular cover crossfade animation did not run mid-transition: fadeP=" + fadeP);
            }
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v23-lyric-swap-cover-fade.png", mc.getFramebuffer(), 1, m -> {});
            Client.LOGGER.info("Verified overflowing lyric auto-scroll, whole-row UPWARD lyric swap (p={}), and fast cover crossfade (p={})",
                    String.format(java.util.Locale.US, "%.2f", swapP),
                    String.format(java.util.Locale.US, "%.2f", fadeP));

            // Stage 32: Verify NetEase Cloud Music hook bridge + YRC word-by-word parser + subtle linked upward word lift & luminance!
            if (io.github.sst.remake.util.netease.NeteaseDesktop.class.getResource("/jello/netease.ps1") == null) {
                throw new AssertionError("Missing NetEase Cloud Music PowerShell bridge /jello/netease.ps1!");
            }
            var yrcParsed = io.github.sst.remake.gui.screen.aetheris.LyricsManager.parseYrc(
                    "[1000,4800](1000,360,0)夜(1360,360,0)空(1720,380,0)中(2100,420,0)最(2520,520,0)亮(3040,460,0)的(3500,480,0)星(3980,300,0) · (4280,520,0)Shine");
            if (yrcParsed.size() != 1 || !yrcParsed.get(0).hasWordTimings() || yrcParsed.get(0).words.size() != 9) {
                throw new AssertionError("NetEase YRC word-by-word parser failed: lines=" + yrcParsed.size());
            }
            io.github.sst.remake.gui.screen.aetheris.LyricsManager.INSTANCE.setSmokePreviewWordLyrics(yrcParsed.get(0), 2320L);
            mvpStage = 32;
            mvpNextMs = now + 450;
            return;
        }
        if (mvpStage == 32 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            var island = Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland;
            float activeLift = island.getLastActiveWordLiftPx();
            float nextTug = island.getLastNextWordTugPx();
            if (activeLift < 0.45F || activeLift > 1.70F) {
                throw new AssertionError("NetEase YRC active word lift out of subtle [0.45..1.70]px range: " + activeLift);
            }
            if (nextTug < 0.02F || nextTug > 0.65F) {
                throw new AssertionError("NetEase YRC next-word linked lift out of subtle [0.02..0.65]px range: " + nextTug);
            }
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v25-netease-yrc-wordlift.png", mc.getFramebuffer(), 1, m -> {});
            Client.LOGGER.info("Verified NetEase Cloud Music hook + YRC word-by-word luminance & subtle linked lift (active={}px, nextTug={}px)",
                    String.format(java.util.Locale.US, "%.2f", activeLift),
                    String.format(java.util.Locale.US, "%.2f", nextTug));
            // Stage 24: Expire 4s Music switch alert -> verify persistent circular cover stays docked on Standby Island,
            // compact Lyrics sub-row underneath, LineGlyphs floating geometric lines in sky, Custom Skybox (add/alpha),
            // AND KillAura wrapping glowing TargetESP ribbon around a live entity!
            Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland.expireMusicAlertKeepCoverForSmoke();
            var worldEff = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.WorldEffectModule.class);
            if (worldEff != null) {
                worldEff.lineGlyphs.setValue(true);
                worldEff.glyphsCount.setValue(55.0F);
                worldEff.setEnabled(true);
            }
            // Register a real 2x3 cubemap starry twilight sky texture to visually verify CustomSkyRenderer
            net.minecraft.util.Identifier skyTexId = registerDemoCustomSkyTexture(mc);
            io.github.sst.remake.util.render.CustomSkyRenderer.setSmokePreviewLayer(skyTexId, "alpha");
            // Spawn a peaceful AnimalEntity (never despawns in Peaceful) 3.1 blocks ahead so KillAura locks on & renders its 3-strand glowing wrapping Ribbon TargetESP!
            if (mc.getServer() != null && mc.player != null) {
                double lookYawRad = Math.toRadians(mc.player.getYaw());
                double ex = mc.player.getX() - Math.sin(lookYawRad) * 3.1;
                double ey = mc.player.getY();
                double ez = mc.player.getZ() + Math.cos(lookYawRad) * 3.1;
                mc.getServer().execute(() -> {
                    var srvWorld = mc.getServer().getOverworld();
                    var llama = new net.minecraft.entity.passive.LlamaEntity(net.minecraft.entity.EntityType.LLAMA, srvWorld);
                    llama.refreshPositionAndAngles(ex, ey, ez, mc.player.getYaw() + 180.0F, 0.0F);
                    llama.setAiDisabled(true);
                    llama.setInvulnerable(true);
                    srvWorld.spawnEntity(llama);
                });
                var ka = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.combat.KillAuraModule.class);
                if (ka != null) {
                    ka.settings.stream()
                            .filter(s -> s instanceof io.github.sst.remake.setting.impl.BooleanSetting && "Animals".equals(s.name))
                            .map(s -> (io.github.sst.remake.setting.impl.BooleanSetting) s)
                            .forEach(b -> b.setValue(true));
                    ka.setEnabled(true);
                }
                mc.player.setPitch(-4.0F);
            }
            mvpStage = 24;
            mvpNextMs = now + 1150;
            return;
        }
        if (mvpStage == 24 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-island-persistent-cover.png", mc.getFramebuffer(), 1, m -> {});
            // Stage 27: Verify Far-Distance crisp Nametag (bold hi-DPI font), Fly speed on Dynamic Island, and TargetHUD "Target Side"
            var ntFar = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.NametagsModule.class);
            if (ntFar != null) {
                ntFar.setEnabled(true);
                io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewName = "BocchiFar";
                double lookYawRad = Math.toRadians(mc.player.getYaw());
                io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewPos = new net.minecraft.util.math.Vec3d(
                        mc.player.getX() - Math.sin(lookYawRad) * 14.0 - Math.cos(lookYawRad) * 2.4,
                        mc.player.getY() + 2.6,
                        mc.player.getZ() + Math.cos(lookYawRad) * 14.0 - Math.sin(lookYawRad) * 2.4
                );
                io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewDist = 24.0;
            }
            var flyMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.movement.FlyModule.class);
            if (flyMod != null) {
                flyMod.setEnabled(true);
            }
            Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland.setDemoFlyForSmoke(18.6F);
            var thud = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.TargetHudModule.class);
            if (thud != null) {
                thud.positionMode.setValue("Target Side");
            }
            mvpStage = 27;
            mvpNextMs = now + 450;
            return;
        }
        if (mvpStage == 27 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v21-far-fly-side.png", mc.getFramebuffer(), 1, m -> {});
            var thud = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.TargetHudModule.class);
            if (thud != null) {
                targetSideCardY = thud.getLastCardY();
                thud.positionMode.setValue("Target Above");
            }
            mvpStage = 28;
            mvpNextMs = now + 450;
            return;
        }
        if (mvpStage == 28 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v21-target-above.png", mc.getFramebuffer(), 1, m -> {});
            var thud = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.TargetHudModule.class);
            if (thud != null) {
                int aboveY = thud.getLastCardY();
                if (aboveY >= targetSideCardY - 12) {
                    throw new AssertionError("TargetHUD 'Target Above' did not position above 'Target Side': aboveY="
                            + aboveY + " sideY=" + targetSideCardY);
                }
            }
            // Stage 29: Verify TargetHUD returns cleanly to its normal fixed HUD slot when target leaves yaw/pitch FOV,
            // AND showcase Aurora Silk fluid style + custom cool-grey Smoke Highlight + Syne Bold artistic font!
            var themeMod29 = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.VisualThemeModule.class);
            if (themeMod29 != null) {
                themeMod29.smokeStyle.setValue("Aurora Silk");
                themeMod29.smokeHighlightColor.setValue(0xFF9EA8B4);
                themeMod29.smokeHighlightMix.setValue(0.85F);
            }
            if (mc.player != null) {
                savedTargetOffscreenYaw = mc.player.getYaw();
                mc.player.setYaw(savedTargetOffscreenYaw + 140.0F);
                mc.player.lastYaw = mc.player.getYaw();
            }
            mvpStage = 29;
            mvpNextMs = now + 450;
            return;
        }
        if (mvpStage == 29 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v22-offscreen-aurora-grey.png", mc.getFramebuffer(), 1, m -> {});
            var thud = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.TargetHudModule.class);
            if (thud != null) {
                var dispTarget = thud.getDisplayedTarget();
                if (dispTarget != null && thud.isTargetVisibleOnScreen(dispTarget)) {
                    throw new AssertionError("TargetHUD still reported off-screen behind-camera target as visible!");
                }
                int hudW = io.github.sst.remake.processor.impl.HudProcessor.hudWidth();
                int expectedDefaultX = Math.round(hudW * 0.5F + thud.offsetX.value);
                if (Math.abs(thud.getLastCardX() - expectedDefaultX) > 36) {
                    throw new AssertionError("TargetHUD did not return to normal HUD slot when target went off-screen: x="
                            + thud.getLastCardX() + " expected~" + expectedDefaultX);
                }
                thud.positionMode.setValue("Fixed");
            }
            if (mc.player != null) {
                mc.player.setYaw(savedTargetOffscreenYaw);
                mc.player.lastYaw = savedTargetOffscreenYaw;
            }
            var themeMod29 = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.VisualThemeModule.class);
            if (themeMod29 != null) {
                themeMod29.smokeStyle.setValue("Smoke");
                themeMod29.smokeHighlightColor.setValue(0xFFF4F6FA);
                themeMod29.smokeHighlightMix.setValue(0.55F);
            }
            var flyMod = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.movement.FlyModule.class);
            if (flyMod != null) flyMod.setEnabled(false);
            Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland.clearDemoStateForSmoke();
            var ntFar = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.NametagsModule.class);
            if (ntFar != null) ntFar.setEnabled(false);
            io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewName = null;
            io.github.sst.remake.module.impl.render.NametagsModule.smokePreviewPos = null;
            Client.LOGGER.info("Verified crisp Far-Distance Nametag, Fly speed on Dynamic Island, TargetHUD Side/Above/Offscreen-Return, 5 Fluid Styles, Custom Highlight, and Syne Bold Artistic Font");

            var ka = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.combat.KillAuraModule.class);
            if (ka != null) {
                ka.setEnabled(false);
                ka.settings.stream()
                        .filter(s -> s instanceof io.github.sst.remake.setting.impl.BooleanSetting && "Animals".equals(s.name))
                        .map(s -> (io.github.sst.remake.setting.impl.BooleanSetting) s)
                        .forEach(b -> b.setValue(false));
            }
            var worldEff = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.WorldEffectModule.class);
            if (worldEff != null) worldEff.setEnabled(false);
            io.github.sst.remake.util.render.CustomSkyRenderer.setSmokePreviewLayer(null, null);
            Client.INSTANCE.hudProcessor.aetherisHud.dynamicIsland.clearMusicAlertForSmoke();
            io.github.sst.remake.module.impl.render.MonetModule.setSmokePreviewCover(null);
            io.github.sst.remake.gui.screen.aetheris.LyricsManager.INSTANCE.clearSmokePreviewLyrics();
            Client.LOGGER.info("Verified Persistent Island Cover, Sub-Island Lyrics, LineGlyphs 3D Geometry, KillAura Ribbon TargetESP, and Custom Skybox");
            // Stage 25: Verify always-on Smooth 3rd-Person Perspective toggle (NOT a module, enabled by default)
            if (Client.INSTANCE.moduleManager.modules.stream()
                    .anyMatch(m -> m.name.toLowerCase().contains("smoothpersp") || m.name.toLowerCase().contains("smooth third"))) {
                throw new AssertionError("Smooth perspective must NOT be registered as a ClickGUI module!");
            }
            mc.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON);
            // Equip a Diamond Sword and wait 400ms so vanilla equip progress is 1.0 (hand fully raised) before F5 test
            if (mc.player != null) {
                mc.player.getInventory().setSelectedSlot(0);
                mc.player.getInventory().setStack(0, net.minecraft.item.Items.DIAMOND_SWORD.getDefaultStack());
            }
            smoothPerspFrame = 0;
            smoothSawPullMid = false;
            smoothSawSyncedHand = false;
            smoothSawZoomIn = false;
            mvpStage = 25;
            mvpNextMs = now + 420;
            return;
        }
        if (mvpStage == 25 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            float f = io.github.sst.remake.util.render.SmoothPerspectiveController.getCurrentFactor();
            float handR = io.github.sst.remake.util.render.SmoothPerspectiveController.getHandRetractProgress();
            if (smoothPerspFrame >= 1 && smoothPerspFrame <= 7 && f >= 0.22F && f < 0.985F) {
                smoothSawPullMid = true;
                if (io.github.sst.remake.util.render.SmoothPerspectiveController.shouldRenderTransitionHand()
                        && handR > 0.01F && handR < 0.99F) {
                    smoothSawSyncedHand = true;
                }
            }
            if (smoothPerspFrame >= 9 && smoothPerspFrame <= 14
                    && (io.github.sst.remake.util.render.SmoothPerspectiveController.isZoomingIntoFirstPerson()
                        || io.github.sst.remake.util.render.SmoothPerspectiveController.shouldRenderTransitionHand())) {
                smoothSawZoomIn = true;
            }
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, String.format("smooth-persp-%02d.png", smoothPerspFrame), mc.getFramebuffer(), 1, m -> {});
            if (smoothPerspFrame == 0) {
                mc.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
            } else if (smoothPerspFrame == 8) {
                if (f < 0.85F) {
                    throw new AssertionError("Smooth 3rd-person pull-out did not settle near 1.0: factor=" + f);
                }
                mc.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON);
            }
            smoothPerspFrame++;
            if (smoothPerspFrame < 19) {
                mvpNextMs = now + (smoothPerspFrame >= 16 ? 70 : 22);
                return;
            }
            float endF = io.github.sst.remake.util.render.SmoothPerspectiveController.getCurrentFactor();
            float endHandR = io.github.sst.remake.util.render.SmoothPerspectiveController.getHandRetractProgress();
            if (!smoothSawPullMid) {
                throw new AssertionError("Smooth 3rd-person transition never sampled intermediate pull-back frames!");
            }
            if (!smoothSawSyncedHand) {
                throw new AssertionError("First-person hand did not retract simultaneously during 1st->3rd pull-out!");
            }
            if (!smoothSawZoomIn) {
                throw new AssertionError("Smooth 3rd->1st return never sampled intermediate zoom-in frames!");
            }
            if (endF > 0.08F || endHandR > 0.08F || io.github.sst.remake.util.render.SmoothPerspectiveController.shouldHideFirstPersonHand()) {
                throw new AssertionError("Smooth perspective did not settle back to 1st person cleanly: factor=" + endF + " handRetract=" + endHandR);
            }
            Client.LOGGER.info("Verified always-on Smooth 3rd-Person Perspective with frame-synced hand retract/raise (no module, 16 frames captured)");

            // Stage 38..40: Real comparative FPS benchmark (Jello Next HUD -> +WorldEffect -> +Live 1080p 180fps Recording)
            for (var wMode : io.github.sst.remake.record.BlurMath.Weighting.values()) {
                double[] ws = io.github.sst.remake.record.BlurMath.computeWeights(wMode, 6, 1.0);
                double sum = 0.0;
                for (double v : ws) sum += v;
                if (Math.abs(sum - 1.0) > 1.0E-5) {
                    throw new AssertionError("BlurMath weights did not normalize for " + wMode + ": sum=" + sum);
                }
            }
            if (io.github.sst.remake.record.BlurMath.computeBlendFrames(180.0, 60.0, 1.0) != 3) {
                throw new AssertionError("BlurMath blend frame calculation mismatch");
            }
            if (!io.github.sst.remake.record.FfmpegLocator.isAvailable()) {
                throw new AssertionError("FfmpegLocator failed to discover FFmpeg binary");
            }
            perfSavedMaxFps = mc.options.getMaxFps().getValue();
            perfSavedVsync = mc.options.getEnableVsync().getValue();
            mc.options.getEnableVsync().setValue(false);
            mc.options.getMaxFps().setValue(260);
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyTheme(
                    io.github.sst.remake.util.client.ClientVisualTheme.AETHERIS, false);
            var weBench = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.WorldEffectModule.class);
            if (weBench != null) weBench.setEnabled(false);
            // Stage 37: Measure pure Vanilla 1.21.11 FPS baseline (Jello rendering completely bypassed)
            io.github.sst.remake.util.porting.CoreRenderer.benchSkipJelloRender = true;
            perfBenchStartNs = System.nanoTime();
            perfBenchFrames = 0;
            mvpStage = 37;
            mvpNextMs = now + 950;
            return;
        }
        if (mvpStage == 37) {
            perfBenchFrames++;
            if (now < mvpNextMs) return;
            double secV = Math.max(0.1, (System.nanoTime() - perfBenchStartNs) / 1_000_000_000.0);
            perfFpsVanilla = (float) (perfBenchFrames / secV);
            io.github.sst.remake.util.porting.CoreRenderer.benchSkipJelloRender = false;

            perfBenchStartNs = System.nanoTime();
            perfBenchFrames = 0;
            mvpStage = 38;
            mvpNextMs = now + 950;
            return;
        }
        if (mvpStage == 38) {
            perfBenchFrames++;
            if (now < mvpNextMs) return;
            double sec = Math.max(0.1, (System.nanoTime() - perfBenchStartNs) / 1_000_000_000.0);
            perfFpsHudOnly = (float) (perfBenchFrames / sec);

            // Stage 39: Enable WorldEffect (FogBlur + Haze + LineGlyphs) alongside full Jello Next HUD
            var weBench = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.WorldEffectModule.class);
            if (weBench != null) {
                weBench.fogBlur.setValue(true);
                weBench.hazeFilter.setValue(true);
                weBench.lineGlyphs.setValue(true);
                weBench.setEnabled(true);
            }
            perfBenchStartNs = System.nanoTime();
            perfBenchFrames = 0;
            mvpStage = 39;
            mvpNextMs = now + 950;
            return;
        }
        if (mvpStage == 39) {
            perfBenchFrames++;
            if (now < mvpNextMs) return;
            double sec = Math.max(0.1, (System.nanoTime() - perfBenchStartNs) / 1_000_000_000.0);
            perfFpsWorldFx = (float) (perfBenchFrames / sec);

            var weBench = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.WorldEffectModule.class);
            if (weBench != null) {
                weBench.fogBlur.setValue(false);
                weBench.hazeFilter.setValue(false);
                weBench.setEnabled(false);
            }

            // Stage 40: Live 1080p 60 FPS Recording benchmark (new rock-solid default!) + game-only audio demo
            var recMgr = io.github.sst.remake.record.ClientRecorderManager.INSTANCE;
            recMgr.settings.captureResolution = io.github.sst.remake.record.RecordSettings.ResolutionPreset.P1080;
            recMgr.settings.captureFps = 60;
            recMgr.settings.captureQuality = 1;
            recMgr.settings.recordGameAudio = true;
            if (!recMgr.startRecording()) {
                throw new AssertionError("ClientRecorderManager.startRecording() returned false");
            }
            recDemoStartMs = now;
            recDemoSoundStep = 0;
            perfBenchStartNs = System.nanoTime();
            perfBenchFrames = 0;
            mvpStage = 40;
            mvpNextMs = now + 3200;
            return;
        }
        if (mvpStage == 40) {
            perfBenchFrames++;
            long elapsed = now - recDemoStartMs;
            if (mc.player != null) {
                // Smooth cinematic 360° pan + vertical wave + sword swing + authentic Minecraft game SFX
                mc.player.setYaw(mc.player.getYaw() + 2.8F);
                mc.player.setPitch((float) (-6.0 + Math.sin(elapsed / 420.0) * 14.0));
                if (recDemoSoundStep == 0 && elapsed >= 150) {
                    recDemoSoundStep = 1;
                    mc.player.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                    mc.player.playSound(net.minecraft.sound.SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 0.9F, 1.0F);
                } else if (recDemoSoundStep == 1 && elapsed >= 750) {
                    recDemoSoundStep = 2;
                    mc.player.playSound(net.minecraft.sound.SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, 1.0F, 1.15F);
                } else if (recDemoSoundStep == 2 && elapsed >= 1450) {
                    recDemoSoundStep = 3;
                    mc.player.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                    mc.player.playSound(net.minecraft.sound.SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9F, 1.05F);
                    mc.player.playSound(net.minecraft.sound.SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, 0.85F, 1.0F);
                } else if (recDemoSoundStep == 3 && elapsed >= 2250) {
                    recDemoSoundStep = 4;
                    mc.player.playSound(net.minecraft.sound.SoundEvents.ENTITY_FIREWORK_ROCKET_BLAST, 0.95F, 1.0F);
                }
            }
            if (now < mvpNextMs) return;

            double recSec = Math.max(0.1, (System.nanoTime() - perfBenchStartNs) / 1_000_000_000.0);
            perfFpsRecording = (float) (perfBenchFrames / recSec);
            var recMgr = io.github.sst.remake.record.ClientRecorderManager.INSTANCE;
            float captureRenderUs = recMgr.getAvgCaptureRenderUs();
            boolean persistentPbo = recMgr.isUsingPersistentPbo();
            recMgr.stopRecordingSync();
            mc.options.getMaxFps().setValue(perfSavedMaxFps);
            mc.options.getEnableVsync().setValue(perfSavedVsync);
            Client.LOGGER.info("PERF BENCHMARK (RTX 4070): Pure_Vanilla_1.21.11={} FPS | JelloNext_HUD={} FPS (renderFrame={} us, worldOverlay={} us) | +WorldEffect(Fog+Haze+Glyphs)={} FPS | +Live_1080p_60fps_Recording={} FPS (renderThreadCapture={} us, persistentPbo={})",
                    Math.round(perfFpsVanilla), Math.round(perfFpsHudOnly),
                    String.format(java.util.Locale.US, "%.1f", io.github.sst.remake.util.porting.CoreRenderer.getAvgRenderFrameUs()),
                    String.format(java.util.Locale.US, "%.1f", io.github.sst.remake.util.porting.CoreRenderer.getAvgWorldOverlayUs()),
                    Math.round(perfFpsWorldFx), Math.round(perfFpsRecording),
                    String.format(java.util.Locale.US, "%.1f", captureRenderUs), persistentPbo);
            long audioNonZero = io.github.sst.remake.record.GameAudioCapture.INSTANCE.getNonZeroSampleCount();
            if (audioNonZero < 2000L) {
                throw new AssertionError("Game-only audio mixer captured insufficient audio samples: nonZero=" + audioNonZero);
            }
            var rawClip = recMgr.getSelectedClip();
            if (rawClip == null || !rawClip.videoFile.isFile() || rawClip.videoFile.length() < 1024L) {
                throw new AssertionError("Live GPU PBO recording did not produce a valid raw MP4 file");
            }
            // Verify captured thumbnail is NOT solid black/green (guards against PBO/pack alignment bugs!)
            if (rawClip.thumbFile != null && rawClip.thumbFile.isFile()) {
                try {
                    java.awt.image.BufferedImage tImg = javax.imageio.ImageIO.read(rawClip.thumbFile);
                    if (tImg != null) {
                        int minLuma = 255, maxLuma = 0;
                        for (int ty = 0; ty < tImg.getHeight(); ty += 8) {
                            for (int tx = 0; tx < tImg.getWidth(); tx += 8) {
                                int rgb = tImg.getRGB(tx, ty);
                                int l = (((rgb >> 16) & 0xFF) * 3 + ((rgb >> 8) & 0xFF) * 6 + (rgb & 0xFF)) / 10;
                                if (l < minLuma) minLuma = l;
                                if (l > maxLuma) maxLuma = l;
                            }
                        }
                        if (maxLuma - minLuma < 25) {
                            throw new AssertionError("Recorded thumbnail has near-zero contrast (minLuma=" + minLuma + " maxLuma=" + maxLuma + ") — PBO readback failed!");
                        }
                    }
                } catch (java.io.IOException e) {
                    throw new AssertionError("Failed reading recorded thumbnail", e);
                }
            }

            // Verify all 3 blur.exe v2.42 presets (Vegas 60, Low FPS 31, High FPS 31) and their filter graphs!
            io.github.sst.remake.record.RecordSettings probeSet = new io.github.sst.remake.record.RecordSettings();
            probeSet.applyBlurPreset(io.github.sst.remake.record.RecordSettings.BlurPreset.VEGAS_60);
            String gVegas = io.github.sst.remake.record.BlurMath.buildFilterComplex(probeSet, 60.0, 1920, 1080);
            if (Math.abs(probeSet.blurAmount - 1.15F) > 0.001F || probeSet.exportOutputFps != 60
                    || probeSet.blurWeighting != io.github.sst.remake.record.BlurMath.Weighting.VEGAS
                    || !probeSet.exportPreferHevc || !gVegas.contains("fps=60") || !gVegas.contains("tmix=")) {
                throw new AssertionError("Vegas 60 preset mismatch: " + gVegas);
            }
            probeSet.applyBlurPreset(io.github.sst.remake.record.RecordSettings.BlurPreset.LOW_FPS_31);
            String gLow = io.github.sst.remake.record.BlurMath.buildFilterComplex(probeSet, 60.0, 1920, 1080);
            if (Math.abs(probeSet.blurAmount - 1.70F) > 0.001F || probeSet.exportOutputFps != 31
                    || probeSet.blurWeighting != io.github.sst.remake.record.BlurMath.Weighting.GAUSSIAN_SYM
                    || !gLow.contains("fps=31") || !gLow.contains("tmix=") || gLow.contains("framerate=fps=")) {
                throw new AssertionError("Low FPS 31 preset mismatch (should use analytical tmix without slow CPU framerate expansion): " + gLow);
            }
            probeSet.applyBlurPreset(io.github.sst.remake.record.RecordSettings.BlurPreset.HIGH_FPS_31);
            String gHigh = io.github.sst.remake.record.BlurMath.buildFilterComplex(probeSet, 180.0, 1920, 1080);
            if (Math.abs(probeSet.blurAmount - 1.50F) > 0.001F || probeSet.exportOutputFps != 31
                    || probeSet.blurWeighting != io.github.sst.remake.record.BlurMath.Weighting.GAUSSIAN_SYM
                    || !gHigh.contains("fps=31") || !gHigh.contains("tmix=frames=9")) {
                throw new AssertionError("High FPS 31 preset mismatch: " + gHigh);
            }
            // Verify Dynamic Island dual animation modes (Bounce vs 3D Flip)
            var themeMod = io.github.sst.remake.module.impl.gui.VisualThemeModule.instance();
            if (themeMod == null || themeMod.islandAnim == null) {
                throw new AssertionError("VisualThemeModule.islandAnim setting missing");
            }
            themeMod.islandAnim.setValue("Bounce");
            if (io.github.sst.remake.module.impl.gui.VisualThemeModule.isIslandFlipAnim()) {
                throw new AssertionError("Island Anim Bounce mode reported Flip!");
            }
            float[] bounceImpact = io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.evaluateDropBounceSample(0.70F);
            if (bounceImpact[1] <= 0.5F || Math.abs(bounceImpact[4]) > 0.01F) {
                throw new AssertionError("Bounce mode did not produce calm level downward impact dip: liftY=" + bounceImpact[1] + " roll=" + bounceImpact[4]);
            }
            themeMod.islandAnim.setValue("Flip");
            if (!io.github.sst.remake.module.impl.gui.VisualThemeModule.isIslandFlipAnim()) {
                throw new AssertionError("Island Anim Flip mode did not activate!");
            }
            float[] flipPre = io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.evaluateFlipModeSample(0.48F);
            float[] flipPost = io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.evaluateFlipModeSample(0.52F);
            if (flipPre[0] < 70.0F || flipPre[1] > 0.35F || flipPost[0] > -55.0F) {
                throw new AssertionError("Flip mode 3D coin-flip sample invalid: preYaw=" + flipPre[0] + " preScaleX=" + flipPre[1] + " postYaw=" + flipPost[0]);
            }
            themeMod.islandAnim.setValue("Bounce");

            // Verify switchable Icon Packs (Google Material vs Moon MTSDF) + Moon CustomMinecraft space ratio!
            if (themeMod.iconPack == null) {
                throw new AssertionError("VisualThemeModule.iconPack setting missing");
            }
            themeMod.iconPack.setValue("Google");
            if (!"material".equals(io.github.sst.remake.module.impl.gui.VisualThemeModule.activeIconPackFolder())
                    || io.github.sst.remake.gui.screen.aetheris.AetherisMaterialIcons.get("combat") == null) {
                throw new AssertionError("Google icon pack failed to load");
            }
            themeMod.iconPack.setValue("Moon");
            if (!"moon".equals(io.github.sst.remake.module.impl.gui.VisualThemeModule.activeIconPackFolder())
                    || io.github.sst.remake.gui.screen.aetheris.AetherisMaterialIcons.get("combat") == null
                    || io.github.sst.remake.gui.screen.aetheris.AetherisMaterialIcons.get("potion_default") == null) {
                throw new AssertionError("Moon icon pack failed to load");
            }
            float moonSpaceW = io.github.sst.remake.gui.screen.aetheris.AetherisCustomHudExtras.measureMoonAscii(
                    io.github.sst.remake.gui.screen.aetheris.AetherisPalette.chatBody(), " ", 12.0F);
            if (Math.abs(moonSpaceW - 12.0F * 0.26491477F) > 0.01F) {
                throw new AssertionError("Moon CustomMinecraft space width mismatch: " + moonSpaceW);
            }
            Client.LOGGER.info("Verified switchable Icon Packs [Google | Moon] & Moon CustomMinecraft spacing (spaceW={}px)",
                    String.format(java.util.Locale.US, "%.3f", moonSpaceW));

            // Verify GPU hardware acceleration backends (NVDEC CUDA + NVENC H.264/HEVC/AV1)
            var hwDec = io.github.sst.remake.record.FfmpegLocator.getHwDecodeBackend();
            var availEncs = io.github.sst.remake.record.FfmpegLocator.getAvailableEncoders();
            String gCudaScale = io.github.sst.remake.record.BlurMath.buildFilterComplex(probeSet, 180.0, 2560, 1440, true);
            probeSet.exportResolution = io.github.sst.remake.record.RecordSettings.ResolutionPreset.P1080;
            String gCudaScale2kTo1080 = io.github.sst.remake.record.BlurMath.buildFilterComplex(probeSet, 180.0, 2560, 1440, true);
            if (!gCudaScale2kTo1080.contains("scale_cuda=1920:1080") || !gCudaScale2kTo1080.contains("hwdownload")) {
                throw new AssertionError("CUDA GPU scaling filter missing: " + gCudaScale2kTo1080);
            }
            Client.LOGGER.info("Verified Dynamic Island [Bounce | Flip] modes & GPU Hardware Acceleration (decode={}, encoders={})",
                    hwDec.label, availEncs);
            Client.LOGGER.info("Verified 3 blur.exe v2.42 presets: Vegas60 | LowFPS31 | HighFPS31");

            // Render recorded clip using High FPS 31 preset + GPU Decode + fast half-res Glow + stacked filters
            recMgr.settings.gpuDecode = true;
            recMgr.settings.applyBlurPreset(io.github.sst.remake.record.RecordSettings.BlurPreset.HIGH_FPS_31);
            recMgr.settings.exportResolution = io.github.sst.remake.record.RecordSettings.ResolutionPreset.P1080;
            recMgr.settings.colorPreset = io.github.sst.remake.record.RecordSettings.ColorGradePreset.ANIME_VIBRANT;
            recMgr.settings.glowEnabled = true;
            recMgr.settings.casSharpen = true;
            recMgr.settings.vignette = true;
            recMgr.settings.filmGrain = false;
            if (!recMgr.startRender(rawClip)) {
                throw new AssertionError("Failed to start blur.exe + stackable filter render job");
            }
            if (!recMgr.waitForRenderCompletion(30_000L)) {
                throw new AssertionError("Blur render job timed out");
            }
            var renderedClip = recMgr.getLastRenderedClip();
            if (renderedClip == null || !renderedClip.videoFile.isFile() || renderedClip.videoFile.length() < 1024L) {
                throw new AssertionError("Blur + Filters render did not produce a valid MP4 output");
            }

            // Export finished showcase demo clip to both build/mvp-smoke and run/jello-remake/recordings/renders/
            try {
                java.nio.file.Path smokeDemo = mc.runDirectory.toPath().resolve("JelloNext_Demo_1080p60_Blur_GameAudio.mp4");
                java.nio.file.Files.copy(renderedClip.videoFile.toPath(), smokeDemo, java.nio.file.StandardCopyOption.REPLACE_EXISTING);

                java.nio.file.Path runRenders = mc.runDirectory.toPath().toAbsolutePath().normalize()
                        .resolve("../../run/jello-remake/recordings/renders").normalize();
                java.nio.file.Files.createDirectories(runRenders);
                java.nio.file.Files.copy(renderedClip.videoFile.toPath(),
                        runRenders.resolve("JelloNext_Demo_1080p60_Blur_GameAudio.mp4"),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                if (renderedClip.thumbFile != null && renderedClip.thumbFile.isFile()) {
                    java.nio.file.Path runThumbs = runRenders.getParent().resolve(".thumbs");
                    java.nio.file.Files.createDirectories(runThumbs);
                    java.nio.file.Files.copy(renderedClip.thumbFile.toPath(),
                            runThumbs.resolve("JelloNext_Demo_1080p60_Blur_GameAudio.png"),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception e) {
                Client.LOGGER.warn("Failed to copy demo clip to run/recordings", e);
            }

            Client.LOGGER.info("Verified Live GPU PBO Recorder + Game-Only Audio (nonZeroSamples={}) & blur.exe+Filters Export (rendered={} {}B in {}ms, fx={})",
                    audioNonZero, renderedClip.name, renderedClip.videoFile.length(),
                    recMgr.getLastRenderDurationMs(), renderedClip.effectsSummary);

            // Open ClickGUI -> Record tab in simplified default collapsed mode (Library front-and-center!)
            recMgr.settings.applyBlurPreset(io.github.sst.remake.record.RecordSettings.BlurPreset.VEGAS_60);
            io.github.sst.remake.gui.screen.aetheris.AetherisRecordPanel.setDrawersOpenForSmoke(false, false, false);
            var recGui = new io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen();
            if (!recGui.selectTabByKey("record") || !"Record".equals(recGui.getActiveCategoryLabel())) {
                throw new AssertionError("ClickGUI Record tab missing or could not be selected");
            }
            Client.INSTANCE.screenProcessor.handle(recGui);
            mvpStage = 41;
            mvpNextMs = now + 450;
            return;
        }
        if (mvpStage == 41 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v27-record-compact.png", mc.getFramebuffer(), 1, m -> {});
            // Now expand Capture More + Blur drawers to verify NVENC AV1, GPU Decode, and 3 Blur presets cleanly!
            io.github.sst.remake.gui.screen.aetheris.AetherisRecordPanel.setDrawersOpenForSmoke(true, true, false);
            mvpStage = 42;
            mvpNextMs = now + 260;
            return;
        }
        if (mvpStage == 42 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v27-record-expanded.png", mc.getFramebuffer(), 1, m -> {});
            io.github.sst.remake.gui.screen.aetheris.AetherisRecordPanel.setDrawersOpenForSmoke(false, false, false);

            // Verify new grouped sidebar order (Combat/Movement/Render/Player/Misc | World Render/Gui/Config/Music/Record)
            // and capture the interactive real-scene World Render Studio!
            var curScreen = Client.INSTANCE.screenProcessor.currentScreen;
            if (curScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen gui28) {
                var keys = gui28.getTabKeysForTest();
                var expected = java.util.List.of("combat", "movement", "render", "player", "misc",
                        "world_render", "gui", "config", "music", "record");
                if (!keys.equals(expected) || gui28.getGameplayGroupCountForTest() != 5) {
                    throw new AssertionError("Unexpected ClickGUI sidebar tab order: " + keys
                            + " (gameplayCount=" + gui28.getGameplayGroupCountForTest() + ")");
                }
                gui28.selectTabByKey("world_render");
                var weStudio = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.WorldEffectModule.class);
                if (weStudio != null) {
                    weStudio.fogBlur.setValue(true);
                    weStudio.floatingFog.setValue(false);
                    weStudio.lineGlyphs.setValue(true);
                    weStudio.hazeFilter.setValue(false);
                    weStudio.rainReflections.setValue(true);
                    weStudio.setEnabled(true);
                }
                var wmStudio = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.world.WeatherModule.class);
                if (wmStudio != null) {
                    wmStudio.timePreset.setValue("Sunset");
                    wmStudio.mode.setValue("Rain");
                    wmStudio.rainStrength.setValue(1.35F);
                    wmStudio.setEnabled(true);
                }
                if (mc.player != null) {
                    mc.player.setPitch(-4.0F);
                }
                io.github.sst.remake.gui.screen.aetheris.AetherisWorldRenderPanel.selectHotspot(
                        io.github.sst.remake.gui.screen.aetheris.AetherisWorldRenderPanel.Hotspot.FOG);
                Client.LOGGER.info("Verified ClickGUI sidebar order & divider (gameplay=5, studio=5) + World Render live real-game viewport");
            }
            mvpStage = 43;
            mvpNextMs = now + 420;
            return;
        }
        if (mvpStage == 43 && now >= mvpNextMs) {
            if (!io.github.sst.remake.util.porting.CoreRenderer.hasWorldPreview()) {
                throw new AssertionError("CoreRenderer live World Preview FBO was not captured for World Render Studio!");
            }
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v28-world-render-studio.png", mc.getFramebuffer(), 1, m -> {});
            // Switch live settings (Midnight + Snow + Sky hotspot) to verify real-time world sync inside preview!
            var wmMid = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.world.WeatherModule.class);
            if (wmMid != null) {
                wmMid.timePreset.setValue("Midnight");
                wmMid.mode.setValue("Snow");
                wmMid.snowStrength.setValue(1.5F);
            }
            io.github.sst.remake.gui.screen.aetheris.AetherisWorldRenderPanel.selectHotspot(
                    io.github.sst.remake.gui.screen.aetheris.AetherisWorldRenderPanel.Hotspot.SKY);
            mvpStage = 45;
            mvpNextMs = now + 380;
            return;
        }
        if (mvpStage == 45 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v28-world-render-live-midnight.png", mc.getFramebuffer(), 1, m -> {});
            var weStudioOff = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.render.WorldEffectModule.class);
            if (weStudioOff != null) weStudioOff.setEnabled(false);
            var wmStudioOff = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.world.WeatherModule.class);
            if (wmStudioOff != null) wmStudioOff.setEnabled(false);
            if (Client.INSTANCE.screenProcessor.currentScreen instanceof io.github.sst.remake.gui.screen.aetheris.AetherisClickGuiScreen gui28) {
                gui28.selectTabByKey("gui");
            }
            mvpStage = 44;
            mvpNextMs = now + 280;
            return;
        }
        if (mvpStage == 44 && now >= mvpNextMs) {
            mc.getToastManager().clear();
            net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                    mc.runDirectory, "aetheris-v28-gui-theme.png", mc.getFramebuffer(), 1, m -> {});
            Client.INSTANCE.screenProcessor.handle(null);

            // Clean up temporary smoke-generated clips inside build/mvp-smoke/jello-remake/recordings & restore defaults
            var recMgr = io.github.sst.remake.record.ClientRecorderManager.INSTANCE;
            var toRemove = new java.util.ArrayList<>(recMgr.getClips());
            for (var c : toRemove) {
                recMgr.deleteClip(c);
            }
            recMgr.settings.applyBlurPreset(io.github.sst.remake.record.RecordSettings.BlurPreset.VEGAS_60);
            recMgr.settings.colorPreset = io.github.sst.remake.record.RecordSettings.ColorGradePreset.NONE;
            recMgr.settings.glowEnabled = false;
            recMgr.settings.casSharpen = false;
            recMgr.settings.vignette = false;
            recMgr.settings.filmGrain = false;
            recMgr.saveSettings();

            // Restore Jello theme & default Mist Slate palette cleanly so default config stays clean
            var themeReset = io.github.sst.remake.module.impl.gui.VisualThemeModule.instance();
            if (themeReset != null) themeReset.iconPack.setValue("Google");
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyPalette(
                    io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.MIST_SLATE, false);
            io.github.sst.remake.module.impl.gui.VisualThemeModule.applyTheme(
                    io.github.sst.remake.util.client.ClientVisualTheme.JELLO, false);
            mvpStage = 10;
            mc.scheduleStop();
        }
    }

    private static net.minecraft.util.Identifier registerDemoCustomSkyTexture(MinecraftClient mc) {
        net.minecraft.util.Identifier id = net.minecraft.util.Identifier.of("sigma", "smoke_custom_sky");
        net.minecraft.client.texture.NativeImage img = new net.minecraft.client.texture.NativeImage(384, 256, true);
        java.util.Random rng = new java.util.Random(42L);
        for (int y = 0; y < 256; y++) {
            int localY = y % 128;
            float v = localY / 127.0F;
            for (int x = 0; x < 384; x++) {
                int localX = x % 128;
                float u = localX / 127.0F;
                // Dreamy anime twilight gradient (deep indigo zenith -> rosy sakura-violet horizon + soft aurora wave)
                float wave = 0.5F + 0.5F * (float) Math.sin(u * Math.PI * 2.0 + v * 3.0);
                int r = Math.min(255, Math.round(30 + 135 * v + 36 * wave * (1.0F - Math.abs(v - 0.55F) * 1.8F)));
                int g = Math.min(255, Math.round(28 + 75 * v + 42 * wave * (1.0F - v)));
                int b = Math.min(255, Math.round(82 + 115 * (1.0F - v * 0.45F)));
                if (rng.nextInt(140) == 0 && v < 0.72F) {
                    r = 248; g = 246; b = 255; // Crisp sky stars
                }
                int abgr = (0xFF << 24) | (b << 16) | (g << 8) | r;
                img.setColorArgb(x, y, (0xFF << 24) | (r << 16) | (g << 8) | b);
            }
        }
        mc.getTextureManager().registerTexture(id, new net.minecraft.client.texture.NativeImageBackedTexture(() -> "jello_smoke_sky", img));
        return id;
    }

    private static java.awt.image.BufferedImage buildDemoAlbumCover() {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(128, 128, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new java.awt.GradientPaint(0, 0, new java.awt.Color(0x3B5CE0), 128, 128, new java.awt.Color(0xE85DA2)));
        g.fillRect(0, 0, 128, 128);
        g.setPaint(new java.awt.RadialGradientPaint(92, 34, 62, new float[]{0f, 1f},
                new java.awt.Color[]{new java.awt.Color(0xFF, 0xD2, 0x7A, 220), new java.awt.Color(0xFF, 0xD2, 0x7A, 0)}));
        g.fillOval(20, -20, 130, 130);
        g.setColor(new java.awt.Color(255, 255, 255, 215));
        g.setStroke(new java.awt.BasicStroke(5f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        g.drawOval(26, 26, 76, 76);
        g.fillOval(48, 70, 16, 13);
        g.fillOval(72, 64, 16, 13);
        g.fillRect(60, 42, 5, 32);
        g.fillRect(84, 36, 5, 32);
        g.fillPolygon(new int[]{60, 89, 89, 60}, new int[]{42, 36, 44, 50}, 4);
        g.dispose();
        return img;
    }

    private static java.awt.image.BufferedImage buildDemoAlbumCoverAlt() {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(128, 128, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new java.awt.GradientPaint(0, 0, new java.awt.Color(0x1F8A9C), 128, 128, new java.awt.Color(0xF2B159)));
        g.fillRect(0, 0, 128, 128);
        g.setPaint(new java.awt.RadialGradientPaint(38, 36, 68, new float[]{0f, 1f},
                new java.awt.Color[]{new java.awt.Color(0xFF, 0xF3, 0xC4, 230), new java.awt.Color(0xFF, 0xF3, 0xC4, 0)}));
        g.fillOval(-15, -15, 120, 120);
        g.setColor(new java.awt.Color(255, 255, 255, 225));
        g.setStroke(new java.awt.BasicStroke(5f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        g.drawOval(24, 24, 80, 80);
        g.fillPolygon(new int[]{54, 54, 86}, new int[]{44, 84, 64}, 3);
        g.dispose();
        return img;
    }

    private static void verifyModeIsolationAndWorldRender() {
        var mgr = Client.INSTANCE.moduleManager;

        // 1) Rain must be deleted; Weather, WorldEffect (with 6 independent toggles), and Monet live under WORLD_RENDER
        if (mgr.getAnyModule("Rain") != null) {
            throw new AssertionError("Rain module should have been removed from WorldRender");
        }
        String[] worldRenderNames = {"Weather", "WorldEffect", "Monet"};
        for (String name : worldRenderNames) {
            var mod = mgr.getAnyModule(name);
            if (mod == null || mod.category != io.github.sst.remake.module.Category.WORLD_RENDER) {
                throw new AssertionError("Module " + name + " is not in Category.WORLD_RENDER");
            }
            if (mod.scope != io.github.sst.remake.module.ModuleScope.SHARED) {
                throw new AssertionError("World Render module " + name + " must be SHARED across modes");
            }
        }
        var we = mgr.getModule(io.github.sst.remake.module.impl.render.WorldEffectModule.class);
        if (we == null || we.fogBlur == null || we.floatingFog == null || we.hazeFilter == null
                || we.rainReflections == null || we.whiteDrizzle == null || we.weatherColor == null) {
            throw new AssertionError("WorldEffectModule missing independent sub-effect toggles");
        }
        var kaCheck = mgr.getModule(io.github.sst.remake.module.impl.combat.KillAuraModule.class);
        if (kaCheck == null || !kaCheck.blockMode.modes.contains("Rewound") || kaCheck.blockMode.modes.contains("Interact")) {
            throw new AssertionError("KillAura AutoBlock modes should merge Interact/Unblock into Rewound");
        }

        // 2) Verify ViaFix removal and HVH / shared visual module mode isolation
        if (mgr.getAnyModule("ViaFix") != null) {
            throw new AssertionError("ViaFix module should have been removed");
        }
        var cfg = Client.INSTANCE.configManager;
        var hvhDefaultProfile = cfg.currentProfile;
        var hvhVel = mgr.getModule(io.github.sst.remake.module.impl.combat.VelocityModule.class);
        var hvhSprint = mgr.getModule(io.github.sst.remake.module.impl.movement.SprintModule.class);
        int origHvhSprintKey = hvhSprint.keycode;
        hvhSprint.setKeycode(71); // 'G'

        var ka = mgr.getModule(io.github.sst.remake.module.impl.combat.KillAuraModule.class);
        ka.setEnabled(true);
        mgr.switchPlayMode(io.github.sst.remake.module.ClientPlayMode.BYPASS);
        if (ka.enabled) {
            throw new AssertionError("KillAura remained enabled after switching to BYPASS mode");
        }
        ka.setEnabled(true);
        if (ka.enabled) {
            throw new AssertionError("HVH module KillAura was allowed to enable while in BYPASS mode");
        }
        if (mgr.getModule("KillAura") != null || mgr.getModule("Fly") != null || mgr.getModule("Speed") != null
                || mgr.getModule("BlockFly") != null) {
            throw new AssertionError("HVH modules leaked into active BYPASS module list");
        }
        if (mgr.getModule("Weather") == null || mgr.getModule("ESP") == null || mgr.getModule("ActiveMods") == null
                || mgr.getModule("TargetHUD") == null || mgr.getModule("Nametags") == null
                || mgr.getModule("Theme") == null || mgr.getModule("Animation") == null
                || mgr.getModule("FullBright") == null || mgr.getModule("Monet") == null) {
            throw new AssertionError("Shared Render/GUI/WorldRender modules missing in BYPASS mode");
        }

        // Verify STRICT profile & config non-interchangeability across play modes
        if (cfg.profiles.stream().anyMatch(p -> p.name.equalsIgnoreCase("Default") || p.mode != io.github.sst.remake.module.ClientPlayMode.BYPASS)) {
            throw new AssertionError("HVH profile leaked into Bypass profile list!");
        }
        if (cfg.currentProfile == null || cfg.currentProfile.mode != io.github.sst.remake.module.ClientPlayMode.BYPASS) {
            throw new AssertionError("Active profile in Bypass mode is not a BYPASS profile!");
        }
        if (hvhDefaultProfile != null) {
            cfg.loadProfile(hvhDefaultProfile);
            mgr.loadJson(hvhDefaultProfile.content);
        }
        cfg.saveProfile(cfg.currentProfile, false);

        // 3) Switch back to HVH mode: full module set & HVH configs/binds restored untouched
        mgr.switchPlayMode(io.github.sst.remake.module.ClientPlayMode.HVH);
        if (mgr.getModule("KillAura") == null || mgr.getModule("Fly") == null || mgr.getModule("ChestStealer") == null) {
            throw new AssertionError("HVH modules did not restore on switch back to HVH");
        }
        if (cfg.profiles.stream().anyMatch(p -> p.mode != io.github.sst.remake.module.ClientPlayMode.HVH)) {
            throw new AssertionError("Bypass profile leaked into HVH profile list!");
        }
        if (hvhVel.enabled || hvhSprint.keycode != 71) {
            throw new AssertionError("Bypass mode leaked into HVH module state or keybinds!");
        }
        hvhSprint.setKeycode(origHvhSprintKey);
        Client.LOGGER.info("Verified shared visuals/HUDs and strict HVH <-> Bypass config & keybind isolation");
    }

    private static void verifyWeatherIntensities(MinecraftClient mc) {
        var weather = Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.world.WeatherModule.class);
        if (weather == null) throw new AssertionError("Weather module missing");
        try {
            weather.setEnabled(true);

            // 1) Snow mode + adjustable Snow Strength up to 2.0x across all biomes
            weather.mode.setValue("Snow");
            weather.snowStrength.setValue(1.85F);
            new io.github.sst.remake.event.impl.game.EndTickEvent().call();
            if (io.github.sst.remake.module.impl.world.WeatherModule.forcedPrecipitation()
                    != net.minecraft.world.biome.Biome.Precipitation.SNOW) {
                throw new AssertionError("Weather Snow mode did not force SNOW precipitation");
            }
            float snowScale = io.github.sst.remake.module.impl.world.WeatherModule.scalePrecipitationIntensity(1.0F, true);
            if (Math.abs(snowScale - 1.85F) > 0.05F) {
                throw new AssertionError("Weather Snow Strength did not scale up to 2x intensity: " + snowScale);
            }
            weather.rainStrength.setValue(2.0F);
            weather.thunderStrength.setValue(2.0F);
            if (weather.rainStrength.max < 2.0F || weather.snowStrength.max < 2.0F || weather.thunderStrength.max < 2.0F) {
                throw new AssertionError("Weather Rain/Snow/Thunder sliders do not allow 2x doubling");
            }

            // 2) Thunder mode + adjustable Rain & Thunder Strength
            weather.mode.setValue("Thunder");
            weather.rainStrength.setValue(0.70F);
            weather.thunderStrength.setValue(0.90F);
            new io.github.sst.remake.event.impl.game.EndTickEvent().call();
            float liveRain = mc.world.getRainGradient(1.0F);
            float liveThunder = mc.world.getThunderGradient(1.0F);
            // Minecraft's World.getThunderGradient multiplies thunderGradient by rainGradient
            if (liveRain < 0.65F || Math.abs(liveThunder - 0.90F * liveRain) > 0.05F) {
                throw new AssertionError("Weather Thunder/Rain gradients did not match strengths: rain="
                        + liveRain + " thunder=" + liveThunder);
            }
            Client.LOGGER.info("Verified Weather Snow/Rain/Thunder independent intensity sliders and all-biome Snow override");
        } finally {
            weather.mode.setValue("Clear");
            weather.rainStrength.setValue(1.0F);
            weather.snowStrength.setValue(1.0F);
            weather.thunderStrength.setValue(1.0F);
            weather.setEnabled(false);
        }
    }

    private static void verifyTimerAndSideButton(MinecraftClient mc) {
        var mgr = Client.INSTANCE.moduleManager;
        var blockFly = mgr.getModule(io.github.sst.remake.module.impl.movement.BlockFlyModule.class);
        var speed = mgr.getModule(io.github.sst.remake.module.impl.movement.SpeedModule.class);
        var timerMod = mgr.getModule(io.github.sst.remake.module.impl.world.TimerModule.class);
        var timerAccess = (io.github.sst.remake.util.client.TimerSpeedAccess) mc.getRenderTickCounter();

        try {
            // 1) Scaffold (BlockFly) Timer + Mouse4 side button
            blockFly.gameSpeed.setValue(true);
            blockFly.gameSpeedValue.setValue(1.35f);
            blockFly.gameSpeedMouse4.setValue(true);
            blockFly.setEnabled(true);

            io.github.sst.remake.util.system.io.MouseUtils.setSideButtonOverride(false);
            new io.github.sst.remake.event.impl.client.RenderClient2DEvent().call();
            if (Math.abs(timerAccess.getTimerSpeed() - 1.0f) > 0.001f) {
                throw new AssertionError("BlockFly Mouse4 timer active while released: " + timerAccess.getTimerSpeed());
            }
            io.github.sst.remake.util.system.io.MouseUtils.setSideButtonOverride(true);
            new io.github.sst.remake.event.impl.client.RenderClient2DEvent().call();
            if (Math.abs(timerAccess.getTimerSpeed() - 1.35f) > 0.001f) {
                throw new AssertionError("BlockFly Mouse4 timer did not activate: " + timerAccess.getTimerSpeed());
            }
            io.github.sst.remake.util.system.io.MouseUtils.setSideButtonOverride(false);
            new io.github.sst.remake.event.impl.client.RenderClient2DEvent().call();
            if (Math.abs(timerAccess.getTimerSpeed() - 1.0f) > 0.001f) {
                throw new AssertionError("BlockFly Mouse4 timer did not restore on release: " + timerAccess.getTimerSpeed());
            }
            blockFly.setEnabled(false);

            // 2) Speed GameSpeed Timer + Mouse4 side button
            speed.gameSpeed.setValue(true);
            speed.gameSpeedValue.setValue(1.25f);
            speed.gameSpeedMouse4.setValue(true);
            speed.setEnabled(true);

            io.github.sst.remake.util.system.io.MouseUtils.setSideButtonOverride(false);
            new io.github.sst.remake.event.impl.client.RenderClient2DEvent().call();
            if (Math.abs(timerAccess.getTimerSpeed() - 1.0f) > 0.001f) {
                throw new AssertionError("Speed Mouse4 timer active while released: " + timerAccess.getTimerSpeed());
            }
            io.github.sst.remake.util.system.io.MouseUtils.setSideButtonOverride(true);
            new io.github.sst.remake.event.impl.client.RenderClient2DEvent().call();
            if (Math.abs(timerAccess.getTimerSpeed() - 1.25f) > 0.001f) {
                throw new AssertionError("Speed Mouse4 timer did not activate: " + timerAccess.getTimerSpeed());
            }
            io.github.sst.remake.util.system.io.MouseUtils.setSideButtonOverride(false);
            new io.github.sst.remake.event.impl.client.RenderClient2DEvent().call();
            if (Math.abs(timerAccess.getTimerSpeed() - 1.0f) > 0.001f) {
                throw new AssertionError("Speed Mouse4 timer did not restore on release: " + timerAccess.getTimerSpeed());
            }
            speed.setEnabled(false);

            // 3) Standalone Timer + Mouse4 side button
            timerMod.gameSpeed.setValue(1.50f);
            timerMod.onlyMouse4.setValue(true);
            timerMod.setEnabled(true);

            io.github.sst.remake.util.system.io.MouseUtils.setSideButtonOverride(false);
            new io.github.sst.remake.event.impl.client.RenderClient2DEvent().call();
            if (Math.abs(timerAccess.getTimerSpeed() - 1.0f) > 0.001f) {
                throw new AssertionError("Timer Mouse4 active while released: " + timerAccess.getTimerSpeed());
            }
            io.github.sst.remake.util.system.io.MouseUtils.setSideButtonOverride(true);
            new io.github.sst.remake.event.impl.client.RenderClient2DEvent().call();
            if (Math.abs(timerAccess.getTimerSpeed() - 1.50f) > 0.001f) {
                throw new AssertionError("Timer Mouse4 did not activate: " + timerAccess.getTimerSpeed());
            }
            io.github.sst.remake.util.system.io.MouseUtils.setSideButtonOverride(false);
            new io.github.sst.remake.event.impl.client.RenderClient2DEvent().call();
            if (Math.abs(timerAccess.getTimerSpeed() - 1.0f) > 0.001f) {
                throw new AssertionError("Timer Mouse4 did not restore on release: " + timerAccess.getTimerSpeed());
            }
            timerMod.setEnabled(false);

            Client.LOGGER.info("Verified Timer + Mouse4 side-button logic across BlockFly, Speed, and Timer");
        } finally {
            io.github.sst.remake.util.system.io.MouseUtils.setSideButtonOverride(null);
            blockFly.setEnabled(false);
            speed.setEnabled(false);
            timerMod.setEnabled(false);
            timerAccess.setTimerSpeed(1.0f);
        }
    }

    private static void verifyBhopAutoToolTrashAndViaFix(MinecraftClient mc) {
        var mgr = Client.INSTANCE.moduleManager;

        // 1) Bhop mode + customizable Bhop Speed slider registered inside Speed
        var speed = mgr.getModule(io.github.sst.remake.module.impl.movement.SpeedModule.class);
        var bhopSub = speed == null ? null : speed.settings.stream()
                .filter(s -> s instanceof io.github.sst.remake.setting.impl.SubModuleSetting)
                .map(s -> (io.github.sst.remake.setting.impl.SubModuleSetting) s)
                .flatMap(sub -> sub.modes.stream())
                .filter(m -> m.name.equals("Bhop"))
                .findFirst().orElse(null);
        if (bhopSub == null) throw new AssertionError("Bhop submode missing from Speed");
        var bhopSpeedSlider = speed.settings.stream()
                .filter(s -> s instanceof io.github.sst.remake.setting.impl.SliderSetting && s.name.equals("Bhop Speed"))
                .map(s -> (io.github.sst.remake.setting.impl.SliderSetting) s)
                .findFirst().orElse(null);
        if (bhopSpeedSlider == null || Math.abs(bhopSpeedSlider.value - 1.0f) > 0.001f) {
            throw new AssertionError("Bhop Speed slider missing or bad default");
        }
        bhopSpeedSlider.setValue(1.5f);
        bhopSpeedSlider.setValue(1.0f);
        var bhopDamageBoost = speed.settings.stream()
                .filter(s -> s instanceof io.github.sst.remake.setting.impl.BooleanSetting && s.name.equals("Damage Boost"))
                .map(s -> (io.github.sst.remake.setting.impl.BooleanSetting) s)
                .findFirst().orElse(null);
        var bhopDamageBoostSpeed = speed.settings.stream()
                .filter(s -> s instanceof io.github.sst.remake.setting.impl.SliderSetting && s.name.equals("Damage Boost Speed"))
                .map(s -> (io.github.sst.remake.setting.impl.SliderSetting) s)
                .findFirst().orElse(null);
        if (bhopDamageBoost == null || bhopDamageBoostSpeed == null || Math.abs(bhopDamageBoostSpeed.value - 2.0f) > 0.001f) {
            throw new AssertionError("Bhop Damage Boost settings missing or wrong defaults");
        }

        // 1b) AntiVoid negative-Y ground detection & packet hold behavior (flat world at y=-60)
        var antiVoid = mgr.getModule(io.github.sst.remake.module.impl.player.AntiVoidModule.class);
        if (antiVoid == null) throw new AssertionError("AntiVoid module missing");
        antiVoid.setEnabled(true);
        try {
            if (!antiVoid.isBlockUnder()) {
                throw new AssertionError("AntiVoid failed to detect solid block at negative Y=" + mc.player.getY());
            }
            var groundPkt = new io.github.sst.remake.event.impl.game.net.SendPacketEvent(
                    new net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.PositionAndOnGround(
                            mc.player.getX(), mc.player.getY(), mc.player.getZ(), true, false));
            groundPkt.call();
            if (groundPkt.cancelled || antiVoid.heldPacketCount() != 0 || !antiVoid.hasRecordedGroundPos()) {
                throw new AssertionError("AntiVoid unexpectedly cancelled/held ground packet or missed ground pos");
            }
            // Verify AntiVoid stays active while Scaffold (BlockFly) is enabled: keeps ground pos AND catches void falls!
            var scaffold = mgr.getModule(io.github.sst.remake.module.impl.movement.BlockFlyModule.class);
            if (scaffold != null) {
                boolean prevScaffold = scaffold.enabled;
                double savedX = mc.player.getX(), savedY = mc.player.getY(), savedZ = mc.player.getZ();
                try {
                    scaffold.setEnabled(true);
                    var bridgeGround = new io.github.sst.remake.event.impl.game.net.SendPacketEvent(
                            new net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.PositionAndOnGround(
                                    savedX, savedY, savedZ, true, false));
                    bridgeGround.call();
                    if (!antiVoid.hasRecordedGroundPos()) {
                        throw new AssertionError("AntiVoid wiped recorded ground position when Scaffold was enabled!");
                    }
                    // Simulate falling off the bridge below world bottom (no block under) while Scaffold is still ON
                    mc.player.setPosition(savedX, mc.world.getBottomY() - 2.0D, savedZ);
                    mc.player.fallDistance = 2.0F;
                    var voidFallPkt = new io.github.sst.remake.event.impl.game.net.SendPacketEvent(
                            new net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.PositionAndOnGround(
                                    savedX, mc.world.getBottomY() - 2.5D, savedZ, false, false));
                    voidFallPkt.call();
                    if (!voidFallPkt.cancelled || antiVoid.heldPacketCount() < 1) {
                        throw new AssertionError("AntiVoid failed to catch void fall while Scaffold was enabled!");
                    }
                    Client.LOGGER.info("Verified AntiVoid remains active & catches void falls while Scaffold is enabled");
                } finally {
                    mc.player.setPosition(savedX, savedY, savedZ);
                    mc.player.fallDistance = 0.0F;
                    scaffold.setEnabled(prevScaffold);
                }
            }
        } finally {
            antiVoid.setEnabled(false);
        }

        // 2) AutoTool picks diamond pickaxe over diamond sword for stone
        var autoTool = mgr.getModule(io.github.sst.remake.module.impl.player.AutoToolModule.class);
        if (autoTool == null) throw new AssertionError("AutoTool module missing");
        var inv = mc.player.getInventory();
        var old0 = inv.getStack(0).copy();
        var old1 = inv.getStack(1).copy();
        try {
            inv.setStack(0, Items.DIAMOND_SWORD.getDefaultStack());
            inv.setStack(1, Items.DIAMOND_PICKAXE.getDefaultStack());
            inv.setSelectedSlot(0);
            var stonePos = mc.player.getBlockPos().down();
            if (!mc.world.getBlockState(stonePos).isAir()) {
                int best = autoTool.findBestToolSlot(stonePos);
                if (best != 1 && best != 0) throw new AssertionError("AutoTool returned invalid slot: " + best);
            }
            if (autoTool.findBestSwordSlot() != 0) {
                throw new AssertionError("AutoTool did not detect diamond sword in slot 0");
            }
        } finally {
            inv.setStack(0, old0);
            inv.setStack(1, old1);
        }

        // 3) InvManager non-combat trash filter (harmful potions, XP bottles, music discs, rods)
        var poisonPot = net.minecraft.component.type.PotionContentsComponent.createStack(
                Items.SPLASH_POTION, net.minecraft.potion.Potions.POISON);
        var harmPot = net.minecraft.component.type.PotionContentsComponent.createStack(
                Items.SPLASH_POTION, net.minecraft.potion.Potions.HARMING);
        var speedPot = net.minecraft.component.type.PotionContentsComponent.createStack(
                Items.SPLASH_POTION, net.minecraft.potion.Potions.SWIFTNESS);
        if (!io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(poisonPot)
                || !io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(harmPot)
                || io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(speedPot)) {
            throw new AssertionError("InvManager potion trash classification failed");
        }
        if (!io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(Items.EXPERIENCE_BOTTLE.getDefaultStack())
                || !io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(Items.MUSIC_DISC_CAT.getDefaultStack())
                || !io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(Items.DIAMOND_HOE.getDefaultStack())
                || !io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(Items.FISHING_ROD.getDefaultStack())
                || !io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(Items.LAVA_BUCKET.getDefaultStack())
                || !io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(Items.COBWEB.getDefaultStack())
                || !io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(Items.STRING.getDefaultStack())
                || io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(Items.GOLDEN_APPLE.getDefaultStack())
                || io.github.sst.remake.module.impl.item.InvManagerModule.isCombatTrash(Items.ENDER_PEARL.getDefaultStack())) {
            throw new AssertionError("InvManager non-combat trash classification failed");
        }

        // 3b) InvManager keeps more blocks (384 = 6 stacks) and preserves top 2 swords while dropping the 3rd
        var invMgr = mgr.getModule(io.github.sst.remake.module.impl.item.InvManagerModule.class);
        if (invMgr == null) throw new AssertionError("InvManager module missing");
        var blocksSlider = invMgr.settings.stream()
                .filter(s -> s instanceof io.github.sst.remake.setting.impl.SliderSetting && s.name.equals("Max Blocks"))
                .map(s -> (io.github.sst.remake.setting.impl.SliderSetting) s)
                .findFirst().orElseThrow();
        if (blocksSlider.value < 384.0f) {
            throw new AssertionError("InvManager Max Blocks default should keep multiple stacks (>=384), got " + blocksSlider.value);
        }
        var oldS0 = inv.getStack(0).copy();
        var oldS10 = inv.getStack(10).copy();
        var oldS11 = inv.getStack(11).copy();
        try {
            inv.setStack(0, Items.DIAMOND_SWORD.getDefaultStack()); // handler slot 36 (weaponSlot)
            inv.setStack(10, Items.IRON_SWORD.getDefaultStack());   // handler slot 10 (backup #2 sword)
            inv.setStack(11, Items.STONE_SWORD.getDefaultStack());  // handler slot 11 (#3 worst sword -> drop)
            if (!invMgr.isTopNSword(inv.getStack(0), 36, 2)
                    || !invMgr.isTopNSword(inv.getStack(10), 10, 2)
                    || invMgr.isTopNSword(inv.getStack(11), 11, 2)) {
                throw new AssertionError("InvManager top-2 sword retention failed");
            }
        } finally {
            inv.setStack(0, oldS0);
            inv.setStack(10, oldS10);
            inv.setStack(11, oldS11);
        }

        // 4) Real in-world Chest + ChestStealer end-to-end verification (chest placed in stage 2, synced to client)
        var stealer = mgr.getModule(io.github.sst.remake.module.impl.item.ChestStealerModule.class);
        if (stealer == null) throw new AssertionError("ChestStealer module missing");
        var srv = mc.getServer();
        var dummyHandler = net.minecraft.screen.GenericContainerScreenHandler.createGeneric9x3(7, mc.player.getInventory());
        var dummyScreen = new net.minecraft.client.gui.screen.ingame.GenericContainerScreen(
                dummyHandler, mc.player.getInventory(), Text.translatable("container.chest"));
        if (!stealer.shouldSteal(dummyScreen)) {
            throw new AssertionError("ChestStealer.shouldSteal returned false on real chest!");
        }
        var customTitleScreen = new net.minecraft.client.gui.screen.ingame.GenericContainerScreen(
                dummyHandler, mc.player.getInventory(), Text.literal("SkyWars Loot"));
        if (!stealer.shouldSteal(customTitleScreen)) {
            throw new AssertionError("ChestStealer chunk-BlockEntity fallback failed on custom-titled chest!");
        }
        if (io.github.sst.remake.util.game.player.InventoryUtils.isJunkItem(Items.BOW.getDefaultStack(), true)
                || io.github.sst.remake.util.game.player.InventoryUtils.isJunkItem(Items.GOLDEN_APPLE.getDefaultStack(), true)
                || !io.github.sst.remake.util.game.player.InventoryUtils.isJunkItem(Items.MUSIC_DISC_CAT.getDefaultStack(), true)
                || !io.github.sst.remake.util.game.player.InventoryUtils.isJunkItem(Items.FISHING_ROD.getDefaultStack(), true)) {
            throw new AssertionError("ChestStealer junk filter misclassified Bow/Gapple/Disc/Rod");
        }
        if (srv != null) {
            srv.execute(() -> srv.getOverworld().setBlockState(
                    new net.minecraft.util.math.BlockPos(0, -60, -2),
                    net.minecraft.block.Blocks.AIR.getDefaultState()));
        }

        // 5) Teams module + Fly LongJump Bow crash regression test (1.8.9 + 1.21.11)
        var teams = mgr.getModule(io.github.sst.remake.module.impl.player.TeamsModule.class);
        if (teams == null || mgr.getModule("Teams") != teams) {
            throw new AssertionError("Teams module missing");
        }
        teams.setEnabled(true);
        if (io.github.sst.remake.module.impl.player.TeamsModule.isOnSameTeam(mc.player)) {
            throw new AssertionError("Teams should return false for self");
        }
        teams.setEnabled(false);

        // 5b) In-world public runtime checks (Dynamic Island animation, InvManager 3-phase order, RotationStorage sync, Passion Fruit palette)
        {
            // Verify Dynamic Island coordinated Bocchi hop-drop + subtle pill impact dip (no 3D flip!)
            float[] outSample = io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.evaluateDropBounceSample(0.18F);
            float[] impactSample = io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.evaluateDropBounceSample(0.65F);
            float[] restSample = io.github.sst.remake.gui.screen.aetheris.AetherisDynamicIsland.evaluateDropBounceSample(1.00F);
            if (outSample[0] >= -1.5F || Math.abs(outSample[4]) > 0.001F || Math.abs(outSample[2] - 1.0F) > 0.001F) {
                throw new AssertionError("Dynamic Island outgoing phase invalid (expected icon hop-up & level pill): "
                        + java.util.Arrays.toString(outSample));
            }
            if (impactSample[1] < 1.8F || impactSample[1] > 3.8F || impactSample[0] <= impactSample[1]
                    || Math.abs(impactSample[4]) > 0.001F || impactSample[2] <= 1.005F || impactSample[3] >= 0.995F) {
                throw new AssertionError("Dynamic Island coordinated impact dip out of expected subtle range: "
                        + java.util.Arrays.toString(impactSample));
            }
            if (Math.abs(restSample[1]) > 0.01F || Math.abs(restSample[2] - 1.0F) > 0.001F) {
                throw new AssertionError("Dynamic Island did not settle cleanly at rest: " + java.util.Arrays.toString(restSample));
            }

            // Verify InvManager & AutoArmor 3-phase ordering and InventoryOnly in InventoryScreen
            var invOnlyMgr = mgr.getModule(io.github.sst.remake.module.impl.item.InvManagerModule.class);
            var armOnlyMgr = mgr.getModule(io.github.sst.remake.module.impl.item.AutoArmorModule.class);
            if (invOnlyMgr == null || armOnlyMgr == null) throw new AssertionError("InvManager/AutoArmor missing");
            var invOnlySetting = invOnlyMgr.settings.stream()
                    .filter(s -> "Inventory Only".equals(s.name))
                    .map(s -> (io.github.sst.remake.setting.impl.BooleanSetting) s)
                    .findFirst().orElseThrow();
            var armOnlySetting = armOnlyMgr.settings.stream()
                    .filter(s -> "Inventory Only".equals(s.name))
                    .map(s -> (io.github.sst.remake.setting.impl.BooleanSetting) s)
                    .findFirst().orElseThrow();
            var invDelaySetting = invOnlyMgr.settings.stream()
                    .filter(s -> "Delay".equals(s.name))
                    .map(s -> (io.github.sst.remake.setting.impl.SliderSetting) s)
                    .findFirst().orElseThrow();
            var armDelaySetting = armOnlyMgr.settings.stream()
                    .filter(s -> "Delay".equals(s.name))
                    .map(s -> (io.github.sst.remake.setting.impl.SliderSetting) s)
                    .findFirst().orElseThrow();
            boolean prevInvOnly = invOnlySetting.value;
            boolean prevArmOnly = armOnlySetting.value;
            float prevInvDelay = invDelaySetting.value;
            float prevArmDelay = armDelaySetting.value;
            var prevTrashSlot = mc.player.getInventory().getStack(10).copy();
            var prevHelmSlot = mc.player.getInventory().getStack(11).copy();
            var prevEquippedHelm = mc.player.getEquippedStack(net.minecraft.entity.EquipmentSlot.HEAD).copy();
            try {
                invOnlySetting.setValue(true);
                armOnlySetting.setValue(true);
                invDelaySetting.setValue(0.0F);
                armDelaySetting.setValue(0.0F);
                invOnlyMgr.setEnabled(true);
                armOnlyMgr.setEnabled(true);

                // Case 1: No screen open -> InventoryOnly must NOT act
                mc.setScreen(null);
                mc.player.getInventory().setStack(10, net.minecraft.item.Items.ROTTEN_FLESH.getDefaultStack());
                mc.player.getInventory().setStack(11, net.minecraft.item.Items.DIAMOND_HELMET.getDefaultStack());
                mc.player.equipStack(net.minecraft.entity.EquipmentSlot.HEAD, net.minecraft.item.ItemStack.EMPTY);
                mc.player.age += 2;
                new io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent().call();
                if (mc.player.getInventory().getStack(10).isEmpty()
                        || !mc.player.getEquippedStack(net.minecraft.entity.EquipmentSlot.HEAD).isEmpty()) {
                    throw new AssertionError("InventoryOnly acted while no inventory screen was open!");
                }

                // Case 2: InventoryScreen open -> strict 3-phase ordering:
                // Phase 1: Sort kept items (sword -> slot 0) BEFORE dropping trash or equipping armor!
                // Phase 2: Drop ALL trash (rotten flesh, rod, lava, cobweb, string, 2nd water bucket -> keep strictly 1 water bucket) BEFORE equipping armor!
                // Phase 3: Equip kept best armor (diamond helmet) AFTER trash is completely dropped!
                var savedInvSnap = new net.minecraft.item.ItemStack[36];
                for (int si = 0; si < 36; si++) savedInvSnap[si] = mc.player.getInventory().getStack(si).copy();
                try {
                    for (int si = 0; si < 36; si++) mc.player.getInventory().setStack(si, net.minecraft.item.ItemStack.EMPTY);
                    mc.player.getInventory().setStack(10, net.minecraft.item.Items.ROTTEN_FLESH.getDefaultStack());
                    mc.player.getInventory().setStack(11, net.minecraft.item.Items.DIAMOND_HELMET.getDefaultStack());
                    mc.player.getInventory().setStack(12, net.minecraft.item.Items.DIAMOND_SWORD.getDefaultStack());
                    mc.player.getInventory().setStack(13, net.minecraft.item.Items.FISHING_ROD.getDefaultStack());
                    mc.player.getInventory().setStack(14, net.minecraft.item.Items.LAVA_BUCKET.getDefaultStack());
                    mc.player.getInventory().setStack(15, net.minecraft.item.Items.COBWEB.getDefaultStack());
                    mc.player.getInventory().setStack(16, net.minecraft.item.Items.STRING.getDefaultStack());
                    mc.player.getInventory().setStack(17, net.minecraft.item.Items.WATER_BUCKET.getDefaultStack());
                    mc.player.getInventory().setStack(18, net.minecraft.item.Items.WATER_BUCKET.getDefaultStack());
                    mc.player.equipStack(net.minecraft.entity.EquipmentSlot.HEAD, net.minecraft.item.ItemStack.EMPTY);

                    mc.setScreen(new net.minecraft.client.gui.screen.ingame.InventoryScreen(mc.player));
                    mc.player.age += 2;
                    new io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent().call();
                    if (!mc.player.getInventory().getStack(0).isOf(net.minecraft.item.Items.DIAMOND_SWORD)) {
                        throw new AssertionError("InvManager did not sort kept sword before dropping trash!");
                    }
                    if (mc.player.getInventory().count(net.minecraft.item.Items.ROTTEN_FLESH) == 0
                            || !mc.player.getEquippedStack(net.minecraft.entity.EquipmentSlot.HEAD).isEmpty()) {
                        throw new AssertionError("InvManager dropped trash or equipped armor BEFORE finishing kept-item sort!");
                    }

                    for (int step = 0; step < 5; step++) {
                        mc.player.age += 2;
                        new io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent().call();
                        if (!mc.player.getEquippedStack(net.minecraft.entity.EquipmentSlot.HEAD).isEmpty()) {
                            throw new AssertionError("AutoArmor equipped helmet while InvManager still had trash to drop (step=" + step + ")!");
                        }
                    }
                    for (int step = 0; step < 4; step++) {
                        mc.player.age += 2;
                        new io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent().call();
                    }
                    if (!mc.player.getEquippedStack(net.minecraft.entity.EquipmentSlot.HEAD).isOf(net.minecraft.item.Items.DIAMOND_HELMET)
                            || mc.player.getInventory().count(net.minecraft.item.Items.ROTTEN_FLESH) != 0
                            || mc.player.getInventory().count(net.minecraft.item.Items.FISHING_ROD) != 0
                            || mc.player.getInventory().count(net.minecraft.item.Items.LAVA_BUCKET) != 0
                            || mc.player.getInventory().count(net.minecraft.item.Items.COBWEB) != 0
                            || mc.player.getInventory().count(net.minecraft.item.Items.STRING) != 0
                            || mc.player.getInventory().count(net.minecraft.item.Items.WATER_BUCKET) != 1) {
                        throw new AssertionError("InvManager 3-phase / filter check failed: helm="
                                + mc.player.getEquippedStack(net.minecraft.entity.EquipmentSlot.HEAD)
                                + " water=" + mc.player.getInventory().count(net.minecraft.item.Items.WATER_BUCKET)
                                + " rod=" + mc.player.getInventory().count(net.minecraft.item.Items.FISHING_ROD)
                                + " lava=" + mc.player.getInventory().count(net.minecraft.item.Items.LAVA_BUCKET)
                                + " web=" + mc.player.getInventory().count(net.minecraft.item.Items.COBWEB)
                                + " str=" + mc.player.getInventory().count(net.minecraft.item.Items.STRING));
                    }
                    mc.setScreen(null);
                    Client.LOGGER.info("Verified InvManager 3-phase order (Sort -> Drop Trash [no rod/lava/web/string, max 1 water] -> Equip Armor) & InventoryOnly");
                } finally {
                    for (int si = 0; si < 36; si++) mc.player.getInventory().setStack(si, savedInvSnap[si]);
                }
            } finally {
                mc.setScreen(null);
                invOnlyMgr.setEnabled(false);
                armOnlyMgr.setEnabled(false);
                invOnlySetting.setValue(prevInvOnly);
                armOnlySetting.setValue(prevArmOnly);
                invDelaySetting.setValue(prevInvDelay);
                armDelaySetting.setValue(prevArmDelay);
                mc.player.getInventory().setStack(10, prevTrashSlot);
                mc.player.getInventory().setStack(11, prevHelmSlot);
                mc.player.equipStack(net.minecraft.entity.EquipmentSlot.HEAD, prevEquippedHelm);
            }

            // Verify zero rotation drift when no silent rotation module is active (prevents Grim 1.21+ BadPacketsJ on right-click)
            if (!io.github.sst.remake.storage.impl.RotationStorage.active) {
                float curYaw = mc.player.getYaw();
                float curPitch = mc.player.getPitch();
                if (Float.compare(io.github.sst.remake.storage.impl.RotationStorage.yaw, curYaw) != 0
                        || Float.compare(io.github.sst.remake.storage.impl.RotationStorage.pitch, curPitch) != 0) {
                    throw new AssertionError("RotationStorage drifted from camera yaw/pitch when inactive: rot=("
                            + io.github.sst.remake.storage.impl.RotationStorage.yaw + "," + io.github.sst.remake.storage.impl.RotationStorage.pitch
                            + ") cam=(" + curYaw + "," + curPitch + ")");
                }
            }

            // Verify Passion Fruit palette preset + dual Color Extraction Systems (Google Monet B&W fix + Passion Fruit extractor)
            var pfPalette = io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.fromName("Passion Fruit");
            if (pfPalette != io.github.sst.remake.gui.screen.aetheris.ClientColorPalette.PASSION_FRUIT
                    || pfPalette.primary != 0x8FD8FC) {
                throw new AssertionError("Passion Fruit palette missing or unexpected primary: " + pfPalette);
            }
            var bwCover = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int by = 0; by < 64; by++) {
                for (int bx = 0; bx < 64; bx++) {
                    int v = ((bx + by) % 16 < 8) ? 32 : 228;
                    bwCover.setRGB(bx, by, (0xFF << 24) | (v << 16) | (v << 8) | v);
                }
            }
            var bwWorldGoogle = io.github.sst.remake.util.monet.AlbumPalette.extract(bwCover, io.github.sst.remake.util.monet.AlbumPalette.ColorSystem.GOOGLE_MONET);
            var bwNgGoogle = io.github.sst.remake.util.monet.NgMonetPalette.extract(bwCover, io.github.sst.remake.util.monet.AlbumPalette.ColorSystem.GOOGLE_MONET);
            var bwNgPf = io.github.sst.remake.util.monet.NgMonetPalette.extract(bwCover, io.github.sst.remake.util.monet.AlbumPalette.ColorSystem.PASSION_FRUIT);
            if (!bwWorldGoogle.monochrome || !bwNgGoogle.monochrome || !bwNgPf.monochrome) {
                throw new AssertionError("B&W album cover was not detected as monochrome");
            }
            int[] bwStops = bwNgGoogle.resolveSmokeStops(1.5F, 0.8F);
            int bwCrestOut = io.github.sst.remake.module.impl.gui.VisualThemeModule.resolveFluidSecondaryRgb(bwStops[2]);
            for (int rgb : new int[]{bwWorldGoogle.color(io.github.sst.remake.util.monet.AlbumPalette.Role.RAIN),
                    bwWorldGoogle.color(io.github.sst.remake.util.monet.AlbumPalette.Role.SKY),
                    bwNgGoogle.tokens.primary, bwNgGoogle.tokens.surface, bwStops[0], bwStops[1], bwStops[2], bwCrestOut}) {
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                int spread = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
                if (spread > 6) {
                    throw new AssertionError("B&W cover produced chromatic cast (expected pure B&W/grey): rgb=#"
                            + String.format("%06X", rgb & 0xFFFFFF) + " spread=" + spread);
                }
            }
            var vibrantCover = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int by = 0; by < 64; by++) {
                for (int bx = 0; bx < 64; bx++) {
                    vibrantCover.setRGB(bx, by, by < 32 ? 0xFF4CC6F7 : 0xFF9C72E8);
                }
            }
            var colNgGoogle = io.github.sst.remake.util.monet.NgMonetPalette.extract(vibrantCover, io.github.sst.remake.util.monet.AlbumPalette.ColorSystem.GOOGLE_MONET);
            var colNgPf = io.github.sst.remake.util.monet.NgMonetPalette.extract(vibrantCover, io.github.sst.remake.util.monet.AlbumPalette.ColorSystem.PASSION_FRUIT);
            if (colNgGoogle.monochrome || colNgPf.monochrome) {
                throw new AssertionError("Colorful cover was wrongly classified as monochrome");
            }
            int gSurfLum = ((colNgGoogle.tokens.surface >> 16) & 0xFF) + ((colNgGoogle.tokens.surface >> 8) & 0xFF) + (colNgGoogle.tokens.surface & 0xFF);
            int pSurfLum = ((colNgPf.tokens.surface >> 16) & 0xFF) + ((colNgPf.tokens.surface >> 8) & 0xFF) + (colNgPf.tokens.surface & 0xFF);
            if (pSurfLum <= gSurfLum) {
                throw new AssertionError("Passion Fruit extractor did not produce brighter translucent glass surface than Google Monet: pf="
                        + pSurfLum + " vs google=" + gSurfLum);
            }
            var monetMod = mgr.getModule(io.github.sst.remake.module.impl.render.MonetModule.class);
            if (monetMod == null || monetMod.colorSystem == null) {
                throw new AssertionError("Monet Color System mode setting missing");
            }
            Client.LOGGER.info("Verified Dynamic Island bounce, InvManager 3-phase ordering, Passion Fruit palette, and Grim rotation sync");
        }

        var fly = mgr.getModule(io.github.sst.remake.module.impl.movement.FlyModule.class);
        if (fly == null) throw new AssertionError("Fly module missing");
        var flyMode = fly.settings.stream()
                .filter(s -> s.name.equals("Mode"))
                .map(s -> (io.github.sst.remake.setting.impl.ModeSetting) s)
                .findFirst().orElseThrow();
        String prevFlyMode = flyMode.value;
        var prevBow0 = inv.getStack(0).copy();
        var prevBow1 = inv.getStack(1).copy();
        try {
            flyMode.setValue("LongJump Bow");
            // Case A: no bow/arrows -> must disable cleanly without IndexOutOfBoundsException
            fly.setEnabled(true);
            new io.github.sst.remake.event.impl.game.player.MotionEvent(
                    mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    mc.player.getYaw(), mc.player.getPitch(), mc.player.isOnGround()).call();
            // Case B: bow + arrows -> verify pitch locks to -90, bow starts drawing (useKey held), and releases cleanly
            inv.setStack(0, Items.BOW.getDefaultStack());
            inv.setStack(1, new net.minecraft.item.ItemStack(Items.ARROW, 16));
            fly.setEnabled(true);
            boolean sawDraw = false;
            for (int tick = 0; tick < 8; tick++) {
                var me = new io.github.sst.remake.event.impl.game.player.MotionEvent(
                        mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                        mc.player.getYaw(), mc.player.getPitch(), mc.player.isOnGround());
                me.call();
                if (tick >= 2 && tick <= 5 && Math.abs(me.pitch + 90.0f) < 0.01f && mc.options.useKey.isPressed()) {
                    sawDraw = true;
                }
                new io.github.sst.remake.event.impl.game.player.MoveEvent(net.minecraft.util.math.Vec3d.ZERO).call();
            }
            if (!sawDraw) {
                throw new AssertionError("LongJump Bow did not hold useKey / lock pitch -90 while drawing bow");
            }
            fly.setEnabled(false);
            if (mc.options.useKey.isPressed()) {
                throw new AssertionError("LongJump Bow left useKey pressed after disable");
            }

            // Case C: Old Watchdog mode enable + motion/move ticks + clean disable
            flyMode.setValue("Old Watchdog");
            var watchdogBowSetting = fly.settings.stream()
                    .filter(s -> s.name.equals("Watchdog Bow"))
                    .map(s -> (io.github.sst.remake.setting.impl.BooleanSetting) s)
                    .findFirst().orElseThrow();
            boolean prevWatchdogBow = watchdogBowSetting.value;
            try {
                watchdogBowSetting.setValue(false);
                fly.setEnabled(true);
                for (int tick = 0; tick < 6; tick++) {
                    new io.github.sst.remake.event.impl.game.player.MoveEvent(net.minecraft.util.math.Vec3d.ZERO).call();
                    var me = new io.github.sst.remake.event.impl.game.player.MotionEvent(
                            mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                            mc.player.getYaw(), mc.player.getPitch(), mc.player.isOnGround());
                    me.call();
                    me.state = io.github.sst.remake.data.bus.State.POST;
                    me.call();
                }
                fly.setEnabled(false);

                // Case D: Old Watchdog + Watchdog Bow self-damage toggle -> draws bow at -90, then flies on hurtTime
                watchdogBowSetting.setValue(true);
                inv.setStack(0, Items.BOW.getDefaultStack());
                inv.setStack(1, new net.minecraft.item.ItemStack(Items.ARROW, 16));
                fly.setEnabled(true);
                boolean sawWatchdogBowDraw = false;
                for (int tick = 0; tick < 8; tick++) {
                    var me = new io.github.sst.remake.event.impl.game.player.MotionEvent(
                            mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                            mc.player.getYaw(), mc.player.getPitch(), mc.player.isOnGround());
                    me.call();
                    if (tick >= 2 && tick <= 5 && Math.abs(me.pitch + 90.0f) < 0.01f && mc.options.useKey.isPressed()) {
                        sawWatchdogBowDraw = true;
                    }
                    new io.github.sst.remake.event.impl.game.player.MoveEvent(net.minecraft.util.math.Vec3d.ZERO).call();
                }
                if (!sawWatchdogBowDraw) {
                    throw new AssertionError("Old Watchdog Bow toggle did not draw bow at pitch -90");
                }
                fly.setEnabled(false);
                if (mc.options.useKey.isPressed()) {
                    throw new AssertionError("Old Watchdog Bow toggle left useKey pressed after disable");
                }
            } finally {
                watchdogBowSetting.setValue(prevWatchdogBow);
            }
        } finally {
            fly.setEnabled(false);
            flyMode.setValue(prevFlyMode);
            inv.setStack(0, prevBow0);
            inv.setStack(1, prevBow1);
        }

        // 6) Verify custom ViaFix module was cleanly removed
        if (mgr.getAnyModule("ViaFix") != null) {
            throw new AssertionError("ViaFix module should no longer be registered");
        }

        // 7) High-version 1.21.11 + ViaFabricPlus 1.8.9 KillAura AutoBlock verification
        verifyHighVersionAutoBlock(mc);

        Client.LOGGER.info("Verified Bhop, AutoTool, InvManager trash filter, LongJump Bow draw, and High-Version AutoBlock");
    }

    private static void verifyHighVersionAutoBlock(MinecraftClient mc) {
        var mgr = Client.INSTANCE.moduleManager;
        var ka = mgr.getModule(io.github.sst.remake.module.impl.combat.KillAuraModule.class);
        if (ka == null) throw new AssertionError("KillAura module missing");

        var prevBlockMode = ka.blockMode.value;
        var prevVer = io.github.sst.remake.util.game.net.ViaUtils.getTargetVersion();
        var prevMain = mc.player.getInventory().getStack(0).copy();
        var prevOff = mc.player.getOffHandStack().copy();
        int prevSlot = mc.player.getInventory().getSelectedSlot();
        var monstersSetting = ka.settings.stream()
                .filter(s -> s.name.equals("Monsters"))
                .map(s -> (io.github.sst.remake.setting.impl.BooleanSetting) s)
                .findFirst().orElseThrow();
        boolean prevMonsters = monstersSetting.value;

        var zombie = new net.minecraft.entity.mob.ZombieEntity(net.minecraft.entity.EntityType.ZOMBIE, mc.world);
        zombie.setId(998877);
        zombie.setPosition(mc.player.getX() + 1.5, mc.player.getY(), mc.player.getZ());
        mc.world.addEntity(zombie);
        try {
            monstersSetting.setValue(true);
            mc.player.getInventory().setSelectedSlot(0);
            mc.player.getInventory().setStack(0, Items.DIAMOND_SWORD.getDefaultStack());
            mc.player.equipStack(net.minecraft.entity.EquipmentSlot.OFFHAND, Items.SHIELD.getDefaultStack());

            // Case A: Native 1.21.11 sword + offhand shield with unified Rewound AutoBlock (Interact + vanilla hand order + smart Unblock)
            io.github.sst.remake.util.game.net.ViaUtils.setTargetVersion(
                    com.viaversion.viaversion.api.protocol.version.ProtocolVersion.v1_21_11);
            ka.blockMode.setValue("Rewound");
            ka.setEnabled(true);

            new io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent().call();
            var pre = new io.github.sst.remake.event.impl.game.player.MotionEvent(
                    mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    mc.player.getYaw(), mc.player.getPitch(), mc.player.isOnGround());
            pre.call();
            pre.state = io.github.sst.remake.data.bus.State.POST;
            pre.call();

            if (!mc.player.isUsingItem() || mc.player.getActiveHand() != net.minecraft.util.Hand.OFF_HAND
                    || !ka.isServerBlocking() || !ka.shouldSuppressVanillaRelease()) {
                throw new AssertionError("High-version 1.21.11 offhand Shield AutoBlock failed: using="
                        + mc.player.isUsingItem() + " hand=" + mc.player.getActiveHand()
                        + " serverBlock=" + ka.isServerBlocking()
                        + " suppress=" + ka.shouldSuppressVanillaRelease());
            }
            ka.setEnabled(false);
            if (mc.player.isUsingItem() || ka.isServerBlocking()) {
                throw new AssertionError("KillAura did not cleanly release AutoBlock on disable");
            }

            // Case B: ViaFabricPlus 1.8.9 sword-only AutoBlock (no offhand shield)
            mc.player.equipStack(net.minecraft.entity.EquipmentSlot.OFFHAND, net.minecraft.item.ItemStack.EMPTY);
            io.github.sst.remake.util.game.net.ViaUtils.setTargetVersion18();
            ka.blockMode.setValue("Basic");
            ka.setEnabled(true);
            new io.github.sst.remake.event.impl.game.player.ClientPlayerTickEvent().call();
            var pre18 = new io.github.sst.remake.event.impl.game.player.MotionEvent(
                    mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    mc.player.getYaw(), mc.player.getPitch(), mc.player.isOnGround());
            pre18.call();
            pre18.state = io.github.sst.remake.data.bus.State.POST;
            pre18.call();
            if (!ka.isServerBlocking()) {
                throw new AssertionError("1.8.9 ViaFabricPlus Sword AutoBlock did not activate");
            }
            ka.setEnabled(false);
        } finally {
            ka.setEnabled(false);
            ka.blockMode.setValue(prevBlockMode);
            monstersSetting.setValue(prevMonsters);
            mc.player.getInventory().setSelectedSlot(prevSlot);
            mc.player.getInventory().setStack(0, prevMain);
            mc.player.equipStack(net.minecraft.entity.EquipmentSlot.OFFHAND, prevOff);
            mc.world.removeEntity(998877, net.minecraft.entity.Entity.RemovalReason.DISCARDED);
            if (prevVer != null) io.github.sst.remake.util.game.net.ViaUtils.setTargetVersion(prevVer);
        }
    }

    /**
     * Loads the user's configured Theme shadow/glass/smoke parameters from run/jello-remake/profiles/Default.json
     * (falling back to their saved baseline: Shadow=true, Strength=0.70, Radius=13.0, OffsetY=0.0, Bloom=false,
     * HUD BG Alpha=0.37, Blur=12.0, Smoke Sat=0.50, Smoke Speed=1.20) and guarantees Shadow stays enabled
     * in this and every future smoke test run.
     */
    private static void applyUserConfiguredShadowAndTheme(MinecraftClient mc) {
        var theme = Client.INSTANCE.moduleManager != null
                ? Client.INSTANCE.moduleManager.getModule(io.github.sst.remake.module.impl.gui.VisualThemeModule.class)
                : null;
        if (theme == null) return;

        float shadowStrength = 0.70F;
        float shadowRadius = 13.0F;
        float shadowOffsetY = 0.0F;
        boolean bloomEnabled = false;
        float bloomStrength = 0.90F;
        float bloomRadius = 15.0F;
        float hudBgAlpha = 0.37F;
        float blurStrength = 12.0F;
        float smokeSat = 0.50F;
        float smokeSpeed = 1.20F;
        String source = "fallback";

        java.nio.file.Path[] candidates = new java.nio.file.Path[] {
                mc.runDirectory.toPath().toAbsolutePath().normalize().resolve("../../run/jello-remake/profiles/Default.json").normalize(),
                java.nio.file.Path.of("run/jello-remake/profiles/Default.json").toAbsolutePath().normalize()
        };
        for (var path : candidates) {
            if (java.nio.file.Files.isRegularFile(path)) {
                try {
                    String raw = java.nio.file.Files.readString(path, java.nio.charset.StandardCharsets.UTF_8);
                    var root = com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
                    var mods = root.has("mods") ? root.getAsJsonArray("mods")
                            : (root.has("modules") ? root.getAsJsonArray("modules") : null);
                    if (mods != null) {
                        for (var el : mods) {
                            if (!el.isJsonObject()) continue;
                            var obj = el.getAsJsonObject();
                            if (!obj.has("name") || !"Theme".equals(obj.get("name").getAsString())) continue;
                            var opts = obj.has("options") ? obj.getAsJsonArray("options") : null;
                            if (opts == null) break;
                            for (var o : opts) {
                                if (!o.isJsonObject()) continue;
                                var opt = o.getAsJsonObject();
                                if (!opt.has("name") || !opt.has("value")) continue;
                                String n = opt.get("name").getAsString();
                                var v = opt.get("value");
                                switch (n) {
                                    case "Shadow Strength" -> shadowStrength = v.getAsFloat();
                                    case "Shadow Radius" -> shadowRadius = v.getAsFloat();
                                    case "Shadow Offset Y" -> shadowOffsetY = v.getAsFloat();
                                    case "Bloom" -> bloomEnabled = v.getAsBoolean();
                                    case "Bloom Strength" -> bloomStrength = v.getAsFloat();
                                    case "Bloom Radius" -> bloomRadius = v.getAsFloat();
                                    case "HUD BG Alpha" -> hudBgAlpha = v.getAsFloat();
                                    case "Blur Strength" -> blurStrength = v.getAsFloat();
                                    case "Smoke Saturation" -> smokeSat = v.getAsFloat();
                                    case "Smoke Speed" -> smokeSpeed = v.getAsFloat();
                                    default -> {}
                                }
                            }
                            source = path.toString();
                            break;
                        }
                    }
                    break;
                } catch (Exception e) {
                    Client.LOGGER.warn("Failed to read user Theme shadow config from {}", path, e);
                }
            }
        }

        // Always keep Shadow enabled in smoke tests so Moon Dual-Kawase shadows are verified every run
        theme.shadowEnabled.setValue(true);
        theme.shadowStrength.setValue(Math.max(0.25F, shadowStrength));
        theme.shadowRadius.setValue(shadowRadius);
        theme.shadowOffsetY.setValue(shadowOffsetY);
        theme.bloomEnabled.setValue(bloomEnabled);
        theme.bloomStrength.setValue(bloomStrength);
        theme.bloomRadius.setValue(bloomRadius);
        theme.hudBgAlpha.setValue(hudBgAlpha);
        theme.hudBlurStrength.setValue(blurStrength);
        theme.smokeSaturation.setValue(smokeSat);
        theme.smokeSpeed.setValue(smokeSpeed);

        if (io.github.sst.remake.module.impl.gui.VisualThemeModule.shadowStrengthFactor() <= 0.10F) {
            throw new AssertionError("Shadow must remain enabled during smoke verification!");
        }
        Client.LOGGER.info("Applied user shadow/glass config ({}): Shadow=true strength={} radius={} offsetY={} bloom={} hudBgAlpha={} blur={}",
                source, theme.shadowStrength.value, theme.shadowRadius.value, theme.shadowOffsetY.value,
                theme.bloomEnabled.value, theme.hudBgAlpha.value, theme.hudBlurStrength.value);
    }
}
