// Included ahead of the app's own C files on Windows, where the C library's file calls differ in two ways that matter:
// they take paths in the system's code page (Java hands over UTF-8), and rename refuses to replace a file (saves are
// written to a temporary file that then replaces the old one).
#pragma once
#include <stdio.h>

#ifdef __cplusplus
extern "C" {
#endif
FILE* vdp_fopen(const char* path, const char* mode);
int vdp_rename(const char* from, const char* to);
int vdp_remove(const char* path);
#ifdef __cplusplus
}
#endif

#define fopen vdp_fopen
#define rename vdp_rename
#define remove vdp_remove
