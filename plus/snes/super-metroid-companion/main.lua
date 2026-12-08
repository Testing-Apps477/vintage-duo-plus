-- Super Metroid (Japan, USA) companion, in four pages like the pause screen: the area map with Samus on it,
-- her status (beams, items, ammo), the areas (sectors) with how many of their items she has, and a mission log.
--
-- Reads work RAM only (bank $7E). Addresses: Data Crystal's and P.JBoy's Super Metroid RAM maps and the
-- LiveSplit autosplitter. The maps are drawn from room data (smmap.lua), not from the ROM. See NOTES.md.

local ROOMS = pack.require("rooms")
local MAP = pack.require("smmap")

local W = 0x7E0000
local function u8(a) return mem.u8(W + a) end
local function u16(a) return mem.u16(W + a) end

local GAME_STATE = 0x0998
local AREA, ROOM = 0x079F, 0x079B
local ROOM_MAP_X, ROOM_MAP_Y = 0x07A1, 0x07A3
local SAMUS_X, SAMUS_Y = 0x0AF6, 0x0AFA
local EXPLORED = 0x07F7 -- 0x100 bytes: the current area's explored map tiles, one bit each
local MAP_COLLECTED = 0x0789 -- the current area's map station has been used
local ITEMS_EQUIPPED, ITEMS_COLLECTED = 0x09A2, 0x09A4
local BEAMS_EQUIPPED, BEAMS_COLLECTED = 0x09A6, 0x09A8
local ENERGY, MAX_ENERGY = 0x09C2, 0x09C4
local MISSILES, MAX_MISSILES = 0x09C6, 0x09C8
local SUPERS, MAX_SUPERS = 0x09CA, 0x09CC
local PBS, MAX_PBS = 0x09CE, 0x09D0
local MAX_RESERVE, RESERVE = 0x09D4, 0x09D6
local IGT_FRAMES, IGT_SECONDS, IGT_MINUTES, IGT_HOURS = 0x09DA, 0x09DC, 0x09DE, 0x09E0
local BOSSES = 0xD828 -- one byte per area, Crateria first
local ITEM_FLAGS = 0xD870 -- one bit per item location (smmap.items)

local AREAS = { [0] = "Crateria", "Brinstar", "Norfair", "Wrecked Ship", "Maridia", "Tourian", "Ceres Station" }
local AREA_COLORS = { [0] = "#5f8f9f", "#4f9a4a", "#c8553d", "#a09a6a", "#3f7fbf", "#9a6ab0", "#7a7a8a" }

local ITEMS = {
  { name = "Morph Ball", short = "MORPH BALL", bit = 0x0004 },
  { name = "Bombs", short = "BOMBS", bit = 0x1000 },
  { name = "Spring Ball", short = "SPRING BALL", bit = 0x0002 },
  { name = "Hi-Jump Boots", short = "HI-JUMP", bit = 0x0100 },
  { name = "Speed Booster", short = "SPEED BOOSTER", bit = 0x2000 },
  { name = "Space Jump", short = "SPACE JUMP", bit = 0x0200 },
  { name = "Screw Attack", short = "SCREW ATTACK", bit = 0x0008 },
  { name = "Grapple Beam", short = "GRAPPLE", bit = 0x4000 },
  { name = "X-Ray Scope", short = "X-RAY", bit = 0x8000 },
}
local SUITS = {
  { name = "Varia Suit", short = "VARIA", bit = 0x0001 },
  { name = "Gravity Suit", short = "GRAVITY", bit = 0x0020 },
}
local BEAMS = {
  { name = "Charge Beam", short = "CHARGE", bit = 0x1000 },
  { name = "Ice Beam", short = "ICE", bit = 0x0002 },
  { name = "Wave Beam", short = "WAVE", bit = 0x0001 },
  { name = "Spazer", short = "SPAZER", bit = 0x0004 },
  { name = "Plasma Beam", short = "PLASMA", bit = 0x0008 },
}

-- Bit in the area's boss byte ($7E:D828 + area), as the autosplitter's bossFlagEnum.
local BOSS_LIST = {
  { name = "Bomb Torizo", area = 0, bit = 0x04 },
  { name = "Spore Spawn", area = 1, bit = 0x02 },
  { name = "Kraid", area = 1, bit = 0x01, major = true },
  { name = "Crocomire", area = 2, bit = 0x02 },
  { name = "Phantoon", area = 3, bit = 0x01, major = true },
  { name = "Botwoon", area = 4, bit = 0x02 },
  { name = "Draygon", area = 4, bit = 0x01, major = true },
  { name = "Golden Torizo", area = 2, bit = 0x04 },
  { name = "Ridley", area = 2, bit = 0x01, major = true },
  { name = "Mother Brain", area = 5, bit = 0x02, major = true },
}

local PAGES = { "map", "status", "sectors", "log" }
local PAGE_TITLES = { map = "MAP", status = "STATUS", sectors = "SECTORS", log = "LOG" }

local function popcount(v)
  local n = 0
  while v ~= 0 do
    n = n + (v & 1)
    v = v >> 1
  end
  return n
end

local function upgrades(list, collected, equipped)
  local out = {}
  for _, it in ipairs(list) do
    local has = collected & it.bit ~= 0
    local off = has and (equipped & it.bit == 0) -- collected but switched off on the pause screen
    out[#out + 1] = {
      name = it.name, short = it.short,
      has = has, off = off, on = has and not off, missing = not has,
    }
  end
  return out
end

-- The game is past the title and file select (gameplay, doors, pause, cutscenes) with a believable Samus.
local function inGame()
  local state = u8(GAME_STATE)
  local maxEnergy = u16(MAX_ENERGY)
  return state >= 0x06 and state <= 0x28 and maxEnergy >= 99 and maxEnergy <= 1499
end

-- ---- Item locations -------------------------------------------------------------------------------------

local itemFlags = ""
local function itemTaken(bit)
  local byte = itemFlags:byte(bit // 8 + 1) or 0
  return byte & (1 << (bit % 8)) ~= 0
end

-- itemsAt[area][x * 32 + y] = flag bit, itemsIn[area] = { bits }
local itemsAt, itemsIn = {}, {}
for _, it in ipairs(MAP.items) do
  local area, x, y, bit = it[1], it[2], it[3], it[4]
  itemsAt[area] = itemsAt[area] or {}
  itemsAt[area][x * 32 + y] = bit
  itemsIn[area] = itemsIn[area] or {}
  table.insert(itemsIn[area], bit)
end

-- ---- The map --------------------------------------------------------------------------------------------
-- Our own map art: one 8 x 8 tile per (left, right, top, bottom edge) x content, drawn the way the pause map
-- reads: a filled room cell, walls on its outer edges, a gap in the wall for a door, a dot for an item not yet
-- taken, a block for a station, stripes for an elevator shaft or a tube. Palette bank 0 is explored, bank 1
-- known from the map station but not explored yet.

local function buildTiles()
  local parts = { string.rep("\0", 32) } -- tile 0: nothing
  for code = 0, 80 do
    local bottom, top = code % 3, (code // 3) % 3
    local right, left = (code // 9) % 3, code // 27
    for content = 0, 3 do
      local px = {}
      for y = 0, 7 do
        for x = 0, 7 do
          local c = 1
          if content == 1 and x >= 3 and x <= 4 and y >= 3 and y <= 4 then c = 4 end
          if content == 2 and x >= 2 and x <= 5 and y >= 2 and y <= 5 then c = 5 end
          if content == 3 and (x == 2 or x == 5) then c = 6 end
          local function edge(kind, along)
            if kind == 1 then return 2 end
            if kind == 2 then return (along >= 3 and along <= 4) and 3 or 2 end
            return nil
          end
          local e = nil
          if x == 0 then e = edge(left, y) end
          if not e and x == 7 then e = edge(right, y) end
          if not e and y == 0 then e = edge(top, x) end
          if not e and y == 7 then e = edge(bottom, x) end
          px[y * 8 + x] = e or c
        end
      end
      local bytes = {}
      for i = 0, 31 do
        bytes[i + 1] = string.char(px[i * 2] | (px[i * 2 + 1] << 4))
      end
      parts[#parts + 1] = table.concat(bytes)
    end
  end
  return table.concat(parts)
end

local function bgr(hex)
  local r, g, b = tonumber(hex:sub(2, 3), 16), tonumber(hex:sub(4, 5), 16), tonumber(hex:sub(6, 7), 16)
  return (r >> 3) | ((g >> 3) << 5) | ((b >> 3) << 10)
end

local function bank(colors)
  local out = {}
  for i = 0, 15 do
    out[#out + 1] = string.pack("<I2", colors[i] and bgr(colors[i]) or 0)
  end
  return table.concat(out)
end

local TILES = buildTiles()
local PALETTE = bank({ [1] = "#b03a78", [2] = "#f4eef8", [3] = "#ffb347", [4] = "#ffffff", [5] = "#ffd84a", [6] = "#6a1a48" })
  .. bank({ [1] = "#24407a", [2] = "#9fb6e0", [3] = "#5f7fc0", [4] = "#cfe0ff", [5] = "#9fb6e0", [6] = "#16284e" })

-- A fixed 56 x 24 tile window of the 64 x 32 pause map, centred on the area's rooms (no area is wider or taller).
local VIEW_W, VIEW_H = 56, 24
local TILE_PX = 9 -- layout px per map tile: the map image is shown at 504 x 216 (style.css)

local views = {}
for area, cells in pairs(MAP.cells) do
  local x0, y0, x1, y1 = 99, 99, -1, -1
  for i = 1, #cells, 3 do
    x0, y0 = math.min(x0, cells[i]), math.min(y0, cells[i + 1])
    x1, y1 = math.max(x1, cells[i]), math.max(y1, cells[i + 1])
  end
  -- centred on the area's rooms (the window may start left of or above the pause map's first cell)
  local vx = x0 - (VIEW_W - (x1 - x0 + 1)) // 2
  local vy = y0 - (VIEW_H - (y1 - y0 + 1)) // 2
  views[area] = { x = vx, y = vy }
end

local function isExplored(bits, x, y)
  if x < 0 or x > 63 or y < 0 or y > 31 then return false end
  local i = (x >= 32 and 0x80 or 0) + y * 4 + (x & 31) // 8
  local byte = bits:byte(i + 1) or 0
  return byte & (0x80 >> (x & 7)) ~= 0
end

-- The explored bitmap may count rows from the room header's map Y (one above the pause map's): found out from
-- the cell Samus stands in, which is always explored.
local rowShift = 0
local mapCache = { key = nil, image = nil, explored = 0, cells = 0 }

local function drawMap(area, explored, mapKnown)
  local cells = MAP.cells[area]
  local view = views[area]
  if not cells or not view then return nil end
  local key = area .. (mapKnown and "M" or "-") .. rowShift .. explored .. itemFlags
  if mapCache.key == key then return mapCache end
  local grid = {}
  local seen, total = 0, 0
  local at = itemsAt[area] or {}
  for i = 1, #cells, 3 do
    local x, y, tile = cells[i], cells[i + 1], cells[i + 2]
    total = total + 1
    local done = isExplored(explored, x, y - rowShift)
    if done then seen = seen + 1 end
    if done or mapKnown then
      local bit = at[x * 32 + y]
      if bit and itemTaken(bit) and (tile - 1) % 4 == 1 then tile = tile - 1 end
      local gx, gy = x - view.x, y - view.y
      if gx >= 0 and gx < VIEW_W and gy >= 0 and gy < VIEW_H then
        grid[gy * VIEW_W + gx] = tile | (done and 0 or 0x1000)
      end
    end
  end
  local out = {}
  for i = 0, VIEW_W * VIEW_H - 1 do
    out[i + 1] = string.pack("<I2", grid[i] or 0)
  end
  local ok, image = pcall(gfx.tilemap, {
    layers = { { tiles = TILES, map = table.concat(out), palette = PALETTE, stride = VIEW_W } },
    x = 0, y = 0, width = VIEW_W * 8, height = VIEW_H * 8,
  })
  mapCache = { key = key, image = ok and image or nil, explored = seen, cells = total }
  return mapCache
end

local function mapPage(area, roomId)
  local view = views[area]
  local explored = mem.read(W + EXPLORED, 0x100)
  local mapKnown = u8(MAP_COLLECTED) ~= 0

  -- Samus's cell: the room's top left cell plus the screen she is in (a screen is one map tile).
  local room = MAP.rooms[roomId]
  local rx, ry
  if room and room[1] == area then
    rx, ry = room[2], room[3]
  else
    rx, ry = u8(ROOM_MAP_X), u8(ROOM_MAP_Y) + 1
  end
  local sx, sy = rx + u16(SAMUS_X) // 256, ry + u16(SAMUS_Y) // 256
  local here0, here1 = isExplored(explored, sx, sy), isExplored(explored, sx, sy - 1)
  if here0 ~= here1 then rowShift = here1 and 1 or 0 end

  local m = view and drawMap(area, explored, mapKnown)
  if not m or not m.image then
    return { has = false, none = true, status = area == 6 and "NO MAP ON CERES" or "NO MAP DATA" }
  end
  local onMap = view and sx >= view.x and sx < view.x + VIEW_W and sy >= view.y and sy < view.y + VIEW_H
  return {
    has = true, none = false, image = m.image, onMap = onMap,
    x = ((sx - view.x) * 8 + 4) * TILE_PX / 8, y = ((sy - view.y) * 8 + 4) * TILE_PX / 8,
    explored = m.cells > 0 and (m.explored * 100 // m.cells) or 0,
    known = mapKnown,
    coords = string.format("X%02d Y%02d", sx, sy),
  }
end

-- ---- Pages ----------------------------------------------------------------------------------------------

local function sectorList(currentArea)
  local list = {}
  for area = 0, 5 do
    local bits = itemsIn[area] or {}
    local got = 0
    for _, bit in ipairs(bits) do
      if itemTaken(bit) then got = got + 1 end
    end
    local bosses, beaten = {}, 0
    for _, b in ipairs(BOSS_LIST) do
      if b.area == area then
        local dead = u8(BOSSES + b.area) & b.bit ~= 0
        if dead then beaten = beaten + 1 end
        bosses[#bosses + 1] = { name = b.name, dead = dead, alive = not dead, major = b.major == true }
      end
    end
    local total = #bits
    list[#list + 1] = {
      name = AREAS[area]:upper(), color = AREA_COLORS[area],
      got = got, total = total, hasItems = total > 0,
      percent = total > 0 and (got * 100 // total) or 0,
      text = total > 0 and string.format("%d/%d", got, total) or "--",
      complete = total > 0 and got == total,
      here = area == currentArea,
      bosses = bosses,
    }
  end
  return list
end

function update(ui)
  ui = ui or {}
  if not inGame() then
    return { ready = false, waiting = "Start or load a game" }
  end
  itemFlags = mem.read(W + ITEM_FLAGS, 20)

  local energy, maxEnergy = u16(ENERGY), u16(MAX_ENERGY)
  local reserve, maxReserve = u16(RESERVE), u16(MAX_RESERVE)
  local collected, equipped = u16(ITEMS_COLLECTED), u16(ITEMS_EQUIPPED)
  local beams, beamsOn = u16(BEAMS_COLLECTED), u16(BEAMS_EQUIPPED)
  local maxMissiles, maxSupers, maxPbs = u16(MAX_MISSILES), u16(MAX_SUPERS), u16(MAX_PBS)

  -- Item collection the way the game's own percentage counts it: 100 items in all.
  local tanks = (maxEnergy - 99) // 100
  local reserves = maxReserve // 100
  local upgradesFound = popcount(collected & 0xF32F) + popcount(beams & 0x100F)
  local found = tanks + reserves + maxMissiles // 5 + maxSupers // 5 + maxPbs // 5 + upgradesFound

  local bosses, majors = {}, 0
  for _, b in ipairs(BOSS_LIST) do
    local dead = u8(BOSSES + b.area) & b.bit ~= 0
    if dead and b.major then majors = majors + 1 end
    bosses[#bosses + 1] = {
      name = b.name:upper(), area = AREAS[b.area], dead = dead, alive = not dead, major = b.major == true,
      state = dead and "DEFEATED" or "--",
    }
  end

  local area = u8(AREA)
  local roomId = u16(ROOM)
  local h, m, s = u16(IGT_HOURS), u16(IGT_MINUTES), u16(IGT_SECONDS)

  local tankList = {}
  local fullTanks = energy // 100
  for i = 1, tanks do tankList[i] = { full = i <= fullTanks } end

  local page = ui.page or "map"
  local index = 1
  for i, p in ipairs(PAGES) do
    if p == page then index = i end
  end

  local out = {
    ready = true,
    page = page,
    prev = PAGES[(index - 2) % #PAGES + 1], next = PAGES[index % #PAGES + 1],
    prevTitle = PAGE_TITLES[PAGES[(index - 2) % #PAGES + 1]], nextTitle = PAGE_TITLES[PAGES[index % #PAGES + 1]],
    area = (AREAS[area] or "Unknown"):upper(),
    areaColor = AREA_COLORS[area] or "#555",
    room = ROOMS[roomId] or string.format("Room %04X", roomId),
    time = string.format("%d:%02d:%02d", h, m, s),
    energy = energy, maxEnergy = maxEnergy,
    energyLow = energy < 30,
    energyText = string.format("%02d", energy % 100),
    tanks = tankList, tankCount = tanks,
    reserve = reserve, maxReserve = maxReserve, hasReserve = maxReserve > 0,
    missiles = u16(MISSILES), maxMissiles = maxMissiles,
    supers = u16(SUPERS), maxSupers = maxSupers,
    pbs = u16(PBS), maxPbs = maxPbs,
    found = found,
    percent = found .. "%",
    majors = majors .. "/5",
  }

  if page == "map" then
    out.map = mapPage(area, roomId)
    local inArea = itemsIn[area] or {}
    local got = 0
    for _, bit in ipairs(inArea) do
      if itemTaken(bit) then got = got + 1 end
    end
    out.map.items = #inArea > 0 and string.format("ITEMS %d/%d", got, #inArea) or "NO ITEMS"
    out.map.exploredText = out.map.has and string.format("EXPLORED %d%%", out.map.explored) or ""
  elseif page == "status" then
    out.beams = upgrades(BEAMS, beams, beamsOn)
    out.suits = upgrades(SUITS, collected, equipped)
    out.items = upgrades(ITEMS, collected, equipped)
  elseif page == "sectors" then
    out.sectors = sectorList(area)
  elseif page == "log" then
    out.bosses = bosses
    out.counts = {
      { name = "ENERGY TANKS", text = tanks .. "/14" },
      { name = "RESERVE TANKS", text = reserves .. "/4" },
      { name = "MISSILE PACKS", text = (maxMissiles // 5) .. "/46" },
      { name = "SUPER MISSILE PACKS", text = (maxSupers // 5) .. "/10" },
      { name = "POWER BOMB PACKS", text = (maxPbs // 5) .. "/10" },
      { name = "UPGRADES", text = upgradesFound .. "/16" },
    }
  end
  return out
end
