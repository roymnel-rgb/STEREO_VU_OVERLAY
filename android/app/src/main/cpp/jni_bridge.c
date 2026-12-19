/*
 * JNI glue. All the real work lives in shared/ (vu_core + vu_render); the
 * Kotlin side only owns audio capture, the overlay window and touch input.
 *
 * Threading: audio thread -> pushS16; GL thread -> surface calls and drawFrame;
 * UI thread -> setMode/setTilt/hitToggle. g_mu guards the renderer pointer.
 */
#include <jni.h>
#include <pthread.h>
#include <string.h>

#include "vu_core.h"
#include "vu_render.h"

#define JNI(name) Java_io_github_roymnelrgb_stereovu_NativeBridge_##name

static pthread_mutex_t g_mu = PTHREAD_MUTEX_INITIALIZER;
static vu_core *g_core;
static vu_renderer *g_r;
static int g_want_led;
static char g_info[320];

JNIEXPORT void JNICALL JNI(coreCreate)(JNIEnv *env, jclass c, jint sample_rate) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    if (!g_core) g_core = vu_core_create((float)sample_rate);
    pthread_mutex_unlock(&g_mu);
}

JNIEXPORT void JNICALL JNI(coreDestroy)(JNIEnv *env, jclass c) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    vu_core *old = g_core;
    g_core = NULL;
    pthread_mutex_unlock(&g_mu);
    vu_core_destroy(old);
}

JNIEXPORT void JNICALL JNI(setReference)(JNIEnv *env, jclass c, jfloat dbfs) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    if (g_core) vu_core_set_reference(g_core, dbfs);
    pthread_mutex_unlock(&g_mu);
}

JNIEXPORT void JNICALL JNI(pushS16)(JNIEnv *env, jclass c, jshortArray arr, jint frames, jint channels) {
    (void)c;
    jshort tmp[4096];
    if (channels < 1) return;
    jint per = 4096 / channels;
    jint done = 0;
    while (done < frames) {
        jint n = frames - done < per ? frames - done : per;
        (*env)->GetShortArrayRegion(env, arr, done * channels, n * channels, tmp);
        pthread_mutex_lock(&g_mu);
        vu_core *core = g_core;
        if (core) vu_core_push_s16(core, (const int16_t *)tmp, n, channels);
        pthread_mutex_unlock(&g_mu);
        done += n;
    }
}

JNIEXPORT jfloat JNICALL JNI(canvasAspect)(JNIEnv *env, jclass c) {
    (void)env; (void)c;
    return vu_canvas_aspect();
}

/* ---- GL thread ---- */

JNIEXPORT void JNICALL JNI(surfaceCreated)(JNIEnv *env, jclass c, jint quality, jboolean led) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    /* a lost context took its GL objects with it: just release the old struct */
    if (g_r) { vu_renderer_destroy(g_r); g_r = NULL; }
    g_want_led = led ? 1 : 0;
    g_r = vu_renderer_create((vu_quality)quality);
    if (g_r) {
        vu_renderer_set_mode(g_r, g_want_led, 0);
        strncpy(g_info, vu_renderer_info(g_r), sizeof g_info - 1);
    }
    pthread_mutex_unlock(&g_mu);
}

JNIEXPORT void JNICALL JNI(surfaceChanged)(JNIEnv *env, jclass c, jint w, jint h) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    if (g_r) vu_renderer_resize(g_r, w, h);
    pthread_mutex_unlock(&g_mu);
}

JNIEXPORT void JNICALL JNI(drawFrame)(JNIEnv *env, jclass c) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    if (g_r && g_core) {
        vu_state st;
        vu_core_tick(g_core);
        vu_core_get(g_core, &st);
        vu_renderer_set_target(g_r, 0);
        vu_renderer_draw(g_r, &st);
    }
    pthread_mutex_unlock(&g_mu);
}

JNIEXPORT void JNICALL JNI(surfaceDestroyed)(JNIEnv *env, jclass c) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    if (g_r) { vu_renderer_destroy(g_r); g_r = NULL; }
    pthread_mutex_unlock(&g_mu);
}

/* ---- UI thread ---- */

JNIEXPORT void JNICALL JNI(setMode)(JNIEnv *env, jclass c, jboolean led, jboolean animate) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    g_want_led = led ? 1 : 0;
    if (g_r) vu_renderer_set_mode(g_r, g_want_led, animate ? 1 : 0);
    pthread_mutex_unlock(&g_mu);
}

JNIEXPORT jboolean JNICALL JNI(getMode)(JNIEnv *env, jclass c) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    jboolean m = g_r ? (jboolean)vu_renderer_get_mode(g_r) : (jboolean)g_want_led;
    pthread_mutex_unlock(&g_mu);
    return m;
}

JNIEXPORT void JNICALL JNI(setTilt)(JNIEnv *env, jclass c, jfloat x, jfloat y) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    if (g_r) vu_renderer_set_tilt(g_r, x, y);
    pthread_mutex_unlock(&g_mu);
}

JNIEXPORT jboolean JNICALL JNI(hitToggle)(JNIEnv *env, jclass c, jfloat x, jfloat y) {
    (void)env; (void)c;
    pthread_mutex_lock(&g_mu);
    jboolean hit = g_r ? (jboolean)vu_renderer_hit_toggle(g_r, x, y) : JNI_FALSE;
    pthread_mutex_unlock(&g_mu);
    return hit;
}

JNIEXPORT jstring JNICALL JNI(info)(JNIEnv *env, jclass c) {
    (void)c;
    return (*env)->NewStringUTF(env, g_info);
}
