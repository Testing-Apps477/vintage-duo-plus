# Vintage Duo Plus

Companion packs for **Vintage Duo Plus**, emulators for GBA, SNES, NES, DS, PS1, N64 and PSP games with a second
screen that reads the game's memory as you play and shows maps, party stats, collectibles and more.

This repository is a fork of **[khumam/gba-duo-companions](https://github.com/khumam/gba-duo-companions)**,
the companion pack collection for **[GBA Duo](https://github.com/khumam/gba-duo)** by
[khumam](https://github.com/khumam). The companion pack format, the Lua scripting runtime and the idea of
a live second screen all come from GBA Duo. khumam's own packs are still here, unchanged, in the
top-level folders. The Vintage Duo Plus packs live in [`plus/`](plus/), and the source of the five apps
lives in [`apps/`](apps/).

## Packs

| Pack | Platform | Version | Games |
|---|---|---|---|
| [Fire Emblem: Blazing Blade Companion](plus/gba/) | GBA | 1.2.0 | Fire Emblem (USA `AE7E`, Europe `AE7Y`) |
| [Fire Emblem: The Sacred Stones Companion](plus/gba/) | GBA | 1.0.0 | Fire Emblem: The Sacred Stones (USA `BE8E`, Europe `BE8P`) |
| [Secret of Mana Companion](plus/snes/) | SNES | 1.3.0 | Secret of Mana (USA, USA Virtual Console) |
| [Super Metroid Companion](plus/snes/) | SNES | 1.1.0 | Super Metroid (Japan/USA, Virtual Console/Classic Mini/Switch Online) |
| [A Link to the Past Companion](plus/snes/) | SNES | 1.0.0 | The Legend of Zelda: A Link to the Past (USA) |
| [Donkey Kong Country 2 Companion](plus/snes/) | SNES | 1.1.0 | Donkey Kong Country 2 (USA 1.0 and Rev 1, Virtual Console, Switch Online) |
| [The Legend of Zelda Companion](plus/nes/) | NES | 0.1.0 | The Legend of Zelda (USA Rev 1) |
| [Zelda II: The Adventure of Link Companion](plus/nes/) | NES | 0.1.0 | Zelda II: The Adventure of Link (USA) |
| [Ocarina of Time Companion](plus/n64/) | N64 | 1.0.0 | The Legend of Zelda: Ocarina of Time (USA 1.0) |
| [Ocarina of Time guide](plus/windows/ocarina-of-time-guide/) (Windows, instead of the companion) | N64 | 1.0.0 | The Legend of Zelda: Ocarina of Time (USA 1.0) |
| [New Super Mario Bros. Star Coin Guide](plus/nds/) | DS | 1.1.0 | New Super Mario Bros. (USA, Europe, Japan, Korea) |

PS1 and PSP have no packs yet; their pack lists are ready in [`plus/ps1/`](plus/ps1/) and [`plus/psp/`](plus/psp/).

## Installing a pack

**From the app:** open the game's companion menu, choose **Get from the web…**, and download the pack.
Each edition reads its own list in `plus/<platform>/companions.json`.

**By hand:** download the pack's `.zip` from its `plus/<platform>/` folder, then in the app open the game's
companion menu, choose **Import pack…** and pick the zip.

GBA packs match a game by its header code. SNES and NES cartridges carry no usable code, so those packs
match the ROM's CRC32 instead (the No-Intro checksum, without a copier or iNES header). Each pack's
`NOTES.md` lists the exact ROMs it supports.

No pack contains a ROM, BIOS or art from the games. Anything a pack shows from the game (portraits, the
Zelda overworld) is read from your own cartridge while it runs.

## Making a pack

[`plus/MAKING-PACKS.md`](plus/MAKING-PACKS.md) explains how to make your own pack for any of the consoles:
each console's memory map, how a pack finds its game, testing it with **Import pack…**, and adding it to the
in-app catalog.

## The apps

**Vintage Duo Plus** ([`apps/vintage/`](apps/vintage/)) is one app for GBA, GB, GBC, SNES, NES, DS, PS1, N64 and PSP games. It picks
the emulator core from the game's file type: mGBA for GBA, GB and GBC, Snes9x for SNES, FCEUmm for NES, melonDS for
DS and PCSX ReARMed for PS1 (or SwanStation, picked per game, for HD texture packs), Mupen64Plus-Next for N64 and PPSSPP for PSP. Download it from this repository's [Releases](../../releases); its **Settings > About > Check for updates** looks
for new builds here.

A push to `main` that changes an app builds and publishes its next release (`.github/workflows/*-release.yml`).
The emulator cores are git submodules: clone with `git clone --recursive`, or run `git submodule update --init`
before building.

## Repository layout

```
apps/
  vintage/   the app: GBA, SNES, NES, DS, PS1, N64 and PSP (GPL v3)
plus/
  gba/   companions.json, the pack zips and their source folders
  snes/  ...
  nes/   ...  overview/ (preview images shown in the app)
  nds/   ...  overview/
  n64/   ...
  psp/   ...
  ps1/   companions.json (empty for now)
licenses/  font licenses used by the packs
```

## Credits

### The app these packs run on

- **[GBA Duo](https://github.com/khumam/gba-duo)** by **khumam** and contributors (GPL v3): the original
  app, the companion pack format and the companion engine. Thank you for publishing it.
- **[GBA Duo Plus](https://github.com/levi-soft/gba-duo-plus)** by **levi-soft** (GPL v3): the community
  fork that added local pack creation, extra shaders and the
  [GBA Duo Companion Builder](https://github.com/levi-soft/gba-duo-companion-builder). The idea of playing
  on a single screen, with the game and its companion together on a tablet or foldable phone, came from
  levi-soft's [Single Screen edition](https://levi-soft.github.io/gba-duo-plus/single-screen/).
- **Vintage Duo Plus:** the full-screen GBA, SNES, NES, DS and PS1 editions these packs are made for,
  built on GBA Duo Plus.

### Emulators

Each edition shares the same app and swaps in a different emulator core:

| Edition | Emulator core | Authors | License |
|---|---|---|---|
| GBA, GBC, GB | [mGBA](https://mgba.io/) ([source](https://github.com/mgba-emu/mgba)) | Vicki Pfau (endrift) and the mGBA contributors | MPL-2.0 |
| SNES | [Snes9x](https://github.com/libretro/snes9x) (libretro core) | The Snes9x team and contributors | [Snes9x license](https://github.com/libretro/snes9x/blob/master/LICENSE) (non-commercial) |
| NES | [FCEUmm](https://github.com/libretro/libretro-fceumm) (libretro core) | The FCE Ultra, FCEUmm and libretro contributors | GPL v2 or later |
| DS | [melonDS](https://melonds.kuribo64.net/) ([source](https://github.com/melonDS-emu/melonDS)), through [melonDS-android-lib](https://github.com/rafaelvcaetano/melonDS-android-lib) | Arisotura and the melonDS team; Android library by rafaelvcaetano | GPL v3 |
| PS1 | [PCSX ReARMed](https://github.com/libretro/pcsx_rearmed) (libretro core), with [libchdr](https://github.com/rtissera/libchdr) for `.chd` discs | The PCSX, PCSX-Reloaded and PCSX ReARMed authors; Romain Tisserand and contributors | GPL v2 or later; BSD-3-Clause |
| PS1, for HD textures | [SwanStation](https://github.com/libretro/swanstation) (libretro core, a fork of [DuckStation](https://github.com/stenzek/duckstation)), changed to load HD textures ([`swancore/overlay`](apps/vintage/swancore/overlay)) | Stenzek and the DuckStation contributors; the SwanStation authors | GPL v3 |
| PSP | [PPSSPP](https://github.com/hrydgard/ppsspp) 2.0.2 (libretro core), with a small addition for this app ([`pspcore/shim`](apps/vintage/pspcore/shim)) | Henrik Rydgård and the PPSSPP contributors; GPL v2 or later |

All editions also use [Lua 5.4](https://www.lua.org/) (Lua.org, PUC-Rio, MIT) to run pack scripts and
[rcheevos](https://github.com/RetroAchievements/rcheevos) (RetroAchievements.org, MIT) for achievements. The PS1 texture
dump uses [xxHash](https://github.com/Cyan4973/xxHash) (Yann Collet, BSD-2-Clause).

### Help taken from other projects

- **[RetroArch](https://github.com/libretro/RetroArch)** and the **libretro** project: the SNES, NES and PS1
  cores run through the libretro API; the in-app cheat download reads
  [libretro-database](https://github.com/libretro/libretro-database)'s `cht` cheat files; RetroArch's
  achievement popup was a design reference for the app's own popups.
- **[WatermelonDS](https://github.com/SapphireRhodonite/WatermelonDS)**, a melonDS fork for Android by SapphireRhodonite: the DS edition follows its
  approach to frame pacing and to performance settings (3D resolution as the main choice).
- **[No-Intro](https://no-intro.org/)**, through libretro-database's DAT files: the ROM checksums that SNES
  and NES packs match on.

### Pack by pack

- **Fire Emblem: Blazing Blade:** one pack from two. The pixel-art pages and UI art are from khumam's
  [Fire Emblem Companion](https://github.com/khumam/gba-duo-companions/tree/main/fire-emblem-companion) 0.1.6,
  and the Map page and danger rules from the [GBA Duo Companion Builder](https://github.com/levi-soft/gba-duo-companion-builder)'s
  FE7 pack (levi-soft, GPL v3). Fonts: Jersey 10 and Silkscreen (SIL OFL 1.1).
- **A Link to the Past:** RAM notes from [zelda3](https://github.com/snesrev/zelda3), the
  [Archipelago](https://github.com/ArchipelagoMW/Archipelago) ALttP client and the
  [ALttP Door Randomizer](https://github.com/aerinon/ALttPDoorRandomizer) room tables; missable achievements from
  [RetroAchievements](https://retroachievements.org/game/355). Map and scenery art is the pack's own. Fonts: Pixelify Sans and Silkscreen (SIL OFL 1.1).
- **Fire Emblem: The Sacred Stones:** the Blazing Blade pack moved to FE8, with RAM and ROM tables from khumam's
  [Fire Emblem: The Sacred Stones Companion](https://github.com/khumam/gba-duo-companions/tree/main/fire-emblem-the-sacred-stones-companion).
  Chapter notes written from the [Fire Emblem Wiki](https://fireemblemwiki.org/) chapter pages; missable achievements
  from [RetroAchievements](https://retroachievements.org/game/2482). Fonts: Jersey 10 and Silkscreen (SIL OFL 1.1).
- **Secret of Mana:** RAM notes from the [Secret of Mana Randomizer](https://github.com/Moppu/SecretOfManaRandomizer)
  (Moppu), the [SoM Web Tracker](https://github.com/Sacko-AuSdL/SoM-Web-Tracker),
  the [SFC Development Wiki](https://wiki.superfamicom.org/seiken-densetsu-2) and
  [Data Crystal](https://datacrystal.tcrf.net/wiki/Secret_of_Mana/RAM_map); missable achievements from [RetroAchievements](https://retroachievements.org/game/400).
  Original icon art. Font: Pixelify Sans (SIL OFL 1.1).
- **Super Metroid:** RAM addresses from [Data Crystal](https://datacrystal.tcrf.net/wiki/Super_Metroid),
  [P.JBoy's RAM map](https://patrickjohnston.org/bank/7E) and the
  [LiveSplit autosplitter](https://github.com/UNHchabo/AutoSplitters/blob/master/SuperMetroid/LiveSplit.SuperMetroid.asl).
  Area maps built from [Super Metroid Map Rando](https://github.com/blkerby/MapRandomizer) (maddo and kyleb, MIT)
  and item locations from the [VARIA randomizer](https://github.com/theonlydude/RandomMetroidSolver) (MIT).
  Font: Silkscreen (SIL OFL 1.1).
- **Donkey Kong Country 2:** addresses from libretro-database's
  [DKC2 Action Replay codes](https://github.com/libretro/libretro-database/tree/master/cht/Nintendo%20-%20Super%20Nintendo%20Entertainment%20System)
  and the [Archipelago DKC2 world](https://thelx5.github.io/dkc2/setup.html) by TheLX5, whose level ids the
  pack uses. Level hints written from the [Super Mario Wiki](https://www.mariowiki.com/) level pages (CC BY-SA 3.0).
  Fonts: Lilita One and Varela Round (SIL OFL 1.1).
- **The Legend of Zelda:** RAM and ROM layouts from
  [aldonunez's Zelda 1 disassembly](https://github.com/aldonunez/zelda1-disassembly). Fonts: Jersey 10 and
  Silkscreen (SIL OFL 1.1).
- **Zelda II: The Adventure of Link:** RAM addresses from the RetroAchievements set's memory checks; ROM layouts
  (maps, location tables, palaces, side views) and vanilla palace room needs from the
  [Zelda II randomizer](https://github.com/Ellendar/Z2Randomizer), checked against the cartridge. Fonts: Jersey 10
  and Silkscreen (SIL OFL 1.1).
- **New Super Mario Bros.:** Star Coin and secret locations written from the
  [StrategyWiki walkthrough](https://strategywiki.org/wiki/New_Super_Mario_Bros.) (CC BY-SA 3.0) and checked
  against the [Super Mario Wiki](https://www.mariowiki.com/); USA addresses from the
  [NSMB Code Reference](https://github.com/MammaMiaTeam/NSMB-Code-Reference) (MammaMiaTeam). Fonts:
  Lilita One and Varela Round (SIL OFL 1.1). Because its guide text comes from StrategyWiki, this pack's
  guide text is shared under CC BY-SA 3.0.

## Licenses

khumam's packs keep their original terms. The Fire Emblem packs build on GPL v3 work and are shared under
GPL v3. The fonts are under the SIL Open Font License 1.1 (texts in [`licenses/`](licenses/) and inside the
packs), and the Kenney art is CC0.

Game names and trademarks belong to their owners. These packs are fan-made, are not affiliated with or
endorsed by Nintendo, Square Enix, Sony or any other publisher, and ship no game content.
