-- The Legend of Zelda (USA Rev 1): everything this pack draws or knows about places is read from the
-- player's own cartridge here, so the pack ships no game data. Offsets are into the PRG ROM without its
-- iNES header (the app maps it at 0x1000000). Layout, square and room-attribute formats follow
-- aldonunez's Zelda 1 disassembly (LayoutRoomOW, LevelBlockAttrs A-F, LevelInfo).
local M = {}

local ROM = 0x1000000
local BASE = 0x14000                  -- banks 5-6: room layouts, squares, level blocks, level info
local B = ""                          -- 0x14000..0x19FFF, read once

local OFF = {
  blockOW = 99328, layouts = 87064, coldir = 0x19D0F, prim = 0x1697C, sec = 0x169B4,
  infoOW = 103168, infoUW = 103420, uwQ1a = 100096, uwQ1b = 100864, q2 = 1536,
  chrCommon = 34687, chrMisc = 36479, chrOW = 51515, chrUW = 49435,
}
M.OFF = OFF

local function b(o) return B:byte(o - BASE + 1) end
M.b = b

-- The 64-colour NES master palette (2C02, as FCEUX shows it), as RGB.
local NES = {
  0x545454,0x001E74,0x081090,0x300088,0x440064,0x5C0030,0x540400,0x3C1800,0x202A00,0x083A00,0x004000,0x003C00,0x00323C,0x000000,0x000000,0x000000,
  0x989698,0x084CC4,0x3032EC,0x5C1EE4,0x8814B0,0xA01464,0x982220,0x783C00,0x545A00,0x287200,0x087C00,0x007628,0x006678,0x000000,0x000000,0x000000,
  0xECEEEC,0x4C9AEC,0x787CEC,0xB062EC,0xE454EC,0xEC58B4,0xEC6A64,0xD48820,0xA0AA00,0x74C400,0x4CD020,0x38CC6C,0x38B4CC,0x3C3C3C,0x000000,0x000000,
  0xECEEEC,0xA8CCEC,0xBCBCEC,0xD4B2EC,0xECAEEC,0xECAED4,0xECB4B0,0xE4C490,0xCCD278,0xB4DE78,0xA8E290,0x98E2B4,0xA0D6E4,0xA0A2A0,0x000000,0x000000,
}
function M.rgb(c) return NES[(c & 0x3F) + 1] end
function M.hex(c) return string.format("#%06x", NES[(c & 0x3F) + 1]) end
local function bgr555(c)
  local v = NES[(c & 0x3F) + 1]
  local r, g, bl = (v >> 16) & 0xFF, (v >> 8) & 0xFF, v & 0xFF
  return (r >> 3) | ((g >> 3) << 5) | ((bl >> 3) << 10)
end

-- A gfx palette string (32 bytes a bank) from 16 NES colour indices: 4 banks of 4.
function M.palette(colors)
  local out = {}
  for bank = 0, 3 do
    for i = 0, 15 do
      local c = i < 4 and colors[bank * 4 + i + 1] or 0x0F
      out[#out + 1] = string.pack("<I2", bgr555(c))
    end
  end
  return table.concat(out)
end

-- NES 2bpp tiles (16 bytes) to the app's 4bpp tiles (32 bytes, low nibble = left pixel).
local SPREAD = {}
for v = 0, 255 do
  local s = 0
  for k = 0, 3 do
    s = s | (((v >> (7 - 2 * k)) & 1) << (8 * k)) | (((v >> (6 - 2 * k)) & 1) << (8 * k + 4))
  end
  SPREAD[v] = s
end
local function to4bpp(chr, out)
  for t = 0, #chr // 16 - 1 do
    local o = t * 16
    for y = 1, 8 do
      local lo, hi = chr:byte(o + y), chr:byte(o + 8 + y)
      out[#out + 1] = string.pack("<I4", SPREAD[lo] + 2 * SPREAD[hi])
    end
  end
end

-- The background tile set the game loads at PPU $1000 for the overworld or the dungeons (256 tiles).
local function tileset(area)
  local out = {}
  to4bpp(mem.read(ROM + OFF.chrCommon, 0x700), out)
  to4bpp(mem.read(ROM + (area == "uw" and OFF.chrUW or OFF.chrOW), 0x820), out)
  to4bpp(mem.read(ROM + OFF.chrMisc, 0xE0), out)
  return table.concat(out)
end

function M.load()
  if B ~= "" then return true end
  local ok, s = pcall(mem.read, ROM + BASE, 0x6000)
  if not ok or not s or #s < 0x6000 then return false end
  B = s
  M.tilesOW = tileset("ow")
  M.tilesUW = tileset("uw")
  local pal = {}
  for i = 0, 15 do pal[i + 1] = b(OFF.infoOW + 3 + i) end
  M.paletteOW = M.palette(pal)
  M.owColors = pal
  return true
end

-- ------------------------------------------------------------------ the overworld
-- Room attributes A-F (128 rooms each). Q2 patches the copy in RAM the same way the game does.
local Q2PATCH = { [0x0E] = 0x7B, [0x0F] = 0x83, [0x22] = 0x84, [0x34] = 0x0F, [0x3C] = 0x0B, [0x45] = 0x12, [0x74] = 0x7A, [0x8B] = 0x2F }
local owAttr = { {}, {} }
function M.owAttrs(quest)
  local q = quest == 1 and 2 or 1
  local t = owAttr[q]
  if t.ready then return t end
  for i = 0, 767 do t[i] = b(OFF.blockOW + i) end
  if q == 2 then
    for off, v in pairs(Q2PATCH) do t[128 + off] = v end   -- attribute B: the cave behind the entrance
    t[3 * 128 + 11] = 0x7B; t[3 * 128 + 60] = 0x7B; t[3 * 128 + 116] = 0x5A
    t[60] = 0x72; t[116] = 0x72; t[5 * 128 + 60] = 0x01; t[5 * 128 + 116] = 0x00
  end
  t.ready = true
  return t
end

local function coladdr(i)
  return BASE + b(OFF.coldir + 2 * i) + (b(OFF.coldir + 2 * i + 1) << 8) - 0x8000
end

-- Tile objects (secret squares): primary E5..EA, and the tiles they look like until the secret is found.
local OBJ_LOOK = { [0xE5] = 0xC8, [0xE6] = 0xD8, [0xE7] = 0xC4, [0xE8] = 0xBC, [0xE9] = 0xC0, [0xEA] = 0xC0 }
M.OBJ_KIND = { [0xE5] = "rock", [0xE6] = "wall", [0xE7] = "bush", [0xE8] = "grave", [0xE9] = "armos", [0xEA] = "armos" }

-- One overworld room: its 32 x 22 tiles (column-major: tiles[c * 22 + r]), per-square palette banks
-- (bank[sc * 11 + sr]), the secret squares and the open cave squares in it.
local colStart = {}
local function columnStart(desc)
  local p = colStart[desc]
  if p then return p end
  local base, idx, y = coladdr(desc >> 4), desc & 15, -1
  while true do
    y = y + 1
    if b(base + y) & 0x80 ~= 0 then
      idx = idx - 1
      if idx < 0 then break end
    end
  end
  colStart[desc] = base + y
  return base + y
end

function M.owRoom(attrs, room, found)
  local layout = attrs[3 * 128 + room] & 0x7F
  local tiles, objs, caves = {}, {}, {}
  local PRIM, SEC = OFF.prim - BASE + 1, OFF.sec - BASE + 1
  for c = 0, 15 do
    local p, rep = columnStart(b(OFF.layouts + layout * 16 + c)) - BASE + 1, 0
    local at = c * 44
    for row = 0, 10 do
      local d = B:byte(p)
      local sq = d & 0x3F
      local prim = B:byte(PRIM + sq)
      local look = OBJ_LOOK[prim]
      if look then
        objs[#objs + 1] = { c = c, r = row, kind = M.OBJ_KIND[prim], prim = prim }
        if found and prim ~= 0xE6 and prim ~= 0xE9 then sq, look = 0x10, 0x70
        elseif found and prim == 0xE6 then sq = 0x0C end
        prim = look
      elseif prim == 0xF3 or sq == 0x0C then
        caves[#caves + 1] = { c = c, r = row }
      end
      if sq >= 0x10 then
        tiles[at], tiles[at + 1], tiles[at + 22], tiles[at + 23] = prim, prim + 1, prim + 2, prim + 3
      else
        local s = SEC + sq * 4
        tiles[at], tiles[at + 1], tiles[at + 22], tiles[at + 23] = B:byte(s, s + 3)
      end
      at = at + 2
      if d & 0x40 ~= 0 then
        rep = rep ~ 1
        if rep == 0 then p = p + 1 end
      else
        p = p + 1
      end
    end
  end
  return tiles, objs, caves
end

-- Where Link can walk on the whole overworld, one cell per square: 16 x 8 screens of 16 x 11 squares, as a
-- table indexed x * 88 + y (x 0-255 left to right, y 0-87 top to bottom). A square is open when its tile is below
-- $89, the game's first solid overworld tile, or it is a cave mouth ($F3). Ladder and raft crossings don't count.
local walkGrid = {}
function M.owWalk(attrs, quest)
  local g = walkGrid[quest]
  if g then return g end
  g = {}
  local PRIM = OFF.prim - BASE + 1
  for room = 0, 127 do
    local layout = attrs[3 * 128 + room] & 0x7F
    local rx, ry = (room % 16) * 16, (room // 16) * 11
    for c = 0, 15 do
      local p, rep = columnStart(b(OFF.layouts + layout * 16 + c)) - BASE + 1, 0
      local base = (rx + c) * 88 + ry
      for row = 0, 10 do
        local d = B:byte(p)
        local prim = B:byte(PRIM + (d & 0x3F))
        g[base + row] = prim < 0x89 or prim == 0xF3
        if d & 0x40 ~= 0 then
          rep = rep ~ 1
          if rep == 0 then p = p + 1 end
        else
          p = p + 1
        end
      end
    end
  end
  walkGrid[quest] = g
  return g
end

-- Square palette banks: the outer one, and the inner one for square columns 2-13, rows 2-8.
local function owBanks(attrs, room)
  return attrs[room] & 3, attrs[128 + room] & 3
end

-- Map cells (u16: tile | bank << 12) as 22 row strings of 32 cells.
local ROW32 = "<" .. string.rep("I2", 32)
local function cell(t, bank) return string.char(t, bank << 4) end
function M.owRoomRows(attrs, room, found)
  local tiles, objs, caves = M.owRoom(attrs, room, found)
  local outer, inner = owBanks(attrs, room)
  local ob, ib = outer << 12, inner << 12
  local rows, v = {}, {}
  for r = 0, 21 do
    local mid = r >= 4 and r <= 17
    for c = 0, 31 do
      v[c + 1] = tiles[c * 22 + r] | ((mid and c >= 4 and c <= 27) and ib or ob)
    end
    rows[r + 1] = string.pack(ROW32, table.unpack(v))
  end
  return rows, objs, caves
end

-- ------------------------------------------------------------------ the current screen
-- The play area as the game holds it ($6530, 32 columns of 22 tiles) with its attribute bytes ($530)
-- and the level's background palette ($6B7E + 3): the screen exactly as shown, for either area.
function M.screenPicture(uw)
  local t = mem.read(0x6530, 704)
  local a = mem.read(0x530, 48)
  local pal = {}
  for i = 0, 15 do pal[i + 1] = mem.u8(0x6B7E + 3 + i) end
  local parts = {}
  for r = 0, 21 do
    local ar = r >> 2
    for c = 0, 31 do
      local byte = a:byte(ar * 8 + (c >> 2) + 1) or 0
      local shift = (((r >> 1) & 1) * 2 + ((c >> 1) & 1)) * 2
      parts[#parts + 1] = cell(t:byte(c * 22 + r + 1), (byte >> shift) & 3)
    end
  end
  local ok, key = pcall(gfx.tilemap, {
    width = 256, height = 176, scale = 1, opaque = true, stride = 32,
    layers = { { tiles = uw and M.tilesUW or M.tilesOW, map = table.concat(parts), palette = M.palette(pal), opaque = true } },
  })
  return ok and key or nil, pal
end

-- ------------------------------------------------------------------ dungeons
local DOOR = { [0] = "open", "wall", "false", "false", "bomb", "locked", "locked", "shutter" }
M.DOOR = DOOR

-- Q2 replaces each level's info from offset 0x29 on (item positions, start, triforce and boss rooms,
-- cellars) with these arrays (LevelInfoUWQ2Replacements1-9), as the game does when it loads a level.
local Q2INFO = { 98671, 98728, 98783, 98844, 98901, 98968, 99032, 99095, 99162 }
function M.levelInfo(n, quest)
  local li = OFF.infoUW + 252 * (n - 1)
  local q2 = quest == 1 and Q2INFO[n] - 0x29 or nil
  local function at(o) return b((q2 and o >= 0x29) and (q2 + o) or (li + o)) end
  local info = {
    start = at(0x2F), triforce = at(0x30), boss = at(0x3E),
    flags = at(0x31) | (at(0x32) << 8), cellars = {}, itemPos = {},
  }
  for i = 0, 9 do
    local c = at(0x34 + i)
    if c ~= 0xFF then info.cellars[#info.cellars + 1] = c end
  end
  for i = 0, 3 do info.itemPos[i] = at(0x29 + i) end
  return info
end

-- Room attributes of level n (1-9) in quest q (0 or 1) as a 768-byte string.
function M.levelBlock(n, quest)
  local base = (n <= 6 and OFF.uwQ1a or OFF.uwQ1b) + (quest == 1 and OFF.q2 or 0)
  return B:sub(base - BASE + 1, base - BASE + 768)
end

-- Every room of a level: a walk through all doors that aren't walls from the start room, plus the cellar
-- passages between rooms. Item cellars (A == B) are listed with the room above them.
function M.level(n, quest)
  local info = M.levelInfo(n, quest)
  local blk = M.levelBlock(n, quest)
  local function A(t, r) return blk:byte(t * 128 + r + 1) end
  local links, cellarOf = {}, {}
  for _, c in ipairs(info.cellars) do
    local a, bb = A(0, c), A(1, c)
    if a == bb then cellarOf[a] = c
    else
      links[a] = links[a] or {}; links[a][#links[a] + 1] = bb
      links[bb] = links[bb] or {}; links[bb][#links[bb] + 1] = a
    end
  end
  local rooms, order = {}, {}
  local todo = { info.start }
  rooms[info.start] = true
  while #todo > 0 do
    local r = table.remove(todo)
    order[#order + 1] = r
    local a, bb = A(0, r), A(1, r)
    local doors = { n = a >> 5, s = (a >> 2) & 7, w = bb >> 5, e = (bb >> 2) & 7 }
    local nexts = {}
    if doors.n ~= 1 and r >= 16 then nexts[#nexts + 1] = r - 16 end
    if doors.s ~= 1 and r < 112 then nexts[#nexts + 1] = r + 16 end
    if doors.w ~= 1 and r % 16 > 0 then nexts[#nexts + 1] = r - 1 end
    if doors.e ~= 1 and r % 16 < 15 then nexts[#nexts + 1] = r + 1 end
    for _, x in ipairs(links[r] or {}) do nexts[#nexts + 1] = x end
    for _, x in ipairs(nexts) do
      if not rooms[x] then rooms[x] = true; todo[#todo + 1] = x end
    end
  end
  table.sort(order)
  local out = { info = info, rooms = {}, byId = {}, links = links, cellarOf = cellarOf, A = A }
  for _, r in ipairs(order) do
    local a, bb, d, e, f = A(0, r), A(1, r), A(3, r), A(4, r), A(5, r)
    local room = {
      id = r, x = r % 16, y = r // 16,
      doors = { n = a >> 5, s = (a >> 2) & 7, w = bb >> 5, e = (bb >> 2) & 7 },
      item = e & 0x1F, itemPos = info.itemPos[(f >> 4) & 3], dark = e & 0x80 ~= 0, trigger = f & 7, push = d & 0x40 ~= 0,
      cellar = cellarOf[r], links = links[r],
    }
    if room.cellar then room.cellarItem = A(4, room.cellar) & 0x1F end
    out.rooms[#out.rooms + 1] = room
    out.byId[r] = room
  end
  return out
end

return M
