#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "dlfcn.h"
#include "files.h"
#undef open
#undef mkdir
#undef opendir
#undef access
#undef _stat64
#undef remove
#undef rename
#undef fopen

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

int vdp_open(const char* path, int flags, ...) {
    wchar_t* p = wide(path);
    int fd = p ? _wopen(p, flags | O_BINARY, _S_IREAD | _S_IWRITE) : -1;
    free(p);
    return fd;
}

int vdp_access(const char* path, int mode) {
    wchar_t* p = wide(path);
    int result = p ? _waccess(p, mode & ~1) : -1;
    free(p);
    return result;
}

int vdp_stat(const char* path, struct stat* out) {
    wchar_t* p = wide(path);
    int result = p ? _wstat64(p, out) : -1;
    free(p);
    return result;
}

int gettid(void) { return (int) GetCurrentThreadId(); }

ssize_t pread(int fd, void* out, size_t size, int64_t offset) {
    OVERLAPPED at = {.Offset = (DWORD) offset, .OffsetHigh = (DWORD) (offset >> 32)};
    DWORD done = 0;
    if (size > 0x40000000) size = 0x40000000;
    if (ReadFile((HANDLE) _get_osfhandle(fd), out, (DWORD) size, &done, &at)) return (ssize_t) done;
    return GetLastError() == ERROR_HANDLE_EOF ? 0 : -1;
}

ssize_t pwrite(int fd, const void* data, size_t size, int64_t offset) {
    OVERLAPPED at = {.Offset = (DWORD) offset, .OffsetHigh = (DWORD) (offset >> 32)};
    DWORD done = 0;
    if (size > 0x40000000) size = 0x40000000;
    return WriteFile((HANDLE) _get_osfhandle(fd), data, (DWORD) size, &done, &at) ? (ssize_t) done : -1;
}

int vdp_mkdir(const char* path) {
    wchar_t* p = wide(path);
    int result = p ? _wmkdir(p) : -1;
    free(p);
    return result;
}

DIR* vdp_opendir(const char* path) {
    // The old 8.3 name of the folder, which has only letters every code page has.
    wchar_t* p = wide(path);
    wchar_t brief[1024];
    char narrow[2048];
    DWORD length = p ? GetShortPathNameW(p, brief, 1024) : 0;
    if (length == 0 || length >= 1024) wcsncpy(brief, p ? p : L"", 1023), brief[1023] = 0;
    free(p);
    return WideCharToMultiByte(CP_ACP, 0, brief, -1, narrow, sizeof(narrow), NULL, NULL) ? opendir(narrow) : NULL;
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

/* For the android/log.h stand-in. */
void vdp_error_line(const char* line, size_t length) {
    DWORD done;
    WriteFile(GetStdHandle(STD_ERROR_HANDLE), line, (DWORD) length, &done, NULL);
}
