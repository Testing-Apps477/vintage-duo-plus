// Android's logcat calls, on desktop: warnings and errors go to stderr.
#pragma once
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#ifdef _WIN32
// win.c: writes [line] to the program's error output. C's own stderr isn't connected in a program without a console.
#ifdef __cplusplus
extern "C"
#endif
void vdp_error_line(const char* line, size_t length);
#endif

enum {
    ANDROID_LOG_UNKNOWN = 0, ANDROID_LOG_DEFAULT, ANDROID_LOG_VERBOSE, ANDROID_LOG_DEBUG,
    ANDROID_LOG_INFO, ANDROID_LOG_WARN, ANDROID_LOG_ERROR, ANDROID_LOG_FATAL, ANDROID_LOG_SILENT
};

static inline int __android_log_print(int priority, const char* tag, const char* format, ...) {
    if (priority < ANDROID_LOG_WARN) return 0;
    va_list args;
    va_start(args, format);
#ifdef _WIN32
    char line[1024];
    int start = snprintf(line, 64, "%s: ", tag ? tag : "native");
    if (start > 63) start = 63;
    int written = vsnprintf(line + start, sizeof(line) - 1 - (size_t) start, format, args);
    size_t length = strlen(line);
    line[length++] = '\n';
    vdp_error_line(line, length);
#else
    fprintf(stderr, "%s: ", tag ? tag : "native");
    int written = vfprintf(stderr, format, args);
    fputc('\n', stderr);
#endif
    va_end(args);
    return written;
}

static inline int __android_log_write(int priority, const char* tag, const char* text) {
    return __android_log_print(priority, tag, "%s", text);
}
