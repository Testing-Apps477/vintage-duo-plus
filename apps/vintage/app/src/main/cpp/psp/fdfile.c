#define _GNU_SOURCE
#include "fdfile.h"

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

/* The descriptor number [path] stands for, when it is (or links to) /proc/self/fd/N; -1 otherwise. */
static int held_fd(const char* path) {
    static const char prefix[] = "/proc/self/fd/";
    char target[PATH_MAX];
    const char* p = path;
    if (strncmp(path, prefix, sizeof(prefix) - 1) != 0) {
        ssize_t n = readlink(path, target, sizeof(target) - 1);
        if (n <= 0) return -1;
        target[n] = '\0';
        p = target;
        if (strncmp(p, prefix, sizeof(prefix) - 1) != 0) return -1;
    }
    char* end = NULL;
    long fd = strtol(p + sizeof(prefix) - 1, &end, 10);
    if (end == p + sizeof(prefix) - 1 || *end != '\0' || fd < 0 || fd > INT_MAX) return -1;
    return (int) fd;
}

int gbaduo_fd_open_read(const char* path) {
    if (!path || !path[0]) return -1;
    int held = held_fd(path);
    if (held >= 0) {
        int fd = fcntl(held, F_DUPFD_CLOEXEC, 0);
        if (fd >= 0) return fd;
    }
    return open(path, O_RDONLY | O_CLOEXEC);
}

int64_t gbaduo_fd_size(const char* path, bool* is_dir) {
    struct stat st;
    int held = path ? held_fd(path) : -1;
    if (is_dir) *is_dir = false;
    if (held >= 0 ? fstat(held, &st) != 0 : (!path || stat(path, &st) != 0)) return -1;
    if (is_dir) *is_dir = S_ISDIR(st.st_mode);
    return (int64_t) st.st_size;
}

/* ---- FILE over a descriptor, with its own position ----------------------------------------- */

struct Cookie {
    int fd;
    off64_t pos;
};

static ssize_t cookie_read(void* c, char* buf, size_t size) {
    struct Cookie* cookie = c;
    ssize_t n;
    do n = pread64(cookie->fd, buf, size, cookie->pos); while (n < 0 && errno == EINTR);
    if (n > 0) cookie->pos += n;
    return n < 0 ? -1 : n;
}

static int cookie_seek(void* c, off64_t* offset, int whence) {
    struct Cookie* cookie = c;
    off64_t base = 0;
    if (whence == SEEK_CUR) base = cookie->pos;
    else if (whence == SEEK_END) {
        struct stat st;
        if (fstat(cookie->fd, &st) != 0) return -1;
        base = st.st_size;
    }
    off64_t next = base + *offset;
    if (next < 0) return -1;
    cookie->pos = next;
    *offset = next;
    return 0;
}

static int cookie_close(void* c) {
    struct Cookie* cookie = c;
    int r = close(cookie->fd);
    free(cookie);
    return r;
}

#ifdef __ANDROID__
/* Bionic has fopencookie only from API 32: funopen64 (API 24) does the same. */
static int funopen_read(void* c, char* buf, int size) {
    return (int) cookie_read(c, buf, size < 0 ? 0 : (size_t) size);
}

static fpos64_t funopen_seek(void* c, fpos64_t offset, int whence) {
    off64_t at = offset;
    return cookie_seek(c, &at, whence) == 0 ? at : -1;
}
#endif

FILE* gbaduo_fd_fopen_read(const char* path) {
    int fd = gbaduo_fd_open_read(path);
    if (fd < 0) return NULL;
#ifdef _WIN32
    FILE* plain = fdopen(fd, "rb"); /* no held descriptors there: this one's position is its own */
    if (!plain) close(fd);
    return plain;
#else
    struct Cookie* cookie = calloc(1, sizeof(*cookie));
    if (!cookie) {
        close(fd);
        return NULL;
    }
    cookie->fd = fd;
#ifdef __ANDROID__
    FILE* file = funopen64(cookie, funopen_read, NULL, funopen_seek, cookie_close);
#else
    cookie_io_functions_t io = { .read = cookie_read, .write = NULL, .seek = cookie_seek, .close = cookie_close };
    FILE* file = fopencookie(cookie, "rb", io);
#endif
    if (!file) cookie_close(cookie);
    return file;
#endif
}

/* ---- libretro VFS --------------------------------------------------------------------------- */

struct retro_vfs_file_handle {
    int fd;
    int64_t pos;
    char* path;
};

struct retro_vfs_dir_handle {
    DIR* dir;
    struct dirent* entry;
    char* path;
    bool hidden;
};

static const char* RETRO_CALLCONV vfs_get_path(struct retro_vfs_file_handle* h) { return h ? h->path : NULL; }

static struct retro_vfs_file_handle* RETRO_CALLCONV vfs_open(const char* path, unsigned mode, unsigned hints) {
    (void) hints;
    if (!path || !path[0]) return NULL;
    int fd;
    if (mode == RETRO_VFS_FILE_ACCESS_READ) {
        fd = gbaduo_fd_open_read(path);
    } else {
        int flags = O_CLOEXEC | O_CREAT;
        flags |= (mode & RETRO_VFS_FILE_ACCESS_READ) ? O_RDWR : O_WRONLY;
        if (!(mode & RETRO_VFS_FILE_ACCESS_UPDATE_EXISTING)) flags |= O_TRUNC;
        fd = open(path, flags, 0644);
    }
    if (fd < 0) return NULL;
    struct retro_vfs_file_handle* h = calloc(1, sizeof(*h));
    if (!h || !(h->path = strdup(path))) {
        free(h);
        close(fd);
        return NULL;
    }
    h->fd = fd;
    return h;
}

static int RETRO_CALLCONV vfs_close(struct retro_vfs_file_handle* h) {
    if (!h) return -1;
    int r = close(h->fd);
    free(h->path);
    free(h);
    return r == 0 ? 0 : -1;
}

static int64_t RETRO_CALLCONV vfs_size(struct retro_vfs_file_handle* h) {
    struct stat st;
    return h && fstat(h->fd, &st) == 0 ? (int64_t) st.st_size : -1;
}

static int64_t RETRO_CALLCONV vfs_truncate(struct retro_vfs_file_handle* h, int64_t length) {
    return h && ftruncate64(h->fd, length) == 0 ? 0 : -1;
}

static int64_t RETRO_CALLCONV vfs_tell(struct retro_vfs_file_handle* h) { return h ? h->pos : -1; }

static int64_t RETRO_CALLCONV vfs_seek(struct retro_vfs_file_handle* h, int64_t offset, int position) {
    if (!h) return -1;
    int64_t base = 0;
    if (position == RETRO_VFS_SEEK_POSITION_CURRENT) base = h->pos;
    else if (position == RETRO_VFS_SEEK_POSITION_END) {
        base = vfs_size(h);
        if (base < 0) return -1;
    }
    if (base + offset < 0) return -1;
    h->pos = base + offset;
    return 0;
}

static int64_t RETRO_CALLCONV vfs_read(struct retro_vfs_file_handle* h, void* s, uint64_t len) {
    if (!h) return -1;
    ssize_t n;
    do n = pread64(h->fd, s, (size_t) len, h->pos); while (n < 0 && errno == EINTR);
    if (n < 0) return -1;
    h->pos += n;
    return n;
}

static int64_t RETRO_CALLCONV vfs_write(struct retro_vfs_file_handle* h, const void* s, uint64_t len) {
    if (!h) return -1;
    ssize_t n;
    do n = pwrite64(h->fd, s, (size_t) len, h->pos); while (n < 0 && errno == EINTR);
    if (n < 0) return -1;
    h->pos += n;
    return n;
}

static int RETRO_CALLCONV vfs_flush(struct retro_vfs_file_handle* h) { return h ? 0 : -1; }

static int RETRO_CALLCONV vfs_remove(const char* path) { return path && remove(path) == 0 ? 0 : -1; }

static int RETRO_CALLCONV vfs_rename(const char* from, const char* to) { return from && to && rename(from, to) == 0 ? 0 : -1; }

static int RETRO_CALLCONV vfs_stat(const char* path, int32_t* size) {
    bool dir = false;
    int64_t bytes = gbaduo_fd_size(path, &dir);
    if (bytes < 0) return 0;
    if (size) *size = (int32_t) bytes;
    return RETRO_VFS_STAT_IS_VALID | (dir ? RETRO_VFS_STAT_IS_DIRECTORY : 0);
}

static int RETRO_CALLCONV vfs_stat_64(const char* path, int64_t* size) {
    bool dir = false;
    int64_t bytes = gbaduo_fd_size(path, &dir);
    if (bytes < 0) return 0;
    if (size) *size = bytes;
    return RETRO_VFS_STAT_IS_VALID | (dir ? RETRO_VFS_STAT_IS_DIRECTORY : 0);
}

static int RETRO_CALLCONV vfs_mkdir(const char* dir) {
    if (!dir) return -1;
    if (mkdir(dir, 0755) == 0) return 0;
    return errno == EEXIST ? -2 : -1;
}

static struct retro_vfs_dir_handle* RETRO_CALLCONV vfs_opendir(const char* path, bool include_hidden) {
    if (!path) return NULL;
    DIR* dir = opendir(path);
    if (!dir) return NULL;
    struct retro_vfs_dir_handle* h = calloc(1, sizeof(*h));
    if (!h || !(h->path = strdup(path))) {
        free(h);
        closedir(dir);
        return NULL;
    }
    h->dir = dir;
    h->hidden = include_hidden;
    return h;
}

static bool RETRO_CALLCONV vfs_readdir(struct retro_vfs_dir_handle* h) {
    if (!h) return false;
    for (;;) {
        h->entry = readdir(h->dir);
        if (!h->entry) return false;
        const char* name = h->entry->d_name;
        if (!strcmp(name, ".") || !strcmp(name, "..")) continue;
        if (!h->hidden && name[0] == '.') continue;
        return true;
    }
}

static const char* RETRO_CALLCONV vfs_dirent_name(struct retro_vfs_dir_handle* h) {
    return h && h->entry ? h->entry->d_name : NULL;
}

static bool RETRO_CALLCONV vfs_dirent_is_dir(struct retro_vfs_dir_handle* h) {
    if (!h || !h->entry) return false;
#ifndef _WIN32
    if (h->entry->d_type == DT_DIR) return true;
    if (h->entry->d_type != DT_UNKNOWN && h->entry->d_type != DT_LNK) return false;
#endif
    char full[PATH_MAX];
    snprintf(full, sizeof(full), "%s/%s", h->path, h->entry->d_name);
    bool dir = false;
    return gbaduo_fd_size(full, &dir) >= 0 && dir;
}

static int RETRO_CALLCONV vfs_closedir(struct retro_vfs_dir_handle* h) {
    if (!h) return -1;
    closedir(h->dir);
    free(h->path);
    free(h);
    return 0;
}

static const struct retro_vfs_interface VFS = {
    .get_path = vfs_get_path,
    .open = vfs_open,
    .close = vfs_close,
    .size = vfs_size,
    .tell = vfs_tell,
    .seek = vfs_seek,
    .read = vfs_read,
    .write = vfs_write,
    .flush = vfs_flush,
    .remove = vfs_remove,
    .rename = vfs_rename,
    .truncate = vfs_truncate,
    .stat = vfs_stat,
    .mkdir = vfs_mkdir,
    .opendir = vfs_opendir,
    .readdir = vfs_readdir,
    .dirent_get_name = vfs_dirent_name,
    .dirent_is_dir = vfs_dirent_is_dir,
    .closedir = vfs_closedir,
    .stat_64 = vfs_stat_64,
};

const struct retro_vfs_interface* gbaduo_vfs_interface(void) {
    return &VFS;
}
