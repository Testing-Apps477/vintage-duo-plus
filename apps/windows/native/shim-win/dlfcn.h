// dlopen for the Windows build. The app asks for its cores by their Android names ("libsnes9x_libretro.so");
// here they are .dll files in the same folder as the library that asks.
#pragma once

#define RTLD_LAZY 1
#define RTLD_NOW 2
#define RTLD_LOCAL 0
#define RTLD_GLOBAL 0x100

#ifdef __cplusplus
extern "C" {
#endif
void* dlopen(const char* name, int flags);
void* dlsym(void* handle, const char* symbol);
int dlclose(void* handle);
const char* dlerror(void);
#ifdef __cplusplus
}
#endif
