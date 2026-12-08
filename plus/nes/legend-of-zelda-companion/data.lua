-- Names and guide notes. Places and contents come from the cartridge (rom.lua); this file only names
-- them and adds the walkthrough knowledge the cartridge can't tell (what a boss needs, how to get in).
local M = {}

M.ITEM = {
  [0x00] = "Bombs", [0x01] = "Wooden sword", [0x02] = "White sword", [0x03] = "Magical sword", [0x04] = "Food",
  [0x05] = "Recorder", [0x06] = "Blue candle", [0x07] = "Red candle", [0x08] = "Arrows", [0x09] = "Silver arrow",
  [0x0A] = "Bow", [0x0B] = "Magic key", [0x0C] = "Raft", [0x0D] = "Ladder", [0x0E] = "Triforce",
  [0x0F] = "5 rupees", [0x10] = "Magic rod", [0x11] = "Book of magic", [0x12] = "Blue ring", [0x13] = "Red ring",
  [0x14] = "Power bracelet", [0x15] = "Letter", [0x16] = "Compass", [0x17] = "Dungeon map", [0x18] = "Rupee",
  [0x19] = "Key", [0x1A] = "Heart container", [0x1B] = "Triforce piece", [0x1C] = "Magical shield",
  [0x1D] = "Boomerang", [0x1E] = "Magic boomerang", [0x1F] = "Blue potion", [0x20] = "Red potion",
  [0x21] = "Clock", [0x22] = "Heart", [0x23] = "Fairy",
}
-- Items worth a line on the compass / hints (the rest are rupees, hearts and the like).
M.KEY_ITEM = {
  [0x09] = true, [0x0A] = true, [0x0B] = true, [0x0C] = true, [0x0D] = true, [0x05] = true, [0x07] = true,
  [0x10] = true, [0x11] = true, [0x13] = true, [0x14] = true, [0x1D] = true, [0x1E] = true, [0x1A] = true,
  [0x1B] = true, [0x0E] = true,
}

M.TRIGGER = {
  [1] = "Defeat every enemy to open the shutters",
  [2] = "Defeat the leader (the enemy that carries the key) to open the shutters",
  [3] = "Defeat the boss to open the doors",
  [4] = "Push the marked block to open the shutters",
  [5] = "Push the marked block to reveal stairs",
  [6] = "A choice inside: money or life",
  [7] = "Defeat every enemy and the item appears",
}

M.DOOR_TEXT = {
  bomb = "bombable wall (bomb it to make a door)", ["false"] = "fake wall: walk straight through it",
  locked = "locked door (costs a key)", shutter = "shutter (opens when the room is cleared)",
}

-- What an overworld cave holds, by the value the cartridge stores for the room (attribute B >> 2).
M.CAVE = {
  [0x10] = { name = "Wooden sword cave", kind = "sword" },
  [0x11] = { name = "Take any one you want", kind = "heart", note = "Pick the heart container (or a red potion)" },
  [0x12] = { name = "White sword cave", kind = "sword", note = "Needs 5 heart containers" },
  [0x13] = { name = "Magical sword cave", kind = "sword", note = "Needs 12 heart containers" },
  [0x14] = { name = "Take any road: warp stairs", kind = "warp", note = "Stairs to the other warp caves" },
  [0x15] = { name = "Old man's hint", kind = "hint" },
  [0x16] = { name = "Money making game", kind = "money", note = "Bet 10 rupees" },
  [0x17] = { name = "Pay me for the door repair", kind = "money", note = "Costs 20 rupees: nothing to gain here" },
  [0x18] = { name = "Old woman's letter", kind = "item", note = "Show the letter to the old woman in a potion shop" },
  [0x19] = { name = "Old man's hint", kind = "hint" },
  [0x1A] = { name = "Potion shop", kind = "shop", note = "Sells only after you show the letter" },
  [0x1B] = { name = "Pay for a hint", kind = "hint" },
  [0x1C] = { name = "Pay for a hint", kind = "hint" },
  [0x1D] = { name = "Shop", kind = "shop" }, [0x1E] = { name = "Shop", kind = "shop" },
  [0x1F] = { name = "Shop", kind = "shop" }, [0x20] = { name = "Shop", kind = "shop" },
  [0x21] = { name = "Secret money", kind = "money", note = "It's a secret to everybody: free rupees" },
  [0x22] = { name = "Secret money", kind = "money", note = "It's a secret to everybody: free rupees" },
  [0x23] = { name = "Secret money", kind = "money", note = "It's a secret to everybody: free rupees" },
}

M.HOW = {
  wall = "Bomb the cracked rock face",
  bush = "Burn the bush with a candle",
  rock = "Push the rock up or down (needs the power bracelet)",
  grave = "Push the grave up or down",
  armos = "Touch the armos statue",
  flute = "Play the recorder on this screen",
}

-- First quest walkthrough knowledge, per level: how to get in, what the boss needs, what's inside.
M.LEVEL_Q1 = {
  [1] = { name = "Eagle", needs = {}, boss = "Aquamentus", tips = "No special items needed. The bow is in a cellar here." },
  [2] = { name = "Moon", needs = {}, boss = "Dodongos", bossNeeds = { "bombs" }, tips = "Dodongos must swallow bombs: bring some." },
  [3] = { name = "Manji", needs = {}, boss = "Manhandla", tips = "Bombs help. The raft is here." },
  [4] = { name = "Snake", needs = { "raft" }, boss = "Gleeok (2 heads)", tips = "Sail from the dock with the raft. The ladder is here." },
  [5] = { name = "Lizard", needs = {}, boss = "Digdogger", bossNeeds = { "recorder" }, tips = "Reach it through the Lost Hills: go up four times. The recorder is here and shrinks Digdogger." },
  [6] = { name = "Dragon", needs = { "ladder" }, boss = "Gohma", bossNeeds = { "bow", "arrows" }, tips = "Cross the river with the ladder. Gohma's eye needs arrows. The magic rod is here." },
  [7] = { name = "Demon", needs = { "recorder" }, boss = "Aquamentus", tips = "Play the recorder at the lake to drain it. Bring food for the hungry Goriya. The red candle is here." },
  [8] = { name = "Lion", needs = { "candle" }, boss = "Gleeok (4 heads)", tips = "Burn the marked bush to find the stairs. The book and the magic key are here." },
  [9] = { name = "Death Mountain", needs = { "triforce8" }, boss = "Ganon", bossNeeds = { "silver" }, tips = "Bomb into Spectacle Rock with all 8 triforce pieces. Ganon dies only to the silver arrow." },
}

M.NEED_TEXT = {
  raft = "the raft", ladder = "the ladder", recorder = "the recorder", candle = "a candle", bombs = "bombs",
  bow = "the bow", arrows = "arrows", silver = "the silver arrow", triforce8 = "all 8 triforce pieces",
  hearts5 = "5 heart containers", hearts12 = "12 heart containers", letter = "the letter", bracelet = "the power bracelet",
}

return M
