package io.github.sst.remake.module.impl.render.effect;

import io.github.sst.remake.util.render.effect.EffectShader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;

import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

/** Simulation runs on client ticks, independent of frame rate and the server's time of day. */
public final class RainSurface {
    private static final int STEPS = 12;
    private static final int DROPS = 8;
    private static final String[] RING_NAMES = new String[STEPS + DROPS];
    private static final String[] AMPLITUDE_NAMES = new String[STEPS + DROPS];

    static {
        for (int i = 0; i < RING_NAMES.length; i++) {
            RING_NAMES[i] = "uRing[" + i + "]";
            AMPLITUDE_NAMES[i] = "uAmplitude[" + i + "]";
        }
    }

    private final Map<PlayerEntity, Footfall> players = new WeakHashMap<>();
    private final Ring[] rings = new Ring[STEPS + DROPS];
    private int stepIndex, dropIndex, tick;
    private float wetness;
    private ClientWorld world;

    private static final class Footfall {
        double x, z, distance;
        boolean grounded;

        Footfall(PlayerEntity player) {
            x = player.getX();
            z = player.getZ();
            grounded = player.isOnGround();
        }
    }

    private static final class Ring {
        final double x, y, z;
        final int start;
        final float radius;

        Ring(double x, double y, double z, int start, float radius) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.start = start;
            this.radius = radius;
        }
    }

    public void clear() {
        if (world == null) return;
        world = null;
        players.clear();
        Arrays.fill(rings, null);
        wetness = 0;
    }

    public boolean wet() {
        return wetness > .001F;
    }

    public void tick(ClientWorld current) {
        float rain = current.getRainGradient(1);
        if (current != world) {
            clear();
            world = current;
            wetness = rain;
        }
        tick++;
        wetness = rain > wetness ? Math.min(rain, wetness + .008F) : Math.max(rain, wetness - .0025F);
        if (!wet()) {
            if (!players.isEmpty()) players.clear();
            return;
        }
        Entity camera = MinecraftClient.getInstance().getCameraEntity();
        if (camera == null) return;
        for (AbstractClientPlayerEntity player : current.getPlayers()) {
            if (player.isSpectator() || player.isInvisible() || player.squaredDistanceTo(camera) > 32 * 32) {
                players.remove(player);
                continue;
            }
            Footfall foot = players.computeIfAbsent(player, Footfall::new);
            double dx = player.getX() - foot.x;
            double dz = player.getZ() - foot.z;
            double stride = Math.sqrt(dx * dx + dz * dz);
            if (!player.isOnGround() || stride > 2) {
                foot.distance = 0;
            } else {
                foot.distance += stride;
                if (!foot.grounded || foot.distance >= 1.45) {
                    float radius = !foot.grounded ? 1.65F : player.isSprinting() ? 1.1F : .82F;
                    rings[stepIndex] = new Ring(player.getX(), player.getY(), player.getZ(), tick, radius);
                    stepIndex = (stepIndex + 1) % STEPS;
                    foot.distance = 0;
                }
            }
            foot.x = player.getX();
            foot.z = player.getZ();
            foot.grounded = player.isOnGround();
        }
    }

    public void splash(ClientWorld source, double x, double y, double z) {
        if (source != world || !wet() || Math.random() >= .03) return;
        rings[STEPS + dropIndex] = new Ring(x, y, z, tick, .38F);
        dropIndex = (dropIndex + 1) % DROPS;
    }

    public void upload(EffectShader shader, double eyeX, double eyeY, double eyeZ, float partial) {
        int count = 0;
        for (Ring ring : rings) {
            if (ring == null) continue;
            float age = (tick - ring.start + partial) / (ring.radius < .5F ? 10 : 18);
            if (age < 0 || age >= 1) continue;
            shader.uniform4f(RING_NAMES[count], (float) (ring.x - eyeX), (float) (ring.y - eyeY),
                    (float) (ring.z - eyeZ), ring.radius * age);
            shader.uniform1f(AMPLITUDE_NAMES[count], ring.radius * (1 - age) * (1 - age));
            count++;
        }
        shader.uniform1i("uRingCount", count);
        shader.uniform1f("uWetness", wetness);
    }
}
