# Ocarina of Time companion: notes

The Legend of Zelda: Ocarina of Time (N64, USA 1.0, CRC32 CD16C529). Needs an app build with `gfx.relief` (older ones
show "Update the app").

## Pages
- **MAP** (main screen: the pack returns here after 20 seconds without a tap). WORLD: the game's own world map with one
  marker per kind in each area; below, the area Link is in from above (secrets circled in red, open spots in dashed
  white, Skulltulas as tokens) and its card. Tap a marker to pin it, tap it again or CLEAR to follow Link. DUNGEON: each
  floor with its chests, keys and Skulltulas (faded once taken); tap one for how to get to it.
- **COMPASS**: bombs, arrows, bombchus or seeds and magic (red when low) with the nearest shop; CAN DO NOW (only what
  your age and gear truly reach, nearest first) and LEVELS (every dungeon: beaten, ready, or what is missing to get in,
  inside and for the boss).
- **ITEMS**: the game's item and equipment pages. Tap an item, then a C button. Tap a tunic or boots to wear them.
- **QUEST**: objective and the 19 main steps, songs with their notes, and the missable achievements.
- **HINTS**: key items and upgrades, hidden until tapped, with SHOW ON MAP and GOT IT.
- Hotbar: tap a C button to swap its two items, hold it to pick. The last button puts the boots on or off.
- Before a point of no return a window warns about the achievement at stake.

## Memory
Save block 8011A5D0, play state 801C84A0, Link 801DAA30, game settings 801C6E90. Every address in main.lua says what it
is. Sources: the zeldaret/oot decompilation's structures, checked against this ROM's code and a running game. Places,
chests, Skulltulas and exits in data.lua come from the ROM's scene files (art/data.py) and art/places.py.

## Writes
C buttons (items and slots), the worn tunic and boots with the walking values the game's own menu sets with them, and
the C button pictures the game keeps in RAM (80210000-8027FFFF, copied from the ROM). Only while playing, never while
paused or between areas.

## Missables
From the RetroAchievements guide's missable list, plus the challenge achievements that can be lost for good on one save.

## Art
Stone, icons, maps and area pictures are drawn from the player's cartridge while it runs. The pack itself only has its
own hearts, rupee and arrow (art/ui.js) and the Overlock font (OFL). Regenerate:
`python3 art/data.py "<rom>" && node art/ui.js && python3 art/layout.py`.
