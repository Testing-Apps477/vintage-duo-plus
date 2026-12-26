// How rcheevos reads a PSP game to identify it: see disc.c.

#ifndef GBADUO_DISC_H
#define GBADUO_DISC_H

#include <rc_hash.h>

/** The disc reader: the sectors of an .iso, .cso or .chd, as the core reads them. */
void gbaduo_disc_cdreader(rc_hash_cdreader_t* reader);

/** The file reader (a .pbp is hashed whole): through the descriptor the app holds (fdfile.h), not by reopening it. */
void gbaduo_disc_filereader(rc_hash_filereader_t* reader);

#endif
