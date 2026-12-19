#define _POSIX_C_SOURCE 200809L
#include "vu_render.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "gl_compat.h"

extern const char vu_src_glyphs[], vu_src_common[], vu_src_vert[], vu_src_scene[], vu_src_post[];

#define CANVAS_W 2.84f
#define CANVAS_H 1.14f

typedef struct {
    GLuint id;
    GLint res, time, needle, leddb, peakdb, clip, mode, lever, lamp, tilt, bake0, bake1;
} scene_prog;

typedef struct {
    GLuint tex, fbo;
    int w, h;
} rt_t;

struct vu_renderer {
    vu_quality q;
    int es;
    int w, h;
    GLuint target;
    GLuint vao;
    int max_tex;
    int hdr_ok;
    long ram_mb;
    char gpu[160];
    char info[320];

    scene_prog live, bake;
    GLuint p_blur, p_comp;
    GLint u_blur_src, u_blur_texel;
    GLint u_comp_scene, u_comp_b1, u_comp_b2, u_comp_dst, u_comp_bloom;

    GLuint bake_tex[2], bake_fbo;
    int bake_w, bake_h;
    double resize_t;

    GLuint scene_tex[2], scene_fbo;
    int sw, sh;
    float ss;
    rt_t bl[4]; /* b1 H, b1 V, b2 H, b2 V */

    /* animation */
    double t0, last;
    int mode_target;
    float lever, lever_v;
    float tilt_t[2], tilt_c[2];
};

static double now_s(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double)ts.tv_sec + (double)ts.tv_nsec * 1e-9;
}

float vu_canvas_aspect(void) { return CANVAS_W / CANVAS_H; }

/* ------------------------------------------------------------------ shaders */

#ifndef __ANDROID__
static char *read_file(const char *dir, const char *name) {
    char path[1024];
    snprintf(path, sizeof path, "%s/%s", dir, name);
    FILE *f = fopen(path, "rb");
    if (!f) return NULL;
    fseek(f, 0, SEEK_END);
    long n = ftell(f);
    fseek(f, 0, SEEK_SET);
    char *b = (char *)malloc((size_t)n + 1);
    if (b && fread(b, 1, (size_t)n, f) == (size_t)n) b[n] = 0;
    else { free(b); b = NULL; }
    fclose(f);
    return b;
}
#endif

/* VU_SHADER_DIR=<repo>/shared/shaders lets you edit shaders without rebuilding. */
static const char *shader_text(const char *file, const char *embedded, char **owned) {
    *owned = NULL;
#ifndef __ANDROID__
    const char *dir = getenv("VU_SHADER_DIR");
    if (dir && *dir) {
        *owned = read_file(dir, file);
        if (*owned) return *owned;
    }
#else
    (void)file;
#endif
    return embedded;
}

static GLuint compile(GLenum type, const char **src, int n, const char *tag) {
    GLuint s = glCreateShader(type);
    glShaderSource(s, n, src, NULL);
    glCompileShader(s);
    GLint ok = 0;
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[4096];
        glGetShaderInfoLog(s, sizeof log, NULL, log);
        VU_LOGE("shader '%s' failed:\n%s", tag, log);
        glDeleteShader(s);
        return 0;
    }
    return s;
}

static GLuint link_prog(GLuint vs, GLuint fs, const char *tag) {
    if (!vs || !fs) return 0;
    GLuint p = glCreateProgram();
    glAttachShader(p, vs);
    glAttachShader(p, fs);
    glLinkProgram(p);
    GLint ok = 0;
    glGetProgramiv(p, GL_LINK_STATUS, &ok);
    if (!ok) {
        char log[4096];
        glGetProgramInfoLog(p, sizeof log, NULL, log);
        VU_LOGE("link '%s' failed:\n%s", tag, log);
        glDeleteProgram(p);
        return 0;
    }
    return p;
}

static void version_header(const vu_renderer *r, char *out, size_t n) {
    if (r->es)
        snprintf(out, n, "#version 300 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\n");
    else
        snprintf(out, n, "#version 330 core\n");
}

static GLuint build_vs(vu_renderer *r) {
    char hdr[256], *o1;
    version_header(r, hdr, sizeof hdr);
    const char *src[2] = {hdr, shader_text("vu_vert.glsl", vu_src_vert, &o1)};
    GLuint vs = compile(GL_VERTEX_SHADER, src, 2, "vert");
    free(o1);
    return vs;
}

static int build_scene(vu_renderer *r, scene_prog *sp, GLuint vs, const char *defs, const char *tag) {
    char hdr[512], *o1, *o2, *o3;
    char ver[256];
    version_header(r, ver, sizeof ver);
    snprintf(hdr, sizeof hdr, "%s%s", ver, defs);
    const char *src[4] = {hdr, shader_text("vu_glyphs.glsl", vu_src_glyphs, &o1),
                          shader_text("vu_common.glsl", vu_src_common, &o2),
                          shader_text("vu_scene.frag", vu_src_scene, &o3)};
    GLuint fs = compile(GL_FRAGMENT_SHADER, src, 4, tag);
    free(o1); free(o2); free(o3);
    GLuint p = link_prog(vs, fs, tag);
    if (fs) glDeleteShader(fs);
    if (!p) return -1;
    sp->id = p;
#define U(name) sp->name = glGetUniformLocation(p, "u_" #name)
    U(res); U(time); U(needle); U(leddb); U(peakdb); U(clip); U(mode); U(lever); U(lamp); U(tilt);
    sp->bake0 = glGetUniformLocation(p, "u_bake0");
    sp->bake1 = glGetUniformLocation(p, "u_bake1");
#undef U
    return 0;
}

static GLuint build_post(vu_renderer *r, GLuint vs, const char *defs, const char *tag) {
    char hdr[512], *o1, *o2;
    char ver[256];
    version_header(r, ver, sizeof ver);
    snprintf(hdr, sizeof hdr, "%s%s", ver, defs);
    const char *src[3] = {hdr, shader_text("vu_common.glsl", vu_src_common, &o1),
                          shader_text("vu_post.frag", vu_src_post, &o2)};
    GLuint fs = compile(GL_FRAGMENT_SHADER, src, 3, tag);
    free(o1); free(o2);
    GLuint p = link_prog(vs, fs, tag);
    if (fs) glDeleteShader(fs);
    return p;
}

static void free_programs(vu_renderer *r) {
    if (r->live.id) glDeleteProgram(r->live.id);
    if (r->bake.id) glDeleteProgram(r->bake.id);
    if (r->p_blur) glDeleteProgram(r->p_blur);
    if (r->p_comp) glDeleteProgram(r->p_comp);
    memset(&r->live, 0, sizeof r->live);
    memset(&r->bake, 0, sizeof r->bake);
    r->p_blur = r->p_comp = 0;
}

static int build_programs(vu_renderer *r) {
    GLuint vs = build_vs(r);
    if (!vs) return -1;
    int rc = 0;
    char defs[256];
    const char *rgba8 = r->hdr_ok ? "" : "#define BAKE_RGBA8\n";
    if (r->q == VU_Q_LITE) {
        rc = build_scene(r, &r->live, vs, "#define PASS_LIVE\n#define DYN_SSAA 1\n", "live-lite");
    } else {
        snprintf(defs, sizeof defs, "#define PASS_BAKE\n#define DYN_SSAA 1\n%s", rgba8);
        rc = build_scene(r, &r->bake, vs, defs, "bake");
        if (rc == 0) {
            snprintf(defs, sizeof defs, "#define PASS_LIVE\n#define USE_BAKE\n%s%s#define DYN_SSAA %d\n", rgba8,
                     r->q == VU_Q_ULTRA ? "#define MRT\n" : "", r->q == VU_Q_ULTRA ? 2 : 4);
            rc = build_scene(r, &r->live, vs, defs, "live");
        }
        if (rc == 0 && r->q == VU_Q_ULTRA) {
            r->p_blur = build_post(r, vs, "#define POST_BLUR\n", "blur");
            r->p_comp = build_post(r, vs, "#define POST_COMP\n", "comp");
            if (!r->p_blur || !r->p_comp) rc = -1;
            else {
                r->u_blur_src = glGetUniformLocation(r->p_blur, "u_src");
                r->u_blur_texel = glGetUniformLocation(r->p_blur, "u_texel");
                r->u_comp_scene = glGetUniformLocation(r->p_comp, "u_scene");
                r->u_comp_b1 = glGetUniformLocation(r->p_comp, "u_bloom1");
                r->u_comp_b2 = glGetUniformLocation(r->p_comp, "u_bloom2");
                r->u_comp_dst = glGetUniformLocation(r->p_comp, "u_dst");
                r->u_comp_bloom = glGetUniformLocation(r->p_comp, "u_bloom");
            }
        }
    }
    glDeleteShader(vs);
    if (rc != 0) free_programs(r);
    return rc;
}

/* ------------------------------------------------------------------ targets */

static GLuint make_tex(int w, int h, int hdr, int linear, int mips) {
    GLuint t;
    glGenTextures(1, &t);
    glBindTexture(GL_TEXTURE_2D, t);
    if (hdr) glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, w, h, 0, GL_RGBA, GL_HALF_FLOAT, NULL);
    else glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, NULL);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, mips ? GL_LINEAR_MIPMAP_LINEAR : (linear ? GL_LINEAR : GL_NEAREST));
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, linear ? GL_LINEAR : GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    return t;
}

static void free_rt(rt_t *t) {
    if (t->fbo) glDeleteFramebuffers(1, &t->fbo);
    if (t->tex) glDeleteTextures(1, &t->tex);
    memset(t, 0, sizeof *t);
}

static int make_rt(rt_t *t, int w, int h, int hdr) {
    free_rt(t);
    t->w = w < 1 ? 1 : w;
    t->h = h < 1 ? 1 : h;
    t->tex = make_tex(t->w, t->h, hdr, 1, 0);
    glGenFramebuffers(1, &t->fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, t->fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, t->tex, 0);
    return glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE ? 0 : -1;
}

static void free_bake(vu_renderer *r) {
    if (r->bake_fbo) glDeleteFramebuffers(1, &r->bake_fbo);
    if (r->bake_tex[0]) glDeleteTextures(2, r->bake_tex);
    r->bake_fbo = 0;
    r->bake_tex[0] = r->bake_tex[1] = 0;
    r->bake_w = r->bake_h = 0;
}

static void free_scene(vu_renderer *r) {
    if (r->scene_fbo) glDeleteFramebuffers(1, &r->scene_fbo);
    if (r->scene_tex[0]) glDeleteTextures(2, r->scene_tex);
    r->scene_fbo = 0;
    r->scene_tex[0] = r->scene_tex[1] = 0;
    for (int i = 0; i < 4; i++) free_rt(&r->bl[i]);
    r->sw = r->sh = 0;
}

static void draw_tri(void) { glDrawArrays(GL_TRIANGLES, 0, 3); }

static int rebuild_bake(vu_renderer *r) {
    free_bake(r);
    float bs = 2.0f;
    if (r->w * bs > r->max_tex) bs = (float)r->max_tex / (float)r->w;
    if (r->h * bs > r->max_tex) bs = (float)r->max_tex / (float)r->h;
    while (bs > 1.0f && (double)r->w * r->h * bs * bs > 14e6) bs *= 0.85f;
    if (bs < 1.0f) bs = 1.0f;
    int bw = (int)ceilf((float)r->w * bs), bh = (int)ceilf((float)r->h * bs);
    r->bake_tex[0] = make_tex(bw, bh, r->hdr_ok, 1, 1);
    r->bake_tex[1] = make_tex(bw, bh, r->hdr_ok, 1, 1);
    glGenFramebuffers(1, &r->bake_fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, r->bake_fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, r->bake_tex[0], 0);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT1, GL_TEXTURE_2D, r->bake_tex[1], 0);
    if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
        VU_LOGE("bake framebuffer incomplete");
        free_bake(r);
        return -1;
    }
    const GLenum bufs[2] = {GL_COLOR_ATTACHMENT0, GL_COLOR_ATTACHMENT1};
    glDrawBuffers(2, bufs);
    glViewport(0, 0, bw, bh);
    glDisable(GL_BLEND);
    glUseProgram(r->bake.id);
    glUniform2f(r->bake.res, (float)bw, (float)bh);
    glUniform1f(r->bake.time, 0.0f);
    draw_tri();
    for (int i = 0; i < 2; i++) {
        glBindTexture(GL_TEXTURE_2D, r->bake_tex[i]);
        glGenerateMipmap(GL_TEXTURE_2D);
    }
    r->bake_w = r->w;
    r->bake_h = r->h;
    VU_LOGI("baked static layers at %dx%d (%.2fx)", bw, bh, bs);
    return 0;
}

static int rebuild_scene(vu_renderer *r) {
    free_scene(r);
    float ss = 2.0f;
    while (ss > 1.0f && ((double)r->w * ss * r->h * ss > 9e6 || r->w * ss > r->max_tex || r->h * ss > r->max_tex)) ss -= 0.25f;
    if (ss < 1.0f) ss = 1.0f;
    r->ss = ss;
    r->sw = (int)ceilf((float)r->w * ss);
    r->sh = (int)ceilf((float)r->h * ss);
    r->scene_tex[0] = make_tex(r->sw, r->sh, 1, 1, 0);
    r->scene_tex[1] = make_tex(r->sw, r->sh, 1, 1, 0);
    glGenFramebuffers(1, &r->scene_fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, r->scene_fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, r->scene_tex[0], 0);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT1, GL_TEXTURE_2D, r->scene_tex[1], 0);
    if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
        VU_LOGE("scene framebuffer incomplete");
        free_scene(r);
        return -1;
    }
    int b1w = r->sw / 4, b1h = r->sh / 4, b2w = r->sw / 12, b2h = r->sh / 12;
    if (make_rt(&r->bl[0], b1w, b1h, 1) || make_rt(&r->bl[1], b1w, b1h, 1) || make_rt(&r->bl[2], b2w, b2h, 1) ||
        make_rt(&r->bl[3], b2w, b2h, 1)) {
        VU_LOGE("bloom targets incomplete");
        free_scene(r);
        return -1;
    }
    return 0;
}

/* ------------------------------------------------------------------ setup */

static int has_ext(const char *name) {
    GLint n = 0;
    glGetIntegerv(GL_NUM_EXTENSIONS, &n);
    for (GLint i = 0; i < n; i++) {
        const char *e = (const char *)glGetStringi(GL_EXTENSIONS, (GLuint)i);
        if (e && strcmp(e, name) == 0) return 1;
    }
    return 0;
}

static int contains_ci(const char *hay, const char *needle) {
    size_t n = strlen(needle);
    for (; *hay; hay++) {
        size_t i = 0;
        while (i < n && hay[i] && (hay[i] | 0x20) == (needle[i] | 0x20)) i++;
        if (i == n) return 1;
    }
    return 0;
}

static vu_quality auto_quality(const vu_renderer *r) {
    static const char *soft[] = {"llvmpipe", "softpipe", "swiftshader", "software", "gdi generic", "microsoft basic", NULL};
    static const char *weak[] = {"mali-4", "mali-t", "mali-g31", "mali-g51", "adreno (tm) 3", "adreno (tm) 4", "adreno (tm) 5",
                                 "powervr sgx", "powervr ge", "videocore", "vivante", "tegra 2", "tegra 3", NULL};
    for (int i = 0; soft[i]; i++) if (contains_ci(r->gpu, soft[i])) return VU_Q_LITE;
    if (r->max_tex < 2048 || r->ram_mb < 1024) return VU_Q_LITE;
    for (int i = 0; weak[i]; i++) if (contains_ci(r->gpu, weak[i])) return r->hdr_ok ? VU_Q_HIGH : VU_Q_LITE;
    if (r->hdr_ok && r->max_tex >= 4096 && r->ram_mb >= 3000) return VU_Q_ULTRA;
    return r->hdr_ok ? VU_Q_HIGH : VU_Q_LITE;
}

static const char *qname(vu_quality q) {
    return q == VU_Q_LITE ? "lite" : q == VU_Q_HIGH ? "high" : q == VU_Q_ULTRA ? "ultra" : "auto";
}

static void update_info(vu_renderer *r) {
    snprintf(r->info, sizeof r->info, "quality=%s gpu=\"%s\" max_tex=%d hdr=%d ram=%ldMB api=%s", qname(r->q), r->gpu,
             r->max_tex, r->hdr_ok, r->ram_mb, r->es ? "GLES" : "GL");
}

vu_renderer *vu_renderer_create(vu_quality q) {
    vu_renderer *r = (vu_renderer *)calloc(1, sizeof(*r));
    if (!r) return NULL;
    r->es = VU_GL_IS_ES();
    const char *gr = (const char *)glGetString(GL_RENDERER);
    snprintf(r->gpu, sizeof r->gpu, "%s", gr ? gr : "unknown");
    GLint mt = 2048;
    glGetIntegerv(GL_MAX_TEXTURE_SIZE, &mt);
    r->max_tex = mt;
    long pages = sysconf(_SC_PHYS_PAGES), psz = sysconf(_SC_PAGE_SIZE);
    r->ram_mb = (pages > 0 && psz > 0) ? (long)((double)pages * (double)psz / 1048576.0) : 2048;
    r->hdr_ok = !r->es || has_ext("GL_EXT_color_buffer_float") || has_ext("GL_EXT_color_buffer_half_float");

    vu_quality want = q;
    const char *env = getenv("VU_QUALITY");
    if (env && *env) {
        if (!strcmp(env, "lite")) want = VU_Q_LITE;
        else if (!strcmp(env, "high")) want = VU_Q_HIGH;
        else if (!strcmp(env, "ultra")) want = VU_Q_ULTRA;
    }
    if (want == VU_Q_AUTO) want = auto_quality(r);
    if (want != VU_Q_LITE && !r->hdr_ok && want == VU_Q_ULTRA) want = VU_Q_HIGH;
    r->q = want;

    glGenVertexArrays(1, &r->vao);
    glBindVertexArray(r->vao);

    for (;;) {
        if (build_programs(r) == 0) break;
        if (r->q == VU_Q_LITE) {
            VU_LOGE("could not build shaders");
            free(r);
            return NULL;
        }
        r->q = (vu_quality)(r->q - 1);
        VU_LOGI("falling back to %s", qname(r->q));
    }
    r->t0 = r->last = now_s();
    r->lever = -1.0f;
    update_info(r);
    VU_LOGI("%s", r->info);
    return r;
}

void vu_renderer_destroy(vu_renderer *r) {
    if (!r) return;
    free_programs(r);
    free_bake(r);
    free_scene(r);
    if (r->vao) glDeleteVertexArrays(1, &r->vao);
    free(r);
}

void vu_renderer_resize(vu_renderer *r, int w, int h) {
    if (!r || w < 1 || h < 1) return;
    if (w == r->w && h == r->h) return;
    r->w = w;
    r->h = h;
    r->resize_t = now_s();
}

void vu_renderer_set_target(vu_renderer *r, unsigned int fbo) { r->target = fbo; }

void vu_renderer_set_mode(vu_renderer *r, int led, int animate) {
    r->mode_target = led ? 1 : 0;
    if (!animate) {
        r->lever = led ? 1.0f : -1.0f;
        r->lever_v = 0.0f;
    }
}

int vu_renderer_get_mode(const vu_renderer *r) { return r->mode_target; }

void vu_renderer_set_tilt(vu_renderer *r, float x, float y) {
    r->tilt_t[0] = fmaxf(-1.0f, fminf(1.0f, x));
    r->tilt_t[1] = fmaxf(-1.0f, fminf(1.0f, y));
}

int vu_renderer_hit_toggle(const vu_renderer *r, float x, float y) {
    if (r->w < 1) return 0;
    float s = fminf((float)r->w / CANVAS_W, (float)r->h / CANVAS_H);
    float px = (x - 0.5f * (float)r->w) / s, py = (0.5f * (float)r->h - y) / s;
    return px > -0.38f && px < 0.31f && py > -0.47f && py < -0.30f;
}

vu_quality vu_renderer_quality(const vu_renderer *r) { return r->q; }
const char *vu_renderer_info(const vu_renderer *r) { return r->info; }

/* ------------------------------------------------------------------ frame */

static float smoothstepf(float a, float b, float x) {
    float t = fmaxf(0.0f, fminf(1.0f, (x - a) / (b - a)));
    return t * t * (3.0f - 2.0f * t);
}

static void upload_live(const vu_renderer *r, const scene_prog *sp, const vu_state *st, int w, int h, float t, float mode,
                        float lamp) {
    glUseProgram(sp->id);
    glUniform2f(sp->res, (float)w, (float)h);
    glUniform1f(sp->time, t);
    glUniform2f(sp->needle, st->needle[0], st->needle[1]);
    glUniform2f(sp->leddb, st->led_db[0], st->led_db[1]);
    glUniform2f(sp->peakdb, st->peak_db[0], st->peak_db[1]);
    glUniform2f(sp->clip, st->clip[0], st->clip[1]);
    glUniform1f(sp->mode, mode);
    glUniform1f(sp->lever, r->lever);
    glUniform1f(sp->lamp, lamp);
    glUniform2f(sp->tilt, r->tilt_c[0], r->tilt_c[1]);
}

void vu_renderer_draw(vu_renderer *r, const vu_state *st) {
    if (!r || r->w < 1) return;
    double now = now_s();
    float dt = (float)(now - r->last);
    r->last = now;
    if (dt > 0.1f) dt = 0.1f;

    /* toggle lever: under-damped spring; LED/analogue crossfade rides the lever */
    {
        float tgt = r->mode_target ? 1.0f : -1.0f;
        const float k = 650.0f, c = 2.0f * 0.40f * sqrtf(650.0f);
        int n = (int)ceilf(dt / 0.004f);
        if (n < 1) n = 1;
        float h = dt / (float)n;
        for (int i = 0; i < n; i++) {
            r->lever_v += (k * (tgt - r->lever) - c * r->lever_v) * h;
            r->lever += r->lever_v * h;
        }
        float a = 1.0f - expf(-dt / 0.08f);
        r->tilt_c[0] += (r->tilt_t[0] - r->tilt_c[0]) * a;
        r->tilt_c[1] += (r->tilt_t[1] - r->tilt_c[1]) * a;
    }
    float mode = smoothstepf(-0.55f, 0.75f, r->lever);
    float t = (float)(now - r->t0);
    float lamp = 1.0f + 0.016f * sinf(t * 2.3f) + 0.010f * sinf(t * 7.1f + 1.3f);

    glBindVertexArray(r->vao);
    glDisable(GL_BLEND);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_CULL_FACE);
    glDisable(GL_SCISSOR_TEST);

    if (r->q != VU_Q_LITE) {
        int need = r->bake_w != r->w || r->bake_h != r->h;
        if (need && (r->bake_w == 0 || now - r->resize_t > 0.15)) {
            if (rebuild_bake(r) != 0) {
                /* cannot bake: drop to lite */
                free_bake(r);
                free_programs(r);
                r->q = VU_Q_LITE;
                if (build_programs(r) != 0) return;
                update_info(r);
            }
        }
    }

    if (r->q == VU_Q_ULTRA && (r->sw == 0 || r->ss <= 0.0f ||
                               (int)ceilf((float)r->w * r->ss) != r->sw || (int)ceilf((float)r->h * r->ss) != r->sh)) {
        if (rebuild_scene(r) != 0) {
            free_scene(r);
            free_programs(r);
            r->q = VU_Q_HIGH;
            if (build_programs(r) != 0) return;
            update_info(r);
        }
    }

    if (r->q != VU_Q_LITE) {
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, r->bake_tex[0]);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, r->bake_tex[1]);
    }

    if (r->q == VU_Q_ULTRA) {
        /* 1. scene, supersampled, with emissive MRT */
        glBindFramebuffer(GL_FRAMEBUFFER, r->scene_fbo);
        const GLenum bufs[2] = {GL_COLOR_ATTACHMENT0, GL_COLOR_ATTACHMENT1};
        glDrawBuffers(2, bufs);
        glViewport(0, 0, r->sw, r->sh);
        upload_live(r, &r->live, st, r->sw, r->sh, t, mode, lamp);
        glUniform1i(r->live.bake0, 0);
        glUniform1i(r->live.bake1, 1);
        draw_tri();

        /* 2. bloom chain */
        glUseProgram(r->p_blur);
        glUniform1i(r->u_blur_src, 0);
        glActiveTexture(GL_TEXTURE0);
        const float dir[4][2] = {{1, 0}, {0, 1}, {1, 0}, {0, 1}};
        for (int i = 0; i < 4; i++) {
            GLuint s = i == 0 ? r->scene_tex[1] : r->bl[i - 1].tex; /* emissive -> H -> V -> H -> V */
            glBindFramebuffer(GL_FRAMEBUFFER, r->bl[i].fbo);
            glViewport(0, 0, r->bl[i].w, r->bl[i].h);
            glBindTexture(GL_TEXTURE_2D, s);
            glUniform2f(r->u_blur_texel, dir[i][0] / (float)r->bl[i].w, dir[i][1] / (float)r->bl[i].h);
            draw_tri();
        }

        /* 3. resolve + bloom + tonemap into the target */
        glBindFramebuffer(GL_FRAMEBUFFER, r->target);
        const GLenum one = r->target ? GL_COLOR_ATTACHMENT0 : GL_BACK;
        glDrawBuffers(1, &one);
        glViewport(0, 0, r->w, r->h);
        glUseProgram(r->p_comp);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, r->scene_tex[0]);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, r->bl[1].tex);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, r->bl[3].tex);
        glUniform1i(r->u_comp_scene, 0);
        glUniform1i(r->u_comp_b1, 1);
        glUniform1i(r->u_comp_b2, 2);
        glUniform2f(r->u_comp_dst, (float)r->w, (float)r->h);
        glUniform1f(r->u_comp_bloom, 0.55f);
        draw_tri();
        glActiveTexture(GL_TEXTURE0);
    } else {
        glBindFramebuffer(GL_FRAMEBUFFER, r->target);
        const GLenum one = r->target ? GL_COLOR_ATTACHMENT0 : GL_BACK;
        glDrawBuffers(1, &one);
        glViewport(0, 0, r->w, r->h);
        upload_live(r, &r->live, st, r->w, r->h, t, mode, lamp);
        if (r->q != VU_Q_LITE) {
            glUniform1i(r->live.bake0, 0);
            glUniform1i(r->live.bake1, 1);
        }
        draw_tri();
    }
}
