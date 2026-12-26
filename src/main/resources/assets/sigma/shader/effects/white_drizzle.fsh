#version 330 core

uniform float uMonet, uBoost;
uniform vec3 uDrop, uTrail;

// Procedural streak sprite: rounded head at v = 0, tapered faded tail toward v = 1,
// feathered edges (matches the 16x64 sprite the 1.8.9 port generated).

in vec2 uv;
in vec4 color;
out vec4 fragColor;

void main() {
    float t = clamp(uv.y, 0.0, 1.0);
    float alpha = min(1.0, t * 10.0) * pow(max(0.0, 1.0 - t), 0.75);
    float radius = (3.6 - 1.8 * t) / 16.0;
    float r = (uv.x - 0.5) / max(radius, 0.02);
    alpha *= exp(-r * r);
    vec3 light = mix(color.rgb, sqrt(color.rgb), uMonet * 0.8);
    fragColor = vec4(light * mix(uDrop, uTrail, smoothstep(0.04, 0.82, t)), min(1.0, color.a * alpha * (1.0 + 0.65 * uMonet * uBoost)));
}
