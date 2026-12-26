#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "dlfcn.h"

static wchar_t* wide(const char* utf8) {
    if (!utf8) return NULL;
    int length = MultiByteToWideChar(CP_UTF8, 0, utf8, -1, NULL, 0);
    if (length <= 0) return NULL;
    wchar_t* out = malloc((size_t) length * sizeof(wchar_t));
    if (out) MultiByteToWideChar(CP_UTF8, 0, utf8, -1, out, length);
    return out;
}

FILE* vdp_fopen(const char* path, const char* mode) {
    wchar_t* p = wide(path);
    wchar_t* m = wide(mode);
    FILE* file = p && m ? _wfopen(p, m) : NULL;
    free(p);
    free(m);
    return file;
}

int vdp_rename(const char* from, const char* to) {
    wchar_t* a = wide(from);
    wchar_t* b = wide(to);
    BOOL ok = a && b && MoveFileExW(a, b, MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH);
    free(a);
    free(b);
    return ok ? 0 : -1;
}

int vdp_remove(const char* path) {
    wchar_t* p = wide(path);
    int result = p ? _wremove(p) : -1;
    free(p);
    return result;
}

static char g_error[128];

static void* failed(const char* what) {
    snprintf(g_error, sizeof(g_error), "%s: Windows error %lu", what, GetLastError());
    return NULL;
}

void* dlopen(const char* name, int flags) {
    (void) flags;
    HMODULE self;
    if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                            (LPCWSTR) (void*) &dlopen, &self)) return failed("own folder");
    wchar_t path[2048];
    DWORD length = GetModuleFileNameW(self, path, 2048);
    if (length == 0 || length >= 2048) return failed("own folder");
    wchar_t* slash = wcsrchr(path, L'\\');
    if (!slash) return failed("own folder");
    wchar_t* file = wide(name);
    if (!file) return failed(name);
    wchar_t* so = wcsstr(file, L".so");
    if (so) *so = L'\0';
    int written = _snwprintf(slash + 1, 2048 - (size_t) (slash + 1 - path), L"%ls.dll", file);
    free(file);
    if (written < 0) return failed(name);
    HMODULE module = LoadLibraryExW(path, NULL, LOAD_WITH_ALTERED_SEARCH_PATH);
    return module ? (void*) module : failed(name);
}

void* dlsym(void* handle, const char* symbol) {
    void* found = (void*) GetProcAddress((HMODULE) handle, symbol);
    return found ? found : failed(symbol);
}

int dlclose(void* handle) { return FreeLibrary((HMODULE) handle) ? 0 : -1; }

const char* dlerror(void) { return g_error; }
