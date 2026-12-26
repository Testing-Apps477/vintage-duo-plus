# Vintage Duo Plus for Windows

The desktop version of `apps/vintage`: GBA, GB, GBC, SNES and NES games with their companion packs, in one window or two.
It compiles the phone app's own pack engine, ROM reading and emulator cores from `apps/vintage`, so a change there
reaches both. Only the windows, sound, keyboard and files are written here.

## Building

```
git submodule update --init apps/vintage/engine/mgba apps/vintage/engine/snes9x apps/vintage/engine/fceumm
cd apps/windows
cmake -G Ninja -S native -B build/native     # add -DCMAKE_TOOLCHAIN_FILE=mingw-w64.cmake to build the .dll files on Linux
cmake --build build/native --target vdp_gba vdp_snes vdp_nes
gradle classes
```

The "Windows build" workflow makes the program itself: a folder with its own Java, packed as a zip. Unzip it anywhere and
start `Vintage Duo Plus.exe`.

## Keys

Arrows, X = A, Z = B, S = X, A = Y, Q = L, W = R, Enter = Start, Backspace = Select.
Tab fast-forwards, Esc or a click on the game opens the menu, F5 saves and F8 loads slot 1, F10 shows
or hides the companion, F11 is full screen.

An Xbox controller (or one that Apollo or Steam presents as one) has the phone app's layout: L2 opens the menu, R2
fast-forwards, and pressing the right stick shows or hides the companion.

## Playnite

Add it under Library > Configure Emulators as a custom emulator, with the program as the executable, these arguments,
and the file types `gba, gb, gbc, sfc, smc, nes, zip, 7z`:

```
--fullscreen "{ImagePath}"
```

The game opens directly and the program ends with it, so Playnite's play time is right.

## Streaming to a tablet

The window follows the screen's shape: the companion is below the game on a tall screen, and a wide one is all game.
Beside, below or a window of its own can be chosen in the menu instead. With Apollo and Artemis,
turn on Artemis's virtual display and portrait resolution, and set its touchscreen mode to Absolute touch, so a tap is a
click where the finger is.

A stream keeps the shape it started with. To turn the tablet for the game alone, press F10 or tap the game and choose
Game only: on a tall screen it is drawn sideways, filling the turned tablet. Show companion brings both back.

## Not there yet

An installer, changing the keys, DS, PS1, N64, PSP, cheats, rewind, shaders and RetroAchievements. Packs can't change the
game yet. Frame smoothing is left out on purpose.
