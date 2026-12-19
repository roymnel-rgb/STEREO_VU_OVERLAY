#define _POSIX_C_SOURCE 200809L
#include "vu_core.h"

#include <math.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif
#ifndef M_SQRT2
#define M_SQRT2 1.41421356237309504880
#endif

#define VU_ZETA 0.8       /* 1.5% overshoot */
#define VU_T99 0.300      /* seconds to 99% of a step */
#define LED_ATTACK_S 0.0025
#define LED_RELEASE_DBPS 15.0
#define PEAK_HOLD_S 1.2
#define PEAK_FALL_DBPS 40.0
#define CLIP_THRESHOLD 0.989
#define STARVE_S 0.06

struct vu_core {
    pthread_mutex_t mu;
    double sr;
    int blk;      /* frames per 1 ms block */
    double dt;    /* seconds per block */
    double ref;   /* linear amplitude of 0 VU (sine RMS) */
    double omega;

    int acc_n;
    double sum_abs[2];
    double max_abs[2];

    double nx[2], nv[2];
    double env[2];
    double led_db[2];
    double peak_db[2], peak_hold[2];
    double clip[2], clip_hold[2];

    double last_push;
    double silence_t;
};

static double now_s(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double)ts.tv_sec + (double)ts.tv_nsec * 1e-9;
}

/* Find omega so the unit step response first reaches 0.99 at VU_T99. */
static double solve_omega(void) {
    const double z = VU_ZETA;
    double x = 0.0, v = 0.0, t = 0.0;
    const double h = 1e-5;
    while (t < 60.0) {
        double a = (1.0 - x) - 2.0 * z * v;
        v += a * h;
        x += v * h;
        t += h;
        if (x >= 0.99) break;
    }
    return t / VU_T99;
}

vu_core *vu_core_create(float sample_rate) {
    vu_core *c = (vu_core *)calloc(1, sizeof(*c));
    if (!c) return NULL;
    pthread_mutex_init(&c->mu, NULL);
    c->sr = sample_rate > 8000.0f ? sample_rate : 48000.0;
    c->blk = (int)lround(c->sr * 0.001);
    if (c->blk < 1) c->blk = 1;
    c->dt = (double)c->blk / c->sr;
    c->ref = pow(10.0, -18.0 / 20.0);
    c->omega = solve_omega();
    for (int i = 0; i < 2; i++) {
        c->led_db[i] = VU_LED_MIN_DB;
        c->peak_db[i] = VU_LED_MIN_DB;
    }
    c->last_push = 0.0;
    c->silence_t = 0.0;
    return c;
}

void vu_core_destroy(vu_core *c) {
    if (!c) return;
    pthread_mutex_destroy(&c->mu);
    free(c);
}

void vu_core_set_reference(vu_core *c, float dbfs) {
    pthread_mutex_lock(&c->mu);
    c->ref = pow(10.0, (double)dbfs / 20.0);
    pthread_mutex_unlock(&c->mu);
}

double vu_core_omega(const vu_core *c) { return c->omega; }

static void step_block(vu_core *c) {
    const double dt = c->dt;
    const double k_avg = M_PI / (2.0 * M_SQRT2); /* rectified avg -> RMS of a sine */
    const double w = c->omega;
    for (int ch = 0; ch < 2; ch++) {
        double avg = c->sum_abs[ch] / (double)c->acc_n;
        double mx = c->max_abs[ch];
        c->sum_abs[ch] = 0.0;
        c->max_abs[ch] = 0.0;

        /* --- VU needle: 2nd order system driven by the rectified average --- */
        double u = avg * k_avg / c->ref;
        double a = w * w * (u - c->nx[ch]) - 2.0 * VU_ZETA * w * c->nv[ch];
        c->nv[ch] += a * dt;
        c->nx[ch] += c->nv[ch] * dt;
        if (c->nx[ch] > VU_NEEDLE_MAX + 0.03) { /* pin stop */
            c->nx[ch] = VU_NEEDLE_MAX + 0.03;
            if (c->nv[ch] > 0.0) c->nv[ch] *= -0.3;
        }
        if (c->nx[ch] < 0.0) {
            c->nx[ch] = 0.0;
            if (c->nv[ch] < 0.0) c->nv[ch] *= -0.3;
        }

        /* --- LED quasi-peak --- */
        double m = mx / c->ref;
        if (m > c->env[ch]) c->env[ch] += (m - c->env[ch]) * (1.0 - exp(-dt / LED_ATTACK_S));
        else c->env[ch] = m;
        double db = 20.0 * log10(c->env[ch] > 1e-7 ? c->env[ch] : 1e-7);
        double fall = c->led_db[ch] - LED_RELEASE_DBPS * dt;
        c->led_db[ch] = db > fall ? db : fall;
        if (c->led_db[ch] < VU_LED_MIN_DB) c->led_db[ch] = VU_LED_MIN_DB;

        if (c->led_db[ch] >= c->peak_db[ch]) {
            c->peak_db[ch] = c->led_db[ch];
            c->peak_hold[ch] = PEAK_HOLD_S;
        } else if (c->peak_hold[ch] > 0.0) {
            c->peak_hold[ch] -= dt;
        } else {
            double p = c->peak_db[ch] - PEAK_FALL_DBPS * dt;
            c->peak_db[ch] = p > c->led_db[ch] ? p : c->led_db[ch];
        }

        /* --- clip lamp (full scale) --- */
        if (mx >= CLIP_THRESHOLD) {
            c->clip[ch] = 1.0;
            c->clip_hold[ch] = 0.12;
        } else if (c->clip_hold[ch] > 0.0) {
            c->clip_hold[ch] -= dt;
        } else {
            c->clip[ch] -= dt / 0.7;
            if (c->clip[ch] < 0.0) c->clip[ch] = 0.0;
        }
    }
    c->acc_n = 0;
}

static inline void feed(vu_core *c, float l, float r) {
    double al = fabs((double)l), ar = fabs((double)r);
    c->sum_abs[0] += al;
    c->sum_abs[1] += ar;
    if (al > c->max_abs[0]) c->max_abs[0] = al;
    if (ar > c->max_abs[1]) c->max_abs[1] = ar;
    if (++c->acc_n >= c->blk) step_block(c);
}

void vu_core_push_f32(vu_core *c, const float *x, int frames, int channels) {
    if (!c || !x || frames <= 0 || channels <= 0) return;
    pthread_mutex_lock(&c->mu);
    if (channels == 1) {
        for (int i = 0; i < frames; i++) feed(c, x[i], x[i]);
    } else {
        for (int i = 0; i < frames; i++) feed(c, x[i * channels], x[i * channels + 1]);
    }
    c->last_push = now_s();
    c->silence_t = 0.0;
    pthread_mutex_unlock(&c->mu);
}

void vu_core_push_s16(vu_core *c, const int16_t *x, int frames, int channels) {
    if (!c || !x || frames <= 0 || channels <= 0) return;
    const float k = 1.0f / 32768.0f;
    pthread_mutex_lock(&c->mu);
    if (channels == 1) {
        for (int i = 0; i < frames; i++) feed(c, x[i] * k, x[i] * k);
    } else {
        for (int i = 0; i < frames; i++)
            feed(c, x[i * channels] * k, x[i * channels + 1] * k);
    }
    c->last_push = now_s();
    c->silence_t = 0.0;
    pthread_mutex_unlock(&c->mu);
}

void vu_core_tick(vu_core *c) {
    if (!c) return;
    pthread_mutex_lock(&c->mu);
    double now = now_s();
    if (c->last_push <= 0.0) c->last_push = now; /* never fed: idle from start */
    double idle_from = c->last_push + STARVE_S;
    if (now > idle_from) {
        if (c->silence_t < idle_from) c->silence_t = idle_from;
        int guard = 0;
        while (c->silence_t + c->dt <= now && guard++ < 2000) {
            for (int i = 0; i < c->blk; i++) feed(c, 0.0f, 0.0f);
            c->silence_t += c->dt;
        }
    }
    pthread_mutex_unlock(&c->mu);
}

void vu_core_get(vu_core *c, vu_state *out) {
    pthread_mutex_lock(&c->mu);
    for (int i = 0; i < 2; i++) {
        out->needle[i] = (float)c->nx[i];
        out->led_db[i] = (float)c->led_db[i];
        out->peak_db[i] = (float)c->peak_db[i];
        out->clip[i] = (float)c->clip[i];
    }
    pthread_mutex_unlock(&c->mu);
}
