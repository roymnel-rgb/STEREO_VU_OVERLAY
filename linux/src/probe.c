/* vu-probe: headless check of the audio path. Prints meter values 10x/second. */
#define _POSIX_C_SOURCE 200809L
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "audio_pulse.h"
#include "vu_core.h"

static volatile sig_atomic_t quit;
static void on_sig(int s) { (void)s; quit = 1; }

int main(int argc, char **argv) {
    const char *sink = NULL;
    int seconds = 0;
    float ref = -18.0f;
    for (int i = 1; i < argc; i++) {
        if (!strncmp(argv[i], "--sink=", 7)) sink = argv[i] + 7;
        else if (!strncmp(argv[i], "--seconds=", 10)) seconds = atoi(argv[i] + 10);
        else if (!strncmp(argv[i], "--ref=", 6)) ref = (float)atof(argv[i] + 6);
    }
    signal(SIGINT, on_sig);
    vu_core *core = vu_core_create(48000.0f);
    vu_core_set_reference(core, ref);
    vu_pulse *p = vu_pulse_start(core, sink, 1);
    if (!p) { fprintf(stderr, "could not start capture\n"); return 1; }
    for (int t = 0; !quit && (seconds == 0 || t < seconds * 10); t++) {
        struct timespec ts = {0, 100 * 1000000L};
        nanosleep(&ts, NULL);
        vu_core_tick(core);
        vu_state st;
        vu_core_get(core, &st);
        printf("needle L %.3f R %.3f | led L %6.1f R %6.1f dB | peak L %6.1f R %6.1f | clip %.1f %.1f\n", st.needle[0],
               st.needle[1], st.led_db[0], st.led_db[1], st.peak_db[0], st.peak_db[1], st.clip[0], st.clip[1]);
        fflush(stdout);
    }
    vu_pulse_stop(p);
    vu_core_destroy(core);
    return 0;
}
