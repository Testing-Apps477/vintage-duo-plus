# Vintage Duo Plus for Windows

The desktop version of `apps/vintage`: GBA, GB, GBC, SNES, NES, DS, PS1, N64 and PSP games with their companion packs, in
one window or two. It compiles the phone app's own pack engine, ROM reading, achievements, cheats and emulator cores from
`apps/vintage`, so a change there reaches both. Only the windows, sound, keyboard and files are written here.

Every release has `Vintage-Duo-Plus-Windows-Setup.exe`, the installer, and `Vintage-Duo-Plus-Windows.zip`, which runs from
any folder. Games, packs and settings are kept in `%APPDATA%\Vintage Duo Plus` either way.

Settings > About looks for a newer version, downloads it and puts it in: the installer for an installed copy, the zip for one
that runs from a folder (it has `portable.txt` beside the program). The version is read from the label of the release's
download, which the build workflow writes. A Windows-only change replaces the downloads on the newest release, so the release's
own number doesn't tell.

## Building

```
git submodule update --init apps/windows/native/sdl apps/vintage/engine/mgba apps/vintage/engine/snes9x ...   # see .github/workflows/windows-build.yml
cd apps/windows
cmake -G Ninja -S native -B build/native     # add -DCMAKE_TOOLCHAIN_FILE=mingw-w64.cmake to build the .dll files on Linux
cmake --build build/native
native/cores.sh windows build/native         # the PS1, N64 and PSP emulators (or: linux)
gradle classes
```

The "Windows build" workflow makes the program itself, with its own Java, and its installer.

## Keys

Arrows, X = A, Z = B, S = X, A = Y, Q = L, W = R, Enter = Start, Backspace = Select.
Tab fast-forwards, Esc or a click on the game opens the menu, F5 saves and F8 loads, F3 and F4 pick the slot for that, F10 shows
or hides the companion, F7 puts it beside the game and F9 below it (again for the game alone), F11 is full screen. R opens
the rewind screen. All but F11 can be changed under Controller and hotkeys, in the menu of a game or in Settings, Controls: for every
console, or for one console alone.

## Controllers

Xbox, PlayStation, Nintendo, 8BitDo and most other controllers work, by SDL (`native/pad`), also when they are swapped while a
game runs: the one pressed last is played with. They have the phone app's layout: L2 opens the menu, R2 fast-forwards, clicking
the left stick opens the rewind screen, and pressing the right stick shows or hides the companion. On the PS1 and N64, which use those
buttons, the menu is on the left stick's click. In N64 games Back puts the companion below the game. The Home button opens
the menu too.

Controller and hotkeys has a profile for all consoles and one for each console, picked at the top. A console plays with the
All profile until something is changed under its own name. Each has the game's buttons and the hotkeys: with a hotkey button set
(none is at first), a button pressed while it is held can save, load, change the slot, open the cheats or the achievements, exit and so on, and
still does its own job in the game when pressed alone.

A button of the game can be on several buttons and keys at once, and any of them works: Y on a controller, Insert, or the + on its
line adds one more. A button has one job, so what is added is taken from a hotkey that had it; a button another control needs is refused.

There too a controller can be given buttons and hotkeys of its own. They come back whenever it is connected. PlayStation and
Nintendo controllers are told apart one by one, the others by model, because Windows doesn't say more. Through Apollo
every controller looks like the one Apollo presents.

The library and every menu work with a controller alone, with a keyboard on the screen to type and our own file window. In
the library A plays, X has the rest about a game, Y searches, LB and RB change console and Start is the menu. For a companion
or the DS's lower screen, "Point with the controller" in the game's menu moves the mouse with the left stick.

## The menu's rows

Settings, Controls, Quick menu has a page for each console with the rows its games can have, to show or hide them. "Choose what
this menu shows" in a game's menu opens the same page. Resume and Exit always show.

## Cheats

Cheats in a game's menu (`CheatsMenu.kt`; the list itself is shared with the phone app). When there are cheats already, a .cht file
or a download from RetroArch asks whether to add its cheats or replace the list. A right click on a cheat, or X on a controller,
can favorite, move, edit and remove it, and Y favorites it at once. Cheats that are on are green. Favorites stay at the top, and each group has its own order.

## Save states

A game has 999 slots, each with a picture of the game in the menu and when the slot is changed or saved to
(`StatePictures.kt`; `state-<slot>.state.png` beside the state). Load state lists only the slots with something in them. Undo
save state and Undo load state are in the menu while there is something to undo, until the game is left.

## Transfer saves

Transfer saves in a game's menu moves that game's save and all of its save states between this PC and a phone or tablet on the
same Wi-Fi, either way (`Transfer.kt`; the rest is shared with the phone app, in `transfer/`). The Android device opens its own
Transfer saves page, in a game's menu or in Settings, and waits there; the PC finds it. Nothing goes through the internet.

It doesn't merge anything: the receiving side loses all it had of that game. A warning says so first, and a second one comes up
when the newest save state that arrives is older than the one it replaces. The old files go only once all of the new ones have
arrived whole. The game then starts again with them, and Playnite still counts it as running.

Both devices need the same game file. PS1 save states only load in the emulator that made them, PCSX ReARMed or SwanStation.

## Rewind

The rewind button pauses the game and shows pictures of the last moments, as in the phone app and Nintendo's classic game apps
(`RewindScreen.kt`). The arrows or the D-pad go from one to the next, Page Up and Page Down or LB and RB jump 5 seconds, and the
mouse clicks a picture, drags the strip or turns its wheel. The game goes on from the one picked, or as it was with Cancel.
Settings > Saves and rewind has the other style: the game runs backwards while the button is held.

## Room for save states

Save states, at the top of the library and in its Start menu, lists the room each game's save states take, the biggest first,
and deletes one game's (`StateStorage.kt`). More on a game has the same for that game. The game's own save stays.

## Second display

Second display in the menu puts the companion or the guide full screen on a display the game isn't on whenever there is one,
and back with the game when it is gone. It takes taps and clicks there without taking the keyboard or the controller from the
game. A tablet that streams the PC counts once Windows extends the desktop to it.

## Guides

A guide is a companion pack that lies over the game instead of beside it, so the game keeps the whole window and its
widescreen. Super Mario 64 has one (`plus/windows/super-mario-64-guide`): the stars of the course you are in with a hint for
each, a map of its red coins and 1-ups, what its achievements still ask for, what to do next in the castle, and the secret
stars. So does Ocarina of Time (`plus/windows/ocarina-of-time-guide`): the map with markers, the quest and the
achievements that can be missed. It is what the game starts with; Companion or guide in the menu changes to the companion pack
and back, also while playing. F10 (the right stick's click) shows and hides it, F9 (Back in N64 games)
turns the page and F7 goes to the next marker or further down. Guide in the menu has its place, size and opacity.

Warnings about what can be missed, achievement popups and trackers stay with the game when the guide is on a second display.

## Wide view (GBA, SNES and NES)

Shows more of the game's world on both sides instead of stretching the picture. It is on for every game that has it, off while
the companion is beside or below the game, and can be turned off for a game with Wide view in the menu. In menus and other
places without a world, the picture is the game's own.

- GBA: no companion pack is needed. Fire Emblem (The Binding Blade, The Blazing Blade, The Sacred Stones), Metroid: Zero
  Mission, Final Fantasy VI Advance, Harvest Moon (both Mineral Town games), Yoshi's Island, A Link to the Past (outdoors) and
  Pokémon hacks built from the Emerald or FireRed source code have a script in `src/main/resources/wide`. For the other games, the script of a companion pack that describes
  its game's world (`wide()` in `game.lua`) is used, from an installed pack or else from the web (`WideScripts.kt`): Pokémon
  FireRed, LeafGreen, Emerald, Ruby, Sapphire, Unbound, Light Platinum and Monomyth, The Minish Cap, both Golden Suns, and more.
- SNES: Super Mario World, Super Metroid, A Link to the Past, Secret of Mana, Final Fantasy III, EarthBound, Donkey Kong
  Country, Illusion of Gaia and Chrono Trigger (only its overworld). The console's own drawing code draws the sides
  (`apps/vintage/app/src/main/cpp/snes/wide_gfx.cpp`), and `wide_games.cpp` knows each game's map. The game never notices, so it
  works in hardcore mode too. Another game needs an entry in `wide_games.cpp`.
- NES: Super Mario Bros. and Zelda II, except its overworld (`apps/vintage/app/src/main/cpp/nes/wide_ppu.c`). The console
  can't put sprites beside the screen, so enemies come in where they always did.

## N64 widescreen

`src/main/resources/widescreen.txt` has codes that make a game draw a wider view, which is then shown at 16:9. A game with one
starts that way; Widescreen in the menu turns it off for that game. While the companion is beside or below the game, the
code is out and the game is 4:3; it comes back when the companion is put away. The codes are never in a save state, and stay out while the
console's start-up code runs after a restart: it checks the game and stops if anything was changed. Hardcore
mode leaves them out. A patch changes the checksums a game is known by; Super Mario 64 (USA) is found with one too, by its own
instructions where the code goes (`Widescreen.kt`).

The codes only widen the 3D view. Hearts, text and menus would come out stretched, so both renderers draw what is flat at 3/4 of
its width (`apps/vintage/n64core/jni/wide/Wide2D.h`): it keeps its shape and stays where a 4:3 screen has it. A room with a painted
background is as wide as its painting, with black at the sides. A 2D sky behind the 3D view still fills the whole width.

## PS1 widescreen

3D games on SwanStation show more at the sides on a 16:9 picture, without a list of games. It is on for every game, off while
the companion is beside or below the game, and can be turned off for a game with Widescreen in the menu. It needs Vulkan, and
works in hardcore mode too: it isn't a cheat.

The emulator's 3D chip projects the view at 3/4 of its width, and hearts, text, menus and sprites are drawn at 3/4 too, so
they keep their shape (`apps/vintage/swancore/overlay/src/core/wide_scene.cpp`). It tells the two apart by where the chip
projected something. Movies, 2D games and rooms painted on the disc stay 4:3, and the picture changes by itself when the
scene does. A flat sky behind a scene isn't stretched: it goes on at both sides as in a mirror. Things a game leaves out
because a 4:3 screen wouldn't show them can still appear late at the sides.

## Achievement rules

Export achievement rules in a game's menu, when signed in, saves what each achievement checks to
`%APPDATA%\Vintage Duo Plus\achievement rules\<game>.json`. It is what RetroAchievements sent as the game started, so it asks
them nothing more, and nothing about the account goes in.

## Achievement sounds

Settings > RetroAchievements takes an .mp3, .wav, .aiff or .au file for each. The .mp3 files are read by
[JLayer](http://www.javazoom.net/javalayer/javalayer.html) (LGPL-2.1).

## Playnite

Add it under Library > Configure Emulators as a custom emulator, with the program as the executable, these arguments,
and the file types `gba, gb, gbc, sfc, smc, nes, nds, n64, z64, v64, chd, cue, pbp, iso, cso, m3u, zip, 7z`:

```
--fullscreen "{ImagePath}"
```

The game opens directly and the program ends with it, so Playnite's play time is right.

## Streaming to a tablet

The window follows the screen's shape: the companion is below the game on a tall screen, and a wide one is all game.
Beside, below or a window of its own can be chosen in the menu instead. With Apollo and Artemis,
turn on Artemis's virtual display and portrait resolution, and set its touchscreen mode to Absolute touch, so a tap is a
click where the finger is.

On the companion a finger works as on a tablet: sliding scrolls a list, which glides on when let go, and moves a map that is
zoomed in. The mouse wheel zooms a map.

A stream keeps the shape it started with. To turn the tablet for the game alone, press F10 or tap the game and choose
Game only: on a tall screen it is drawn sideways, filling the turned tablet. Show companion brings both back.

## Power

3D consoles start at a high resolution here: DS at 6x, N64 at 1920 wide, PSP at 4x with 16x anisotropic filtering. Each
has its picture settings in the menu. With two graphics cards the stronger one is used. Frame smoothing is left out on
purpose: Lossless Scaling does that.

A game at 20 fps shows 20 pictures a second: the ones that repeat the last are skipped, so Lossless Scaling only sees real
frames. Skip repeated pictures in the picture settings turns that off.

On a screen in HDR mode Windows shows the app with its Auto HDR, as it does RetroArch, if Auto HDR is on in Windows. The app
asks for it with two of this user's registry values, both only about this program: its line in
`Software\Microsoft\DirectX\UserGpuPreferences` (the switch in Windows' own Settings, Display, Graphics) and
`Software\Microsoft\Direct3D\VintageDuoPlus`. Auto HDR in the picture settings turns it off, from the next start.
