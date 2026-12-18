#!/usr/bin/env python3
"""Writes data.lua: places on both worlds, dungeons (floors and rooms), hints, missable achievements, quest steps.

    python3 art/data.py

Coordinates are cells on a 32 x 32 grid per world (an overworld area of 512 px is 4 x 4 cells; Link's pixel
position / 128 gives his cell). Area names follow the grid: columns A-H west to east, rows 1-8 north to south.

Flags (all in the save block at $7EF000):
  ("uw", room, mask)  room data u16 at $7EF000 + room * 2 (chests 0x10..0x200, key drop 0x400, boss 0x800)
  ("ow", area)        overworld item taken: $7EF280 + area, bit 0x40
  ("npc", mask)       u16 at $7EF410
  ("misc", off, mask) byte at $7EF000 + off
Room / flag tables come from Archipelago's A Link to the Past client (MIT): worlds/alttp/Client.py.
Dungeon floors come from ALttP Door Randomizer's door and staircase tables (MIT), see art/floors.py.

Requirement words (all must hold): glove mitt lamp boots flippers pearl mirror hammer hook book bombs msword
fire bottle mushroom powder shovel flute pend3 pendG aga dw dm edm r500 cryst7 net somaria byrna cape
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))

# ------------------------------------------------------------------ places
# id, world, x, y, kind, name, flags (list), need, how, hidden(bool: secret entrance)
# kind: item (a chest or gift), heart (piece of heart), shop, dun (dungeon: handled below)
P = []


def place(pid, w, x, y, kind, name, flags, need, how, hid=False, key=None):
    P.append(dict(id=pid, w=w, x=x, y=y, kind=kind, name=name, flags=flags, need=need, how=how, hid=hid, key=key or ""))


uw = lambda r, *m: [("uw", r, x) for x in m]
L, D = "L", "D"

# Light World
place("house", L, 17.3, 21.2, "item", "Link's House", uw(0x104, 0x10), "", "The chest in your house.", key="lamp")
place("uncle", L, 19.6, 14.2, "item", "Secret passage", uw(0x55, 0x10) + [("misc", 0x3C6, 0x01)], "",
      "The bush east of the castle gate hides the way in. Your uncle and a chest are inside.")
place("sanct", L, 14.8, 8.9, "item", "Sanctuary", uw(0x12, 0x10), "", "The chest beside the altar.")
place("well", L, 1.6, 13.4, "item", "Kakariko Well", uw(0x2F, 0x10, 0x20, 0x40, 0x80, 0x100), "",
      "Drop into the well. Bomb the cracked wall at the back for the last chests and a Piece of Heart.", hid=True)
place("blind", L, 3.2, 12.6, "item", "Blind's Hideout", uw(0x11D, 0x10, 0x20, 0x40, 0x80, 0x100), "",
      "The house in north Kakariko. Bomb the floor's cracked tile for the top chest.")
place("chicken", L, 6.5, 13.3, "item", "Chicken House", uw(0x108, 0x10), "bombs", "Bomb the wall in the back room.", hid=True)
place("tavern", L, 4.6, 16.7, "item", "Tavern back room", uw(0x103, 0x10), "", "Go round to the tavern's back door.")
place("kid", L, 2.6, 15.2, "item", "Sick boy", [("npc", 0x4)], "bottle", "Show the boy in bed a bottle: he gives the Bug-Catching Net.", key="net")
place("bottle", L, 3.6, 17.3, "item", "Bottle merchant", [("misc", 0x3C9, 0x02)], "", "Sells a bottle for 100 rupees.", key="bottle1")
place("library", L, 5.6, 21.1, "item", "Library", [("npc", 0x80)], "boots", "Dash into the bookcase with the Boots: the Book of Mudora falls.", key="book")
place("race", L, 1.4, 21.5, "heart", "Maze race", [("ow", 0x28)], "", "Climb the ledge at the top right of the course.")
place("hideout", L, 3.0, 4.4, "item", "Lost Woods hideout", uw(0xE1, 0x200), "", "The hollow tree trunk in the woods: drop in.", hid=True)
place("mush", L, 3.6, 2.8, "item", "Mushroom", [("npc", 0x1000)], "", "In the clearing in the middle of the Lost Woods.", key="mushroom")
place("pedestal", L, 1.0, 0.9, "item", "Master Sword", [("ow", 0x80)], "pend3", "Stand at the pedestal with all three pendants.", key="msword")
place("lumber", L, 9.4, 1.6, "heart", "Lumberjacks' tree", uw(0xE2, 0x200), "aga boots", "After Agahnim, dash into the tree.")
place("oldman", L, 13.2, 6.4, "item", "Old man", [("npc", 0x1)], "glove lamp", "Lift the rock (C2) and lead the lost old man home through the dark cave.", key="mirror")
place("specc", L, 15.2, 4.2, "heart", "Spectacle Rock cave", uw(0xEA, 0x400), "dm", "The cave west of Spectacle Rock.")
place("specr", L, 16.2, 3.0, "heart", "Spectacle Rock", [("ow", 0x03)], "dm mirror", "Warp from the Dark World's mountain with the Mirror.")
place("ether", L, 13.0, 0.7, "item", "Ether Tablet", [("npc", 0x100)], "dm mirror book msword", "Read the tablet, then raise the sword.", key="ether")
place("paradox", L, 23.2, 4.3, "item", "Paradox Cave", uw(0xEF, 0x10, 0x20, 0x40, 0x80, 0x100) + uw(0xFF, 0x10, 0x20), "edm",
      "Seven chests. Bomb the wall upstairs for the last two.")
place("spiral", L, 21.6, 1.6, "item", "Spiral Cave", uw(0xFE, 0x10), "edm", "Top of the east mountain.")
place("island", L, 26.0, 0.8, "heart", "Floating island", [("ow", 0x05)], "edm dw mirror", "Warp up from the Dark World's mountain.")
place("zora", L, 30.4, 1.8, "item", "King Zora", [("npc", 0x2)], "glove r500", "Buy the Zora's Flippers for 500 rupees.", key="flippers")
place("zledge", L, 29.4, 3.6, "heart", "Zora's ledge", [("ow", 0x81)], "flippers", "Swim to the ledge beside King Zora.")
place("fairyw", L, 28.6, 8.6, "item", "Waterfall of Wishing", uw(0x114, 0x10, 0x20), "flippers", "Swim under the waterfall. Throw in your shield for a better one.")
place("witch", L, 25.2, 9.2, "item", "Potion shop", [("npc", 0x2000)], "mushroom", "Give the old woman the Mushroom, come back for Magic Powder.", key="powder")
place("saha", L, 25.0, 14.3, "item", "Sahasrahla's hut", uw(0x105, 0x10, 0x20, 0x40), "bombs", "Bomb the back wall of his hut.", hid=True)
place("sahas", L, 25.6, 15.2, "item", "Sahasrahla", [("npc", 0x10)], "pendG", "Talk to him with the Pendant of Courage: Pegasus Boots.", key="boots")
place("bonk", L, 17.4, 7.6, "item", "Bonk Rock cave", uw(0x124, 0x10), "boots", "Dash into the rock north of the Sanctuary.", hid=True)
place("tomb", L, 19.3, 9.5, "item", "King's Tomb", uw(0x113, 0x10), "boots mitt", "Move the dark rocks with the Titan's Mitt and dash into the tomb.", key="cape")
place("cave45", L, 9.6, 25.2, "heart", "Cave 45", uw(0x11B, 0x400), "dw mirror", "Mirror from the Dark World onto the ledge.")
place("checker", L, 9.0, 27.4, "heart", "Checkerboard cave", uw(0x126, 0x200), "dw mitt mirror", "Mirror onto the checkerboard ledge.")
place("aginah", L, 5.4, 29.2, "item", "Aginah's cave", uw(0x10A, 0x10), "bombs", "Bomb the wall south of the desert.", hid=True)
place("dledge", L, 0.6, 30.2, "heart", "Desert ledge", [("ow", 0x30)], "book", "Leave the Desert Palace by its west door.")
place("bombos", L, 8.5, 28.6, "item", "Bombos Tablet", [("npc", 0x200)], "dw mirror book msword", "Mirror up, read the tablet, raise the sword.", key="bombos")
place("flute", L, 9.6, 21.6, "item", "Flute spot", [("ow", 0x2A)], "shovel", "Dig in the haunted grove.", key="flute")
place("dam", L, 13.6, 28.8, "item", "Floodgate", uw(0x10B, 0x10), "", "The chest in the floodgate house.")
place("sunken", L, 14.4, 29.6, "heart", "Sunken treasure", [("ow", 0x3B)], "", "Open the floodgate, then pick it up outside.")
place("moldcave", L, 22.0, 30.6, "item", "Mini Moldorm cave", uw(0x123, 0x10, 0x20, 0x40, 0x80, 0x400), "bombs", "Bomb the wall south of the lake.", hid=True)
place("icerod", L, 29.6, 26.2, "item", "Ice Rod cave", uw(0x120, 0x10), "bombs", "Bomb the inner wall of the cave east of the lake.", hid=True, key="icerod")
place("lakeis", L, 24.1, 28.0, "heart", "Lake Hylia island", [("ow", 0x35)], "dw flippers mirror", "Mirror from the Dark World's lake.")
place("hobo", L, 21.6, 20.8, "item", "Under the bridge", [("misc", 0x3C9, 0x01)], "flippers", "Swim under the bridge: the man by the fire.", key="bottle2")
place("smith", L, 9.2, 17.2, "item", "Smiths", [("npc", 0x400)], "dw mitt", "Bring back the lost smith from the Dark World's village.", key="tsword")
place("bat", L, 11.0, 18.0, "item", "Magic bat", [("npc", 0x8000)], "powder hammer", "Pound the peg, sprinkle Magic Powder in the bat's cave: half magic.")
place("shop1", L, 6.5, 17.8, "shop", "Kakariko shop", [], "", "Bombs 50 for 10, arrows 30 for 10, potions.")
place("shop2", L, 27.0, 25.0, "shop", "Lake Hylia shop", [], "", "Bombs, arrows, shields.")
place("shop3", L, 20.0, 4.4, "shop", "Mountain shop", [], "edm", "Bombs, arrows, a shield.")
# Dark World
place("pyramid", D, 16.0, 12.2, "heart", "Pyramid ledge", [("ow", 0x5B)], "dw aga", "On the pyramid's ledge.")
place("pfairy", D, 17.2, 16.6, "item", "Pyramid fairy", uw(0x116, 0x10, 0x20), "dw crystals56", "Bomb the cracked wall with the super bomb, then throw in your sword and arrows.", key="silvers")
place("catfish", D, 30.0, 6.0, "item", "Catfish", [("npc", 0x20)], "dw glove", "Throw a rock in the pond: Quake.", key="quake")
place("stumpy", D, 9.6, 21.6, "item", "Flute boy", [("npc", 0x8)], "dw", "The boy in the haunted grove gives the Shovel.", key="shovel")
place("dig", D, 1.6, 21.6, "heart", "Digging game", [("ow", 0x68)], "dw", "80 rupees for the shovel game.")
place("bumper", D, 11.0, 7.4, "heart", "Bumper cave ledge", [("ow", 0x4A)], "dw cape", "Through the cave with the Cape.")
place("chestg", D, 1.6, 16.4, "heart", "Chest game", uw(0x106, 0x400), "dw", "30 rupees a go in the village of outcasts.")
place("brew", D, 4.6, 16.6, "item", "Bombable hut", uw(0x106, 0x10), "dw bombs", "Bomb the front of the hut.", hid=True)
place("cshape", D, 5.6, 14.8, "item", "C-shaped house", uw(0x11C, 0x10), "dw", "The house in the middle of the village.")
place("hype", D, 17.2, 25.2, "item", "Hype cave", uw(0x11E, 0x10, 0x20, 0x40, 0x80, 0x400), "dw bombs", "Bomb the wall south of your house's twin.", hid=True)
place("peg", D, 6.2, 20.4, "heart", "Peg cave", uw(0x127, 0x400), "dw mitt hammer", "Pound the pegs and bomb the floor.")
place("mshed", D, 5.8, 25.2, "item", "Mire shed", uw(0x10D, 0x10, 0x20), "dw mitt flute", "The hut in the swamp.")
place("sbunny", D, 23.2, 6.2, "item", "Superbunny cave", uw(0xF8, 0x10, 0x20), "edm dw", "The cave on the dark mountain's east side.")
place("spike", D, 17.4, 5.0, "item", "Spike cave", uw(0x117, 0x10), "dm dw hammer glove", "Cross the spikes with Byrna or the Cape.", key="byrna")
place("hookc", D, 25.4, 2.2, "item", "Hookshot cave", uw(0x3C, 0x10, 0x20, 0x40, 0x80), "edm dw mitt hook", "Hookshot across the gaps.")
place("dshop1", D, 6.6, 18.0, "shop", "Village shop", [], "dw", "Bombs, arrows, potions.")

# ------------------------------------------------------------------ dungeons (in the game's order)
# id, number label, world, x, y, name, boss name, boss room, need (to get in), bossNeed, dungeon index (RAM $040C / 2),
# reward ('pG','pB','pR' pendant, 'c1'..'c7' crystal), entrance floor
DUN = [
    ("hc", "HC", L, 16.0, 16.6, "Hyrule Castle", "", 0, "", "", 1, "", 0),
    ("ep", "1", L, 28.2, 13.4, "Eastern Palace", "Armos Knights", 0xC8, "", "bow", 2, "pG", 0),
    ("dp", "2", L, 2.4, 26.0, "Desert Palace", "Lanmolas", 0x33, "book", "", 3, "pB", 0),
    ("th", "3", L, 18.6, 0.9, "Tower of Hera", "Moldorm", 0x07, "dm mirror", "", 10, "pR", 0),
    ("ct", "A", L, 16.0, 13.0, "Castle Tower", "Agahnim", 0x20, "msword", "msword", 4, "", 0),
    ("pd", "1", D, 28.2, 13.4, "Palace of Darkness", "Helmasaur King", 0x5A, "dw", "hammer bow", 6, "c1", 0),
    ("sp", "2", D, 13.6, 28.8, "Swamp Palace", "Arrghus", 0x06, "dw flippers mirror", "hook", 5, "c2", 0),
    ("sw", "3", D, 2.2, 2.2, "Skull Woods", "Mothula", 0x29, "dw", "fire", 8, "c3", -1),
    ("tt", "4", D, 3.2, 14.6, "Thieves' Town", "Blind", 0xAC, "dw", "", 11, "c4", 0),
    ("ip", "5", D, 24.0, 28.0, "Ice Palace", "Kholdstare", 0xDE, "dw flippers mitt", "fire", 9, "c5", 0),
    ("mm", "6", D, 2.4, 26.0, "Misery Mire", "Vitreous", 0x90, "dw mitt flute ether", "somaria", 7, "c6", -1),
    ("tr", "7", D, 30.0, 1.2, "Turtle Rock", "Trinexx", 0xA4, "edm dw mitt hammer quake somaria", "fire icerod", 12, "c7", 0),
    ("gt", "GT", D, 18.6, 1.4, "Ganon's Tower", "Agahnim", 0x0D, "edm dw cryst7", "", 13, "", 0),
]
# chests in each dungeon (room, mask, name); key drops left out (the randomizer's pot shuffle)
CHESTS = {
    "hc": [(0x71, 0x10, "Boomerang chest"), (0x72, 0x10, "Map chest"), (0x80, 0x10, "Zelda's cell"), (0x32, 0x10, "Dark cross"),
           (0x11, 0x10, "Secret room left"), (0x11, 0x20, "Secret room middle"), (0x11, 0x40, "Secret room right")],
    "ep": [(0xA8, 0x10, "Compass"), (0xA9, 0x10, "Big chest: Bow"), (0xB9, 0x10, "Cannonball room"), (0xB8, 0x10, "Big Key"), (0xAA, 0x10, "Map")],
    "dp": [(0x73, 0x10, "Big chest: Power Glove"), (0x73, 0x400, "Torch: dash into it"), (0x74, 0x10, "Map"), (0x85, 0x10, "Compass"), (0x75, 0x10, "Big Key")],
    "th": [(0x87, 0x400, "Basement cage"), (0x77, 0x10, "Map"), (0x87, 0x10, "Big Key"), (0x27, 0x20, "Compass"), (0x27, 0x10, "Big chest: Moon Pearl")],
    "ct": [(0xE0, 0x10, "First room"), (0xD0, 0x10, "Dark maze")],
    "pd": [(0x09, 0x10, "Shooter room"), (0x2A, 0x20, "Arena bridge"), (0x0A, 0x10, "Stalfos basement"), (0x3A, 0x10, "Big Key"), (0x2A, 0x10, "Arena ledge"),
           (0x2B, 0x10, "Map"), (0x1A, 0x20, "Compass"), (0x6A, 0x10, "Dark basement left"), (0x6A, 0x20, "Dark basement right"),
           (0x19, 0x10, "Dark maze top"), (0x19, 0x20, "Dark maze bottom"), (0x1A, 0x10, "Big chest: Hammer"), (0x1A, 0x40, "Harmless hellway")],
    "sp": [(0x28, 0x10, "Entrance"), (0x37, 0x10, "Map"), (0x36, 0x10, "Big chest: Hookshot"), (0x46, 0x10, "Compass"), (0x35, 0x10, "Big Key"),
           (0x34, 0x10, "West chest"), (0x76, 0x10, "Flooded room left"), (0x76, 0x20, "Flooded room right"), (0x66, 0x10, "Waterfall room")],
    "sw": [(0x67, 0x10, "Compass"), (0x58, 0x20, "Map"), (0x58, 0x10, "Big chest: Fire Rod"), (0x57, 0x20, "Pot prison"), (0x68, 0x10, "Pinball room"),
           (0x57, 0x10, "Big Key"), (0x59, 0x10, "Bridge room")],
    "tt": [(0xDB, 0x20, "Big Key"), (0xDB, 0x10, "Map"), (0xDC, 0x10, "Compass"), (0xCB, 0x10, "Ambush chest"), (0x65, 0x10, "Attic"),
           (0x44, 0x10, "Big chest: Titan's Mitt"), (0x45, 0x10, "Blind's cell")],
    "ip": [(0x2E, 0x10, "Compass"), (0x7E, 0x10, "Freezor chest"), (0x9E, 0x10, "Big chest: Blue Mail"), (0xAE, 0x10, "Iced T room"),
           (0x5F, 0x10, "Spike room"), (0x1F, 0x10, "Big Key"), (0x3F, 0x10, "Map")],
    "mm": [(0xC3, 0x10, "Big chest: Cane of Somaria"), (0xC3, 0x20, "Map"), (0xC2, 0x10, "Main lobby"), (0xA2, 0x10, "Bridge chest"),
           (0xB3, 0x10, "Spike chest"), (0xC1, 0x10, "Compass"), (0xD1, 0x10, "Big Key")],
    "tr": [(0xD6, 0x10, "Compass"), (0xB7, 0x10, "Roller room left"), (0xB7, 0x20, "Roller room right"), (0xB6, 0x10, "Chain chomps"),
           (0x14, 0x10, "Big Key"), (0x24, 0x10, "Big chest: Mirror Shield"), (0x04, 0x10, "Crystaroller room"),
           (0xD5, 0x80, "Eye bridge bottom left"), (0xD5, 0x40, "Eye bridge bottom right"), (0xD5, 0x20, "Eye bridge top left"), (0xD5, 0x10, "Eye bridge top right")],
    "gt": [(0x8C, 0x20, "Hope room left"), (0x8C, 0x40, "Hope room right"), (0x8D, 0x10, "Tile room"), (0x9D, 0x10, "Compass room"), (0x9D, 0x20, "Compass room"),
           (0x9D, 0x40, "Compass room"), (0x9D, 0x80, "Compass room"), (0x7B, 0x10, "DMs room"), (0x7B, 0x20, "DMs room"), (0x7B, 0x40, "DMs room"),
           (0x7B, 0x80, "DMs room"), (0x8B, 0x10, "Map"), (0x7D, 0x10, "Firesnake room"), (0x7C, 0x10, "Randomizer room"), (0x7C, 0x20, "Randomizer room"),
           (0x7C, 0x40, "Randomizer room"), (0x7C, 0x80, "Randomizer room"), (0x8C, 0x80, "Bob's chest"), (0x8C, 0x10, "Big chest: Red Mail"),
           (0x1C, 0x20, "Big Key room"), (0x1C, 0x40, "Big Key room"), (0x1C, 0x10, "Big Key"), (0x3D, 0x10, "Mini Helmasaur room"),
           (0x3D, 0x20, "Mini Helmasaur room"), (0x3D, 0x40, "Before Moldorm"), (0x4D, 0x10, "Validation chest")],
}
# rooms per floor, from art/floors.py (door randomizer tables); rooms the tables don't place are put by hand
FLOOR_FIX = {"sw": {0x59: -1, 0x49: -1, 0x39: -1, 0x29: -1}, "dp": {0x63: 1, 0x53: 1, 0x43: 1, 0x33: 1}, "ep": {0xC8: 0},
             "ip": {0x9E: -4, 0x9F: -4, 0xAE: -4, 0xAF: -4, 0xBE: -5, 0xBF: -5, 0xCE: -6, 0xDE: -7}, "tr": {0xA4: -2},
             "tt": {0xAC: -1}, "pd": {0x5A: -1}, "mm": {0x90: -3}, "ct": {0x20: 5}, "gt": {0x4C: 3, 0x1D: -2, 0x0D: 4},
             "sp": {0x06: -2}, "hc": {}, "th": {}}

# ------------------------------------------------------------------ hints (key items, vanilla places)
HINTS = [
    ("KEY ITEMS", [
        ("lamp", "Lamp", "In the chest in Link's House, or Hyrule Castle's first chest if you missed it.", "house"),
        ("boom", "Boomerang", "Hyrule Castle's basement, the chest guarded by the blue soldier.", "hc"),
        ("bow", "Bow", "Eastern Palace's big chest.", "ep"),
        ("boots", "Pegasus Boots", "Sahasrahla, once you have the Pendant of Courage.", "sahas"),
        ("book", "Book of Mudora", "The library in south Kakariko: dash into the bookcase.", "library"),
        ("glove", "Power Glove", "Desert Palace's big chest.", "dp"),
        ("mirror", "Magic Mirror", "The lost old man on Death Mountain.", "oldman"),
        ("pearl", "Moon Pearl", "Tower of Hera's big chest.", "th"),
        ("flippers", "Zora's Flippers", "King Zora sells them for 500 rupees.", "zora"),
        ("mushroom", "Mushroom", "The middle of the Lost Woods.", "mush"),
        ("powder", "Magic Powder", "The potion shop, after you leave the Mushroom with the old woman.", "witch"),
        ("net", "Bug-Catching Net", "The sick boy in Kakariko, once you have a bottle.", "kid"),
        ("hammer", "Magic Hammer", "Palace of Darkness's big chest.", "pd"),
        ("hook", "Hookshot", "Swamp Palace's big chest.", "sp"),
        ("fire", "Fire Rod", "Skull Woods' big chest.", "sw"),
        ("mitt", "Titan's Mitt", "Thieves' Town's big chest.", "tt"),
        ("icerod", "Ice Rod", "The cave east of Lake Hylia, behind a bombable wall.", "icerod"),
        ("shovel", "Shovel", "The flute boy in the Dark World's haunted grove.", "stumpy"),
        ("flute", "Flute", "Dig in the Light World's haunted grove with the Shovel.", "flute"),
        ("somaria", "Cane of Somaria", "Misery Mire's big chest.", "mm"),
        ("byrna", "Cane of Byrna", "The spike cave on the Dark World's mountain.", "spike"),
        ("cape", "Magic Cape", "King's Tomb in the graveyard: dash in after moving the dark rocks.", "tomb"),
        ("quake", "Quake", "Throw a rock into the catfish's pond.", "catfish"),
        ("ether", "Ether", "The tablet at the top of Death Mountain.", "ether"),
        ("bombos", "Bombos", "The tablet south of the desert.", "bombos"),
        ("msword", "Master Sword", "The pedestal in the Lost Woods, with all three pendants.", "pedestal"),
    ]),
    ("UPGRADES", [
        ("tsword", "Tempered Sword", "The smiths, once you bring the lost one back from the Dark World.", "smith"),
        ("silvers", "Silver Arrows", "The pyramid fairy, with crystals 5 and 6.", "pfairy"),
        ("half", "Half magic", "The magic bat's cave, with the Hammer and Magic Powder.", "bat"),
        ("bmail", "Blue Mail", "Ice Palace's big chest.", "ip"),
        ("rmail", "Red Mail", "Ganon's Tower's big chest.", "gt"),
        ("mshield", "Mirror Shield", "Turtle Rock's big chest.", "tr"),
    ]),
    ("BOTTLES", [
        ("bottle1", "Bottle merchant", "Kakariko: 100 rupees.", "bottle"),
        ("bottle2", "Under the bridge", "The man by the fire, with the Flippers.", "hobo"),
    ]),
]

# ------------------------------------------------------------------ missable achievements (RetroAchievements set, game 355)
# id, name, what, where, rule, tip. rule decides the state in main.lua.
MISS = [
    ("lightning", "Lightning Link", "Catch the running man in Kakariko", "Kakariko", "beforeMS",
     "Dash into the running man with the Boots. Gone once you pull the Master Sword: guards fill the village."),
    ("granny", "Granny's Coming Along For the Ride", "Turn the old lady into a fairy and catch her", "Kakariko", "beforeMS",
     "Sprinkle Magic Powder on the old lady, then catch her with the Bug Net. Gone once you pull the Master Sword."),
    ("caper", "Castle Caper", "Open every chest in Hyrule Castle and the sewers", "Hyrule Castle", "caper",
     "Lost once Agahnim is beaten: the castle closes."),
    ("toppo", "Toppo the Line Thief", "Make Toppo drop an item", "Lost Woods", "beforeAga",
     "Hit the thief in the Lost Woods' grass. He stops appearing after Agahnim."),
    ("shield", "Magical Shield", "Get the Red Shield without buying it", "Waterfall of Wishing", "shield",
     "Throw your shield into the Waterfall of Wishing (needs Flippers). Buying one in a shop loses it."),
    ("kiki", "Monkey Business", "Mirror Kiki into the Light World while she follows you", "Palace of Darkness", "beforePD",
     "Pay Kiki to follow you, then use the Mirror before you reach the palace."),
    ("cape", "A Cape Not Just For Titans", "Before getting the Titan's Mitt", "Thieves' Town", "beforeMitt",
     "Do it before you open Thieves' Town's big chest."),
    ("trap", "It's a Trap!", "While the maiden follows you in Thieves' Town", "Thieves' Town", "beforeBlind",
     "Only while the maiden follows you, before Blind."),
    ("princess", "Well Excuuuuuuse Me, Princess!", "Beat Turtle Rock before any other Dark World boss", "Turtle Rock", "trFirst",
     "Beat Trinexx before any other Dark World boss."),
    ("jack", "Jack of All Trades", "Never temper the Master Sword", "Smiths", "noTemper",
     "Don't take the smiths' Tempered Sword before Ganon's Tower is beaten."),
    ("drink", "Link's Not Old Enough To Drink", "Beat the game without picking up a bottle", "", "noBottle",
     "Never buy or take a bottle."),
]
# boss challenges: dungeon, name, condition (each also has a no-damage "Bested" one)
BOSSES = [
    ("ep", "Toying with the Red Knight", "Five Armos with arrows, the red one with the Boomerang only"),
    ("dp", "Worm Kebabs", "All three Lanmolas with arrows only"),
    ("th", "Gone in 20 Seconds", "Moldorm in 20 seconds, Fighter's Sword, no Hammer"),
    ("ct", "You Really Bug Me Out", "Agahnim without drawing your sword"),
    ("pd", "Mallet and Skewer", "Hammer the mask, finish with a silver arrow"),
    ("sp", "I Only Have Ice For You", "Arrghus' last phase with the Ice Rod only"),
    ("sw", "Oprah's Dramatic Gift Reveal", "Finish Mothula with the Good Bee"),
    ("tt", "Cane You See Me Now?", "Blind with the Cane of Somaria only"),
    ("ip", "Kholdstare into the Flames", "Kholdstare with the Fire Rod only"),
    ("mm", "A Bomb for Sore Eyes, An Arrow for the Star Pupil", "Small eyes with bombs, big eye with arrows"),
    ("tr", "Elemental Master", "Ice Rod on the fire head, Fire Rod on the ice head, Hammer the rest"),
    ("gt", "Bringing a Hammer to a Magic Fight", "Agahnim again with no sword or Bug Net"),
]

# ------------------------------------------------------------------ quest steps
QUEST = [
    ("zelda", "Rescue Zelda from the castle", "Hyrule Castle", "hc", "Take Zelda from the cell under the castle to the Sanctuary.", ""),
    ("pG", "Pendant of Courage", "Eastern Palace", "ep", "The Eastern Palace is east of the castle. The Bow in its big chest beats the Armos Knights.", ""),
    ("pB", "Pendant of Power", "Desert Palace", "dp", "Get the Book of Mudora from the library (dash with the Boots) and read the desert's stone.", ""),
    ("pR", "Pendant of Wisdom", "Tower of Hera", "th", "Lift the rock north of Kakariko with the Power Glove, follow the old man through the dark cave (Lamp), then mirror up to the tower.", ""),
    ("ms", "Pull the Master Sword", "Lost Woods", "pedestal", "Take all three pendants to the pedestal in the Lost Woods.", ""),
    ("aga", "Defeat Agahnim", "Castle Tower", "ct", "Cut the barrier at the castle's top with the Master Sword.", ""),
    ("c1", "Crystal: Palace of Darkness", "Dark World", "pd", "Pay the monkey Kiki to open the palace, east of the pyramid.", "dw"),
    ("c2", "Crystal: Swamp Palace", "Dark World", "sp", "Open the floodgate in the Light World first, then drain the swamp.", "dw"),
    ("c3", "Crystal: Skull Woods", "Dark World", "sw", "Drop through the holes in the skull woods.", "dw"),
    ("c4", "Crystal: Thieves' Town", "Dark World", "tt", "The statue in the village of outcasts.", "dw"),
    ("c5", "Crystal: Ice Palace", "Dark World", "ip", "Swim to the island in the dark lake, Titan's Mitt for the rocks.", "dw"),
    ("c6", "Crystal: Misery Mire", "Dark World", "mm", "Fly to the desert with the Flute, mirror over and use Ether at the entrance.", "dw"),
    ("c7", "Crystal: Turtle Rock", "Dark World", "tr", "Quake opens the stone at the top of the east mountain, ride the Cane of Somaria.", "dw"),
    ("gt", "Climb Ganon's Tower", "Dark World", "gt", "Seven crystals open the tower on the dark mountain.", "dw"),
    ("ganon", "Defeat Ganon", "Pyramid", "pyramid", "Silver arrows and a strong sword.", "dw"),
]


def lua(v, ind=""):
    if isinstance(v, bool): return "true" if v else "false"
    if v is None: return "nil"
    if isinstance(v, (int, float)): return repr(round(v, 3)) if isinstance(v, float) else str(v)
    if isinstance(v, str): return json.dumps(v, ensure_ascii=False)
    if isinstance(v, (list, tuple)): return "{" + ", ".join(lua(x) for x in v) + "}"
    if isinstance(v, dict):
        return "{" + ", ".join("%s = %s" % (k, lua(x)) for k, x in v.items()) + "}"
    raise TypeError(v)


def main():
    floors = json.load(open(os.path.join(HERE, "floors.json")))
    out = ["-- A Link to the Past companion data. Generated by art/data.py: edit that file, not this one.",
           "local M = {}"]
    out.append("M.places = {")
    for p in P:
        out.append("  " + lua(p) + ",")
    out.append("}")
    out.append("M.dungeons = {")
    for (did, num, w, x, y, name, boss, broom, need, bneed, idx, rew, ef) in DUN:
        fl = {int(r): f for r, f in floors[did.upper()]["floors"].items()}
        for r, f in FLOOR_FIX.get(did, {}).items(): fl[r] = f
        rooms = sorted(fl.items())
        ch = [{"room": r, "mask": m, "name": n} for r, m, n in CHESTS.get(did, [])]
        out.append("  " + lua(dict(id=did, num=num, w=w, x=x, y=y, name=name, boss=boss, bossRoom=broom, need=need, bossNeed=bneed,
                                   idx=idx, reward=rew, rooms=[[r, f] for r, f in rooms], chests=ch)) + ",")
    out.append("}")
    out.append("M.hints = {")
    for cat, rows in HINTS:
        out.append("  {title = %s, rows = {" % lua(cat))
        for k, n, t, where in rows:
            out.append("    " + lua(dict(key=k, name=n, text=t, where=where)) + ",")
        out.append("  }},")
    out.append("}")
    out.append("M.miss = {")
    for m in MISS:
        out.append("  " + lua(dict(zip(("id", "name", "what", "where", "rule", "tip"), m))) + ",")
    out.append("}")
    out.append("M.bosses = {")
    for d, n, c in BOSSES:
        out.append("  " + lua(dict(dun=d, name=n, what=c)) + ",")
    out.append("}")
    out.append("M.quest = {")
    for q in QUEST:
        out.append("  " + lua(dict(zip(("id", "name", "where", "go", "how", "gate"), q))) + ",")
    out.append("}")
    out.append("return M")
    open(os.path.join(HERE, "..", "data.lua"), "w").write("\n".join(out) + "\n")
    print("ok data.lua", len(P), "places")


if __name__ == "__main__":
    main()
