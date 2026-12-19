/*
 * Captures "what you hear" on Linux: the monitor source of the default sink,
 * through the PulseAudio API (served natively by PulseAudio and by PipeWire's
 * pipewire-pulse). Bluetooth headphones/speakers are ordinary sinks, so they
 * are covered. When the default sink changes (e.g. a Bluetooth device
 * connects) the capture follows it automatically.
 */
#ifndef VU_AUDIO_PULSE_H
#define VU_AUDIO_PULSE_H

#include "vu_core.h"

typedef struct vu_pulse vu_pulse;

/* sink_name may be NULL/"" to follow the default sink. */
vu_pulse *vu_pulse_start(vu_core *core, const char *sink_name, int verbose);
void vu_pulse_stop(vu_pulse *p);

#endif
