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
| MAP · WORLD | The whole overworld drawn from the cartridge, pinch to zoom (up to 6x) or use the - / + buttons. Markers show level entrances, the sword caves, shops, heart containers, money and hint caves. A dashed red border means the entrance is still hidden. Link's position is the green dot. Tap a marker to see what's there, how to open it, and what the shop sells. |
| MAP · DUNGEON | Pick a level, 1 to 9. Its map stays hidden until you tap SHOW MAP. Once shown, it has every room with its doors (open, locked, bomb, shutter, fake wall), the items still there, stairs, the boss and triforce rooms, and where you are. The key to the door colors and room letters stays under the map. Tap a room to see what's in it. |
| SCREEN | The screen you're on, as the game shows it. Overworld: the hidden entrance on this screen (marked on the picture) and how to open it, plus the cave's contents. Dungeons: doors, bombable and fake walls, push blocks, stairs, the item and what makes it appear. Under it is the COMPASS: every item still in this level, with how many screens away it is and which way. On the overworld, the compass has two lists: PLACES (caves and items you can get into now, nearest first; a bush needs a candle, a cracked wall bombs and so on) and LEVELS (every level not yet beaten, in order 1 to 9, with what each still needs). On the overworld the count is the screens you really walk through, going around cliffs, rivers and trees (the cartridge's own map, searched square by square), and the direction is the edge of this screen the route leaves by. A place only the raft or the ladder reaches falls back to the straight-line count and compass. |
| ITEMS | Tap an item to put it on B: boomerang, bombs, arrows, candle, recorder, food, potion or letter, magic rod. The sword is always on A, because the game has no way to swap it. This page also shows what you've collected, hearts, rupees, keys, bombs and the triforce. |
| QUEST | What you can do now (GO), what needs an item first (LATER, with what it needs), and what's done. It covers each level, the swords, the letter, the blue ring and candle, and the bracelet. Tap a row to see how; SHOW ON MAP jumps to the place and frames its screen with a blinking box. |
| HINTS | Every key item in the dungeons, the overworld items and caves, and the shops. Each answer stays hidden until you tap it. |

## Equipping (memory-write)

ITEMS writes one byte: `SelectedItemSlot` (`$0656`), and only while the game is in play mode (`GameMode` `$12` = 5).
The game itself redraws the B box and corrects a choice it doesn't accept. The manifest's `writes` is limited to `0656`.

## Sources

RAM and ROM layouts come from aldonunez's Zelda 1 disassembly (`Variables.inc`, `LayoutRoomOW`, `LevelBlockAttrs`,
`LevelInfo`, the second quest patches `LevelBlockAttrsBQ2Replacement*` and `LevelInfoUWQ2Replacements1-9`). ROM
offsets in `rom.lua` are for Rev 1.

## Development

- Edit `art/layout.py` and `art/style.src.css`, then run `python3 art/layout.py && python3 art/css.py .`.
- `art/samples/*.json` are snapshots captured by running `main.lua` against the real game. The app's
  `NesPackRenderTest` renders each sample and fails on layout or CSS warnings.
