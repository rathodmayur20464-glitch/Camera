#version 300 es
layout(location = 0) in vec4 aPosition;
layout(location = 1) in vec4 aTexCoord;

uniform mat4 uTexMatrix;
uniform mat4 uMvpMatrix;

out vec2 vTexCoord;
out vec2 vScreenCoord;

void main() {
    gl_Position = uMvpMatrix * aPosition;
    vTexCoord = (uTexMatrix * aTexCoord).xy;
    vScreenCoord = vec2(aTexCoord.x, 1.0 - aTexCoord.y);
}
