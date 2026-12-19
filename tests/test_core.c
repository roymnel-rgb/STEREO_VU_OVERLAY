/* Verifies the VU ballistics against the ANSI C16.5 targets. */
#include "vu_core.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif
#ifndef M_SQRT2
#define M_SQRT2 1.41421356237309504880
#endif

static int fails = 0;
#define CHECK(cond, ...)                         \
    do {                                         \
        if (!(cond)) {                           \
            printf("FAIL: " __VA_ARGS__);        \
            printf("\n");                        \
            fails++;                             \
        } else {                                 \
            printf("ok:   " __VA_ARGS__);        \
            printf("\n");                        \
        }                                        \
    } while (0)

static void sine(vu_core *c, double dbfs_rms, double hz, double seconds, double *t_inout,
                 double *unused, double *peakval, vu_state *last) {
    const double sr = 48000.0;
    double amp = pow(10.0, dbfs_rms / 20.0) * M_SQRT2;
    int n = (int)(seconds * sr);
    float buf[480 * 2];
    int done = 0;
    while (done < n) {
        int m = n - done < 480 ? n - done : 480;
        for (int i = 0; i < m; i++) {
            float s = (float)(amp * sin(2.0 * M_PI * hz * (*t_inout)));
            buf[2 * i] = s;
            buf[2 * i + 1] = s;
            *t_inout += 1.0 / sr;
        }
        vu_core_push_f32(c, buf, m, 2);
        done += m;
        vu_core_get(c, last);
        if (peakval && last->needle[0] > *peakval) *peakval = last->needle[0];
    }
}

int main(void) {
    vu_core *c = vu_core_create(48000.0f);
    double t = 0.0;
    vu_state st;

    /* 0 VU calibration: -18 dBFS RMS sine reads 1.0 */
    sine(c, -18.0, 1000.0, 3.0, &t, NULL, NULL, &st);
    CHECK(fabs(st.needle[0] - 1.0) < 0.015, "1 kHz -18 dBFS reads 0 VU (needle=%.4f)", st.needle[0]);

    /* +3 VU */
    sine(c, -15.0, 1000.0, 3.0, &t, NULL, NULL, &st);
    CHECK(fabs(st.needle[0] - 1.4125) < 0.03, "-15 dBFS reads +3 VU (needle=%.4f)", st.needle[0]);

    /* -20 VU */
    sine(c, -38.0, 1000.0, 4.0, &t, NULL, NULL, &st);
    CHECK(fabs(st.needle[0] - 0.1) < 0.006, "-38 dBFS reads -20 VU (needle=%.4f)", st.needle[0]);

    /* Step response timing + overshoot, measured by 1 ms stepping of a fresh core */
    vu_core *d = vu_core_create(48000.0f);
    double td = 0.0, peak = 0.0;
    double t_hit = -1.0;
    {
        const double sr = 48000.0, amp = pow(10.0, -18.0 / 20.0) * M_SQRT2;
        float buf[48 * 2];
        for (int ms = 0; ms < 1500; ms++) {
            for (int i = 0; i < 48; i++) {
                float s = (float)(amp * sin(2.0 * M_PI * 1000.0 * td));
                buf[2 * i] = s;
                buf[2 * i + 1] = s;
                td += 1.0 / sr;
            }
            vu_core_push_f32(d, buf, 48, 2);
            vu_core_get(d, &st);
            if (t_hit < 0.0 && st.needle[0] >= 0.99) t_hit = (ms + 1) * 0.001;
            if (st.needle[0] > peak) peak = st.needle[0];
        }
    }
    CHECK(fabs(t_hit - 0.300) < 0.015, "99%% rise time %.0f ms (target 300)", t_hit * 1000.0);
    CHECK(peak > 1.008 && peak < 1.025, "overshoot %.2f%% (target ~1.5%%)", (peak - 1.0) * 100.0);
    printf("      omega=%.3f rad/s\n", vu_core_omega(d));

    /* LED quasi-peak catches a single-sample click that the VU needle ignores */
    vu_core *e = vu_core_create(48000.0f);
    {
        float z[480 * 2] = {0};
        for (int i = 0; i < 100; i++) vu_core_push_f32(e, z, 480, 2);
        z[2 * 100] = 0.9f;
        vu_core_push_f32(e, z, 480, 2);
        vu_core_get(e, &st);
        CHECK(st.led_db[0] > -20.0f, "LED reacts to 0.9 click (led_db=%.1f)", st.led_db[0]);
        CHECK(st.needle[0] < 0.2f, "needle barely moves (needle=%.3f)", st.needle[0]);
        CHECK(st.peak_db[0] >= st.led_db[0], "peak hold >= led (%.1f)", st.peak_db[0]);
    }

    /* Clip lamp */
    {
        float z[480 * 2];
        for (int i = 0; i < 960; i++) z[i] = (i % 2 ? 1.0f : -1.0f);
        vu_core_push_f32(e, z, 480, 2);
        vu_core_get(e, &st);
        CHECK(st.clip[0] > 0.9f, "clip lamp lit (%.2f)", st.clip[0]);
    }

    vu_core_destroy(c);
    vu_core_destroy(d);
    vu_core_destroy(e);
    printf(fails ? "\n%d FAILED\n" : "\nall passed\n", fails);
    return fails ? 1 : 0;
}
