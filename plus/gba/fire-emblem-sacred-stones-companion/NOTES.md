# Fire Emblem: The Sacred Stones companion: notes

The Blazing Blade companion 1.3.2 moved to FE8, with a QUEST tab in place of STATUS. Its roots are the same: the
pixel-art pages of khumam's **Fire Emblem Companion** ([gba-duo-companions](https://github.com/khumam/gba-duo-companions))
and the Map page and danger rules of the **GBA Duo Companion Builder** ([levi-soft/gba-duo-companion-builder](https://github.com/levi-soft/gba-duo-companion-builder), GPL-3.0).
The FE8 RAM and ROM tables come from khumam's **Fire Emblem: The Sacred Stones Companion**. Fonts: Jersey 10 and
Silkscreen (SIL Open Font License 1.1). The UI art in `assets/ui` is drawn in code by `art/ui.py`. Portraits, names and
icons are read from the player's ROM at run time; the pack ships none.

Cartridges: USA (`BE8E`, CRC32 `A47246AE`) and Europe (`BE8P`, CRC32 `B3005195`). Not device-tested yet.

## Look

The game's own screens: the stone floor with a rose haze at the top (`assets/ui/stone.png`, drawn by `art/ui.py`), the
pale parchment portrait frame and name plate, slate-blue windows with a cream rim and a brown edge, yellow labels and
pale cyan numbers, the green chapter banner and "< Personal data > 1/3" page headers. Tags and the tab bar in Silkscreen.

## Pages

| Tab | What |
|---|---|
| UNITS | The army as the game's unit list, 10 a page; a red badge counts the enemies that can reach a fielded unit. |
| UNIT | The game's unit screen: **Personal data**, **Items** (Equip, Use, Give, Take) and **Weapon level** (ranks, supports). The full portrait from the ROM (generic units: their class card). Enemies and green units open here too; someone who can still be recruited gets a RECRUIT tag and the strip says who to talk with. |
| MAP | Every unit in folding sections, with the map, danger zone, fog toggle and tap-to-focus, as the FE7 pack. Recruitable enemies and green units carry a RECRUIT tag. |
| SUPPLY | The convoy by weapon type, and List (every item the army owns). |
| QUEST | **Chapter 1/4**: the chapter banner, objective, turn, funds, time, and this chapter's missable achievements with their status (tap one for how to get it). **Chapter notes 2/4**: the guide's notes for the chapter (tap a line to show it), then what the live map shows (drops, steals, villages, chests, doors, shops, green units, enemies under fog). **Story 3/4**: the chapter now, what's next, and the route's chapters (done ones folded). **Missables 4/4**: every missable achievement, this chapter first. |
| gear | Game changes, danger zone, UNIT follows the cursor. |

**Main screen: UNIT.** After 20 seconds with no tap (the UI state unchanged for 80 updates at 4 a second) on any other
page, the companion goes back to UNIT, on the page UNIT was last left on.

**Warning bar** over every page. Red: a lord (Eirika or Ephraim) is picked and the cursor is on a throne (`0x1F`) or
gate (`0x0B`, `0x23`) tile in a seize chapter while this chapter's missables are still open. Yellow: the game's cursor is
on someone who can still be recruited ("Don't defeat Marisa: talk with Gerik or Ewan to recruit").

## Missables (quest.lua)

From the RetroAchievements set (game 2482, 114 achievements), only the ones that can be lost for good: recruits, the
For Your Troubles rewards (all villages visited, all green units alive), the three arenas, the three secret shops,
the 5-turn clears, the Difficult mode ones, the desert's buried items, Myrrh to LV15 by the end of Ch.16, Mila's Favor.
Promotions, S ranks and the like are left out.

What the pack reads: the chapter (its title, so both routes match), the route (`CHAP+0x1B`: 2 Eirika, 3 Ephraim), the
Difficult bit (`CHAP+0x14` `0x40`, believed), everyone who ever joined (the player unit table, fallen units too:
state `0x4`), the units, villages and danger zone on the map. Statuses:

| Status | When |
|---|---|
| GOT | The recruit is (or was) in the army; Myrrh is LV15 |
| OPEN | Can be earned in this chapter |
| AT RISK | A green recruit or protected green unit can be attacked this turn, an enemy recruit is at half HP or less, or a 5-turn clear is on turn 4 or 5 |
| LATER | In a chapter still to come on this route |
| CHECK | Its chapter is over and the game keeps no trace the pack can read (an arena win, a buy, a reward): check the RetroAchievements list |
| LOST | Its chapter is over without it, it belongs to the other lord's route, the file isn't on Difficult, a green unit fell or a village was destroyed while the companion watched, someone fell (Mila's Favor) |

What the companion saw during a chapter (a green unit falling, a recruit leaving the map, turn 6 of a 5-turn clear)
is kept until the app closes. A destroyed village is believed to become terrain `0x25`; a visited one `0x04`.

## Chapter notes (hints.lua)

A hand-written note per chapter from fireemblemwiki.org's chapter pages (checked 2026-12-18): reinforcements, recruits,
secret shop, treasure, things to watch out for, each with a spoiler-free answer that opens on a tap (`ui.rv`).

## RAM / ROM used here

| What | Where |
|---|---|
| Chapter state (`CHAP`) | `0x0202BCF0`: `+0` play time, `+8` funds, `+0xE` chapter, `+0xF` phase, `+0x10` turn, `+0x14` bits, `+0x15` weather, `+0x1B` mode |
| Map size, unit-id rows, terrain rows | `0x0202E4D4` (u16 w, u16 h), `0x0202E4D8`, `0x0202E4DC` |
| Cursor, active unit | `0x0202BCC4`, `0x03004E50` |
| Unit tables | player `0x0202BE4C` (ids 1-62), enemies `0x0202CFBC` (129-178), allies `0x0202DDCC` (65-84), 0x48 each |
| Convoy | `0x0203A81C`, 100 entries |
| Battle struct | `0x0203A4EC` |
| ROM tables (USA / Europe) | text `0x0815D48C` / `0x0835B8AC`, characters `0x08803D30` / `0x08EFFFCC`, items `0x08809B10` / `0x08F05DAC`, portraits `0x088ACBC4` / `0x08FA8E60`, chapters `0x088B0890` / `0x08FACB2C` (0x94 each: `+0x70` / `+0x72` title, `+0x88` goal) |

FE8 keeps a portrait's face sheet raw after a 4-byte header (LZ77 when it starts with `0x10`).

## Game changes

As the FE7 pack: Equip, Use, Give to the convoy and Take from it, with **Settings > Packs can change games** and a
restore state first. The manifest's `writes` allow only the player unit table and the convoy.

## Building

    python3 art/ui.py && python3 art/layout.py && python3 art/css.py . && python3 art/readability.py .

Edit `art/layout.py` and `art/style.src.css`, not `layout.json` / `style.css`. `sample-snapshot.json` is update()'s
output on a made-up test cartridge; leave `art/` and the sample out of the installable zip.
