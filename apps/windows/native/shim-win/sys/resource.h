// setpriority(PRIO_PROCESS, 0, n): on Android, this thread's own priority.
#pragma once
#include <windows.h>
#define PRIO_PROCESS 0
static inline int setpriority(int which, int who, int level) {
    (void) which;
    (void) who;
    int priority = level < 0 ? THREAD_PRIORITY_ABOVE_NORMAL : level > 0 ? THREAD_PRIORITY_BELOW_NORMAL : THREAD_PRIORITY_NORMAL;
    return SetThreadPriority(GetCurrentThread(), priority) ? 0 : -1;
}
