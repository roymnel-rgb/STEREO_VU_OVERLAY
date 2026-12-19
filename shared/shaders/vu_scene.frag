// STEREO VU OVERLAY - procedural scene.
//
// Two meters in one brushed-metal panel. A chrome bat-handle toggle switches
// each window between a backlit paper VU face with a needle and a smoked-glass
// analogue LED arc. Everything is evaluated analytically, no textures.
//
// Defines supplied by the host (vu_render.c):
//   PASS_BAKE   static layers -> two render targets
//   USE_BAKE    live pass samples the baked layers
//   MRT         live pass also writes an emissive buffer for bloom
//   DYN_SSAA    1, 2 or 4 sub-samples for needle / LED edges
//   BAKE_RGBA8  baked layers are stored sqrt-encoded in 8 bit
//
// Unit space: panel is 2.70 x 1.00, centre at the origin, y up.

uniform vec2 u_res;
uniform float u_time;
uniform vec2 u_needle;  // deflection L,R   (1.0 = 0 VU)
uniform vec2 u_leddb;   // dB re 0 VU
uniform vec2 u_peakdb;
uniform vec2 u_clip;
uniform float u_mode;   // 0 analogue .. 1 LED
uniform float u_lever;  // -1 analogue .. +1 LED
uniform float u_lamp;   // backlight gain
uniform vec2 u_tilt;
uniform sampler2D u_bake0;
uniform sampler2D u_bake1;

layout(location = 0) out vec4 o0;
#if defined(PASS_BAKE) || defined(MRT)
layout(location = 1) out vec4 o1;
#endif

const vec2 CANVAS = vec2(2.84, 1.14);
const vec2 PANEL_H = vec2(1.35, 0.50);
const vec2 WIN_C = vec2(0.69, 0.09);
const vec2 WIN_H = vec2(0.57, 0.36);
const float FACE_S = 0.36;
const vec2 TOG_C = vec2(0.0, -0.385);
const vec2 LAMP_A = vec2(-0.330, -0.385);
const vec2 LAMP_L = vec2(0.262, -0.385);
const vec2 L2 = vec2(-0.5547, 0.8321);  // direction towards the key light (xy)

const float TH = 0.8203;     // half sweep, 47 degrees
const float DMAX = 1.4125;   // +3 VU
const vec2 PIV = vec2(0.0, -1.35);
const float RA = 1.80;       // scale arc radius (face units)
const int NSEG = 28;
const float SEG_STEP = 2.0 * TH / 28.0;
const float LR = 1.60;
const float LHR = 0.115;
const float LHW = 0.0375;
const float LBL_R = 1.835;
const vec2 LAMPF = vec2(1.38, 0.74);

const float MAJ[11] = float[11](-20.0, -10.0, -7.0, -5.0, -3.0, -2.0, -1.0, 0.0, 1.0, 2.0, 3.0);
const float MIN_T[14] = float[14](-18.0, -16.0, -14.0, -12.0, -9.0, -8.0, -6.0, -4.0,
                                  -2.5, -1.5, -0.5, 0.5, 1.5, 2.5);
const vec2 SS_OFF[4] = vec2[4](vec2(-0.375, -0.125), vec2(0.125, -0.375),
                               vec2(0.375, 0.125), vec2(-0.125, 0.375));

float PX;  // unit-space size of one output pixel

// ---------------------------------------------------------------- text
const int G_SP = -1;

float glyphD(vec2 g, int idx) {
    if (idx < 0) return 1e3;
    ivec2 r = GR[idx];
    float d = 1e3;
    for (int i = 0; i < 16; i++) {
        if (i >= r.y) break;
        vec4 s = GS[r.x + i];
        d = min(d, sdSeg(g, s.xy, s.zw));
    }
    return d;
}

float strWidth(int n, float cap) { return float(5 * n - 1) * cap / 6.0; }

// coverage of a string. origin = bottom-left, cap = cap height, w = half stroke
float printStr(vec2 p, vec2 origin, float cap, float w, int s[9], int n, float aa) {
    float gs = cap / 6.0;
    vec2 g = (p - origin) / gs;
    if (g.y < -2.0 || g.y > 8.0 || g.x < -2.0 || g.x > float(n) * 5.0 + 1.0) return 0.0;
    float d = 1e3;
    for (int i = 0; i < 9; i++) {
        if (i >= n) break;
        vec2 gi = g - vec2(float(i) * 5.0, 0.0);
        if (gi.x > -1.5 && gi.x < 5.5) d = min(d, glyphD(gi, s[i]));
    }
    return cov(d * gs, w, aa);
}

float printCentered(vec2 p, vec2 c, float cap, float w, int s[9], int n, float aa) {
    vec2 o = c - vec2(0.5 * strWidth(n, cap), 0.5 * cap);
    return printStr(p, o, cap, w, s, n, aa);
}

int numStr(int v, out int s[9]) {
    if (v >= 100) {
        s[0] = v / 100;
        s[1] = (v / 10) - (v / 100) * 10;
        s[2] = v - (v / 10) * 10;
        return 3;
    }
    if (v >= 10) {
        s[0] = v / 10;
        s[1] = v - (v / 10) * 10;
        return 2;
    }
    s[0] = v;
    return 1;
}

#define STR2(a, b) int[9](a, b, -1, -1, -1, -1, -1, -1, -1)
#define STR3(a, b, c) int[9](a, b, c, -1, -1, -1, -1, -1, -1)
#define STR4(a, b, c, d) int[9](a, b, c, d, -1, -1, -1, -1, -1)
#define STR6(a, b, c, d, e, f) int[9](a, b, c, d, e, f, -1, -1, -1)
#define STR9(a, b, c, d, e, f, g, h, i) int[9](a, b, c, d, e, f, g, h, i)

// ---------------------------------------------------------------- scale maths
float angOfDefl(float d) { return -TH + (d / DMAX) * 2.0 * TH; }
float angOfVU(float vu) { return angOfDefl(pow(10.0, vu / 20.0)); }
float angOfDb(float db) { return -TH + (db + 24.0 + 0.5) * SEG_STEP; }

vec3 segColor(float db) {
    if (db < -5.5) return vec3(0.08, 1.0, 0.22);
    if (db < -0.5) return vec3(1.0, 0.62, 0.04);
    return vec3(1.0, 0.07, 0.04);
}

// signed distance to LED segment k, also returns local (arc, radial) coords
float segD(float r, float ang, int k, out vec2 loc) {
    float ai = -TH + (float(k) + 0.5) * SEG_STEP;
    loc = vec2((ang - ai) * LR, r - LR);
    const float rr = 0.012;
    vec2 dd = abs(loc) - vec2(LHW - rr, LHR - rr);
    return length(max(dd, 0.0)) + min(max(dd.x, dd.y), 0.0) - rr;
}

// ---------------------------------------------------------------- face pieces
float illum(vec2 f) {
    vec2 a = f - vec2(-1.75, -1.1);
    vec2 b = f - vec2(1.75, -1.1);
    return 0.55 + 0.75 * (exp(-dot(a, a) * 0.22) + exp(-dot(b, b) * 0.22));
}

float lipShadow(vec2 q) {
    float dS = sdRoundBox(q + 0.026 * vec2(-0.55, 0.83), WIN_H, 0.03);
    return smoothstep(-0.004, 0.012, dS);
}

// peak lamp ring + lens. returns rgb, a
vec4 lampStatic(vec2 f, float aa) {
    float rl = length(f - LAMPF);
    if (rl > 0.1) return vec4(0.0);
    vec2 d = (f - LAMPF) / 0.07;
    float ring = cov(rl, 0.072, aa);
    float lens = cov(rl, 0.050, aa);
    vec3 metal = vec3(0.55, 0.56, 0.58) * (0.55 + 0.6 * clamp(dot(d, L2) * 0.5 + 0.5, 0.0, 1.0));
    vec3 glass = vec3(0.10, 0.008, 0.006) * (1.0 + 2.0 * pow(max(dot(normalize(d + 1e-5), L2), 0.0), 3.0) * (1.0 - lens * 0.0));
    float glint = exp(-dot(d - vec2(-0.25, 0.3), d - vec2(-0.25, 0.3)) * 18.0) * 0.35;
    vec3 c = mix(metal, glass + glint, lens);
    return vec4(c, ring);
}

// L / R letter and PEAK caption coverage
float faceMarks(vec2 f, int ch, float aa) {
    float t = 0.0;
    int g = ch == 0 ? G_L : G_R;
    int s1[9] = STR2(g, G_SP);
    t = max(t, printStr(f, vec2(-1.46, 0.70), 0.14, 0.012, s1, 1, aa));
    int s2[9] = STR4(G_P, G_E, G_A, G_K);
    t = max(t, printCentered(f, LAMPF + vec2(0.0, -0.155), 0.05, 0.0042, s2, 4, aa));
    return t;
}

vec3 analogFace(vec2 f, vec2 q, int ch) {
    float aa = PX / FACE_S;
    float ill = illum(f);
    vec3 paper = vec3(0.80, 0.62, 0.30);
    float fib = vnoise(vec2(f.x * 180.0, f.y * 60.0)) * 0.5 + vnoise(f * 420.0) * 0.5;
    vec3 col = paper * ill * (0.95 + 0.10 * fib);

    vec2 v = f - PIV;
    float r = length(v);
    float ang = atan(v.x, v.y);
    float ink = 0.0;
    float red = 0.0;

    float a0 = angOfVU(-20.0);
    float a1 = angOfVU(0.0);
    float a2 = angOfVU(3.0);

    if (abs(r - RA) < 0.16) {
        ink = max(ink, cov(abs(r - RA), 0.0045, aa) * step(a0 - 0.002, ang) * step(ang, a1));
        red = max(red, cov(abs(r - (RA + 0.018)), 0.022, aa) * step(a1, ang) * step(ang, a2));
        for (int i = 0; i < 11; i++) {
            float a = angOfVU(MAJ[i]);
            float da = (ang - a) * r;
            float dT = max(abs(da) - 0.0055, max((RA - 0.105) - r, r - (RA + 0.004)));
            float t = cov(dT, 0.0, aa);
            if (MAJ[i] > 0.1) red = max(red, t); else ink = max(ink, t);
        }
        for (int i = 0; i < 14; i++) {
            float a = angOfVU(MIN_T[i]);
            float da = (ang - a) * r;
            float dT = max(abs(da) - 0.0033, max((RA - 0.055) - r, r - (RA + 0.004)));
            float t = cov(dT, 0.0, aa);
            if (MIN_T[i] > 0.1) red = max(red, t); else ink = max(ink, t);
        }
    }

    // numerals
    for (int i = 0; i < 11; i++) {
        float a = angOfVU(MAJ[i]);
        vec2 c = PIV + (RA + 0.118) * vec2(sin(a), cos(a));
        if (length(f - c) < 0.13) {
            int s[9];
            int n = numStr(int(abs(MAJ[i]) + 0.5), s);
            float t = printCentered(f, c, 0.075, 0.0062, s, n, aa);
            if (MAJ[i] > 0.1) red = max(red, t); else ink = max(ink, t);
        }
    }

    // percent scale (0 VU = 100 %)
    const float RP = RA - 0.20;
    if (abs(r - (RP - 0.04)) < 0.14) {
        ink = max(ink, cov(abs(r - RP), 0.0032, aa) * step(angOfDefl(0.0) - 0.002, ang) * step(ang, angOfDefl(1.0) + 0.002));
        for (int i = 0; i < 11; i++) {
            float a = angOfDefl(0.1 * float(i));
            bool major = (i / 2) * 2 == i;
            float len = major ? 0.05 : 0.028;
            float da = (ang - a) * r;
            float dT = max(abs(da) - 0.0030, max((RP - len) - r, r - (RP + 0.003)));
            ink = max(ink, cov(dT, 0.0, aa));
            if (major) {
                vec2 c = PIV + (RP - 0.092) * vec2(sin(a), cos(a));
                if (length(f - c) < 0.1) {
                    int s[9];
                    int n = numStr(i * 10, s);
                    ink = max(ink, printCentered(f, c, 0.05, 0.0042, s, n, aa));
                }
            }
        }
    }

    // big "VU"
    {
        int s[9] = STR2(G_V, G_U);
        ink = max(ink, printCentered(f, vec2(0.0, -0.43), 0.34, 0.0145, s, 2, aa));
    }
    ink = max(ink, faceMarks(f, ch, aa));

    vec3 inkC = vec3(0.020, 0.016, 0.012);
    vec3 redC = vec3(0.62, 0.035, 0.02);
    col = mix(col, inkC, clamp(ink, 0.0, 1.0) * 0.96);
    col = mix(col, redC * (0.5 + 0.5 * ill), clamp(red, 0.0, 1.0) * 0.95);

    vec4 lp = lampStatic(f, aa);
    col = mix(col, lp.rgb, lp.a);

    col *= 1.0 - 0.55 * lipShadow(q);
    return col;
}

vec3 ledFace(vec2 f, vec2 q, int ch) {
    float aa = PX / FACE_S;
    float vg = max(1.0 - 0.28 * dot(f * vec2(0.55, 0.9), f * vec2(0.55, 0.9)), 0.35);
    vec3 col = vec3(0.010, 0.0115, 0.0135) * vg * (0.9 + 0.2 * vnoise(f * 260.0));
    // faint reflected room light so the dark glass still reads as glass
    col += vec3(0.004, 0.0045, 0.005) * smoothstep(-0.6, 1.0, f.y);

    vec2 v = f - PIV;
    float r = length(v);
    float ang = atan(v.x, v.y);

    if (abs(r - LR) < LHR + 0.1) {
        int k0 = int(floor((ang + TH) / SEG_STEP));
        for (int dk = -1; dk <= 1; dk++) {
            int k = k0 + dk;
            if (k < 0 || k >= NSEG) continue;
            vec2 loc;
            float d = segD(r, ang, k, loc);
            vec3 lc = segColor(-24.0 + float(k));
            float frame = cov(d - 0.016, 0.0, aa);
            col = mix(col, vec3(0.0012), frame * 0.9);
            float lens = cov(d, 0.0, aa);
            float shade = 0.65 + 0.55 * (1.0 - abs(loc.x) / LHW) * (1.0 - 0.4 * abs(loc.y) / LHR);
            vec3 unlit = lc * 0.045 * shade;
            unlit += vec3(0.05) * (1.0 - smoothstep(-0.03, 0.0, d)) * smoothstep(0.02, 0.1, loc.y) * 0.25;
            col = mix(col, unlit, lens);
        }
    }

    // zone strip under the numerals
    if (abs(r - (LR + LHR + 0.05)) < 0.02) {
        float db = (ang + TH) / SEG_STEP - 0.5 - 24.0;
        float inRange = step(-24.5, db) * step(db, 3.5);
        col = mix(col, segColor(db) * 0.10, cov(abs(r - (LR + LHR + 0.05)), 0.0036, aa) * inRange);
    }

    // dB numerals
    float ink = 0.0;
    for (int i = 0; i < 6; i++) {
        float db = i == 0 ? -20.0 : (i == 1 ? -10.0 : (i == 2 ? -6.0 : (i == 3 ? -3.0 : (i == 4 ? 0.0 : 3.0))));
        float a = angOfDb(db);
        vec2 c = PIV + LBL_R * vec2(sin(a), cos(a));
        if (length(f - c) < 0.16) {
            int s[9];
            int n;
            int v10 = int(abs(db) + 0.5);
            if (db < -0.1) {
                int t[9];
                int m = numStr(v10, t);
                s[0] = G_MINUS;
                for (int j = 0; j < 3; j++) { if (j < m) s[j + 1] = t[j]; }
                n = m + 1;
            } else if (db > 0.1) {
                s[0] = G_PLUS;
                s[1] = v10;
                n = 2;
            } else {
                s[0] = 0;
                n = 1;
            }
            ink = max(ink, printCentered(f, c, 0.07, 0.0058, s, n, aa));
        }
    }
    {
        int s[9] = STR2(G_D, G_B);
        ink = max(ink, printCentered(f, vec2(0.0, -0.30), 0.20, 0.010, s, 2, aa) * 0.7);
    }
    ink = max(ink, faceMarks(f, ch, aa));
    col = mix(col, vec3(0.50, 0.52, 0.55) * 0.22, clamp(ink, 0.0, 1.0));

    vec4 lp = lampStatic(f, aa);
    col = mix(col, lp.rgb, lp.a);
    col *= 1.0 - 0.7 * lipShadow(q);
    return col;
}

// ---------------------------------------------------------------- panel pieces
vec2 gradPanel(vec2 p) {
    float e = PX;
    vec2 g = vec2(sdRoundBox(p + vec2(e, 0.0), PANEL_H, 0.045) - sdRoundBox(p - vec2(e, 0.0), PANEL_H, 0.045),
                  sdRoundBox(p + vec2(0.0, e), PANEL_H, 0.045) - sdRoundBox(p - vec2(0.0, e), PANEL_H, 0.045));
    return g / (length(g) + 1e-7);
}

vec2 gradWin(vec2 q) {
    float e = PX;
    vec2 g = vec2(sdRoundBox(q + vec2(e, 0.0), WIN_H, 0.03) - sdRoundBox(q - vec2(e, 0.0), WIN_H, 0.03),
                  sdRoundBox(q + vec2(0.0, e), WIN_H, 0.03) - sdRoundBox(q - vec2(0.0, e), WIN_H, 0.03));
    return g / (length(g) + 1e-7);
}

vec3 panelSurface(vec2 p, float dP) {
    float br = vnoise(vec2(p.x * 3.0, p.y * 700.0)) * 0.6 + vnoise(vec2(p.x * 11.0, p.y * 1900.0)) * 0.4;
    vec3 base = vec3(0.034, 0.035, 0.038) * (0.78 + 0.5 * br);
    float lg = 0.80 + 0.40 * smoothstep(-0.5, 0.5, p.y);
    float sheen = exp(-pow((p.y - 0.30) * 2.6, 2.0)) * 0.030 + exp(-dot(p - vec2(-0.9, 0.35), p - vec2(-0.9, 0.35)) * 1.6) * 0.020;
    vec3 col = base * lg + vec3(0.85, 0.88, 1.0) * sheen * (0.5 + 0.9 * br);
    float e = -dP;
    float tb = clamp(e / 0.016, 0.0, 1.0);
    vec2 g = gradPanel(p);
    float lit = dot(g, L2);
    float bev = (1.0 - tb) * (1.0 - tb);
    col += vec3(0.82, 0.84, 0.88) * bev * (0.03 + 0.30 * max(lit, 0.0));
    col *= 1.0 - 0.5 * bev * max(-lit, 0.0);
    col += vec3(0.75, 0.78, 0.82) * exp(-e * e / 2.5e-6) * (0.05 + 0.25 * max(lit, 0.0));
    return col;
}

vec3 screwAt(vec2 p, vec2 c, vec3 col) {
    vec2 d = p - c;
    float r = length(d);
    col *= 1.0 - 0.55 * exp(-max(length(d - vec2(0.004, -0.006)) - 0.027, 0.0) * 75.0);
    if (r < 0.034) {
        float cn = 1.0 - smoothstep(-PX, PX, r - 0.030);
        float rot = hash21(c * 7.0) * 6.2831;
        vec2 sd = vec2(cos(rot), sin(rot));
        vec2 n2 = d / 0.03;
        vec3 m = vec3(0.60, 0.61, 0.63) * (0.45 + 0.75 * clamp(dot(n2, L2) * 0.5 + 0.55, 0.0, 1.0));
        m *= 0.92 + 0.16 * vnoise(d * 500.0);
        m += vec3(0.5) * pow(max(dot(normalize(n2 + 1e-5), L2), 0.0), 8.0) * 0.18;
        float slot = cov(abs(dot(d, vec2(-sd.y, sd.x))), 0.0035, PX) * step(r, 0.0235);
        m = mix(m, vec3(0.012), slot * 0.95);
        col = mix(col, m, cn);
    }
    return col;
}

vec3 toggleStatic(vec2 p, vec3 col) {
    vec2 d = p - TOG_C;
    float rr = length(d);
    if (rr > 0.14) return col;
    col *= 1.0 - 0.6 * exp(-max(length(d - vec2(0.005, -0.008)) - 0.066, 0.0) * 42.0);
    float dh = sdHex(d, 0.062);
    float cn = 1.0 - smoothstep(-PX, PX, dh);
    if (cn > 0.0) {
        float ang = atan(d.y, d.x);
        float fa = (floor((ang + 3.14159265) / 1.04719755) + 0.5) * 1.04719755 - 3.14159265;
        float litf = dot(vec2(cos(fa), sin(fa)), L2);
        float edgeT = clamp(-dh / 0.011, 0.0, 1.0);
        float brush = 0.88 + 0.24 * vnoise(vec2(rr * 1100.0, ang * 4.0));
        vec3 metal = vec3(0.62, 0.63, 0.66) * brush;
        vec3 bevel = metal * (0.30 + 0.85 * clamp(litf * 0.5 + 0.5, 0.0, 1.0));
        vec3 top = metal * (0.62 + 0.12 * dot(normalize(d + 1e-5), L2) * smoothstep(0.0, 0.05, rr));
        vec3 m = mix(bevel, top, edgeT);
        // washer face
        float wr = 1.0 - smoothstep(-PX, PX, rr - 0.046);
        m = mix(m, metal * (0.55 + 0.35 * clamp(dot(normalize(d + 1e-5), L2) * 0.5 + 0.5, 0.0, 1.0)) * 0.9, wr * 0.55);
        // dark bore the lever sits in
        float bore = 1.0 - smoothstep(-PX, PX, rr - 0.0245);
        m = mix(m, vec3(0.006), bore);
        col = mix(col, m, cn);
    }
    return col;
}

vec3 indicatorRing(vec2 p, vec2 c, vec3 lens, vec3 col) {
    vec2 d = p - c;
    float r = length(d);
    if (r > 0.04) return col;
    col *= 1.0 - 0.5 * exp(-max(r - 0.019, 0.0) * 130.0);
    float ring = cov(r, 0.0185, PX);
    float lc = cov(r, 0.0125, PX);
    vec2 n2 = d / 0.0185;
    vec3 metal = vec3(0.6, 0.61, 0.63) * (0.4 + 0.7 * clamp(dot(n2, L2) * 0.5 + 0.55, 0.0, 1.0));
    vec3 m = mix(metal, lens, lc);
    m += vec3(0.4) * exp(-dot(n2 - vec2(-0.3, 0.35), n2 - vec2(-0.3, 0.35)) * 14.0) * lc * 0.25;
    return mix(col, m, ring);
}

vec3 engraving(vec2 p, vec3 col) {
    float aa = PX * 0.8;
    float t = 0.0;
    {
        int s[9] = STR6(G_A, G_N, G_A, G_L, G_O, G_G);
        t = max(t, printStr(p, vec2(-0.285, -0.398), 0.028, 0.0016, s, 6, aa));
    }
    {
        int s[9] = STR3(G_L, G_E, G_D);
        t = max(t, printStr(p, vec2(0.150, -0.398), 0.028, 0.0016, s, 3, aa));
    }
    {
        int s[9] = STR9(G_S, G_T, G_E, G_R, G_E, G_O, G_SP, G_V, G_U);
        t = max(t, printStr(p, vec2(-1.10, -0.401), 0.034, 0.0019, s, 9, aa));
    }
    return mix(col, vec3(0.70, 0.71, 0.68) * 0.80, t * 0.85);
}

vec4 staticLayer0(vec2 p) {
    float dP = sdRoundBox(p, PANEL_H, 0.045);
    float covP = 1.0 - smoothstep(-PX, PX, dP);
    float sh = sdRoundBox(p - vec2(0.010, -0.022), PANEL_H, 0.045);
    float shadowA = 0.55 * exp(-max(sh, 0.0) * 30.0) * (1.0 - covP);
    if (covP <= 0.0) return vec4(0.0, 0.0, 0.0, shadowA);

    vec3 col = panelSurface(p, dP);

    // meter window: recess shadow, bezel, face
    float sx = p.x < 0.0 ? -1.0 : 1.0;
    int ch = p.x < 0.0 ? 0 : 1;
    vec2 q = p - vec2(sx * WIN_C.x, WIN_C.y);
    float dW = sdRoundBox(q, WIN_H, 0.03);
    const float bz = 0.040;
    if (dW < bz + 0.08) {
        float dWs = sdRoundBox(q - vec2(0.008, -0.012), WIN_H + vec2(bz), 0.03 + bz);
        col *= 1.0 - 0.6 * exp(-max(dWs, 0.0) * 50.0) * smoothstep(bz - 0.01, bz + 0.004, dW);
        float cBez = smoothstep(-PX, PX, dW) * (1.0 - smoothstep(-PX, PX, dW - bz));
        if (cBez > 0.0) {
            vec2 g = gradWin(q);
            float lit = dot(g, L2);
            float tin = clamp(dW / 0.011, 0.0, 1.0);
            float tout = clamp((bz - dW) / 0.011, 0.0, 1.0);
            vec3 bc = vec3(0.011) * (0.8 + 0.5 * vnoise(q * 380.0));
            bc += vec3(0.34) * (1.0 - tin) * (1.0 - tin) * max(-lit, 0.0);
            bc += vec3(0.26) * (1.0 - tout) * (1.0 - tout) * max(lit, 0.0);
            bc += vec3(0.05) * (1.0 - tout) * (1.0 - tout) * max(-lit, 0.0) * 0.0;
            col = mix(col, bc, cBez);
        }
        float cIn = 1.0 - smoothstep(-PX, PX, dW);
        if (cIn > 0.0) {
            vec2 f = q / FACE_S;
            col = mix(col, analogFace(f, q, ch), cIn);
        }
    }

    // hardware
    col = screwAt(p, vec2(-1.25, -0.385), col);
    col = screwAt(p, vec2(1.25, -0.385), col);
    col = screwAt(p, vec2(0.0, 0.345), col);
    col = screwAt(p, vec2(0.0, -0.165), col);
    col = toggleStatic(p, col);
    col = indicatorRing(p, LAMP_A, vec3(0.16, 0.055, 0.004), col);
    col = indicatorRing(p, LAMP_L, vec3(0.012, 0.10, 0.07), col);
    col = engraving(p, col);

    return vec4(col * covP, covP + shadowA);
}

// LED faces live inside the windows only
vec3 staticLayer1(vec2 p) {
    float sx = p.x < 0.0 ? -1.0 : 1.0;
    int ch = p.x < 0.0 ? 0 : 1;
    vec2 q = p - vec2(sx * WIN_C.x, WIN_C.y);
    float dW = sdRoundBox(q, WIN_H, 0.03);
    if (dW > PX * 2.0) return vec3(0.0);
    return ledFace(q / FACE_S, q, ch);
}

// ---------------------------------------------------------------- live pieces
float needleD(vec2 v, float ang, out float t, out float side) {
    vec2 dir = vec2(sin(ang), cos(ang));
    float u = dot(v, dir);
    float w = dot(v, vec2(dir.y, -dir.x));
    float tip = RA + 0.07;
    t = clamp((u - 0.25) / (tip - 0.25), 0.0, 1.0);
    float hw = mix(0.0210, 0.0030, pow(t, 0.80));
    side = clamp(-w / hw, -1.0, 1.0);
    return max(abs(w) - hw, max(0.25 - u, u - tip));
}

vec3 glassFX(vec2 q, vec2 f, float dW) {
    vec2 g = q + u_tilt * vec2(0.10, 0.06);
    float diag = -g.x * 0.50 + g.y * 0.86;
    float broad = smoothstep(0.10, 0.34, diag) * 0.045;
    float streak = (1.0 - smoothstep(0.0, 0.014, abs(diag - 0.045))) * 0.030;
    float lowerGlow = (1.0 - smoothstep(-0.36, -0.20, diag)) * 0.016;
    float edge = (1.0 - smoothstep(0.0, 0.06, -dW)) * 0.040;
    float refl = broad + streak + lowerGlow + edge + 0.012;

    float dust = 0.0;
    vec2 cell = floor(q * 240.0);
    float hh = hash21(cell);
    if (hh > 0.9985) {
        vec2 cc = (fract(q * 240.0) - 0.5);
        dust = (1.0 - smoothstep(0.0, 0.35, length(cc))) * (0.25 + 8.0 * (broad + streak));
    }
    float scr = 0.0;
    vec2 sc = floor(q * vec2(7.0, 5.0));
    float sh = hash21(sc + 3.7);
    if (sh > 0.72) {
        vec2 lc = (fract(q * vec2(7.0, 5.0)) - 0.5) * vec2(1.0 / 7.0, 1.0 / 5.0);
        float rot = hash21(sc + 9.1) * 3.14159;
        vec2 dr = vec2(cos(rot), sin(rot));
        float along = dot(lc, dr);
        float across = dot(lc, vec2(-dr.y, dr.x));
        float len = 0.025 + 0.05 * hash21(sc + 5.5);
        scr = cov(abs(across), 0.0004, PX * 0.8) * (1.0 - smoothstep(len * 0.6, len, abs(along)));
        scr *= 0.5 * (0.15 + 14.0 * (broad + streak));
    }
    return vec3(1.0, 0.975, 0.94) * (refl + dust * 0.12 + scr * 0.5);
}

// colour of the window interior for one sub-sample. emis collects bloom sources.
vec3 shadeWindow(vec2 qs, int ch, vec3 faceA, vec3 faceL, out vec3 emis) {
    emis = vec3(0.0);
    float m = u_mode;
    vec2 f = qs / FACE_S;
    float aaF = PX / FACE_S;
    vec3 colA = faceA * (0.045 + 0.955 * u_lamp);
    vec3 col = colA;

    if (m < 0.999) {
        // ---- analogue needle
        float defl = ch == 0 ? u_needle.x : u_needle.y;
        float ang = angOfDefl(defl);
        float t, side;
        vec2 v = f - PIV;
        // shadow first (it lies under the needle)
        vec2 so = vec2(0.030, -0.042) + u_tilt * vec2(0.050, 0.040);
        float ts, ss;
        float dsh = needleD(v - so, ang, ts, ss);
        float shadow = 1.0 - smoothstep(-0.012, 0.020, dsh);
        colA *= 1.0 - 0.50 * shadow * (0.6 + 0.4 * u_lamp);
        // needle floats above the face: parallax
        vec2 vn = v - u_tilt * vec2(0.030, 0.018);
        float dn = needleD(vn, ang, t, side);
        float cn = 1.0 - smoothstep(-aaF, aaF, dn);
        float hl = pow(clamp(-side, 0.0, 1.0), 5.0) * (1.0 - t * 0.7);
        vec3 nc = vec3(0.012) + vec3(0.55, 0.52, 0.45) * hl * 0.5 * u_lamp;
        colA = mix(colA, nc, cn);
        col = colA;
    }

    if (m > 0.001) {
        // ---- LED arc
        float lvl = ch == 0 ? u_leddb.x : u_leddb.y;
        float pk = ch == 0 ? u_peakdb.x : u_peakdb.y;
        vec2 v = f - PIV;
        float r = length(v);
        float ang = atan(v.x, v.y);
        vec3 cl = faceL;
        vec3 gl = vec3(0.0);
        int k0 = int(floor((ang + TH) / SEG_STEP));
        int pkIdx = int(floor(pk + 24.5));
        for (int dk = -4; dk <= 4; dk++) {
            int k = k0 + dk;
            if (k < 0 || k >= NSEG) continue;
            float db = -24.0 + float(k);
            float b = clamp(lvl - (db - 0.5), 0.0, 1.0);
            bool isPeak = (k == pkIdx) && (pk > -23.5);
            if (isPeak) b = max(b, 0.92);
            if (b < 0.002) continue;
            vec2 loc;
            float d = segD(r, ang, k, loc);
            vec3 lc = segColor(db);
            float dpos = max(d, 0.0);
            float lens = 1.0 - smoothstep(-aaF, aaF, d);
            float core = 1.0 - 0.45 * pow(abs(loc.x) / LHW, 2.0) - 0.30 * pow(abs(loc.y) / LHR, 2.0);
            vec3 emit = mix(lc, vec3(1.0), 0.18 * b * b * b);
            vec3 lit = emit * (0.20 + 0.70 * core) * b;
            cl = mix(cl, lit + lc * 0.04, lens);
            float g1 = exp(-dpos * dpos * 260.0);
            float g2 = exp(-dpos * dpos * 30.0);
            gl += lc * b * (0.17 * g1 + 0.075 * g2);
            if (isPeak) gl += lc * 0.15 * g1;
        }
        col = mix(col, cl + gl, m);
        emis += gl * m * 1.4;
        // lens hot spots go straight into the bloom buffer as well
        emis += (cl - faceL) * 0.35 * m;
    }
    return col;
}

vec3 toggleLive(vec2 p, vec3 col, inout vec3 emis) {
    vec2 d = p - TOG_C;
    float rr = length(d);
    if (rr > 0.20) return col;
    float tau = u_lever;
    vec2 B = vec2(tau * 0.084, 0.0);
    vec2 pd = d;
    // contact shadow of the bat on the nut
    {
        vec2 so = vec2(0.010, -0.016);
        float ds = sdSeg(pd - so, vec2(0.0), B * 1.02) - mix(0.012, 0.017, 0.5);
        float shd = 1.0 - smoothstep(-0.004, 0.016, ds);
        col *= 1.0 - 0.55 * shd * (1.0 - smoothstep(0.03, 0.075, rr));
    }
    // bat body
    vec2 ba = B;
    float blen = max(length(ba), 1e-4);
    vec2 bdir = ba / blen;
    float hb = clamp(dot(pd, bdir) / blen, 0.0, 1.0);
    float rad = mix(0.0115, 0.0150, hb);
    float dBody = length(pd - bdir * blen * hb) - rad;
    if (blen < 0.0012) dBody = 1e3;
    float across = dot(pd - bdir * blen * hb, vec2(-bdir.y, bdir.x)) / rad;
    float cb = 1.0 - smoothstep(-PX, PX, dBody);
    float an = clamp(across, -1.0, 1.0);
    float sh1 = 0.22 + 0.78 * pow(max(1.0 - abs(an - 0.32), 0.0), 2.2);
    float spec = smoothstep(0.80, 1.0, 1.0 - abs(an + 0.42));
    vec3 body = vec3(0.70, 0.72, 0.76) * sh1 + vec3(1.0) * spec * 0.9;
    col = mix(col, body, cb);
    // tip ball (closest to the viewer so it is bigger)
    vec2 tc = B;
    float rb = 0.0185;
    vec2 e = (pd - tc) / rb;
    float rd = length(e);
    float ca = 1.0 - smoothstep(-PX, PX, (rd - 1.0) * rb);
    vec3 n = vec3(e, sqrt(max(1.0 - rd * rd, 0.0)));
    vec3 Lv = normalize(vec3(-0.45, 0.65, 0.62));
    float dif = max(dot(n, Lv), 0.0);
    vec3 Rv = reflect(-Lv, n);
    float spc = pow(max(Rv.z, 0.0), 36.0);
    float env = 0.18 + 0.85 * smoothstep(-0.5, 0.85, n.y) - 0.35 * smoothstep(0.2, 1.0, -n.y) * 0.0;
    float band = 0.55 + 0.45 * smoothstep(-0.2, 0.05, n.y) * (1.0 - 0.4 * smoothstep(0.5, 0.9, n.y));
    vec3 ball = vec3(0.72, 0.74, 0.78) * (0.12 + 0.55 * dif + 0.55 * env * band) + vec3(1.0) * spc * 1.3;
    ball *= 0.55 + 0.45 * n.z;
    col = mix(col, ball, ca);
    return col;
}

vec3 lampLive(vec2 p, vec3 col, inout vec3 emis) {
    // indicator lamps beside the engraving
    float onA = 1.0 - u_mode;
    float onL = u_mode;
    vec2 d1 = p - LAMP_A;
    vec2 d2 = p - LAMP_L;
    float r1 = length(d1);
    float r2 = length(d2);
    if (r1 < 0.08) {
        float lens = 1.0 - smoothstep(-PX, PX, r1 - 0.0125);
        vec3 c = vec3(1.0, 0.50, 0.06);
        float core = 1.0 - 0.6 * (r1 / 0.0125) * (r1 / 0.0125);
        col += c * onA * lens * (0.5 + 1.8 * max(core, 0.0));
        vec3 gl = c * onA * (0.20 * exp(-r1 * r1 * 3500.0) + 0.05 * exp(-r1 * r1 * 420.0));
        col += gl;
        emis += gl * 1.5 + c * onA * lens * 0.5;
    }
    if (r2 < 0.08) {
        float lens = 1.0 - smoothstep(-PX, PX, r2 - 0.0125);
        vec3 c = vec3(0.10, 1.0, 0.55);
        float core = 1.0 - 0.6 * (r2 / 0.0125) * (r2 / 0.0125);
        col += c * onL * lens * (0.5 + 1.8 * max(core, 0.0));
        vec3 gl = c * onL * (0.20 * exp(-r2 * r2 * 3500.0) + 0.05 * exp(-r2 * r2 * 420.0));
        col += gl;
        emis += gl * 1.5 + c * onL * lens * 0.5;
    }
    return col;
}

vec4 liveColor(vec2 p, vec2 uv, out vec3 emis) {
    emis = vec3(0.0);
#ifdef USE_BAKE
    vec4 b0 = texture(u_bake0, uv);
    vec3 b1 = texture(u_bake1, uv).rgb;
#ifdef BAKE_RGBA8
    b0.rgb *= b0.rgb;
    b1 *= b1;
#endif
#else
    vec4 b0 = staticLayer0(p);
    vec3 b1 = u_mode > 0.001 ? staticLayer1(p) : vec3(0.0);
#endif
    vec3 col = b0.rgb;
    float a = b0.a;

    float sx = p.x < 0.0 ? -1.0 : 1.0;
    int ch = p.x < 0.0 ? 0 : 1;
    vec2 q = p - vec2(sx * WIN_C.x, WIN_C.y);
    float dW = sdRoundBox(q, WIN_H, 0.03);
    if (dW < PX * 2.0) {
        float inside = 1.0 - smoothstep(-PX, PX, dW);
        vec3 wc = vec3(0.0);
        vec3 we = vec3(0.0);
        for (int i = 0; i < DYN_SSAA; i++) {
            vec2 off = DYN_SSAA == 1 ? vec2(0.0) : SS_OFF[i * (4 / DYN_SSAA)] * PX;
            vec3 e;
            wc += shadeWindow(q + off, ch, b0.rgb, b1, e);
            we += e;
        }
        wc /= float(DYN_SSAA);
        we /= float(DYN_SSAA);
        // peak lamp
        {
            vec2 f = q / FACE_S;
            float cl = ch == 0 ? u_clip.x : u_clip.y;
            vec2 d = f - LAMPF;
            float rl = length(d);
            if (cl > 0.003 && rl < 0.30) {
                float lens = 1.0 - smoothstep(-PX / FACE_S, PX / FACE_S, rl - 0.05);
                vec3 c = vec3(1.0, 0.07, 0.04);
                vec3 gl = c * cl * (0.55 * exp(-rl * rl * 520.0) + 0.14 * exp(-rl * rl * 55.0));
                wc += c * cl * lens * (1.0 + 2.2 * max(1.0 - rl / 0.05, 0.0)) + gl;
                we += gl * 1.6 + c * cl * lens;
            }
        }
        wc += glassFX(q, q / FACE_S, dW);
        col = mix(col, wc, inside);
        emis += we * inside;
    }

    col = toggleLive(p, col, emis);
    col = lampLive(p, col, emis);
    return vec4(col, a);
}

void main() {
    vec2 fc = gl_FragCoord.xy;
    float s = min(u_res.x / CANVAS.x, u_res.y / CANVAS.y);
    PX = 1.0 / s;
    vec2 p = (fc - 0.5 * u_res) / s;
#ifdef PASS_BAKE
    vec4 l0 = staticLayer0(p);
    vec3 l1 = staticLayer1(p);
#ifdef BAKE_RGBA8
    l0.rgb = sqrt(l0.rgb);
    l1 = sqrt(l1);
#endif
    o0 = l0;
    o1 = vec4(l1, 1.0);
#else
    vec3 emis;
    vec4 c = liveColor(p, fc / u_res, emis);
#ifdef MRT
    o0 = c;
    o1 = vec4(emis, 1.0);
#else
    o0 = finishColor(c, fc);
#endif
#endif
}
