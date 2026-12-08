// PlayStation discs as the app reads them itself: see disc.c.

#ifndef GBADUO_DISC_H
#define GBADUO_DISC_H

#include <stdbool.h>
#include <stddef.h>

#include <rc_hash.h>

/** The CD reader rcheevos hashes discs with: .chd through libchdr, .cue/.bin/.iso through rcheevos' own. */
void gbaduo_disc_cdreader(rc_hash_cdreader_t* reader);

/** The file reader rcheevos reads discs with: through the descriptors the app holds (fdfile.h), not by reopening them. */
void gbaduo_disc_filereader(rc_hash_filereader_t* reader);

/** The serial ("SLUS-00892") of the disc at [path] (.cue, .chd, .iso, .pbp, the first disc of an .m3u) into [out]. */
bool gbaduo_disc_serial(const char* path, char* out, size_t size);

#endif
