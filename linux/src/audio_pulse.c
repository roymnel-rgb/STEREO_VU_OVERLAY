#define _POSIX_C_SOURCE 200809L
#include "audio_pulse.h"

#include <pulse/pulseaudio.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define RATE 48000

struct vu_pulse {
    pa_threaded_mainloop *ml;
    pa_mainloop_api *api;
    pa_context *ctx;
    pa_stream *st;
    pa_time_event *retry;
    vu_core *core;
    char want_sink[256];
    char monitor[320];
    int verbose;
    int stopping;
};

static void connect_context(vu_pulse *p);
static void query_server(vu_pulse *p);

#define LOG(p, ...)                                   \
    do {                                              \
        if ((p)->verbose) {                           \
            fprintf(stderr, "[audio] " __VA_ARGS__);  \
            fputc('\n', stderr);                      \
        }                                             \
    } while (0)

/* ---- stream ---- */

static void stream_read_cb(pa_stream *s, size_t length, void *ud) {
    (void)length;
    vu_pulse *p = (vu_pulse *)ud;
    const void *data;
    size_t n;
    while (pa_stream_readable_size(s) > 0) {
        if (pa_stream_peek(s, &data, &n) < 0) break;
        if (n == 0) break;
        if (data) vu_core_push_f32(p->core, (const float *)data, (int)(n / (sizeof(float) * 2)), 2);
        pa_stream_drop(s); /* also drops holes (data == NULL) */
    }
}

static void stream_state_cb(pa_stream *s, void *ud) {
    vu_pulse *p = (vu_pulse *)ud;
    pa_stream_state_t st = pa_stream_get_state(s);
    if (st == PA_STREAM_FAILED || st == PA_STREAM_TERMINATED) {
        if (p->stopping || s != p->st) return;
        LOG(p, "stream ended, re-resolving sink");
        pa_stream_unref(p->st);
        p->st = NULL;
        p->monitor[0] = 0;
        query_server(p);
    }
}

static void open_stream(vu_pulse *p, const char *monitor) {
    if (p->st) {
        pa_stream_set_state_callback(p->st, NULL, NULL);
        pa_stream_set_read_callback(p->st, NULL, NULL);
        pa_stream_disconnect(p->st);
        pa_stream_unref(p->st);
        p->st = NULL;
    }
    pa_sample_spec ss = {.format = PA_SAMPLE_FLOAT32LE, .rate = RATE, .channels = 2};
    pa_proplist *pl = pa_proplist_new();
    pa_proplist_sets(pl, PA_PROP_MEDIA_ROLE, "production");
    p->st = pa_stream_new_with_proplist(p->ctx, "VU meter", &ss, NULL, pl);
    pa_proplist_free(pl);
    if (!p->st) return;
    pa_stream_set_state_callback(p->st, stream_state_cb, p);
    pa_stream_set_read_callback(p->st, stream_read_cb, p);
    pa_buffer_attr attr;
    memset(&attr, 0xff, sizeof attr); /* (uint32_t)-1 = server default */
    attr.fragsize = (uint32_t)pa_usec_to_bytes(10000, &ss);
    if (pa_stream_connect_record(p->st, monitor, &attr,
                                 PA_STREAM_ADJUST_LATENCY | PA_STREAM_DONT_MOVE | PA_STREAM_DONT_INHIBIT_AUTO_SUSPEND) < 0) {
        LOG(p, "connect_record(%s) failed: %s", monitor, pa_strerror(pa_context_errno(p->ctx)));
        pa_stream_unref(p->st);
        p->st = NULL;
        return;
    }
    snprintf(p->monitor, sizeof p->monitor, "%s", monitor);
    LOG(p, "capturing %s", monitor);
}

/* ---- context ---- */

static void server_info_cb(pa_context *c, const pa_server_info *i, void *ud) {
    (void)c;
    vu_pulse *p = (vu_pulse *)ud;
    if (!i) return;
    const char *sink = p->want_sink[0] ? p->want_sink : i->default_sink_name;
    if (!sink || !*sink) return;
    char mon[320];
    snprintf(mon, sizeof mon, "%s.monitor", sink);
    if (p->st && strcmp(mon, p->monitor) == 0) return; /* unchanged */
    open_stream(p, mon);
}

static void query_server(vu_pulse *p) {
    pa_operation *o = pa_context_get_server_info(p->ctx, server_info_cb, p);
    if (o) pa_operation_unref(o);
}

static void subscribe_cb(pa_context *c, pa_subscription_event_type_t t, uint32_t idx, void *ud) {
    (void)c;
    (void)idx;
    vu_pulse *p = (vu_pulse *)ud;
    unsigned fac = t & PA_SUBSCRIPTION_EVENT_FACILITY_MASK;
    if (fac == PA_SUBSCRIPTION_EVENT_SERVER || fac == PA_SUBSCRIPTION_EVENT_SINK) query_server(p);
}

static void retry_cb(pa_mainloop_api *a, pa_time_event *e, const struct timeval *tv, void *ud) {
    (void)tv;
    vu_pulse *p = (vu_pulse *)ud;
    a->time_free(e);
    p->retry = NULL;
    if (!p->stopping) connect_context(p);
}

static void schedule_retry(vu_pulse *p) {
    if (p->retry || p->stopping) return;
    struct timeval tv;
    pa_gettimeofday(&tv);
    pa_timeval_add(&tv, 2 * PA_USEC_PER_SEC);
    p->retry = p->api->time_new(p->api, &tv, retry_cb, p);
}

static void context_state_cb(pa_context *c, void *ud) {
    vu_pulse *p = (vu_pulse *)ud;
    switch (pa_context_get_state(c)) {
    case PA_CONTEXT_READY:
        LOG(p, "connected to sound server");
        pa_context_set_subscribe_callback(c, subscribe_cb, p);
        {
            pa_operation *o = pa_context_subscribe(c, PA_SUBSCRIPTION_MASK_SERVER | PA_SUBSCRIPTION_MASK_SINK, NULL, NULL);
            if (o) pa_operation_unref(o);
        }
        query_server(p);
        break;
    case PA_CONTEXT_FAILED:
    case PA_CONTEXT_TERMINATED:
        if (p->stopping) break;
        LOG(p, "sound server connection lost, retrying");
        if (p->st) {
            pa_stream_set_state_callback(p->st, NULL, NULL);
            pa_stream_set_read_callback(p->st, NULL, NULL);
            pa_stream_unref(p->st);
            p->st = NULL;
        }
        p->monitor[0] = 0;
        pa_context_unref(p->ctx);
        p->ctx = NULL;
        schedule_retry(p);
        break;
    default:
        break;
    }
}

static void connect_context(vu_pulse *p) {
    pa_proplist *pl = pa_proplist_new();
    pa_proplist_sets(pl, PA_PROP_APPLICATION_NAME, "Stereo VU Overlay");
    pa_proplist_sets(pl, PA_PROP_APPLICATION_ID, "io.github.roymnel_rgb.stereo_vu_overlay");
    p->ctx = pa_context_new_with_proplist(p->api, NULL, pl);
    pa_proplist_free(pl);
    pa_context_set_state_callback(p->ctx, context_state_cb, p);
    if (pa_context_connect(p->ctx, NULL, PA_CONTEXT_NOFAIL, NULL) < 0) {
        pa_context_unref(p->ctx);
        p->ctx = NULL;
        schedule_retry(p);
    }
}

vu_pulse *vu_pulse_start(vu_core *core, const char *sink_name, int verbose) {
    vu_pulse *p = (vu_pulse *)calloc(1, sizeof(*p));
    if (!p) return NULL;
    p->core = core;
    p->verbose = verbose;
    if (sink_name) snprintf(p->want_sink, sizeof p->want_sink, "%s", sink_name);
    p->ml = pa_threaded_mainloop_new();
    if (!p->ml) { free(p); return NULL; }
    p->api = pa_threaded_mainloop_get_api(p->ml);
    pa_threaded_mainloop_lock(p->ml);
    connect_context(p);
    if (pa_threaded_mainloop_start(p->ml) < 0) {
        pa_threaded_mainloop_unlock(p->ml);
        pa_threaded_mainloop_free(p->ml);
        free(p);
        return NULL;
    }
    pa_threaded_mainloop_unlock(p->ml);
    return p;
}

void vu_pulse_stop(vu_pulse *p) {
    if (!p) return;
    pa_threaded_mainloop_lock(p->ml);
    p->stopping = 1;
    if (p->retry) { p->api->time_free(p->retry); p->retry = NULL; }
    if (p->st) {
        pa_stream_set_state_callback(p->st, NULL, NULL);
        pa_stream_set_read_callback(p->st, NULL, NULL);
        pa_stream_disconnect(p->st);
        pa_stream_unref(p->st);
        p->st = NULL;
    }
    if (p->ctx) {
        pa_context_set_state_callback(p->ctx, NULL, NULL);
        pa_context_disconnect(p->ctx);
        pa_context_unref(p->ctx);
        p->ctx = NULL;
    }
    pa_threaded_mainloop_unlock(p->ml);
    pa_threaded_mainloop_stop(p->ml);
    pa_threaded_mainloop_free(p->ml);
    free(p);
}
