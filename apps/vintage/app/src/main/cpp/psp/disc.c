// PSP games as rcheevos hashes them: a disc by two files on it, read here through the core's own disc reader (so a .cso
// or .chd gives the same hash as the .iso it was made from), and a .pbp whole. The core must have a game loaded.

#include "disc.h"

#include <stdio.h>
#include <string.h>

#include "core_api.h"
#include "fdfile.h"

#define SECTOR_SIZE 2048

static void* RC_CCONV open_track(const char* path, uint32_t track) {
    return track == 1 || track == RC_HASH_CDTRACK_FIRST_DATA || track == RC_HASH_CDTRACK_LARGEST ? gbaduo_disc_open(path) : NULL;
}

static void* RC_CCONV open_track_iterator(const char* path, uint32_t track, const rc_hash_iterator_t* iterator) {
    (void) iterator;
    return open_track(path, track);
}

static size_t RC_CCONV read_sector(void* disc, uint32_t sector, void* buffer, size_t requested) {
    uint8_t data[SECTOR_SIZE];
    size_t done = 0;
    while (done < requested && gbaduo_disc_read(disc, sector, data)) {
        size_t n = requested - done < SECTOR_SIZE ? requested - done : SECTOR_SIZE;
        memcpy((uint8_t*) buffer + done, data, n);
        done += n;
        sector++;
    }
    return done;
}

static void RC_CCONV close_track(void* disc) { gbaduo_disc_close(disc); }
static uint32_t RC_CCONV first_track_sector(void* disc) { (void) disc; return 0; }

void gbaduo_disc_cdreader(rc_hash_cdreader_t* reader) {
    memset(reader, 0, sizeof(*reader));
    reader->open_track = open_track;
    reader->open_track_iterator = open_track_iterator;
    reader->read_sector = read_sector;
    reader->close_track = close_track;
    reader->first_track_sector = first_track_sector;
}

static void* RC_CCONV file_open(const char* path) { return gbaduo_fd_fopen_read(path); }
static void RC_CCONV file_seek(void* file, int64_t offset, int origin) { fseeko((FILE*) file, (off_t) offset, origin); }
static int64_t RC_CCONV file_tell(void* file) { return (int64_t) ftello((FILE*) file); }
static size_t RC_CCONV file_read(void* file, void* buffer, size_t bytes) { return fread(buffer, 1, bytes, (FILE*) file); }
static void RC_CCONV file_close(void* file) { fclose((FILE*) file); }

void gbaduo_disc_filereader(rc_hash_filereader_t* reader) {
    reader->open = file_open;
    reader->seek = file_seek;
    reader->tell = file_tell;
    reader->read = file_read;
    reader->close = file_close;
}
