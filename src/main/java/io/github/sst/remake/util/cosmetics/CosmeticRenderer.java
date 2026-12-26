package io.github.sst.remake.util.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.sst.remake.Client;
import io.github.sst.remake.storage.impl.CosmeticStorage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * Renders equipped Lunar cosmetics on the local player:
 *  - cloaks: animated sprite-sheet quad on the back (sways with walking/falling)
 *  - wings / headwear / pets: Bedrock geometry + Molang animations attached to
 *    the player skeleton (bipedHead / bipedBody / player_root)
 *  - companions: Bedrock model standing next to the player with state-driven
 *    animations (follow / playful wander)
 *  - default OBJ headwear (bandannas, glasses, early hats): static mesh + animated texture
 */
public final class CosmeticRenderer {
    private CosmeticRenderer() {
    }

    private static final float DEG = (float) (Math.PI / 180.0D);
    private static final String[] BEDROCK_ORDER = {"wings", "headwear", "pets", "companions"};

    private static final class SlotState {
        String slug;
        CosmeticDefinition def;
        long startNs;
        String animName;
        long animStartNs;
        long lastTickRandomWorldTime = Long.MIN_VALUE;
        int cachedTickRandomInt = 0;
        // Smooth pose blend across state transitions (e.g. idle <-> moving) so wings never pop/twitch
        float[] prevRot;
        float[] prevPos;
        float[] prevScale;
        long transitionStartNs;
        Molang.Context molang = new Molang.Context();
        BedrockModel model;
        ObjModel obj;
        Map<String, BedrockAnimation.Animation> animations = java.util.Collections.emptyMap();
    }

    private static final Map<String, SlotState> STATES = new HashMap<>();

    // smoothed player context (c.*)
    private static long lastFrameNs;
    private static long lastWorldTime = Long.MIN_VALUE;
    private static int lastPlayerId = -1;
    private static double smLocalX, smLocalY, smLocalZ, smGroundSpeed, smYVel, smFlying;
    private static double afkTimer;
    private static double distanceMoved;

    // dynamic cloak cloth physics state
    private static float lastBodyYaw = Float.NaN;
    private static double smYawTurnVel = 0.0D;
    private static float cloakPitchSm = 0.14F;
    private static float cloakSwaySm = 0.0F;
    private static float cloakTwistSm = 0.0F;
    private static float cloakSneakSm = 0.0F;
    private static float cloakWavePhase = 0.0F;
    private static float cloakWaveAmpSm = 0.055F;

    private static final java.util.Set<String> FAILED_SLUGS = new java.util.HashSet<>();

    /** Called from the LivingEntityRenderer mixin right after the vanilla player model is submitted. */
    public static boolean render(PlayerEntityRenderState state, MatrixStack matrices,
                                 OrderedRenderCommandQueue queue, int light, int overlay, int color) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || mc.world == null || state == null) return false;
        if (state.id != mc.player.getId()) return false;
        Client client = Client.INSTANCE;
        if (client == null || client.cosmeticStorage == null) return false;
        CosmeticStorage storage = client.cosmeticStorage;
        CosmeticLibrary.INSTANCE.ensureLoaded();

        updatePlayerContext(mc, state);

        long now = System.nanoTime();
        for (String cat : CosmeticLibrary.CATEGORIES) {
            String slug = storage.get(cat);
            if (slug == null) {
                STATES.remove(cat);
                continue;
            }
            CosmeticDefinition def = CosmeticLibrary.INSTANCE.bySlug(cat, slug);
            if (def == null || !def.category.equals(cat) || def.textureId == null) {
                STATES.remove(cat);
                continue;
            }
            SlotState st = STATES.get(cat);
            if (st == null || !slug.equals(st.slug)) {
                try {
                    st = new SlotState();
                    st.slug = slug;
                    st.def = def;
                    st.startNs = now;
                    st.animStartNs = now;
                    st.molang = new Molang.Context();
                    st.model = CosmeticLibrary.INSTANCE.bedrock(def);
                    st.obj = CosmeticLibrary.INSTANCE.obj(def);
                    st.animations = CosmeticLibrary.INSTANCE.animations(def);
                    STATES.put(cat, st);
                } catch (Throwable t) {
                    if (FAILED_SLUGS.add(cat + ":" + slug)) {
                        Client.LOGGER.warn("Failed to prepare cosmetic {}/{}", cat, slug, t);
                    }
                    STATES.remove(cat);
                }
            }
        }
        if (STATES.isEmpty()) return false;

        float headYawRad = state.relativeHeadYaw * DEG;
        float headPitchRad = state.pitch * DEG;
        long worldTicks = mc.world.getTime();

        matrices.push();
        try {
            // Undo the fixed model-space tail (translate(0,-1.501,0) * scale(-1,-1,1)) and
            // insert blocks (BOBJ) / pixels (Bedrock, scaled 1/16 with flipped Z) space.
            matrices.translate(0.0F, 1.501F, 0.0F);
            matrices.scale(-1.0F, -1.0F, 1.0F);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotation((float) Math.PI));

            SlotState cloak = STATES.get("cloaks");
            if (cloak != null && cloak.def.isCloak() && cloak.def.textureId != null) {
                try {
                    drawCloak(cloak, state, mc, matrices, queue, worldTicks, light, overlay, color);
                } catch (Throwable t) {
                    if (FAILED_SLUGS.add("cloaks:" + cloak.slug)) {
                        Client.LOGGER.warn("Failed to render cloak {}", cloak.slug, t);
                    }
                }
            }

            boolean anyModel = false;
            for (String cat : BEDROCK_ORDER) {
                SlotState st = STATES.get(cat);
                if (st != null && st.def.textureId != null
                        && ((st.def.isBedrock() && st.model != null) || (st.def.isObj() && st.obj != null))) {
                    anyModel = true;
                    break;
                }
            }
            if (anyModel) {
                matrices.push();
                try {
                    // Bedrock pixel space (Y up, feet origin, facing -Z) -> BOBJ-aligned block space.
                    matrices.scale(1.0F / 16.0F, 1.0F / 16.0F, -1.0F / 16.0F);
                    for (String cat : BEDROCK_ORDER) {
                        SlotState st = STATES.get(cat);
                        if (st == null || st.def.textureId == null) continue;
                        try {
                            if (st.def.isBedrock() && st.model != null) {
                                drawBedrock(st, cat, state, mc, matrices, queue, worldTicks, light, overlay, color,
                                        headYawRad, headPitchRad);
                            } else if (st.def.isObj() && st.obj != null) {
                                drawObj(st, matrices, queue, worldTicks, light, overlay, color, headYawRad, headPitchRad);
                            }
                        } catch (Throwable t) {
                            if (FAILED_SLUGS.add(cat + ":" + st.slug)) {
                                Client.LOGGER.warn("Failed to render cosmetic {}/{}", cat, st.slug, t);
                            }
                        }
                    }
                } finally {
                    matrices.pop();
                }
            }
        } finally {
            matrices.pop();
        }
        return true;
    }

    // ------------------------------------------------------------- debug

    /** Number of cosmetic categories the renderer currently has active for the local player. */
    public static int activeSlotCount() {
        return STATES.size();
    }

    public static boolean isSlotActive(String category) {
        return STATES.containsKey(category);
    }

    /** Debug summary: category=slug[:anim@seconds] for active slots. */
    public static String activeSummary() {
        StringBuilder sb = new StringBuilder();
        long now = System.nanoTime();
        for (String cat : CosmeticLibrary.CATEGORIES) {
            SlotState st = STATES.get(cat);
            if (st == null) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(cat).append('=').append(st.slug);
            if (st.animName != null) {
                sb.append(':').append(st.animName).append('@')
                        .append(String.format(java.util.Locale.ROOT, "%.2f", (now - st.animStartNs) / 1_000_000_000.0D));
            }
        }
        return sb.toString();
    }

    /** Clears renderer session state (used by smoke tests when swapping the world). */
    public static void resetSession() {
        STATES.clear();
        lastFrameNs = 0L;
        lastWorldTime = Long.MIN_VALUE;
        lastPlayerId = -1;
        smLocalX = smLocalY = smLocalZ = smGroundSpeed = smYVel = smFlying = 0.0D;
        afkTimer = 0.0D;
        distanceMoved = 0.0D;
        lastBodyYaw = Float.NaN;
        smYawTurnVel = 0.0D;
        cloakPitchSm = 0.14F;
        cloakSwaySm = 0.0F;
        cloakTwistSm = 0.0F;
        cloakSneakSm = 0.0F;
        cloakWavePhase = 0.0F;
        cloakWaveAmpSm = 0.055F;
    }

    // ------------------------------------------------------------- context

    private static void updatePlayerContext(MinecraftClient mc, PlayerEntityRenderState state) {
        long now = System.nanoTime();
        long worldTime = mc.world.getTime();
        int playerId = mc.player.getId();
        double dt = lastFrameNs == 0L ? 0.05D : (now - lastFrameNs) / 1_000_000_000.0D;
        dt = Math.max(0.002D, Math.min(0.2D, dt));
        lastFrameNs = now;

        if (worldTime != lastWorldTime || playerId != lastPlayerId) {
            if (lastWorldTime != Long.MIN_VALUE && worldTime < lastWorldTime) {
                // world changed / reloaded
                afkTimer = 0.0D;
                distanceMoved = 0.0D;
                smLocalX = smLocalY = smLocalZ = smGroundSpeed = smYVel = smFlying = 0.0D;
            }
            lastWorldTime = worldTime;
            lastPlayerId = playerId;
        }

        var player = mc.player;
        var vel = player.getVelocity();
        double vx = vel.x * 20.0D;
        double vy = vel.y * 20.0D;
        double vz = vel.z * 20.0D;
        double speed = Math.hypot(vx, vz);
        float bodyYaw = player.getBodyYaw() * DEG;
        double sin = Math.sin(bodyYaw);
        double cos = Math.cos(bodyYaw);
        double localX = -vx * cos - vz * sin;
        double localZ = -vx * sin + vz * cos;

        double blend = 1.0D - Math.exp(-dt * 8.0D);
        smLocalX += (localX - smLocalX) * blend;
        smLocalY += (vy - smLocalY) * blend;
        smLocalZ += (localZ - smLocalZ) * blend;
        smGroundSpeed += (speed - smGroundSpeed) * blend;
        smYVel += (vy - smYVel) * blend;
        boolean flying = player.getAbilities().flying || player.isGliding();
        smFlying += ((flying ? 1.0D : 0.0D) - smFlying) * blend;

        // Track body-yaw angular velocity for dynamic cloak lateral swing & ribbon twist
        float rawBodyYaw = player.getBodyYaw();
        if (Float.isNaN(lastBodyYaw)) {
            lastBodyYaw = rawBodyYaw;
        }
        float dYaw = rawBodyYaw - lastBodyYaw;
        while (dYaw > 180.0F) dYaw -= 360.0F;
        while (dYaw < -180.0F) dYaw += 360.0F;
        lastBodyYaw = rawBodyYaw;
        double yawRate = Math.max(-420.0D, Math.min(420.0D, dYaw / dt));
        double turnBlend = 1.0D - Math.exp(-dt * 10.0D);
        smYawTurnVel += (yawRate - smYawTurnVel) * turnBlend;

        // Update dynamic cape cloth spring state
        // Note: in updatePlayerContext, localZ = -vx*sin + vz*cos is POSITIVE when moving forward,
        // localX = -vx*cos - vz*sin is POSITIVE when strafing right.
        double forwardSpeed = Math.max(0.0D, smLocalZ);
        double backwardSpeed = Math.max(0.0D, -smLocalZ);
        double fallSpeed = Math.max(-2.5D, Math.min(14.0D, -smYVel));
        float sneakTarget = player.isSneaking() ? 1.0F : 0.0F;
        float walkBob = (float) Math.abs(Math.sin(state.limbSwingAnimationProgress * 0.6662F)) * state.limbSwingAmplitude * 0.22F;

        float targetPitch = 0.13F
                + (float) Math.min(0.88D, forwardSpeed * 0.155D)
                - (float) Math.min(0.07D, backwardSpeed * 0.04D)
                + (float) Math.max(-0.14D, Math.min(0.72D, fallSpeed * 0.085D))
                + walkBob
                + sneakTarget * 0.34F
                + (float) (smFlying * 0.28D);
        targetPitch = Math.max(0.06F, Math.min(1.42F, targetPitch));

        float targetSway = (float) Math.max(-0.46D, Math.min(0.46D,
                smLocalX * 0.065D - smYawTurnVel * 0.0022D));
        float targetTwist = (float) Math.max(-0.24D, Math.min(0.24D,
                -smYawTurnVel * 0.0014D + smLocalX * 0.025D));

        double clothBlend = 1.0D - Math.exp(-dt * 9.5D);
        cloakPitchSm += (float) ((targetPitch - cloakPitchSm) * clothBlend);
        cloakSwaySm += (float) ((targetSway - cloakSwaySm) * clothBlend);
        cloakTwistSm += (float) ((targetTwist - cloakTwistSm) * clothBlend);
        cloakSneakSm += (float) ((sneakTarget - cloakSneakSm) * (1.0D - Math.exp(-dt * 14.0D)));

        double airFlow = Math.min(1.0D, (smGroundSpeed * 0.17D) + Math.max(0.0D, fallSpeed * 0.09D) + smFlying * 0.45D);
        float waveFreq = (float) (3.1D + airFlow * 8.2D);
        float targetWaveAmp = (float) (0.048D + airFlow * 0.145D);
        cloakWaveAmpSm += (float) ((targetWaveAmp - cloakWaveAmpSm) * clothBlend);
        cloakWavePhase = (float) ((cloakWavePhase + dt * waveFreq) % (Math.PI * 200.0D));

        boolean moving = speed > 0.08D;
        if (player.input != null) {
            var mv = player.input.getMovementInput();
            if (mv != null && mv.x * mv.x + mv.y * mv.y > 1.0E-4F) moving = true;
        }
        if (moving) {
            afkTimer = 0.0D;
        } else {
            afkTimer += dt;
        }
        distanceMoved += speed * dt;
    }

    private static void fillContext(SlotState st, String category, MinecraftClient mc,
                                    PlayerEntityRenderState state) {
        Molang.Context ctx = st.molang;
        ctx.lifeTime = (System.nanoTime() - st.startNs) / 1_000_000_000.0D;

        // cosmetic options (extra.cosmetic_options -> option.<id>)
        ctx.options.clear();
        JsonObject extra = st.def.extra;
        if (extra != null && extra.has("cosmetic_options") && extra.get("cosmetic_options").isJsonArray()) {
            JsonArray opts = extra.getAsJsonArray("cosmetic_options");
            for (JsonElement el : opts) {
                if (!el.isJsonObject()) continue;
                JsonObject o = el.getAsJsonObject();
                if (!o.has("id")) continue;
                String id = o.get("id").getAsString().toLowerCase(java.util.Locale.ROOT);
                double def = o.has("default") && o.get("default").isJsonPrimitive()
                        ? o.get("default").getAsDouble() : 0.0D;
                ctx.options.put(id, def);
            }
        }
        if (!ctx.options.containsKey("hide_platform")) ctx.options.put("hide_platform", 0.0D);

        var player = mc.player;
        var vel = player.getVelocity();
        double vx = vel.x * 20.0D;
        double vy = vel.y * 20.0D;
        double vz = vel.z * 20.0D;
        double speed = Math.hypot(vx, vz);
        boolean moving = speed > 0.08D;
        float bodyYaw = player.getBodyYaw() * DEG;
        double sin = Math.sin(bodyYaw);
        double cos = Math.cos(bodyYaw);

        ctx.tickDelta = 0.05D;
        ctx.setQuery("is_crouching", player.isSneaking() ? 1.0D : 0.0D);
        ctx.setQuery("is_swimming", player.isSwimming() ? 1.0D : 0.0D);
        ctx.setQuery("is_elytra_flying", player.isGliding() ? 1.0D : 0.0D);
        ctx.setQuery("is_flying", player.getAbilities().flying ? 1.0D : 0.0D);
        ctx.setQuery("is_in_water", player.isTouchingWater() ? 1.0D : 0.0D);
        ctx.setQuery("is_in_gui", mc.currentScreen != null ? 1.0D : 0.0D);
        ctx.setQuery("is_in_preview_model", 0.0D);
        ctx.setQuery("is_raining", mc.world.isRaining() ? 1.0D : 0.0D);
        ctx.setQuery("is_moving", moving ? 1.0D : 0.0D);
        ctx.setQuery("is_sprinting", player.isSprinting() ? 1.0D : 0.0D);
        ctx.setQuery("is_running", player.isSprinting() ? 1.0D : 0.0D);
        ctx.setQuery("absolute_speed", speed);
        ctx.setQuery("ground_speed", speed);
        ctx.setQuery("distance_from_surface", 0.0D);
        ctx.setQuery("body_y_rotation", player.getBodyYaw());
        ctx.setQuery("head_y_rotation", state.relativeHeadYaw);
        ctx.setQuery("head_x_rotation", state.pitch);
        ctx.setQuery("local_x_velocity", -vx * cos - vz * sin);
        ctx.setQuery("local_y_velocity", vy);
        ctx.setQuery("local_z_velocity", -vx * sin + vz * cos);
        ctx.setQuery("entity_y_rotation", player.getBodyYaw());
        ctx.setQuery("entity_y_rotation_target", player.getBodyYaw());
        ctx.setQuery("owner_distance", 2.0D);

        ctx.setClient("afk_timer", afkTimer);
        ctx.setClient("distance_moved", distanceMoved);
        ctx.setClient("ground_speed_smoothed", smGroundSpeed);
        ctx.setClient("y_velocity_smoothed", smYVel);
        ctx.setClient("is_flying_smoothed", smFlying);
        ctx.setClient("normalized_ground_speed", Math.min(1.0D, Math.max(0.0D, smGroundSpeed / 4.317D)));
        ctx.setClient("local_x_velocity_smoothed", smLocalX);
        ctx.setClient("local_y_velocity_smoothed", smLocalY);
        ctx.setClient("local_z_velocity_smoothed", smLocalZ);
        ctx.setClient("in_special_env", 0.0D);
        ctx.setClient("delta", 0.05D);
        long wt = mc.world.getTime();
        if (wt != st.lastTickRandomWorldTime) {
            st.lastTickRandomWorldTime = wt;
            st.cachedTickRandomInt = mc.world.random.nextInt(100);
        }
        ctx.setClient("tick_random_int", st.cachedTickRandomInt);
        ctx.setClient("lvs_x", smLocalX * 0.15D);
        ctx.setClient("lvs_y", smLocalY * 0.15D);
        ctx.setClient("lvs_z", smLocalZ * 0.15D);
    }

    // ------------------------------------------------------------- cloak

    private static void drawCloak(SlotState st, PlayerEntityRenderState state, MinecraftClient mc,
                                  MatrixStack matrices, OrderedRenderCommandQueue queue, long worldTicks,
                                  int light, int overlay, int color) {
        CosmeticDefinition def = st.def;
        int frame = frameIndex(def, worldTicks);
        float frames = Math.max(1, def.frames);

        // 8-segment articulated cloth simulation on standard Minecraft cape dimensions
        // (10x16x1 px = 0.625 x 1.0 x 0.0625 blocks) mapped to canonical 22x17 UV sheet.
        final int SEGMENTS = 8;
        final float hw = 5.0F / 16.0F;
        final float totalLen = 16.0F / 16.0F;
        final float segLen = totalLen / SEGMENTS;
        final float thick = 1.0F / 16.0F;
        final float pivotY = (23.6F - cloakSneakSm * 2.6F) / 16.0F;
        final float pivotZ = (-2.2F - cloakSneakSm * 0.7F) / 16.0F;

        // Ambient gentle breeze + speed-reactive trailing curvature along the 8 vertical strips
        float breeze = (float) Math.sin(cloakWavePhase * 0.45F) * 0.032F;
        float basePitch = Math.max(0.05F, Math.min(1.42F, cloakPitchSm + breeze));
        float curveBend = Math.min(0.45F, 0.08F + Math.max(0.0F, cloakPitchSm - 0.16F) * 0.32F);
        float sway = cloakSwaySm + (float) Math.sin(cloakWavePhase * 0.62F + 0.8F) * 0.025F;
        float twist = cloakTwistSm;
        float waveAmp = cloakWaveAmpSm;
        float phase = cloakWavePhase;

        // Build (SEGMENTS + 1) articulated cloth cross-sections:
        // inner/outer left (+X) & right (-X) vertices + segment outward normal.
        float[][] outerL = new float[SEGMENTS + 1][3];
        float[][] outerR = new float[SEGMENTS + 1][3];
        float[][] innerL = new float[SEGMENTS + 1][3];
        float[][] innerR = new float[SEGMENTS + 1][3];
        float[][] segNorm = new float[SEGMENTS][3];

        float spineY = pivotY;
        float spineZ = pivotZ;
        float spineX = 0.0F;

        for (int i = 0; i <= SEGMENTS; i++) {
            float t = (float) i / SEGMENTS;
            float t2 = t * t;

            // Local tangent pitch at strip t: pinned at shoulder (i=0), billows & waves smoothly down to hem
            float wave = i == 0 ? 0.0F : (float) Math.sin(phase - t * 4.2F) * waveAmp * (0.28F + 0.72F * t);
            float localPitch = Math.max(0.03F, Math.min(1.52F, basePitch + curveBend * t2 + wave));
            float cosP = (float) Math.cos(localPitch);
            float sinP = (float) Math.sin(localPitch);

            if (i > 0) {
                float prevT = (float) (i - 1) / SEGMENTS;
                float midT = (prevT + t) * 0.5F;
                float midWave = (float) Math.sin(phase - midT * 4.2F) * waveAmp * (0.28F + 0.72F * midT);
                float midPitch = Math.max(0.03F, Math.min(1.52F, basePitch + curveBend * midT * midT + midWave));
                float mcP = (float) Math.cos(midPitch);
                float msP = (float) Math.sin(midPitch);
                spineY -= segLen * mcP;
                spineZ -= segLen * msP;
                spineX = sway * (t * (float) Math.sqrt(t)) * 0.42F;

                // Outward back-facing normal of this strip
                segNorm[i - 1][0] = 0.0F;
                segNorm[i - 1][1] = msP;
                segNorm[i - 1][2] = -mcP;
            }

            // Subtle ribbon twist & edge flutter at left/right hems
            float edgeWaveL = i == 0 ? 0.0F : (float) Math.sin(phase * 1.15F - t * 4.6F + 0.55F) * waveAmp * 0.045F * t;
            float edgeWaveR = i == 0 ? 0.0F : (float) Math.sin(phase * 1.15F - t * 4.6F - 0.55F) * waveAmp * 0.045F * t;
            float twistZ = twist * t * (float) Math.sqrt(t) * 0.22F;

            // Thickness vector pointing outward (-Z/+Y perpendicular to tangent)
            float thickY = thick * sinP;
            float thickZ = -thick * cosP;

            innerL[i][0] = spineX + hw;
            innerL[i][1] = spineY;
            innerL[i][2] = spineZ + twistZ + edgeWaveL;

            innerR[i][0] = spineX - hw;
            innerR[i][1] = spineY;
            innerR[i][2] = spineZ - twistZ + edgeWaveR;

            outerL[i][0] = innerL[i][0];
            outerL[i][1] = innerL[i][1] + thickY;
            outerL[i][2] = innerL[i][2] + thickZ;

            outerR[i][0] = innerR[i][0];
            outerR[i][1] = innerR[i][1] + thickY;
            outerR[i][2] = innerR[i][2] + thickZ;
        }

        float inv22 = 1.0F / 22.0F;
        float inv17 = 1.0F / 17.0F;
        float vTop0 = (frame + 0.002F) / frames;
        float vTop1 = (frame + inv17) / frames;
        float vBodyStart = (frame + inv17) / frames;
        float vBodyEnd = (frame + 0.998F) / frames;
        float vBodySpan = vBodyEnd - vBodyStart;

        RenderLayer layer = RenderLayers.entityCutoutNoCull(def.textureId);
        queue.submitCustom(matrices, layer, (entry, consumer) -> {
            for (int i = 0; i < SEGMENTS; i++) {
                float v0 = vBodyStart + vBodySpan * ((float) i / SEGMENTS);
                float v1 = vBodyStart + vBodySpan * ((float) (i + 1) / SEGMENTS);
                float nx = segNorm[i][0];
                float ny = segNorm[i][1];
                float nz = segNorm[i][2];

                // Outer face (back of player): u = [1/22 .. 11/22]
                emitCapeQuad(entry, consumer, outerL[i], outerR[i], outerR[i + 1], outerL[i + 1],
                        1.0F * inv22, 11.0F * inv22, v0, v1, nx, ny, nz, light, overlay, color);
                // Inner face (facing torso): u = [12/22 .. 22/22]
                emitCapeQuad(entry, consumer, innerR[i], innerL[i], innerL[i + 1], innerR[i + 1],
                        12.0F * inv22, 22.0F * inv22, v0, v1, -nx, -ny, -nz, light, overlay, color);
                // Left thickness edge (+X side): u = [0/22 .. 1/22]
                emitCapeQuad(entry, consumer, innerL[i], outerL[i], outerL[i + 1], innerL[i + 1],
                        0.0F, 1.0F * inv22, v0, v1, 1.0F, 0.0F, 0.0F, light, overlay, color);
                // Right thickness edge (-X side): u = [11/22 .. 12/22]
                emitCapeQuad(entry, consumer, outerR[i], innerR[i], innerR[i + 1], outerR[i + 1],
                        11.0F * inv22, 12.0F * inv22, v0, v1, -1.0F, 0.0F, 0.0F, light, overlay, color);
            }
            // Top cap at shoulders (strip 0)
            emitCapeQuad(entry, consumer, innerL[0], innerR[0], outerR[0], outerL[0],
                    1.0F * inv22, 11.0F * inv22, vTop0, vTop1, 0.0F, 1.0F, 0.0F, light, overlay, color);
            // Bottom cap at hem (strip SEGMENTS)
            emitCapeQuad(entry, consumer, outerL[SEGMENTS], outerR[SEGMENTS], innerR[SEGMENTS], innerL[SEGMENTS],
                    11.0F * inv22, 21.0F * inv22, vTop0, vTop1, 0.0F, -1.0F, 0.0F, light, overlay, color);
        });
    }

    private static void emitCapeQuad(MatrixStack.Entry entry, VertexConsumer consumer,
                                     float[] p0, float[] p1, float[] p2, float[] p3,
                                     float u0, float u1, float v0, float v1,
                                     float nx, float ny, float nz,
                                     int light, int overlay, int color) {
        Matrix4f pm = entry.getPositionMatrix();
        Vector3f p = new Vector3f();
        Vector3f n = new Vector3f();
        entry.transformNormal(nx, ny, nz, n);
        normalize(n);
        float[][] quad = {p0, p1, p2, p3};
        float[] uu = {u0, u1, u1, u0};
        float[] vv = {v0, v0, v1, v1};
        for (int i = 0; i < 4; i++) {
            pm.transformPosition(quad[i][0], quad[i][1], quad[i][2], p);
            consumer.vertex(p.x, p.y, p.z, color, uu[i], vv[i], overlay, light, n.x, n.y, n.z);
        }
    }

    // ------------------------------------------------------------- bedrock

    private static void drawBedrock(SlotState st, String category, PlayerEntityRenderState state,
                                    MinecraftClient mc, MatrixStack matrices, OrderedRenderCommandQueue queue,
                                    long worldTicks, int light, int overlay, int color,
                                    float headYawRad, float headPitchRad) {
        BedrockModel model = st.model;
        Molang.Context ctx = st.molang;
        fillContext(st, category, mc, state);

        long now = System.nanoTime();
        String animName = BedrockAnimation.selectAnimation(st.def, st.animations, ctx);
        int boneCount = model.bones.size();
        boolean switchedAnim = animName != null && st.animName != null && !animName.equals(st.animName);
        if (switchedAnim && boneCount > 0) {
            if (st.prevRot == null || st.prevRot.length != boneCount * 3) {
                st.prevRot = new float[boneCount * 3];
                st.prevPos = new float[boneCount * 3];
                st.prevScale = new float[boneCount * 3];
            }
            for (int i = 0; i < boneCount; i++) {
                BedrockModel.Bone b = model.bones.get(i);
                System.arraycopy(b.animRot, 0, st.prevRot, i * 3, 3);
                System.arraycopy(b.animPos, 0, st.prevPos, i * 3, 3);
                System.arraycopy(b.animScale, 0, st.prevScale, i * 3, 3);
            }
            st.transitionStartNs = now;
        }
        model.resetPose();
        if (animName != null && st.animations.containsKey(animName)) {
            if (!animName.equals(st.animName)) {
                st.animName = animName;
                st.animStartNs = now;
            }
            double elapsed = (now - st.animStartNs) / 1_000_000_000.0D;
            BedrockAnimation.apply(st.animations.get(animName), model, elapsed, ctx);
            if (st.prevRot != null && st.transitionStartNs > 0L) {
                float t = (float) ((now - st.transitionStartNs) / 220_000_000.0D);
                if (t >= 1.0F) {
                    st.transitionStartNs = 0L;
                } else if (t > 0.0F) {
                    // Smooth easeInOutSine blend from previous state pose to new state pose
                    float w = (float) (0.5D - 0.5D * Math.cos(Math.PI * t));
                    for (int i = 0; i < boneCount && i * 3 + 2 < st.prevRot.length; i++) {
                        BedrockModel.Bone b = model.bones.get(i);
                        for (int k = 0; k < 3; k++) {
                            b.animRot[k] = st.prevRot[i * 3 + k] + (b.animRot[k] - st.prevRot[i * 3 + k]) * w;
                            b.animPos[k] = st.prevPos[i * 3 + k] + (b.animPos[k] - st.prevPos[i * 3 + k]) * w;
                            b.animScale[k] = st.prevScale[i * 3 + k] + (b.animScale[k] - st.prevScale[i * 3 + k]) * w;
                        }
                    }
                }
            }
        } else {
            st.animName = null;
        }
        model.solvePose(headYawRad, headPitchRad);

        int frame = frameIndex(st.def, worldTicks);
        float frames = Math.max(1, st.def.frames);

        Matrix4f root = new Matrix4f();
        if ("companions".equals(category)) {
            // stand beside the player (player's left is +X in Bedrock model space, back is +Z)
            root.translation(13.0F, 0.0F, 6.0F);
        }

        // Snapshot posed bone matrices before deferred OrderedRenderCommandQueue submission
        // so subsequent renders (e.g., inventory preview + world entity) never clobber poses.
        Matrix4f[] boneTransforms = new Matrix4f[model.bones.size()];
        for (int i = 0; i < model.bones.size(); i++) {
            boneTransforms[i] = new Matrix4f(model.bones.get(i).total);
        }

        RenderLayer layer = RenderLayers.entityCutoutNoCull(st.def.textureId);
        queue.submitCustom(matrices, layer, (entry, consumer) ->
                drawBedrockMesh(entry, consumer, model, boneTransforms, root, frame, frames, light, overlay, color));
    }

    private static void drawBedrockMesh(MatrixStack.Entry entry, VertexConsumer consumer, BedrockModel model,
                                        Matrix4f[] boneTransforms, Matrix4f root, int frame, float frames,
                                        int light, int overlay, int color) {
        Matrix4f pm = entry.getPositionMatrix();
        Matrix4f m = new Matrix4f();
        Vector3f p = new Vector3f();
        Vector3f n = new Vector3f();

        for (BedrockModel.Cube cube : model.cubes) {
            if (cube.bone == null || cube.bone.index < 0 || cube.bone.index >= boneTransforms.length) continue;
            m.set(root).mul(boneTransforms[cube.bone.index]).mul(cube.local);
            for (BedrockModel.Face face : cube.faces) {
                float nx = m.m00() * face.nx + m.m10() * face.ny + m.m20() * face.nz;
                float ny = m.m01() * face.nx + m.m11() * face.ny + m.m21() * face.nz;
                float nz = m.m02() * face.nx + m.m12() * face.ny + m.m22() * face.nz;
                entry.transformNormal(nx, ny, nz, n);
                normalize(n);
                for (int i = 0; i < 4; i++) {
                    float x = face.pos[i * 3];
                    float y = face.pos[i * 3 + 1];
                    float z = face.pos[i * 3 + 2];
                    m.transformPosition(x, y, z, p);
                    pm.transformPosition(p, p);
                    float u = face.uv[i * 2];
                    float localV = frames > 1.0F
                            ? Math.max(0.001F, Math.min(0.999F, face.uv[i * 2 + 1]))
                            : face.uv[i * 2 + 1];
                    float v = (frame + localV) / frames;
                    consumer.vertex(p.x, p.y, p.z, color, u, v, overlay, light, n.x, n.y, n.z);
                }
            }
        }
    }

    // ------------------------------------------------------------- obj

    private static void drawObj(SlotState st, MatrixStack matrices, OrderedRenderCommandQueue queue,
                                long worldTicks, int light, int overlay, int color,
                                float headYawRad, float headPitchRad) {
        ObjModel obj = st.obj;
        CosmeticDefinition def = st.def;
        int frame = frameIndex(def, worldTicks);
        float frames = def.frames;

        Matrix4f head = new Matrix4f()
                .translation(0.0F, 24.0F, 0.0F)
                .rotateY(-headYawRad)
                .rotateX(-headPitchRad)
                .translate(0.0F, -24.0F, 0.0F);

        RenderLayer layer = RenderLayers.entityCutoutNoCull(def.textureId);
        queue.submitCustom(matrices, layer, (entry, consumer) -> {
            Matrix4f pm = entry.getPositionMatrix();
            Vector3f p = new Vector3f();
            Vector3f n = new Vector3f();
            for (ObjModel.Triangle tri : obj.triangles) {
                // OBJ triangles must be sent as quads (a, b, c, c) for entity QUADS layers.
                for (int k = 0; k < 4; k++) {
                    int corner = k < 3 ? k : 2;
                    float x = tri.pos[corner * 3] * 16.0F;
                    float y = tri.pos[corner * 3 + 1] * 16.0F + 24.0F;
                    float z = tri.pos[corner * 3 + 2] * 16.0F;
                    head.transformPosition(x, y, z, p);
                    pm.transformPosition(p, p);

                    float nx = tri.normal[corner * 3];
                    float ny = tri.normal[corner * 3 + 1];
                    float nz = tri.normal[corner * 3 + 2];
                    float hx = head.m00() * nx + head.m10() * ny + head.m20() * nz;
                    float hy = head.m01() * nx + head.m11() * ny + head.m21() * nz;
                    float hz = head.m02() * nx + head.m12() * ny + head.m22() * nz;
                    entry.transformNormal(hx, hy, hz, n);
                    normalize(n);

                    float u = tri.uv[corner * 2];
                    float localV = frames > 1.0F
                            ? Math.max(0.001F, Math.min(0.999F, tri.uv[corner * 2 + 1]))
                            : tri.uv[corner * 2 + 1];
                    float v = (frame + localV) / frames;
                    consumer.vertex(p.x, p.y, p.z, color, u, v, overlay, light, n.x, n.y, n.z);
                }
            }
        });
    }

    // ------------------------------------------------------------- helpers

    private static int frameIndex(CosmeticDefinition def, long worldTicks) {
        if (def.frames <= 1) return 0;
        int frameTime = Math.max(1, def.frameTime);
        // Real-time monotonic clock (20 virtual ticks/sec) so animated cloaks & cosmetics
        // stay silky-smooth even when world ticks lag or pause in menus.
        long smoothTicks = System.nanoTime() / 50_000_000L;
        return (int) Math.floorMod(smoothTicks / frameTime, (long) def.frames);
    }

    private static void normalize(Vector3f v) {
        float len = (float) Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
        if (len > 1.0E-6F) {
            v.x /= len;
            v.y /= len;
            v.z /= len;
        }
    }
}
