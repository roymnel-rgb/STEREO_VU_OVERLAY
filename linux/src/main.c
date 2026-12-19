/*
 * Stereo VU Overlay - GTK4 front end.
 *
 * A transparent, borderless, always-on-top window holding one GtkGLArea.
 *   click toggle switch / T / Space / double-click : analogue <-> LED
 *   drag                                           : move
 *   scroll                                         : resize
 *   right-click                                    : menu
 *   Q / Esc                                        : quit
 */
#define _POSIX_C_SOURCE 200809L
#include <epoxy/gl.h>
#include <gtk/gtk.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

#if defined(__has_include)
#if __has_include(<gdk/x11/gdkx.h>) && __has_include(<X11/Xlib.h>)
#include <X11/Xlib.h>
#include <gdk/x11/gdkx.h>
#define HAVE_X11 1
#endif
#endif

#include "audio_pulse.h"
#include "vu_core.h"
#include "vu_render.h"

typedef struct {
    GtkApplication *app;
    GtkWidget *win, *area, *menu;
    vu_core *core;
    vu_renderer *r;
    vu_pulse *pulse;

    /* options */
    gboolean led, keep_top, verbose, prefer_wayland;
    gint width;
    gchar *quality, *sink, *pos;
    gdouble ref_dbfs;
    int pos_x, pos_y, have_pos;
    gboolean tick_set;
} App;

static App A;

/* ------------------------------------------------------------ config file */

static char *config_path(void) {
    return g_build_filename(g_get_user_config_dir(), "stereo-vu-overlay", "config.ini", NULL);
}

static void config_load(void) {
    GKeyFile *kf = g_key_file_new();
    char *path = config_path();
    if (g_key_file_load_from_file(kf, path, G_KEY_FILE_NONE, NULL)) {
        GError *e = NULL;
        gboolean led = g_key_file_get_boolean(kf, "view", "led", &e);
        if (!e) A.led = led;
        g_clear_error(&e);
        int w = g_key_file_get_integer(kf, "view", "width", &e);
        if (!e && w >= 240) A.width = w;
        g_clear_error(&e);
        int x = g_key_file_get_integer(kf, "view", "x", &e);
        if (!e) {
            int y = g_key_file_get_integer(kf, "view", "y", &e);
            if (!e) { A.pos_x = x; A.pos_y = y; A.have_pos = 1; }
        }
        g_clear_error(&e);
    }
    g_free(path);
    g_key_file_free(kf);
}

static void window_position(int *x, int *y, int *ok);

static void config_save(void) {
    GKeyFile *kf = g_key_file_new();
    g_key_file_set_boolean(kf, "view", "led", A.r ? vu_renderer_get_mode(A.r) : A.led);
    if (A.win) g_key_file_set_integer(kf, "view", "width", gtk_widget_get_width(A.win));
    int x, y, ok = 0;
    window_position(&x, &y, &ok);
    if (ok) {
        g_key_file_set_integer(kf, "view", "x", x);
        g_key_file_set_integer(kf, "view", "y", y);
    }
    char *path = config_path();
    char *dir = g_path_get_dirname(path);
    g_mkdir_with_parents(dir, 0755);
    g_key_file_save_to_file(kf, path, NULL);
    g_free(dir);
    g_free(path);
    g_key_file_free(kf);
}

/* ------------------------------------------------------------ X11 helpers */

#ifdef HAVE_X11
static gboolean x11_surface(Display **d, Window *w) {
    if (!A.win) return FALSE;
    GdkSurface *s = gtk_native_get_surface(GTK_NATIVE(A.win));
    if (!s || !GDK_IS_X11_SURFACE(s)) return FALSE;
    *d = gdk_x11_display_get_xdisplay(gdk_surface_get_display(s));
    *w = gdk_x11_surface_get_xid(s);
    return TRUE;
}

static void x11_set_state(Display *d, Window w, const char *atom, int add) {
    XEvent ev;
    memset(&ev, 0, sizeof ev);
    ev.xclient.type = ClientMessage;
    ev.xclient.window = w;
    ev.xclient.message_type = XInternAtom(d, "_NET_WM_STATE", False);
    ev.xclient.format = 32;
    ev.xclient.data.l[0] = add ? 1 : 0;
    ev.xclient.data.l[1] = (long)XInternAtom(d, atom, False);
    ev.xclient.data.l[3] = 1;
    XSendEvent(d, DefaultRootWindow(d), False, SubstructureRedirectMask | SubstructureNotifyMask, &ev);
}
#endif

static void window_position(int *x, int *y, int *ok) {
    *ok = 0;
#ifdef HAVE_X11
    Display *d;
    Window w;
    if (x11_surface(&d, &w)) {
        Window child;
        int rx, ry;
        if (XTranslateCoordinates(d, w, DefaultRootWindow(d), 0, 0, &rx, &ry, &child)) {
            *x = rx;
            *y = ry;
            *ok = 1;
        }
    }
#else
    (void)x; (void)y;
#endif
}

static void on_map(GtkWidget *w, gpointer ud) {
    (void)w; (void)ud;
#ifdef HAVE_X11
    Display *d;
    Window xw;
    if (x11_surface(&d, &xw)) {
        if (A.keep_top) {
            x11_set_state(d, xw, "_NET_WM_STATE_ABOVE", 1);
            x11_set_state(d, xw, "_NET_WM_STATE_STICKY", 1);
        }
        x11_set_state(d, xw, "_NET_WM_STATE_SKIP_TASKBAR", 1);
        x11_set_state(d, xw, "_NET_WM_STATE_SKIP_PAGER", 1);
        if (A.have_pos) XMoveWindow(d, xw, A.pos_x, A.pos_y);
        XFlush(d);
        return;
    }
#endif
    static gboolean warned;
    if (!warned && A.keep_top) {
        warned = TRUE;
        g_printerr("note: this is a native Wayland window; compositors do not let normal windows stay on top.\n"
                   "      Run with GDK_BACKEND=x11 (XWayland) or add a compositor rule.\n");
    }
}

/* ------------------------------------------------------------ GL area */

static void on_realize(GtkWidget *w, gpointer ud) {
    (void)ud;
    gtk_gl_area_make_current(GTK_GL_AREA(w));
    GError *err = gtk_gl_area_get_error(GTK_GL_AREA(w));
    if (err) {
        g_printerr("GL context failed: %s\n", err->message);
        return;
    }
    vu_quality q = VU_Q_AUTO;
    if (A.quality) {
        if (!strcmp(A.quality, "lite")) q = VU_Q_LITE;
        else if (!strcmp(A.quality, "high")) q = VU_Q_HIGH;
        else if (!strcmp(A.quality, "ultra")) q = VU_Q_ULTRA;
    }
    A.r = vu_renderer_create(q);
    if (!A.r) {
        g_printerr("renderer failed to start\n");
        return;
    }
    vu_renderer_set_mode(A.r, A.led, 0);
    g_printerr("%s\n", vu_renderer_info(A.r));
}

static void on_unrealize(GtkWidget *w, gpointer ud) {
    (void)ud;
    gtk_gl_area_make_current(GTK_GL_AREA(w));
    if (A.r) { vu_renderer_destroy(A.r); A.r = NULL; }
}

static void on_resize(GtkGLArea *a, int w, int h, gpointer ud) {
    (void)ud;
    gtk_gl_area_make_current(a);
    if (A.r) vu_renderer_resize(A.r, w, h);
}

static gboolean on_render(GtkGLArea *a, GdkGLContext *c, gpointer ud) {
    (void)a; (void)c; (void)ud;
    if (!A.r) return FALSE;
    GLint fbo = 0;
    glGetIntegerv(GL_FRAMEBUFFER_BINDING, &fbo);
    vu_renderer_set_target(A.r, (unsigned)fbo);
    vu_core_tick(A.core);
    vu_state st;
    vu_core_get(A.core, &st);
    vu_renderer_draw(A.r, &st);
    glBindFramebuffer(GL_FRAMEBUFFER, (GLuint)fbo);
    if (A.verbose) {
        static int n;
        GLenum e = glGetError();
        if (e != GL_NO_ERROR || (++n % 120) == 0)
            g_printerr("[gl] frame %d fbo=%d err=0x%x mode=%d\n", n, fbo, e, vu_renderer_get_mode(A.r));
    }
    return TRUE;
}

static gboolean on_tick(GtkWidget *w, GdkFrameClock *fc, gpointer ud) {
    (void)fc; (void)ud;
    gtk_widget_queue_draw(w);
    return G_SOURCE_CONTINUE;
}

/* ------------------------------------------------------------ actions */

static void toggle_mode(void) {
    if (A.r) vu_renderer_set_mode(A.r, !vu_renderer_get_mode(A.r), 1);
}

static void quit_app(void) {
    config_save();
    g_application_quit(G_APPLICATION(A.app));
}

static void resize_by(double factor) {
    int w = gtk_widget_get_width(A.win);
    int nw = (int)lround(w * factor);
    if (nw < 240) nw = 240;
    if (nw > 3840) nw = 3840;
    int nh = (int)lround(nw / vu_canvas_aspect());
    gtk_window_set_default_size(GTK_WINDOW(A.win), nw, nh);
    gtk_widget_set_size_request(A.area, nw, nh);
}

static void on_click_pressed(GtkGestureClick *g, int n_press, double x, double y, gpointer ud) {
    (void)ud;
    GtkWidget *w = gtk_event_controller_get_widget(GTK_EVENT_CONTROLLER(g));
    guint button = gtk_gesture_single_get_current_button(GTK_GESTURE_SINGLE(g));
    int scale = gtk_widget_get_scale_factor(w);
    if (A.verbose)
        g_printerr("[ui] click button=%u n=%d at %.0f,%.0f hit=%d\n", button, n_press, x, y,
                   A.r ? vu_renderer_hit_toggle(A.r, (float)(x * scale), (float)(y * scale)) : -1);
    if (button == GDK_BUTTON_SECONDARY) {
        GdkRectangle rc = {(int)x, (int)y, 1, 1};
        gtk_popover_set_pointing_to(GTK_POPOVER(A.menu), &rc);
        gtk_popover_popup(GTK_POPOVER(A.menu));
        return;
    }
    if (button != GDK_BUTTON_PRIMARY) return;
    if (n_press == 2) { toggle_mode(); return; }
    if (A.r && vu_renderer_hit_toggle(A.r, (float)(x * scale), (float)(y * scale))) {
        toggle_mode();
        return;
    }
    /* start a window move */
    GtkNative *native = gtk_widget_get_native(w);
    GdkSurface *surface = gtk_native_get_surface(native);
    GdkDevice *dev = gtk_event_controller_get_current_event_device(GTK_EVENT_CONTROLLER(g));
    guint32 t = gtk_event_controller_get_current_event_time(GTK_EVENT_CONTROLLER(g));
    double nx, ny;
    gtk_native_get_surface_transform(native, &nx, &ny);
    graphene_point_t in = GRAPHENE_POINT_INIT((float)x, (float)y), out;
    if (gtk_widget_compute_point(w, GTK_WIDGET(native), &in, &out) && GDK_IS_TOPLEVEL(surface))
        gdk_toplevel_begin_move(GDK_TOPLEVEL(surface), dev, (int)button, out.x + nx, out.y + ny, t);
}

static gboolean on_scroll(GtkEventControllerScroll *c, double dx, double dy, gpointer ud) {
    (void)c; (void)dx; (void)ud;
    resize_by(dy < 0 ? 1.06 : 1.0 / 1.06);
    return TRUE;
}

static void on_motion(GtkEventControllerMotion *c, double x, double y, gpointer ud) {
    (void)c; (void)ud;
    if (!A.r) return;
    double w = gtk_widget_get_width(A.area), h = gtk_widget_get_height(A.area);
    vu_renderer_set_tilt(A.r, (float)((x / w - 0.5) * 2.0), (float)((0.5 - y / h) * 2.0));
}

static void on_leave(GtkEventControllerMotion *c, gpointer ud) {
    (void)c; (void)ud;
    if (A.r) vu_renderer_set_tilt(A.r, 0.0f, 0.0f);
}

static gboolean on_key(GtkEventControllerKey *c, guint keyval, guint code, GdkModifierType m, gpointer ud) {
    (void)c; (void)code; (void)m; (void)ud;
    switch (keyval) {
    case GDK_KEY_t: case GDK_KEY_T: case GDK_KEY_space: toggle_mode(); return TRUE;
    case GDK_KEY_q: case GDK_KEY_Q: case GDK_KEY_Escape: quit_app(); return TRUE;
    case GDK_KEY_plus: case GDK_KEY_equal: resize_by(1.1); return TRUE;
    case GDK_KEY_minus: resize_by(1.0 / 1.1); return TRUE;
    }
    return FALSE;
}

static void on_menu_toggle(GtkButton *b, gpointer ud) { (void)b; (void)ud; gtk_popover_popdown(GTK_POPOVER(A.menu)); toggle_mode(); }
static void on_menu_quit(GtkButton *b, gpointer ud) { (void)b; (void)ud; quit_app(); }

static GtkWidget *build_menu(GtkWidget *parent) {
    GtkWidget *pop = gtk_popover_new();
    gtk_widget_set_parent(pop, parent);
    GtkWidget *box = gtk_box_new(GTK_ORIENTATION_VERTICAL, 2);
    GtkWidget *b1 = gtk_button_new_with_label("Toggle Analogue / LED");
    GtkWidget *b2 = gtk_button_new_with_label("Quit");
    gtk_widget_add_css_class(b1, "flat");
    gtk_widget_add_css_class(b2, "flat");
    g_signal_connect(b1, "clicked", G_CALLBACK(on_menu_toggle), NULL);
    g_signal_connect(b2, "clicked", G_CALLBACK(on_menu_quit), NULL);
    gtk_box_append(GTK_BOX(box), b1);
    gtk_box_append(GTK_BOX(box), b2);
    gtk_popover_set_child(GTK_POPOVER(pop), box);
    return pop;
}

/* ------------------------------------------------------------ window */

static void activate(GtkApplication *app, gpointer ud) {
    (void)ud;
    if (A.win) { gtk_window_present(GTK_WINDOW(A.win)); return; }

    GtkCssProvider *css = gtk_css_provider_new();
    gtk_css_provider_load_from_string(css,
        "window.vu-overlay, window.vu-overlay.background { background: transparent; box-shadow: none; border: none; }");
    gtk_style_context_add_provider_for_display(gdk_display_get_default(), GTK_STYLE_PROVIDER(css),
                                               GTK_STYLE_PROVIDER_PRIORITY_APPLICATION);
    g_object_unref(css);

    A.win = gtk_application_window_new(app);
    gtk_window_set_title(GTK_WINDOW(A.win), "Stereo VU Overlay");
    gtk_window_set_decorated(GTK_WINDOW(A.win), FALSE);
    gtk_window_set_resizable(GTK_WINDOW(A.win), FALSE);
    gtk_widget_add_css_class(A.win, "vu-overlay");

    A.area = gtk_gl_area_new();
    gtk_gl_area_set_auto_render(GTK_GL_AREA(A.area), TRUE); /* every queue_draw re-renders */
    gtk_gl_area_set_required_version(GTK_GL_AREA(A.area), 3, 3);
    gtk_widget_set_focusable(A.area, TRUE);
    int w = A.width, h = (int)lround(w / vu_canvas_aspect());
    gtk_widget_set_size_request(A.area, w, h);
    gtk_window_set_default_size(GTK_WINDOW(A.win), w, h);
    gtk_window_set_child(GTK_WINDOW(A.win), A.area);

    g_signal_connect(A.area, "realize", G_CALLBACK(on_realize), NULL);
    g_signal_connect(A.area, "unrealize", G_CALLBACK(on_unrealize), NULL);
    g_signal_connect(A.area, "resize", G_CALLBACK(on_resize), NULL);
    g_signal_connect(A.area, "render", G_CALLBACK(on_render), NULL);
    g_signal_connect(A.win, "map", G_CALLBACK(on_map), NULL);
    gtk_widget_add_tick_callback(A.area, on_tick, NULL, NULL);

    GtkGesture *click = gtk_gesture_click_new();
    gtk_gesture_single_set_button(GTK_GESTURE_SINGLE(click), 0);
    g_signal_connect(click, "pressed", G_CALLBACK(on_click_pressed), NULL);
    gtk_widget_add_controller(A.area, GTK_EVENT_CONTROLLER(click));

    GtkEventController *scroll = gtk_event_controller_scroll_new(GTK_EVENT_CONTROLLER_SCROLL_VERTICAL);
    g_signal_connect(scroll, "scroll", G_CALLBACK(on_scroll), NULL);
    gtk_widget_add_controller(A.area, scroll);

    GtkEventController *motion = gtk_event_controller_motion_new();
    g_signal_connect(motion, "motion", G_CALLBACK(on_motion), NULL);
    g_signal_connect(motion, "leave", G_CALLBACK(on_leave), NULL);
    gtk_widget_add_controller(A.area, motion);

    GtkEventController *key = gtk_event_controller_key_new();
    g_signal_connect(key, "key-pressed", G_CALLBACK(on_key), NULL);
    gtk_widget_add_controller(A.win, key);

    A.menu = build_menu(A.area);

    gtk_window_present(GTK_WINDOW(A.win));
    gtk_widget_grab_focus(A.area);
}

static void on_shutdown(GApplication *app, gpointer ud) {
    (void)app; (void)ud;
    if (A.pulse) { vu_pulse_stop(A.pulse); A.pulse = NULL; }
    if (A.core) { vu_core_destroy(A.core); A.core = NULL; }
}

int main(int argc, char **argv) {
    A.width = 760;
    A.keep_top = TRUE;
    A.ref_dbfs = -18.0;
    A.quality = g_strdup("auto");
    config_load();

    gboolean analog = FALSE, led = FALSE, no_top = FALSE;
    GOptionEntry entries[] = {
        {"analog", 0, 0, G_OPTION_ARG_NONE, &analog, "Start in analogue needle mode", NULL},
        {"led", 0, 0, G_OPTION_ARG_NONE, &led, "Start in LED mode", NULL},
        {"quality", 0, 0, G_OPTION_ARG_STRING, &A.quality, "Render quality: auto, lite, high, ultra", "Q"},
        {"width", 0, 0, G_OPTION_ARG_INT, &A.width, "Window width in pixels (default 760)", "PX"},
        {"ref", 0, 0, G_OPTION_ARG_DOUBLE, &A.ref_dbfs, "dBFS level that reads 0 VU (default -18)", "DB"},
        {"sink", 0, 0, G_OPTION_ARG_STRING, &A.sink, "Capture this sink's monitor instead of the default sink", "NAME"},
        {"pos", 0, 0, G_OPTION_ARG_STRING, &A.pos, "Initial position X,Y (X11/XWayland)", "X,Y"},
        {"no-top", 0, 0, G_OPTION_ARG_NONE, &no_top, "Do not keep the window above others", NULL},
        {"wayland", 0, 0, G_OPTION_ARG_NONE, &A.prefer_wayland, "Prefer native Wayland over XWayland", NULL},
        {"verbose", 'v', 0, G_OPTION_ARG_NONE, &A.verbose, "Log audio capture events", NULL},
        {NULL}};
    GOptionContext *oc = g_option_context_new("- stereo VU / LED meter overlay");
    g_option_context_add_main_entries(oc, entries, NULL);
    g_option_context_set_ignore_unknown_options(oc, TRUE);
    GError *err = NULL;
    if (!g_option_context_parse(oc, &argc, &argv, &err)) {
        g_printerr("%s\n", err->message);
        return 2;
    }
    g_option_context_free(oc);
    if (analog) A.led = FALSE;
    if (led) A.led = TRUE;
    if (no_top) A.keep_top = FALSE;
    if (A.width < 240) A.width = 240;
    if (A.pos) {
        int x, y;
        if (sscanf(A.pos, "%d,%d", &x, &y) == 2) { A.pos_x = x; A.pos_y = y; A.have_pos = 1; }
    }

    /* XWayland first: only X11 clients can ask to stay on top under GNOME/KDE. */
    if (!g_getenv("GDK_BACKEND") && !A.prefer_wayland) gdk_set_allowed_backends("x11,wayland");

    A.core = vu_core_create(48000.0f);
    vu_core_set_reference(A.core, (float)A.ref_dbfs);
    A.pulse = vu_pulse_start(A.core, A.sink, A.verbose);
    if (!A.pulse) g_printerr("warning: could not start audio capture (is PulseAudio/PipeWire running?)\n");

    A.app = gtk_application_new("io.github.roymnel_rgb.stereo_vu_overlay", G_APPLICATION_NON_UNIQUE);
    g_signal_connect(A.app, "activate", G_CALLBACK(activate), NULL);
    g_signal_connect(A.app, "shutdown", G_CALLBACK(on_shutdown), NULL);
    int rc = g_application_run(G_APPLICATION(A.app), argc, argv);
    g_object_unref(A.app);
    return rc;
}
