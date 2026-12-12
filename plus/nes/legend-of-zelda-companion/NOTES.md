# The Legend of Zelda companion: notes

For **The Legend of Zelda (USA, Rev 1)**, CRC32 `EAF7ED72` (without the iNES header). It handles the first and
second quests. Everything it draws or knows about places is read from the player's own cartridge while the game
runs, so the pack ships no game graphics or data:
- the world map and the screen pictures are built from the ROM's room layouts, tiles and palettes;
- secrets and cave contents come from the room attributes;
- dungeons come from each level's room blocks.

The only hand-written knowledge is in `data.lua`: item and cave names, and the first quest's walkthrough notes
(what a level needs to get in, and what its boss needs). Fonts: Jersey 10 and Silkscreen (SIL Open Font License 1.1).

## Pages

| Tab | What |
|---|---|
| MAP · WORLD | The whole overworld drawn from the cartridge, pinch to zoom (up to 6x) or use the - / + buttons. Markers show level entrances, the sword caves, shops, heart containers, money and hint caves; one-time items you've taken (swords, the letter, the bracelet, heart containers, the "take any one" prize, secret money) drop off the map. A dashed red border means the entrance is still hidden. Link's position is the green dot. Under the map: a picture of the screen Link is on, with its secret circled, and what's there beside it. Tap a marker to pick its screen instead: the picture, the directions to it and what's there stay until you tap the marker again or CLEAR. |
| MAP · DUNGEON | Pick a level, 1 to 9. Its map stays hidden until you tap SHOW MAP. Once shown, it has every room with its doors (open, locked, bomb, shutter, fake wall), the items still there, stairs, the boss and triforce rooms, and where you are. An item in a room down a staircase (Level 3's raft, the bow, the ladder and so on) is marked on the room with the stairs with a "!", and its card says to take the stairs. Level 3's raft room is missing from the cartridge's cellar list; the game finds it by reading past the list's end, and the pack does the same search. The key to the door colors and room letters stays under the map. Tap a room to see what's in it, and again to clear it. The room Link is in shows as the game draws it beside its card. |
| COMPASS | A box for bombs: how many you have and the nearest shop that sells them (red when you're down to 2). Overworld: CAN DO NOW, the caves and items you can get into with what you have now, nearest first (a bush needs a candle, a cracked wall bombs and so on), and LEVELS, every level not yet beaten in order 1 to 9 with what each still needs. Dungeons: every item still in this level, how many screens away and which way. Every row (and the bomb shop) has a MAP button that opens the map with that screen or room picked. Caves on screens only the raft reaches (A16, C16, and Level 4 at E6) wait for the raft. |
| ITEMS | Tap an item to put it on B: boomerang, bombs, arrows, candle, recorder, food, potion or letter, magic rod. The sword is always on A, because the game has no way to swap it. This page also shows what you've collected, hearts, rupees, keys, bombs and the triforce. |
| QUEST | What you can do now (GO), what needs an item first (LATER, with what it needs), and what's done. It covers each level, the swords, the letter, the blue ring and candle, and the bracelet. Tap a row to see how; SHOW ON MAP jumps to the place and frames its screen with a blinking box. |
| HINTS | Every key item in the dungeons, the overworld items and caves, and the shops. Each answer stays hidden until you tap it. |

## Equipping (memory-write)

ITEMS and the hotbar write one byte: `SelectedItemSlot` (`$0656`), whenever a game is going (any `GameMode` but the
title, file select, register and eliminate screens), caves, cellars and screen scrolls included. The game itself
redraws the B box and corrects a choice it doesn't accept. The manifest's `writes` is limited to `0656`.

The hotbar is the square at the end of the tab bar, on every page. It holds two B items: tap it to swap B between
them, hold it to pick the two (UI keys `hb1`, `hb2`; `hbPick` opens the picker; needs an app with `onHold`). An item
that runs out (bombs) shows EMPTY until another is picked. Notes such as "you don't have that yet" replace the top
bar's location for three seconds.

## Sources

RAM and ROM layouts come from aldonunez's Zelda 1 disassembly (`Variables.inc`, `LayoutRoomOW`, `LevelBlockAttrs`,
`LevelInfo`, the second quest patches `LevelBlockAttrsBQ2Replacement*` and `LevelInfoUWQ2Replacements1-9`). ROM
offsets in `rom.lua` are for Rev 1.

## Development

- Edit `art/layout.py` and `art/style.src.css`, then run `python3 art/layout.py && python3 art/css.py .`.
- `art/samples/*.json` are snapshots captured by running `main.lua` against the real game. The app's
  `NesPackRenderTest` renders each sample and fails on layout or CSS warnings.
