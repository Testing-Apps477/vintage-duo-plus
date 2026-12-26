# GBA Duo Plus

See [the maintained English documentation](README.md).

This repository is the community Plus edition, based on [khumam/GBA Duo](https://github.com/khumam/gba-duo) v0.1.6. It is not the experimental Dev edition or an official upstream release.

## PSP

PSP games run on [PPSSPP](https://github.com/hrydgard/ppsspp) 2.0.2 (`engine/ppsspp`, built by the `pspcore` module).

**Getting its source.** Once after pulling, from the repository's top folder:

```
git submodule update --init apps/vintage/engine/ppsspp
git -C apps/vintage/engine/ppsspp submodule update --init --recursive --depth 1 ext libretro
```

Don't use `--recursive` on the first command: it also fetches PPSSPP's test suite and desktop libraries, which this app
doesn't build. The first build compiles all of PPSSPP and takes about 10 minutes longer.

**Games.** `.iso`, `.cso`, `.chd` and `.pbp`, not zipped. `.iso`, `.chd` and `.pbp` are PS1 file types too, so the app looks
inside each one to tell them apart. No BIOS or firmware is needed.

**Saves.** Each game has a memory stick of its own. Its save folders are also kept as one zip, the game's `game.sav`,
which is what the save folder and Load a save file use. To bring saves from PPSSPP or a PSP, zip the game's folders from
`PSP/SAVEDATA` and pick that zip with Load a save file. A sequel can't find the first game's saves by itself, since they
are on another stick: add those folders to its zip.

**Not there yet:** rewind (a PSP save state is too big to take many times a minute), texture packs, multiplayer.
