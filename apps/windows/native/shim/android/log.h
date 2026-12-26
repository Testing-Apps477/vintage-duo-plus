// Android's logcat calls, on desktop: warnings and errors go to stderr.
#pragma once
#include <stdarg.h>
#include <stdio.h>

enum {
    ANDROID_LOG_UNKNOWN = 0, ANDROID_LOG_DEFAULT, ANDROID_LOG_VERBOSE, ANDROID_LOG_DEBUG,
    ANDROID_LOG_INFO, ANDROID_LOG_WARN, ANDROID_LOG_ERROR, ANDROID_LOG_FATAL, ANDROID_LOG_SILENT
};

static inline int __android_log_print(int priority, const char* tag, const char* format, ...) {
    if (priority < ANDROID_LOG_WARN) return 0;
    va_list args;
    va_start(args, format);
    fprintf(stderr, "%s: ", tag ? tag : "native");
    int written = vfprintf(stderr, format, args);
    fputc('\n', stderr);
    va_end(args);
    return written;
}

static inline int __android_log_write(int priority, const char* tag, const char* text) {
    return __android_log_print(priority, tag, "%s", text);
}
