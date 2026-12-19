/*
 * vu_core - audio ballistics for the stereo VU / LED meter.
 *
 * Needle channel : ANSI C16.5 style VU movement. Full-wave rectified average,
 *                  second-order mechanical model tuned so a step input reaches
 *                  99% in 300 ms with ~1.5% overshoot. Needle deflection is
 *                  linear in voltage: 1.0 == 0 VU, +3 VU == 1.4125.
 * LED channel    : quasi-peak (fast attack, 15 dB/s release) in dB relative
 *                  to 0 VU, plus a peak-hold dot and a latched clip lamp.
 *
 * 0 VU maps to a configurable dBFS level (default -18 dBFS RMS sine).
 * Thread safe: push from the audio thread, get from the render thread.
 */
#ifndef VU_CORE_H
#define VU_CORE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define VU_NEEDLE_MAX 1.4125f /* +3 VU */
#define VU_LED_MIN_DB (-60.0f)

typedef struct vu_core vu_core;

typedef struct {
    float needle[2]; /* deflection, 1.0 = 0 VU */
    float led_db[2]; /* quasi-peak, dB re 0 VU */
    float peak_db[2]; /* held peak, dB re 0 VU */
    float clip[2];   /* 0..1 peak lamp */
} vu_state;

vu_core *vu_core_create(float sample_rate);
void vu_core_destroy(vu_core *c);

/* dBFS (RMS of a sine) that reads 0 VU. -18 = EBU/SMPTE-ish, -20 = SMPTE. */
void vu_core_set_reference(vu_core *c, float dbfs_at_0vu);

/* Interleaved samples. channels==1 is duplicated to both sides, >2 uses 0/1. */
void vu_core_push_f32(vu_core *c, const float *x, int frames, int channels);
void vu_core_push_s16(vu_core *c, const int16_t *x, int frames, int channels);

/* Call once per video frame: lets meters fall back when audio stops arriving. */
void vu_core_tick(vu_core *c);

void vu_core_get(vu_core *c, vu_state *out);

/* Exposed for tests. */
double vu_core_omega(const vu_core *c);

#ifdef __cplusplus
}
#endif
#endif
