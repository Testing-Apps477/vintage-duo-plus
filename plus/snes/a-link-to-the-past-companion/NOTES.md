# A Link to the Past companion: notes

The Legend of Zelda: A Link to the Past (SNES, USA, CRC32 777AAC2F).

## Pages
- **MAP** (main screen: the pack returns here after 20 seconds without a tap). Both world maps on top; the Dark
  World stays veiled until you get there. Below: the screen you're on with secrets circled in red (dashed white for
  open spots), and its card. Tap a marker to pin it, tap it again or CLEAR to follow Link. DUNGEON shows the
  game-style dungeon map: floors on the left (Link's head on your floor, a skull on the boss floor, a dot where
  chests are left), the floor's rooms laid out by room number, a room card with its chests.
- **COMPASS**: bombs, arrows and magic (red when low) with the nearest shop; CAN DO NOW (only places your gear
  truly reaches, nearest first) and LEVELS (every dungeon: beaten, ready, or what's missing to get in and for the boss).
- **ITEMS**: the game's item window. Tap an item to put it on Y. Pendants or crystals, equipment, the DO window.
- **QUEST**: current objective, the 15 main steps (Dark World steps stay hidden until you get there), and the
  missable achievements from the RetroAchievements set (only the missable ones, with OPEN / AT RISK / LOST).
- **HINTS**: key items, upgrades and bottles, hidden until tapped, with SHOW ON MAP and GOT IT.
- Hotbar (bottom right): tap swaps Y between two items, hold to pick them.

The scenery follows Link: Hyrule's grass in the Light World, the Dark World's olive grass, castle stone indoors.

## Memory
Reads WRAM bank $7E only. Save block $7EF000 (items F340-F35F, rupees F360, hearts F36C/D, magic F36E, keys F36F
and F37C+dungeon, pendants F374, crystals F37A, progress F3C5, room flags F000+room*2, overworld flags F280+area,
NPC flags F410, map/compass/big key F364-F369). Live: mode $10, indoors $1B, area $8A, Link $20/$22, room $A0,
floor $A4, dungeon $040C. Sources: zelda3 (snesrev), Archipelago's ALttP client, ALttP Door Randomizer room tables.

## Writes
Equipping writes $7E0202 (the menu's item slot) and $7E0303 (the item Link uses), the pair the game itself sets when
its menu closes (zelda3 Hud_UpdateEquippedItem). Only while playing (modes 07, 09, 0B). The HUD's item box redraws
the next time the game redraws the HUD.

## Art
All map and scenery art is the pack's own drawing (art/ui.py); SNES packs can't read the ROM.
Regenerate: `python3 art/data.py && python3 art/ui.py && python3 art/layout.py`.
