#version 330 core

// Dual-Kawase downsample. The texture coordinate is already in the destination's 0..1
// space, so only the source texel size is needed.

uniform sampler2D Sampler0;
uniform vec2 uSourceSize;

in vec2 uv;
out vec4 fragColor;

const float OFFSET = 2.0;

void main() {
    vec2 halfpixel = (1.0 / uSourceSize) * OFFSET;

    vec3 sum = texture(Sampler0, uv).rgb * 4.0;
    sum += texture(Sampler0, uv - halfpixel).rgb;
    sum += texture(Sampler0, uv + halfpixel).rgb;
    sum += texture(Sampler0, uv + vec2(halfpixel.x, -halfpixel.y)).rgb;
    sum += texture(Sampler0, uv - vec2(halfpixel.x, -halfpixel.y)).rgb;

    fragColor = vec4(sum / 8.0, 1.0);
}
