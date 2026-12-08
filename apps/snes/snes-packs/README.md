# SNES companion packs

Companion packs for SNES Duo Plus. Each folder is one pack: zip the folder's **contents** (so
`manifest.json` sits at the top of the zip) and import it from the app.

| Pack | ROMs it matches (CRC32 of the ROM without a copier header) |
|---|---|
| [`secret-of-mana-companion`](secret-of-mana-companion/) | Secret of Mana (USA) `D0176B24`, (USA) (Virtual Console) `89990EF7` |
| [`super-metroid-companion`](super-metroid-companion/) | Super Metroid (Japan, USA) `D63ED5F8`, (USA, Europe) (Virtual Console, Classic Mini, Switch Online) `45913E52` |
| [`donkey-kong-country-2-companion`](donkey-kong-country-2-companion/) | Donkey Kong Country 2 (USA) `006364DB`, (USA) (Rev 1) `4E2D90F4`, (USA) (Rev 1) (Virtual Console) `46272B03`, (USA, Europe) (Rev 1) (Switch Online) `24AAE139` |

What each shows (details and RAM addresses in each pack's `NOTES.md`):

- **Secret of Mana**: the location, party HP/MP/levels, each hero's stats, gear and action grid, all armor
  owned and who wears it, each weapon's forged form, consumables and Mana seeds, in tabs. It can also swap
  armor and move the action grid marker from the companion screen (with your permission; see its `NOTES.md`).
- **Super Metroid**: four pages switched with L / R like the pause screen: the area map with Samus on it,
  status (beams, suits, items, ammo), sectors (each area's items and bosses) and a mission log.
- **Donkey Kong Country 2**: lives, coins, KONG letters, and each world's levels with their clear, bonus and
  DK coin marks.

The checksums are the No-Intro ones (libretro-database's `Nintendo - Super Nintendo Entertainment System.dat`).

## Installing

1. Zip a pack folder's contents, e.g. `cd super-metroid-companion && zip -r ../super-metroid-companion.zip .`
2. In the library, open the game's companion menu (the same menu that lists packs), choose **Import pack…**
   and pick the zip.
3. Choose the pack for the game in that menu if it isn't picked already, and start the game.

## How a SNES pack finds its game

SNES cartridges carry no game code, so the app reports `""` for every SNES game. A SNES pack leaves
`gameCode` out and lists its ROMs under `crc32`; it then matches those ROMs and nothing else:

```json
"match": { "crc32": ["D63ED5F8", "45913E52"] }
```

The checksum is of the ROM as the core runs it, so a headerless `.sfc` (the No-Intro dump) is the safe
choice. A `.smc` with a 512-byte copier header has another file checksum, and the library may not offer
the pack for it.

## Reading SNES memory

`mem.u8`, `mem.u16` and `mem.u32` read the SNES work RAM at `0x7E0000`-`0x7FFFFF` (the 128 KB of banks 7E
and 7F; the first 8 KB also appears at `0x0000`-`0x1FFF` of banks 00-3F and 80-BF), and the cartridge's
save RAM from `0x1000000`. The ROM, video memory and I/O registers can't be read, so a pack's tables
(names, level lists, Super Metroid's room maps) live in its own Lua files, and any picture is drawn from
those with `gfx.tilemap` given Lua strings for tiles, map and palette. Super Metroid and Donkey Kong Country 2 only read. Secret of Mana asks for `memory-write` and declares the
only addresses it writes in its manifest's `writes`.

## Tests

`app/src/test/native/snes_packs_harness.c` runs each pack's `main.lua` in the real Lua sandbox over a fake
SNES work RAM set up like a game in progress and checks what `update()` returns
(`app/src/test/native/run.sh` runs it). `SnesPacksTest` checks the manifests, the checksum matching, and
that each layout and stylesheet load without a warning and render the pack's `sample-snapshot.json`; the
pictures land in `app/build/snes-pack-screens/` (and in CI's `snes-pack-screens` artifact).
