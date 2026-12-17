# Secret of Mana companion: where the numbers come from

All addresses are in bank `$7E` (the pack adds `0x7E0000`). Each hero has a 0x200-byte block at `$E000`,
`$E200` and `$E400`; the graphic byte at +0x180 says who it is (0x80 boy, 0x81 girl, 0x82 sprite), so the
pack doesn't assume an order and skips a block that isn't filled in yet.

| What | Offset in the hero block |
|---|---|
| Level | +0x181 |
| HP, max HP (u16) | +0x182, +0x184 |
| MP, max MP | +0x186, +0x187 |
| Strength, agility, constitution, intelligence, wisdom | +0x188-+0x18C |
| Experience (3 bytes) | +0x18D |
| Hit %, attack, evade %, defense, magic defense | +0x197, +0x198, +0x1A4, +0x1A5, +0x1A8 |
| Weapon levels, two per byte (glove/sword, axe/spear, whip/bow, boomerang/javelin) | +0x1C0-+0x1C3 |
| Magic levels, two per byte (gnome/undine, salamando/sylphid, luna/dryad, shade/wisp) | +0x1C4-+0x1C7 |
| Weapon skill 0-99, glove to javelin | +0x1D0-+0x1D7 |
| Magic skill 0-99, gnome to wisp | +0x1D8-+0x1DF |
| Equipped weapon type (0 glove ... 7 javelin) | +0x1E4 |

| Equipped headgear, body armor, armwear (armor ids) | +0x1E0, +0x1E1, +0x1E2 |

Elsewhere in bank `$7E`:

| What | Address |
|---|---|
| Money (3 bytes) | `$CC6A` |
| Map number (u16; the last exit's destination, so the map the party is on) | `$00DC` |
| Headgear, body armor, armwear owned: 12 slots each, `0xFF` ends the list; id in the low 6 bits, who wears it in the top 2 (1 boy, 2 girl, 3 sprite) | `$CC24`, `$CC30`, `$CC3C` |
| Consumables: 11 slots, `0xFF` ends the list; count << 5 \| item | `$CC48` |
| Weapon forged level, one byte per weapon type, glove first (`0x3F`: not found yet) | `$CC54`-`$CC5B` |
| Action grid cell 0-15 (left to right, top to bottom) for the boy, girl and sprite | `$CC7A`-`$CC7C` |
| Mana seeds (water, earth, wind, fire, light, dark, moon, tree), non-zero once found | `$CF90`-`$CF97` |

Armor ids: headgear 0x01-0x14, body armor 0x16-0x29, armwear 0x2B-0x3E, each in the game's own list order
(0x00, 0x15 and 0x2A mean nothing worn). Item ids: 0 candy, 1 chocolate, 2 royal jam, 3 faerie walnut, 4 medical
herb, 5 cup of wishes, 6 magic rope, 7 flammie drum, 8 moogle belt, 9 midge mallet, 10 barrel. Each weapon has
nine forms, forged level 0 to 8 (Rusty Sword to Mana Sword).

## Changing gear and the action grid

The pack asks for the `memory-write` permission and lists in `manifest.json`'s `writes` the only addresses it may
change; the app refuses anything else. Nothing is written until **Settings > Packs can change games** is on and
you allow this pack when the app asks, and the app makes a save state just before (**Load state > Before pack
changes**). Writes happen only from a tap, between frames.

- **Gear**: on a hero's page tap Head, Body or Arms, pick a piece you own, then **Equip** (or **Take off**). The
  pack moves the "worn by" mark in the gear list, puts the piece's id in the hero's slot (+0x1E0-+0x1E2) and
  changes their defense (+0x1A5, u16) by the difference between the two pieces' defense (almarsguides' armor
  list). Evade and magic defense aren't known per piece, so they catch up when the game next recalculates them
  (equipping anything in the ring menu does). A piece another hero wears can't be taken; Ruby Armet's defense
  isn't listed, so it can only be changed in the game's menu. Weapons aren't swapped: the weapon id's encoding
  isn't documented.
- **Action grid**: tap a square. The pack writes the cell (`$CC7A`+hero) and its quadrant (`$CC73`+hero: 0
  upper left, 1 lower left, 2 upper right, 3 lower right), as the randomizer's notes describe.

Not detected: cutscenes and mid-attack. Change gear from the field (or with the ring menu open), not during an
event; if anything looks wrong, load **Before pack changes**.

## Look

The game's own menus (1.3.0): windows in the default menu colour, a blue that darkens downwards, in a light bevelled
frame with rounded corners; white text with a dark drop shadow; the tabs are a ring of round icons like the ring
menu, the selected one larger with a gold rim. Gear is changed on an equipment ring around the hero and items sit
on an item ring, the chosen one at the front with its name in a window in the middle. Windows are plain CSS; the
icons are original 16 x 16 pixel art drawn by `art/ui.py`. The font is
[Pixelify Sans](https://github.com/google/fonts/tree/main/ofl/pixelifysans) (SIL Open Font License,
`assets/fonts/OFL.txt`). No art from the game is bundled. `layout.json` is written by `art/layout.py`: edit that.

## Pages

The location (map name, or the boss when the party is in a boss arena) and money sit on top of every page,
with five ring tabs: **Party** (tap a hero for their page), **Gear**, **Weapons**, **Items**, **Quest**. Party is the
main screen: after 20 seconds without a tap on any other page the pack goes back to it (main.lua counts ticks, 80 at
`tickHz` 4, and starts again whenever the UI state changes or an action runs).

- **Equip** (from a hero's page): the pieces you own for one slot, with defense and who wears each.

- **Hero**: stats, HP and MP, weapon and magic levels, the weapon in hand, headgear, body armor and armwear,
  and the action grid with the cell chosen and what it means.
- **Gear**: all headgear, body armor and armwear owned, and who wears each.
- **Weapons**: each weapon's current form and forged level, and who has it in hand.
- **Items**: consumables on an item ring (tap one to bring it to the front), and the Mana seeds found.
- **Quest**, Objectives: the main quest in chapters (`quest.lua`). Each chapter ends at something the pack can read
  (below); the current one is the first not done, shown with its steps and hints. Tap a chapter for its steps.
- **Quest**, Missable achievements: only the missable ones of the RetroAchievements set (game 400), with their
  status and advice, and a warning window just before each point of no return (once per session, OK to close,
  How? opens this list).

## Quest and missables: what is read

Event flags are one byte each from `$7E:CF00` (the randomizer's `EventFlags.cs` names them; the Mana seeds at `$CF90`
are the same table).

| Chapter ends when | Read |
|---|---|
| Sword, Spear found | forged level `$CC55` / `$CC57` isn't `0x3F` |
| Girl, sprite joined | flag `0x0D` / `0x0E` (girl / sprite in party), or their hero block |
| Undine, Gnome, Sylphid, Salamando, Lumina + Shade, Luna, Dryad | flags `0xA9`, `0xA8`, `0xAB`, `0xAA`, `0xAC` + `0xAD`, `0xAE`, `0xAF` |
| Fire Palace lit | Fire seed, flag `0x93` |

The order of the middle and late chapters follows the RetroAchievements progression list and the order the spirits'
spells are listed in guides; check it in the game. Steps inside a chapter aren't checked one by one.

| Missable | Got / lost |
|---|---|
| Main Dish of the Day | got: flag `0x2E` (goblins) >= 1; lost: the girl or sprite joined first; at risk once the spear is found |
| Damsel in Distress | got: flag `0x16` (werewolf rescue) >= 1 with the girl in the party; lost: sprite joined without it |
| The Night of the Triffids | seen live: when the sprite joins (Tropicallo dies) the girl's party flag says got or lost; loaded later: CHECK RA |
| Visionless Wall | at risk in the Pandora Ruins (maps 160-167) until flag `0x12` >= 9 (Wall Face dead), then CHECK RA |
| Top Secret For Your Eyes Only | always open: Mystic Books in later palaces count too |

Not tested in the game yet: the flag values above come from the randomizer's notes, not from a RAM trace.

A map with a dot was left out: the world map art is the game's, and map numbers only say which map you're on,
not where it is on the world map. `places.lua` names every map number instead (generated from the map list in
[Moppleton's Secret of Mana Randomizer](https://github.com/Moppu/SecretOfManaRandomizer),
`SomVanillaValues.cs`, grouped into the places the game calls them).

The action grid's meaning per row and column ("charges in" to "keeps away", "attacks at once" to "waits to
fully charge") is our reading of the 4 x 4 grid, whose top left is the most aggressive and bottom right the
default, most cautious setting (per the randomizer's notes); check it against the game.

Not shown yet: the heroes' names (the encoding isn't documented), status effects (the bits aren't
documented), and experience to the next level (that table is in the ROM, which packs can't read).

Sources: [Secret of Mana Randomizer](https://github.com/Moppu/SecretOfManaRandomizer) (its notes on RAM:
`PlayerAiDefaultChanges.cs`, `SellAllGear.cs`, `BuyMultipleItems.cs`, `InstantWeaponLevels.cs`),
[SoM Web Tracker](https://github.com/Sacko-AuSdL/SoM-Web-Tracker) (the map number at `$00DC`),
[SFC Development Wiki: Seiken Densetsu 2](https://wiki.superfamicom.org/seiken-densetsu-2),
[Data Crystal: Secret of Mana RAM map](https://datacrystal.tcrf.net/wiki/Secret_of_Mana/RAM_map).
