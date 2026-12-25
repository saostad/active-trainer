#version 300 es
// The figure and its table, already skinned: a camera-space position goes to its place on the canvas.
layout(location = 0) in vec3 aPos;      // camera space, metres, z toward the viewer
layout(location = 1) in vec3 aNormal;   // camera space
layout(location = 2) in vec2 aUv;
layout(location = 3) in vec4 aTint;     // colour laid over the picture, and the share of the picture left under it
layout(location = 4) in vec3 aSurface;  // openness to the room, glow, kind of surface
uniform vec3 uLens;                     // canvas = (x + pos.x * z, y - pos.y * z)
uniform vec4 uRect;                     // the part of the canvas drawn: left, top, width, height
uniform float uDepthRange;
uniform mat4 uShadowFrom;
out vec3 vPos;
out vec3 vNormal;
out vec2 vUv;
out vec4 vTint;
out vec2 vSurface;
flat out int vKind;
out vec3 vShadow;

void main() {
    vec2 canvas = vec2(uLens.x + aPos.x * uLens.z, uLens.y - aPos.y * uLens.z);
    vec2 ndc = (canvas - uRect.xy) / uRect.zw * 2.0 - 1.0;
    gl_Position = vec4(ndc, clamp(-aPos.z / uDepthRange, -1.0, 1.0), 1.0);
    vPos = aPos;
    vNormal = aNormal;
    vUv = aUv;
    vTint = aTint;
    vSurface = aSurface.xy;
    vKind = int(aSurface.z + 0.5);
    // Moved off the surface along its normal, so a lit surface does not shade itself.
    vShadow = (uShadowFrom * vec4(aPos + normalize(aNormal) * 0.006, 1.0)).xyz * 0.5 + 0.5;
}
