package io.github.sst.remake.util.render.effect;

import io.github.sst.remake.Client;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL33C;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal GLSL 330 core program wrapper with {@code #include} support.
 * Shaders live in {@code /assets/sigma/shader/effects/}.
 */
public final class EffectShader {
    private static final String ROOT = "/assets/sigma/shader/effects/";
    private static final int LOG_SIZE = 1024;
    private static final Pattern INCLUDE = Pattern.compile("(?m)^#include \"([a-z0-9_]+\\.glsl)\"[ \\t]*\\r?$");

    private final String fragmentName;
    private final String vertexName;
    private final Map<String, Integer> uniforms = new HashMap<>();
    private int program;
    private boolean valid;

    private EffectShader(String vertexName, String fragmentName) {
        this.vertexName = vertexName;
        this.fragmentName = fragmentName;
    }

    /** Fullscreen triangle shader using {@code fullscreen.vert}. */
    public static EffectShader fullscreen(String fragmentName) {
        return load("fullscreen.vert", fragmentName + ".fsh");
    }

    public static EffectShader load(String vertexFile, String fragmentFile) {
        EffectShader shader = new EffectShader(vertexFile, fragmentFile);
        try {
            shader.compile();
        } catch (Throwable t) {
            Client.LOGGER.error("Failed to build effect shader '{}' / '{}': {}", vertexFile, fragmentFile, t.toString());
            shader.valid = false;
        }
        return shader;
    }

    private void compile() throws IOException {
        int vertex = compileShader(GL33C.GL_VERTEX_SHADER, vertexName);
        int fragment = compileShader(GL33C.GL_FRAGMENT_SHADER, fragmentName);
        if (vertex == 0 || fragment == 0) {
            if (vertex != 0) GL33C.glDeleteShader(vertex);
            if (fragment != 0) GL33C.glDeleteShader(fragment);
            return;
        }

        program = GL33C.glCreateProgram();
        GL33C.glAttachShader(program, vertex);
        GL33C.glAttachShader(program, fragment);
        GL33C.glLinkProgram(program);
        GL33C.glDeleteShader(vertex);
        GL33C.glDeleteShader(fragment);

        if (GL33C.glGetProgrami(program, GL33C.GL_LINK_STATUS) == 0) {
            Client.LOGGER.error("Failed to link effect shader '{}' / '{}': {}",
                    vertexName, fragmentName, GL33C.glGetProgramInfoLog(program, LOG_SIZE));
            GL33C.glDeleteProgram(program);
            program = 0;
            return;
        }
        valid = true;
    }

    private int compileShader(int type, String file) throws IOException {
        int shader = GL33C.glCreateShader(type);
        GL33C.glShaderSource(shader, source(file));
        GL33C.glCompileShader(shader);
        if (GL33C.glGetShaderi(shader, GL33C.GL_COMPILE_STATUS) == 0) {
            Client.LOGGER.error("Failed to compile effect shader '{}': {}",
                    file, GL33C.glGetShaderInfoLog(shader, LOG_SIZE));
            GL33C.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }

    private static String source(String file) throws IOException {
        Matcher includes = INCLUDE.matcher(read(file));
        StringBuffer source = new StringBuffer();
        while (includes.find()) {
            includes.appendReplacement(source, Matcher.quoteReplacement(read(includes.group(1))));
        }
        includes.appendTail(source);
        return source.toString();
    }

    private static String read(String file) throws IOException {
        try (InputStream in = EffectShader.class.getResourceAsStream(ROOT + file)) {
            if (in == null) throw new IOException("Missing shader resource " + file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int length;
            while ((length = in.read(chunk)) != -1) {
                out.write(chunk, 0, length);
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    public boolean valid() {
        return valid;
    }

    public void use() {
        if (valid) GL33C.glUseProgram(program);
    }

    private int location(String uniform) {
        if (!valid) return -1;
        Integer cached = uniforms.get(uniform);
        if (cached == null) {
            cached = GL33C.glGetUniformLocation(program, uniform);
            uniforms.put(uniform, cached);
        }
        return cached;
    }

    public void uniform1i(String uniform, int value) {
        int location = location(uniform);
        if (location >= 0) GL33C.glUniform1i(location, value);
    }

    public void uniform1f(String uniform, float value) {
        int location = location(uniform);
        if (location >= 0) GL33C.glUniform1f(location, value);
    }

    public void uniform2f(String uniform, float x, float y) {
        int location = location(uniform);
        if (location >= 0) GL33C.glUniform2f(location, x, y);
    }

    public void uniform3f(String uniform, float x, float y, float z) {
        int location = location(uniform);
        if (location >= 0) GL33C.glUniform3f(location, x, y, z);
    }

    public void uniform4f(String uniform, float x, float y, float z, float w) {
        int location = location(uniform);
        if (location >= 0) GL33C.glUniform4f(location, x, y, z, w);
    }

    public void uniformMatrix4f(String uniform, Matrix4f matrix) {
        int location = location(uniform);
        if (location >= 0) GL33C.glUniformMatrix4fv(location, false, matrix.get(new float[16]));
    }

    /** Sets a vec3 uniform from an ARGB int (alpha dropped). */
    public void uniformColor(String uniform, int argb) {
        uniform3f(uniform,
                (argb >> 16 & 0xFF) / 255.0F,
                (argb >> 8 & 0xFF) / 255.0F,
                (argb & 0xFF) / 255.0F);
    }

    public static void unbind() {
        GL33C.glUseProgram(0);
    }
}
