-- The Legend of Zelda: A Link to the Past (SNES, USA) companion: both world maps with what's left to find,
-- the screen you're on with its secrets circled, dungeon floors and chests, a compass to what you can do now,
-- the item window (tap to put an item on Y), the quest and missable achievements, and hints.
--
-- Reads work RAM only (bank $7E): the save block at $7EF000 and a few live values. Addresses: zelda3
-- (snesrev), Archipelago's ALttP client and the ALttP Door Randomizer tables. See NOTES.md.

local D = pack.require("data")

local W = 0x7E0000
local function u8(a) return mem.u8(W + a) end
local function u16(a) return mem.u16(W + a) end

local MODE, INDOORS, AREA, ROOM, FLOOR, DUNGEON = 0x10, 0x1B, 0x8A, 0xA0, 0xA4, 0x40C
local LINK_Y, LINK_X, Y_ITEM, Y_USE = 0x20, 0x22, 0x202, 0x303
local S = 0xF000 -- save block

local tick = 0
local NOTE_TICKS = 12 -- 3 seconds at tickHz 4
local note = { text = "", bad = false, till = 0 }
local function say(text, bad) note.text, note.bad, note.till = text, bad or false, tick + NOTE_TICKS end

local function inGame(mode)
  return mode >= 0x06 and mode ~= 0x14 and mode ~= 0x19 and mode ~= 0x1A and mode <= 0x1B
end

-- ------------------------------------------------------------------ the save
local function readSave()
  local s = mem.read(W + 0xF340, 0x90)
  local function at(a) return s:byte(a - 0xF340 + 1) end
  local v = {
    bow = at(0xF340), boom = at(0xF341), hook = at(0xF342), bombs = at(0xF343), mush = at(0xF344),
    fire = at(0xF345), ice = at(0xF346), bombos = at(0xF347), ether = at(0xF348), quake = at(0xF349),
    lamp = at(0xF34A), hammer = at(0xF34B), flute = at(0xF34C), net = at(0xF34D), book = at(0xF34E),
    bottleSel = at(0xF34F), somaria = at(0xF350), byrna = at(0xF351), cape = at(0xF352), mirror = at(0xF353),
    glove = at(0xF354), boots = at(0xF355), flippers = at(0xF356), pearl = at(0xF357), sword = at(0xF359),
    shield = at(0xF35A), mail = at(0xF35B), rupees = at(0xF360) | (at(0xF361) << 8),
    pieces = at(0xF36B), maxHp = at(0xF36C), hp = at(0xF36D), magic = at(0xF36E), keys = at(0xF36F),
    bombUp = at(0xF370), arrowUp = at(0xF371), pend = at(0xF374), arrows = at(0xF377), crys = at(0xF37A),
    half = at(0xF37B), progress = at(0xF3C5),
    compass = at(0xF364) | (at(0xF365) << 8), bigkey = at(0xF366) | (at(0xF367) << 8), dmap = at(0xF368) | (at(0xF369) << 8),
  }
  v.bottles = {}
  for i = 0, 3 do v.bottles[i + 1] = at(0xF35C + i) end
  v.dkeys = {}
  for i = 0, 13 do v.dkeys[i] = at(0xF37C + i) end
  v.npc = u16(S + 0x410)
  v.world = u8(S + 0x3CA) & 0x40 ~= 0 and "D" or "L"
  v.maxBombs = 10 + v.bombUp
  v.maxArrows = 30 + v.arrowUp
  v.aga = v.progress >= 3
  v.zelda = v.progress >= 2
  v.nPend, v.nCrys = 0, 0
  for b = 0, 2 do if v.pend & (1 << b) ~= 0 then v.nPend = v.nPend + 1 end end
  for b = 0, 6 do if v.crys & (1 << b) ~= 0 then v.nCrys = v.nCrys + 1 end end
  v.hasBottle = false
  for _, b in ipairs(v.bottles) do if b ~= 0 then v.hasBottle = true end end
  return v
end

local function room(r) return u16(S + r * 2) end
local function owFlag(a) return u8(S + 0x280 + a) & 0x40 ~= 0 end

-- ------------------------------------------------------------------ what the gear allows
local CRYS = { pd = 0x02, sp = 0x10, sw = 0x40, tt = 0x20, ip = 0x04, mm = 0x01, tr = 0x08 }
local PEND = { pG = 0x04, pB = 0x02, pR = 0x01 }

local function canDM(v) return (v.glove >= 1 and v.lamp > 0) or v.flute >= 2 end
local function canDW(v) return v.pearl > 0 and (v.aga or (v.glove >= 1 and v.hammer > 0) or v.glove >= 2) end

local HAVE = {
  glove = function(v) return v.glove >= 1 end, mitt = function(v) return v.glove >= 2 end,
  lamp = function(v) return v.lamp > 0 end, boots = function(v) return v.boots > 0 end,
  flippers = function(v) return v.flippers > 0 end, pearl = function(v) return v.pearl > 0 end,
  mirror = function(v) return v.mirror >= 2 end, hammer = function(v) return v.hammer > 0 end,
  hook = function(v) return v.hook > 0 end, book = function(v) return v.book > 0 end,
  bombs = function(v) return v.bombs > 0 end, msword = function(v) return v.sword >= 2 end,
  fire = function(v) return v.fire > 0 end, icerod = function(v) return v.ice > 0 end,
  bottle = function(v) return v.hasBottle end, mushroom = function(v) return v.mush == 1 end,
  powder = function(v) return v.mush == 2 end, shovel = function(v) return v.flute == 1 or v.flute >= 2 end,
  flute = function(v) return v.flute >= 2 end, bow = function(v) return v.bow >= 1 end,
  pend3 = function(v) return v.nPend >= 3 end, pendG = function(v) return v.pend & 0x04 ~= 0 end,
  aga = function(v) return v.aga end, dw = canDW, dm = canDM,
  edm = function(v) return canDM(v) and (v.hook > 0 or (v.mirror >= 2 and v.hammer > 0)) end,
  r500 = function(v) return v.rupees >= 500 end, cryst7 = function(v) return v.nCrys >= 7 end,
  crystals56 = function(v) return v.crys & 0x05 == 0x05 end, net = function(v) return v.net > 0 end,
  somaria = function(v) return v.somaria > 0 end, byrna = function(v) return v.byrna > 0 end,
  cape = function(v) return v.cape > 0 end, ether = function(v) return v.ether > 0 end,
  quake = function(v) return v.quake > 0 end,
}
local NEED_TEXT = {
  glove = "Power Glove", mitt = "Titan's Mitt", lamp = "Lamp", boots = "Pegasus Boots", flippers = "Flippers",
  pearl = "Moon Pearl", mirror = "Magic Mirror", hammer = "Hammer", hook = "Hookshot", book = "Book of Mudora",
  bombs = "bombs", msword = "Master Sword", fire = "Fire Rod", icerod = "Ice Rod", bottle = "a bottle",
  mushroom = "the Mushroom", powder = "Magic Powder", shovel = "Shovel", flute = "Flute", bow = "Bow",
  pend3 = "all 3 pendants", pendG = "Pendant of Courage", aga = "Agahnim beaten", dw = "Dark World access",
  dm = "Death Mountain access", edm = "East Death Mountain access", r500 = "500 rupees", cryst7 = "7 crystals",
  crystals56 = "crystals 5 and 6", net = "Bug Net", somaria = "Cane of Somaria", byrna = "Cane of Byrna",
  cape = "Magic Cape", ether = "Ether", quake = "Quake",
}
local function words(s) local t = {} for w in string.gmatch(s or "", "%S+") do t[#t + 1] = w end return t end
local function missing(v, need)
  local out = {}
  for _, w in ipairs(words(need)) do
    local f = HAVE[w]
    if f and not f(v) then out[#out + 1] = NEED_TEXT[w] or w end
  end
  return out
end
local function join(t) return table.concat(t, ", ") end

-- ------------------------------------------------------------------ places, dungeons
local function flagSet(f, v)
  local k = f[1]
  if k == "uw" then return room(f[2]) & f[3] ~= 0 end
  if k == "ow" then return owFlag(f[2]) end
  if k == "npc" then return v.npc & f[2] ~= 0 end
  if k == "misc" then return u8(S + f[2]) & f[3] ~= 0 end
  return false
end
local function placeState(p, v)
  local got, n = 0, #p.flags
  for _, f in ipairs(p.flags) do if flagSet(f, v) then got = got + 1 end end
  return got, n
end

local BY_ID = {}
for _, p in ipairs(D.places) do BY_ID[p.id] = p end
local DUN_ID, DUN_IDX = {}, {}
for _, d in ipairs(D.dungeons) do DUN_ID[d.id] = d; DUN_IDX[d.idx] = d end

local function dunBeaten(d, v)
  if d.id == "hc" then return v.zelda end
  if d.id == "ct" then return v.aga end
  if PEND[d.reward] then return v.pend & PEND[d.reward] ~= 0 end
  if CRYS[d.id] then return v.crys & CRYS[d.id] ~= 0 end
  return d.bossRoom > 0 and room(d.bossRoom) & 0x800 ~= 0
end
local function dunChests(d)
  local left, n = 0, 0
  for _, c in ipairs(d.chests) do
    n = n + 1
    if room(c.room) & c.mask == 0 then left = left + 1 end
  end
  return left, n
end

-- ------------------------------------------------------------------ where things are
local COLS = "ABCDEFGH"
local function areaLabel(x, y)
  local ax, ay = math.floor(x / 4), math.floor(y / 4)
  ax, ay = math.max(0, math.min(7, ax)), math.max(0, math.min(7, ay))
  return COLS:sub(ax + 1, ax + 1) .. (ay + 1)
end
local REGIONS = { -- x0, y0, x1, y1 (map cells), Light World name, Dark World name
  { 0, 0, 8, 8, "Lost Woods", "Skull Woods" },
  { 8, 0, 12, 4, "Lumberjacks", "Dark Lumberjacks" },
  { 12, 0, 20, 6, "Death Mountain", "Dark Death Mountain" },
  { 20, 0, 28, 6, "East Death Mountain", "Turtle Rock" },
  { 28, 0, 32, 12, "Zora's River", "Catfish Pond" },
  { 8, 4, 12, 8, "Death Mountain foot", "Bumper Cave" },
  { 0, 8, 8, 24, "Kakariko", "Village of Outcasts" },
  { 12, 6, 22, 12, "Sanctuary", "Dark Chapel" },
  { 8, 8, 12, 12, "Kakariko north", "Outcasts north" },
  { 12, 12, 20, 20, "Hyrule Castle", "Pyramid of Power" },
  { 20, 6, 28, 12, "Potion Shop", "Dark Potion Shop" },
  { 24, 12, 32, 20, "Eastern Ruins", "Palace of Darkness" },
  { 8, 12, 12, 24, "Haunted Grove", "Stumpy's Grove" },
  { 12, 20, 20, 24, "Link's House", "Bomb Shop" },
  { 20, 12, 24, 24, "Hyrule Field", "Dark field" },
  { 24, 20, 32, 24, "Eastern field", "Dark eastern field" },
  { 0, 24, 8, 32, "Desert of Mystery", "Misery Mire" },
  { 8, 24, 12, 32, "Desert cliffs", "Mire cliffs" },
  { 12, 24, 20, 32, "Great Swamp", "Swamp of Evil" },
  { 20, 24, 28, 32, "Lake Hylia", "Ice Lake" },
  { 28, 24, 32, 32, "Lake Hylia east", "Ice Lake east" },
}
local function regionName(x, y, w)
  for _, r in ipairs(REGIONS) do
    if x >= r[1] and x < r[3] and y >= r[2] and y < r[4] then return w == "D" and r[6] or r[5] end
  end
  return w == "D" and "Dark World" or "Light World"
end
local function dirText(fx, fy, tx, ty)
  local dx = math.floor(tx / 4) - math.floor(fx / 4)
  local dy = math.floor(ty / 4) - math.floor(fy / 4)
  local parts = {}
  if dy < 0 then parts[#parts + 1] = (-dy) .. "N" elseif dy > 0 then parts[#parts + 1] = dy .. "S" end
  if dx > 0 then parts[#parts + 1] = dx .. "E" elseif dx < 0 then parts[#parts + 1] = (-dx) .. "W" end
  local n = math.abs(dx) + math.abs(dy)
  return n, table.concat(parts, " ")
end
local function distText(n) return n == 0 and "This screen" or (n == 1 and "1 screen" or (n .. " screens")) end

-- Link's spot on the 32-cell map. Indoors and in dungeons: the last spot outside, or the dungeon's door.
local last = { x = 17.3, y = 21.2, w = "L" }
local function where(v, mode)
  local indoors = u8(INDOORS) ~= 0
  local dIdx = u8(DUNGEON)
  local dun = indoors and dIdx ~= 0xFF and DUN_IDX[dIdx // 2] or nil
  if dIdx // 2 == 0 and dun == nil and indoors and dIdx ~= 0xFF then dun = DUN_ID.hc end -- the sewers count as the castle
  local w = v.world
  if not indoors then
    local x, y = u16(LINK_X) / 128, u16(LINK_Y) / 128
    if x >= 0 and x < 32 and y >= 0 and y < 32 then last = { x = x, y = y, w = (u8(AREA) >= 0x40 and u8(AREA) < 0x80) and "D" or "L" } end
    w = last.w
  elseif dun then
    last = { x = dun.x, y = dun.y, w = dun.w }
    w = dun.w
  end
  return { x = last.x, y = last.y, w = w, indoors = indoors, dun = dun, room = u16(ROOM), floor = mem.s8(W + FLOOR) }
end

-- ------------------------------------------------------------------ items (the game's Y window, in its order)
local Y_ITEMS = {
  { id = 1, key = "bow", name = "Bow", desc = "Fires arrows" },
  { id = 2, key = "boom", name = "Boomerang", desc = "Stuns enemies, grabs items" },
  { id = 3, key = "hook", name = "Hookshot", desc = "Pulls you across gaps" },
  { id = 4, key = "bombs", name = "Bombs", desc = "Blow open cracked walls" },
  { id = 5, key = "mush", name = "Mushroom", desc = "Take it to the potion shop" },
  { id = 6, key = "fire", name = "Fire Rod", desc = "Lights torches from afar" },
  { id = 7, key = "ice", name = "Ice Rod", desc = "Freezes enemies" },
  { id = 8, key = "bombos", name = "Bombos", desc = "Fire medallion" },
  { id = 9, key = "ether", name = "Ether", desc = "Lightning medallion, opens Misery Mire" },
  { id = 10, key = "quake", name = "Quake", desc = "Earth medallion, opens Turtle Rock" },
  { id = 11, key = "lamp", name = "Lamp", desc = "Lights dark rooms and torches" },
  { id = 12, key = "hammer", name = "Magic Hammer", desc = "Pounds pegs, flips turtles" },
  { id = 13, key = "flute", name = "Shovel", desc = "Digs for treasure" },
  { id = 14, key = "net", name = "Bug-Catching Net", desc = "Catches bees and fairies" },
  { id = 15, key = "book", name = "Book of Mudora", desc = "Reads the old tablets" },
  { id = 16, key = "bottleSel", name = "Bottle", desc = "" },
  { id = 17, key = "somaria", name = "Cane of Somaria", desc = "Makes a block" },
  { id = 18, key = "byrna", name = "Cane of Byrna", desc = "A shield of light, uses magic" },
  { id = 19, key = "cape", name = "Magic Cape", desc = "Become invisible, uses magic" },
  { id = 20, key = "mirror", name = "Magic Mirror", desc = "Warps to the Light World" },
}
local HUD_TO_ITEM = { 3, 2, 14, 1, 10, 5, 6, 15, 16, 17, 9, 4, 8, 7, 12, 11, 18, 13, 19, 20 } -- zelda3's kHudItemToItem
local BOTTLE = { [1] = { "bottleM", "Mushroom" }, [2] = { "bottleE", "Empty bottle" }, [3] = { "bottleR", "Red potion" },
  [4] = { "bottleG", "Green potion" }, [5] = { "bottleB", "Blue potion" }, [6] = { "bottleF", "Fairy" },
  [7] = { "bottleE", "Bee" }, [8] = { "bottleE", "Good bee" } }

local function icon(n) return "asset:icons/" .. n .. ".png" end

-- name, icon and whether it's owned, for Y item id 1..20
local function yItem(v, it)
  local val = v[it.key] or 0
  local own = val > 0
  local name, ic, desc = it.name, it.key, it.desc
  if it.key == "bow" then ic = val >= 3 and "bow2" or "bow"; name = val >= 3 and "Silver Bow" or "Bow"; desc = v.arrows .. " arrows"
  elseif it.key == "boom" then ic = val == 2 and "boom2" or "boom"; name = val == 2 and "Magical Boomerang" or "Boomerang"
  elseif it.key == "bombs" then ic = "bomb"; desc = v.bombs .. " of " .. v.maxBombs
  elseif it.key == "mush" then ic = val == 2 and "powder" or "mushroom"; name = val == 2 and "Magic Powder" or "Mushroom"
    desc = val == 2 and "Sprinkle it on things" or "Take it to the potion shop"
  elseif it.key == "flute" then ic = val >= 2 and "flute" or "shovel"; name = val >= 2 and "Flute" or "Shovel"
    desc = val == 3 and "Calls the bird" or (val == 2 and "Play it in Kakariko's square to wake the bird" or "Digs for treasure")
  elseif it.key == "bottleSel" then
    local b = BOTTLE[v.bottles[val] or 0] or BOTTLE[2]
    ic, name = b[1], b[2]
    local n = 0
    for _, x in ipairs(v.bottles) do if x ~= 0 then n = n + 1 end end
    desc = n .. (n == 1 and " bottle" or " bottles")
  elseif it.key == "mirror" then own = val >= 2
  elseif it.key == "lamp" then ic = "lamp"
  elseif it.key == "ice" then ic = "ice"
  end
  return { own = own, name = name, icon = icon(ic), desc = desc }
end

-- ------------------------------------------------------------------ top bar
local function hearts(v)
  local list = {}
  local max, hp = v.maxHp // 8, v.hp
  for i = 1, max do
    local h = hp - (i - 1) * 8
    list[#list + 1] = { src = icon(h >= 8 and "heartF" or (h >= 4 and "heartH" or "heartE")) }
  end
  return list
end

local function topBar(v, at, out)
  local place
  if at.dun then
    local f = at.floor
    place = at.dun.name:upper() .. "  " .. (f >= 0 and (f + 1) .. "F" or ("B" .. (-f)))
  else
    place = (at.w == "D" and "DARK WORLD - " or "LIGHT WORLD - ") .. regionName(at.x, at.y, at.w):upper()
    if at.indoors then place = place .. "  INSIDE" end
  end
  local noting = note.text ~= "" and tick <= note.till
  out.top = {
    place = place, spot = at.dun and "" or areaLabel(at.x, at.y),
    rupees = string.format("%03d", v.rupees), bombs = string.format("%02d", v.bombs), arrows = string.format("%02d", v.arrows),
    keys = tostring(v.keys == 0xFF and 0 or v.keys), hasKeys = at.dun ~= nil,
    bombsLow = v.bombs <= 2, arrowsLow = v.bow > 0 and v.arrows <= 5,
    magic = string.format("%dpx", math.floor(math.min(128, v.magic) / 128 * 22 + 0.5)),
    hearts = hearts(v), note = noting and note.text or "", hasNote = noting, noNote = not noting, noteBad = note.bad,
  }
end

-- ------------------------------------------------------------------ what you can do now
local function placeRows(v, at)
  local rows = {}
  for _, p in ipairs(D.places) do
    local got, n = placeState(p, v)
    local done = n > 0 and got >= n
    local miss = missing(v, p.need)
    rows[#rows + 1] = { p = p, got = got, n = n, done = done, miss = miss, ready = #miss == 0 and not done }
  end
  return rows
end

local function canDo(v, at)
  local list = {}
  for _, r in ipairs(placeRows(v, at)) do
    if r.ready and r.p.kind ~= "shop" then
      local p = r.p
      local n, dir = dirText(at.x, at.y, p.x, p.y)
      if p.w ~= at.w then n = n + 100 end
      local left = r.n > 1 and ((r.n - r.got) .. " of " .. r.n .. " left. ") or ""
      list[#list + 1] = { id = p.id, name = p.name .. " " .. areaLabel(p.x, p.y), note = left .. p.how, n = n,
        dist = p.w ~= at.w and (p.w == "D" and "Dark World" or "Light World") or distText(n), dir = p.w ~= at.w and "" or dir,
        here = n == 0, kind = p.kind }
    end
  end
  for _, d in ipairs(D.dungeons) do
    if not dunBeaten(d, v) and #missing(v, d.need) == 0 then
      local n, dir = dirText(at.x, at.y, d.x, d.y)
      if d.w ~= at.w then n = n + 100 end
      local mb = missing(v, d.bossNeed)
      list[#list + 1] = { id = d.id, name = d.name, note = #mb > 0 and ("Boss needs " .. join(mb)) or ("Boss: " .. (d.boss ~= "" and d.boss or "none")),
        n = n, dist = d.w ~= at.w and (d.w == "D" and "Dark World" or "Light World") or distText(n), dir = d.w ~= at.w and "" or dir,
        here = n == 0, dun = true }
    end
  end
  table.sort(list, function(a, b) if a.n ~= b.n then return a.n < b.n end return a.name < b.name end)
  return list
end

-- ------------------------------------------------------------------ MAP page
local CELL, CLOSE = 6, 40                       -- world map: 6px a cell (192px); close-up: 40px a cell
local PIC_W, PIC_H = 186, 164
local function px(n) return string.format("%dpx", math.floor(n + 0.5)) end

local function markers(v, w, sel)
  local list = {}
  for _, r in ipairs(placeRows(v, nil)) do
    local p = r.p
    if p.w == w and not r.done then
      local kind = p.kind == "shop" and "shop" or (p.hid and "hid" or p.kind)
      list[#list + 1] = { id = p.id, l = px(p.x * CELL), t = px(p.y * CELL), text = kind == "shop" and "$" or (kind == "heart" and "+" or (kind == "hid" and "?" or "!")),
        k_item = kind == "item", k_heart = kind == "heart", k_shop = kind == "shop", k_hid = kind == "hid",
        sel = sel == p.id, ready = r.ready }
    end
  end
  for _, d in ipairs(D.dungeons) do
    if d.w == w then
      list[#list + 1] = { id = d.id, l = px(d.x * CELL), t = px(d.y * CELL), text = d.num, k_dun = true,
        done = dunBeaten(d, v), sel = sel == d.id, wide = #d.num > 1 }
    end
  end
  return list
end

local function pinTarget(id)
  if not id or id == "" then return nil end
  local p = BY_ID[id]
  if p then return { id = id, x = p.x, y = p.y, w = p.w, place = p } end
  local d = DUN_ID[id]
  if d then return { id = id, x = d.x, y = d.y, w = d.w, dun = d } end
  return nil
end

local function closeUp(v, cx, cy, w, at)
  local left = math.max(-(32 * CLOSE - PIC_W), math.min(0, -(cx * CLOSE - PIC_W / 2)))
  local top = math.max(-(32 * CLOSE - PIC_H), math.min(0, -(cy * CLOSE - PIC_H / 2)))
  local rings = {}
  for _, r in ipairs(placeRows(v, at)) do
    local p = r.p
    if p.w == w and not r.done then
      local x, y = p.x * CLOSE + left, p.y * CLOSE + top
      if x > -10 and x < PIC_W + 10 and y > -10 and y < PIC_H + 10 then
        rings[#rings + 1] = { l = px(x - 17), t = px(y - 17), secret = p.hid, spot = not p.hid }
      end
    end
  end
  for _, d in ipairs(D.dungeons) do
    if d.w == w and not dunBeaten(d, v) then
      local x, y = d.x * CLOSE + left, d.y * CLOSE + top
      if x > -10 and x < PIC_W + 10 and y > -10 and y < PIC_H + 10 then rings[#rings + 1] = { l = px(x - 17), t = px(y - 17), spot = true } end
    end
  end
  local out = { src = "asset:ui/close-" .. w .. ".png", l = px(left), t = px(top), rings = rings }
  if at.w == w then
    local lx, ly = at.x * CLOSE + left, at.y * CLOSE + top
    out.link = lx >= 0 and lx <= PIC_W and ly >= 0 and ly <= PIC_H
    out.linkL, out.linkT = px(lx - 7), px(ly - 7)
  end
  return out
end

local function screenLines(v, w, x, y)
  local ax, ay = math.floor(x / 4), math.floor(y / 4)
  local lines, secret = {}, false
  for _, r in ipairs(placeRows(v, nil)) do
    local p = r.p
    if p.w == w and math.floor(p.x / 4) == ax and math.floor(p.y / 4) == ay then
      local t
      if r.done then t = p.name .. ": got it"
      elseif p.hid then t = "Hidden: " .. p.name .. ". " .. p.how; secret = true
      else t = p.name .. ": " .. p.how end
      if not r.done and #r.miss > 0 then t = t .. " Needs " .. join(r.miss) .. "." end
      lines[#lines + 1] = { t = t, hid = p.hid and not r.done, dim = r.done }
    end
  end
  for _, d in ipairs(D.dungeons) do
    if d.w == w and math.floor(d.x / 4) == ax and math.floor(d.y / 4) == ay then
      local m = missing(v, d.need)
      lines[#lines + 1] = { t = d.name .. (dunBeaten(d, v) and ": beaten" or (#m > 0 and (": needs " .. join(m)) or ": you can go in")), dim = dunBeaten(d, v) }
    end
  end
  return lines, secret
end

local function worldPage(ui, v, at, out)
  local pin = pinTarget(ui.pin)
  local dwSeen = v.aga or v.nCrys > 0 or at.w == "D"
  local function world(w)
    local m = { marks = markers(v, w, pin and pin.id), here = at.w == w, link = at.w == w,
      linkL = px(at.x * CELL - 5), linkT = px(at.y * CELL - 5) }
    m.veil = w == "D" and not dwSeen
    m.open = not m.veil
    return m
  end
  out.wl, out.wd = world("L"), world("D")
  out.wl.here, out.wd.here = at.w == "L", at.w == "D"
  -- the screen picture and its card
  local cx, cy, cw = at.x, at.y, at.w
  if pin then cx, cy, cw = pin.x, pin.y, pin.w end
  out.pic = closeUp(v, cx, cy, cw, at)
  local card = {}
  if pin then
    local n, dir = dirText(at.x, at.y, pin.x, pin.y)
    local away = pin.w ~= at.w and (pin.w == "D" and "IN THE DARK WORLD" or "IN THE LIGHT WORLD") or (n == 0 and "ON THIS SCREEN" or (dir .. " FROM YOU"))
    out.pic.cap = areaLabel(pin.x, pin.y) .. " PINNED"
    if pin.place then
      local p = pin.place
      local got, n2 = placeState(p, v)
      local miss = missing(v, p.need)
      card.title = p.name
      card.sub = "PINNED - " .. regionName(p.x, p.y, p.w):upper() .. " " .. areaLabel(p.x, p.y) .. " - " .. away
      card.lines = { { t = p.how, hid = p.hid } }
      if n2 > 0 and got >= n2 then card.lines[#card.lines + 1] = { t = "Nothing left here: you got it.", dim = true }
      elseif n2 > 1 then card.lines[#card.lines + 1] = { t = (n2 - got) .. " of " .. n2 .. " still here." } end
      if #miss > 0 then card.lines[#card.lines + 1] = { t = "You still need " .. join(miss) .. ".", hid = true } end
    else
      local d = pin.dun
      local left, n2 = dunChests(d)
      local miss, mb = missing(v, d.need), missing(v, d.bossNeed)
      card.title = d.name
      card.sub = "PINNED - " .. areaLabel(d.x, d.y) .. " - " .. away
      card.lines = { { t = dunBeaten(d, v) and "Beaten." or (#miss > 0 and ("To get in: " .. join(miss)) or "You can get in.") , hid = #miss > 0 },
        { t = left .. " of " .. n2 .. " chests left." } }
      if d.boss ~= "" and not dunBeaten(d, v) then card.lines[#card.lines + 1] = { t = "Boss: " .. d.boss .. (#mb > 0 and (". Bring " .. join(mb) .. ".") or "."), hid = #mb > 0 } end
    end
    card.pinned = true
  else
    local lines, secret = screenLines(v, at.w, at.x, at.y)
    out.pic.cap = areaLabel(at.x, at.y) .. " YOU ARE HERE"
    card.title = regionName(at.x, at.y, at.w)
    card.sub = secret and "A SECRET AT THE RED CIRCLE" or (#lines > 0 and (#lines .. " THING" .. (#lines > 1 and "S" or "") .. " ON THIS SCREEN") or "NOTHING LEFT ON THIS SCREEN")
    card.lines = lines
    local nxt
    for _, c in ipairs(canDo(v, at)) do if c.n > 0 then nxt = c break end end
    card.hasNext = nxt ~= nil
    if nxt then card.next = nxt.name .. (nxt.dir ~= "" and (" - " .. nxt.dir) or ""); card.nextId = nxt.id end
  end
  out.card = card
end

-- dungeon map: the rooms of one floor laid out by room number (16 to a row, as the game numbers them)
local GRID_W, GRID_H = 290, 180
local function floorName(f) return f >= 0 and ((f + 1) .. "F") or ("B" .. (-f)) end

local function dungeonPage(ui, v, at, out)
  local d = DUN_ID[ui.dun or ""] or at.dun
  if not d then
    for _, x in ipairs(D.dungeons) do if not dunBeaten(x, v) then d = x break end end
    d = d or D.dungeons[1]
  end
  local inside = at.dun == d
  local floors, seen = {}, {}
  for _, r in ipairs(d.rooms) do if not seen[r[2]] then seen[r[2]] = true; floors[#floors + 1] = r[2] end end
  table.sort(floors, function(a, b) return a > b end)
  local fsel = tonumber(ui.dFloor)
  if not fsel or not seen[fsel] then fsel = inside and at.floor or 0 end
  if not seen[fsel] then fsel = floors[#floors] end
  local bossFloor
  for _, r in ipairs(d.rooms) do if r[1] == d.bossRoom then bossFloor = r[2] end end
  -- chests per room
  local chestsIn = {}
  for _, c in ipairs(d.chests) do
    chestsIn[c.room] = chestsIn[c.room] or {}
    table.insert(chestsIn[c.room], c)
  end
  local function leftIn(r)
    local n = 0
    for _, c in ipairs(chestsIn[r] or {}) do if room(c.room) & c.mask == 0 then n = n + 1 end end
    return n
  end
  local fl = {}
  for _, f in ipairs(floors) do
    local items = 0
    for _, r in ipairs(d.rooms) do if r[2] == f then items = items + leftIn(r[1]) end end
    fl[#fl + 1] = { f = f, name = floorName(f), on = f == fsel, here = inside and f == at.floor, boss = f == bossFloor and not dunBeaten(d, v), items = items > 0 }
  end
  -- rooms on the chosen floor
  local x0, y0, x1, y1 = 99, 99, -1, -1
  local onFloor = {}
  for _, r in ipairs(d.rooms) do
    if r[2] == fsel then
      local cx, cy = r[1] % 16, r[1] // 16
      x0, y0, x1, y1 = math.min(x0, cx), math.min(y0, cy), math.max(x1, cx), math.max(y1, cy)
      onFloor[#onFloor + 1] = r[1]
    end
  end
  local cols, rows = x1 - x0 + 1, y1 - y0 + 1
  local cell = math.floor(math.min(GRID_W / cols, GRID_H / rows, 64))
  local ox, oy = (GRID_W - cols * cell) / 2, (GRID_H - rows * cell) / 2
  local selRoom = tonumber(ui.dRoom) or (inside and at.room) or d.rooms[1][1]
  local rl = {}
  for _, r in ipairs(onFloor) do
    local cx, cy = r % 16 - x0, r // 16 - y0
    local n = leftIn(r)
    local has = chestsIn[r] ~= nil
    local isBoss = r == d.bossRoom
    rl[#rl + 1] = { id = r, l = px(ox + cx * cell + 2), t = px(oy + cy * cell + 2), w = px(cell - 4), h = px(cell - 4),
      here = inside and at.room == r, sel = selRoom == r and not (inside and at.room == r and ui.dRoom == nil),
      boss = isBoss and not dunBeaten(d, v), chest = n > 0, emptied = has and n == 0,
      tag = isBoss and (dunBeaten(d, v) and "" or "B") or (n > 0 and tostring(n) or ""),
      blink = selRoom == r and tick % 2 == 0 }
  end
  out.d = { name = d.name:upper(), floors = fl, rooms = rl }
  -- dungeon items
  local bit = 1 << (15 - d.idx)
  local keys = inside and v.keys or v.dkeys[d.idx]
  if keys == 0xFF then keys = 0 end
  out.d.noMap, out.d.noCompass, out.d.noBig = v.dmap & bit == 0, v.compass & bit == 0, v.bigkey & bit == 0
  out.d.keys = "Keys " .. keys
  local left, n = dunChests(d)
  out.d.count = left .. " of " .. n .. " chests left"
  -- picks
  local picks = {}
  for _, x in ipairs(D.dungeons) do
    picks[#picks + 1] = { id = x.id, text = x.num, sel = x == d, done = dunBeaten(x, v), dark = x.w == "D", here = at.dun == x }
  end
  out.d.picks = picks
  -- the room card
  local cs = chestsIn[selRoom] or {}
  local rf
  for _, r in ipairs(d.rooms) do if r[1] == selRoom then rf = r[2] end end
  local card = { lines = {} }
  if selRoom == d.bossRoom and d.boss ~= "" then
    card.title = d.boss
    local mb = missing(v, d.bossNeed)
    card.lines[#card.lines + 1] = { t = dunBeaten(d, v) and "Beaten." or (#mb > 0 and ("Bring " .. join(mb) .. ".") or "You have what it takes."), hid = #mb > 0 and not dunBeaten(d, v) }
  elseif #cs > 0 then
    card.title = #cs == 1 and "1 chest" or (#cs .. " chests")
  else
    card.title = inside and at.room == selRoom and "You are here" or "Nothing to collect"
  end
  for _, c in ipairs(cs) do
    local got = room(c.room) & c.mask ~= 0
    card.lines[#card.lines + 1] = { t = c.name .. (got and ": got it" or ""), dim = got }
  end
  if #card.lines == 0 then card.lines[1] = { t = "No chests in this room.", dim = true } end
  card.sub = (rf and floorName(rf) or "") .. " - " .. d.name:upper() .. (inside and at.room == selRoom and " - YOU ARE HERE" or "")
  card.picked = ui.dRoom ~= nil and ui.dRoom ~= ""
  out.dcard = card
  out.droom = { cap = (rf and floorName(rf) or "") .. (inside and at.room == selRoom and " YOU ARE HERE" or " ROOM"), link = inside and at.room == selRoom,
    boss = selRoom == d.bossRoom and not dunBeaten(d, v), chest = leftIn(selRoom) > 0 }
end

-- ------------------------------------------------------------------ COMPASS page
local SHOPS = { L = { "shop1", "shop2", "shop3" }, D = { "dshop1" } }
local function nearestShop(v, at)
  local best, bn, bdir
  for _, id in ipairs(SHOPS[at.w] or {}) do
    local p = BY_ID[id]
    if p and #missing(v, p.need) == 0 then
      local n, dir = dirText(at.x, at.y, p.x, p.y)
      if not best or n < bn then best, bn, bdir = p, n, dir end
    end
  end
  return best, bn, bdir
end

local function compassPage(ui, v, at, out)
  local shop, n, dir = nearestShop(v, at)
  local shopText = shop and (shop.name .. " " .. areaLabel(shop.x, shop.y)) or "No shop nearby"
  out.c = {
    bombs = tostring(v.bombs), bombsMax = v.bombs .. " / " .. v.maxBombs, bombsLow = v.bombs <= 2,
    arrows = tostring(v.arrows), arrowsMax = v.arrows .. " / " .. v.maxArrows, arrowsLow = v.bow > 0 and v.arrows <= 5,
    magic = math.floor(v.magic * 100 / 128 + 0.5) .. "%", magicLow = v.magic < 24,
    shop = shopText, shopDir = shop and (n == 0 and "HERE" or dir) or "", shopId = shop and shop.id or "",
    magicTip = v.hasBottle and "Green potion: the potion shop" or "Green potion: needs a bottle",
  }
  local tab = ui.cTab == "levels" and "levels" or "now"
  out.c.tabNow, out.c.tabLevels = tab == "now", tab == "levels"
  if tab == "now" then
    local rows = {}
    for _, c in ipairs(canDo(v, at)) do
      rows[#rows + 1] = { id = c.id, name = c.name, note = c.note, dist = c.dist, dir = c.dir, here = c.here }
    end
    out.c.rows = rows
    out.c.none = #rows == 0
  else
    local rows = {}
    for _, d in ipairs(D.dungeons) do
      local beaten = dunBeaten(d, v)
      local m, mb = missing(v, d.need), missing(v, d.bossNeed)
      local left, n2 = dunChests(d)
      local nn, dr = dirText(at.x, at.y, d.x, d.y)
      local state = beaten and "BEATEN" or ((#m == 0 and #mb == 0) and "READY" or "NEEDS")
      rows[#rows + 1] = { id = d.id, num = d.num, name = d.name, beaten = beaten, ready = state == "READY", needs = state == "NEEDS",
        state = state, getIn = #m > 0 and ("To get in: " .. join(m)) or "", hasIn = #m > 0 and not beaten,
        boss = #mb > 0 and (d.boss .. " needs " .. join(mb)) or "", hasBoss = #mb > 0 and not beaten,
        chests = left == 0 and ("All " .. n2 .. " chests opened") or (left .. " of " .. n2 .. " chests left"), dist = d.w ~= at.w and (d.w == "D" and "Dark World" or "Light World") or distText(nn),
        dir = d.w ~= at.w and "" or dr }
    end
    out.c.levels = rows
  end
end

-- ------------------------------------------------------------------ ITEMS page
local function itemsPage(ui, v, at, out)
  local cur = u8(Y_ITEM)
  local cells = {}
  local sel
  for _, it in ipairs(Y_ITEMS) do
    local y = yItem(v, it)
    local count = ""
    if it.key == "bombs" and y.own then count = tostring(v.bombs) end
    if it.key == "bow" and y.own then count = tostring(v.arrows) end
    cells[#cells + 1] = { id = it.id, src = y.own and y.icon or icon("empty"), own = y.own, none = not y.own, on = cur == it.id and y.own, count = count }
    if cur == it.id then sel = { name = y.name:upper(), icon = y.icon, desc = y.desc } end
  end
  out.i = { cells = cells, sel = sel or { name = "-", icon = icon("empty"), desc = "Nothing on Y" } }
  local function eq(name, src, own, label) return { name = label, src = src, own = own, none = not own } end
  local swords = { "sword", "sword2", "sword3", "sword4" }
  local shields = { "shield", "shield2", "shield3" }
  local mails = { "mail", "mail2", "mail3" }
  out.i.eq = {
    eq("sword", icon(swords[math.max(1, v.sword)] or "sword"), v.sword > 0 and v.sword < 0xFF, "SWORD"),
    eq("shield", icon(shields[math.max(1, v.shield)] or "shield"), v.shield > 0, "SHIELD"),
    eq("mail", icon(mails[v.mail + 1] or "mail"), true, "MAIL"),
    eq("boots", icon("boots"), v.boots > 0, "BOOTS"),
    eq("glove", icon(v.glove >= 2 and "glove2" or "glove"), v.glove > 0, v.glove >= 2 and "MITT" or "GLOVE"),
    eq("flippers", icon("flippers"), v.flippers > 0, "FLIPPERS"),
    eq("pearl", icon("pearl"), v.pearl > 0, "PEARL"),
    eq("half", icon("bottleG"), v.half > 0, "1/2 MAGIC"),
  }
  out.i.hp = (v.maxHp // 8) .. " hearts - Pieces " .. (v.pieces % 4) .. "/4"
  out.i.pend = {
    { name = "COURAGE", src = icon("pendG"), own = v.pend & 0x04 ~= 0 },
    { name = "POWER", src = icon("pendB"), own = v.pend & 0x02 ~= 0 },
    { name = "WISDOM", src = icon("pendR"), own = v.pend & 0x01 ~= 0 },
  }
  for _, p in ipairs(out.i.pend) do p.none = not p.own end
  local cr = {}
  local order = { 0x02, 0x10, 0x40, 0x20, 0x04, 0x01, 0x08 }
  for i, b in ipairs(order) do cr[#cr + 1] = { n = tostring(i), own = v.crys & b ~= 0, none = v.crys & b == 0 } end
  out.i.crys = cr
  out.i.showCrys = v.aga or v.nCrys > 0
  out.i.showPend = not out.i.showCrys
  -- the DO window (what A does)
  out.i.dos = {
    { t = v.glove >= 2 and "LIFT.2" or "LIFT.1", on = v.glove > 0 }, { t = "READ", on = v.book > 0 }, { t = "TALK", on = true },
    { t = "PULL", on = true }, { t = "RUN", on = v.boots > 0 }, { t = "SWIM", on = v.flippers > 0 },
  }
  for _, d in ipairs(out.i.dos) do d.off = not d.on end
end

-- ------------------------------------------------------------------ QUEST page and missables
local function stepDone(s, v)
  if s.id == "zelda" then return v.zelda end
  if PEND[s.id] then return v.pend & PEND[s.id] ~= 0 end
  if s.id == "ms" then return v.sword >= 2 and v.sword ~= 0xFF end
  if s.id == "aga" then return v.aga end
  local d = DUN_ID[s.go]
  if s.id:sub(1, 1) == "c" and d then return dunBeaten(d, v) end
  if s.id == "gt" then return room(13) & 0x800 ~= 0 end
  return false
end

local function questSteps(v)
  local steps, cur = {}, nil
  for _, s in ipairs(D.quest) do
    local done = stepDone(s, v)
    local d = DUN_ID[s.go]
    local need = d and d.need or (BY_ID[s.go] and BY_ID[s.go].need) or ""
    local miss = missing(v, need)
    steps[#steps + 1] = { s = s, done = done, miss = miss, hidden = s.gate == "dw" and not (v.aga or v.nCrys > 0) }
  end
  for _, st in ipairs(steps) do if not st.done and #st.miss == 0 and not st.hidden then cur = st break end end
  if not cur then for _, st in ipairs(steps) do if not st.done and not st.hidden then cur = st break end end end
  return steps, cur
end

local function missables(v, at)
  local list = {}
  local inDun = at.dun and at.dun.id or ""
  local hcLeft = dunChests(DUN_ID.hc)
  for _, m in ipairs(D.miss) do
    local state, why = "open", ""
    local r = m.rule
    if r == "beforeMS" then
      if v.sword >= 2 and v.sword ~= 0xFF then state = "lost" elseif v.nPend >= 3 then state = "risk"; why = "Pulling the Master Sword ends it" end
    elseif r == "caper" then
      if hcLeft == 0 then state = "got"
      elseif v.aga then state = "lost"
      elseif v.sword >= 2 then state = "risk"; why = hcLeft .. " castle chests still closed" end
    elseif r == "beforeAga" then
      if v.aga then state = "lost" elseif v.sword >= 2 then state = "risk"; why = "Agahnim ends it" end
    elseif r == "shield" then
      if v.shield >= 2 then state = room(276) & 0x30 ~= 0 and "got" or "lost" end
    elseif r == "beforePD" then
      if v.crys & CRYS.pd ~= 0 then state = "lost" elseif inDun == "pd" or (at.w == "D" and v.pearl > 0) then state = "risk"; why = "Do it before the palace" end
    elseif r == "beforeMitt" then
      if v.glove >= 2 then state = "lost" elseif inDun == "tt" then state = "risk"; why = "The Mitt is in this dungeon" end
    elseif r == "beforeBlind" then
      if v.crys & CRYS.tt ~= 0 then state = "lost" elseif inDun == "tt" then state = "risk"; why = "Only while the maiden follows" end
    elseif r == "trFirst" then
      if v.crys & CRYS.tr ~= 0 then state = (v.crys & ~CRYS.tr) == 0 and "got" or "lost"
      elseif v.crys ~= 0 then state = "lost"
      elseif v.aga then state = "risk"; why = "Any Dark World boss first ends it" end
    elseif r == "noTemper" then
      if v.sword >= 3 and v.sword ~= 0xFF then state = "lost" elseif v.glove >= 2 and v.pearl > 0 then state = "risk"; why = "Don't take the smiths' offer" end
    elseif r == "noBottle" then
      if v.hasBottle then state = "lost" end
    end
    list[#list + 1] = { id = m.id, name = m.name, what = m.what, where = m.where, tip = m.tip, state = state, why = why }
  end
  for _, b in ipairs(D.bosses) do
    local d = DUN_ID[b.dun]
    local beaten = d and dunBeaten(d, v)
    local state = beaten and "passed" or (inDun == b.dun and "risk" or "open")
    list[#list + 1] = { id = "b_" .. b.dun, name = b.name, what = b.what, where = d and d.name or "", tip = "One try per boss: " .. (d and d.boss or "") .. " doesn't come back.",
      state = state, why = state == "risk" and "The boss of this dungeon" or "", boss = true }
  end
  return list
end

local function questPage(ui, v, at, out)
  local steps, cur = questSteps(v)
  local rows, nDone = {}, 0
  local open = ui.qOpen
  for i, st in ipairs(steps) do
    if st.done then nDone = nDone + 1 end
    local isCur = cur == st
    rows[#rows + 1] = { id = st.s.id, n = i, name = st.hidden and "?????????" or st.s.name, where = st.hidden and "?????????" or st.s.where,
      done = st.done, cur = isCur, later = not st.done and not isCur and not st.hidden, hide = st.hidden,
      mark = st.done and "v" or (isCur and ">" or "-"),
      open = open == st.s.id and not st.hidden, flip = open == st.s.id and "" or st.s.id,
      how = st.s.how .. (#st.miss > 0 and not st.done and (" Still needed: " .. join(st.miss) .. ".") or ""), go = st.s.go }
  end
  local q = { rows = rows, count = nDone .. " OF " .. #steps .. " - TAP A STEP FOR HINTS" }
  if cur then
    q.now = cur.s.name
    q.nowWhere = (cur.s.gate == "dw" and "DARK WORLD" or "LIGHT WORLD") .. " > " .. cur.s.where:upper()
    q.nowHow = cur.s.how
    q.nowNeed = #cur.miss > 0 and ("You still need: " .. join(cur.miss)) or "You have everything it takes."
    q.nowGo = cur.s.go
    q.nowBlocked = #cur.miss > 0
  else
    q.now = "Defeat Ganon"; q.nowWhere = "PYRAMID OF POWER"; q.nowHow = "Silver arrows finish him."; q.nowNeed = ""; q.nowGo = "pyramid"
  end
  local cd = canDo(v, at)
  q.cando = #cd .. " things you can do now. See COMPASS."
  local list = missables(v, at)
  local risk = 0
  local mrows = {}
  for _, m in ipairs(list) do
    if m.state == "risk" then risk = risk + 1 end
    m.risk, m.lost, m.open, m.got, m.passed = m.state == "risk", m.state == "lost", m.state == "open", m.state == "got", m.state == "passed"
    m.chip = ({ risk = "AT RISK", lost = "LOST", open = "OPEN", got = "DONE", passed = "PASSED" })[m.state]
    m.hasWhy = m.why ~= ""
    mrows[#mrows + 1] = m
  end
  -- at-risk first, then open, then the rest
  local rank = { risk = 1, open = 2, got = 3, passed = 4, lost = 5 }
  table.sort(mrows, function(a, b)
    if rank[a.state] ~= rank[b.state] then return rank[a.state] < rank[b.state] end
    if (a.boss or false) ~= (b.boss or false) then return not a.boss end
    return a.name < b.name
  end)
  q.miss = mrows
  q.riskText = risk > 0 and (risk .. " AT RISK") or ""
  local tab = ui.qTab == "miss" and "miss" or "obj"
  q.tabObj, q.tabMiss = tab == "obj", tab == "miss"
  out.q = q
end

-- ------------------------------------------------------------------ HINTS page
local function hintGot(key, v)
  local k = {
    lamp = v.lamp > 0, boom = v.boom > 0, bow = v.bow > 0, boots = v.boots > 0, book = v.book > 0, glove = v.glove > 0,
    mirror = v.mirror >= 2, pearl = v.pearl > 0, flippers = v.flippers > 0, mushroom = v.mush > 0, powder = v.mush == 2,
    net = v.net > 0, hammer = v.hammer > 0, hook = v.hook > 0, fire = v.fire > 0, mitt = v.glove >= 2, icerod = v.ice > 0,
    shovel = v.flute > 0, flute = v.flute >= 2, somaria = v.somaria > 0, byrna = v.byrna > 0, cape = v.cape > 0,
    quake = v.quake > 0, ether = v.ether > 0, bombos = v.bombos > 0, msword = v.sword >= 2 and v.sword ~= 0xFF,
    tsword = v.sword >= 3 and v.sword ~= 0xFF, silvers = v.bow >= 3, half = v.half > 0, bmail = v.mail >= 1, rmail = v.mail >= 2,
    mshield = v.shield >= 3, bottle1 = u8(S + 0x3C9) & 2 ~= 0, bottle2 = u8(S + 0x3C9) & 1 ~= 0,
  }
  return k[key] or false
end

local function hintsPage(ui, v, at, out)
  local open = {}
  for k in string.gmatch(ui.hOpen or "", "[^,]+") do open[k] = true end
  local rows = {}
  for _, g in ipairs(D.hints) do
    rows[#rows + 1] = { head = true, title = g.title }
    for _, h in ipairs(g.rows) do
      local isOpen = open[h.key] or false
      local set = {}
      for k in pairs(open) do if k ~= h.key then set[#set + 1] = k end end
      if not isOpen then set[#set + 1] = h.key end
      local got = hintGot(h.key, v)
      rows[#rows + 1] = { row = true, key = h.key, name = h.name, text = h.text, got = got, open = isOpen, closed = not isOpen,
        next = table.concat(set, ","), where = h.where, hasWhere = isOpen and (BY_ID[h.where] ~= nil or DUN_ID[h.where] ~= nil) }
    end
  end
  out.h = { rows = rows }
end

-- ------------------------------------------------------------------ the hotbar (two Y items)
local function owned(v)
  local list = {}
  for _, it in ipairs(Y_ITEMS) do
    local y = yItem(v, it)
    list[#list + 1] = { id = it.id, own = y.own, src = y.own and y.icon or icon("empty"), name = y.name, none = not y.own }
  end
  return list
end

local function hotbar(ui, v, out)
  local list = owned(v)
  local by = {}
  for _, s in ipairs(list) do by[s.id] = s end
  local s1, s2 = tonumber(ui.hb1), tonumber(ui.hb2)
  local own = {}
  for _, s in ipairs(list) do if s.own then own[#own + 1] = s.id end end
  s1 = s1 or own[1] or 1
  if not s2 then
    s2 = 4
    for _, o in ipairs(own) do if o ~= s1 then s2 = o break end end
  end
  local cur = u8(Y_ITEM)
  local now, nxt = s1, s2
  if cur == s2 then now, nxt = s2, s1 end
  local function shown(id) local s = by[id] return s and s.own and s.name or "EMPTY" end
  out.hb = { s1 = s1, s2 = s2, now = shown(now), next = "> " .. shown(nxt), src = by[now] and by[now].own and by[now].src or icon("empty"),
    nowEmpty = not (by[now] and by[now].own) }
  if ui.hbPick == "1" then
    local function row(pick)
      local r = {}
      for _, s in ipairs(list) do if s.own then r[#r + 1] = { id = s.id, src = s.src, sel = s.id == pick } end end
      return r
    end
    out.hp = { open = true, row1 = row(s1), row2 = row(s2) }
  else
    out.hp = { open = false }
  end
end

-- ------------------------------------------------------------------ warnings before a point of no return
local dismissed = {}
local function warning(v, at, list)
  local function st(id) for _, m in ipairs(list) do if m.id == id then return m.state end end end
  local cands = {}
  if st("lightning") == "risk" and at.w == "L" and not at.indoors and at.x < 8 and at.y < 8 then
    cands[#cands + 1] = { id = "ms", title = "Before the Master Sword",
      text = "Pulling the sword fills Kakariko with guards. Lightning Link (catch the running man with the Boots) and Granny's Coming Along For the Ride are lost after it." }
  end
  if at.dun and at.dun.id == "ct" and not v.aga then
    local hcLeft = dunChests(DUN_ID.hc)
    cands[#cands + 1] = { id = "aga", title = "Before Agahnim",
      text = "Beating Agahnim ends Castle Caper" .. (hcLeft > 0 and (" (" .. hcLeft .. " castle chests still closed)") or "") .. " and Toppo the Line Thief." }
  end
  if at.dun and at.dun.id == "pd" and st("kiki") == "risk" then
    cands[#cands + 1] = { id = "kiki", title = "Monkey Business", text = "Mirror Kiki into the Light World while she follows you, before you go deeper." }
  end
  if at.dun and at.dun.id == "tt" and (st("cape") == "risk" or st("trap") == "risk") then
    cands[#cands + 1] = { id = "tt", title = "Thieves' Town",
      text = "A Cape Not Just For Titans needs doing before the big chest's Titan's Mitt, and It's a Trap! only works while the maiden follows you." }
  end
  if at.dun and at.dun.w == "D" and at.dun.id ~= "tr" and at.dun.id ~= "gt" and st("princess") == "risk" then
    cands[#cands + 1] = { id = "princess", title = "Turtle Rock first?",
      text = "Well Excuuuuuuse Me, Princess! needs Turtle Rock's boss before any other Dark World boss. Beating this boss loses it." }
  end
  for _, c in ipairs(cands) do if not dismissed[c.id] then return c end end
  return nil
end

-- ------------------------------------------------------------------ idle: back to MAP after 20 seconds
local IDLE_TICKS = 20 * 4
local idle, lastKey = 0, nil
local function uiKey(ui)
  local t = {}
  for _, k in ipairs({ "page", "pin", "mapView", "dun", "dFloor", "dRoom", "cTab", "qTab", "qOpen", "hOpen", "hbPick", "hb1", "hb2", "mapZoomL", "mapZoomD" }) do
    t[#t + 1] = tostring(ui[k])
  end
  return table.concat(t, "|")
end

-- ------------------------------------------------------------------ update
function update(ui)
  ui = ui or {}
  tick = tick + 1
  local mode = u8(MODE)
  if not inGame(mode) and ui.openEarly ~= "1" then
    return { waiting = true, ready = false, waitText = "Start or continue a game to open the companion." }
  end
  local v = readSave()
  local at = where(v, mode)
  local out = { waiting = false, ready = true, blink = tick % 2 == 0 }
  -- the scenery follows Link: Hyrule's grass, the Dark World's, or castle stone indoors
  out.thField = not at.indoors and at.w == "L"
  out.thDark = not at.indoors and at.w == "D"
  out.thStone = at.indoors
  out.bg = "asset:ui/" .. (at.indoors and "bg-stone" or (at.w == "D" and "bg-dark" or "bg-field")) .. ".png"
  topBar(v, at, out)
  hotbar(ui, v, out)
  local page = ui.page or "map"
  for _, p in ipairs({ "map", "compass", "items", "quest", "hints" }) do out["nav_" .. p] = page == p end
  local view = ui.mapView or (at.dun and "dungeon" or "world")
  out.viewWorld, out.viewDungeon = view ~= "dungeon", view == "dungeon"
  out.pinned = pinTarget(ui.pin) ~= nil
  if page == "map" then
    if view == "dungeon" then dungeonPage(ui, v, at, out) else worldPage(ui, v, at, out) end
  elseif page == "compass" then compassPage(ui, v, at, out)
  elseif page == "items" then itemsPage(ui, v, at, out)
  elseif page == "quest" then questPage(ui, v, at, out)
  elseif page == "hints" then hintsPage(ui, v, at, out) end
  -- a warning before a point of no return, over any page
  local w = warning(v, at, missables(v, at))
  out.warn = w and { show = true, id = w.id, title = w.title, text = w.text } or { show = false }
  -- 20 seconds without a tap anywhere but MAP: back to MAP
  local key = uiKey(ui)
  if key ~= lastKey then idle, lastKey = 0, key else idle = idle + 1 end
  if idle >= IDLE_TICKS and (page ~= "map" or ui.hbPick == "1") then
    idle = 0
    out.ui = { set = { hbPick = "", qOpen = "", hOpen = "" }, navigate = "map" }
  end
  return out
end

-- ------------------------------------------------------------------ actions (taps)
actions = {}

-- Puts Y item `id` (1..20, the item window's order) on Y: the menu's cursor ($0202) and the item Link uses ($0303),
-- the same pair the game sets when its menu closes. The HUD's item box redraws the next time the game redraws the HUD.
local function equip(id)
  local mode = u8(MODE)
  if mode ~= 0x07 and mode ~= 0x09 and mode ~= 0x0B then say("ONLY WHILE YOU PLAY", true) return false end
  local v = readSave()
  local it = Y_ITEMS[id]
  if not it then return false end
  local y = yItem(v, it)
  if not y.own then say("YOU DON'T HAVE THAT YET", true) return false end
  if u8(Y_ITEM) == id then say(y.name:upper() .. " IS ON Y") return true end
  local ok, why = mem.write8(W + Y_USE, HUD_TO_ITEM[id])
  if ok then ok, why = mem.write8(W + Y_ITEM, id) end
  if not ok then say("COULDN'T EQUIP: " .. tostring(why):upper(), true) return false end
  say(y.name:upper() .. " IS ON Y")
  return true
end

function actions.equip(id)
  id = tonumber(id)
  if id then equip(id) end
end

function actions.hotSwap(s1, s2)
  s1, s2 = tonumber(s1), tonumber(s2)
  if not s1 or not s2 then return end
  equip(u8(Y_ITEM) == s1 and s2 or s1)
end

-- A map marker: pin it, or unpin it when it's the one already pinned.
function actions.pin(id, cur)
  if id == cur then return { set = { pin = "" } } end
  return { set = { pin = id, mapView = "world" } }
end

-- MAP buttons on other pages: open MAP with that place pinned.
function actions.show(id)
  if not id or id == "" then return end
  return { set = { pin = id, mapView = "world" }, navigate = "map" }
end

-- A dungeon room: select it, or clear the selection when tapped again.
function actions.room(id, sel)
  if sel == true or sel == "true" then return { set = { dRoom = "" } } end
  return { set = { dRoom = tonumber(id) } }
end

function actions.dismiss(id)
  dismissed[tostring(id)] = true
end
