-- The quest, songs, hints and missable achievements, in the pack's own words.
local T = {}

-- ---- the main quest: id, step, the map pin it opens, how to do it. main.lua's DONE table says when each is done.
T.quest = {
  { id = "sword", name = "Find a sword and shield", sub = "Kokiri Forest", go = "sword", how = "The sword is behind the crawl hole on the training hill. The shop sells the Deku Shield for 40 rupees." },
  { id = "emerald", name = "Break the Deku Tree's curse", sub = "Level 1", go = "deku", how = "Show Mido your sword and shield, then follow the path east. Shoot Queen Gohma's eye when it turns red." },
  { id = "letter", name = "Meet Princess Zelda", sub = "Hyrule Castle", go = "letter", how = "Take Malon's egg to Talon in the morning, push the crates to the drain and sneak past the garden guards." },
  { id = "saria", name = "Learn Saria's Song", sub = "Sacred Forest Meadow", go = "forest", how = "In the Lost Woods follow the way the music is loudest, then cross the maze to Saria." },
  { id = "ruby", name = "Help the Gorons", sub = "Level 2", go = "dc", how = "Cheer up Darunia with Saria's Song, then use his bracelet on the bomb flower above the cavern." },
  { id = "sapphire", name = "Rescue Princess Ruto", sub = "Level 3", go = "jabu", how = "Show King Zora the letter from the lake, then give Lord Jabu-Jabu a fish from a bottle." },
  { id = "oot", name = "Open the Door of Time", sub = "Castle Town", go = "", area = "mk", how = "Go to the drawbridge, pick up the Ocarina of Time from the moat and play the Song of Time in the Temple of Time." },
  { id = "hook", name = "Get the Hookshot", sub = "Graveyard", go = "hookshot", how = "As an adult pull back Dampe's grave in Kakariko's graveyard and race his ghost." },
  { id = "forest", name = "Free the Forest Temple", sub = "Level 4", go = "forest", how = "Climb out of the meadow with the Hookshot. Phantom Ganon jumps out of the real painting." },
  { id = "fire", name = "Save the Gorons in the Fire Temple", sub = "Level 5", go = "fire", how = "Stop the rolling Goron with a bomb and talk to him, then go through Darunia's room to the crater." },
  { id = "iron", name = "Find the Iron Boots", sub = "Ice Cavern", go = "ice", how = "In frozen Zora's Fountain. Bottle some blue fire there to thaw King Zora for his tunic." },
  { id = "water", name = "Calm the Water Temple", sub = "Level 6", go = "water", how = "Sink to the lake bed with the Iron Boots and hookshot the gate. Zelda's Lullaby changes the water level." },
  { id = "nocturne", name = "Learn the Nocturne of Shadow", sub = "Kakariko Village", go = "", area = "kak", how = "With the Forest, Fire and Water medallions, walk into Kakariko as an adult." },
  { id = "lens", name = "Get the Lens of Truth", sub = "Bottom of the Well", go = "well", how = "As a child play the Song of Storms in the windmill, then go down the empty well." },
  { id = "shadow", name = "Seal the evil in the Shadow Temple", sub = "Level 7", go = "shadow", how = "Warp in with the Nocturne and light every torch at once with Din's Fire." },
  { id = "silver", name = "Get the Silver Gauntlets", sub = "Spirit Temple, as a child", go = "spirit", how = "Cross the wasteland once to learn the Requiem, then come back as a child for the left half." },
  { id = "spirit", name = "Beat Twinrova", sub = "Level 8", go = "spirit", how = "As an adult take the right half for the Mirror Shield and throw their magic back." },
  { id = "light", name = "Take the Light Arrows", sub = "Temple of Time", go = "", area = "mk", how = "With the Shadow and Spirit medallions, go back to the Temple of Time as an adult." },
  { id = "ganon", name = "Storm Ganon's Castle", sub = "The last level", go = "ganon", how = "Break the six barriers, climb the tower and throw Ganondorf's light back at him." },
}

-- ---- songs, in the game's order of quest bits (6 to 17): notes, what it does
T.songs = {
  { bit = 12, name = "Zelda's Lullaby", notes = "LURLUR", what = "Opens royal places", get = "From Impa in the castle courtyard" },
  { bit = 13, name = "Epona's Song", notes = "ULRULR", what = "Calls Epona", get = "From Malon at the ranch, as a child" },
  { bit = 14, name = "Saria's Song", notes = "DRLDRL", what = "Talk to Saria, cheer up Darunia", get = "From Saria in the Sacred Forest Meadow" },
  { bit = 15, name = "Sun's Song", notes = "RDURDU", what = "Day to night, freezes Redeads", get = "In the Royal Family's Tomb" },
  { bit = 16, name = "Song of Time", notes = "RADRAD", what = "Moves blue blocks", get = "When you pick up the Ocarina of Time" },
  { bit = 17, name = "Song of Storms", notes = "ADUADU", what = "Opens hidden grottos", get = "In the windmill, as an adult" },
  { bit = 6, name = "Minuet of Forest", notes = "AULRLR", what = "Warps to the meadow", get = "From Sheik in the meadow, as an adult" },
  { bit = 7, name = "Bolero of Fire", notes = "DADARDRD", what = "Warps to the crater", get = "From Sheik in the crater" },
  { bit = 8, name = "Serenade of Water", notes = "ADRRL", what = "Warps to the lake", get = "From Sheik in the Ice Cavern" },
  { bit = 11, name = "Nocturne of Shadow", notes = "LRRALRD", what = "Warps to the graveyard", get = "From Sheik in Kakariko, after three temples" },
  { bit = 9, name = "Requiem of Spirit", notes = "ADARDA", what = "Warps to the desert", get = "From Sheik at the Desert Colossus" },
  { bit = 10, name = "Prelude of Light", notes = "URURLU", what = "Warps to the Temple of Time", get = "From Sheik in the temple, after the Forest Temple" },
}

-- ---- hints: groups of { key, title, text, map pin }. main.lua's GOT table says when each is taken.
T.hints = {
  { title = "Getting stronger", rows = {
    { key = "magic", name = "Magic meter", text = "The Great Fairy at the top of Death Mountain gives it. Bomb the wall beside the crater's entrance and play Zelda's Lullaby.", where = "magic" },
    { key = "str1", name = "Goron's Bracelet", text = "Play Zelda's Lullaby at Darunia's door, then Saria's Song for him.", where = "bracelet" },
    { key = "magic2", name = "Double magic", text = "Another Great Fairy hides in the crater, near the upper entrance. Smash the rocks with the hammer.", where = "magic2" },
    { key = "defense", name = "Half damage", text = "Lift the dark pillar outside Ganon's Castle with the Golden Gauntlets.", where = "defense" },
    { key = "bigsword", name = "Biggoron's Sword", text = "$trade", where = "bigsword" },
  } },
  { title = "Bottles", rows = {
    { key = "bottle_anju", name = "The cucco lady", text = "Put her seven cuccos back in the pen in Kakariko. One is behind the crates, one up on a ledge you glide to.", where = "bottle_anju" },
    { key = "bottle_llr", name = "Talon's cuccos", text = "Wake Talon at the castle first. Then find his three special cuccos in the ranch house.", where = "bottle_llr" },
    { key = "bottle_ruto", name = "Bottle in the lake", text = "It shines on the lake bed. The Silver Scale lets you dive that deep.", where = "bottle_ruto" },
    { key = "bigpoe", name = "Ten big Poes", text = "Shoot them from Epona's back in the Field, bottle them and sell them by the ruined market's gate.", where = "bigpoe" },
  } },
  { title = "Gear for the temples", rows = {
    { key = "hookshot", name = "Hookshot", text = "Dampe's ghost has it. His grave is the one near the graveyard's gate.", where = "hookshot" },
    { key = "gtunic", name = "Goron Tunic", text = "Free from the rolling Goron, or 200 rupees at the Goron Shop.", where = "gtunic" },
    { key = "ztunic", name = "Zora Tunic", text = "Pour blue fire on King Zora. The Zora Shop also sells it for 300 rupees.", where = "ztunic" },
    { key = "iron", name = "Iron Boots", text = "In the last chest of the Ice Cavern, behind Zora's Fountain.", where = "ice" },
    { key = "lens", name = "Lens of Truth", text = "Down the well, as a child. Drain it first with the Song of Storms.", where = "well" },
    { key = "firearrow", name = "Fire Arrows", text = "Stand on the island at the lake at dawn, after the Water Temple, and shoot the sun.", where = "firearrow" },
    { key = "icearrow", name = "Ice Arrows", text = "The last chest of the Gerudo Training Ground. You never need them.", where = "gtg" },
    { key = "card", name = "Gerudo's Card", text = "Beat the four guards and free the carpenters. The bow stuns guards from far away.", where = "card" },
  } },
  { title = "Magic spells", rows = {
    { key = "din", name = "Din's Fire", text = "Bomb the boulder near the castle gate as a child.", where = "din" },
    { key = "farore", name = "Farore's Wind", text = "Bomb the pale wall on the far side of Zora's Fountain.", where = "farore" },
    { key = "nayru", name = "Nayru's Love", text = "Bomb the crack in the Colossus' wall, between two palm trees.", where = "nayru" },
  } },
  { title = "Carrying more", rows = {
    { key = "wallet1", name = "Adult's Wallet", text = "Destroy 10 Gold Skulltulas and visit their house in Kakariko.", where = "wallet2" },
    { key = "wallet2", name = "Giant's Wallet", text = "The same house, after 30 Gold Skulltulas.", where = "wallet2" },
    { key = "bombbag2", name = "Bigger bomb bag", text = "As a child stop the big rolling Goron with a bomb.", where = "bombbag2" },
    { key = "scale1", name = "Silver Scale", text = "The Zora's diving game at the top of the waterfall.", where = "scale1" },
    { key = "scale2", name = "Golden Scale", text = "A 15 pound fish as an adult. Try the shade near the log.", where = "scale2" },
  } },
}

-- the grown-up trading game: item, what to do with it
T.trade = {
  [0x2D] = "Pocket Egg: wait for morning to hatch it.", [0x2E] = "Pocket Cucco: wake Talon in Kakariko, then go back to the cucco lady.",
  [0x2F] = "Cojiro: show it to the man sitting in the Lost Woods.", [0x30] = "Odd Mushroom: take it to Granny's shop in Kakariko within 3 minutes.",
  [0x31] = "Odd Potion: back to the man's spot in the Lost Woods. Get the last nut upgrade first!", [0x32] = "Poacher's Saw: to the carpenter by the tent in Gerudo Valley.",
  [0x33] = "Broken Sword: to Biggoron at the top of Death Mountain.", [0x34] = "Prescription: to King Zora.", [0x35] = "Eyeball Frog: to the Lakeside Lab within 3 minutes.",
  [0x36] = "Eye Drops: to Biggoron within 4 minutes.", [0x37] = "Claim Check: wait three days, then see Biggoron.",
}

-- ---- achievements that can be missed. `rule` is worked out in main.lua. `dun`: the level its boss is in. `wear`: a tunic worth wearing.
T.miss = {
  { id = "spider", name = "Spider Net", dun = "deku", text = "Beat Queen Gohma before she goes back up to the ceiling. Keep hitting her while she lies stunned." },
  { id = "bribe", name = "Money Solves Everything", rule = "courtyard", go = "letter", text = "Pay the guard at the castle gate 10 rupees before you ever reach the courtyard." },
  { id = "trouble", name = "Troublemaker", rule = "stones", go = "letter", text = "Annoy a guard inside the castle until he throws you out. Gone after the third Spiritual Stone." },
  { id = "sniper", name = "Sniper Fury", rule = "gallery", go = "gallery_c", text = "Win a prize at the market's Shooting Gallery as a child. To be safe, get it before you open the Door of Time." },
  { id = "bombal", name = "Bombalicious", dun = "dc", text = "Beat King Dodongo before he breathes fire, without bombs from your bag. Use the bomb flowers." },
  { id = "tightrope", name = "Walking on a Tightrope", rule = "maze", go = "ch_gc", text = "Open a chest in Goron City's boulder room by crossing the tightrope, without breaking the rocks to its left. They never come back." },
  { id = "thunder", name = "Rolling Thunder", dun = "jabu", text = "Beat Barinade without being hit. Stay behind the pillars and keep the boomerang going." },
  { id = "face", name = "A Horrible Face", rule = "saw", go = "nuts2", text = "Show the Mask of Truth on the Forest Stage for the last Deku Nut upgrade before you trade for the Poacher's Saw." },
  { id = "breath", name = "Last Breath", rule = "guard", go = "s_chu", text = "After Zelda flees, find the dying guard in Castle Town's back alley before you go into the Temple of Time." },
  { id = "frog", name = "Kiss That Frog", rule = "king", go = "ztunic", wear = "z", text = "Wear a Zora Tunic when you thaw King Zora. The Zora Shop is frozen, so buy it as a child or beat him to it with a tunic from a Like Like." },
  { id = "drunken", name = "Drunken Master", dun = "forest", text = "Bring Phantom Ganon to his last hit with only the bow and bottles. Swing an empty bottle to throw his magic back." },
  { id = "hot", name = "Hot Hot Hot", dun = "fire", wear = "k", text = "Beat Volvagia without wearing the Goron Tunic. The heat gives you a timer, so go in with full hearts." },
  { id = "tentacles", name = "Day of the Tentacles", dun = "water", text = "Beat Morpha without falling in the water or being grabbed. Fight from a corner with the Longshot." },
  { id = "invisible", name = "Invisible One", dun = "shadow", text = "Beat Bongo Bongo without the Lens of Truth and without being caught by his hands." },
  { id = "twins", name = "Twins of Evil", dun = "spirit", text = "Beat Twinrova without falling off the platform or being revived." },
  { id = "thieves", name = "King of Thieves", dun = "ganon", text = "Beat Ganondorf without falling or climbing down from the platform, and without fairies." },
  { id = "mybreath", name = "My Last Breath", dun = "ganon", text = "Beat Ganon with one heart or less, without fairies or bombs." },
  { id = "carto", name = "Cartographer", rule = "maps", text = "Finish the game with every map, compass and boss key." },
  -- the nine for a run with three hearts
  { id = "h_goh", name = "Dangerously Delicious", three = true, dun = "dc", text = "King Dodongo with 3 hearts, before he breathes fire, no bombs, no damage." },
  { id = "h_bar", name = "Race Against the Clock", three = true, dun = "jabu", text = "Barinade with 3 hearts in under 1:51." },
  { id = "h_pha", name = "Dodgeball", three = true, dun = "forest", text = "Phantom Ganon with 3 hearts and no healing." },
  { id = "h_vol", name = "Whac-A-Mole", three = true, dun = "fire", text = "Volvagia with 3 hearts, only the Megaton Hammer, no healing." },
  { id = "h_mor", name = "Tentacles of the Deep", three = true, dun = "water", text = "Morpha with 3 hearts, no damage and never in the water." },
  { id = "h_bon", name = "Invisible Stalker", three = true, dun = "shadow", text = "Bongo Bongo with 3 hearts, no Lens of Truth, no healing." },
  { id = "h_twi", name = "Double Trouble", three = true, dun = "spirit", text = "Twinrova with 3 hearts, only the Master Sword and Mirror Shield, no fairies." },
  { id = "h_gan", name = "Dark Lord", three = true, dun = "ganon", text = "Ganon with 3 hearts without being hit." },
  { id = "h_map", name = "Blind Explorer", three = true, rule = "nomaps", text = "Finish the game with 3 hearts and no map or compass ever taken." },
}

return T
