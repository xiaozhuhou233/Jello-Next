package io.github.sst.remake.smoke;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.render.MonetModule;
import io.github.sst.remake.setting.impl.*;
import io.github.sst.remake.util.monet.AlbumPalette;
import io.github.sst.remake.util.spotify.SpotifyRemote;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;

/** Isolated real world rendering fixture. No Spotify commands, user settings or saves. */
public final class MonetSmoke {
    private static volatile boolean ready;
    private static int step;
    private static long next;
    private static BufferedImage cover, other;
    private static final Preview remote = new Preview();
    private static class Preview implements SpotifyRemote {
        Track track = new Track(Status.IDLE);
        public Track poll() { return track; }
        public void send(Action action) { throw new AssertionError(); }
        public void seek(long ms) { throw new AssertionError(); }
        void set(BufferedImage art) {
            track = new Track(Status.CONNECTED, "Monet Preview", "Album palette", "", false, 0, 0, false, false, art);
        }
    }
    private static void setting(String mod, String key, Object value) {
        var module = Client.INSTANCE.moduleManager.getModule(mod);
        var option = module.settings.stream().filter(s -> key.equals(s.name)).findFirst().orElseThrow();
        if (option instanceof SliderSetting slider) slider.setValue((Float)value);
        else if (option instanceof ModeSetting mode) mode.setValue((String)value);
        else if (option instanceof BooleanSetting flag) flag.setValue((Boolean)value);
    }

    private static void shot(MinecraftClient mc, String name) {
        Client.LOGGER.info("Monet shot {} weight={} rain={} near={} haze={}", name, MonetModule.amount(),
                Integer.toHexString(MonetModule.color(AlbumPalette.Role.RAIN)),
                Integer.toHexString(MonetModule.color(AlbumPalette.Role.MIST)),
                Integer.toHexString(MonetModule.color(AlbumPalette.Role.HAZE)));
        ScreenshotRecorder.saveScreenshot(mc.runDirectory, name+".png", mc.getFramebuffer(), 1, m -> Client.LOGGER.info(m.getString()));
    }
    static void frame(MinecraftClient mc) {
        if (System.currentTimeMillis() < next || (step > 0 && !ready)) return;
        var manager = Client.INSTANCE.moduleManager;
        long wait = 1600;
        switch (step++) {
            case 0 -> {
                try {
                    File source = new File(mc.runDirectory, "../monet-preview/cover.img");
                    cover = ImageIO.read(source);
                    if (cover == null) throw new AssertionError("Missing local cover");
                } catch (Exception e) { throw new AssertionError(e); }
                other = new BufferedImage(80,80,BufferedImage.TYPE_INT_RGB);
                for (int x=0;x<80;x++) for(int y=0;y<80;y++)
                    other.setRGB(x,y,x < 55 ? 0xffc4853b : 0xff5f9961);
                Client.INSTANCE.moduleManager.getModule("Monet").setEnabled(true);
                mc.options.hudHidden = true;
                mc.options.pauseOnLostFocus = false;
                mc.player.setYaw(0); mc.player.setPitch(-3);
                var server = mc.getServer();
                var id = mc.player.getUuid();
                var origin = mc.player.getBlockPos().up(3);
                server.execute(() -> {
                    var world = server.getOverworld();
                    new Garden(world, origin).build();
                    server.getPlayerManager().getPlayer(id).requestTeleport(origin.getX()+.5, origin.getY()+1, origin.getZ()+.5);
                    ready = true;
                });
                wait = 2300;
            }
            case 1 -> {
                mc.player.setYaw(0); mc.player.setPitch(-3);
                setting("Monet","Color Boost",0F);
                setting("Weather","Weather","Rain");
                setting("Weather","Time",18.9F);
                setting("WorldEffect","Rain Reflections",true);
                setting("WorldEffect","Reflection Quality","Cinematic SSR");
                setting("WorldEffect","Fog Blur",true);
                setting("WorldEffect","Fog Distance",14F);
                setting("WorldEffect","Fog Fade",38F);
                setting("WorldEffect","Fog Tint",.78F);
                setting("WorldEffect","Floating Fog",true);
                setting("WorldEffect","Drift Density",47F);
                setting("WorldEffect","Haze Filter",true);
                setting("WorldEffect","Haze Intensity",.43F);
                setting("WorldEffect","Overexposure",.36F);
                setting("WorldEffect","Dispersion",.18F);
                setting("WorldEffect","Haze Softness",.38F);
                setting("WorldEffect","White Drizzle",true);
                setting("WorldEffect","Drizzle Density",125F);
                setting("WorldEffect","Weather Color",true);
                for (String n : new String[]{"Weather","WorldEffect","Monet"})
                    manager.getModule(n).setEnabled(true);
                Client.INSTANCE.musicProcessor.selectSpotify(remote);
                wait = 5000;
            }
            case 2 -> {
                shot(mc, "manual");
                remote.set(cover);
                wait = 3400;
            }
            case 3 -> {
                shot(mc, "original");
                setting("Monet","Color Boost",50F);
                wait = 800;
            }
            case 4 -> {
                shot(mc, "album");
                if (MonetModule.amount() != 1 || MonetModule.color(AlbumPalette.Role.RAIN) !=
                        AlbumPalette.boost(AlbumPalette.extract(cover).color(AlbumPalette.Role.RAIN), 50)) throw new AssertionError("Palette not applied");
                remote.set(other);
                wait = 1270;
            }
            case 5 -> { shot(mc, "mid"); wait = 1700; }
            case 6 -> {
                shot(mc, "amber");
                if (MonetModule.color(AlbumPalette.Role.RAIN) != AlbumPalette.boost(AlbumPalette.extract(other).color(AlbumPalette.Role.RAIN), 50))
                    throw new AssertionError("Transition failed");
                remote.set(cover);
                setting("Weather","Time",16.2F);
                mc.player.setYaw(12); mc.player.setPitch(3);
                wait = 3150;
            }
            case 7 -> {
                shot(mc, "afternoon");
                setting("WorldEffect","White Drizzle",false);
                setting("WorldEffect","Reflection Quality","Classic");
                mc.player.setYaw(0); mc.player.setPitch(-3);
            }
            case 8 -> {
                shot(mc, "vanilla-rain");
                setting("WorldEffect","Haze Intensity",.9F);
                setting("WorldEffect","Overexposure",.85F);
                setting("WorldEffect","Dispersion",.85F);
                setting("WorldEffect","Haze Softness",.85F);
                setting("WorldEffect","Drift Density",58F);
                setting("WorldEffect","Fog Tint",.5F);
                setting("WorldEffect","Fog Distance",24F);
                setting("WorldEffect","Fog Fade",48F);
            }
            case 9 -> {
                shot(mc, "defaults");
                mc.options.hudHidden = false;
                mc.send(() -> new io.github.sst.remake.event.impl.window.KeyEvent(mc.getWindow().getHandle(),
                        org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT, 0, 1, 0).call());
            }
            case 10 -> {
                var gui = (io.github.sst.remake.gui.screen.clickgui.ClickGuiScreen) Client.INSTANCE.screenProcessor.currentScreen;
                var player = gui.musicPlayer;
                player.setX(430);
                player.setY(55);
                player.setDraggable(true);
                player.requestFocus();
                player.showSpotify(remote);
            }
            case 11 -> {
                shot(mc, "panel");
                mc.send(() -> mc.setScreen(null));
                manager.getModule("Monet").setEnabled(false);
                wait = 2900;
            }
            case 12 -> {
                if (MonetModule.amount() != 0) throw new AssertionError("Manual tint not restored");
                Client.INSTANCE.musicProcessor.selectSpotify(null);
                mc.options.hudHidden = false;
                mc.send(() -> mc.disconnect(net.minecraft.client.world.ClientWorld.QUITTING_MULTIPLAYER_TEXT));
            }
            default -> mc.scheduleStop();
        }
        next = System.currentTimeMillis() + wait;
    }

    private record Garden(ServerWorld world, BlockPos origin) {
        private void put(int x, int y, int z, Block b) {
            var state = b.getDefaultState();
            if (b instanceof LeavesBlock) state = state.with(LeavesBlock.PERSISTENT, true);
            world.setBlockState(origin.add(x,y,z), state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        }
        private void tree(int x, int z, int h, boolean pink, Random random) {
            Block leaves = pink ? Blocks.CHERRY_LEAVES : Blocks.SPRUCE_LEAVES;
            for (int y=1; y<=h; y++) put(x,y,z,Blocks.DARK_OAK_LOG);
            if (pink) {
                for(int k=-1;k<=1;k++) {
                    int top=h-random.nextInt(3);
                    for(int a=1;a<=3;a++) put(x+k*a,top-3+a,z+k,Blocks.CHERRY_LOG);
                    for(int a=-3;a<=3;a++) for(int b=-3;b<=3;b++) for(int c=-1;c<=2;c++)
                        if(a*a+b*b+3*c*c<9+random.nextInt(6)) put(x+k*3+a,top+c,z+k+b,leaves);
                }
            } else for(int y=3;y<h+3;y++) {
                double radius=(h+3-y)*.28+.3+(y%3==0?.55:0);
                for(int a=-4;a<=4;a++) for(int b=-4;b<=4;b++)
                    if(a*a+b*b<radius*radius && (a!=0 || b!=0 || y>h)) put(x+a,y,z+b,leaves);
            }
        }
        void build() {
            var random = new Random(853);
            for(int x=-28;x<=28;x++) for(int z=-6;z<55;z++) {
                int ax=Math.abs(x);
                Block ground = ax<4 ? (random.nextInt(5)==0 ? Blocks.ANDESITE : Blocks.STONE_BRICKS)
                        : ax==4 ? Blocks.POLISHED_ANDESITE : ax<9 ? Blocks.WATER : Blocks.MOSS_BLOCK;
                if (ax>=5 && ax<=8) put(x,-1,z,Blocks.DEEPSLATE_TILES);
                put(x,0,z,ground);
                if(ax==4 && z%5!=0) put(x,1,z,Blocks.DEEPSLATE_TILE_SLAB);
                if(ax==4 && z%5==0) {
                    put(x,1,z,Blocks.POLISHED_DEEPSLATE);
                    put(x,2,z,Blocks.LANTERN);
                }
            }
            for(int s:new int[]{-1,1}) {
                for(int i=0;i<33;i++) tree(s*(12+random.nextInt(16)),random.nextInt(53),6+random.nextInt(10),false,random);
                for(int z:new int[]{7,19,32,46}) tree(s*10,z,6+random.nextInt(3),true,random);
                for(int z:new int[]{10,26,40}) {
                    for(int y=1;y<=4;y++) put(5*s,y,z,Blocks.DARK_OAK_FENCE);
                    put(4*s,4,z,Blocks.DARK_OAK_FENCE);
                    put(4*s,3,z,Blocks.SHROOMLIGHT);
                }
            }
            for(int z:new int[]{15,29,43}) {
                for(int x=-6;x<=6;x++) {
                    int a=Math.abs(x);
                    if(a==3) for(int y=1;y<=7;y++) put(x,y,z,y<3 ? Blocks.POLISHED_BLACKSTONE : Blocks.RED_CONCRETE);
                    if (a<=4) put(x,5,z,Blocks.RED_CONCRETE);
                    if (a<=5) put(x,7,z,Blocks.RED_CONCRETE);
                    if (a==0) put(x,6,z,Blocks.POLISHED_BLACKSTONE);
                    for(int b=-1;b<=1;b++) put(x,8,z+b,a>=5 ? Blocks.POLISHED_BLACKSTONE : Blocks.BLACKSTONE_SLAB);
                    if(a==6) put(x,9,z,Blocks.BLACKSTONE_SLAB);
                    if(a==2) put(x,4,z,Blocks.SHROOMLIGHT);
                }
            }
        }
    }
}
