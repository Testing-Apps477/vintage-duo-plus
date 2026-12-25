-- The Legend of Zelda: Ocarina of Time (N64, USA 1.0) companion: the world map with what's left to find, a live
-- picture of the area you're in seen from above, dungeon floors and chests, a compass to what you can do now, the item
-- and equipment pages (tap to put an item on C, or to change boots and tunic), the quest, songs, missable achievements
-- and hints.
--
-- The art is the game's own, read from the player's cartridge while the pack runs: the pause menu's stone pages, the
-- item icons, the world map and each area's ground. None of it is in the pack. Addresses: see NOTES.md.

local D = pack.require("data")
local T = pack.require("text")

local ROM = 0xB0000000
local S = 0x8011A5D0    -- the save
local PL = 0x801C84A0   -- what is being played (the scene, its flags, the pause menu)
local LINK = 0x801DAA30
local GAME = 0x801C6E90 -- the game's tuning values, which hold how Link moves in his boots

local function u8(a) return mem.u8(a) end
local function u16(a) return mem.u16(a) end
local function u32(a) return mem.u32(a) end
local function s16(a) local v = mem.u16(a) return v >= 0x8000 and v - 0x10000 or v end
local function f32(a) return (string.unpack(">f", mem.read(a, 4))) end

local floor, max, min = math.floor, math.max, math.min
local function px(n) return string.format("%dpx", floor(n + 0.5)) end
local function join(t, s) return table.concat(t, s or ", ") end

local tick = 0
local NOTE_TICKS = 12 -- 3 seconds at tickHz 4
local note = { text = "", bad = false, till = 0 }
local function say(text, bad) note.text, note.bad, note.till = text, bad or false, tick + NOTE_TICKS end

-- ================================================================== pictures from the cartridge
-- Each is made once and remembered by its key; the app may drop one it hasn't shown for a while, and then it is made
-- again. `work` keeps the costly ones to about one a tick.
local keys, spent = {}, 0
local WORK = 400000
local function picture(id, cost, make)
  local k = keys[id]
  if k and gfx.has(k) then return k end
  if spent > 0 and spent + cost > WORK then return "" end
  spent = spent + cost
  k = make()
  keys[id] = k
  return k
end

local ICONS, ICONS24, WORLD, NAMES = 0x7BBE70, 0x844710, 0x84FB10, 0x85D840
local function icon(n)
  if not n or n < 0 or n > 89 then return "" end
  return picture("i" .. n, 2100, function() return gfx.texture { data = ROM + ICONS + n * 0x1000, format = "rgba32", width = 32, height = 32 } end)
end
local function icon24(n)
  if not n or n < 0 then return "" end
  return picture("q" .. n, 1300, function() return gfx.texture { data = ROM + ICONS24 + n * 0x900, format = "rgba32", width = 24, height = 24 } end)
end

-- The pause menu's pages: 15 stone tiles of 80 x 32 each, five down, then across. The titles are in another file.
local PAGES = {
  item = { 0x1008C80, 0x61DC0, 0x6B3C0, 0x749C0, 0x7DFC0, 0x1009680, 0x627C0, 0x6BDC0, 0x753C0, 0x7E9C0, 0x100A080, 0x631C0, 0x6C7C0, 0x75DC0, 0x7F3C0 },
  equip = { 0x5C3C0, 0x5FFC0, 0x695C0, 0x72BC0, 0x7C1C0, 0x1008280, 0x609C0, 0x69FC0, 0x735C0, 0x7CBC0, 0x5CDC0, 0x613C0, 0x6A9C0, 0x73FC0, 0x7D5C0 },
  map = { 0x5D7C0, 0x63BC0, 0x6D1C0, 0x767C0, 0x7FDC0, 0x100AA80, 0x645C0, 0x6DBC0, 0x771C0, 0x807C0, 0x5E1C0, 0x64FC0, 0x6E5C0, 0x77BC0, 0x811C0 },
  quest = { 0x100B480, 0x659C0, 0x6EFC0, 0x785C0, 0x81BC0, 0x100BE80, 0x663C0, 0x6F9C0, 0x78FC0, 0x825C0, 0x100C880, 0x66DC0, 0x703C0, 0x799C0, 0x82FC0 },
  save = { 0x5EBC0, 0x677C0, 0x70DC0, 0x7A3C0, 0x839C0, 0x100D280, 0x681C0, 0x717C0, 0x7ADC0, 0x843C0, 0x5F5C0, 0x68BC0, 0x721C0, 0x7B7C0, 0x84DC0 },
}
local TINT = { -- the game's own colours for them: edge, middle, middle, edge
  item = { { 10, 50, 80 }, { 70, 100, 130 }, { 70, 100, 130 }, { 10, 50, 80 } },
  equip = { { 10, 50, 40 }, { 90, 100, 60 }, { 90, 100, 60 }, { 10, 50, 40 } },
  map = { { 80, 40, 40 }, { 140, 60, 60 }, { 140, 60, 60 }, { 80, 40, 40 } },
  quest = { { 80, 80, 50 }, { 120, 120, 70 }, { 120, 120, 70 }, { 80, 80, 50 } },
  hints = { { 60, 60, 66 }, { 110, 110, 116 }, { 110, 110, 116 }, { 60, 60, 66 } },
}
local names -- the titles' file, unpacked while pages are being made
local function tile(page, i)
  local o = PAGES[page][i]
  if o < 0x1000000 then return ROM + ICONS + o, 0 end
  names = names or yaz0(ROM + NAMES)
  return names, o - 0x1000000
end

local function pageArt(page) -- a whole page with its title, 512 x 341
  return picture("page_" .. page, 270000, function()
    local parts = {}
    for i = 1, 15 do
      local data, offset = tile(page, i)
      parts[i] = { x = (i - 1) // 5 * 80, y = (i - 1) % 5 * 32, w = 80, h = 32, data = data, offset = offset }
    end
    return gfx.texture { data = 0, format = "ia8", width = 240, height = 160, parts = parts, tint = TINT[page],
      frame = { width = 512, height = 341, src = { 0, 0, 0, 0 }, dst = { 0, 0, 0, 0 } } }
  end)
end
local function frameArt(color, w, h) -- the untitled page's border, around a panel of any size
  return picture("fr_" .. color .. w .. "x" .. h, w * h + 42000, function()
    local parts = {}
    for i = 1, 5 do
      parts[i] = { x = 0, y = (i - 1) * 32, w = 62, h = 32, stride = 80, data = (tile("save", i)) }
      parts[i + 5] = { x = 62, y = (i - 1) * 32, w = 62, h = 32, stride = 80, sx = 18, data = (tile("save", i + 10)) }
    end
    return gfx.texture { data = 0, format = "ia8", width = 124, height = 160, parts = parts, tint = TINT[color],
      frame = { width = w, height = h, src = { 8, 20, 8, 9 }, dst = { 9, 12, 9, 9 } } }
  end)
end
local function stoneArt(color) -- a piece of plain stone for buttons
  return picture("st_" .. color, 12000, function()
    local t, tint = TINT[color], {}
    for i = 1, 3 do tint[i] = min(255, floor(t[2][i] * 1.35)) end
    local parts = {}
    for i = 1, 3 do
      local y0, y1 = max(62, i * 32), min(132, i * 32 + 32)
      parts[i] = { x = 0, y = y0 - 62, w = 66, h = y1 - y0, stride = 80, sx = 12, sy = y0 - i * 32, data = (tile("map", 6 + i)) }
    end
    return gfx.texture { data = 0, format = "ia8", width = 66, height = 70, parts = parts, tint = { tint } }
  end)
end
local function worldArt()
  return picture("world", 330000, function()
    local f = yaz0(ROM + WORLD)
    return gfx.texture { data = f, format = "ci8", palette = f:sub(0x6C01, 0x6E00), width = 216, height = 128,
      frame = { width = 640, height = 379, src = { 0, 0, 0, 0 }, dst = { 0, 0, 0, 0 } } }
  end)
end

-- ---- the ground of an area, seen from above
local GROUND = { -- one colour per ground material of the game
  { 150, 118, 72 }, { 214, 186, 120 }, { 138, 132, 122 }, { 180, 110, 110 }, { 70, 130, 170 }, { 50, 100, 160 }, { 86, 128, 52 }, { 200, 80, 30 },
  { 104, 146, 62 }, { 140, 100, 60 }, { 156, 104, 58 }, { 150, 118, 72 }, { 170, 210, 230 }, { 150, 50, 50 }, { 140, 120, 90 }, { 140, 120, 90 } }
local SCENES = nil -- the table of scene files, found in the unpacked code in RAM
local CODE = 0x800110A0
local held = {} -- the scene file last read
local function sceneFile(s)
  if held.s == s then return held.f end
  local start = u32(CODE + 0xEA440 + s * 0x14)
  -- find the file in the cartridge's file list
  local at = SCENES and SCENES[start]
  if not at then
    SCENES = SCENES or {}
    for i = 900, 1509 do
      local e = ROM + 0x7430 + i * 16
      if u32(e) == start then at = { u32(e + 8), u32(e + 12), u32(e + 4) - start } SCENES[start] = at break end
    end
    if not at then return nil end
  end
  held = { s = s, f = at[2] ~= 0 and yaz0(ROM + at[1]) or mem.read(ROM + at[1], at[3]) }
  return held.f
end

-- { src, w, h (px of the picture), x, z (its top left), u (units per px) }
local pics = {}
local function ground(s, x0, z0, x1, z1, yMin, yMax, tag, wide)
  local id = s .. "_" .. tag
  local p = pics[id]
  if p and gfx.has(p.src) then return p end
  local cost = 560000
  if spent > 0 then return nil end
  spent = spent + cost
  local unpacked = held.s == s
  local f = sceneFile(s)
  if not f or not unpacked then return nil end -- unpacking and drawing are a tick each
  local h = D.scenes[s][5]
  local function at(o, fmt) return (string.unpack(fmt, f, h + o + 1)) end
  local wd, ht = x1 - x0, z1 - z0
  local u = max(wd / (wide or 560), ht / 400, 1)
  local w, hh = max(8, floor(wd / u)), max(8, floor(ht / u))
  p = { x = x0, z = z0, u = u, w = w, h = hh }
  p.src = gfx.relief { data = f, vertCount = at(12, ">H"), verts = at(16, ">I4") & 0xFFFFFF, polyCount = at(20, ">H"), polys = at(24, ">I4") & 0xFFFFFF,
    types = at(28, ">I4") & 0xFFFFFF, waterCount = at(36, ">H"), water = at(40, ">I4") & 0xFFFFFF, x = x0, z = z0, scale = u,
    yMin = yMin, yMax = yMax, width = w, height = hh, colors = GROUND }
  pics[id] = p
  return p
end

-- ================================================================== the save, live
local ITEM_NAME = { [0] = "Deku Sticks", "Deku Nuts", "Bombs", "Fairy Bow", "Fire Arrows", "Din's Fire", "Fairy Slingshot", "Fairy Ocarina", "Ocarina of Time",
  "Bombchus", "Hookshot", "Longshot", "Ice Arrows", "Farore's Wind", "Boomerang", "Lens of Truth", "Magic Beans", "Megaton Hammer", "Light Arrows",
  "Nayru's Love", "Empty Bottle", "Red Potion", "Green Potion", "Blue Potion", "Fairy", "Fish", "Milk", "Ruto's Letter", "Blue Fire", "Bugs", "Big Poe",
  "Half Milk", "Poe", "Weird Egg", "Cucco", "Zelda's Letter", "Keaton Mask", "Skull Mask", "Spooky Mask", "Bunny Hood", "Goron Mask", "Zora Mask",
  "Gerudo Mask", "Mask of Truth", "Sold out", "Pocket Egg", "Pocket Cucco", "Cojiro", "Odd Mushroom", "Odd Potion", "Poacher's Saw", "Broken Sword",
  "Prescription", "Eyeball Frog", "Eye Drops", "Claim Check", "Fire Arrows", "Ice Arrows", "Light Arrows" }
local SLOT_ITEM = { [0] = 0, 1, 2, 3, 4, 5, 6, 8, 9, 10, 12, 13, 14, 15, 16, 17, 18, 19, 20, 20, 20, 20, 0x2D, 0x23 } -- what an empty slot would hold
local SLOT_AGE = { [0] = "c", [3] = "a", [4] = "a", [6] = "c", [9] = "a", [10] = "a", [12] = "c", [14] = "c", [15] = "a", [16] = "a", [22] = "a", [23] = "c" }
local AMMO_SLOT = { [0] = 0, [1] = 1, [2] = 2, [3] = 3, [6] = 6, [8] = 8, [14] = 14 }
local CAP = { bow = { 0, 30, 40, 50 }, bag = { 0, 20, 30, 40 }, sling = { 0, 30, 40, 50 }, stick = { 0, 10, 20, 30 }, nut = { 0, 20, 30, 40 } }

local function readSave()
  local s = mem.read(S, 0xD4)
  local function b(o) return s:byte(o + 1) end
  local function h(o) return (string.unpack(">H", s, o + 1)) end
  local function w(o) return (string.unpack(">I4", s, o + 1)) end
  local v = { adult = w(4) == 0, time = h(0xC), night = w(0x10) ~= 0, maxHp = h(0x2E), hp = h(0x30), magicLevel = b(0x32), magic = b(0x33),
    rupees = h(0x34), double = b(0x3C) ~= 0, defense = b(0x3D) ~= 0, worn = h(0x70), own = h(0x9C), up = w(0xA0), q = w(0xA4), tokens = h(0xD0),
    c = { b(0x69), b(0x6A), b(0x6B) }, cs = { b(0x6C), b(0x6D), b(0x6E) }, item = {}, ammo = {}, dun = {}, keys = {} }
  for i = 0, 23 do v.item[i] = b(0x74 + i) end
  for i = 0, 15 do v.ammo[i] = b(0x8C + i) end
  for i = 0, 19 do v.dun[i] = b(0xA8 + i) end
  for i = 0, 18 do local k = b(0xBC + i) v.keys[i] = k == 0xFF and 0 or k end
  v.scene = u16(PL + 0xA4)
  v.hearts, v.pieces = v.maxHp // 16, v.q >> 28
  local function up(shift, bits) return v.up >> shift & bits end
  v.quiver, v.bag, v.str, v.scale, v.wallet, v.bullets, v.sticks, v.nuts = up(0, 7), up(3, 7), up(6, 7), up(9, 7), up(12, 3), up(14, 7), up(17, 7), up(20, 7)
  v.bottles = 0
  for i = 18, 21 do if v.item[i] ~= 0xFF then v.bottles = v.bottles + 1 end end
  local flags = {}
  function v.has(i) return v.item[i] ~= 0xFF end
  function v.quest(bit) return v.q >> bit & 1 == 1 end
  -- a scene's saved flags, with what has changed since the player came in
  function v.flag(kind, scene, bit)
    local k = kind .. scene
    if not flags[k] then
      local o = kind == "c" and 0 or 12
      flags[k] = u32(S + 0xD4 + scene * 0x1C + o)
      if v.scene == scene then flags[k] = flags[k] | u32(PL + (kind == "c" and 0x1D38 or 0x1D44)) end
    end
    return flags[k] >> bit & 1 == 1
  end
  function v.gs(group, mask) return u8(S + 0xE9C + (group & ~3) + 3 - (group & 3)) & mask ~= 0 end
  function v.event(b) return u16(S + 0xED4 + (b >> 4) * 2) >> (b & 15) & 1 == 1 end
  function v.got(b) return u16(S + 0xEF0 + (b >> 4) * 2) >> (b & 15) & 1 == 1 end
  function v.info(b) return u16(S + 0xEF8 + (b >> 4) * 2) >> (b & 15) & 1 == 1 end
  return v
end

-- ================================================================== what the gear allows
local MED = { forest = 0, fire = 1, water = 2, spirit = 3, shadow = 4, light = 5, emerald = 18, ruby = 19, sapphire = 20 }
local HAVE
HAVE = {
  sword = function(v) return v.own & 1 ~= 0 end,
  swordshield = function(v) return v.own & 1 ~= 0 and v.own & 0x10 ~= 0 end,
  sling = function(v) return v.has(6) end, boom = function(v) return v.has(12) end, bow = function(v) return v.has(3) end,
  bombs = function(v) return v.bag > 0 end, hook = function(v) return v.has(9) end, long = function(v) return v.item[9] == 0xB end,
  hammer = function(v) return v.has(15) end, lens = function(v) return v.has(13) end, din = function(v) return v.has(5) end,
  boomhook = function(v) return v.adult and v.has(9) or not v.adult and v.has(12) end,
  blast = function(v) return v.bag > 0 or v.adult and v.has(15) end,
  fire = function(v) return v.has(5) or v.adult and v.has(4) and v.has(3) or not v.adult and v.has(0) end,
  str1 = function(v) return v.str >= 1 end, str2 = function(v) return v.str >= 2 end, str3 = function(v) return v.str >= 3 end,
  scale1 = function(v) return v.scale >= 1 end, scale2 = function(v) return v.scale >= 2 end,
  dive = function(v) return v.scale >= 2 or v.adult and v.own & 0x2000 ~= 0 end,
  iron = function(v) return v.own & 0x2000 ~= 0 end, hover = function(v) return v.own & 0x4000 ~= 0 end,
  gtunic = function(v) return v.own & 0x200 ~= 0 end, ztunic = function(v) return v.own & 0x400 ~= 0 end,
  mshield = function(v) return v.own & 0x40 ~= 0 end, bottle = function(v) return v.bottles > 0 end, beans = function(v) return v.has(14) or v.ammo[14] > 0 end,
  zl = function(v) return v.quest(12) end, epona = function(v) return v.quest(13) end, saria = function(v) return v.quest(14) end,
  sun = function(v) return v.quest(15) end, time = function(v) return v.quest(16) end, storms = function(v) return v.quest(17) end,
  bolero = function(v) return v.quest(7) end, nocturne = function(v) return v.quest(11) end, requiem = function(v) return v.quest(9) end,
  emerald = function(v) return v.quest(18) end, letter = function(v) return v.event(0x40) end, card = function(v) return v.quest(22) end,
  kz = function(v) return v.event(0x33) end, water = function(v) return v.quest(2) end,
  ruto = function(v) return v.event(0x33) and v.bottles > 0 end,
  gs30 = function(v) return v.tokens >= 30 end, lightarrow = function(v) return v.has(16) end,
  mask_skull = function(v) return v.item[23] == 0x25 end, mask_truth = function(v) return v.item[23] == 0x2B end,
  -- places
  no = function() return false end,
  meadow = function(v) return v.quest(14) or v.quest(6) end,
  crater = function(v) return v.own & 0x200 ~= 0 or v.quest(7) end,
  cross = function(v) return v.quest(13) or v.item[9] == 0xB end,
  waste = function(v) return HAVE.cross(v) and v.quest(22) and (HAVE.long(v) or HAVE.hover(v)) end,
  desert = function(v) return v.quest(9) or HAVE.waste(v) and v.has(13) end,
  desertany = function(v) if v.adult then return HAVE.desert(v) end return v.quest(9) end,
  mill = function(v) return v.adult and v.has(9) or not v.adult and v.has(12) end,
  gycrate = function(v) return v.adult and (HAVE.beans(v) or HAVE.long(v)) or not v.adult and v.has(12) end,
  dmtledge = function(v) return true end,
  volcano = function(v) return HAVE.beans(v) or HAVE.hover(v) end,
  gorontunic = function(v) return v.bag > 0 or v.str >= 1 or v.has(3) end,
  ztunicget = function(v) return v.bottles > 0 end,
  lakeroof = function(v) return v.has(9) or HAVE.beans(v) end,
  gvcrate = function(v) return not v.adult or HAVE.long(v) or HAVE.beans(v) end,
  gfroof = function(v) return HAVE.long(v) or HAVE.hover(v) end,
  gcmaze = function(v) return HAVE.blast(v) or v.str >= 2 end,
  bridge = function(v) return v.q & 0x1F == 0x1F and v.has(16) end,
}
local NEED = {
  sword = "Kokiri Sword", swordshield = "sword and Deku Shield", sling = "Slingshot", boom = "Boomerang", bow = "Fairy Bow", bombs = "Bomb Bag",
  hook = "Hookshot", long = "Longshot", hammer = "Megaton Hammer", lens = "Lens of Truth", din = "Din's Fire", boomhook = "Boomerang or Hookshot",
  blast = "bombs or the hammer", fire = "fire", str1 = "Goron's Bracelet", str2 = "Silver Gauntlets", str3 = "Golden Gauntlets", scale1 = "Silver Scale",
  scale2 = "Golden Scale", dive = "Golden Scale or Iron Boots", iron = "Iron Boots", hover = "Hover Boots", gtunic = "Goron Tunic", ztunic = "Zora Tunic",
  mshield = "Mirror Shield", bottle = "a bottle", beans = "Magic Beans", zl = "Zelda's Lullaby", epona = "Epona's Song", saria = "Saria's Song",
  sun = "Sun's Song", time = "Song of Time", storms = "Song of Storms", bolero = "Bolero of Fire", nocturne = "Nocturne of Shadow",
  requiem = "Requiem of Spirit", emerald = "the Kokiri's Emerald", letter = "Zelda's Letter", card = "Gerudo's Card", kz = "King Zora out of the way",
  water = "the Water Temple beaten", ruto = "Ruto's letter for King Zora", gs30 = "30 Gold Skulltulas", lightarrow = "Light Arrows",
  mask_skull = "Skull Mask", mask_truth = "Mask of Truth", meadow = "Saria's Song", crater = "Goron Tunic", cross = "Epona or the Longshot",
  waste = "Gerudo's Card, Longshot or Hover Boots", desert = "a way over the wasteland, Lens of Truth", desertany = "Requiem of Spirit",
  mill = "Boomerang or Hookshot", gycrate = "Boomerang or Magic Beans", volcano = "Magic Beans or Hover Boots", gorontunic = "bombs",
  ztunicget = "a bottle of blue fire", lakeroof = "Hookshot or Magic Beans", gvcrate = "Longshot or Magic Beans", gfroof = "Longshot or Hover Boots",
  gcmaze = "bombs or the hammer", bridge = "all medallions, Light Arrows", no = "to be an adult",
}
local function missing(v, need, out)
  out = out or {}
  for w in (need or ""):gmatch("%S+") do
    local f = HAVE[w]
    local name = NEED[w] or w
    if f and not f(v) then
      local dup = false
      for _, o in ipairs(out) do if o == name then dup = true end end
      if not dup then out[#out + 1] = name end
    end
  end
  return out
end
local function areaMissing(v, area) local a = D.areas[area] return missing(v, v.adult and a.a or a.c) end

-- ---- places
local SPECIAL = {
  tour = function(v) return v.flag("k", 0x53, 8) or v.flag("k", 0x53, 0x1F) end,
  fish = function(v) return u32(S + 0xEC0) & 0x400 ~= 0 end,
  din = function(v) return v.has(5) end, farore = function(v) return v.has(11) end, nayru = function(v) return v.has(17) end,
  bottle_llr = function(v) return v.info(0xA0) or v.bottles >= 4 end,
  hook = function(v) return v.has(9) end, sun = function(v) return v.quest(15) end, str1 = function(v) return v.str >= 1 end,
  gtunic = function(v) return v.own & 0x200 ~= 0 end, ztunic = function(v) return v.own & 0x400 ~= 0 end,
  bag2 = function(v) return v.bag >= 3 or v.bag == 2 and not v.got(0x11) end,
  bgs = function(v) return u8(S + 0x3E) ~= 0 end, magic = function(v) return v.magicLevel > 0 or u8(S + 0x3A) ~= 0 end,
  magic2 = function(v) return v.double end, scale1 = function(v) return v.scale >= 1 end, scale2 = function(v) return v.scale >= 2 end,
  ruto = function(v) if v.event(0x33) then return true end for i = 18, 21 do if v.item[i] == 0x1B then return true end end return false end,
  firearrow = function(v) return v.has(4) end, icearrow = function(v) return v.has(10) end, card = function(v) return v.quest(22) end,
  defense = function(v) return v.defense end, drain = function(v) return v.event(0x67) or v.event(0x65) end,
  poes = function(v) return u32(S + 0xEBC) >= 1000 end,
}
local function done(p, v)
  local f = p.f
  if not f then return false end
  if f == "c" or f == "k" then return v.flag(f, p.a, p.b) end
  if f == "g" then return v.gs(p.a, p.b) end
  if f == "i" then return v.got(p.a) end
  if f == "e" then return v.event(p.a) end
  if f == "n" then return v.info(p.a) end
  local s = SPECIAL[f]
  return s and s(v) or false
end
local function rightAge(p, v) return p.age == "b" or (p.age == "a") == v.adult end
local function placeMissing(p, v) return missing(v, p.need, areaMissing(v, p.area)) end

local BY, LV, LV_SCENE = {}, {}, {}
for _, p in ipairs(D.places) do BY[p.id] = p end
for _, l in ipairs(D.levels) do
  LV[l.id] = l
  LV_SCENE[l.scene] = l
  if l.bossScene >= 0 then LV_SCENE[l.bossScene] = l end
end
LV_SCENE[0x0A], LV_SCENE[0x0E], LV_SCENE[0x0F], LV_SCENE[0x1A] = LV.ganon, LV.ganon, LV.ganon, LV.ganon
LV_SCENE[0x44] = nil

local function beaten(l, v)
  local r = l.reward
  if MED[r] then return v.quest(MED[r]) end
  if r == "lens" then return v.has(13) end
  if r == "iron" then return v.own & 0x2000 ~= 0 end
  if r == "icearrow" then return v.has(10) end
  return false
end
local function itemDone(l, it, v)
  if it.k == "g" then return v.gs(it.a, it.b) end
  return v.flag(it.k, l.scene, it.b)
end

-- ---- where Link is
local here = { area = "kf", mx = 81, my = 55 }
local COMPASS8 = { [0] = "E", "SE", "S", "SW", "W", "NW", "N", "NE" }
local function towards(dx, dz) return COMPASS8[floor(math.atan(dz, dx) / (math.pi / 4) + 0.5) % 8] end
local function mapSpot(area, s, x, z)
  local a = D.areas[area]
  if s == 0x51 then return 52 + x * 0.0018, 28 + z * 0.0024 end
  local b = D.scenes[s]
  if not b or D.sceneArea[s] ~= area then return a.x, a.y end
  local fx, fz = max(0, min(1, (x - b[1]) / (b[3] - b[1]))) * 2 - 1, max(0, min(1, (z - b[2]) / (b[4] - b[2]))) * 2 - 1
  return a.x + fx * a.hw, a.y + fz * a.hh
end
local function where(v)
  local s = v.scene
  local at = { s = s, x = f32(LINK + 0x24), y = f32(LINK + 0x28), z = f32(LINK + 0x2C), yaw = s16(LINK + 0xB6), room = u8(PL + 0x11CBC) }
  if at.x ~= at.x or math.abs(at.x) > 40000 then at.x, at.y, at.z = 0, 0, 0 end
  at.lv = LV_SCENE[s]
  at.boss = at.lv and at.lv.bossScene == s
  at.out = s >= 0x51 and s <= 0x64
  local area = at.lv and at.lv.area or D.sceneArea[s]
  if area then
    here.area = area
    if at.out then here.mx, here.my = mapSpot(area, s, at.x, at.z)
    elseif at.lv then here.mx, here.my = at.lv.mx, at.lv.my
    else here.mx, here.my = D.areas[area].x, D.areas[area].y end
  end
  at.area, at.mx, at.my = here.area, here.mx, here.my
  at.name = at.lv and at.lv.name or D.sceneName[s] or D.areas[at.area].name
  -- 0 is south (down on the picture) and the angle grows towards the east
  at.turn = string.format("rotate(%ddeg)", floor(180 - at.yaw * 180 / 32768 + 0.5))
  at.faces = towards(math.sin(at.yaw * math.pi / 32768), math.cos(at.yaw * math.pi / 32768))
  return at
end

-- ---- ways between areas: fewest areas first
local NEXT = {}
for k in pairs(D.areas) do NEXT[k] = {} end
for _, l in ipairs(D.links) do table.insert(NEXT[l[1]], l[2]) table.insert(NEXT[l[2]], l[1]) end
local ways = {}
local function way(v, from, to)
  local id = (v.adult and "a" or "c") .. from .. to
  local w = ways[id]
  if w and w.tick == tick then return w end
  local prev, queue = { [from] = from }, { from }
  local i = 1
  while queue[i] do
    local n = queue[i]
    if n == to then break end
    for _, m in ipairs(NEXT[n]) do
      if not prev[m] and (m == to or #areaMissing(v, m) == 0) then prev[m] = n queue[#queue + 1] = m end
    end
    i = i + 1
  end
  w = { tick = tick, n = 99, names = {} }
  if prev[to] then
    local n = to
    while n ~= from do table.insert(w.names, 1, D.areas[n].short) n = prev[n] end
    w.n = #w.names
  end
  ways[id] = w
  return w
end
local WARP = { sfm = { 6, "Minuet" }, dmc = { 7, "Bolero" }, lh = { 8, "Serenade" }, dc = { 9, "Requiem" }, mk = { 10, "Prelude" }, gy = { 11, "Nocturne" } }
-- how far, which way, and a number to sort by
local function route(p, v, at)
  if p.area == at.area then
    if at.out and p.s == at.s then
      local dx, dz = p.x - at.x, p.z - at.z
      local d = math.sqrt(dx * dx + dz * dz)
      if d < 200 then return "Here", "you're on it", d / 1e5 end
      return "Here", max(5, floor(d / 40 / 5 + 0.5) * 5) .. " steps " .. towards(dx, dz), d / 1e5
    end
    return "Here", at.lv and "outside" or (at.out and "in town" or "outside"), 0.5
  end
  local w = way(v, at.area, p.area)
  local warp = WARP[p.area]
  local song = warp and v.quest(warp[1]) and w.n > 1 and ("or the " .. warp[2]) or nil
  if w.n == 99 then return "Far", song or D.areas[p.area].name, song and 1.5 or 99 end
  local names = w.names
  local text = #names <= 2 and join(names) or (names[1] .. " ... " .. names[#names])
  return w.n .. (w.n == 1 and " area" or " areas"), song and (names[1] .. ", " .. song) or text, w.n + (song and -0.5 or 0)
end

-- ---- what can be done right now
local KIND_ICON = { heart = function() return icon24(13) end, gs = function() return icon24(11) end }
local ITEM_ICON = { sword = 59, boxbag = 71, nuts2 = 1, sticks2 = 0, bombbag1 = 77, bombbag2 = 78, gallery_c = 71, gallery_a = 75, letter = 0x23, din = 5, epona = 7,
  bottle_llr = 20, bottle_anju = 20, bottle_ruto = 0x1B, bigpoe = 0x1E, hookshot = 10, hylian = 63, sunsong = 8, bracelet = 80, gtunic = 66, ztunic = 67,
  bigsword = 61, magic = 22, magic2 = 22, farore = 13, nayru = 19, scale1 = 83, scale2 = 84, firearrow = 4, icearrow = 12, card = -1, quiver2 = 76,
  wallet2 = 87, defense = 82, botw_ent = 15, bombs = 2 }
local function placeIcon(p)
  local f = KIND_ICON[p.kind]
  if f then return f() end
  if p.id == "card" then return icon24(10) end
  if p.kind == "shop" then return icon(87) end
  return icon(ITEM_ICON[p.id] or 2)
end
local function levelIcon(l)
  if l.icon >= 0 then return icon24(l.icon) end
  return icon(({ well = 15, ice = 69, gtg = 12, ganon = 18 })[l.id])
end

local function canDo(v, at)
  local list = {}
  for _, p in ipairs(D.places) do
    if p.kind ~= "shop" and rightAge(p, v) and not done(p, v) and #placeMissing(p, v) == 0 then
      local far, dir, n = route(p, v, at)
      if n < 99 then list[#list + 1] = { id = p.id, p = p, name = p.name, note = (p.night and not v.night and "Wait for night. " or "") .. p.how, far = far, dir = dir, n = n } end
    end
  end
  for _, l in ipairs(D.levels) do
    if (l.age == "b" or (l.age == "a") == v.adult) and not beaten(l, v) and #missing(v, l.get, areaMissing(v, l.area)) == 0 and at.lv ~= l then
      local far, dir, n = route(l, v, at)
      local m = missing(v, l.inside)
      if n < 99 then list[#list + 1] = { id = l.id, l = l, name = l.name, note = (tonumber(l.num) and ("Level " .. l.num .. ". ") or "") .. (#m > 0 and ("Inside you need: " .. join(m)) or "You can go in"), far = far, dir = dir, n = n - 0.01 } end
    end
  end
  table.sort(list, function(a, b) if a.n ~= b.n then return a.n < b.n end return a.id < b.id end)
  return list
end

-- ================================================================== the top bar
local function clock(t)
  local m = floor(t * 1440 / 65536)
  local h = m // 60
  return string.format("%d:%02d %s", (h + 11) % 12 + 1, m % 60, h < 12 and "AM" or "PM")
end
local function topBar(v, at, out)
  local hearts = {}
  for i = 1, v.hearts do
    local q = max(0, min(4, (v.hp - (i - 1) * 16 + 3) // 4))
    hearts[i] = { src = "asset:ui/heart" .. q .. ".png" }
  end
  local l = at.lv
  local noting = note.text ~= "" and tick <= note.till
  local full = v.double and 0x60 or 0x30
  out.top = { hearts = hearts, hasMagic = v.magicLevel > 0, magicFull = px(v.double and 96 or 50), magic = px((v.double and 94 or 48) * min(1, v.magic / full)),
    rupees = tostring(v.rupees), rupeeFull = v.rupees >= ({ 99, 200, 500, 500 })[v.wallet + 1],
    countIcon = l and l.map >= 0 and icon24(17) or icon24(11), count = tostring(l and l.map >= 0 and (v.keys[l.map] or 0) or v.tokens),
    place = at.boss and l.boss or at.name,
    sub = l and ((tonumber(l.num) and "Level " .. l.num or D.areas[l.area].name) .. (at.boss and ", the boss" or ""))
      or ((v.adult and "Adult, " or "Child, ") .. clock(v.time) .. (v.night and ", night" or "")),
    note = note.text, noting = noting, calm = not noting, bad = note.bad }
end

-- ================================================================== MAP
local WM_W, WM_H = 348, 195 -- the map inside its frame
local PIC_W, PIC_H = 190, 131
local MARK = { heart = "+", gs = "S", shop = "$", item = "!" }

local NUDGE = { { 0, 0 }, { 14, 0 }, { -14, 0 }, { 0, -14 }, { 0, 14 }, { 14, -14 }, { -14, -14 }, { 14, 14 }, { -14, 14 } }

-- One marker per kind in an area, moved aside when it would sit on another. 
-- What cannot be had yet is only drawn where there is room. COMPASS and HINTS show the rest.
local function worldMarks(v, at, pin)
  local list, used = {}, {}
  local function free(x, y)
    if x < 8 or y < 8 or x > WM_W - 8 or y > WM_H - 8 or (x > 192 and y > 112) then return false end
    for _, u in ipairs(used) do if math.abs(u[1] - x) < 13 and math.abs(u[2] - y) < 13 then return false end end
    return true
  end
  for _, l in ipairs(D.levels) do
    if l.id ~= "gtg" or v.adult then
      local x, y, on = max(9, min(WM_W - 9, l.mx / 100 * WM_W)), max(9, l.my / 100 * WM_H), pin == l.id
      for i = 1, #NUDGE do
        if free(x + NUDGE[i][1], y + NUDGE[i][2]) then x, y = x + NUDGE[i][1], y + NUDGE[i][2] break end
      end
      used[#used + 1] = { x, y }
      list[#list + 1] = { id = l.id, l = px(x), t = px(y), text = l.num, k_level = true, done = beaten(l, v), sel = on, blink = on and tick % 2 == 0 }
    end
  end
  used[#used + 1] = { at.mx / 100 * WM_W, at.my / 100 * WM_H }
  local groups, order = {}, {}
  for _, p in ipairs(D.places) do
    local on = pin == p.id
    if on or (rightAge(p, v) and not done(p, v) and (p.kind ~= "gs" or p.area == at.area)) then
      local kind = p.hid and "hid" or p.kind
      local key, dim = on and "pin" or p.area .. kind, #placeMissing(p, v) > 0
      local g = groups[key]
      if not g then
        g = { p = p, kind = kind, dim = dim, rank = on and 0 or (dim and 3 or 1) + (p.area == at.area and 0 or 1), on = on, n = #order }
        groups[key], order[#order + 1] = g, g
      elseif g.dim and not dim then g.p, g.dim, g.rank = p, false, g.rank - 2 end
    end
  end
  table.sort(order, function(a, b) if a.rank ~= b.rank then return a.rank < b.rank end return a.n < b.n end)
  for _, g in ipairs(order) do
    local x, y = g.p.mx / 100 * WM_W, g.p.my / 100 * WM_H
    for i = 1, g.on and 1 or g.dim and 1 or #NUDGE do
      local nx, ny = x + NUDGE[i][1], y + NUDGE[i][2]
      if g.on or free(nx, ny) then
        used[#used + 1] = { nx, ny }
        list[#list + 1] = { id = g.p.id, l = px(nx), t = px(ny), text = g.p.hid and "?" or MARK[g.p.kind], ["k_" .. g.kind] = true, sel = g.on, blink = g.on and tick % 2 == 0, dim = g.dim }
        break
      end
    end
  end
  return list
end

-- places the picture so that (x, z) is in the middle where it can be, `u` world units to a dp
local function lay(p, u, x, z, w, h)
  local pw, ph = p.w * p.u / u, p.h * p.u / u
  local l, t = w / 2 - (x - p.x) / u, h / 2 - (z - p.z) / u
  l = pw <= w and (w - pw) / 2 or max(w - pw, min(0, l))
  t = ph <= h and (h - ph) / 2 or max(h - ph, min(0, t))
  return { src = p.src, l = px(l), t = px(t), w = px(pw), h = px(ph) }, function(wx, wz) return l + (wx - p.x) / u, t + (wz - p.z) / u end
end

local function linkOn(o, spot, at, w, h)
  local x, y = spot(at.x, at.z)
  o.link = x > -4 and y > -4 and x < w + 4 and y < h + 4
  o.linkL, o.linkT, o.linkR = px(x - 8), px(y - 9), at.turn
end

-- the picture under the map: the area Link is in, or the pinned place's
local function areaPicture(v, at, s, x, z, own, pin)
  local b = D.scenes[s]
  if not b then return { none = true } end
  local x0, z0, x1, z1, yMax, tag = b[1], b[2], b[3], b[4], 32000, "all"
  if s == 0x3E or s == 0x44 then -- the grottos are many small rooms far apart: only the one around Link
    local cx, cz = floor(x / 700 + 0.5) * 700, floor(z / 700 + 0.5) * 700
    x0, z0, x1, z1, tag = cx - 900, cz - 640, cx + 900, cz + 640, cx .. "," .. cz
  elseif own and not at.out and not at.lv then -- indoors: leave out the floors above
    yMax = floor(at.y / 150) * 150 + 330
    tag = "y" .. yMax
  elseif at.boss and own then tag = "boss" end
  local wd, ht = x1 - x0, z1 - z0
  local p = ground(s, x0, z0, x1, z1, -32000, yMax, tag)
  if not p then return { none = true } end
  local u = max(1, min(22, min(wd / (PIC_W * 1.35), ht / (PIC_H * 1.35))))
  if own and not at.out then u = max(wd / PIC_W, ht / PIC_H, 1) end
  local o, spot = lay(p, u, x, z, PIC_W, PIC_H)
  local rings = {}
  for _, q in ipairs(D.places) do
    if q.s == s and rightAge(q, v) and not done(q, v) and q.kind ~= "shop" and q.id ~= "boxbag" then
      local rx, ry = spot(q.x, q.z)
      if rx > -8 and ry > -8 and rx < PIC_W + 8 and ry < PIC_H + 8 then
        if q.kind == "gs" then rings[#rings + 1] = { l = px(rx - 10), t = px(ry - 10), src = icon24(11), token = true }
        else rings[#rings + 1] = { l = px(rx - 13), t = px(ry - 13), secret = q.hid or false, spot = not q.hid } end
      end
    end
  end
  for _, l in ipairs(D.levels) do
    if l.s == s and not beaten(l, v) then
      local rx, ry = spot(l.x, l.z)
      if rx > -8 and ry > -8 and rx < PIC_W + 8 and ry < PIC_H + 8 then rings[#rings + 1] = { l = px(rx - 13), t = px(ry - 13), spot = true } end
    end
  end
  if pin then
    local rx, ry = spot(x, z)
    o.target, o.tl, o.tt = tick % 2 == 0, px(rx - 17), px(ry - 17)
  end
  o.rings = rings
  if own or s == at.s then linkOn(o, spot, at, PIC_W, PIC_H) end
  o.ready = true
  return o
end

local function pinLines(v, at, q, l)
  local lines = {}
  local function add(t, k) lines[#lines + 1] = { t = t, [k or "plain"] = true } end
  if l then
    if beaten(l, v) then add("Beaten", "good")
    else
      if l.age ~= "b" and (l.age == "a") ~= v.adult then add("Come back as " .. (l.age == "a" and "an adult" or "a child"), "bad") end
      local m = missing(v, l.get, areaMissing(v, l.area))
      if #m > 0 then add("To get in: " .. join(m), "bad") else add("You can get in", "good") end
      local i = missing(v, l.inside)
      if #i > 0 then add("Inside: " .. join(i)) end
      if l.boss ~= "" then
        local b = missing(v, l.bossNeed:match("^[^|]*"))
        add("Boss: " .. l.boss .. (#b > 0 and (", needs " .. join(b)) or ""), #b > 0 and "bad" or nil)
      end
    end
    local left = 0
    for _, it in ipairs(l.items) do if not itemDone(l, it, v) then left = left + 1 end end
    add(left .. " of " .. #l.items .. " chests and extras left", left == 0 and "dim" or nil)
  else
    if done(q, v) then add("Nothing left here, you got it", "dim") return lines end
    add(q.how, q.hid and "bad" or nil)
    if q.kind == "gs" and q.night then add("Only at night") end
    if not rightAge(q, v) then add("Only as " .. (q.age == "a" and "an adult" or "a child"), "bad") end
    local m = placeMissing(q, v)
    if #m > 0 then add("Still missing: " .. join(m), "bad") end
  end
  return lines
end

local function pinned(id)
  if not id or id == "" then return nil end
  return BY[id] or LV[id]
end

local function worldPage(ui, v, at, out)
  local q = pinned(ui.pin)
  local l = q and LV[ui.pin] or nil
  local area = q and q.area or at.area
  out.w = { src = worldArt(), marks = worldMarks(v, at, q and ui.pin), linkL = px(at.mx / 100 * WM_W - 8), linkT = px(at.my / 100 * WM_H - 9), linkR = at.turn,
    title = D.areas[area].name, sub = q and q.name or "You are here" }
  local card = { lines = {} }
  if q then
    out.pic = areaPicture(v, at, q.s, q.x, q.z, false, true)
    out.pic.cap = q.s == at.s and "You're here too" or "Pinned"
    if q.s == 0x20 then out.pic.cap = "Castle Town, pinned" end
    card.title = q.kind == "gs" and "Gold Skulltula" or q.name
    card.sub = "Pinned, " .. D.areas[q.area].name .. (l and tonumber(l.num) and (", level " .. l.num) or "")
    card.lines = pinLines(v, at, q, l)
    local far, dir = route(q, v, at)
    card.way = far == "Here" and dir or (far .. ": " .. dir)
    card.pinned = true
  else
    out.pic = areaPicture(v, at, at.s, at.x, at.z, true, false)
    out.pic.cap = "You, facing " .. at.faces
    card.title = at.name
    local secrets, others, rest = {}, {}, 0
    for _, p in ipairs(D.places) do
      if p.area == at.area and p.kind ~= "shop" and not done(p, v) then
        if not rightAge(p, v) then rest = rest + 1
        else
          local line = { t = "• " .. p.name .. ": " .. p.how, [p.hid and "bad" or "plain"] = true, n = p.kind == "gs" and 1 or 0 }
          table.insert(p.hid and secrets or others, line)
        end
      end
    end
    table.sort(others, function(a, b) if a.n ~= b.n then return a.n < b.n end return a.t < b.t end)
    for _, x in ipairs(secrets) do card.lines[#card.lines + 1] = x end
    for _, x in ipairs(others) do card.lines[#card.lines + 1] = x end
    local n = #card.lines
    if rest > 0 then card.lines[n + 1] = { t = rest .. " more as " .. (v.adult and "a child" or "an adult"), dim = true } end
    if n == 0 then table.insert(card.lines, 1, { t = "Nothing left to find here" .. (rest > 0 and " now" or ""), good = true }) end
    card.sub = #secrets > 0 and (#secrets .. (#secrets > 1 and " secrets at the red circles" or " secret at the red circle")) or (n > 0 and (n .. " left to find here") or "All found")
  end
  card.free = not card.pinned
  out.card = card
end

local ITEM_PIC = { [0x3F] = function() return icon24(14) end, [0x40] = function() return icon24(15) end, [0x41] = function() return icon24(16) end, [0x42] = function() return icon24(17) end,
  [0x04] = function() return icon(3) end, [0x05] = function() return icon(6) end, [0x06] = function() return icon(14) end, [0x08] = function() return icon(10) end, [0x09] = function() return icon(11) end,
  [0x0A] = function() return icon(15) end, [0x0D] = function() return icon(17) end, [0x2B] = function() return icon(64) end, [0x2E] = function() return icon(69) end, [0x2F] = function() return icon(70) end,
  [0x32] = function() return icon(77) end, [0x35] = function() return icon(81) end, [0x36] = function() return icon(82) end, [0x59] = function() return icon(12) end,
  [0x29] = function() return icon(62) end, [0x2A] = function() return icon(63) end }
local function itemPic(it)
  if it.k == "g" then return icon24(11) end
  if it.k == "k" then return icon24(13) end
  local f = ITEM_PIC[it.gi]
  return f and f() or icon(87)
end
local KEY_ITEM = { [0x3F] = true, [0x40] = true, [0x41] = true, [0x42] = true }

local function dungeonPage(ui, v, at, out)
  local l = LV[ui.lv or ""] or at.lv
  if not l then
    for _, x in ipairs(D.levels) do if not beaten(x, v) then l = x break end end
  end
  local inside = at.lv == l and not at.boss and at.s == l.scene
  local nf = #l.floors
  local function floorOf(y) for i, f in ipairs(l.floors) do if y >= f.y - 2 then return i end end return nf end
  local mine = inside and floorOf(at.y) or nil
  local sel = tonumber(ui.floor)
  if not sel or sel < 1 or sel > nf then sel = mine or floorOf(0) end
  local floors, left = {}, {}
  for _, it in ipairs(l.items) do
    local f = floorOf(it.y)
    if not itemDone(l, it, v) then left[f] = (left[f] or 0) + 1 end
  end
  for i, f in ipairs(l.floors) do floors[i] = { i = i, name = f.n, on = i == sel, here = i == mine, left = left[i] ~= nil } end
  local b = D.scenes[l.scene]
  local yMax = sel > 1 and l.floors[sel - 1].y - 5 or 32000
  local p = ground(l.scene, b[1], b[2], b[3], b[4], nf > 1 and l.floors[sel].y - 20 or -32000, yMax, "f" .. sel, 520)
  local d = { name = l.name, floors = floors, many = nf > 1, marks = {} }
  local pick = tonumber(ui.dpick)
  local picked = pick and l.items[pick] or nil
  if picked and floorOf(picked.y) ~= sel then picked = nil end
  local close
  if p then
    local u = max((b[3] - b[1]) / 296, (b[4] - b[2]) / WM_H)
    local o, spot = lay(p, u, (b[1] + b[3]) / 2, (b[2] + b[4]) / 2, 300, WM_H)
    d.pic = o
    if inside and mine == sel then linkOn(o, spot, at, 300, WM_H) end
    for i, it in ipairs(l.items) do
      if floorOf(it.y) == sel then
        local x, y = spot(it.x, it.z)
        local got = itemDone(l, it, v)
        d.marks[#d.marks + 1] = { i = i, l = px(x - 9), t = px(y - 9), src = itemPic(it), got = got, sel = picked == it, blink = picked == it and tick % 2 == 0 }
      end
    end
    -- the close-up: around the picked thing, or around Link
    local cx, cz = picked and picked.x or (inside and at.x or (b[1] + b[3]) / 2), picked and picked.z or (inside and at.z or (b[2] + b[4]) / 2)
    local spot2
    close, spot2 = lay(p, u / 2.2, cx, cz, PIC_W, PIC_H)
    close.rings, close.ready = {}, true
    if inside and mine == sel then linkOn(close, spot2, at, PIC_W, PIC_H) end
    for i, it in ipairs(l.items) do
      if floorOf(it.y) == sel and not itemDone(l, it, v) then
        local x, y = spot2(it.x, it.z)
        if x > -8 and y > -8 and x < PIC_W + 8 and y < PIC_H + 8 then close.rings[#close.rings + 1] = { l = px(x - 10), t = px(y - 10), src = itemPic(it), token = true } end
      end
    end
    if picked then
      local x, y = spot2(picked.x, picked.z)
      close.target, close.tl, close.tt = tick % 2 == 0, px(x - 17), px(y - 17)
    end
  end
  out.pic = close or { none = true }
  out.pic.cap = (inside and mine == sel and not picked and "You, facing " .. at.faces) or (l.floors[sel].n .. (picked and "" or (nf > 1 and " of the level" or "")))
  local di = l.map >= 0 and v.dun[l.map] or 0
  d.hasItems = l.map >= 0
  d.map, d.compass, d.boss = icon24(16), icon24(15), icon24(14)
  d.noMap, d.noCompass, d.noBoss = di & 4 == 0, di & 2 == 0, di & 1 == 0
  d.bossKey = l.map >= 3 and l.map <= 7
  d.keyIcon, d.skIcon, d.gsIcon = icon24(17), icon(87), icon24(11)
  out.d = d
  -- the card
  local card = { lines = {} }
  local function add(t, k) card.lines[#card.lines + 1] = { t = t, [k or "plain"] = true } end
  if picked then
    local got = itemDone(l, picked, v)
    card.title = picked.n
    card.sub = l.name .. ", " .. l.floors[sel].n
    if got then add("Nothing left here, you got it", "dim")
    elseif inside then
      local dx, dz, dy = picked.x - at.x, picked.z - at.z, picked.y - at.y
      local dist = math.sqrt(dx * dx + dz * dz)
      add(dist < 120 and math.abs(dy) < 100 and "Right here" or (max(5, floor(dist / 40 / 5 + 0.5) * 5) .. " steps " .. towards(dx, dz)), "good")
      if dy > 120 then add("It is higher up than you") elseif dy < -120 then add("! It is below you: find the way down", "bad") end
    end
    if picked.gi == 0x3F then add("Opens the boss's door") end
    if picked.k == "g" then add("Listen for its scratching. Destroy it and take the token") end
    if picked.gi == 0x7C then add("It only freezes you, leave it", "bad") end
    card.pinned = true
    card.way = ""
  else
    card.title = inside and "You are here, " .. l.floors[mine].n or l.name
    local n = left[sel] or 0
    card.sub = n == 0 and "Nothing left on this floor" or (n .. " left on this floor, tap one")
    local total = 0
    for _, c in pairs(left) do total = total + c end
    if at.lv == l and l.map >= 0 then add("You have " .. (v.keys[l.map] or 0) .. " small key" .. ((v.keys[l.map] or 0) == 1 and "" or "s")) end
    if inside then
      local best, bd
      for _, it in ipairs(l.items) do
        if not itemDone(l, it, v) and floorOf(it.y) == mine then
          local dd = (it.x - at.x) ^ 2 + (it.z - at.z) ^ 2 + (it.y - at.y) ^ 2 * 4
          if not bd or dd < bd then best, bd = it, dd end
        end
      end
      if best then
        local below = best.y < at.y - 120
        add((below and "! " or "") .. "Nearest: " .. best.n .. ", " .. max(5, floor(math.sqrt((best.x - at.x) ^ 2 + (best.z - at.z) ^ 2) / 40 / 5 + 0.5) * 5) .. " steps " .. towards(best.x - at.x, best.z - at.z)
          .. (below and ", below you" or (best.y > at.y + 120 and ", above you" or "")), below and "bad" or nil)
      end
    end
    if beaten(l, v) then add("Beaten", "good")
    elseif l.boss ~= "" then
      local bm = missing(v, l.bossNeed:match("^[^|]*"))
      add("Boss: " .. l.boss .. (#bm > 0 and (", needs " .. join(bm)) or ", you have what it takes"), #bm > 0 and "bad" or nil)
    end
    add(total == 0 and "Everything in this level is found" or (total .. " chests and extras left in the level"), total == 0 and "good" or nil)
    card.free = true
  end
  out.card = card
end

-- ================================================================== COMPASS
local STORES = { bombs = { a = { "s_baz_a", "s_gc" }, c = { "s_baz_c", "s_gc" } }, arrows = { a = { "s_baz_a" }, c = { "s_baz_c", "s_kf" } }, seeds = { a = { "s_kf" }, c = { "s_kf" } },
  chus = { a = {}, c = { "s_chu" } }, magic = { a = { "s_pot_a" }, c = { "s_pot_c" } } }
local function store(kind, v, at)
  local best, bn, bt
  for _, id in ipairs(STORES[kind][v.adult and "a" or "c"]) do
    local p = BY[id]
    local far, _, n = route(p, v, at)
    if #placeMissing(p, v) == 0 and (not best or n < bn) then best, bn, bt = p, n, far end
  end
  if not best then return kind == "chus" and "In chests, desert" or "Shop out of reach", "" end
  return best.name .. (bt == "Here" and ", here" or ", " .. bt), best.id
end

local function compassPage(ui, v, at, out)
  local boxes = {}
  local function box(ic, name, n, cap, kind, low)
    local text, id = store(kind, v, at)
    boxes[#boxes + 1] = { src = ic, value = cap and (n .. " / " .. cap) or tostring(n), where = text, id = id, low = low }
  end
  box(icon(2), "Bombs", v.ammo[2], CAP.bag[v.bag + 1] or 0, "bombs", v.bag > 0 and v.ammo[2] <= 5)
  if v.adult then box(icon(3), "Arrows", v.ammo[3], CAP.bow[v.quiver + 1] or 0, "arrows", v.has(3) and v.ammo[3] <= 5)
  else box(icon(6), "Seeds", v.ammo[6], CAP.sling[v.bullets + 1] or 0, "seeds", v.has(6) and v.ammo[6] <= 5) end
  box(icon(9), "Bombchus", v.ammo[8], nil, "chus", v.has(8) and v.ammo[8] == 0)
  local pct = v.magicLevel > 0 and floor(v.magic * 100 / (v.double and 0x60 or 0x30) + 0.5) or 0
  box(icon(22), "Magic", v.magicLevel > 0 and (pct .. "%") or "None", nil, "magic", v.magicLevel > 0 and pct < 25)
  local tab = ui.cTab == "levels" and "levels" or "now"
  out.c = { boxes = boxes, now = tab == "now", levels = tab == "levels", when = (v.adult and "As an adult, " or "As a child, ") .. (v.night and "tonight" or "today") }
  if tab == "now" then
    local rows, all = {}, canDo(v, at)
    for i = 1, min(#all, 30) do
      local c = all[i]
      rows[i] = { id = c.id, name = c.name, note = c.note, far = c.far, dir = c.dir, src = c.l and levelIcon(c.l) or placeIcon(c.p) }
    end
    out.c.rows, out.c.none = rows, #rows == 0
  else
    local rows = {}
    for _, l in ipairs(D.levels) do
      local b = beaten(l, v)
      local get, ins, boss = missing(v, l.get, areaMissing(v, l.area)), missing(v, l.inside), missing(v, l.bossNeed:match("^[^|]*"))
      local parts = {}
      if #get > 0 then parts[1] = "To get in: " .. join(get) end
      if #ins > 0 then parts[#parts + 1] = "Inside: " .. join(ins) end
      local bneed = {}
      for _, x in ipairs(boss) do
        local dup = false
        for _, y in ipairs(ins) do if x == y then dup = true end end
        if not dup then bneed[#bneed + 1] = x end
      end
      if #boss > 0 then parts[#parts + 1] = l.boss .. " needs " .. join(boss) end
      local age = l.age ~= "b" and (l.age == "a") ~= v.adult
      rows[#rows + 1] = { id = l.id, src = levelIcon(l), name = (tonumber(l.num) and l.num .. ". " or "") .. l.name, need = join(parts, ". "), hasNeed = #parts > 0 and not b,
        state = b and "Beaten" or (#parts == 0 and "Ready" or ""), beaten = b, ready = not b and #parts == 0,
        age = l.age == "a" and "Adult" or (l.age == "c" and "Child" or "Both ages"), wrong = age and not b }
    end
    out.c.lv = rows
  end
end

-- ================================================================== ITEMS
local function slotOfButton(v, i)
  local it = v.c[i]
  if it == 0xFF then return nil end
  if it >= 0x38 and it <= 0x3A then return ({ 4, 10, 16 })[it - 0x37] end
  local s = v.cs[i]
  return s <= 23 and s or nil
end
local function usable(v, s) return v.item[s] ~= 0xFF and v.item[s] ~= 0x2C and (not SLOT_AGE[s] or (SLOT_AGE[s] == "a") == v.adult) end
local function countText(v, s)
  local a = AMMO_SLOT[s]
  if not a or v.item[s] == 0xFF then return "", false end
  return tostring(v.ammo[a]), v.ammo[a] == 0
end
local CNAME = { "left", "down", "right" }
local Z = 512 / 240 -- a page's pixels on the screen

local function itemsPage(ui, v, at, out)
  local tab = ui.iTab == "equip" and "equip" or "items"
  local pick = tonumber(ui.pick)
  out.i = { items = tab == "items", equip = tab == "equip", src = pageArt(tab == "equip" and "equip" or "item"), picking = pick ~= nil }
  if tab == "items" then
    local sel = tonumber(ui.slot)
    local cells = {}
    local on = {}
    for i = 1, 3 do local s = slotOfButton(v, i) if s then on[s] = i end end
    for s = 0, 23 do
      local own = v.item[s] ~= 0xFF
      local n, zero = countText(v, s)
      cells[#cells + 1] = { s = s, l = px((27 + 32 * (s % 6)) * Z), t = px((23 + 31.6 * (s // 6)) * Z), src = own and icon(v.item[s]) or "", own = own, no = own and not usable(v, s),
        count = n, zero = zero, sel = sel == s, onC = on[s] ~= nil, c = on[s] and ({ "◄", "▼", "►" })[on[s]] or "" }
    end
    out.i.cells = cells
    local name = sel and v.item[sel] ~= 0xFF and ITEM_NAME[v.item[sel]] or nil
    out.i.name = pick and ("Pick an item for C " .. CNAME[pick + 1]) or (name and (name .. (usable(v, sel) and ": now tap a C button" or (v.adult and ": only as a child" or ": only as an adult"))) or "Tap an item, then a C button")
    out.i.canPut = name ~= nil and usable(v, sel) and not pick
  else
    -- equipment: upgrades on the left, then the kinds of gear
    local rows = { { 0, { 59, 60, 61 } }, { 4, { 62, 63, 64 } }, { 8, { 65, 66, 67 } }, { 12, { 68, 69, 70 } } }
    local ups = { v.adult and v.quiver > 0 and 73 + v.quiver or (v.bullets > 0 and 70 + v.bullets or -1), v.bag > 0 and 76 + v.bag or -1, v.str > 0 and 79 + v.str or -1, v.scale > 0 and 82 + v.scale or -1 }
    local cells, uprow = {}, {}
    for r, row in ipairs(rows) do
      local worn = v.worn >> row[1] & 15
      for i, n in ipairs(row[2]) do
        local own = v.own >> (row[1] + i - 1) & 1 == 1
        local can = own and (r == 3 or r == 4)
        cells[#cells + 1] = { id = r .. i, l = px((140 + 27 * (i - 1)) * Z), t = px((24 + 31.6 * (r - 1)) * Z), src = own and icon(n) or "", own = own, sel = worn == i, can = can }
      end
      uprow[r] = { l = px(10 * Z), t = px((25 + 31.6 * (r - 1)) * Z), src = ups[r] >= 0 and icon(ups[r]) or "" }
    end
    out.i.gear, out.i.ups = cells, uprow
    local sw, sh = v.worn & 15, v.worn >> 4 & 15
    out.i.wear = { ({ [0] = "No sword", "Kokiri Sword", "Master Sword", "Biggoron's Sword" })[sw] or "-", ({ [0] = "No shield", "Deku Shield", "Hylian Shield", "Mirror Shield" })[sh] or "-",
      ({ "Kokiri Tunic", "Goron Tunic", "Zora Tunic" })[v.worn >> 8 & 15] or "-", ({ "Kokiri Boots", "Iron Boots", "Hover Boots" })[v.worn >> 12 & 15] or "-" }
    local w = out.i.wear
    out.i.wearing = { { t = w[1] }, { t = w[2] }, { t = w[3] }, { t = w[4] } }
    out.i.name = v.adult and "Tap a tunic or boots to wear them now" or "Tunics and boots are for adults"
  end
end

-- ================================================================== the hotbar: three C buttons and the boots
local function hotbar(ui, v, out)
  local bar = {}
  for i = 1, 3 do
    local s = slotOfButton(v, i)
    local n, zero = "", false
    if s then n, zero = countText(v, s) end
    local alt = tonumber(ui["alt" .. i])
    bar[i] = { i = i, src = v.c[i] ~= 0xFF and icon(v.c[i]) or "", count = zero and "EMPTY" or n, zero = zero, arrow = ({ "◄", "▼", "►" })[i],
      alt = alt and alt <= 23 and v.item[alt] ~= 0xFF and alt ~= s and icon(v.item[alt]) or "", hasAlt = alt ~= nil and alt ~= s, pick = tonumber(ui.pick) == i - 1 }
  end
  local boots = v.worn >> 12 & 15
  out.hb = { b1 = bar[1], b2 = bar[2], b3 = bar[3], boots = icon(boots == 2 and 69 or (boots == 3 and 70 or 68)), hasBoots = v.adult and v.own & 0x6000 ~= 0, noBoots = not (v.adult and v.own & 0x6000 ~= 0) }
end

-- ================================================================== QUEST
local function finished(id, v)
  if MED[id] then return v.quest(MED[id]) end
  if id == "sword" then return v.own & 1 ~= 0 or v.own & 2 ~= 0 end
  if id == "letter" then return v.event(0x40) or v.event(0x45) or v.quest(12) or v.quest(19) end
  if id == "saria" then return v.quest(14) end
  if id == "oot" then return v.event(0x45) or v.own & 2 ~= 0 end
  if id == "hook" then return v.has(9) end
  if id == "iron" then return v.own & 0x2000 ~= 0 end
  if id == "nocturne" then return v.quest(11) end
  if id == "lens" then return v.has(13) end
  if id == "silver" then return v.str >= 2 end
  if id == "light" then return v.has(16) end
  return false
end

local function missables(v, at)
  local list = {}
  local stones = v.quest(18) and v.quest(19) and v.quest(20)
  local sealed = v.event(0x45) or v.own & 2 ~= 0
  local nextLv
  for _, l in ipairs(D.levels) do if tonumber(l.num) and not beaten(l, v) then nextLv = l break end end
  for _, m in ipairs(T.miss) do
    local st, why = "open", ""
    if m.three and v.hearts > 3 then st, why = "lost", "You have more than 3 hearts"
    elseif m.dun then
      local l = LV[m.dun]
      if beaten(l, v) then st = "passed" elseif at.lv == l then st, why = "risk", "This level's boss" elseif nextLv == l then st = "next" end
    elseif m.rule == "courtyard" then if v.event(0x40) or sealed then st = "passed" elseif v.quest(18) then st = "next" end
    elseif m.rule == "stones" then if stones then st = "passed" elseif v.quest(18) and v.quest(19) then st, why = "risk", "Only one stone to go" elseif v.quest(18) then st = "next" end
    elseif m.rule == "gallery" then if v.got(0xD) then st = "done" elseif stones and not sealed then st, why = "risk", "Before you become an adult" end
    elseif m.rule == "maze" then
      if v.flag("c", 0x62, 1) or v.flag("c", 0x62, 2) then st = "passed" elseif v.bag > 0 and at.area == "gc" then st, why = "risk", "You're in Goron City with bombs" end
    elseif m.rule == "saw" then
      if v.got(0x1F) then st = "done" elseif v.item[22] ~= 0xFF and v.item[22] >= 0x32 then st = "lost" elseif v.item[22] ~= 0xFF and v.item[22] >= 0x2F then st, why = "risk", "You have the " .. ITEM_NAME[v.item[22]] end
    elseif m.rule == "guard" then
      if sealed or v.event(0x4F) then st = "passed" elseif stones then st, why = "risk", "Go before the Temple of Time" end
    elseif m.rule == "king" then
      if v.event(0x2F) or v.got(0x2F) then st = "passed" elseif v.adult and at.area == "zd" then st, why = "risk", "King Zora is here" end
    elseif m.rule == "maps" then
      local n = 0
      for i = 0, 9 do local d = v.dun[i] n = n + (d >> 2 & 1) + (d >> 1 & 1) + (i >= 3 and i <= 7 and d & 1 or 0) end
      why = n .. " of 25 so far"
    elseif m.rule == "nomaps" then for i = 0, 9 do if v.dun[i] & 6 ~= 0 then st, why = "lost", "You have a map or compass" end end end
    list[#list + 1] = { id = m.id, m = m, st = st, why = why }
  end
  return list
end
local CHIP = { open = "OPEN", next = "NEXT", risk = "AT RISK", passed = "PASSED", lost = "LOST", done = "DONE" }
local RANK = { risk = 1, next = 2, open = 3, done = 4, passed = 5, lost = 6 }

local MEDALS = { { 177.5, 36, 0, 0 }, { 204.5, 54, 1, 1 }, { 204.5, 85, 2, 2 }, { 177.5, 102, 3, 3 }, { 149, 85, 4, 4 }, { 149, 54, 5, 5 } } -- x, y, quest bit, picture
local STONES = { { 157, 137.5, 18, 6 }, { 177.5, 137.5, 19, 7 }, { 198, 137.5, 20, 8 } }
local function questPage(ui, v, at, out)
  local tab = ui.qTab or "obj"
  if tab ~= "songs" and tab ~= "miss" then tab = "obj" end
  local q = { obj = tab == "obj", songs = tab == "songs", miss = tab == "miss" }
  out.q = q
  if tab == "obj" then
    local cur
    for _, s in ipairs(T.quest) do if not finished(s.id, v) then cur = s break end end
    local sel = ui.step
    local steps = {}
    for i, s in ipairs(T.quest) do
      local d = finished(s.id, v)
      steps[i] = { id = s.id, name = s.name, done = d, cur = s == cur, later = not d and s ~= cur, sel = sel == s.id, mark = d and "✓" or (s == cur and "►" or "•") }
    end
    local show = cur or T.quest[#T.quest]
    for _, s in ipairs(T.quest) do if s.id == sel then show = s end end
    q.steps = steps
    q.now = (show == cur and "Now, " or (finished(show.id, v) and "Done, " or "Later, ")) .. show.sub
    q.name, q.how = show.name, show.how
    local l = LV[show.go]
    local p = BY[show.go]
    local m = l and missing(v, l.get, areaMissing(v, l.area)) or (p and placeMissing(p, v)) or {}
    q.need = #m > 0 and not finished(show.id, v) and ("Still missing: " .. join(m)) or ""
    q.hasNeed = q.need ~= ""
    q.go = show.go
    q.canGo = show.go ~= ""
  elseif tab == "songs" then
    q.src = pageArt("quest")
    local sel = tonumber(ui.song) or 1
    local art = {}
    for _, m in ipairs(MEDALS) do if v.quest(m[3]) then art[#art + 1] = { l = px((m[1] - 12) * Z), t = px((m[2] - 12) * Z), w = px(24 * Z), src = icon24(m[4]) } end end
    for _, m in ipairs(STONES) do if v.quest(m[3]) then art[#art + 1] = { l = px((m[1] - 11) * Z), t = px((m[2] - 11) * Z), w = px(22 * Z), src = icon24(m[4]) } end end
    if v.quest(21) then art[#art + 1] = { l = px(12 * Z), t = px(22 * Z), w = px(21 * Z), src = icon24(9) } end
    if v.quest(22) then art[#art + 1] = { l = px(36 * Z), t = px(22 * Z), w = px(21 * Z), src = icon24(10) } end
    if v.tokens > 0 then art[#art + 1] = { l = px(12 * Z), t = px(47 * Z), w = px(20 * Z), src = icon24(11) } end
    q.art = art
    q.tokens = v.tokens > 0 and tostring(v.tokens) or ""
    q.pieces = v.pieces .. " / 4"
    local rows = {}
    for i, s in ipairs(T.songs) do
      local own = v.quest(s.bit)
      -- the game's page has the warp songs above and the others below
      local col, row = (i - 1) % 6, i <= 6 and 1 or 0
      rows[i] = { i = i, l = px((12.5 + 18 * col) * Z), t = px((78 + 22 * row) * Z), own = own, note = own and "♪" or "", sel = i == sel, ["c" .. (i <= 6 and 0 or i - 6)] = true }
    end
    q.list = rows
    local s = T.songs[sel] or T.songs[1]
    local own = v.quest(s.bit)
    local notes = {}
    if own then for c in s.notes:gmatch(".") do notes[#notes + 1] = { t = ({ L = "◄", R = "►", U = "▲", D = "▼", A = "A" })[c], a = c == "A" } end end
    q.song = { name = s.name, what = own and s.what or "Not learned yet", notes = notes, get = own and "" or s.get, own = own, no = not own }
  else
    local rows = {}
    for i, x in ipairs(missables(v, at)) do
      local m = x.m
      rows[i] = { id = m.id, name = m.name, text = m.text, chip = CHIP[x.st], ["s_" .. x.st] = true, why = x.why, hasWhy = x.why ~= "", go = m.dun or m.go or "", hasGo = (m.dun or m.go) ~= nil and RANK[x.st] <= 3,
        rank = RANK[x.st] + (m.three and 0.5 or 0) + i / 1000, dim = RANK[x.st] >= 4, three = m.three or false }
    end
    table.sort(rows, function(a, b) return a.rank < b.rank end)
    q.rows = rows
  end
end

-- ================================================================== HINTS
local GOT = {
  str1 = function(v) return v.str >= 1 end, iron = function(v) return v.own & 0x2000 ~= 0 end, lens = function(v) return v.has(13) end,
  wallet1 = function(v) return v.wallet >= 1 end, wallet2 = function(v) return v.wallet >= 2 end,
}
local function hintGot(h, v)
  if GOT[h.key] then return GOT[h.key](v) end
  local p = BY[h.key]
  return p and done(p, v) or false
end
local function hintsPage(ui, v, at, out)
  local rows = {}
  local open = ui.hint or ""
  for _, g in ipairs(T.hints) do
    rows[#rows + 1] = { head = true, title = g.title }
    for _, h in ipairs(g.rows) do
      local got = hintGot(h, v)
      local isOpen = open == h.key
      local text = h.text
      if text == "$trade" then
        text = T.trade[v.item[22]] or "As an adult talk to the cucco lady in Kakariko to get her egg. That starts the trading game that ends with this sword."
      end
      rows[#rows + 1] = { row = true, key = h.key, name = h.name, text = text, got = got, open = isOpen, next = isOpen and "" or h.key, arrow = isOpen and "▲" or "▼", where = h.where, canGo = isOpen and not got }
    end
  end
  out.h = { rows = rows }
end

-- ================================================================== warnings before a point of no return
local dismissed = {}
local function warning(v, at, list)
  local st = {}
  for _, m in ipairs(list) do st[m.id] = m end
  local function warn(id, title, wear)
    if dismissed[id] or not st[id] or st[id].st ~= "risk" then return nil end
    return { show = true, id = id, name = st[id].m.name, title = title, text = st[id].m.text, wear = wear or "", hasWear = wear ~= nil, wearText = wear == "k" and "WEAR KOKIRI TUNIC" or "WEAR ZORA TUNIC" }
  end
  local l = at.lv
  if l and l.boss ~= "" and (at.boss or l.map < 3 or v.dun[l.map] and v.dun[l.map] & 1 == 1) then
    for _, m in ipairs(T.miss) do
      if m.dun == l.id and not m.three then
        local wear = m.id == "hot" and v.worn >> 8 & 15 ~= 1 and "k" or nil
        local w = warn(m.id, at.boss and "The boss is here" or ("Before " .. l.boss), wear)
        if w then return w end
      end
    end
  end
  if at.s == 0x5F and not v.adult then
    if st.bribe and st.bribe.st == "next" then st.bribe.st = "risk" local w = warn("bribe", "Before the courtyard") if w then return w end end
    return warn("trouble", "Before the third stone")
  end
  if at.area == "mk" and not v.adult then return warn("breath", "Before the Temple of Time") or warn("sniper", "Before the Door of Time") end
  if at.area == "gc" then return warn("tightrope", "Mind the rocks") end
  if at.s == 0x58 and v.adult then return warn("frog", "Before you thaw King Zora", v.own & 0x400 ~= 0 and v.worn >> 8 & 15 ~= 3 and "z" or nil) end
  if v.item[22] == 0x31 or v.item[22] == 0x30 then return warn("face", "Before the Poacher's Saw") end
  return nil
end

-- ================================================================== update
local IDLE_TICKS = 20 * 4 -- 20 seconds without a touch: back to the map
local idle, lastUi = 0, nil
local UI_KEYS = { "page", "pin", "mapView", "lv", "floor", "dpick", "mapZoom", "cTab", "iTab", "slot", "pick", "qTab", "step", "song", "hint", "alt1", "alt2", "alt3", "touched" }
local PANEL = { map = "map", compass = "equip", items = "item", quest = "quest", hints = "hints" }
local touches = 0

local function playing() return u32(PL + 4) == 0x8009CAC8 and u32(S + 0x135C) == 0 and mem.read(S + 0x1C, 6) == "ZELDAZ" end

-- The pause menu's stone and the map are made as the pack starts, when there is more time for it.
function init()
  if not gfx.relief then return end -- an app from before the N64 pictures
  worldArt()
  spent = 0
  for _, c in ipairs({ "map", "equip", "item", "quest", "hints" }) do stoneArt(c) spent = 0 end
  for _, f in ipairs({ { "map", 366, 216 }, { "map", 208, 152 }, { "map", 315, 152 } }) do frameArt(f[1], f[2], f[3]) spent = 0 end
  names = nil
end

function update(ui)
  ui = ui or {}
  tick, spent = tick + 1, 0
  if not gfx.relief then return { waiting = true, ready = false, waitText = "Update the app to use this companion" } end
  if not playing() then return { waiting = true, ready = false, waitText = "Start or continue a game to open the companion" } end
  local v = readSave()
  local at = where(v)
  local out = { waiting = false, ready = true }
  topBar(v, at, out)
  hotbar(ui, v, out)
  local page = ui.page or "map"
  out.nav = {}
  for _, p in ipairs({ "map", "compass", "items", "quest", "hints" }) do out.nav[p] = page == p out["st_" .. p] = stoneArt(PANEL[p]) end
  local view = ui.mapView
  if view ~= "world" and view ~= "dungeon" then view = at.lv and at.lv.scene == at.s and "dungeon" or "world" end
  out.viewWorld, out.viewDungeon = view == "world", view == "dungeon"
  out.pinned = pinned(ui.pin) ~= nil and view == "world" or view == "dungeon" and tonumber(ui.dpick) ~= nil
  out.unpinned = not out.pinned
  local pc = PANEL[page]
  if page == "map" then
    out.fr1, out.fr2, out.fr3 = frameArt(pc, 366, 216), frameArt(pc, 208, 152), frameArt(pc, 315, 152)
    if view == "dungeon" then dungeonPage(ui, v, at, out) else worldPage(ui, v, at, out) end
  elseif page == "compass" then
    out.fr1 = frameArt(pc, 526, 282)
    compassPage(ui, v, at, out)
  elseif page == "items" then itemsPage(ui, v, at, out)
  elseif page == "quest" then
    out.fr1, out.fr2, out.fr3 = frameArt(pc, 526, 136), frameArt(pc, 526, 201), frameArt(pc, 526, 340)
    questPage(ui, v, at, out)
  else
    out.fr1 = frameArt(pc, 526, 371)
    hintsPage(ui, v, at, out)
  end
  local w = warning(v, at, missables(v, at))
  out.warn = w or { show = false }
  if w then out.warn.fr = frameArt("map", 438, 200) end
  names = nil
  -- the picture behind everything: the area itself, tiny and so blurred
  local b = D.scenes[at.s]
  if b and spent == 0 then
    local k = keys.bg
    if held.s == at.s and (keys.bgScene ~= at.s or not (k and gfx.has(k))) then
      local f = sceneFile(at.s)
      if f then
        local h = b[5]
        local function rd(o, fmt) return (string.unpack(fmt, f, h + o + 1)) end
        local cx, cz, r = (b[1] + b[3]) / 2, (b[2] + b[4]) / 2, min(b[3] - b[1], b[4] - b[2]) * 0.55
        keys.bg = gfx.relief { data = f, vertCount = rd(12, ">H"), verts = rd(16, ">I4") & 0xFFFFFF, polyCount = rd(20, ">H"), polys = rd(24, ">I4") & 0xFFFFFF, types = rd(28, ">I4") & 0xFFFFFF,
          waterCount = rd(36, ">H"), water = rd(40, ">I4") & 0xFFFFFF, x = cx - r, z = cz - r * 0.87, scale = max(0.5, r * 2 / 28), yMin = -32000, yMax = 32000, width = 28, height = 24, colors = GROUND }
        keys.bgScene = at.s
      end
    end
  end
  out.bg = keys.bg or ""
  -- 20 seconds without a touch: back to MAP
  local t = { tostring(touches) }
  for _, k in ipairs(UI_KEYS) do t[#t + 1] = tostring(ui[k]) end
  local now = join(t, "|")
  if now ~= lastUi then idle, lastUi = 0, now else idle = idle + 1 end
  if idle >= IDLE_TICKS and page ~= "map" then
    idle = 0
    out.ui = { set = { pick = "", hint = "", slot = "" }, navigate = "map" }
  end
  return out
end

-- ================================================================== taps
actions = {}

local function canWrite()
  if not playing() or u16(PL + 0x10934) ~= 0 or u8(PL + 0x11E15) ~= 0 then say("Only while you play", true) return false end
  return true
end
local function put(a, bytes)
  local ok, why = mem.write(a, bytes)
  if not ok then say("Couldn't change it: " .. tostring(why), true) end
  return ok
end

-- The picture of button `i` on the game's own screen (0 is B): the game keeps it in RAM and only reloads it from its menu.
local function redraw(i, item)
  local seg = u32(PL + 0x104F0 + 0x138)
  if seg >= 0x80210000 and seg < 0x8027C000 and item ~= 0xFF then mem.copy(seg + i * 0x1000, ROM + ICONS + item * 0x1000, 0x1000) end
end

-- Puts the item of `slot` on C button `i` (1 to 3) the way the item page does: an item already on another button changes places.
local function assign(i, slot)
  if not canWrite() then return false end
  local v = readSave()
  if not usable(v, slot) then
    say(v.item[slot] == 0xFF and "You don't have that yet" or (v.adult and "Only as a child" or "Only as an adult"), true)
    return false
  end
  local item, bslot = v.item[slot], slot
  if slot == 4 or slot == 10 or slot == 16 then
    if not v.has(3) then say("The arrows need the bow", true) return false end
    item, bslot = ({ [4] = 0x38, [10] = 0x39, [16] = 0x3A })[slot], 3
  end
  if v.c[i] == item then say(ITEM_NAME[item] .. " is on C " .. CNAME[i]) return true end
  for j = 1, 3 do
    if j ~= i and v.c[j] ~= 0xFF and v.cs[j] == bslot then
      if not put(S + 0x68 + j, string.char(v.c[i])) or not put(S + 0x6B + j, string.char(v.cs[i])) then return false end
      redraw(j, v.c[i])
    end
  end
  if not put(S + 0x68 + i, string.char(item)) or not put(S + 0x6B + i, string.char(bslot)) then return false end
  redraw(i, item)
  say(ITEM_NAME[item] .. " is on C " .. CNAME[i])
  return true
end

-- Tap a C button: swap its two items. Without a second one, pick it.
function actions.cTap(i, alt)
  touches = touches + 1
  i, alt = tonumber(i), tonumber(alt)
  if not i then return end
  local v = readSave()
  local cur = slotOfButton(v, i)
  if not alt or alt == cur or not usable(v, alt) then
    say("Pick a second item for C " .. CNAME[i])
    return { set = { pick = i - 1, iTab = "items" }, navigate = "items" }
  end
  if assign(i, alt) then return { set = { ["alt" .. i] = cur or "" } } end
end

function actions.cHold(i)
  touches = touches + 1
  return { set = { pick = tonumber(i) - 1, iTab = "items", slot = "" }, navigate = "items" }
end

-- An item on the item page: for the button being picked, or select it.
function actions.item(s, pick, cur)
  touches = touches + 1
  s, pick = tonumber(s), tonumber(pick)
  if not s then return end
  if pick then
    local v = readSave()
    local old = slotOfButton(v, pick + 1)
    if assign(pick + 1, s) then return { set = { pick = "", ["alt" .. (pick + 1)] = old and old ~= s and old or nil } } end
    return
  end
  return { set = { slot = tonumber(cur) == s and "" or s } }
end

function actions.putOn(i, slot)
  touches = touches + 1
  i, slot = tonumber(i), tonumber(slot)
  if not i or not slot then say("Tap an item first", true) return end
  local old = slotOfButton(readSave(), i)
  if assign(i, slot) then return { set = { slot = "", ["alt" .. i] = old and old ~= slot and old or nil } } end
end

-- ---- boots and tunics, as the game changes them when its menu closes
local BOOT_VALUES = { 0x3A, 0x50, 0x54, 0x58, 0x5A, 0x5C, 0x5E, 0x60, 0x6A, 0x6E, 0x9C, 0x9E, 0x758, 0x75A, 0x75C, 0x75E, 0x492 }
local function wearBoots(n) -- 1 Kokiri, 2 Iron, 3 Hover
  if not canWrite() then return end
  local v = readSave()
  if not v.adult then say("Boots are for adults", true) return end
  if n > 1 and v.own >> (11 + n) & 1 == 0 then say("You don't have those yet", true) return end
  local swims = u32(LINK + 0x66C) & 0x08000000 ~= 0
  local row = n == 2 and swims and 4 or n - 1
  local data = mem.read(0x800F7648 + row * 34, 34)
  local worn = v.worn & 0x0FFF | n << 12
  if not put(S + 0x70, string.pack(">H", worn)) then return end
  put(LINK + 0x13F, string.char(n - 1))
  for i, o in ipairs(BOOT_VALUES) do put(GAME + o, data:sub(i * 2 - 1, i * 2)) end
  put(GAME + 0x4A, string.pack(">H", row == 4 and 500 or 2000))
  put(GAME + 0x74, string.pack(">H", row == 4 and 100 or 370))
  say(({ "Kokiri Boots", "Iron Boots", "Hover Boots" })[n] .. " on")
end
local function wearTunic(n) -- 1 Kokiri, 2 Goron, 3 Zora
  if not canWrite() then return end
  local v = readSave()
  if not v.adult then say("Tunics are for adults", true) return end
  if v.own >> (7 + n) & 1 == 0 then say("You don't have that yet", true) return end
  if not put(S + 0x70, string.pack(">H", v.worn & 0xF0FF | n << 8)) then return end
  put(LINK + 0x13C, string.char(n - 1))
  say(({ "Kokiri Tunic", "Goron Tunic", "Zora Tunic" })[n] .. " on")
end
function actions.boots()
  touches = touches + 1
  local v = readSave()
  local now = v.worn >> 12 & 15
  local iron, hover = v.own & 0x2000 ~= 0, v.own & 0x4000 ~= 0
  wearBoots(now == 1 and (iron and 2 or 3) or 1)
end
function actions.hover()
  touches = touches + 1
  wearBoots(readSave().worn >> 12 & 15 == 3 and 1 or 3)
end
function actions.gear(id)
  touches = touches + 1
  local r, i = tostring(id):match("^(%d)(%d)$")
  if r == "3" then wearTunic(tonumber(i)) elseif r == "4" then wearBoots(tonumber(i)) else say("Change this in the game's menu") end
end
function actions.wear(which, id)
  touches = touches + 1
  wearTunic(which == "k" and 1 or 3)
  dismissed[tostring(id)] = true
end

-- ---- the map
function actions.pin(id, cur)
  touches = touches + 1
  return { set = { pin = id == cur and "" or id } }
end
function actions.show(id)
  touches = touches + 1
  if not id or id == "" then return end
  return { set = { pin = id, mapView = "world", dpick = "" }, navigate = "map" }
end
function actions.clear()
  touches = touches + 1
  return { set = { pin = "", dpick = "" } }
end
function actions.dpick(i, sel)
  touches = touches + 1
  return { set = { dpick = (sel == true or sel == "true") and "" or i } }
end
function actions.level(step, cur)
  touches = touches + 1
  local n = 1
  local name = cur ~= "" and cur or (LV_SCENE[u16(PL + 0xA4)] or D.levels[1]).id
  for i, l in ipairs(D.levels) do if l.id == name then n = i end end
  n = (n - 1 + tonumber(step)) % #D.levels + 1
  return { set = { lv = D.levels[n].id, floor = "", dpick = "" } }
end
function actions.dismiss(id)
  touches = touches + 1
  dismissed[tostring(id)] = true
end
function actions.touch() touches = touches + 1 end
