/* One include for "the GL we use" on both platforms (GLES 3.0 API subset). */
#ifndef VU_GL_COMPAT_H
#define VU_GL_COMPAT_H

#ifdef __ANDROID__
#include <GLES3/gl3.h>
#include <android/log.h>
#define VU_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "StereoVU", __VA_ARGS__)
#define VU_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "StereoVU", __VA_ARGS__)
#define VU_GL_IS_ES() 1
#else
#include <epoxy/gl.h>
#include <stdio.h>
#define VU_LOGE(...) (fprintf(stderr, "[vu] "), fprintf(stderr, __VA_ARGS__), fprintf(stderr, "\n"))
#define VU_LOGI(...) (fprintf(stderr, "[vu] "), fprintf(stderr, __VA_ARGS__), fprintf(stderr, "\n"))
#define VU_GL_IS_ES() (!epoxy_is_desktop_gl())
#endif

#endif
