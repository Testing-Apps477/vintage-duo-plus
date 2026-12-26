// Included ahead of the app's own C files on Windows, where the C library's file calls differ in two ways that matter:
// they take paths in the system's code page (Java hands over UTF-8), and rename refuses to replace a file (saves are
// written to a temporary file that then replaces the old one).
// The rest are calls Windows' C library lacks, or has only for text files.
#pragma once
#include <dirent.h>
#include <fcntl.h>
#include <io.h>
#include <stdint.h>
#include <stdio.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#ifdef __cplusplus
extern "C" {
#endif
FILE* vdp_fopen(const char* path, const char* mode);
int vdp_rename(const char* from, const char* to);
int vdp_remove(const char* path);
int vdp_open(const char* path, int flags, ...);
int vdp_access(const char* path, int mode);
int vdp_stat(const char* path, struct stat* out);
int gettid(void);
ssize_t pread(int fd, void* out, size_t size, int64_t offset);
ssize_t pwrite(int fd, const void* data, size_t size, int64_t offset);
int vdp_mkdir(const char* path);
DIR* vdp_opendir(const char* path);
#ifdef __cplusplus
}
#endif

#define fopen vdp_fopen
#define rename vdp_rename
#define remove vdp_remove
#define open vdp_open
#define mkdir(path, mode) vdp_mkdir(path)
#define opendir vdp_opendir
#define pread64 pread
#define pwrite64 pwrite
#ifndef O_CLOEXEC
#define O_CLOEXEC 0
#endif
// Android's storage hands out held descriptors, looked for with these; Windows has none.
#define F_DUPFD_CLOEXEC 0
#define readlink(path, out, size) ((void) (out), (ssize_t) -1)
#define fcntl(fd, command, value) (-1)
#define access vdp_access
// stat itself is the C library's name for _stat64, the call and the struct.
#define _stat64(path, out) vdp_stat(path, out)
