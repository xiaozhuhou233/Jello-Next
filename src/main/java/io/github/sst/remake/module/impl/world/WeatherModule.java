package io.github.sst.remake.module.impl.world;

import io.github.sst.remake.data.bus.Subscribe;
import io.github.sst.remake.event.impl.game.EndTickEvent;
import io.github.sst.remake.event.impl.game.net.ReceivePacketEvent;
import io.github.sst.remake.event.impl.game.world.LoadWorldEvent;
import io.github.sst.remake.module.Category;
import io.github.sst.remake.module.Module;
import io.github.sst.remake.setting.impl.BooleanSetting;
import io.github.sst.remake.setting.impl.ModeSetting;
import io.github.sst.remake.setting.impl.SliderSetting;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;

import java.util.Random;

/**
 * Client-side Clear, Rain, Snow, and Thunder weather overrides with independent
 * Rain, Snow, and Thunder intensity controls plus Time and Lightning settings.
 */
public class WeatherModule extends Module {
    private static WeatherModule instance;

    public final ModeSetting mode = new ModeSetting("Weather", "Client-side weather", 0, "Clear", "Rain", "Snow", "Thunder");
    public final SliderSetting rainStrength = new SliderSetting("Rain Strength", "Rain intensity (up to 2x downpour)", 1.0F, 0.0F, 2.0F, 0.05F);
    public final SliderSetting snowStrength = new SliderSetting("Snow Strength", "Snowfall intensity (up to 2x blizzard, works in all biomes)", 1.0F, 0.0F, 2.0F, 0.05F);
    public final SliderSetting thunderStrength = new SliderSetting("Thunder Strength", "Thunder & storm intensity (up to 2x)", 1.0F, 0.0F, 2.0F, 0.05F);
    private final BooleanSetting ignoreServerWeather = new BooleanSetting("Ignore Server Weather", "Cancel server weather updates while active", true);
    private final ModeSetting timePreset = new ModeSetting("Time Preset", "Quick client time preset", 0,
            "Custom", "Sunrise", "Noon", "Sunset", "Midnight");
    private final SliderSetting time = new SliderSetting("Time", "Client time of day in hours, 0 = Vanilla", 0.0F, 0.0F, 24.0F, 0.3F)
            .hide(() -> !timePreset.value.equals("Custom"));
    private final SliderSetting timeSpeed = new SliderSetting("Time Speed", "Animated day-cycle speed, 0 = locked", 0.0F, 0.0F, 5.0F, 0.1F);
    private final ModeSetting lightning = new ModeSetting("Lightning", "Client-side lightning strikes", 0,
            "Disabled", "Vanilla", "Uncommon", "Common", "Frequent", "Intense", "Chaotic");

    private static final Random RANDOM = new Random();

    private ClientWorld trackedWorld;
    private boolean captured;
    private float savedRain;
    private float savedThunder;
    private boolean savedRaining;
    private boolean timeCaptured;
    private long savedWorldTime;
    private long savedTimeOfDay;
    private double animatedTimeTicks;
    private long lastThunder;

    public WeatherModule() {
        super("Weather", "Client-side Clear, Rain, Snow, Thunder, time and lightning.", Category.WORLD_RENDER);
        instance = this;
    }

    /** Returns forced precipitation type for WeatherRendering so Snow/Rain work in every biome. */
    public static Biome.Precipitation forcedPrecipitation() {
        if (instance == null || !instance.enabled) return null;
        return switch (instance.mode.value) {
            case "Rain" -> Biome.Precipitation.RAIN;
            case "Snow" -> Biome.Precipitation.SNOW;
            case "Thunder" -> (instance.snowStrength.value > 0.01F && instance.rainStrength.value <= 0.01F)
                    ? Biome.Precipitation.SNOW : Biome.Precipitation.RAIN;
            default -> null;
        };
    }

    /** Scales rendered rain or snow piece intensity by the configured strength slider (0..2x). */
    public static float scalePrecipitationIntensity(float originalIntensity, boolean snow) {
        if (instance == null || !instance.enabled) return originalIntensity;
        if ("Clear".equals(instance.mode.value)) return 0.0F;
        if (snow) {
            return MathHelper.clamp(instance.snowStrength.value, 0.0F, 2.0F);
        }
        return MathHelper.clamp(instance.rainStrength.value, 0.0F, 2.0F);
    }

    @Override
    public void onEnable() {
        trackedWorld = null;
        captured = false;
        timeCaptured = false;
    }

    @Subscribe
    public void onLoadWorld(LoadWorldEvent event) {
        trackedWorld = null;
        captured = false;
        timeCaptured = false;
    }

    @Subscribe
    public void onTick(EndTickEvent event) {
        ClientWorld world = client.world;
        if (world == null) {
            trackedWorld = null;
            captured = false;
            timeCaptured = false;
            return;
        }
        if (world != trackedWorld) {
            trackedWorld = world;
            savedRain = world.getRainGradient(1.0F);
            savedThunder = world.getThunderGradient(1.0F);
            savedRaining = world.getLevelProperties().isRaining();
            captured = true;
            timeCaptured = false;
        }
        if (!world.canHaveWeather()) return;
        var properties = world.getLevelProperties();
        switch (mode.value) {
            case "Clear" -> {
                properties.setRaining(false);
                world.setRainGradient(0.0F);
                world.setThunderGradient(0.0F);
            }
            case "Rain" -> {
                boolean active = rainStrength.value > 0.0F;
                properties.setRaining(active);
                world.setRainGradient(Math.min(1.0F, rainStrength.value));
                world.setThunderGradient(0.0F);
            }
            case "Snow" -> {
                boolean active = snowStrength.value > 0.0F;
                properties.setRaining(active);
                world.setRainGradient(Math.min(1.0F, snowStrength.value));
                world.setThunderGradient(0.0F);
            }
            default -> {
                float precip = Math.max(rainStrength.value, snowStrength.value);
                properties.setRaining(precip > 0.0F || thunderStrength.value > 0.0F);
                world.setRainGradient(Math.min(1.0F, precip));
                world.setThunderGradient(Math.min(1.0F, thunderStrength.value));
                if (thunderStrength.value > 1.05F && RANDOM.nextFloat() < (thunderStrength.value - 1.0F) * 0.045F) {
                    world.setLightningTicksLeft(2);
                }
            }
        }
        applyTime(world);
        strike(world);
    }

    private boolean isCustomTimeActive() {
        return !timePreset.value.equals("Custom") || time.value > 0.0F || timeSpeed.value > 0.0F;
    }

    private float resolvedTimeHours() {
        return switch (timePreset.value) {
            case "Sunrise" -> 6.0F;
            case "Noon" -> 12.0F;
            case "Sunset" -> 18.2F;
            case "Midnight" -> 24.0F;
            default -> time.value;
        };
    }

    private void applyTime(ClientWorld world) {
        if (!isCustomTimeActive()) {
            restoreTime(world);
            return;
        }
        var properties = world.getLevelProperties();
        if (!timeCaptured) {
            savedWorldTime = properties.getTime();
            savedTimeOfDay = properties.getTimeOfDay();
            float hours = resolvedTimeHours();
            animatedTimeTicks = hours > 0.0F
                    ? Math.floorMod(Math.round((hours - 6.0F) * 1000.0D), 24000L)
                    : Math.floorMod(savedTimeOfDay, 24000L);
            timeCaptured = true;
        }
        long target;
        if (timeSpeed.value > 0.0F) {
            animatedTimeTicks = (animatedTimeTicks + timeSpeed.value * 20.0D) % 24000.0D;
            target = Math.floorMod(Math.round(animatedTimeTicks), 24000L);
        } else {
            float hours = resolvedTimeHours();
            target = Math.floorMod(Math.round((hours - 6.0F) * 1000.0D), 24000L);
            animatedTimeTicks = target;
        }
        world.setTime(properties.getTime(), target, false);
    }

    private void restoreTime(ClientWorld world) {
        if (!timeCaptured) return;
        timeCaptured = false;
        world.setTime(savedWorldTime, savedTimeOfDay, true);
    }

    private void strike(ClientWorld world) {
        if ("Disabled".equals(lightning.value) || client.player == null || client.isPaused()) return;
        int centerX = MathHelper.floor(client.player.getX()) >> 4;
        int centerZ = MathHelper.floor(client.player.getZ()) >> 4;
        int strikes = 0;
        int maxStrikes = ("Thunder".equals(mode.value) && thunderStrength.value > 1.0F)
                ? Math.round(8.0F * thunderStrength.value) : 8;
        for (int dz = -4; dz <= 4; dz++) {
            for (int dx = -4; dx <= 4; dx++) {
                int chunkX = centerX + dx;
                int chunkZ = centerZ + dz;
                if (!world.getChunkManager().isChunkLoaded(chunkX, chunkZ)) continue;
                if (!shouldStrike()) continue;
                int x = chunkX * 16 + RANDOM.nextInt(16);
                int z = chunkZ * 16 + RANDOM.nextInt(16);
                int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);
                if (y <= world.getBottomY()) continue;
                BlockPos pos = new BlockPos(x, y, z);
                if (!world.isSkyVisibleAllowingSea(pos)) continue;
                LightningEntity bolt = new LightningEntity(EntityType.LIGHTNING_BOLT, world);
                bolt.refreshPositionAfterTeleport(x + 0.5D, y, z + 0.5D);
                world.addEntity(bolt);
                long now = System.currentTimeMillis();
                long minSoundGap = thunderStrength.value > 1.0F ? 140L : 250L;
                if (Math.abs(now - lastThunder) > minSoundGap) {
                    world.playSoundClient(x + 0.5D, y, z + 0.5D, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER,
                            SoundCategory.WEATHER, 10.0F, 0.8F + RANDOM.nextFloat() * 0.2F, false);
                    lastThunder = now;
                }
                if (++strikes >= maxStrikes) return;
            }
        }
    }

    private boolean shouldStrike() {
        double scale = "Thunder".equals(mode.value)
                ? Math.max(0.05D, thunderStrength.value > 1.0F ? thunderStrength.value * thunderStrength.value : thunderStrength.value)
                : 1.0D;
        double baseProb = switch (lightning.value) {
            case "Vanilla" -> 0.00001D;
            case "Uncommon" -> 0.0001D;
            case "Common" -> 0.001D;
            case "Frequent" -> 0.01D;
            case "Intense" -> 0.1D;
            case "Chaotic" -> 0.7D;
            default -> 0.0D;
        };
        return baseProb > 0.0D && Math.random() < Math.min(0.95D, baseProb * scale);
    }

    @Subscribe
    public void onReceivePacket(ReceivePacketEvent event) {
        if (isCustomTimeActive() && event.packet instanceof WorldTimeUpdateS2CPacket) {
            event.cancel();
            return;
        }
        if (!ignoreServerWeather.value || !(event.packet instanceof GameStateChangeS2CPacket packet)) return;
        var reason = packet.getReason();
        if (reason == GameStateChangeS2CPacket.RAIN_STARTED
                || reason == GameStateChangeS2CPacket.RAIN_STOPPED
                || reason == GameStateChangeS2CPacket.RAIN_GRADIENT_CHANGED
                || reason == GameStateChangeS2CPacket.THUNDER_GRADIENT_CHANGED) {
            event.cancel();
        }
    }

    @Override
    public void onDisable() {
        if (client.world != null && client.world == trackedWorld) {
            restoreTime(client.world);
            if (captured) {
                client.world.getLevelProperties().setRaining(savedRaining);
                client.world.setRainGradient(savedRain);
                client.world.setThunderGradient(savedThunder);
            }
        }
        trackedWorld = null;
        captured = false;
        timeCaptured = false;
    }
}
