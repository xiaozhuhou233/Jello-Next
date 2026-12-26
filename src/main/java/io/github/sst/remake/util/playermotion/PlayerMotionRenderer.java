package io.github.sst.remake.util.playermotion;

import io.github.sst.remake.Client;
import io.github.sst.remake.module.impl.render.MvpOutroModule;
import io.github.sst.remake.module.impl.render.PlayerMotionModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws the active PlayerMotion emote on the local player by rendering the
 * original BOBJ mesh with CPU skinning through the vanilla entity pipeline.
 *
 * Coordinate spaces: BOBJ models are authored in block units, Y up, origin at
 * the feet, facing +Z. The custom render callback runs with "model part space"
 * (Y down, 1/16 pixel units) matrices, so the fixed tail transforms
 * translate(0, 1.501, 0) * scale(-1, -1, 1) * rotateY(180) are undone and the
 * BOBJ space is inserted between scale(0.9375) and the entity transform.
 */
public final class PlayerMotionRenderer {
    private PlayerMotionRenderer() {
    }

    private static final class SkinResult {
        final float[] pos;    // 3 floats per raw vertex (BOBJ space)
        final float[] nm;     // 9 floats per raw vertex (row-major normal matrix)
        final int vertexCount;

        SkinResult(int vertexCount) {
            this.vertexCount = vertexCount;
            this.pos = new float[vertexCount * 3];
            this.nm = new float[vertexCount * 9];
        }
    }

    private record ActivePlayback(EmoteDefinition emote, float frame) {
    }

    private static ActivePlayback activePlayback() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || Client.INSTANCE.moduleManager == null) return null;
        MvpOutroModule mvp = Client.INSTANCE.moduleManager.getModule(MvpOutroModule.class);
        if (mvp != null && mvp.activeEmote() != null) {
            return new ActivePlayback(mvp.activeEmote(), mvp.currentEmoteFrame());
        }
        PlayerMotionModule module = Client.INSTANCE.moduleManager.getModule(PlayerMotionModule.class);
        if (module != null && module.enabled && module.activeEmote() != null) {
            return new ActivePlayback(module.activeEmote(), module.currentFrame());
        }
        return null;
    }

    /** True when the given render state belongs to the local player while an emote is playing. */
    public static boolean isRenderingState(PlayerEntityRenderState state) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || state == null || state.id != mc.player.getId()) return false;
        return activePlayback() != null;
    }

    public static boolean tryRender(PlayerEntityRenderState state, MatrixStack matrices,
                                    OrderedRenderCommandQueue queue, int light, int overlay, int color) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || state == null || state.id != mc.player.getId()) return false;
        ActivePlayback playback = activePlayback();
        if (playback == null) return false;

        EmoteDefinition emote = playback.emote();
        PlayerMotionLibrary library = PlayerMotionLibrary.INSTANCE;

        boolean slim = state.skinTextures != null && state.skinTextures.model() == PlayerSkinType.SLIM;
        BobjModel model = library.model(slim);
        BobjAction action = library.action(emote);
        if (model == null || action == null || model.meshes.isEmpty()) return false;

        BobjModel.Mesh body = model.meshes.get("body");
        if (body == null) body = model.meshes.values().iterator().next();

        float frame = playback.frame();
        action.apply(model, frame);
        model.solvePose();

        SkinResult bodySkin = skin(model, model);

        Identifier fallback = Identifier.of("minecraft", "textures/entity/steve.png");
        Identifier skinId = fallback;
        if (state.skinTextures != null && state.skinTextures.body() != null
                && state.skinTextures.body().texturePath() != null) {
            skinId = state.skinTextures.body().texturePath();
        }

        matrices.push();
        matrices.translate(0.0F, 1.501F, 0.0F);
        matrices.scale(-1.0F, -1.0F, 1.0F);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotation((float) Math.PI));

        RenderLayer bodyLayer = RenderLayers.entityCutoutNoCull(skinId);
        BobjModel.Mesh bodyMesh = body;
        queue.submitCustom(matrices, bodyLayer,
                (entry, consumer) -> drawMesh(entry, consumer, bodyMesh, bodySkin, light, overlay, color));

        for (EmoteDefinition.Prop prop : emote.props) {
            BobjModel propModel = library.prop(prop);
            if (propModel == null || propModel.meshes.isEmpty()) continue;

            SkinResult propSkin = skin(model, propModel);

            Map<String, EmoteDefinition.Mesh> configs = new HashMap<>();
            for (EmoteDefinition.Mesh mesh : prop.meshes) configs.put(mesh.name, mesh);

            for (BobjModel.Mesh propMesh : propModel.meshes.values()) {
                EmoteDefinition.Mesh cfg = configs.get(propMesh.name);
                if (cfg != null && frame < cfg.showAt) continue;
                Identifier texture = cfg != null && cfg.texture != null ? cfg.texture : skinId;
                RenderLayer propLayer = RenderLayers.entityCutoutNoCull(texture);
                BobjModel.Mesh mesh = propMesh;
                queue.submitCustom(matrices, propLayer,
                        (entry, consumer) -> drawMesh(entry, consumer, mesh, propSkin, light, overlay, color));
            }
        }

        matrices.pop();
        return true;
    }

    /**
     * Blends the posed bone skinning matrices for every raw vertex of
     * {@code meshSource} and transforms its rest position. Vertex weights
     * reference bones of {@code boneSource} (the main model armature for props).
     */
    private static SkinResult skin(BobjModel boneSource, BobjModel meshSource) {
        int vertexCount = meshSource.vertexPos.size();
        SkinResult result = new SkinResult(vertexCount);
        for (int v = 0; v < vertexCount; v++) {
            float a00 = 0, a01 = 0, a02 = 0, a03 = 0;
            float a10 = 0, a11 = 0, a12 = 0, a13 = 0;
            float a20 = 0, a21 = 0, a22 = 0, a23 = 0;
            float a30 = 0, a31 = 0, a32 = 0, a33 = 0;
            boolean any = false;

            List<BobjModel.Weight> list = meshSource.weights.get(v);
            for (BobjModel.Weight w : list) {
                BobjModel.Bone bone = boneSource.bones.get(w.bone);
                if (bone == null) continue;
                any = true;
                Matrix4f m = bone.skin;
                float f = w.factor;
                // JOML names fields m(column)(row); mathematical rows are [m00,m10,m20,m30] etc.
                a00 += f * m.m00(); a01 += f * m.m10(); a02 += f * m.m20(); a03 += f * m.m30();
                a10 += f * m.m01(); a11 += f * m.m11(); a12 += f * m.m21(); a13 += f * m.m31();
                a20 += f * m.m02(); a21 += f * m.m12(); a22 += f * m.m22(); a23 += f * m.m32();
                a30 += f * m.m03(); a31 += f * m.m13(); a32 += f * m.m23(); a33 += f * m.m33();
            }
            if (!any) {
                a00 = 1.0F; a11 = 1.0F; a22 = 1.0F; a33 = 1.0F;
            }

            float[] p = meshSource.vertexPos.get(v);
            float x = p[0], y = p[1], z = p[2];
            float wOut = a30 * x + a31 * y + a32 * z + a33;
            if (wOut == 0.0F) wOut = 1.0F;
            result.pos[v * 3] = (a00 * x + a01 * y + a02 * z + a03) / wOut;
            result.pos[v * 3 + 1] = (a10 * x + a11 * y + a12 * z + a13) / wOut;
            result.pos[v * 3 + 2] = (a20 * x + a21 * y + a22 * z + a23) / wOut;

            result.nm[v * 9] = a00; result.nm[v * 9 + 1] = a01; result.nm[v * 9 + 2] = a02;
            result.nm[v * 9 + 3] = a10; result.nm[v * 9 + 4] = a11; result.nm[v * 9 + 5] = a12;
            result.nm[v * 9 + 6] = a20; result.nm[v * 9 + 7] = a21; result.nm[v * 9 + 8] = a22;
        }
        return result;
    }

    /**
     * Entity render layers use {@code VertexFormat.DrawMode.QUADS}: every four
     * emitted vertices form a quad (two triangles). BOBJ meshes are triangle
     * lists, so each triangle is emitted as a quad whose fourth vertex repeats
     * the third one, producing a degenerate (zero-area) second triangle. Sending
     * raw triangles here would make the quad assembler stitch vertices of
     * neighbouring triangles into long, torn-looking sheets.
     */
    private static void drawMesh(MatrixStack.Entry entry, VertexConsumer consumer, BobjModel.Mesh mesh,
                                 SkinResult skin, int light, int overlay, int color) {
        Matrix4f pm = entry.getPositionMatrix();
        Vector3f pos = new Vector3f();
        Vector3f normal = new Vector3f();

        for (int tri = 0; tri < mesh.cornerCount; tri += 3) {
            for (int k = 0; k < 4; k++) {
                int i = tri + (k < 3 ? k : 2);
                int v = mesh.cornerPos[i];
                pm.transformPosition(skin.pos[v * 3], skin.pos[v * 3 + 1], skin.pos[v * 3 + 2], pos);

                float nx = mesh.cornerNormal[i * 3];
                float ny = mesh.cornerNormal[i * 3 + 1];
                float nz = mesh.cornerNormal[i * 3 + 2];
                float mx = skin.nm[v * 9] * nx + skin.nm[v * 9 + 1] * ny + skin.nm[v * 9 + 2] * nz;
                float my = skin.nm[v * 9 + 3] * nx + skin.nm[v * 9 + 4] * ny + skin.nm[v * 9 + 5] * nz;
                float mz = skin.nm[v * 9 + 6] * nx + skin.nm[v * 9 + 7] * ny + skin.nm[v * 9 + 8] * nz;
                entry.transformNormal(mx, my, mz, normal);
                float len = (float) Math.sqrt(normal.x * normal.x + normal.y * normal.y + normal.z * normal.z);
                if (len > 1.0E-6F) {
                    normal.x /= len;
                    normal.y /= len;
                    normal.z /= len;
                }

                consumer.vertex(
                        pos.x, pos.y, pos.z, color,
                        mesh.cornerUv[i * 2], mesh.cornerUv[i * 2 + 1],
                        overlay, light,
                        normal.x, normal.y, normal.z
                );
            }
        }
    }
}
