#pragma once
/*
 * Reading the library's disc files without opening them again by path.
 *
 * DiscMount (Kotlin) opens each file of a game once through the Storage Access Framework and links it into
 * the app's cache as a symlink to `/proc/self/fd/N`. Opening such a link again goes back through Android's
 * storage (FUSE), which refuses an app that has no storage permission: so every reader here goes through the
 * descriptor the app already holds, at its own position (pread), and only other paths are opened normally.
 */
#include <stdint.h>
#include <stdio.h>
#include <stdbool.h>

#include "libretro.h"

/* A new descriptor for [path]: a duplicate of the held one when [path] links to /proc/self/fd/N, else open(2). -1 on failure. */
int gbaduo_fd_open_read(const char* path);

/* A read-only FILE for [path] (see gbaduo_fd_open_read), with its own position: safe beside other readers. */
FILE* gbaduo_fd_fopen_read(const char* path);

/* The size of [path]'s file, following a held descriptor; -1 when missing. */
int64_t gbaduo_fd_size(const char* path, bool* is_dir);

/* The libretro VFS (version 3) the core reads its discs, BIOS and saves through. */
const struct retro_vfs_interface* gbaduo_vfs_interface(void);
