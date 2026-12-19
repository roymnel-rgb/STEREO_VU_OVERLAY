// Shared helpers: hashing, distance fields, tonemapping. Included by scene + post.

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float sdRoundBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

float sdSeg(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a;
    vec2 ba = b - a;
    float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
    return length(pa - ba * h);
}

float sdHex(vec2 p, float r) {
    const vec3 k = vec3(-0.866025404, 0.5, 0.577350269);
    p = abs(p);
    p -= 2.0 * min(dot(k.xy, p), 0.0) * k.xy;
    p -= vec2(clamp(p.x, -k.z * r, k.z * r), r);
    return length(p) * sign(p.y);
}

// coverage of a stroke: d = distance to centre line, w = half width
float cov(float d, float w, float aa) {
    return 1.0 - smoothstep(w - aa, w + aa, d);
}

vec3 tonemapACES(vec3 x) {
    x *= 0.92;
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

vec3 toSRGB(vec3 c) {
    c = clamp(c, 0.0, 1.0);
    return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c));
}

// premultiplied linear HDR in, premultiplied sRGB out (what the compositor wants)
vec4 finishColor(vec4 c, vec2 fragCoord) {
    float a = clamp(c.a, 0.0, 1.0);
    vec3 un = a > 1e-4 ? c.rgb / a : vec3(0.0);
    un = toSRGB(tonemapACES(un));
    float n = (hash21(fragCoord) + hash21(fragCoord + 17.31) - 1.0) / 255.0;
    un = clamp(un + n, 0.0, 1.0);
    return vec4(un * a, a);
}
