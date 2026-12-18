-- The chapter map for the Map page: the terrain as a little pixel-art picture, every unit on it, who each enemy can
-- reach this turn (the "danger" count per tile), and the fielded roster. Everything is read from RAM, plus the class
-- movement-cost tables in the ROM (through the unit's class pointer, so it works for every release the pack reads).
-- Addresses and how they were checked: NOTES.md.

local M = {}

-- RAM (the same in the USA and Europe cartridges). FE8 addresses: the app's cursor profile (CursorProfile.FE8), the
-- fireemblem8u decomp (gBmMapSize, gBmSt, gPlaySt, gActiveUnit) and khumam's FE8 pack.
M.SIZE = 0x0202E4D4         -- u16 width, u16 height, then u32 pointers: unit-id rows, terrain rows
M.UNIT_ROWS = 0x0202E4D8
M.TERRAIN_ROWS = 0x0202E4DC
M.CURSOR = 0x0202BCC4       -- u16 x, u16 y: the map cursor
M.CHAPTER = 0x0202BCFE      -- u8 chapter, then u8 phase (0 player, 0x40 ally, 0x80 enemy)
M.PHASE = 0x0202BCFF
M.TURN = 0x0202BD00
M.WEATHER = 0x0202BD05
M.ACTIVE = 0x03004E50       -- pointer to the unit the player picked (gActiveUnit)
M.BLUE, M.GREEN, M.RED = 0x0202BE4C, 0x0202DDCC, 0x0202CFBC
local STRIDE = 0x48

local function rom(a) return a >= 0x08000000 and a < 0x0A000000 end
local function ram(a) return a >= 0x02000000 and a < 0x02040000 end
local function s8(v) return v >= 128 and v - 256 or v end

-- Unit id (as on the map grid) -> RAM address. Player 1-62, allies 65-84, enemies 129-178.
function M.unitAddress(id)
  if id >= 1 and id <= 62 then return M.BLUE + (id - 1) * STRIDE end
  if id >= 65 and id <= 84 then return M.GREEN + (id - 65) * STRIDE end
  if id >= 129 and id <= 178 then return M.RED + (id - 129) * STRIDE end
  return nil
end

-- ---------------------------------------------------------------- the board
-- One fresh read per update: width, height, the unit id and terrain id of every tile (row strings).
function M.board()
  local w, h = mem.u16(M.SIZE), mem.u16(M.SIZE + 2)
  if w < 1 or h < 1 or w > 64 or h > 64 then return nil end
  local ur, tr = mem.u32(M.UNIT_ROWS), mem.u32(M.TERRAIN_ROWS)
  if not (ram(ur) and ram(tr)) then return nil end
  local units, terrain = {}, {}
  for y = 0, h - 1 do
    local a, b = mem.u32(ur + y * 4), mem.u32(tr + y * 4)
    if not (ram(a) and ram(a + w) and ram(b) and ram(b + w)) then return nil end
    units[y], terrain[y] = mem.read(a, w), mem.read(b, w)
  end
  return { w = w, h = h, units = units, terrain = terrain }
end

local function at(rowstr, x) return rowstr:byte(x + 1) end

-- ---------------------------------------------------------------- weapons a unit can attack with
-- Item attributes that lock a weapon to a character / class ability (the builder's table, from the game's own check).
local LOCKS = { { 0x800, 0x10000 }, { 0x40000, 0x10000000 }, { 0x80000, 0x20000000 }, { 0x100000, 0x40000000 },
                { 0x200000, 0x80000000 }, { 0x1000, 0x20000 }, { 0x400, 0x40000 } }

local function reach(item, u)
  -- the set of attack distances of every usable weapon
  local ranges = {}
  local abil = (rom(u.pc) and mem.u32(u.pc + 0x28) or 0) | (rom(u.pk) and mem.u32(u.pk + 0x28) or 0)
  local status = mem.u8(u.addr + 0x30) & 0x0F
  local any = false
  for s = 0, 4 do
    local v = mem.u16(u.addr + 0x1E + s * 2)
    local id, left = v & 0xFF, v >> 8
    if id ~= 0 then
      local it = item(id)
      local need = 0
      for _, l in ipairs(LOCKS) do if it.attr & l[1] ~= 0 then need = need | l[2] end end
      local usable = it.weapon and not it.staff and (it.unbreakable or left > 0)
        and (need == 0 or abil & need == need)
        and (it.attr & 0x400 ~= 0 or it.type >= 8 or mem.u8(u.addr + 0x28 + it.type) >= it.rank)
        and not (status == 3 and it.attr & 2 ~= 0)                -- silenced: no magic
      if usable and it.rmin > 0 and it.rmax >= it.rmin then
        for r = it.rmin, math.min(it.rmax, 15) do ranges[r] = true; any = true end
      end
    end
  end
  return any and ranges or nil
end

-- ---------------------------------------------------------------- one enemy's threat
local costCache = {}
local function costs(pk, weather)
  local off = (weather == 1 or weather == 2) and 0x40 or weather == 4 and 0x3C or 0x38
  local p = mem.u32(pk + off)
  if not rom(p) then return nil end
  local s = costCache[p]
  if not s then s = mem.read(p, 65); costCache[p] = s end
  return s
end

-- Every tile the unit can attack this turn: move as the game does (terrain costs of its class and the weather, never
-- through the other side's units), then its weapons' ranges from every tile it can stop on.
function M.threat(b, u, item, weather)
  if u.status == 2 or u.state & 0x20 ~= 0 then return nil end      -- asleep, or carried by someone
  if u.x >= b.w or u.y >= b.h then return nil end
  local ranges = reach(item, u)
  if not ranges then return nil end
  local w, h = b.w, b.h
  local move = 0
  if rom(u.pk) then move = mem.u8(u.pk + 0x12) + s8(mem.u8(u.addr + 0x1D)) end
  -- AI that holds its ground (the builder's rule from the game's AI bytes): it attacks only what is in range now
  local aiA, aiB = mem.u8(u.addr + 0x42), mem.u8(u.addr + 0x44)
  if aiB == 3 and aiA >= 3 and aiA <= 5 then move = 0 end
  if u.state & 0x800 ~= 0 then move = 0 end                     -- on a ballista
  move = math.max(0, math.min(move, 31))
  local cost = rom(u.pk) and costs(u.pk, weather) or nil
  if not cost then move = 0 end

  local side = u.id & 0x80
  local dist = {}
  local start = u.y * w + u.x
  dist[start] = 0
  local stops = { start }
  local buckets = {}
  for n = 0, move do buckets[n] = {} end
  buckets[0][1] = start
  for spent = 0, move do
    for _, i in ipairs(buckets[spent]) do
      if dist[i] == spent then
        local x, y = i % w, i // w
        for d = 1, 4 do
          local nx, ny = x, y
          if d == 1 then nx = x - 1 elseif d == 2 then nx = x + 1 elseif d == 3 then ny = y - 1 else ny = y + 1 end
          if nx >= 0 and nx < w and ny >= 0 and ny < h then
            local occ = at(b.units[ny], nx)
            if occ == 0 or (occ & 0x80) == side then
              local c = cost:byte(at(b.terrain[ny], nx) + 1) or 255
              local n = ny * w + nx
              local total = spent + c
              if c >= 1 and c < 255 and total <= move and (dist[n] == nil or total < dist[n]) then
                if dist[n] == nil then stops[#stops + 1] = n end
                dist[n] = total
                local q = buckets[total]
                q[#q + 1] = n
              end
            end
          end
        end
      end
    end
  end
  local hits = {}
  for _, i in ipairs(stops) do
    local x, y = i % w, i // w
    local occ = at(b.units[y], x)
    if occ == 0 or occ == u.id then
      for r in pairs(ranges) do
        for dy = -r, r do
          local ty = y + dy
          if ty >= 0 and ty < h then
            local dx = r - math.abs(dy)
            local tx = x - dx
            if tx >= 0 and tx < w then hits[ty * w + tx] = true end
            if dx ~= 0 then
              tx = x + dx
              if tx >= 0 and tx < w then hits[ty * w + tx] = true end
            end
          end
        end
      end
    end
  end
  return hits
end

-- ---------------------------------------------------------------- units on the map
-- Every living unit the game has on this map, with what the map needs. Fogged enemies (0x200) are left out, as the
-- player can't see them either, unless [withFog] (the Map page's Fog toggle): then they come too, marked u.fog.
function M.units(b, withFog)
  local list, byId = {}, {}
  local function add(id)
    local a = M.unitAddress(id)
    local pc = mem.u32(a)
    if not rom(pc) then return end
    local st = mem.u32(a + 0xC)
    local hp = mem.u8(a + 0x13)
    if hp == 0 or st & 0x1000C ~= 0 then return end              -- dead, not deployed, or gone
    local fog = id >= 128 and st & 0x200 ~= 0                       -- hidden by fog
    if fog and not withFog then return end
    local u = { id = id, addr = a, pc = pc, pk = mem.u32(a + 4), state = st, x = mem.u8(a + 0x10), y = mem.u8(a + 0x11),
                hp = hp, mhp = mem.u8(a + 0x12), status = mem.u8(a + 0x30) & 0x0F, fog = fog }
    if u.x >= b.w or u.y >= b.h then return end
    list[#list + 1] = u
    byId[id] = u
  end
  for id = 1, 62 do add(id) end
  for id = 65, 84 do add(id) end
  for id = 129, 178 do add(id) end
  return list, byId
end

-- ---------------------------------------------------------------- the danger counts, a few enemies per update
-- Counting every enemy at once can be slow on a big map: the work is spread over updates (DANGER_STEP enemies each),
-- and the counts are only published once every enemy has been counted, never half done.
local DANGER_STEP = 8
-- One cache per zone: "all" (the enemies the Map page counts) and "hidden" (only the enemies the fog hides).
local zones = {}

local function boardKey(b, enemies, weather)
  local parts = { string.char(b.w, b.h, weather & 0xFF) }
  for y = 0, b.h - 1 do parts[#parts + 1] = b.units[y]; parts[#parts + 1] = b.terrain[y] end
  for _, e in ipairs(enemies) do parts[#parts + 1] = mem.read(e.addr, STRIDE) end
  return table.concat(parts)
end

function M.danger(b, units, item, zone)
  zone = zone or "all"
  local danger = zones[zone] or { key = nil }
  local weather = mem.u8(M.WEATHER)
  local enemies = {}
  for _, u in ipairs(units) do if u.id >= 128 then enemies[#enemies + 1] = u end end
  local key = boardKey(b, enemies, weather)
  if key ~= danger.key then
    danger = { key = key, counts = {}, nextEnemy = 1, ready = #enemies == 0, pending = {} }
    zones[zone] = danger
  end
  if not danger.ready then
    local stop = math.min(#enemies, danger.nextEnemy + DANGER_STEP - 1)
    for n = danger.nextEnemy, stop do
      local hits = M.threat(b, enemies[n], item, weather)
      if hits then
        for i in pairs(hits) do danger.pending[i] = (danger.pending[i] or 0) + 1 end
      end
    end
    danger.nextEnemy = stop + 1
    if danger.nextEnemy > #enemies then
      danger.counts = danger.pending
      danger.ready = true
    end
  end
  return danger.ready and danger.counts or nil, #enemies
end

-- ---------------------------------------------------------------- the picture
-- 8 x 8 px a tile, 4bpp: written as 8 rows of 8 palette indexes (hex), drawn here once.
local function tile(rows)
  local out = {}
  for _, r in ipairs(rows) do
    for x = 1, 8, 2 do
      local lo, hi = tonumber(r:sub(x, x), 16), tonumber(r:sub(x + 1, x + 1), 16)
      out[#out + 1] = string.char(lo | (hi << 4))
    end
  end
  return table.concat(out)
end

-- Terrain palette (bank 0) in the game's own map colours; 0 is see-through.
local function bgr(hex)
  local r, g, b = tonumber(hex:sub(1, 2), 16) >> 3, tonumber(hex:sub(3, 4), 16) >> 3, tonumber(hex:sub(5, 6), 16) >> 3
  local v = r | (g << 5) | (b << 10)
  return string.char(v & 0xFF, v >> 8)
end
local function bank(colors)
  local out = {}
  for i = 1, 16 do out[i] = bgr(colors[i] or "000000") end
  return table.concat(out)
end

local TERRAIN_COLORS = { "000000", "7bc65a", "5aa54a", "d6c694", "b5a573", "317b39", "1e5229", "a57b4a", "6b4a29",
                         "4a8cde", "94c6f7", "8c8c9c", "5a5a6b", "e7dec6", "c65a39", "f7f7f7" }
-- Overlay banks: 1 danger (red), 2-4 units (player blue, enemy red, ally green; 5 = cursor white, 4 = outline),
-- 5-7 the same with the picked unit's corners in gold, 8 a player unit that has already acted (grey), 10 a hidden enemy.
local OVERLAY = {
  [1] = { "000000", "e83850", "8c1830" },
  [2] = { "000000", "3a6cf7", "a5c6ff", "000000", "101831", "ffffff" },
  [3] = { "000000", "e03a3a", "ffb5a5", "000000", "101831", "ffffff" },
  [4] = { "000000", "3ab55a", "b5f7a5", "000000", "101831", "ffffff" },
  [5] = { "000000", "3a6cf7", "a5c6ff", "000000", "101831", "ffd631" },
  [6] = { "000000", "e03a3a", "ffb5a5", "000000", "101831", "ffd631" },
  [7] = { "000000", "3ab55a", "b5f7a5", "000000", "101831", "ffd631" },
  [8] = { "000000", "8c8c94", "c6c6ce", "000000", "101831", "ffffff" },
  [9] = { "000000", "8c8c94", "c6c6ce", "000000", "101831", "ffd631" },
  -- 10-11 an enemy the fog hides: dark red with a white rim (11 when picked, gold corners)
  [10] = { "000000", "6b2131", "c66b7b", "000000", "f7f7f7", "ffffff" },
  [11] = { "000000", "6b2131", "c66b7b", "000000", "f7f7f7", "ffd631" },
}

local TILES = {
  [0] = tile { "00000000", "00000000", "00000000", "00000000", "00000000", "00000000", "00000000", "00000000" },
  -- terrain (bank 0)
  tile { "11111111", "11121111", "11111111", "11111111", "11111111", "11111211", "11111111", "11111111" },   -- 1 grass
  tile { "33333333", "33333333", "33343333", "33333333", "33333333", "33333343", "33333333", "33333333" },   -- 2 road / sand
  tile { "11155111", "11555511", "15555551", "55555555", "15555551", "11166111", "11166111", "11111111" },   -- 3 forest
  tile { "11177111", "11777711", "17777881", "77778888", "77788888", "17888881", "11111111", "11111111" },   -- 4 mountain
  tile { "1117f111", "117ff811", "17778881", "77788888", "77888888", "78888888", "11111111", "11111111" },   -- 5 peak
  tile { "99999999", "999aa999", "99999999", "99999999", "aa999999", "99999999", "99999aa9", "99999999" },   -- 6 water
  tile { "bbbbbbbb", "bccccccb", "bcbbbbcb", "bcbbbbcb", "bcbbbbcb", "bcbbbbcb", "bccccccb", "bbbbbbbb" },   -- 7 wall
  tile { "dddddddd", "ddddddbd", "dddddddd", "dddddddd", "dbdddddd", "dddddddd", "dddddddd", "dddddddd" },   -- 8 floor
  tile { "111ee111", "11eeee11", "1eeeeee1", "eeeeeeee", "1dddddd1", "1dd88dd1", "1dd88dd1", "11111111" },   -- 9 house / village / shop
  tile { "c1c11c1c", "cccccccc", "cddddddc", "cdd88ddc", "cdd88ddc", "cddddddc", "cccccccc", "11111111" },   -- 10 fort / gate / throne
  tile { "99999999", "34343434", "33333333", "33333333", "33333333", "33333333", "43434343", "99999999" },   -- 11 bridge
  tile { "dddddddd", "d888888d", "d8eeee8d", "d8e33e8d", "d8eeee8d", "d888888d", "dddddddd", "dddddddd" },   -- 12 chest
  tile { "dddddddd", "dd8888dd", "dd8338dd", "dd8338dd", "dd8338dd", "dd8338dd", "dd8888dd", "dddddddd" },   -- 13 door
  tile { "eeeeeeee", "e8888888", "eeeeeeee", "888e8888", "eeeeeeee", "e8888888", "eeeeeeee", "888e8888" },   -- 14 roof
  tile { "ffffffff", "fffaffff", "ffffffff", "fffffffa", "ffffffff", "faffffff", "ffffffff", "ffffffaf" },   -- 15 snow / glacier
  tile { "bbbbbbbb", "cccccccc", "77777777", "88888888", "77777777", "88888888", "77777777", "88888888" },   -- 16 cliff / fence
  tile { "dddddddd", "dd8dddbd", "dddddddd", "d8ddbddd", "dddddddd", "dddd8ddd", "dbdddddd", "dddddd8d" },   -- 17 rubble / ruins
}
local T = { grass = 1, road = 2, forest = 3, mountain = 4, peak = 5, water = 6, wall = 7, floor = 8, house = 9,
            fort = 10, bridge = 11, chest = 12, door = 13, roof = 14, snow = 15, cliff = 16, rubble = 17 }
-- overlay tiles
local DANGER1 = 18
TILES[18] = tile { "10101010", "00000000", "01010101", "00000000", "10101010", "00000000", "01010101", "00000000" }   -- 1 enemy
TILES[19] = tile { "10101010", "01010101", "10101010", "01010101", "10101010", "01010101", "10101010", "01010101" }   -- 2+
local UNIT, CORNERS, UNIT_CORNERS = 20, 21, 22
TILES[20] = tile { "00000000", "00444400", "04122140", "04211240", "04211240", "04122140", "00444400", "00000000" }
TILES[21] = tile { "55000055", "50000005", "00000000", "00000000", "00000000", "00000000", "50000005", "55000055" }
TILES[22] = tile { "55000055", "50444405", "04122140", "04211240", "04211240", "04122140", "50444405", "55000055" }
local TILESTR = table.concat(TILES, "", 0, #TILES)

local PALETTE
do
  local banks = { bank(TERRAIN_COLORS) }
  for i = 1, 11 do banks[#banks + 1] = bank(OVERLAY[i]) end
  PALETTE = table.concat(banks)
end

-- FE7 terrain ids (the same table as FE8's) -> picture tile
local TERRAIN_TILE = {}
for id, t in pairs({
  [0x02] = T.road, [0x0E] = T.road, [0x0F] = T.road,
  [0x03] = T.house, [0x04] = T.house, [0x05] = T.house, [0x06] = T.house, [0x07] = T.house, [0x08] = T.house,
  [0x30] = T.house, [0x24] = T.house, [0x38] = T.house,
  [0x09] = T.fort, [0x0A] = T.fort, [0x0B] = T.fort, [0x23] = T.fort, [0x1F] = T.fort,
  [0x0C] = T.forest, [0x0D] = T.forest,
  [0x10] = T.water, [0x15] = T.water, [0x16] = T.water, [0x36] = T.water, [0x3C] = T.water, [0x35] = T.water,
  [0x11] = T.mountain, [0x31] = T.mountain, [0x12] = T.peak,
  [0x13] = T.bridge, [0x14] = T.bridge, [0x34] = T.bridge,
  [0x17] = T.floor, [0x18] = T.floor, [0x2A] = T.floor, [0x2C] = T.floor, [0x2D] = T.floor, [0x2E] = T.floor,
  [0x27] = T.floor, [0x28] = T.floor, [0x29] = T.floor, [0x1D] = T.floor, [0x39] = T.floor, [0x3B] = T.floor,
  [0x19] = T.cliff, [0x32] = T.cliff, [0x26] = T.cliff, [0x1A] = T.wall, [0x1B] = T.wall, [0x33] = T.wall,
  [0x1C] = T.rubble, [0x25] = T.rubble, [0x37] = T.rubble, [0x2B] = T.rubble, [0x3A] = T.rubble,
  [0x1E] = T.door, [0x20] = T.chest, [0x21] = T.chest, [0x22] = T.roof, [0x2F] = T.snow,
}) do TERRAIN_TILE[id] = t end

local function u16le(v) return string.char(v & 0xFF, (v >> 8) & 0xFF) end

-- The map picture: terrain, then the danger stipple (when [showDanger]), then the units, the cursor and the picked unit.
-- opts: counts (tile index -> enemies), showDanger, cursor {x, y}, picked (unit id), byId
function M.picture(b, opts)
  local w, h = b.w, b.h
  local ground, red, top = {}, {}, {}
  local counts = opts.counts or {}
  for y = 0, h - 1 do
    local trow, urow = b.terrain[y], b.units[y]
    for x = 0, w - 1 do
      local i = y * w + x
      ground[#ground + 1] = u16le(TERRAIN_TILE[trow:byte(x + 1)] or T.grass)
      local c = opts.showDanger and counts[i] or 0
      red[#red + 1] = u16le(c >= 2 and (19 | (1 << 12)) or c == 1 and (DANGER1 | (1 << 12)) or 0)
      local id = urow:byte(x + 1)
      local u = id ~= 0 and opts.byId[id] or nil
      if not u and opts.fogAt and opts.fogAt[i] then u = opts.fogAt[i]; id = u.id end
      local isCursor = opts.cursor and opts.cursor.x == x and opts.cursor.y == y
      local isPicked = u ~= nil and opts.picked == id
      local entry = 0
      if u then
        local b0 = id < 64 and ((u.state & 0x2 ~= 0) and 8 or 2) or id < 128 and 4 or 3
        if u.fog then b0 = 10 end
        if isPicked then b0 = (b0 == 8 or b0 == 10) and b0 + 1 or b0 + 3 end
        entry = ((isCursor or isPicked) and UNIT_CORNERS or UNIT) | (b0 << 12)
      elseif isCursor then
        entry = CORNERS | (2 << 12)
      end
      top[#top + 1] = u16le(entry)
    end
  end
  local ok, key = pcall(gfx.tilemap, {
    width = w * 8, height = h * 8, scale = 1, stride = w, palette = PALETTE,
    layers = {
      { tiles = TILESTR, map = table.concat(ground), opaque = true },
      { tiles = TILESTR, map = table.concat(red) },
      { tiles = TILESTR, map = table.concat(top) },
    },
  })
  return ok and key or nil, ok and nil or key
end

return M
