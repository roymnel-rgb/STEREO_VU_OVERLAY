/*
 * Headless renderer: draws a set of meter scenarios into PPM files.
 *   render_cli <out-prefix> [lite|high|ultra] [width] [height] [gl|es]
 * Uses EGL surfaceless (Mesa), so it runs without a display.
 */
#define _POSIX_C_SOURCE 200809L
#include <epoxy/egl.h>
#include <epoxy/gl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "vu_render.h"

static void sleep_ms(int ms) {
    struct timespec ts = {ms / 1000, (ms % 1000) * 1000000L};
    nanosleep(&ts, NULL);
}

static int write_ppm(const char *path, const unsigned char *rgba, int w, int h, int checker) {
    FILE *f = fopen(path, "wb");
    if (!f) return -1;
    fprintf(f, "P6\n%d %d\n255\n", w, h);
    for (int y = h - 1; y >= 0; y--) {
        for (int x = 0; x < w; x++) {
            const unsigned char *p = rgba + 4 * ((size_t)y * w + x);
            float a = p[3] / 255.0f;
            /* backdrop: soft blue-grey gradient with optional checker, then premult-over */
            float bg = checker ? (((x / 16 + y / 16) & 1) ? 0.62f : 0.50f) : 0.40f + 0.25f * (float)y / (float)h;
            unsigned char o[3];
            for (int c = 0; c < 3; c++) {
                float v = p[c] / 255.0f + (1.0f - a) * bg * (c == 2 ? 1.08f : 1.0f);
                o[c] = (unsigned char)(v > 1.0f ? 255 : v * 255.0f + 0.5f);
            }
            fwrite(o, 1, 3, f);
        }
    }
    fclose(f);
    return 0;
}

int main(int argc, char **argv) {
    const char *prefix = argc > 1 ? argv[1] : "out";
    vu_quality q = VU_Q_AUTO;
    if (argc > 2) q = !strcmp(argv[2], "lite") ? VU_Q_LITE : !strcmp(argv[2], "high") ? VU_Q_HIGH : !strcmp(argv[2], "ultra") ? VU_Q_ULTRA : VU_Q_AUTO;
    int W = argc > 3 ? atoi(argv[3]) : 1136;
    int H = argc > 4 ? atoi(argv[4]) : (int)(W / vu_canvas_aspect() + 0.5f);
    int use_es = !(argc > 5 && !strcmp(argv[5], "gl"));

    typedef EGLDisplay (*get_plat_t)(EGLenum, void *, const EGLint *);
    get_plat_t get_plat = (get_plat_t)eglGetProcAddress("eglGetPlatformDisplayEXT");
    EGLDisplay dpy = get_plat ? get_plat(EGL_PLATFORM_SURFACELESS_MESA, EGL_DEFAULT_DISPLAY, NULL) : EGL_NO_DISPLAY;
    EGLint maj, min;
    if (dpy == EGL_NO_DISPLAY || !eglInitialize(dpy, &maj, &min)) {
        fprintf(stderr, "EGL init failed\n");
        return 1;
    }
    eglBindAPI(use_es ? EGL_OPENGL_ES_API : EGL_OPENGL_API);
    const EGLint cfg_attr[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE,
                               use_es ? EGL_OPENGL_ES3_BIT : EGL_OPENGL_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8,
                               EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE};
    EGLConfig cfg;
    EGLint n = 0;
    if (!eglChooseConfig(dpy, cfg_attr, &cfg, 1, &n) || n < 1) {
        fprintf(stderr, "no EGL config\n");
        return 1;
    }
    const EGLint ctx_es[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 0, EGL_NONE};
    const EGLint ctx_gl[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 3, EGL_CONTEXT_OPENGL_PROFILE_MASK,
                             EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT, EGL_NONE};
    EGLContext ctx = eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, use_es ? ctx_es : ctx_gl);
    const EGLint pb[] = {EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE};
    EGLSurface surf = eglCreatePbufferSurface(dpy, cfg, pb);
    if (ctx == EGL_NO_CONTEXT || !eglMakeCurrent(dpy, surf, surf, ctx)) {
        fprintf(stderr, "context failed (0x%x)\n", eglGetError());
        return 1;
    }
    fprintf(stderr, "GL: %s | %s\n", glGetString(GL_RENDERER), glGetString(GL_VERSION));

    vu_renderer *r = vu_renderer_create(q);
    if (!r) return 1;
    fprintf(stderr, "%s\n", vu_renderer_info(r));
    vu_renderer_resize(r, W, H);

    GLuint tex, fbo;
    glGenTextures(1, &tex);
    glBindTexture(GL_TEXTURE_2D, tex);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, W, H, 0, GL_RGBA, GL_UNSIGNED_BYTE, NULL);
    glGenFramebuffers(1, &fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0);
    vu_renderer_set_target(r, fbo);

    unsigned char *px = (unsigned char *)malloc((size_t)W * H * 4);

    struct {
        const char *name;
        int led;
        int settle_ms;
        vu_state st;
        float tilt[2];
        int checker;
    } sc[] = {
        {"analog_mid", 0, 400, {{0.62f, 0.95f}, {-12.f, -3.f}, {-6.f, 0.f}, {0.f, 0.f}}, {0.f, 0.f}, 0},
        {"analog_hot", 0, 100, {{1.12f, 1.38f}, {0.f, 3.f}, {2.f, 4.f}, {0.f, 1.f}}, {0.5f, -0.3f}, 0},
        {"analog_zero", 0, 100, {{0.0f, 0.1f}, {-60.f, -20.f}, {-60.f, -20.f}, {0.f, 0.f}}, {-0.6f, 0.4f}, 1},
        {"led_mid", 1, 1200, {{0.62f, 0.95f}, {-9.2f, 0.4f}, {-5.f, 2.f}, {0.f, 0.f}}, {0.f, 0.f}, 0},
        {"led_hot", 1, 100, {{1.12f, 1.38f}, {-1.f, 3.f}, {0.f, 3.f}, {0.f, 1.f}}, {0.2f, 0.2f}, 0},
    };
    for (size_t i = 0; i < sizeof sc / sizeof sc[0]; i++) {
        vu_renderer_set_mode(r, sc[i].led, 1);
        vu_renderer_set_tilt(r, sc[i].tilt[0], sc[i].tilt[1]);
        int elapsed = 0;
        while (elapsed < sc[i].settle_ms) {
            vu_renderer_draw(r, &sc[i].st);
            glFinish();
            sleep_ms(30);
            elapsed += 30;
        }
        vu_renderer_draw(r, &sc[i].st);
        glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, px);
        char path[512];
        snprintf(path, sizeof path, "%s_%s.ppm", prefix, sc[i].name);
        write_ppm(path, px, W, H, sc[i].checker);
        fprintf(stderr, "wrote %s\n", path);
    }

    /* mid-flip frame: toggle to LED and grab ~70 ms into the throw */
    vu_renderer_set_mode(r, 0, 0);
    vu_state st = {{0.8f, 0.8f}, {-4.f, -4.f}, {-2.f, -2.f}, {0, 0}};
    vu_renderer_draw(r, &st);
    vu_renderer_set_mode(r, 1, 1);
    for (int i = 0; i < 3; i++) {
        sleep_ms(25);
        vu_renderer_draw(r, &st);
    }
    glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, px);
    char path[512];
    snprintf(path, sizeof path, "%s_midflip.ppm", prefix);
    write_ppm(path, px, W, H, 0);

    /* timing: average draw cost */
    struct timespec a, b;
    clock_gettime(CLOCK_MONOTONIC, &a);
    for (int i = 0; i < 10; i++) {
        vu_renderer_draw(r, &st);
        glFinish();
    }
    clock_gettime(CLOCK_MONOTONIC, &b);
    fprintf(stderr, "avg frame %.1f ms (software GL, not representative of a real GPU)\n",
            ((b.tv_sec - a.tv_sec) * 1e3 + (b.tv_nsec - a.tv_nsec) * 1e-6) / 10.0);

    vu_renderer_destroy(r);
    free(px);
    return 0;
}
