#version 300 es
precision mediump float;
precision mediump int;
precision highp sampler2DShadow;

in highp vec3 vPos;
in vec3 vNormal;
in highp vec2 vUv;
in vec4 vTint;
in vec2 vSurface;
flat in int vKind;
in highp vec3 vShadow;
out vec4 fragColor;

uniform sampler2D uSkin;
uniform sampler2D uSkinNormal;   // red, green: normal; blue: shine
uniform sampler2D uParts;
uniform sampler2D uWear;         // shirt and shoes
uniform sampler2D uWearNormal;   // red, green: normal; blue: shine
uniform sampler2DShadow uShadow;
uniform highp float uShadowTexel;
#ifdef STRANDS
uniform bool uEdges;             // the soft edges of the hair, after its dense middle
#endif

const int SKIN = 0, SHORTS = 1, EYE = 2, HAIR = 3, BROW = 4, LASH = 5, WEAR = 7, LEGGINGS = 8;  // 6 is anything plain

const vec3 KEY = vec3(-0.420, 0.640, 0.643);
const vec3 KEY_LIGHT = vec3(2.55, 2.40, 2.22);
const vec3 FILL = vec3(0.780, 0.230, 0.582);
const vec3 FILL_LIGHT = vec3(0.50, 0.58, 0.70);
const vec3 BACK = vec3(0.560, 0.450, -0.696);
const vec3 BACK_LIGHT = vec3(0.95, 1.10, 1.35);
const vec3 SKY = vec3(0.50, 0.53, 0.60);
const vec3 GROUND = vec3(0.21, 0.175, 0.155);

vec3 linear(vec3 c) { return pow(c, vec3(2.2)); }

/** A thin line at [at], as wide as [size] or a pixel. */
float line(highp float x, highp float at, highp float size) {
    highp float w = max(size, fwidth(x));
    return (1.0 - smoothstep(0.0, w, abs(x - at))) * size / w;
}

/** The normal map's normal, on a frame worked out from how the texture runs across the surface. */
vec3 mapped(vec3 n, vec2 slope) {
    highp vec3 dx = dFdx(vPos), dy = dFdy(vPos);
    highp vec2 ux = dFdx(vUv), uy = dFdy(vUv);
    highp vec3 px = cross(dy, n), py = cross(n, dx);
    highp vec3 t = px * ux.x + py * uy.x;
    highp vec3 b = px * ux.y + py * uy.y;
    highp float size = max(dot(t, t), dot(b, b));
    if (size < 1e-20) return n;
    highp float k = inversesqrt(size) * sign(dot(n, cross(dx, dy)));
    return normalize(n + (t * slope.x + b * slope.y) * k);
}

/** The share of the key light that arrives, softened over a small disc. */
float lit(float slack) {
    if (any(lessThan(vShadow, vec3(0.0))) || any(greaterThan(vShadow, vec3(1.0)))) return 1.0;
    // Four samples round the rim settle it wherever the light is all there or all gone.
    float sum = 0.0;
    highp float turn = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) * 6.2831853;
    highp vec2 rim = vec2(cos(turn), sin(turn)) * uShadowTexel * 5.6;
    highp float depth = vShadow.z - slack;
    sum += texture(uShadow, vec3(vShadow.xy + rim, depth));
    sum += texture(uShadow, vec3(vShadow.xy - rim, depth));
    rim = vec2(-rim.y, rim.x);
    sum += texture(uShadow, vec3(vShadow.xy + rim, depth));
    sum += texture(uShadow, vec3(vShadow.xy - rim, depth));
    if (sum < 0.001 || sum > 3.999) return sum * 0.25;
    for (int i = 0; i < 8; i++) {
        highp float r = sqrt((float(i) + 0.5) / 12.0) * uShadowTexel * 6.0;
        highp float a = turn + float(i) * 2.3999632;
        sum += texture(uShadow, vec3(vShadow.xy + r * vec2(cos(a), sin(a)), depth));
    }
    return sum / 12.0;
}

/** Reflected light of a rough surface (GGX). */
float gloss(vec3 n, vec3 l, float rough, float f0) {
    vec3 h = normalize(l + vec3(0.0, 0.0, 1.0));
    float nl = max(dot(n, l), 0.0), nv = max(n.z, 0.05), nh = max(dot(n, h), 0.0), vh = max(h.z, 0.0);
    highp float a = rough * rough, a2 = a * a;
    highp float d = nh * nh * (a2 - 1.0) + 1.0;
    float v = 0.5 / mix(2.0 * nl * nv, nl + nv, a);
    float f = f0 + (1.0 - f0) * pow(1.0 - vh, 5.0);
    return a2 / (3.14159 * d * d) * v * f * nl;
}

void main() {
    bool strands = vKind == HAIR || vKind == BROW || vKind == LASH;
    vec4 base = vec4(1.0);
    float shine = 0.0;
    vec3 round = normalize(vNormal);
    if (!gl_FrontFacing && strands) round = -round;
    vec3 n = round;
    highp vec2 at = vec2(vUv.x, 1.0 - vUv.y);  // a picture's rows start at the top
    if (vKind == SKIN) {
        base.rgb = texture(uSkin, at).rgb;
        vec3 fine = texture(uSkinNormal, at).rgb;
        n = mapped(round, (fine.rg * 2.0 - 1.0) * 0.9);
        shine = fine.b;
    } else if (vKind == EYE || strands) {
        base = texture(uParts, at);
        if (vKind == BROW) base.a *= 0.85;
#ifdef STRANDS
        // Only here: a shader that can discard cannot skip what is hidden before working it out.
        if (uEdges ? base.a >= 0.6 || base.a < 0.02 : base.a < 0.6) discard;
#endif
    } else if (vKind == WEAR) {
        base.rgb = texture(uWear, at).rgb;
        vec3 fine = texture(uWearNormal, at).rgb;
        n = mapped(round, (fine.rg * 2.0 - 1.0) * 0.9);
        shine = fine.b;
    } else if (vKind == LEGGINGS) {
        // A close knit, too fine to see but for its sheen, with a waistband and a seam at the ankle.
        float band = smoothstep(0.9915, 0.9925, vUv.y);
        base.rgb *= 1.0 - 0.22 * band - 0.35 * line(vUv.y, 0.992, 0.0011) - 0.30 * line(vUv.y, 0.312, 0.0010);
        shine = 0.45;
    } else if (vKind == SHORTS) {
        // A fine knit with an elastic band, side seams and stitched hems, placed in metres on the standing body.
        highp vec2 w = vUv * 1100.0;
        float fade = 1.0 - smoothstep(0.6, 2.2, length(fwidth(w)));
        float band = smoothstep(0.9945, 0.9955, vUv.y);
        float rib = 1.0 - smoothstep(0.5, 1.5, fwidth(vUv.y * 380.0));
        base.rgb *= 1.0 + 0.10 * fade * sin(w.x) * sin(w.y);
        base.rgb *= mix(1.0, 0.62 + 0.10 * rib * sin(vUv.y * 2400.0), band);
        base.rgb *= 1.0 - 0.35 * line(vUv.y, 0.9935, 0.0011);
        base.rgb *= 1.0 - 0.30 * (line(vUv.y, 0.715, 0.0009) + line(vUv.y, 0.719, 0.0009));
    }
    // Hair, eyes and lashes take no tint of their own; cloth is all tint.
    vec3 colour = vKind == SKIN || vKind == WEAR || (vKind >= EYE && vKind <= LASH) ? base.rgb * vTint.a + vTint.rgb : base.rgb * vTint.rgb;
    vec3 albedo = linear(clamp(colour, 0.0, 1.0));

    float open = vSurface.x;
    float nl = dot(n, KEY), rl = dot(round, KEY);
    // Turned further from the key light than it reaches under skin, a shadow changes nothing.
    float shade = max(nl, rl) < -0.34 ? 1.0 : 0.20 + 0.80 * lit(0.0016);
    vec3 diffuse;
    float nf = max(dot(n, FILL), 0.0);
    if (vKind == SKIN) {
        // Light spreads under skin: red travels furthest, so it reaches past the edge of the light and hides fine relief.
        vec3 wrap = vec3(0.34, 0.16, 0.10);
        vec3 facing = mix(vec3(nl), vec3(rl), vec3(0.55, 0.25, 0.10));
        vec3 spread = clamp((facing + wrap) / (1.0 + wrap), 0.0, 1.0);
        vec3 through = pow(vec3(shade), vec3(0.70, 1.0, 1.12));
        diffuse = KEY_LIGHT * spread * through;
    } else {
        diffuse = KEY_LIGHT * clamp((nl + 0.08) / 1.08, 0.0, 1.0) * shade;
    }
    // Light from the room: what is folded away gets less, and on skin what is left is warmer.
    vec3 openness = vKind == SKIN ? pow(vec3(open), vec3(0.95, 1.45, 1.65)) : vec3(open);
    diffuse += (mix(GROUND, SKY, n.y * 0.5 + 0.5) + FILL_LIGHT * nf) * openness;
    vec3 outgoing = albedo * diffuse / 3.14159 * 1.55;

    float rough = 0.72, f0 = 0.03, strength = 0.35;
    if (vKind == SKIN) { rough = mix(0.62, 0.44, shine); f0 = 0.028; strength = mix(0.5, 1.15, shine); }
    else if (vKind == WEAR || vKind == LEGGINGS) { rough = mix(0.80, 0.42, shine); strength = mix(0.30, 0.8, shine); }
    else if (vKind == EYE) { rough = 0.12; f0 = 0.03; strength = 1.0; }
    else if (strands) { rough = 0.50; f0 = 0.045; strength = 0.6; }
    outgoing += (KEY_LIGHT * gloss(n, KEY, rough, f0) * shade + FILL_LIGHT * 1.6 * gloss(n, FILL, rough, f0) * open) * strength;
    // A light behind the figure picks its edge out of the dark room.
    float edge = pow(1.0 - clamp(n.z, 0.0, 1.0), 3.0);
    outgoing += BACK_LIGHT * edge * (0.25 + 0.75 * max(dot(n, BACK), 0.0)) * (strands ? 0.10 : 0.16) * open * (albedo * 0.7 + 0.12);
    outgoing += albedo * vSurface.y;

    // A soft shoulder keeps the brightest skin from burning out.
    outgoing = outgoing / (1.0 + max(outgoing - 0.55, 0.0) * 0.55);
    vec3 seen = pow(clamp(outgoing, 0.0, 1.0), vec3(1.0 / 2.2));
#ifdef STRANDS
    float a = uEdges ? base.a : 1.0;
    fragColor = vec4(seen * a, a);
#else
    fragColor = vec4(seen, 1.0);
#endif
}
