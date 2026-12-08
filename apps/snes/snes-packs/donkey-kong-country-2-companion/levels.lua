-- Donkey Kong Country 2 levels by world, with the level ids the game's progress flags use.
-- From the Archipelago DKC2 world (TheLX5/Archipelago, worlds/dkc2/Levels.py): a level's bit in each
-- flag table is byte (id >> 3), bit (id & 7). `clearInBonus` marks a level whose clear is kept in the
-- bonus table instead (Stronghold Showdown). Boss levels have no DK coin or bonus barrels.
return {
  { name = "Gangplank Galleon", levels = {
    { name = "Pirate Panic", clear = 0x03, coin = 0x03, bonus = { 0x6F, 0x70 } },
    { name = "Mainbrace Mayhem", clear = 0x0C, coin = 0x0C, bonus = { 0x78, 0x79, 0x7D } },
    { name = "Gangplank Galley", clear = 0x04, coin = 0x04, bonus = { 0xA8, 0x71 } },
    { name = "Lockjaw's Locker", clear = 0x15, coin = 0x15, bonus = { 0x81 } },
    { name = "Topsail Trouble", clear = 0x0B, coin = 0x0B, bonus = { 0x7B, 0x7C } },
    { name = "Krow's Nest", clear = 0x09, boss = true },
  } },
  { name = "Crocodile Cauldron", levels = {
    { name = "Hot-Head Hop", clear = 0x07, coin = 0x07, bonus = { 0x75, 0x1C, 0x74 } },
    { name = "Kannon's Klaim", clear = 0x25, coin = 0x25, bonus = { 0xAB, 0xAD, 0xAA } },
    { name = "Lava Lagoon", clear = 0x14, coin = 0x14, bonus = { 0x83 } },
    { name = "Red-Hot Ride", clear = 0x08, coin = 0x08, bonus = { 0x76, 0x77 } },
    { name = "Squawks's Shaft", clear = 0x24, coin = 0x24, bonus = { 0xAC, 0xBA, 0xA9 } },
    { name = "Kleever's Kiln", clear = 0x21, boss = true },
  } },
  { name = "Krem Quay", levels = {
    { name = "Barrel Bayou", clear = 0x28, coin = 0x28, bonus = { 0x89, 0x8A } },
    { name = "Glimmer's Galleon", clear = 0x01, coin = 0x01, bonus = { 0x84, 0x82 } },
    { name = "Krockhead Klamber", clear = 0x29, coin = 0x29, bonus = { 0x8B } },
    { name = "Rattle Battle", clear = 0x05, coin = 0x05, bonus = { 0x72, 0x7F, 0x73 } },
    { name = "Slime Climb", clear = 0x0A, coin = 0x0A, bonus = { 0x7A, 0x7E } },
    { name = "Bramble Blast", clear = 0x2D, coin = 0x2D, bonus = { 0xA6, 0xA0 } },
    { name = "Kudgel's Kontest", clear = 0x63, boss = true },
  } },
  { name = "Krazy Kremland", levels = {
    { name = "Hornet Hole", clear = 0x11, coin = 0x11, bonus = { 0xAE, 0xB3, 0xB0 } },
    { name = "Target Terror", clear = 0x0E, coin = 0x0E, bonus = { 0xA1, 0xC1 } },
    { name = "Bramble Scramble", clear = 0x2E, coin = 0x2E, bonus = { 0xA2 } },
    { name = "Rickety Race", clear = 0x0F, coin = 0x0F, bonus = { 0xC3 } },
    { name = "Mudhole Marsh", clear = 0x2C, coin = 0x2C, bonus = { 0x8C, 0x8D } },
    { name = "Rambi Rumble", clear = 0x02, coin = 0x02, bonus = { 0xB4, 0xB2 } },
    { name = "King Zing Sting", clear = 0x60, boss = true },
  } },
  { name = "Gloomy Gulch", levels = {
    { name = "Ghostly Grove", clear = 0x19, coin = 0x19, bonus = { 0x85, 0x88 } },
    { name = "Haunted Hall", clear = 0x10, coin = 0x10, bonus = { 0xBD, 0xC2, 0xC0 } },
    { name = "Gusty Glade", clear = 0x18, coin = 0x18, bonus = { 0x86, 0x87 } },
    { name = "Parrot Chute Panic", clear = 0x13, coin = 0x13, bonus = { 0xB1, 0xAF } },
    { name = "Web Woods", clear = 0x17, coin = 0x17, bonus = { 0xA4, 0xBC } },
    { name = "Kreepy Krow", clear = 0x0D, boss = true },
  } },
  { name = "K. Rool's Keep", levels = {
    { name = "Arctic Abyss", clear = 0x6C, coin = 0x6C, bonus = { 0x93, 0x95 } },
    { name = "Windy Well", clear = 0x23, coin = 0x23, bonus = { 0xBB, 0xA3 } },
    { name = "Castle Crush", clear = 0x62, coin = 0x62, bonus = { 0xB7, 0xB8 } },
    { name = "Clapper's Cavern", clear = 0x8F, coin = 0x8F, bonus = { 0x91, 0x92 } },
    { name = "Chain Link Chamber", clear = 0x6D, coin = 0x6D, bonus = { 0xB5, 0xB6 } },
    { name = "Toxic Tower", clear = 0x6E, coin = 0x6E, bonus = { 0xA5 } },
    { name = "Stronghold Showdown", clear = 0xB9, clearInBonus = true },
  } },
  { name = "The Flying Krock", levels = {
    { name = "Screech's Sprint", clear = 0x2F, coin = 0x2F, bonus = { 0xA7 } },
  } },
  { name = "Lost World", levels = {
    { name = "Jungle Jinx", clear = 0x99, coin = 0x99 },
    { name = "Black Ice Battle", clear = 0x96, coin = 0x96 },
    { name = "Klobber Karnage", clear = 0x80, coin = 0x80 },
    { name = "Fiery Furnace", clear = 0x16, coin = 0x16 },
    { name = "Animal Antics", clear = 0x9A, coin = 0x9A },
  } },
}
