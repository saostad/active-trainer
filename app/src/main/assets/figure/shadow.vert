#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uShadowFrom;
void main() { gl_Position = uShadowFrom * vec4(aPos, 1.0); }
