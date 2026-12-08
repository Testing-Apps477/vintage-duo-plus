# Fire Emblem: Blazing Blade companion: notes

One pack from two: the pixel-art pages of khumam's **Fire Emblem Companion** 0.1.6
([gba-duo-companions](https://github.com/khumam/gba-duo-companions/tree/main/fire-emblem-companion)) and the Map page
of the **GBA Duo Companion Builder**'s plain FE7 pack ([levi-soft/gba-duo-companion-builder](https://github.com/levi-soft/gba-duo-companion-builder), GPL-3.0),
rebuilt on the pixel-art look. Fonts: Jersey 10 and Silkscreen (SIL Open Font License 1.1). The UI art in
`assets/ui` is khumam's, drawn in code by `art/ui.py`. Portraits, names and icons are read from the player's ROM at
run time; the pack ships none.

Cartridges: USA (`AE7E`) and Europe (`AE7Y`), as the khumam pack. Not device-tested yet.

## Pages

| Tab | What |
|---|---|
| UNITS | Every recruited unit, 12 a page. Benched units are dimmed; a red badge counts the enemies that can reach a fielded unit. |
| UNIT 1/2 | Follows the game's cursor: whichever unit it rests on (army, green or enemy) opens here; from another tab the change waits until UNIT is opened. Portrait, class, LV / E / HP, the 9 stats (Str Skl Spd / Lck Def Res / Mov Con Aid), the 5 items with Atk Hit Crt Avo Rng, Equip / Use / Supply, the danger chip. |
| UNIT 2/2 | Weapon levels, and every support partner: level, points to the next stop, `+N` per turn, `TALK!` when a conversation is ready. |
| MAP | Every unit on the map in three folding sections (Fielded open; Green and Enemies closed until tapped). Tap a row, or a unit on the map itself (pinch to zoom), and the game's cursor walks to it and UNIT opens it. The danger zone, what the cursor's tile is worth, side counts and turn. |
| SUPPLY | The convoy by weapon type; tap an item, then Give to the unit open on UNIT. |
| STATUS | Chapter, objective, turn, funds, sides, the lord, play time; CHAPTER NOTES opens what can be stolen or dropped, villages still to visit, closed chests, doors and shops on the map. |
| enemy on UNIT | An enemy or green unit opens on UNIT like one of the army, without the game-change buttons; the item it drops is green, the ones a thief can take are gold. |
| gear | Game changes (ask again), danger zone on/off, UNIT follows the cursor on/off. |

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

    python3 art/layout.py && python3 art/css.py . && python3 art/readability.py .

Edit `art/layout.py` and `art/style.src.css`, not `layout.json` / `style.css`. `sample-snapshot.json` and
`assets/_preview/map.png` come from the native harness's made-up chapter (`app/src/test/native/gba_packs_harness.c`)
and are only for the screenshot test; leave `art/`, `assets/_preview/` and the sample out of the installable zip.
