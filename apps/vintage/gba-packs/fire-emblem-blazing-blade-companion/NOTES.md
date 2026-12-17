# Fire Emblem: Blazing Blade companion: notes

One pack from two: the pixel-art pages of khumam's **Fire Emblem Companion** 0.1.6
([gba-duo-companions](https://github.com/khumam/gba-duo-companions/tree/main/fire-emblem-companion)) and the Map page
of the **GBA Duo Companion Builder**'s plain FE7 pack ([levi-soft/gba-duo-companion-builder](https://github.com/levi-soft/gba-duo-companion-builder), GPL-3.0),
rebuilt on the pixel-art look. Fonts: Jersey 10 and Silkscreen (SIL Open Font License 1.1). The UI art in
`assets/ui` is drawn in code by `art/ui.py`. Portraits, names and icons are read from the player's ROM at
run time; the pack ships none.

Cartridges: USA (`AE7E`) and Europe (`AE7Y`), as the khumam pack. Not device-tested yet.

## Pages

The look follows the game's own screens (1.3.0): the unit screen's soft green backdrop (`assets/ui/grass.png`, drawn by
`art/ui.py`), its cream portrait frame and name plate, blue windows with a cream and gold rim, yellow labels and pale
blue numbers, and "< Personal data > 1/3" page headers. Font: Jersey 10.

| Tab | What |
|---|---|
| UNITS | The army as the game's unit list: name, class, LV, E, HP, max HP, 10 a page. Benched units are dimmed; a red badge counts the enemies that can reach a fielded unit. Tap a row to open it on UNIT. |
| UNIT | The game's unit screen, three pages turned by the header arrows: **Personal data** (Str Skill Spd Luck Def Res with bars; Move Con Aid Trv Affin Cond), **Items** (the inventory, Equipment Rng / Atk / Crit / Hit / Avoid; Equip, Use, Give to the convoy, Take from it, which opens SUPPLY for this unit) and **Weapon level** (ranks and supports: level, points, TALK! when a conversation is ready). Portrait, class, LV / E / HP and the equipped weapon on the left. The strip at the bottom steps through the army and says how many enemies can reach the unit. |
| enemy on UNIT | An enemy or green unit opens on UNIT like one of the army, on the same page, without the game-change buttons: its strip gives its weapon, what it drops (or what a thief can take) and which of the army it can reach this turn. |
| MAP | Every unit on the map in three folding sections (Fielded and Enemies open, Green closed): mini portrait, name, HP and a short HP bar, a red danger badge. Tap a row, or a unit on the map itself (pinch to zoom), and the game's cursor walks to it; tap the same row again within about two thirds of a second to open it on UNIT. Below the map: what the cursor's tile is worth, the turn, side counts, the Danger toggle (ON, HIDDEN on fog maps, OFF) and, on fog maps, the Fog toggle. |
| SUPPLY | The convoy by weapon type; **List** shows every item the army owns, convoy and units alike, with its holder (by item, the convoy's copy first). Tap a convoy item, then Give to the unit open on UNIT. |
| STATUS | Chapter, goal, turn, funds, play time, and the chapter notes: the guide's hints (tap a line to show it) and what can be stolen or dropped, villages, chests, doors and shops on the map. |
| gear | Game changes (ask again), danger zone on/off, UNIT follows the cursor on/off. |

**UNIT follows the cursor.** When the game's cursor comes to rest on a unit (any side), that unit opens on UNIT on the
page UNIT was last left on (`ui.usub`). From any tab but MAP the companion switches to UNIT by itself; from MAP the unit
is only picked, for when UNIT is next opened.

**Fog.** Enemies the fog hides (state `0x200`) are left out of the list, the map and the danger zone, as in the game.
On a map with any, MAP shows a Fog toggle (`ui.fogShow`). "Fog ON" (the default) keeps them hidden; "Fog OFF" lists
them with a FOG tag, draws them on the map as dark-red markers and counts them in the danger zone. Tapping a hidden
enemy only picks it: the game's cursor isn't sent there (no map tap target, and `focus` skips `input.focusUnit`).

**Danger** cycles ON, HIDDEN (fog maps only), OFF (`ui.dangerOff`, `ui.dangerHid`). HIDDEN draws only the zone of the
enemies the fog hides, from its own cache in map.lua, and marks them on the map. It changes only the picture: the
numbers (row badges, cursor line, UNIT) always count the enemies the Fog toggle shows.

**Portraits.** Enemy and green rows show their mini portrait; generic units (no portrait of their own) take their
class's (class `+0x8`). With no mini portrait, the row shows the middle of the big portrait sheet instead. A
generic class portrait has no sheet, only a class card (portrait `+0x10`, 80 x 72, same palette): rows and the UNIT
frame show that.

The game takes a fogged enemy off its unit map, so a revealed one is drawn from its own x / y.

While you move a unit on the map, a bar at the top of every page says how many enemies could attack the tile under
the cursor ("Eliwood: 2 enemies can attack this tile"), so you can check before choosing Wait, Attack, Talk...

## Danger (map.lua)

For every enemy the player can see (fogged ones, state `0x200`, are left out): its class move plus the unit's move
bonus (`+0x1D`), the class's movement cost table for the weather (class `+0x38` normal, `+0x3C` rain, `+0x40` snow;
weather byte `0x0202BC0D`: 1 or 2 snow table, 4 rain table, as the builder reads it), never through units of the
other side, stopping only on empty tiles; then the ranges of every weapon it can use (rank, weapon locks, uses left,
no tomes when silenced; staves don't count). Asleep (status 2), carried (`0x20`) and units on a ballista stand still;
AI that holds its ground (unit `+0x44` = 3 and `+0x42` 3 to 5) attacks only from where it stands. A tile's count is
the number of enemies that can attack it. The work is spread over updates (8 enemies each) and published only when
complete, keyed on the whole board, so a move anywhere recounts.

Not modelled: Canto, rescue drops, ballistae as weapons, enemies that will be reinforced, pass-through skills.

## The move preview

On the player phase (`0x0202BC07` = 0), when `gActiveUnit` (`0x03004690`) points to a player unit whose state has
`0x1` (the game hides the unit's map sprite while you pick its tile and while its command menu is open), the cursor
(`0x0202BBCC`) is on the tile it is going to. The count is that tile's danger count.

## Tap to focus

`actions.focus` calls `input.focusUnit(id)`: the app (Plus edition) walks the game's own map cursor to the unit with
D-pad presses, only while the free map cursor is up on the player's turn, and stops as soon as you press anything.
The app has a verified cursor profile for the USA cartridge (CRC32 `2A524221`); on other ROMs the tap still picks the
unit on the companion but the cursor doesn't move.

## RAM / ROM used here (beyond khumam's NOTES)

| What | Where |
|---|---|
| Map size, unit-id rows, terrain rows | `0x0202E3D8` (u16 w, u16 h), `0x0202E3DC`, `0x0202E3E0` (row pointers) |
| Cursor, chapter, phase, turn, weather | `0x0202BBCC`, `0x0202BC06`, `0x0202BC07`, `0x0202BC08`, `0x0202BC0D` |
| Unit tables | player `0x0202BD50` (ids 1-62), allies `0x0202DCD0` (65-84), enemies `0x0202CEC0` (129-178), 0x48 each |
| Unit `+0x0C` state | `0x1` hidden, `0x2` acted, `0x4` dead, `0x8` not deployed, `0x20` carried, `0x200` fogged, `0x800` ballista, `0x1000` drops its last item |
| Support data (character `+0x2C`) | 7 partners, 7 starting points, 7 points per turn, count at `+0x15`; unit points at `+0x32` |
| Support stops | points stop at 80 / 160 / 240 until the conversation raises them by one (C above 80, B above 160, A above 240) |

These are the addresses the builder's FE7 (USA) profile uses; the khumam pack checked that the RAM layout is the
same in the European cartridge.

## Enemies on UNIT and chapter notes

Drops: a unit with state `0x1000` drops its last item when defeated. Steal: a thief takes any item that isn't a weapon or a
staff (item attributes `0x1` / `0x4`), when faster than the holder. The chapter notes count only what the live map shows:
enemy inventories (enemies hidden by fog are left out, and the notes say so), and terrain ids `0x03` village still open
(the game changes the gate's terrain once visited), `0x21` closed chest, `0x1E` door, `0x06` armory, `0x07` vendor,
`0x08` arena. Reinforcements, recruits, secret shops, side-chapter conditions and other warnings come from `hints.lua`: a hand-written
note per chapter from the fe7.triangleattack.com chapter pages and fireemblemwiki.org's Secret Shop page (checked
2026-12-06), found by the chapter's title (English titles only). Each row shows a spoiler-free answer; its details open
on a tap and close on a second tap, one row at a time (`ui.rv` = `<chapter key>:<0/1 per row>`).

## Game changes

Equip (moves the weapon to the top, as the game does), Use (Vulnerary +10 HP, Elixir full), Supply (to the convoy)
and Give (from the convoy), all from khumam's pack. They need **Settings > Packs can change games** and your Yes for
this pack, and the app saves a restore state first (**Load state > Before pack changes**). The manifest declares the
only RAM they may touch (`writes`): the player unit table and the convoy. They write a unit's items (`+0x1E`) and HP
(`+0x13`) only, never its state (`+0x0C`) or position, which is what puts benched units on the map.

## Building

    python3 art/ui.py && python3 art/layout.py && python3 art/css.py . && python3 art/readability.py .

Edit `art/layout.py` and `art/style.src.css`, not `layout.json` / `style.css`. `sample-snapshot.json` and
`assets/_preview/map.png` come from the native harness's made-up chapter (`app/src/test/native/gba_packs_harness.c`)
and are only for the screenshot test; leave `art/`, `assets/_preview/` and the sample out of the installable zip.
