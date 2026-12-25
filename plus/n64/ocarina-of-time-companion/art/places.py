"""What there is to find in Ocarina of Time, written by hand. Positions come from the ROM (see data.py)."""

# id: name, world-map centre and half size (% of the map), entrance note, way in as a child / as an adult
AREAS = {
 "kf":  ("Kokiri Forest", 81, 55, 7, 6, "", ""),
 "lw":  ("Lost Woods", 71, 48, 4, 4, "", ""),
 "sfm": ("Sacred Forest Meadow", 78, 40, 1.5, 4, "sword", "meadow"),
 "hf":  ("Hyrule Field", 52, 46, 15, 18, "emerald", ""),
 "mk":  ("Castle Town", 52, 22, 4, 3, "emerald", ""),
 "hc":  ("Hyrule Castle", 52, 11, 3, 4, "emerald", ""),
 "llr": ("Lon Lon Ranch", 47, 42.5, 3, 3, "emerald", ""),
 "kak": ("Kakariko Village", 65.5, 25, 3.5, 3.5, "emerald", ""),
 "gy":  ("Graveyard", 74, 23.5, 3, 2, "emerald", ""),
 "dmt": ("Death Mountain Trail", 66.5, 14, 2, 5, "letter", ""),
 "gc":  ("Goron City", 62, 14, 1.8, 2.5, "letter", ""),
 "dmc": ("Death Mountain Crater", 60, 6.5, 3, 3, "letter bombs", "crater"),
 "zr":  ("Zora's River", 77, 32, 6, 2, "emerald bombs", ""),
 "zd":  ("Zora's Domain", 92, 31, 2.5, 2.5, "emerald bombs zl", "zl"),
 "zf":  ("Zora's Fountain", 91, 21, 2.5, 2, "emerald bombs zl kz", "zl kz"),
 "lh":  ("Lake Hylia", 38, 84, 8, 10, "emerald", ""),
 "gv":  ("Gerudo Valley", 26, 36, 3, 6, "emerald", ""),
 "gf":  ("Gerudo's Fortress", 21, 22, 4, 5, "no", "cross"),
 "hw":  ("Haunted Wasteland", 10, 21, 4, 4, "no", "waste"),
 "dc":  ("Desert Colossus", 3, 17, 2, 4, "requiem", "desert"),
}
# How the areas join. The first of each pair's note is the way over.
LINKS = [("kf", "lw"), ("lw", "sfm"), ("kf", "hf"), ("lw", "hf"), ("hf", "mk"), ("mk", "hc"), ("hf", "llr"), ("hf", "kak"), ("kak", "gy"),
         ("kak", "dmt"), ("dmt", "gc"), ("gc", "dmc"), ("dmt", "dmc"), ("gc", "lw"), ("hf", "zr"), ("zr", "zd"), ("zr", "lw"), ("zd", "zf"),
         ("hf", "lh"), ("hf", "gv"), ("gv", "gf"), ("gf", "hw"), ("hw", "dc")]
SHORT = {"kf": "Kokiri Forest", "lw": "Lost Woods", "sfm": "Meadow", "hf": "Field", "mk": "Castle Town", "hc": "Castle", "llr": "Ranch",
         "kak": "Kakariko", "gy": "Graveyard", "dmt": "Trail", "gc": "Goron City", "dmc": "Crater", "zr": "River", "zd": "Domain",
         "zf": "Fountain", "lh": "Lake", "gv": "Valley", "gf": "Fortress", "hw": "Wasteland", "dc": "Colossus"}

SCENE_AREA = {  # scene -> area; shops shared by two towns follow the last place outside
 0x51: "hf", 0x52: "kak", 0x53: "gy", 0x54: "zr", 0x55: "kf", 0x56: "sfm", 0x57: "lh", 0x58: "zd", 0x59: "zf", 0x5A: "gv", 0x5B: "lw",
 0x5C: "dc", 0x5D: "gf", 0x5E: "hw", 0x5F: "hc", 0x60: "dmt", 0x61: "dmc", 0x62: "gc", 0x63: "llr", 0x64: "hc",
 0x1B: "mk", 0x1C: "mk", 0x1D: "mk", 0x1E: "mk", 0x1F: "mk", 0x20: "mk", 0x21: "mk", 0x22: "mk", 0x23: "mk", 0x24: "mk", 0x25: "mk",
 0x26: "kf", 0x27: "kf", 0x28: "kf", 0x29: "kf", 0x2D: "kf", 0x34: "kf", 0x2A: "kak", 0x2B: "mk", 0x2E: "gc", 0x2F: "zd", 0x30: "kak",
 0x31: "mk", 0x32: "mk", 0x33: "mk", 0x35: "mk", 0x36: "llr", 0x37: "kak", 0x38: "lh", 0x39: "gv", 0x3A: "gy", 0x3F: "gy", 0x40: "gy",
 0x41: "gy", 0x43: "mk", 0x45: "hc", 0x46: "hc", 0x48: "kak", 0x49: "lh", 0x4A: "hc", 0x4B: "mk", 0x4C: "llr", 0x4D: "mk", 0x4E: "kak",
 0x50: "kak", 0x10: "mk", 0x0C: "gf",
}
SCENE_NAME = {
 0x1B: "Castle Town gate", 0x1C: "Castle Town gate", 0x1D: "Castle Town gate", 0x1E: "Back alley", 0x1F: "Back alley", 0x20: "Market", 0x21: "Market",
 0x22: "Market ruins", 0x23: "Temple of Time", 0x24: "Temple of Time", 0x25: "Temple of Time", 0x26: "Know-It-All Brothers", 0x27: "House of Twins",
 0x28: "Mido's house", 0x29: "Saria's house", 0x2A: "Carpenters' house", 0x2B: "Alley house", 0x2C: "Bazaar", 0x2D: "Kokiri Shop", 0x2E: "Goron Shop",
 0x2F: "Zora Shop", 0x30: "Potion Shop", 0x31: "Potion Shop", 0x32: "Bombchu Shop", 0x33: "Happy Mask Shop", 0x34: "Link's house", 0x35: "Dog lady's house",
 0x36: "Stable", 0x37: "Impa's house", 0x38: "Lakeside Lab", 0x39: "Carpenters' tent", 0x3A: "Dampe's hut", 0x3B: "Great Fairy's Fountain",
 0x3C: "Fairy's Fountain", 0x3D: "Great Fairy's Fountain", 0x3E: "Hidden grotto", 0x3F: "Grave", 0x40: "Grave", 0x41: "Royal Family's Tomb",
 0x42: "Shooting Gallery", 0x43: "Temple of Time", 0x44: "Chamber of Sages", 0x45: "Castle garden", 0x46: "Castle garden", 0x48: "Windmill and Dampe's grave",
 0x49: "Fishing Pond", 0x4A: "Castle courtyard", 0x4B: "Bombchu Bowling", 0x4C: "Ranch house", 0x4D: "Guard house", 0x4E: "Granny's potion shop",
 0x4F: "Ganon", 0x50: "House of Skulltula", 0x64: "Ganon's Castle grounds", 0x10: "Treasure Chest Shop", 0x0C: "Thieves' Hideout",
}

# ---- places. (id, kind, area, scene, where, flag, age, needs, name, how)
# where: (x, z) in the scene, or "gs" / "chest n" / "hp n" / "grotto n" looked up in the ROM. age: c, a or b (both).
# flag: c scene bit (chest), k scene bit (picked up), i bit (item got), n bit (info), e bit (event), g group mask (skulltula), or a word checked by the script.
P = []
def add(*a): P.append(a)

# heart pieces
add("hp_skull", "heart", "lw", 0x5B, (-1132, -128), "i 0x16", "c", "saria", "Skull Kid's heart", "Play Saria's Song to the Skull Kid on the stump, first path left")
add("hp_memory", "heart", "lw", 0x5B, (1220, 450), "i 0x17", "c", "", "Ocarina memory game", "Play along with the two Skull Kids by the first bridge room, all 3 rounds")
add("hp_scrub", "heart", "hf", 0x51, "grotto 6", "i 0xB", "b", "bombs", "Scrub's heart piece", "Grotto inside the fence near the lake. The scrub sells it for 10 rupees")
add("hp_tektite", "heart", "hf", 0x51, "grotto 4", "k 0x3E 1", "b", "bombs dive", "Tektite grotto", "Dive to the bottom of the pool in the grotto west of the ranch")
add("hp_bowling", "heart", "mk", 0x20, (-510, 0), "i 0x12", "c", "bombs", "Bombchu Bowling", "One of the alley's prizes. 30 rupees a game")
add("hp_chests", "heart", "mk", 0x20, (-480, 650), "i 0x1B", "c", "lens", "Treasure Chest Shop", "Night only. The Lens of Truth shows the right chests")
add("hp_dog", "heart", "mk", 0x20, (-610, -540), "n 0x191", "c", "", "Lost dog", "At night bring the white dog to its owner in the back alley")
add("hp_ranch", "heart", "llr", 0x63, (-2344, 672), "k 0x4C 1", "c", "", "Ranch tower", "Push the crates in the far tower and crawl through")
add("hp_roof", "heart", "kak", 0x52, (370, 100), "i 0x15", "a", "hook", "Man on the roof", "Hookshot up to the roof by the entrance and talk to him")
add("hp_windmill", "heart", "kak", 0x52, (1250, 524), "k 0x48 1", "b", "mill", "Windmill ledge", "As a child with the boomerang, or as an adult after Dampe's race")
add("hp_impa", "heart", "kak", 0x52, (-309, 1700), "k 0x37 1", "b", "", "Cow pen", "Jump off the back ledge above Impa's house and go in from behind")
add("hp_crate", "heart", "gy", 0x53, "hp 0", "k 0x53 4", "b", "gycrate", "Graveyard ledge", "Ride the bean plant as an adult, or throw the boomerang")
add("hp_dampe", "heart", "gy", 0x53, (-578, -336), "k 0x48 7", "a", "hook", "Dampe's second race", "Race Dampe's ghost again and finish in under a minute")
add("hp_tour", "heart", "gy", 0x53, (100, 0), "tour", "c", "", "Dampe's digging tour", "Night: pay him to dig until the heart piece comes up")
add("hp_grave", "heart", "gy", 0x53, (155, 339), "c 0x3F 0", "b", "sun", "Heart piece grave", "Pull back the grave to the right and play the Sun's Song inside")
add("hp_dmt", "heart", "dmt", 0x60, "hp 0", "k 0x60 0x1E", "b", "dmtledge", "Above Dodongo's Cavern", "Ride the bean plant as an adult, or roll off the ledge above")
add("hp_dmc1", "heart", "dmc", 0x61, "hp 0", "k 0x61 2", "b", "", "Crater wall", "Climb down the wall from the upper entrance")
add("hp_dmc2", "heart", "dmc", 0x61, "hp 1", "k 0x61 8", "a", "volcano", "Volcano top", "Ride the bean plant, or cross with the Hover Boots")
add("hp_pot", "heart", "gc", 0x62, (0, 0), "k 0x62 0x1F", "c", "bombs fire", "Spinning pot", "Light the torches as a child, then drop a bomb in the pot's happy face")
add("hp_zr1", "heart", "zr", 0x54, "hp 0", "k 0x54 4", "b", "", "River pillar", "Glide over with a cucco as a child, or use the bean plant or Hover Boots")
add("hp_zr2", "heart", "zr", 0x54, "hp 2", "k 0x54 0xB", "b", "", "Ledge by the waterfall", "Glide with a cucco as a child, or jump off the bean plant")
add("hp_frog1", "heart", "zr", 0x54, (1090, -1090), "e 0xD6", "c", "storms", "Frogs in the rain", "Stand on the log and play the Song of Storms")
add("hp_frog2", "heart", "zr", 0x54, (1090, -1090), "e 0xD0", "c", "zl epona saria sun time storms", "Frogs' ocarina game", "Play every child song first, then beat their game")
add("hp_zd", "heart", "zd", 0x58, "chest 0", "c 0x58 0", "c", "", "Torch run", "Light the torches by the waterfall with one Deku Stick")
add("hp_zf1", "heart", "zf", 0x59, "hp 0", "k 0x59 1", "a", "", "Iceberg", "Jump across the ice floes")
add("hp_zf2", "heart", "zf", 0x59, "hp 1", "k 0x59 0x14", "a", "iron", "Bottom of the fountain", "Walk the deep bed with the Iron Boots. A Zora Tunic helps")
add("hp_fish", "heart", "lh", 0x57, (1399, 3871), "fish", "c", "", "Fishing Pond", "Catch a fish of 10 pounds or more as a child")
add("hp_lab", "heart", "lh", 0x57, (-2495, 3857), "i 0x30", "a", "scale2", "Lab dive", "Dive to the bottom of the lab's pool with the Golden Scale")
add("hp_lake", "heart", "lh", 0x57, "hp 0", "k 0x57 0x1E", "a", "lakeroof", "Lab roof", "Scarecrow and hookshot, or the bean plant, to the roof")
add("hp_gv1", "heart", "gv", 0x5A, "hp 0", "k 0x5A 1", "b", "", "Valley waterfall", "Glide with a cucco, or jump off to the alcove behind the falls")
add("hp_gv2", "heart", "gv", 0x5A, "hp 1", "k 0x5A 2", "b", "gvcrate", "Crate on the ledge", "Glide over with the cucco as a child, or use the bean plant or Longshot")
add("hp_archery", "heart", "gf", 0x5D, (3719, -507), "n 0x190", "a", "card epona bow", "Horseback archery", "Score 1000 points at the range")
add("hp_fortress", "heart", "gf", 0x5D, "chest 0", "c 0x5D 0", "a", "gfroof", "Fortress roof", "Longshot, scarecrow or Hover Boots to the far roof")
add("hp_colossus", "heart", "dc", 0x5C, "hp 0", "k 0x5C 0xD", "a", "beans", "Colossus arch", "Plant a bean by the temple as a child, ride it as an adult")

# things to get
add("sword", "item", "kf", 0x55, "chest 0", "c 0x55 0", "c", "", "Kokiri Sword", "Crawl through the hole on the training hill and dodge the boulder")
add("boxbag", "item", "lw", 0x5B, (900, -300), "i 0x1D", "c", "sling", "Bigger bullet bag", "Hit the hanging target's center three times in a row")
add("nuts2", "item", "lw", 0x5B, "grotto 1", "i 0x1F", "c", "mask_truth", "Forest Stage, Mask of Truth", "Show it to the Deku Scrubs in the grotto for the last nut upgrade")
add("sticks2", "item", "lw", 0x5B, "grotto 1", "i 0x1E", "c", "mask_skull", "Forest Stage, Skull Mask", "Show it to the Deku Scrubs in the grotto for more Deku Sticks")
add("bombbag1", "item", "mk", 0x20, (-510, 0), "i 0x11", "c", "bombs", "Bigger bomb bag", "First prize at Bombchu Bowling")
add("gallery_c", "item", "mk", 0x20, (-240, -650), "i 0xD", "c", "", "Shooting Gallery", "A perfect round gives a bigger bullet bag")
add("letter", "item", "hc", 0x5F, (518, -309), "e 0x40", "c", "", "Zelda's Letter", "Wake Talon with the cucco, then sneak past the guards to the courtyard")
add("din", "item", "hc", 0x5F, (2790, 2537), "din", "c", "bombs zl", "Din's Fire", "Bomb the boulder near the castle, Great Fairy inside")
add("epona", "item", "llr", 0x63, (66, -402), "e 0x18", "a", "epona", "Epona", "Play her song in the corral, then win both races against Ingo")
add("bottle_llr", "item", "llr", 0x63, (1060, -3100), "bottle_llr", "c", "", "Bottle: Talon's cuccos", "Find his three special cuccos in the ranch house")
add("bottle_anju", "item", "kak", 0x52, (490, 1420), "i 0xC", "c", "", "Bottle: Cucco Lady", "Bring her 7 cuccos back to the pen")
add("gallery_a", "item", "kak", 0x52, (324, 850), "i 0xE", "a", "bow", "Shooting Gallery", "A perfect round gives a bigger quiver")
add("hookshot", "item", "gy", 0x53, (-578, -336), "hook", "a", "", "Hookshot", "Pull back Dampe's grave and keep up with his ghost")
add("hylian", "item", "gy", 0x53, (-348, 179), "c 0x40 0", "b", "", "Hylian Shield grave", "Pull back the grave with flowers. Free Hylian Shield")
add("sunsong", "item", "gy", 0x53, (768, 80), "sun", "b", "zl", "Sun's Song", "Royal Family's Tomb at the back: read the tombstone inside")
add("bracelet", "item", "gc", 0x62, (-69, -589), "str1", "c", "zl saria", "Goron's Bracelet", "Open Darunia's door with the Lullaby, then play Saria's Song")
add("gtunic", "item", "gc", 0x62, (0, 1000), "gtunic", "a", "gorontunic", "Goron Tunic", "Stop the rolling Goron with a bomb and talk to him")
add("bombbag2", "item", "gc", 0x62, (187, 873), "bag2", "c", "bombs", "Bigger bomb bag", "Bomb the big rolling Goron on the top floor")
add("bigsword", "item", "dmt", 0x60, (820, -3900), "bgs", "a", "", "Biggoron's Sword", "The end of the trading game that starts with the cucco lady's egg")
add("magic", "item", "dmt", 0x60, (-362, -4698), "magic", "b", "bombs zl", "Magic meter", "Great Fairy at the top of the mountain")
add("magic2", "item", "dmc", 0x61, (-1533, 1052), "magic2", "a", "hammer zl", "Double magic", "Great Fairy behind the rocks near the upper entrance")
add("farore", "item", "zf", 0x59, (329, 3087), "farore", "c", "bombs zl", "Farore's Wind", "Bomb the wall across the water, Great Fairy inside")
add("scale1", "item", "zd", 0x58, (-195, -1350), "scale1", "c", "", "Silver Scale", "Dive for the rupees at the waterfall. 20 rupees to play")
add("bottle_ruto", "item", "lh", 0x57, (-1018, 3980), "ruto", "c", "scale1", "Ruto's Letter", "Dive for the bottle on the lake bed. King Zora wants to see it")
add("ztunic", "item", "zd", 0x58, (628, -1780), "ztunic", "a", "ztunicget", "Zora Tunic", "Thaw King Zora with blue fire. The Goron Shop sells it for 300")
add("scale2", "item", "lh", 0x57, (1399, 3871), "scale2", "a", "", "Golden Scale", "Catch a fish of 15 pounds or more as an adult")
add("firearrow", "item", "lh", 0x57, (-916, 6900), "firearrow", "a", "bow water", "Fire Arrows", "After the Water Temple shoot the rising sun from the island")
add("icearrow", "item", "gf", 0x5D, (229, -1019), "icearrow", "a", "card", "Ice Arrows", "Clear the Gerudo Training Ground")
add("card", "item", "gf", 0x5D, (424, -1345), "card", "a", "", "Gerudo's Card", "Free the four carpenters from the fortress cells")
add("quiver2", "item", "gf", 0x5D, (3719, -507), "i 0xF", "a", "card epona bow", "Bigger quiver", "Score 1500 points at horseback archery")
add("wallet2", "item", "kak", 0x52, (-350, 1020), "e 0xDC", "b", "gs30", "Giant's Wallet", "House of Skulltula: destroy 30 Gold Skulltulas")
add("nayru", "item", "dc", 0x5C, (2261, -1736), "nayru", "b", "bombs zl", "Nayru's Love", "Bomb the wall between the two palm trees, Great Fairy inside")
add("defense", "item", "hc", 0x64, (3168, 517), "defense", "a", "str3 zl", "Double defense", "Lift the great pillar outside Ganon's Castle, Great Fairy behind it")
add("botw_ent", "item", "kak", 0x52, (1250, 524), "drain", "c", "storms", "Drain the well", "As a child play the Song of Storms to the man in the windmill")
add("bigpoe", "item", "mk", 0x1D, (0, 750), "poes", "a", "bow epona bottle", "Bottle: big Poes", "Shoot the big Poes in the Field and sell ten to the ghost collector")

# chests above ground
add("ch_kf", "item", "kf", 0x55, "grotto 0", "c 0x3E 0xC", "b", "storms", "Storms grotto", "Up by the Lost Woods path: play the Song of Storms")
add("ch_lw", "item", "lw", 0x5B, "grotto 0", "c 0x3E 0x14", "b", "", "Grotto by the shortcut", "An open grotto near the way to Goron City")
add("ch_sfm", "item", "sfm", 0x56, "grotto 2", "c 0x3E 0x11", "b", "bombs", "Wolfos grotto", "Near the entrance: bomb the ground and beat the Wolfos inside")
add("ch_hf1", "item", "hf", 0x51, "grotto 0", "c 0x3E 0", "b", "bombs", "Grotto by the drawbridge", "Bomb the boulder west of the drawbridge")
add("ch_hf2", "item", "hf", 0x51, "grotto 1", "c 0x3E 3", "b", "", "Grotto by the lake", "An open grotto east of the lake's fence")
add("ch_hf3", "item", "hf", 0x51, "grotto 2", "c 0x3E 2", "b", "bombs", "Southeast grotto", "Bomb the boulder among the trees in the south")
add("ch_kak1", "item", "kak", 0x52, "grotto 0", "c 0x3E 8", "b", "", "Open grotto", "Behind the fence near Anju's house")
add("ch_kak2", "item", "kak", 0x52, "grotto 1", "c 0x3E 0xA", "b", "bombs", "Hidden grotto", "Bomb the ground for a chest guarded by Redeads. The Sun's Song freezes them")
add("ch_comp", "item", "gy", 0x53, (768, 80), "c 0x41 0", "b", "zl", "Royal Family's Tomb", "Light the torches in the first room")
add("ch_dmt", "item", "dmt", 0x60, "chest 0", "c 0x60 1", "b", "blast", "Chest in the wall", "Bomb the wall next to the path up")
add("ch_dmt2", "item", "dmt", 0x60, "grotto 1", "c 0x3E 0x17", "b", "storms", "Storms grotto", "Near Goron City's entrance: play the Song of Storms")
add("ch_dmc", "item", "dmc", 0x61, "grotto 0", "c 0x3E 0x1A", "b", "blast", "Upper grotto", "Blow up the rocks by the upper entrance")
add("ch_gc", "item", "gc", 0x62, "chest 0", "c 0x62 0", "b", "gcmaze", "Boulder maze", "Break the rocks on the top left floor. Silver Gauntlets reach the far chest")
add("ch_zr", "item", "zr", 0x54, "grotto 0", "c 0x3E 9", "b", "", "Open grotto", "Up on the plateau halfway along the river")
add("ch_gv", "item", "gv", 0x5A, "chest 0", "c 0x5A 0", "a", "hammer", "Behind the rocks", "Smash the rocks at the bridge with the hammer")
add("ch_hw", "item", "hw", 0x5E, "chest 0", "c 0x5E 0", "a", "fire", "Chest in the outpost", "Light the two torches")

# shops and services
S_ = "shop"
add("s_kf", S_, "kf", 0x55, (853, -405), "", "b", "", "Kokiri Shop", "Deku Shield 40, sticks, nuts, seeds, arrows")
add("s_baz_c", S_, "mk", 0x20, (570, 220), "", "c", "", "Market Bazaar", "Bombs, arrows, Hylian Shield 80, sticks and nuts")
add("s_chu", S_, "mk", 0x20, (-660, 550), "", "c", "", "Bombchu Shop", "Back alley, night. 10 Bombchus for 100")
add("s_pot_c", S_, "mk", 0x20, (570, -120), "", "c", "", "Market Potion Shop", "Red 30, green 30, fish, bugs. Bring a bottle")
add("s_mask", S_, "mk", 0x20, (320, -610), "", "c", "letter", "Happy Mask Shop", "Masks to sell around Hyrule")
add("s_baz_a", S_, "kak", 0x52, (-250, -676), "", "a", "", "Kakariko Bazaar", "Bombs, arrows, Hylian Shield 80, sticks and nuts")
add("s_pot_a", S_, "kak", 0x52, (177, -542), "", "a", "", "Potion Shop", "Red 30, green 30, blue fire 300, fairy 50")
add("s_gc", S_, "gc", 0x62, (-407, 31), "", "b", "", "Goron Shop", "Bombs, Goron Tunic 200, red potion, hearts")
add("s_zd", S_, "zd", 0x58, (373, 100), "", "b", "", "Zora Shop", "Zora Tunic 300, arrows, fish. Frozen as an adult until thawed")
add("s_bean", S_, "zr", 0x54, (-717, -312), "", "c", "", "Magic Bean Salesman", "10 rupees, and 10 more for each one after")

# gold skulltulas: (group, mask): (area, scene, xz or None = its own spot, age, needs, night, text)
GS = {
 (0x0D, 1): ("kf", 0x55, (1190, -480), "c", "bottle", 0, "Drop bugs in the soil by the shop"),
 (0x0D, 2): ("kf", 0x55, None, "c", "", 1, "Back of the Know-It-All Brothers' house, at night"),
 (0x0D, 4): ("kf", 0x55, None, "a", "hook", 1, "On the House of Twins, at night"),
 (0x0E, 1): ("lw", 0x5B, (-1220, 935), "c", "bottle", 0, "Drop bugs in the soil by the bridge"),
 (0x0E, 2): ("lw", 0x5B, (610, -1770), "c", "bottle", 0, "Drop bugs in the soil by the Forest Stage"),
 (0x0E, 4): ("lw", 0x5B, None, "a", "beans", 1, "Ride the bean plant up by the Forest Stage, at night"),
 (0x0E, 8): ("sfm", 0x56, None, "a", "hook", 1, "On the wall of the maze, at night"),
 (0x0B, 1): ("hf", 0x51, (-4945, 2835), "b", "bombs boomhook", 0, "Web grotto near the valley, behind the cow"),
 (0x0B, 2): ("hf", 0x51, (2060, -170), "b", "bombs boomhook", 0, "Hidden grotto by the tree near Kakariko"),
 (0x0C, 1): ("llr", 0x63, None, "c", "boom", 1, "On the far tower's wall, at night"),
 (0x0C, 2): ("llr", 0x63, None, "c", "", 1, "On the rain shed by the corral, at night"),
 (0x0C, 4): ("llr", 0x63, None, "c", "boom", 1, "Under the house window, at night"),
 (0x0C, 8): ("llr", 0x63, (1309, -2241), "c", "", 0, "Roll into the tree by the entrance"),
 (0x0F, 1): ("hc", 0x64, None, "a", "", 0, "On the ruined arch outside Ganon's Castle"),
 (0x0F, 2): ("hc", 0x5F, (996, 844), "c", "storms bombs boom", 0, "Storms grotto by the castle, bomb its walls"),
 (0x0F, 4): ("hc", 0x5F, (-145, 2961), "c", "", 0, "Roll into the tree near the vines"),
 (0x0F, 8): ("mk", 0x20, (0, 850), "c", "", 0, "In a crate in the guard house by the gate"),
 (0x10, 1): ("dmc", 0x61, (-127, -168), "c", "bottle bolero", 0, "Drop bugs in the soil by the warp pad"),
 (0x10, 2): ("dmt", 0x60, (-1610, -735), "c", "bottle", 0, "Drop bugs in the soil by Dodongo's Cavern"),
 (0x10, 4): ("dmt", 0x60, None, "b", "blast", 0, "Blow up the wall near Kakariko's gate"),
 (0x10, 8): ("dmt", 0x60, None, "a", "hammer", 1, "Behind the red rock above the cavern, at night"),
 (0x10, 0x10): ("dmt", 0x60, None, "a", "hammer", 1, "Behind the red rock on the falling rocks path, at night"),
 (0x10, 0x20): ("gc", 0x62, None, "a", "", 0, "On the hanging platform in the middle"),
 (0x10, 0x40): ("gc", 0x62, (-1124, -1339), "c", "bombs", 0, "In a crate in the boulder maze"),
 (0x10, 0x80): ("dmc", 0x61, (-950, 1892), "c", "", 0, "In a crate by the upper entrance"),
 (0x11, 1): ("gy", 0x53, (-715, -340), "c", "bottle", 0, "Drop bugs in the soil"),
 (0x11, 0x80): ("gy", 0x53, None, "c", "boom", 1, "On the south wall, at night"),
 (0x11, 2): ("kak", 0x52, None, "c", "", 1, "On the house near the trail, at night"),
 (0x11, 4): ("kak", 0x52, None, "c", "sling", 1, "On the watchtower's ladder, at night"),
 (0x11, 8): ("kak", 0x52, None, "c", "", 1, "On the unfinished house, at night"),
 (0x11, 0x10): ("kak", 0x52, None, "c", "", 1, "On the House of Skulltula, at night"),
 (0x11, 0x20): ("kak", 0x52, (-860, 522), "c", "", 1, "Roll into the tree by the entrance, at night"),
 (0x11, 0x40): ("kak", 0x52, None, "a", "hook", 1, "On Impa's roof, at night"),
 (0x12, 1): ("zr", 0x54, None, "c", "", 1, "On the ladder by the waterfall, at night"),
 (0x12, 2): ("zr", 0x54, (-1690, 554), "c", "", 0, "Roll into the tree by the entrance"),
 (0x12, 8): ("zr", 0x54, None, "a", "hook", 1, "Above the bridge near the waterfall, at night"),
 (0x12, 0x10): ("zr", 0x54, None, "a", "hook", 1, "On the wall by the raised grottos, at night"),
 (0x12, 0x40): ("zd", 0x58, None, "a", "hook", 1, "At the top of the frozen waterfall"),
 (0x12, 4): ("zf", 0x59, None, "c", "boom", 1, "On the wall by the log, at night"),
 (0x12, 0x20): ("zf", 0x59, None, "a", "str2 blast hook", 1, "In the hidden cave under the silver rock, at night"),
 (0x12, 0x80): ("zf", 0x59, (186, 2222), "c", "", 0, "Roll into the tree by the way in"),
 (0x13, 1): ("lh", 0x57, (-2602, 3617), "c", "bottle", 0, "Drop bugs in the soil by the lab"),
 (0x13, 2): ("lh", 0x57, None, "c", "boom", 1, "Behind the lab, at night"),
 (0x13, 4): ("lh", 0x57, None, "c", "", 1, "On the small island's pillar, at night"),
 (0x13, 8): ("lh", 0x57, (-2495, 3857), "a", "iron hook", 0, "In a crate at the bottom of the lab's pool"),
 (0x13, 0x10): ("lh", 0x57, None, "a", "long", 1, "At the top of the big dead tree, at night"),
 (0x14, 1): ("gv", 0x5A, (-515, 110), "c", "bottle", 0, "Drop bugs in the soil at the bottom"),
 (0x14, 2): ("gv", 0x5A, None, "c", "boom", 1, "Above the little waterfall, at night"),
 (0x14, 4): ("gv", 0x5A, None, "a", "cross hook", 1, "On the pillar behind the tent, at night"),
 (0x14, 8): ("gv", 0x5A, None, "a", "cross hook", 1, "Behind the tent, at night"),
 (0x15, 1): ("gf", 0x5D, None, "a", "card hook", 1, "On the archery range's far target, at night"),
 (0x15, 2): ("gf", 0x5D, None, "a", "hook", 1, "High on the fortress wall, at night"),
 (0x16, 1): ("dc", 0x5C, (-1330, 290), "c", "bottle", 0, "Drop bugs in the soil by the temple"),
 (0x16, 2): ("hw", 0x5E, None, "a", "hook", 0, "In the outpost's basement"),
 (0x16, 4): ("dc", 0x5C, None, "a", "beans", 1, "Ride the bean plant up the cliff, at night"),
 (0x16, 8): ("dc", 0x5C, None, "a", "hook", 1, "On the pillar by the oasis, at night"),
}

# ---- levels: id, number, name, area, spot, age, map index, scene, boss scene, reward, get in, inside, boss, boss needs, icon24
LEVELS = [
 ("deku", "1", "Inside the Deku Tree", "kf", (4169, -1340), "c", 0, 0x00, 0x11, "emerald", "swordshield", "sling", "Queen Gohma", "sling|", 6),
 ("dc", "2", "Dodongo's Cavern", "dmt", (-1648, -1820), "c", 1, 0x01, 0x12, "ruby", "str1", "", "King Dodongo", "bombs", 7),
 ("jabu", "3", "Inside Jabu-Jabu's Belly", "zf", (-1359, -51), "c", 2, 0x02, 0x13, "sapphire", "ruto", "boom", "Barinade", "boom", 8),
 ("forest", "4", "Forest Temple", "sfm", (0, -3316), "a", 3, 0x03, 0x14, "forest", "hook", "bow", "Phantom Ganon", "bow", 0),
 ("fire", "5", "Fire Temple", "dmc", (13, -1231), "a", 4, 0x04, 0x15, "fire", "gtunic", "hammer bombs", "Volvagia", "hammer", 1),
 ("water", "6", "Water Temple", "lh", (-916, 6617), "a", 5, 0x05, 0x16, "water", "ztunic iron hook", "zl long bow", "Morpha", "long", 2),
 ("shadow", "7", "Shadow Temple", "gy", (3280, 74), "a", 7, 0x07, 0x18, "shadow", "nocturne din", "lens hover hook bombs", "Bongo Bongo", "bow|hook", 4),
 ("spirit", "8", "Spirit Temple", "dc", (-1802, -3), "b", 6, 0x06, 0x17, "spirit", "desertany", "str2 lens hook mshield", "Twinrova", "mshield", 3),
 ("well", "W", "Bottom of the Well", "kak", (762, 524), "c", 8, 0x08, -1, "lens", "storms", "bombs zl", "", "", -1),
 ("ice", "C", "Ice Cavern", "zf", (-306, -2173), "a", 9, 0x09, -1, "iron", "", "bottle", "", "", -1),
 ("gtg", "T", "Gerudo Training Ground", "gf", (229, -1019), "a", -1, 0x0B, -1, "icearrow", "card", "bow hook hammer hover lens iron str2 time", "", "", -1),
 ("ganon", "G", "Ganon's Castle", "hc", (-354, 559), "a", -1, 0x0D, 0x4F, "-", "bridge", "hammer long str3 lens lightarrow", "Ganondorf", "lightarrow", -1),
]
FLOORS = {  # map index: (name, lowest y), from the game's own floor table
 0: [("3F", 760), ("2F", 360), ("1F", -40), ("B1", -1000), ("B2", -2000)],
 1: [("2F", 280), ("1F", -440)], 2: [("1F", -640), ("B1", -3000)],
 3: [("2F", 760), ("1F", -40), ("B1", -440), ("B2", -3000)],
 4: [("5F", 4360), ("4F", 3640), ("3F", 2760), ("2F", 2020), ("1F", -140)],
 5: [("3F", 690), ("2F", 330), ("1F", -160), ("B1", -3000)],
 6: [("4F", 1480), ("3F", 760), ("2F", 280), ("1F", -3000)],
 7: [("B1", -343), ("B2", -863), ("B3", -1143), ("B4", -3000)],
 8: [("B1", -100), ("B2", -520), ("B3", -3000)], 9: [("1F", -3000)],
}

GI = {0x01: "5 bombs", 0x02: "5 Deku Nuts", 0x03: "10 Bombchus", 0x04: "Fairy Bow", 0x05: "Fairy Slingshot", 0x06: "Boomerang", 0x07: "Deku Stick",
 0x08: "Hookshot", 0x09: "Longshot", 0x0A: "Lens of Truth", 0x0D: "Megaton Hammer", 0x1F: "Heart Piece", 0x27: "Kokiri Sword", 0x29: "Deku Shield",
 0x2A: "Hylian Shield", 0x2B: "Mirror Shield", 0x2E: "Iron Boots", 0x2F: "Hover Boots", 0x32: "Bomb Bag", 0x35: "Silver Gauntlets",
 0x36: "Golden Gauntlets", 0x3E: "Heart Piece", 0x3F: "Boss Key", 0x40: "Compass", 0x41: "Dungeon Map", 0x42: "Small Key", 0x44: "Large magic jar",
 0x48: "Recovery heart", 0x49: "5 arrows", 0x4A: "10 arrows", 0x4B: "30 arrows", 0x4C: "Green Rupee", 0x4D: "Blue Rupee", 0x4E: "Red Rupee",
 0x55: "50 rupees", 0x56: "200 rupees", 0x59: "Ice Arrows", 0x64: "10 Deku Nuts", 0x66: "10 bombs", 0x67: "20 bombs", 0x6A: "5 Bombchus",
 0x6B: "20 Bombchus", 0x7C: "Ice trap"}
