# Super Metroid companion: where the numbers come from

All addresses are in bank `$7E` (the pack adds `0x7E0000`).

| What | Address | Source |
|---|---|---|
| Game state (8 = playing) | `$0998` | LiveSplit autosplitter |
| Area (0 Crateria ... 6 Ceres) | `$079F` | autosplitter |
| Room (room header pointer) | `$079B` | autosplitter; names from its `roomIDEnum` (`rooms.lua`) |
| Items equipped / collected | `$09A2` / `$09A4` | Data Crystal RAM map; bits from the autosplitter |
| Beams equipped / collected | `$09A6` / `$09A8` | same |
| Energy, max | `$09C2`, `$09C4` | Data Crystal; max confirmed by the autosplitter |
| Missiles, supers, power bombs (current, max) | `$09C6`-`$09D0` | same |
| Reserve max, reserve | `$09D4`, `$09D6` | same |
| Game time (frames, seconds, minutes, hours) | `$09DA`-`$09E0` | autosplitter |
| Boss flags, one byte per area | `$D828`+area | autosplitter `bossFlagEnum` |
| Room's top left cell on the map (fallback for rooms not in `smmap.lua`) | `$07A1`, `$07A3` | P.JBoy's RAM map |
| Samus's position in the room (pixels; 256 a screen, one map cell) | `$0AF6`, `$0AFA` | P.JBoy |
| Explored map cells of the current area, one bit each | `$07F7`-`$08F6` | P.JBoy |
| The current area's map station used | `$0789` | P.JBoy |
| Item locations collected, one bit each | `$D870`+ | VARIA randomizer |

## Pages

L and R at the bottom go round four pages, as on the pause screen: **Map**, **Status**, **Sectors**, **Log**.
The top of every page has the area, room and game time, then energy, tanks and ammo.

- **Map**: the current area's pause map with a ring on Samus. Explored cells are pink, cells known only from
  the map station blue; items not yet taken are white dots, stations (save, refill, map, ship) gold blocks,
  elevators and tubes striped. Zoom with + and -. Above it: the area's items taken, how much of it is explored,
  and Samus's cell.
- **Status**: beams, suits and items (lit: on; ring only: switched off on the pause screen; dark: not found),
  ammo capacity, reserve and the item percentage.
- **Sectors**: per area, its items taken out of its total (100 in all) and its bosses.
- **Log**: game time, items, main bosses, tanks and packs found, and every boss defeated.

### How the map is drawn

The ROM can't be read by a pack, so the map is not the game's own art: `smmap.lua` holds every room's cells
on the 64 x 32 pause map with their walls, doors and contents, and `main.lua` draws them with its own 8 x 8
tiles (`gfx.tilemap` with tiles, map and palette made in Lua). A cell is drawn once its bit in the explored
map is set, or in blue once the area's map station is used. `smmap.lua` is generated from:

- [Super Metroid Map Rando](https://github.com/blkerby/MapRandomizer) (MIT, Copyright (c) 2023 maddo, kyleb):
  each room's vanilla map position (`maps/vanilla/vanilla_map.json` with `room_geometry.json`, positions
  turned back into each area's map cells) and its map tiles (`rust/data/map_tiles.json`);
- the [VARIA randomizer](https://github.com/theonlydude/RandomMetroidSolver) (MIT, Copyright (c) 2022 dude &
  flo and others): each item location's map cell and its bit at `$D870`.

The pause map draws a room one row below its header's map Y; the explored bits are read the same way, and if a
game counts rows from the header instead, the pack sees that from Samus's own cell (always explored) and
shifts.

Font: [Silkscreen](https://github.com/googlefonts/silkscreen) under the SIL Open Font License
(`assets/fonts/OFL.txt`). Everything else on screen is CSS; no art from the game is bundled.

The item percentage is worked out the way the game counts it: energy tanks, reserve tanks, missile,
super and power bomb packs (5 each), plus every item and beam collected: 100 in all.

Sources: [Data Crystal: Super Metroid](https://datacrystal.tcrf.net/wiki/Super_Metroid),
[P.JBoy's RAM map](https://patrickjohnston.org/bank/7E),
[LiveSplit.SuperMetroid.asl](https://github.com/UNHchabo/AutoSplitters/blob/master/SuperMetroid/LiveSplit.SuperMetroid.asl).
