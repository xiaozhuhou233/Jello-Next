package io.github.sst.remake.module.impl.render.effect;

import io.github.sst.remake.event.impl.game.render.RenderWorldLastEvent;
import io.github.sst.remake.util.render.effect.EffectGl;
import io.github.sst.remake.util.render.effect.EffectShader;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL33C;

import java.nio.FloatBuffer;

/**
 * Translucent water often leaves the riverbed in the depth buffer. Rasterize exposed source
 * blocks only into the SSR depth copy, merging level runs.
 */
final class WaterSurfaceDepth {
    private int framebuffer = -1;
    private boolean unavailable;
    private int[] spans = new int[0];
    private int size;
    private EffectShader shader;
    private int vao = -1, vbo = -1;
    private float[] vertices = new float[0];
    private FloatBuffer upload;

    /** exposure layout: 4 floats per column, [blockY, flag, 0, 0], flag 0.5 = water surface. */
    void update(float[] exposure, int side, int minX, int minZ) {
        size = 0;
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) {
                int index = 4 * (z * side + x);
                if (exposure[index + 1] != 0.5F) continue;
                int start = x;
                int y = Math.round(exposure[index]);
                while (x + 1 < side && exposure[index + 5] == 0.5F
                        && Math.round(exposure[index + 4]) == y) {
                    x++;
                    index += 4;
                }
                if (size + 4 > spans.length) {
                    spans = java.util.Arrays.copyOf(spans, size * 2 + 256);
                }
                spans[size++] = minX + start;
                spans[size++] = minX + x + 1;
                spans[size++] = y;
                spans[size++] = minZ + z;
            }
        }
    }

    void draw(int depthTexture, RenderWorldLastEvent event) {
        if (size == 0 || unavailable) return;
        if (framebuffer == -1) {
            framebuffer = EffectGl.createFramebuffer();
        }
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, framebuffer);
        GL33C.glDrawBuffer(GL33C.GL_NONE);
        GL33C.glReadBuffer(GL33C.GL_NONE);
        GL33C.glFramebufferTexture2D(GL33C.GL_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT,
                GL33C.GL_TEXTURE_2D, depthTexture, 0);
        if (GL33C.glCheckFramebufferStatus(GL33C.GL_FRAMEBUFFER) != GL33C.GL_FRAMEBUFFER_COMPLETE) {
            unavailable = true;
            return;
        }

        if (shader == null) shader = EffectShader.load("water_depth.vert", "water_depth.fsh");
        if (!shader.valid()) {
            unavailable = true;
            return;
        }
        if (vao == -1) {
            vao = GL33C.glGenVertexArrays();
            vbo = GL33C.glGenBuffers();
            GL33C.glBindVertexArray(vao);
            GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, vbo);
            GL33C.glEnableVertexAttribArray(0);
            GL33C.glVertexAttribPointer(0, 3, GL33C.GL_FLOAT, false, 12, 0L);
        }

        Vec3d camera = event.cameraPos;
        int needed = (size / 4) * 6 * 3;
        if (vertices.length < needed) vertices = new float[needed];
        int ptr = 0;
        for (int i = 0; i < size; i += 4) {
            float left = (float) (spans[i] - camera.x);
            float right = (float) (spans[i + 1] - camera.x);
            float y = (float) (spans[i + 2] + 8.0 / 9.0 - camera.y);
            float z = (float) (spans[i + 3] - camera.z);
            // two triangles of the water-surface quad
            ptr = put(ptr, left, y, z);
            ptr = put(ptr, right, y, z);
            ptr = put(ptr, right, y, z + 1);
            ptr = put(ptr, left, y, z);
            ptr = put(ptr, right, y, z + 1);
            ptr = put(ptr, left, y, z + 1);
        }

        GL33C.glEnable(GL33C.GL_DEPTH_TEST);
        GL33C.glDepthFunc(GL33C.GL_LESS);
        GL33C.glDepthMask(true);
        GL33C.glDisable(GL33C.GL_BLEND);
        GL33C.glDisable(GL33C.GL_CULL_FACE);
        GL33C.glColorMask(false, false, false, false);
        shader.use();
        shader.uniformMatrix4f("uViewProjection", event.viewProjection);
        GL33C.glBindVertexArray(vao);
        GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, vbo);
        if (upload == null || upload.capacity() < ptr) {
            upload = org.lwjgl.BufferUtils.createFloatBuffer(Math.max(4096, ptr));
        }
        upload.clear();
        upload.put(vertices, 0, ptr);
        upload.flip();
        GL33C.glBufferData(GL33C.GL_ARRAY_BUFFER, upload, GL33C.GL_STREAM_DRAW);
        GL33C.glDrawArrays(GL33C.GL_TRIANGLES, 0, ptr / 3);
        GL33C.glColorMask(true, true, true, true);
    }

    private int put(int ptr, float x, float y, float z) {
        vertices[ptr++] = x;
        vertices[ptr++] = y;
        vertices[ptr++] = z;
        return ptr;
    }

    void dispose() {
        if (framebuffer != -1) {
            GL33C.glDeleteFramebuffers(framebuffer);
            framebuffer = -1;
        }
        if (vao != -1) {
            GL33C.glDeleteVertexArrays(vao);
            vao = -1;
        }
        if (vbo != -1) {
            GL33C.glDeleteBuffers(vbo);
            vbo = -1;
        }
        unavailable = false;
        size = 0;
    }
}
