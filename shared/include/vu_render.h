/*
 * vu_render - GPU renderer for the stereo VU / LED panel.
 *
 * Needs a current OpenGL 3.3 core or OpenGL ES 3.0 context. It draws a
 * premultiplied-alpha image (panel + soft shadow on a transparent canvas),
 * so it can sit in a translucent overlay window.
 *
 * Quality tiers (VU_Q_AUTO picks from the GPU, VRAM-ish limits and RAM):
 *   LITE  one pass, everything evaluated per pixel per frame
 *   HIGH  static art baked once into 2x mip-mapped half-float textures,
 *         live pass adds needle/LED with 4x sub-pixel sampling
 *   ULTRA HIGH + scene rendered 1.5-2x supersampled in an HDR target,
 *         two-scale gaussian bloom, filmic tonemap
 */
#ifndef VU_RENDER_H
#define VU_RENDER_H

#include "vu_core.h"

#ifdef __cplusplus
extern "C" {
#endif

typedef enum { VU_Q_AUTO = 0, VU_Q_LITE = 1, VU_Q_HIGH = 2, VU_Q_ULTRA = 3 } vu_quality;

typedef struct vu_renderer vu_renderer;

/* width / height of the full canvas (panel + shadow margin) */
float vu_canvas_aspect(void);

vu_renderer *vu_renderer_create(vu_quality q);
void vu_renderer_destroy(vu_renderer *r);

void vu_renderer_resize(vu_renderer *r, int w, int h);
/* framebuffer to draw into; 0 = default. Call before draw when it can change. */
void vu_renderer_set_target(vu_renderer *r, unsigned int fbo);
void vu_renderer_draw(vu_renderer *r, const vu_state *st);

/* mode: 0 analogue needles, 1 LED arcs. animate=0 snaps. */
void vu_renderer_set_mode(vu_renderer *r, int led, int animate);
int vu_renderer_get_mode(const vu_renderer *r);
/* tilt in -1..1 (device tilt or pointer offset): drives parallax + reflections */
void vu_renderer_set_tilt(vu_renderer *r, float x, float y);
/* pixel coordinates, origin top-left. Non-zero if on the toggle/labels strip. */
int vu_renderer_hit_toggle(const vu_renderer *r, float x, float y);

vu_quality vu_renderer_quality(const vu_renderer *r);
const char *vu_renderer_info(const vu_renderer *r);

#ifdef __cplusplus
}
#endif
#endif
