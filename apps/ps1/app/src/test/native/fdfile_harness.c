/*
 * fdfile.c: discs read through the descriptor the app holds (a /proc/self/fd/N link), never reopened.
 * As a non-root user the file is made unreadable after it is opened, as Android's storage refuses a second open.
 */
#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/stat.h>

#include "fdfile.h"

static int failures, checks;
#define CHECK(c) do { checks++; if (!(c)) { failures++; fprintf(stderr, "FAIL %s:%d %s\n", __FILE__, __LINE__, #c); } } while (0)

int main(void) {
    char dir[] = "/tmp/fdfile-XXXXXX";
    if (!mkdtemp(dir)) return 2;
    char game[256], link[256], save[256];
    snprintf(game, sizeof game, "%s/source.bin", dir);
    snprintf(link, sizeof link, "%s/Game (Track 1).bin", dir);
    snprintf(save, sizeof save, "%s/card.mcd", dir);
    FILE* f = fopen(game, "wb");
    for (int i = 0; i < 5000; i++) fputc(i & 0xff, f);
    fclose(f);
    int held = open(game, O_RDONLY);
    CHECK(held >= 0);
    char target[64];
    snprintf(target, sizeof target, "/proc/self/fd/%d", held);
    CHECK(symlink(target, link) == 0);
    bool reopen_refused = false;
    if (geteuid() != 0) {
        chmod(game, 0);
        int again = open(link, O_RDONLY);
        reopen_refused = again < 0;
        if (again >= 0) close(again);
        CHECK(reopen_refused);
    }

    /* FILE: own positions, both readers independent. */
    FILE* a = gbaduo_fd_fopen_read(link);
    FILE* b = gbaduo_fd_fopen_read(link);
    CHECK(a && b);
    if (a && b) {
        CHECK(fseeko(a, 300, SEEK_SET) == 0);
        CHECK(fgetc(b) == 0);
        CHECK(fgetc(a) == (300 & 0xff));
        CHECK(fseeko(a, -1, SEEK_END) == 0);
        CHECK(fgetc(a) == (4999 & 0xff));
        CHECK(ftello(b) == 1);
        fclose(a);
        fclose(b);
    }
    bool is_dir = true;
    CHECK(gbaduo_fd_size(link, &is_dir) == 5000 && !is_dir);
    CHECK(gbaduo_fd_size(dir, &is_dir) >= 0 && is_dir);

    /* The core's VFS. */
    const struct retro_vfs_interface* vfs = gbaduo_vfs_interface();
    struct retro_vfs_file_handle* h = vfs->open(link, RETRO_VFS_FILE_ACCESS_READ, 0);
    CHECK(h != NULL);
    if (h) {
        unsigned char buf[16];
        CHECK(vfs->size(h) == 5000);
        CHECK(vfs->seek(h, 4096, RETRO_VFS_SEEK_POSITION_START) == 4096);
        CHECK(vfs->read(h, buf, sizeof buf) == 16 && buf[0] == (4096 & 0xff));
        CHECK(vfs->tell(h) == 4112);
        CHECK(vfs->seek(h, -8, RETRO_VFS_SEEK_POSITION_END) == 4992);
        CHECK(vfs->read(h, buf, sizeof buf) == 8);
        CHECK(vfs->read(h, buf, sizeof buf) == 0);
        CHECK(strcmp(vfs->get_path(h), link) == 0);
        CHECK(vfs->close(h) == 0);
    }
    int32_t size = 0;
    CHECK((vfs->stat(link, &size) & RETRO_VFS_STAT_IS_VALID) && size == 5000);
    CHECK(vfs->stat(dir, NULL) & RETRO_VFS_STAT_IS_DIRECTORY);
    char missing[300];
    snprintf(missing, sizeof missing, "%s/missing", dir);
    CHECK(vfs->stat(missing, NULL) == 0);
    CHECK(vfs->open(missing, RETRO_VFS_FILE_ACCESS_READ, 0) == NULL);

    /* Saves are ordinary files. */
    struct retro_vfs_file_handle* w = vfs->open(save, RETRO_VFS_FILE_ACCESS_WRITE, 0);
    CHECK(w != NULL);
    if (w) {
        CHECK(vfs->write(w, "MC", 2) == 2);
        CHECK(vfs->close(w) == 0);
        w = vfs->open(save, RETRO_VFS_FILE_ACCESS_READ_WRITE | RETRO_VFS_FILE_ACCESS_UPDATE_EXISTING, 0);
        CHECK(w && vfs->size(w) == 2);
        if (w) vfs->close(w);
    }
    struct retro_vfs_dir_handle* d = vfs->opendir(dir, false);
    int entries = 0;
    while (d && vfs->readdir(d)) entries++;
    if (d) vfs->closedir(d);
    CHECK(entries == 3);

    close(held);
    chmod(game, 0600);
    unlink(link); unlink(game); unlink(save); rmdir(dir);
    printf("fdfile: %d checks, %d failures%s\n", checks, failures, reopen_refused ? " (reopen refused, as on Android)" : "");
    return failures ? 1 : 0;
}
