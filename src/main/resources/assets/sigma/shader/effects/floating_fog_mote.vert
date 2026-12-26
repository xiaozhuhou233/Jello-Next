#version 330 core

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
layout(location = 2) in float aAlpha;

uniform mat4 uViewProjection;

out vec2 uv;
out float opacity;

void main() {
    gl_Position = uViewProjection * vec4(aPos, 1.0);
    uv = aUv;
    opacity = aAlpha;
}
