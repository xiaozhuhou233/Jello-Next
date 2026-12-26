#version 330 core

uniform float uMonet, uBoost;
uniform vec3 uHaze, uGlow, uHorizon;

// Dreamy haze: strong radial chromatic dispersion, highlight overexposure, a white veil that
// thickens with distance, and an eye-adaptation flash when stepping from dark into daylight.

uniform sampler2D SceneSampler;
uniform sampler2D BlurSampler;
uniform sampler2D DepthSampler;

uniform vec4 uParams; // x intensity, y dispersion, z overexposure, w softness
uniform vec4 uAdapt;  // x terrain adaptive (0/1), y openness 0..1, z haze range in blocks, w exit flash 0..1
uniform vec4 uExtra;  // x exit flash strength
uniform vec2 uProj;   // projection [2][2] and [3][2], used to linearise depth

in vec2 uv;
out vec4 fragColor;

float viewDistance(vec2 coord) {
    float d = texture(DepthSampler, coord).x;
    if (d >= 0.99999) return 100000.0;
    return uProj.y / (2.0 * d - 1.0 + uProj.x);
}

void main() {
    vec2 q = uv * 2.0 - 1.0;
    float edge = dot(q, q);

    float flash = clamp(uAdapt.w * uExtra.x, 0.0, 1.0);
    float adapt = mix(1.0, 0.45 + 0.75 * uAdapt.y, uAdapt.x);
    float strength = clamp(uParams.x * adapt, 0.0, 1.5);
    float amount = clamp(strength + flash, 0.0, 1.5);

    float range = max(uAdapt.z, 1.0);
    float haze = smoothstep(0.03 * range, 0.6 * range, viewDistance(uv));
    float veil = clamp(strength * (0.35 + 0.65 * haze) + flash * 0.7, 0.0, 1.0);

    // Chromatic dispersion: red and blue split apart, more toward the edges and in the distance.
    vec2 shift = q * (0.004 + 0.02 * edge) * uParams.y * amount * (0.6 + 0.8 * haze) * (1.0 - 0.68 * uMonet);
    vec3 sharp = vec3(texture(SceneSampler, uv + shift).r,
                      texture(SceneSampler, uv).g,
                      texture(SceneSampler, uv - shift).b);
    vec3 blur = vec3(texture(BlurSampler, uv + shift * 1.8).r,
                     texture(BlurSampler, uv).g,
                     texture(BlurSampler, uv - shift * 1.8).b);

    // Soft focus.
    vec3 color = mix(sharp, blur, clamp(veil * uParams.w * mix(1.15, 0.78, uMonet), 0.0, 1.0));

    // Bloom: bright areas bleed outward, much stronger during the exit flash.
    float luma = dot(blur, vec3(0.299, 0.587, 0.114));
    float glow = smoothstep(0.25, 0.85, luma);
    vec3 bloom = blur * glow * uParams.z * amount * (0.8 + 1.2 * haze + 1.5 * flash);
    // Reserve highlight headroom for the album tones instead of clipping to white.
    color += bloom * mix(vec3(1.0), uGlow * 0.24, uMonet);

    // Washed-out look: lower saturation inside the veil.
    float grey = dot(color, vec3(0.299, 0.587, 0.114));
    color = mix(vec3(grey), color, 1.0 - 0.3 * veil);

    // Overexposure: gain, then lift toward white (far terrain and the exit flash), then a soft shoulder.
    color *= 1.0 + uParams.z * (mix(0.5, 0.09, uMonet) * strength + 1.6 * flash);
    float lift = clamp(uParams.z * (0.55 * strength * haze + 0.75 * flash), 0.0, 0.95);
    vec3 veilColor = mix(uHorizon, uHaze, smoothstep(0.3, 0.85, uv.y));
    color = mix(color, mix(vec3(1.0), veilColor, uMonet), lift);
    vec3 toned = (1.0 - exp(-color * 1.35)) / (1.0 - exp(-1.35));
    color = mix(color, toned, clamp(uParams.z * amount * (1.0 - 0.4 * uMonet), 0.0, 1.0));

    // Tint only the atmospheric component. Keep nearby details and the HUD ungraded.
    float wash = uMonet * clamp(veil * (0.1 + 0.55 * haze), 0.0, 0.8);
    // Extra tint lives in the air, with little influence on nearby blocks.
    wash += (1.0 - wash) * uMonet * uBoost * min(strength, 1.0) * (0.035 + 0.62 * haze);
    vec3 air = mix(veilColor, uGlow, glow * 0.28);
    color = mix(min(color, vec3(1.0)), air * (0.75 + 0.25 * glow), wash);
    // A gentle toe keeps lanterns distinct from shadows when all fog layers overlap.
    color = mix(color, color * color * (3.0 - 2.0 * color), uMonet * (1.0 - haze) * 0.42);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
