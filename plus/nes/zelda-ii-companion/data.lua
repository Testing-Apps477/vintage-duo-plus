-- Zelda II: the hand-written knowledge the cartridge doesn't hold in a readable form: place names, what each
-- place gives, what the towns teach, what each palace needs, the RetroAchievements missable checks, and hints.
-- Places point at the cartridge's own location tables (continent + index); squares come from the ROM.
local D = {}

-- ------------------------------------------------------------------ items (side-view item ids)
D.ITEM = {
  [0] = "Candle", "Handy Glove", "Raft", "Boots", "Flute", "Cross", "Hammer", "Magic Key", "Key", nil,
  "P-bag 50", "P-bag 100", "P-bag 200", "P-bag 500", "Magic container", "Heart container", "Blue jar", "Red jar",
  "1-up", "Child", "Trophy", "Water of Life",
}
D.ITEM[0x0A], D.ITEM[0x0B], D.ITEM[0x0C], D.ITEM[0x0D] = "P-bag 50", "P-bag 100", "P-bag 200", "P-bag 500"
D.ITEM[0x0E], D.ITEM[0x0F], D.ITEM[0x10], D.ITEM[0x11] = "Magic container", "Heart container", "Blue jar", "Red jar"
D.ITEM[0x12], D.ITEM[0x13], D.ITEM[0x14], D.ITEM[0x15] = "1-up", "Child", "Trophy", "Water of Life"

-- ------------------------------------------------------------------ places on the overworld
-- c: continent (1 west, 2 Death Mountain / Maze Island, 3 east), i: location index in that continent's table.
-- kind: palace, town, cave, heart, magic, bag, oneup, quest, portal. map/page: the side view holding the item
-- (its presence bit), when it isn't the location's own area.
-- need: extra gear the place itself needs once you stand at it (spells inside a cave and so on).
D.PLACES = {
  -- West Hyrule
  { c = 1, i = 0, kind = "town", name = "North Castle", note = "Zelda sleeps here. Start and continue point." },
  { c = 1, i = 45, kind = "town", name = "Rauru", town = "rauru" },
  { c = 1, i = 47, kind = "town", name = "Ruto", town = "ruto" },
  { c = 1, i = 48, kind = "town", name = "Saria (south gate)", town = "saria" },
  { c = 1, i = 49, kind = "town", name = "Saria (north gate)", town = "saria" },
  { c = 1, i = 50, kind = "town", name = "Bagu's cabin", town = "bagu", note = "Bagu writes the note that lowers Saria's bridge." },
  { c = 1, i = 51, kind = "town", name = "Mido", town = "mido" },
  { c = 1, i = 44, kind = "town", name = "King's Tomb", note = "The tomb in the graveyard south of Saria. Nothing to take, but the area around is full of ghosts." },
  { c = 1, i = 52, kind = "palace", palace = 1, name = "Parapa Palace" },
  { c = 1, i = 53, kind = "palace", palace = 2, name = "Midoro Palace" },
  { c = 1, i = 54, kind = "palace", palace = 3, name = "Island Palace" },
  { c = 1, i = 1, kind = "quest", item = 0x14, name = "Trophy cave", note = "A goblin stole Ruto's trophy: it's at the back of this cave." },
  { c = 1, i = 15, kind = "quest", item = 0x15, map = 15, page = 3, name = "Water of Life cave", note = "Mido's sick child needs it: bring it to the lady in Mido." },
  { c = 1, i = 2, kind = "bag", item = 0x0A, name = "P-bag cave", note = "50 EXP." },
  { c = 1, i = 4, kind = "bag", item = 0x0B, name = "P-bag cave", note = "100 EXP." },
  { c = 1, i = 14, kind = "bag", item = 0x0C, map = 13, page = 1, name = "P-bag cave", note = "200 EXP, in the room past the first." },
  { c = 1, i = 3, kind = "magic", item = 0x0E, name = "Magic container cave" },
  { c = 1, i = 5, kind = "heart", item = 0x0F, name = "Heart container", note = "Out in the open: walk onto the square." },
  { c = 1, i = 16, kind = "heart", item = 0x0F, map = 17, page = 1, name = "Heart container cave", note = "Through the first room to the second." },
  { c = 1, i = 8, kind = "oneup", item = 0x12, name = "1-up" },
  { c = 1, i = 32, kind = "oneup", item = 0x12, page = 2, name = "1-up", note = "In the forest by the swamp." },
  { c = 1, i = 10, kind = "cave", pair = 11, name = "Cave passage" },
  { c = 1, i = 11, kind = "cave", pair = 10, name = "Cave passage" },
  { c = 1, i = 12, kind = "cave", pair = 13, name = "Jump cave", need = { "jumpOrFairy" }, note = "A pit too wide to cross without the Jump or Fairy spell." },
  { c = 1, i = 13, kind = "cave", pair = 12, name = "Jump cave", need = { "jumpOrFairy" } },
  { c = 1, i = 17, kind = "cave", pair = 18, name = "Pit to the southeast", need = { "fairy" }, note = "Only the Fairy spell gets you across." },
  { c = 1, i = 18, kind = "cave", pair = 17, name = "Pit to the southeast", need = { "fairy" } },
  { c = 1, i = 42, kind = "portal", to = { 2, 42 }, name = "Cave to Death Mountain" },
  { c = 1, i = 43, kind = "portal", to = { 2, 43 }, name = "Cave to Death Mountain" },
  { c = 1, i = 41, kind = "portal", to = { 3, 41 }, need = { "raft" }, name = "Raft dock", note = "With the raft, sail to East Hyrule." },
  -- Death Mountain (left) and Maze Island (right)
  { c = 2, i = 42, kind = "portal", to = { 1, 42 }, name = "Cave to West Hyrule" },
  { c = 2, i = 43, kind = "portal", to = { 1, 43 }, name = "Cave to West Hyrule" },
  { c = 2, i = 28, kind = "quest", item = 0x06, name = "Hammer cave", note = "Spectacle Rock: the Hammer breaks boulders and cuts forests." },
  { c = 2, i = 56, kind = "magic", item = 0x0E, name = "Magic container" },
  { c = 2, i = 52, kind = "palace", palace = 4, name = "Maze Island Palace" },
  { c = 2, i = 55, kind = "quest", item = 0x13, name = "Lost child", note = "Darunia's kidnapped child: bring it back to Darunia." },
  { c = 2, i = 39, kind = "magic", item = 0x0E, name = "Magic container" },
  { c = 2, i = 40, kind = "portal", to = { 3, 40 }, name = "Bridge to East Hyrule" },
  -- East Hyrule
  { c = 3, i = 41, kind = "portal", to = { 1, 41 }, need = { "raft" }, name = "Raft dock", note = "Sails back to West Hyrule." },
  { c = 3, i = 40, kind = "portal", to = { 2, 40 }, name = "Bridge to Maze Island" },
  { c = 3, i = 45, kind = "town", name = "Nabooru", town = "nabooru" },
  { c = 3, i = 47, kind = "town", name = "Darunia", town = "darunia" },
  { c = 3, i = 49, kind = "town", name = "New Kasuto", town = "newkasuto", hidden = "hammer",
    note = "Hidden in the forest: cut the forest square with the Hammer." },
  { c = 3, i = 51, kind = "town", name = "Old Kasuto", town = "oldkasuto" },
  { c = 3, i = 52, kind = "palace", palace = 5, name = "Palace on the Sea" },
  { c = 3, i = 53, kind = "palace", palace = 6, name = "Three-Eye Rock Palace", hidden = "flute",
    note = "Hidden: play the Flute among the rocks to raise it." },
  { c = 3, i = 54, kind = "palace", palace = 7, name = "Great Palace" },
  { c = 3, i = 0, kind = "bag", item = 0x0C, name = "P-bag", note = "200 EXP." },
  { c = 3, i = 1, kind = "bag", item = 0x0D, name = "P-bag", note = "500 EXP." },
  { c = 3, i = 13, kind = "bag", item = 0x0D, map = 10, page = 3, name = "P-bag cave", note = "500 EXP." },
  { c = 3, i = 14, kind = "bag", item = 0x0D, map = 12, page = 3, name = "P-bag cave", note = "500 EXP." },
  { c = 3, i = 23, kind = "bag", item = 0x0D, name = "P-bag", note = "500 EXP." },
  { c = 3, i = 28, kind = "bag", item = 0x0D, name = "P-bag", note = "500 EXP in the swamp." },
  { c = 3, i = 10, kind = "heart", item = 0x0F, name = "Heart container", note = "On the sea: walk there on the water with the Boots." },
  { c = 3, i = 26, kind = "heart", item = 0x0F, need = { "jump" }, name = "Heart container", note = "In the desert, up on a ledge: the Jump spell reaches it." },
  { c = 3, i = 21, kind = "oneup", item = 0x12, page = 2, need = { "fairy" }, name = "1-up", note = "Behind a wall the Fairy spell flies over." },
  { c = 3, i = 25, kind = "oneup", item = 0x12, page = 2, name = "1-up" },
  { c = 3, i = 11, kind = "cave", pair = 12, name = "Cave passage" },
  { c = 3, i = 12, kind = "cave", pair = 11, name = "Cave passage" },
  { c = 3, i = 15, kind = "cave", pair = 16, name = "Cave passage" },
  { c = 3, i = 16, kind = "cave", pair = 15, name = "Cave passage" },
  { c = 3, i = 17, kind = "cave", pair = 18, name = "Cave passage" },
  { c = 3, i = 18, kind = "cave", pair = 17, name = "Cave passage" },
  { c = 3, i = 19, kind = "cave", pair = 20, name = "Cave passage" },
  { c = 3, i = 20, kind = "cave", pair = 19, name = "Cave passage" },
}
-- Death Mountain's cave maze: pairs of mouths, and two caves with four mouths each.
for k = 0, 26, 2 do
  D.PLACES[#D.PLACES + 1] = { c = 2, i = k, kind = "cave", pair = k + 1, name = "Cave passage" }
  D.PLACES[#D.PLACES + 1] = { c = 2, i = k + 1, kind = "cave", pair = k, name = "Cave passage" }
end
for _, grp in ipairs({ { 29, 30, 31, 32 }, { 33, 34, 35, 36 } }) do
  for _, i in ipairs(grp) do D.PLACES[#D.PLACES + 1] = { c = 2, i = i, kind = "cave", group = grp, name = "Four-way cave" } end
end
-- Hidden places: where they show up once revealed, and where to stand to reveal them.
D.HIDDEN = {
  flute = { c = 3, i = 53, row = 72, col = 45, spot = { 70, 45 } },
  hammer = { c = 3, i = 49, row = 51, col = 61, spot = { 51, 61 } },
}
D.START = { c = 1, row = 22, col = 23 }   -- North Castle

-- ------------------------------------------------------------------ towns
-- spell: index 0-7 ($077B + n). mc: magic containers the wizard wants. want: the quest item he asks for.
D.TOWNS = {
  { id = "rauru", name = "Rauru", c = 1, i = 45, spell = 0, mc = 1, want = nil,
    how = "Talk to the lady at the wizard's door; she lets you in." },
  { id = "ruto", name = "Ruto", c = 1, i = 47, spell = 1, mc = 2, want = "trophy",
    how = "Bring back the Trophy (a cave in the north) and the wizard teaches Jump." },
  { id = "saria", name = "Saria", c = 1, i = 49, spell = 2, mc = 3, want = "mirror",
    how = "The Mirror is under a table in a house in Saria. Bring it to the lady who lost it for the Life spell." },
  { id = "mido", name = "Mido", c = 1, i = 51, spell = 3, mc = 4, want = "medicine",
    how = "Bring the Water of Life to the lady in Mido for the Fairy spell. Down Thrust: the knight in the church; reach the door high on the right with Jump or Fairy.",
    tech = "down" },
  { id = "nabooru", name = "Nabooru", c = 3, i = 45, spell = 4, mc = 5, want = "water",
    how = "Fill the lady's bucket at the town fountain (talk to her, then walk to the fountain) for the Fire spell." },
  { id = "darunia", name = "Darunia", c = 3, i = 47, spell = 5, mc = 6, want = "child",
    how = "Bring back the child from Maze Island for Reflect. Up Thrust: jump across the rooftops (Jump or Fairy) to the knight's house.",
    tech = "up" },
  { id = "newkasuto", name = "New Kasuto", c = 3, i = 49, spell = 6, mc = 7, want = nil,
    how = "Hidden: cut the forest square with the Hammer. With 7 magic containers the lady opens the door to the Spell spell; cast it at the wall of the house at the edge of town for the Magic Key. A magic container waits in the basement under the house." },
  { id = "oldkasuto", name = "Old Kasuto", c = 3, i = 51, spell = 7, mc = 8, want = nil,
    how = "With all 8 magic containers the wizard in the ghost town teaches Thunder: the only way to hurt Thunderbird." },
  { id = "bagu", name = "Bagu's cabin", c = 1, i = 50, how = "Talk to Bagu for the note that makes Saria's guard lower the bridge." },
}
D.SPELLS = {
  { name = "Shield", short = "SHLD", town = "Rauru", what = "Halves damage." },
  { name = "Jump", short = "JUMP", town = "Ruto", what = "Jumps twice as high." },
  { name = "Life", short = "LIFE", town = "Saria", what = "Refills 3 life bars." },
  { name = "Fairy", short = "FAIRY", town = "Mido", what = "Fly. Fits through keyholes." },
  { name = "Fire", short = "FIRE", town = "Nabooru", what = "The sword shoots fire." },
  { name = "Reflect", short = "RFLCT", town = "Darunia", what = "Shield bounces magic back." },
  { name = "Spell", short = "SPELL", town = "New Kasuto", what = "Turns enemies into Bots. Reveals the Magic Key." },
  { name = "Thunder", short = "THNDR", town = "Old Kasuto", what = "Hits everything. Needed for Thunderbird." },
}

-- ------------------------------------------------------------------ palaces
-- needIn: gear to get into the palace beyond reaching it on the map. inside: gear the way to the boss needs.
-- boss: { name, needs }. rooms: per room, what that room needs (from the Z2 randomizer's vanilla room list).
D.PALACES = {
  { n = 1, name = "Parapa Palace", id = 8, c = 1, i = 52, item = "Candle", itemRoom = 8, bossRoom = 13,
    boss = "Horsehead", bossNeeds = {}, inside = {},
    tips = "Small and kind: the Candle lights the dark caves. The lava bridge P-bag is Hit and Run." },
  { n = 2, name = "Midoro Palace", id = 10, c = 1, i = 53, item = "Handy Glove", itemRoom = 20, bossRoom = 34,
    boss = "Helmethead", bossNeeds = {}, inside = { "glove" },
    tips = "The Handy Glove breaks blocks: you need it for the rooms past it. Helmethead's head flies off; hit the head." },
  { n = 3, name = "Island Palace", id = 18, c = 1, i = 54, item = "Raft", itemRoom = 11, bossRoom = 14,
    boss = "Rebonack", bossNeeds = {}, inside = { "glove", "down" },
    tips = "The Raft sails to East Hyrule from the dock. Knock Rebonack off his horse, then fight him on foot." },
  { n = 4, name = "Maze Island Palace", id = 20, c = 2, i = 52, item = "Boots", itemRoom = 31, bossRoom = 28,
    boss = "Carock", bossNeeds = { "reflect" }, inside = { "fairy" },
    tips = "The Boots walk on water. Carock's magic only bounces back with the Reflect spell: crouch-stab otherwise." },
  { n = 5, name = "Palace on the Sea", id = 22, c = 3, i = 52, item = "Flute", itemRoom = 61, bossRoom = 41,
    boss = "Gooma", bossNeeds = {}, inside = { "fairy" },
    tips = "The Flute scares off the river devil and raises Three-Eye Rock Palace. The lava bridge P-bag is Quick Scoop." },
  { n = 6, name = "Three-Eye Rock Palace", id = 24, c = 3, i = 53, item = "Cross", itemRoom = 44, bossRoom = 58,
    boss = "Barba", bossNeeds = {}, inside = { "glove", "fairy" },
    tips = "The Cross shows the invisible enemies of the Valley of Death. Barba rises from the lava: hit his head as he comes up." },
  { n = 7, name = "Great Palace", id = 12, c = 3, i = 54, item = nil, bossRoom = 53, darkRoom = 54,
    boss = "Thunderbird", bossNeeds = { "thunder" }, inside = { "glove", "fairy", "down", "up" },
    tips = "Opens once all six crystals are placed. Cast Thunder before you touch Thunderbird. Dark Link waits past him: crouch in the left corner and stab." },
}
-- Rooms that need gear (vanilla): palace -> room -> needs (any of the lists).
D.ROOM_NEEDS = {
  [2] = { [26] = { "glove" }, [32] = { "jumpOrFairy" } },
  [3] = { [10] = { "glove" }, [13] = { "glove", "thrust" } },
  [4] = { [24] = { "fairy" } },
  [5] = { [37] = { "fairy" } },
  [6] = { [43] = { "glove" }, [47] = { "glove" }, [49] = { "glove" }, [51] = { "fairy" }, [57] = { "fairy" } },
  [7] = { [9] = { "glove" }, [10] = { "glove" }, [11] = { "glove" }, [12] = { "glove" }, [13] = { "glove", "down", "up" },
          [15] = { "fairy" }, [25] = { "glove" }, [27] = { "glove" }, [32] = { "glove", "down", "up" }, [35] = { "glove" },
          [41] = { "glove", "up" }, [43] = { "glove" }, [44] = { "fairy" }, [45] = { "glove" } },
}
-- Rooms with something worth a line on their own.
D.ROOM_NOTES = {
  [1] = { [9] = "Crumbling lava bridge with a P-bag: Hit and Run" },
  [2] = { [32] = "Crumbling lava bridge with a P-bag: Daring Grab" },
  [5] = { [38] = "Crumbling lava bridge with a P-bag: Quick Scoop" },
  [6] = { [44] = "A Rebonack guards the Cross", [53] = "A Rebonack rides through here" },
}

D.NEED_TEXT = {
  raft = "Raft", boots = "Boots", flute = "Flute", hammer = "Hammer", glove = "Handy Glove", candle = "Candle",
  jump = "Jump", fairy = "Fairy", jumpOrFairy = "Jump or Fairy", note = "Bagu's note", fairyOrNote = "Fairy or Bagu's note",
  reflect = "Reflect", thunder = "Thunder", down = "Down Thrust", up = "Up Thrust", thrust = "Down or Up Thrust",
  crystals = "all 6 crystals placed", magickey = "Magic Key",
  trophy = "Trophy", mirror = "Mirror", medicine = "Water of Life", water = "Water", child = "Child",
}

-- ------------------------------------------------------------------ RetroAchievements (set 1453): missables
-- Presence bits ($06xx, bit): set = still there. From the set's own checks.
D.KEYS = { {0x680,0},{0x681,3},{0x681,4},{0x686,2},{0x688,1},{0x68b,3},{0x68e,4},{0x68f,4},{0x691,6},{0x692,1},
  {0x694,2},{0x695,1},{0x699,4},{0x69a,7},{0x69b,4},{0x6a2,6},{0x6a3,2},{0x6a3,5},{0x6a5,6},{0x6a7,6},{0x6a8,0},
  {0x6a8,6},{0x6ab,4},{0x6ac,0},{0x6ae,6},{0x6b0,6},{0x6b1,0},{0x6b6,6},{0x6ba,2},{0x6bd,6},{0x6da,2} }
D.BAGS = { {0x606,2},{0x615,1},{0x617,5},{0x645,4},{0x646,4},{0x650,1},{0x653,5},{0x656,5},{0x65f,6},{0x684,2},
  {0x68a,2},{0x690,7},{0x693,5},{0x697,1},{0x697,7},{0x69a,2},{0x69b,7},{0x6a2,5},{0x6a6,0},{0x6a6,5},{0x6a8,5},
  {0x6a9,2},{0x6ad,5},{0x6b2,1},{0x6b3,5},{0x6b5,6},{0x6b6,3},{0x6b7,0},{0x6bd,1},{0x6bb,3} }
D.UPS = { {0x619,2},{0x61c,1},{0x659,1},{0x65c,1},{0x6bb,4},{0x6d4,0} }
-- Boss rooms: the key the boss drops (its bit clears once the boss is beaten and the key taken).
D.BOSSES = {
  { name = "Horsehead", palace = 1, id = 8, room = 13, bit = { 0x686, 2 }, ach = "Bested Horsehead" },
  { name = "Helmethead", palace = 2, id = 10, room = 34, bit = { 0x691, 6 }, ach = "Bested Helmethead" },
  { name = "Rebonack", palace = 3, id = 18, room = 14, bit = { 0x6a7, 6 }, ach = "Bested Rebonack" },
  { name = "Carock", palace = 4, id = 20, room = 28, bit = { 0x6ae, 6 }, ach = "Bested Carock" },
  { name = "Gooma", palace = 5, id = 22, room = 41, bit = { 0x694, 2 }, ach = "Bested Gooma" },
  { name = "Barba", palace = 6, id = 24, room = 58, bit = { 0x6bd, 6 }, ach = "Bested Barba" },
  { name = "Thunderbird", palace = 7, id = 12, room = 53, bit = { 0x6da, 2 }, ach = "Bested Thunderbird" },
  { name = "Dark Link", palace = 7, id = 12, room = 54, ach = "Bested Yourself" },
}
D.REBONACKS = { { 18, 14, 0x6a7, 6 }, { 24, 44, 0x6b6, 6 }, { 24, 53, 0x6ba, 2 } }
-- The three crumbling lava bridges: palace id, room, bag bit.
D.BRIDGES = {
  hitrun = { id = 8, palace = 1, room = 9, bit = { 0x684, 2 } },
  daring = { id = 10, palace = 2, room = 32, bit = { 0x690, 7 } },
  scoop = { id = 22, palace = 5, room = 38, bit = { 0x693, 5 } },
}

-- Rows of the MISSABLE page. typed = the set marks it missable; the others can still be lost for good.
D.ACH = {
  { id = "keys", title = "Key Collector", typed = true, pts = 25, what = "Collect all 31 small keys.",
    hint = "A placed crystal turns its palace to stone, keys and all. Before you touch a statue, sweep the palace: the MAP's PALACE view marks every key left. Boss keys count too: pick up the key the boss drops." },
  { id = "bags", title = "P-Bag Scavenger", typed = true, pts = 25, what = "Collect all 30 P-bags.",
    hint = "Nine are out in Hyrule and never go away. The other 21 are in palaces: take them before placing the crystal." },
  { id = "ups", title = "Six-Up!", typed = true, pts = 10, what = "Collect all 6 1-ups.",
    hint = "Four are in Hyrule. One is in Three-Eye Rock Palace (take it before its crystal) and one in the Great Palace." },
  { id = "snazzy", title = "Snazzy", typed = true, pts = 1, what = "Pick up a 1-up with the Shield spell on.",
    hint = "Cast Shield (Rauru's spell) right before you touch any 1-up. Once all six are taken it's gone." },
  { id = "hitrun", title = "Hit and Run", typed = true, pts = 2, what = "Parapa Palace's lava-bridge P-bag, without falling or Fairy.",
    hint = "The bridge crumbles under you: keep running, grab the bag, don't stop. Falling in only costs a life, and the bag waits: try again. Don't cast Fairy in that room." },
  { id = "daring", title = "Daring Grab", typed = true, pts = 5, what = "Midoro Palace's lava-bridge P-bag, without falling or Fairy.",
    hint = "Same as Parapa: run across without stopping. If you fall, the bag is still there next time. No Fairy." },
  { id = "scoop", title = "Quick Scoop", typed = true, pts = 2, what = "Palace on the Sea's lava-bridge P-bag, without falling or Fairy.",
    hint = "Same trick, longer bridge. Jump spell helps clear the gap. No Fairy." },
  { id = "noevil", title = "Fear No Evil", typed = true, pts = 25, what = "Reach the Great Palace without the Candle or the Cross, first quest.",
    hint = "Both are optional. Skip the Candle (Parapa Palace, room 8) and the Cross (Three-Eye Rock Palace, room 44): dark caves are just dark, and the Valley of Death's invisible enemies can still be fought." },
  { id = "frog", title = "Ate Your Frog", typed = false, pts = 25, what = "Place Three-Eye Rock Palace's crystal first, first quest.",
    hint = "You can beat bosses and take every item without touching a statue. Keep all six crystals until Three-Eye Rock Palace, place that one first, then go back to the others." },
  { id = "harder", title = "Work Harder, Not Smarter", typed = false, pts = 25, what = "Finish without Shield, Life, Fire or Spell.",
    hint = "Just don't learn them: say no by walking past those wizards. The Magic Key is optional." },
  { id = "master", title = "Adventure Master", typed = false, pts = 50, what = "Finish without continuing.",
    hint = "A game over that you continue from ends it. Save often at palaces, and Life is your friend (it's allowed here)." },
  { id = "thrust", title = "Death Not From Above", typed = false, pts = 25, what = "Beat a Rebonack before learning Down Thrust.",
    hint = "Rebonacks: the boss of Island Palace and two in Three-Eye Rock Palace. Don't visit Mido's church knight until one is beaten." },
}
for _, b in ipairs(D.BOSSES) do
  D.ACH[#D.ACH + 1] = { id = "boss" .. b.room .. "_" .. b.palace, boss = b, title = b.ach, typed = false, pts = 25,
    what = "Beat " .. b.name .. " without being hurt.",
    hint = "A hit only spoils this try: leave the room and the fight starts over. Each boss is fought for real once." }
end

-- ------------------------------------------------------------------ hints (place-tied ones point at a place or room)
D.HINTS = {
  { group = "QUEST ITEMS", rows = {
    { id = "trophy", name = "Trophy", place = { 1, 1 }, text = "At the back of a cave in the north. Bring it to the man in Ruto for the Jump spell.", got = "trophy" },
    { id = "mirror", name = "Mirror", text = "In Saria: it lies under the table in one of the houses. Bring it to the lady who asks for it and her wizard teaches Life.", got = "mirror", place = { 1, 49 } },
    { id = "medicine", name = "Water of Life", place = { 1, 15 }, text = "At the back of a cave on the west coast. Bring it to the lady in Mido for Fairy.", got = "medicine" },
    { id = "note", name = "Bagu's note", place = { 1, 50 }, text = "Bagu lives alone in the forest. His note gets Saria's bridge lowered.", got = "note" },
    { id = "hammer", name = "Hammer", place = { 2, 28 }, text = "Deep in Death Mountain. Breaks boulders and cuts forest squares.", got = "hammer" },
    { id = "child", name = "Child", place = { 2, 55 }, text = "On Maze Island, past the bridge from East Hyrule. Bring it back to Darunia for Reflect.", got = "child" },
    { id = "water", name = "Water for Nabooru", place = { 3, 45 }, text = "Talk to the lady by the fountain in Nabooru, then fill her bucket at the fountain.", got = "water" },
    { id = "magickey", name = "Magic Key", place = { 3, 49 }, text = "In New Kasuto: cast Spell at the wall of the last house to reveal the man with the key. It opens every locked door.", got = "magickey" },
  } },
  { group = "PALACE ITEMS", rows = {
    { id = "p1", name = "Candle", palace = 1, room = 8, text = "Parapa Palace. Lights the dark caves.", got = "candle" },
    { id = "p2", name = "Handy Glove", palace = 2, room = 20, text = "Midoro Palace. Breaks blocks.", got = "glove" },
    { id = "p3", name = "Raft", palace = 3, room = 11, text = "Island Palace. Sail from the dock east of Mido.", got = "raft" },
    { id = "p4", name = "Boots", palace = 4, room = 31, text = "Maze Island Palace. Walk on water.", got = "boots" },
    { id = "p5", name = "Flute", palace = 5, room = 61, text = "Palace on the Sea. Clears the river devil, raises the hidden palace.", got = "flute" },
    { id = "p6", name = "Cross", palace = 6, room = 44, text = "Three-Eye Rock Palace. A Rebonack guards it.", got = "cross" },
  } },
  { group = "SECRETS", rows = {
    { id = "hp6", name = "Three-Eye Rock Palace", hidden = "flute", text = "In the far south of East Hyrule, among the rocks: stand on the marked square and play the Flute. The palace rises two squares south.", got = "p6shown" },
    { id = "hnk", name = "New Kasuto", hidden = "hammer", text = "A forest square on the east coast, south of the Palace on the Sea: the Hammer cuts it down and the town appears.", got = "nkshown" },
    { id = "saria", name = "Saria's bridge", place = { 1, 49 }, text = "The guard won't lower it without Bagu's note. With Fairy you can fly through the keyhole instead." },
    { id = "downthrust", name = "Down Thrust", place = { 1, 51 }, text = "Mido's church: the door is up on the right. Use Jump or Fairy to reach it.", got = "down" },
    { id = "upthrust", name = "Up Thrust", place = { 3, 47 }, text = "Darunia: jump the rooftops with Jump or Fairy to the knight's house.", got = "up" },
    { id = "nkmagic", name = "New Kasuto basement", place = { 3, 49 }, text = "With 7 magic containers the lady in the first house lets you into the basement: a magic container." },
    { id = "lifeups", name = "Level ups", text = "EXP raises Attack, Magic or Life: you choose. Placing a crystal also gives a free level." },
  } },
}

return D
