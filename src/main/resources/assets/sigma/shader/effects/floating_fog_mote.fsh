#version 330 core

uniform float uMonet;
uniform vec3 uMote;

uniform vec3 uColor;

in vec2 uv;
in float opacity;
out vec4 fragColor;

void main() {
    vec2 point = abs(uv * 2.0 - 1.0);
    float glow = 1.0 - smoothstep(0.12, 0.98, length(point));
    float core = 1.0 - smoothstep(0.16, 0.39, max(point.x, point.y));
    fragColor = vec4(mix(mix(uColor, vec3(0.98, 0.99, 1.0), 0.72), uMote, uMonet),
                     opacity * (0.36 * glow * glow + 0.64 * core));
}
