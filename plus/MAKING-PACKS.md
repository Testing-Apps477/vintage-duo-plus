# Make a companion pack for Vintage Duo Plus

A companion pack is what a game shows on the second screen (or over the game, on one-screen devices). It reads
the game's memory while you play and draws a screen from it: a map, party stats, a checklist, anything. This guide
covers what is particular to Vintage Duo Plus: each console's memory, how a pack finds its game, and how to share a
pack. How to build the screen itself is in the general guides listed at the end.

## 1. What a pack is

A pack is a folder, shipped as a `.zip` with the files at the top level (no folder inside the zip):

```
my-game-companion/
  manifest.json   which games it is for, how often it runs, what it may do
  layout.json     the screen: boxes, text, images, lists, buttons, pages
  style.css       how it looks
  main.lua        reads the game's memory and returns the values the layout shows
  assets/         fonts and images (optional)
  NOTES.md        what the pack does and which ROMs it supports (optional, but please add it)
```

Packs are laid out for the AYN Thor's bottom screen, 538 × 468 dp. On other screens the app scales them.

The packs in this repository are working examples of each console:

| Console | Example | Shows |
|---|---|---|
| NES | [`nes/legend-of-zelda-companion`](nes/legend-of-zelda-companion/) | Reading the ROM, drawing the world from the cartridge's own tiles, tapping to equip items |
| SNES | [`snes/super-metroid-companion`](snes/super-metroid-companion/) | Matching several ROM dumps by checksum |
| DS | [`nds/new-super-mario-bros-star-coins`](nds/new-super-mario-bros-star-coins/) | Matching by game code, hidden answers revealed on tap |
| GBA | [`gba/`](gba/) and khumam's packs at the top of this repository | Most of the techniques |

## 2. Match your game

`manifest.json` says which games the pack is for, under `match`:

| Console | Match by | Example |
|---|---|---|
| GBA | The header's game code, optionally narrowed by checksum | `"match": { "gameCode": ["BPRE"] }` |
| GB / GBC | The game code the app reports | `"match": { "gameCode": ["CGB-BXTJ"] }` |
| DS | The cartridge's four-letter game code | `"match": { "gameCode": ["A2DE", "A2DP"] }` |
| PS1 | The disc's serial | `"match": { "gameCode": ["SLUS-00892"] }` |
| SNES | CRC32 of the ROM, **without** a 512-byte copier header | `"match": { "crc32": ["D63ED5F8"] }` |
| NES | CRC32 of the ROM, **without** the 16-byte iNES header | `"match": { "crc32": ["EAF7ED72"] }` |

SNES and NES cartridges carry no usable game code, so their packs match by checksum alone. Use the CRC32 from
the No-Intro database for the dump, or compute it yourself:

```python
import zlib, sys
data = open(sys.argv[1], "rb").read()
if data[:4] == b"NES\x1a": data = data[16:]                  # NES: drop the iNES header
elif len(data) % 1024 == 512: data = data[512:]              # SNES: drop a copier header
print("%08X" % (zlib.crc32(data) & 0xFFFFFFFF))
```

List every dump you support: other regions, revisions and Virtual Console releases.

A minimal manifest:

```json
{
  "id": "my-game-companion",
  "name": "My Game Companion",
  "version": "1.0.0",
  "author": "your-github-name",
  "formatVersion": 3,
  "match": { "crc32": ["0123ABCD"] },
  "tickHz": 4,
  "layout": "layout.json",
  "styles": ["style.css"],
  "script": "main.lua"
}
```

`tickHz` is how many times a second `update()` runs (1 to 30; 4 is plenty for menus and maps). Raise `version`
every time you change the pack: the app only offers an update when the number goes up.

## 3. Read the game's memory

`main.lua` reads memory with `mem.u8`, `mem.u16`, `mem.u32` (and signed `s8`/`s16`/`s32`) and `mem.read(addr, n)`
for a block of bytes. All reads are little-endian (on the N64 big-endian, like its CPU), and an address the console doesn't map reads as 0. Each console
uses its own addresses:

| Console | Address | What is there |
|---|---|---|
| **NES** | `0x0000`-`0x07FF` | Work RAM (mirrored up to `0x1FFF`) |
| | `0x6000`-`0x7FFF` | Battery cartridge RAM (the save), when the cartridge has it |
| | `0x1000000`+ | The ROM, read-only, without the iNES header: PRG banks first, then CHR |
| **SNES** | `0x7E0000`-`0x7FFFFF` | Work RAM, 128 KB (the first 8 KB also at `0xXX0000`-`0xXX1FFF` in banks `00`-`3F` and `80`-`BF`) |
| | `0x1000000`+ | Cartridge RAM (the save), up to 512 KB |
| **DS** | `0x02000000`-`0x023FFFFF` | Main RAM, 4 MB (mirrored up to `0x02FFFFFF`) |
| | `0x0E000000`-`0x0E003FFF` | The ARM9's data TCM (16 KB) |
| **PS1** | `0x000000`-`0x1FFFFF` | Main RAM, 2 MB (also at `0x80000000` and `0xA0000000`, as the CPU sees it) |
| **N64** | `0x80000000`-`0x807FFFFF` | Main RAM, 8 MB with the Expansion Pak (4 MB without) |
| | `0xB0000000`+ (or `0x10000000`+) | The cartridge ROM, read-only |
| **GBA** | `0x02000000` / `0x03000000` / `0x08000000` | EWRAM, IWRAM, and the cartridge ROM |

The SNES, DS and PS1 don't expose the ROM or disc to packs, only RAM and the save.

**N64 pictures.** An N64 pack can draw from the cartridge while it runs:

- `yaz0(addr)` unpacks Nintendo's Yaz0 data (up to 1 MB) into a string.
- `gfx.texture{ data, format, width, height, ... }` draws a texture. `data` is an address or a string, `format` one of
  `rgba32 rgba16 ia16 ia8 ia4 i8 i4 ci8 ci4` (the last two with `palette`). `parts` puts a picture together from up to 24
  pieces, `tint` colours it, and `frame = { width, height, src, dst }` stretches it with its borders kept.
- `gfx.relief{ ... }` draws a 3D area from above from its collision data (the format of the N64 Zelda games).
- `gfx.has(key)` says whether a picture is still kept. The app keeps the last 192, so draw it again when this is false.

The comments above these functions in `apps/vintage/app/src/main/cpp/n64/script.c` list every field, and
[`plus/n64/ocarina-of-time-companion`](n64/ocarina-of-time-companion/) uses all of them. Drawing counts toward a script's
time limit, so spread large pictures over several updates.

**Finding addresses.** Start from what other people have already mapped: RAM maps on Data Crystal
(datacrystal.tcrf.net), RetroAchievements code notes for the game, and disassembly projects. Then confirm each
address in a debugging emulator (Mesen for NES and SNES, melonDS or DeSmuME for DS, DuckStation for PS1, mGBA
for GBA): watch the value change as you play. Put the source of each address in a comment.

```lua
-- The Legend of Zelda (NES): RAM addresses from the game's disassembly
local ROOM, BOMBS = 0xEB, 0x658

function update(ui)
  return { room = mem.u8(ROOM), bombs = mem.u8(BOMBS) .. "" }
end
```

## 4. Change the game (optional)

A pack can write to the game's RAM from a tap (equipping an item, for example). It needs the `memory-write`
permission, the player says yes once per pack and game, and each write must land in work RAM:

| Console | Writable |
|---|---|
| NES | `0x0000`-`0x07FF` |
| SNES | `0x7E0000`-`0x7FFFFF` |
| DS | `0x02000000`-`0x023FFFFF`, `0x0E000000`-`0x0E003FFF` |
| PS1 | `0x010000`-`0x1FFFFF` (and the same at `0x80010000`), not the first 64 KB where the BIOS lives |
| N64 | `0x80000400`-`0x807FFFFF`. Use `mem.write(addr, bytes)`, or `mem.copy(to, from, size)` to copy from RAM or the ROM |
| GBA | EWRAM `0x02000000`-`0x0203FFFF`, IWRAM `0x03000000`-`0x03007FFF` |

Name the exact addresses you change in `writes`, so the pack can't touch anything else:

```json
"permissions": ["memory-write"],
"writes": ["0656", ["7EE1E0", "7EE1E2"]]
```

Writes only work inside `actions.*` functions called from a button, never from `update()`.

## 5. Try it on your device

1. Zip the pack's files (not the folder around them).
2. Copy the zip to the device.
3. In the library, open the game's menu (**⋮**, or select the game and press **Y**), go to **Companion pack**, choose
   **Import pack…** and pick the zip.

To see errors and warnings from the layout and script, connect the device with USB debugging on and run:

```powershell
adb logcat -s Companion
```

Import the zip again after each change. A pack you imported yourself stays until you remove it, and no catalog
needs to know about it, so you can share the zip with anyone directly.

## 6. Share it in the app's catalog

The **Get from the web…** list for each console is `plus/<console>/companions.json` in this repository
(`gba`, `snes`, `nes`, `nds`, `ps1`, `n64`). To add your pack:

1. Fork this repository and put your pack's folder and its zip (`<id>-<version>.zip`) in `plus/<console>/`.
2. Add an entry to that console's `companions.json`:

```json
{
  "id": "my-game-companion",
  "title": "My Game Companion",
  "description": "One or two sentences for the catalog card.",
  "version": "1.0.0",
  "author": "your-github-name",
  "official": false,
  "download": "https://raw.githubusercontent.com/Testing-Apps477/vintage-duo-plus/refs/heads/main/plus/snes/my-game-companion-1.0.0.zip",
  "sha256": "the zip's SHA-256, in lowercase hex",
  "games": [{ "title": "My Game", "region": "US", "crc32": ["0123ABCD"] }],
  "canModifyGame": false,
  "overview": "overview/my-game-companion-overview.png"
}
```

   - `games` uses `gameCode` instead of `crc32` on the GBA, DS and PS1, the same as your manifest.
   - `canModifyGame` is `true` when the pack has the `memory-write` permission.
   - `overview` is optional: a preview image in `plus/<console>/overview/`.
   - `minAppVersion` (optional) stops older versions of the app from installing a pack that needs newer features.
   - The app checks every download against `sha256`, so update it whenever you rebuild the zip. On Windows:
     `(Get-FileHash my-game-companion-1.0.0.zip).Hash.ToLower()`.
3. Open a pull request. Say which ROMs you tested with and attach a screenshot.

Packs must not contain ROMs, BIOS files, or art copied from the game. Anything shown from the game (sprites,
maps, portraits) should be read from the player's own cartridge while it runs, with `mem.read` and the `gfx.*`
functions.

## 7. Building the screen

These guides come from GBA Duo, where the format started. Their examples use GBA addresses and game codes. Swap
in the tables above for the other consoles, and everything else works the same.

| Guide | Covers |
|---|---|
| [`skill/docs/first-pack.md`](../skill/docs/first-pack.md) | A first pack, start to finish |
| [`skill/docs/lua.md`](../skill/docs/lua.md) | Everything a script can call: memory, `gfx.*` drawing from the game's tiles, modules, limits |
| [`skill/docs/layout.md`](../skill/docs/layout.md) | Widgets, lists and bindings |
| [`skill/docs/pages.md`](../skill/docs/pages.md) | Tabs, buttons, actions, zoomable maps, changing the game |
| [`skill/docs/styling.md`](../skill/docs/styling.md) | The CSS the app supports |
| [`skill/SKILL.md`](../skill/SKILL.md) | Design advice: take the look from the game's own menus |

## 8. A guide for the Windows version

The Windows version can show a pack over the game: a small panel in a corner, and the pack's whole screen on a second
display when there is one. The phone app doesn't read any of this. Add `guide` to `manifest.json`:

```json
"guide": {
  "corner": { "layout": "corner.json", "width": 366, "height": 404 },
  "warning": { "layout": "warning.json", "width": 366, "height": 128 },
  "replaces": ["ocarina-of-time-companion"]
}
```

- `corner`: the layout over the game and its size. The pack's own `layout` and `screen` are for the second display.
- `warning` (optional): a panel by the corner, for things that can be missed. It shows while `update()` returns
  `warn = { show = true, ... }`, also when the guide is hidden or on the second display.
- `replaces` (optional): packs that Windows leaves out while the guide is installed.
- `update(ui)` returns `ready = true` with its values, or `ready = false`. `ui.view` is `"corner"` or `"screen"`: the values
  for the corner go in `c`, which is left out for the screen. `ui.earned` has the titles of the achievements the player has
  already, one on each line.
- `actions.guideNext()` is the button for the next page, `actions.guideMore()` the one for the next marker or further down.

A guide looks like the game's companion pack: the game's own colours, frames, icons and font, drawn from the player's copy.
Put it in `plus/windows/<id>/` with its `.zip`, which the build puts in the program. It doesn't go in the catalog.
[`plus/windows/ocarina-of-time-guide`](windows/ocarina-of-time-guide/) is made out of the companion pack by `make.py`.
