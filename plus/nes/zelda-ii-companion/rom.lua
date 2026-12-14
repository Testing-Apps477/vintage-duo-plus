-- Zelda II: The Adventure of Link (USA): everything this pack draws or knows about places is read from the
-- player's own cartridge here, so the pack ships no game graphics or maps. The app maps the ROM at 0x1000000
-- without its iNES header: PRG banks first, then CHR. Offsets below are file offsets (with the 16-byte header),
-- as the disassembly and the Z2 randomizer's RomMap list them.
local M = {}

local ROM = 0x1000000
local function fr(off, n) return mem.read(ROM + off - 0x10, n) end
M.fr = fr

-- ------------------------------------------------------------------ the three overworlds
-- map: RLE terrain rows (high nibble = run - 1, low nibble = terrain), 64 columns.
-- loc: the location table (Y, X at +0x3F, map at +0x7E, world at +0xBD, 63 entries each).
-- sv: the side-view pointer table of the bank the areas live in; conn: 4 connection bytes per area.
-- bits: the item-presence bits in RAM ($0600 + 0x20 per overworld).
M.CONT = {
  { id = "W", name = "WEST HYRULE", map = 0x506C, rows = 75, loc = 0x462F, bank = 1, sv = 0x4533, conn = 0x472B, bits = 0x600 },
  { id = "DM", name = "DEATH MT · MAZE IS.", map = 0x665C, rows = 60, loc = 0x610C, bank = 1, sv = 0x6010, conn = 0x6208, bits = 0x620 },
  { id = "E", name = "EAST HYRULE", map = 0x9056, rows = 75, loc = 0x862F, bank = 2, sv = 0x8533, conn = 0x872B, bits = 0x640 },
}
M.ROWS = 75   -- every map is drawn 75 squares tall
-- Maze Island shares Death Mountain's map and location table, but its side views live with East Hyrule's
-- and its item bits come after East Hyrule's.
M.MAZE = { bank = 2, sv = 0xA010, bits = 0x660 }
function M.sideOf(ci, col)
  local c = M.CONT[ci]
  if ci == 2 and col >= 32 then return M.MAZE.bank, M.MAZE.sv, M.MAZE.bits end
  return c.bank, c.sv, c.bits
end
-- Palace groups: side views, connections and item bits.
M.PGROUP = {
  P125 = { bank = 4, sv = 0x10533, conn = 0x1072B, bits = 0x680 },
  P346 = { bank = 4, sv = 0x12010, conn = 0x12208, bits = 0x6A0 },
  GP = { bank = 5, sv = 0x14533, conn = 0x1472B, bits = 0x6C0 },
}

local TERRAIN_TILES = 0x7B3    -- bank 0: 4 tiles (TL, BL, TR, BR) per terrain type
local TERRAIN_PAL = 0x7F3      -- bank 0: palette bank per terrain type
local OW_PALETTE = 0x1C46B     -- bank 7: the overworld background palette (16 colours)
local CHR_OW = 0x20010 + 17 * 0x1000   -- the 4 KB CHR page the overworld draws its background from
local MAGIC_COST = 0xD8B       -- bank 0: 8 spells x 8 magic levels, twice the cost shown

-- The 64-colour NES master palette, as RGB (the common FCEUX-style one).
local NES = {
  0x7C7C7C,0x0000FC,0x0000BC,0x4428BC,0x940084,0xA80020,0xA81000,0x881400,0x503000,0x007800,0x006800,0x005800,0x004058,0x000000,0x000000,0x000000,
  0xBCBCBC,0x0078F8,0x0058F8,0x6844FC,0xD800CC,0xE40058,0xF83800,0xE45C10,0xAC7C00,0x00B800,0x00A800,0x00A844,0x008888,0x000000,0x000000,0x000000,
  0xF8F8F8,0x3CBCFC,0x6888FC,0x9878F8,0xF878F8,0xF85898,0xF87858,0xFCA044,0xF8B800,0xB8F818,0x58D854,0x58F898,0x00E8D8,0x787878,0x000000,0x000000,
  0xFCFCFC,0xA4E4FC,0xB8B8F8,0xD8B8F8,0xF8B8F8,0xF8A4C0,0xF0D0B0,0xFCE0A8,0xF8D878,0xD8F878,0xB8F8B8,0xB8F8D8,0x00FCFC,0xF8D8F8,0x000000,0x000000,
}
local function bgr555(c)
  local v = NES[(c & 0x3F) + 1]
  local r, g, bl = (v >> 16) & 0xFF, (v >> 8) & 0xFF, v & 0xFF
  return (r >> 3) | ((g >> 3) << 5) | ((bl >> 3) << 10)
end
local function palette(colors)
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
local function to4bpp(chr)
  local out = {}
  for t = 0, #chr // 16 - 1 do
    local o = t * 16
    for y = 1, 8 do
      local lo, hi = chr:byte(o + y), chr:byte(o + 8 + y)
      out[#out + 1] = string.pack("<I4", SPREAD[lo] + 2 * SPREAD[hi])
    end
  end
  return table.concat(out)
end

-- Banks kept as strings, read once. B[n] is PRG bank n (16 KB) at file offset n * 0x4000 + 0x10.
local B = {}
local function bank(n)
  if not B[n] then B[n] = fr(n * 0x4000 + 0x10, 0x4000) end
  return B[n]
end
local function byte(off)
  local n = (off - 0x10) // 0x4000
  return bank(n):byte(off - 0x10 - n * 0x4000 + 1)
end
M.byte = byte

function M.load()
  if M.ready then return true end
  local ok, s = pcall(fr, TERRAIN_TILES, 64)
  if not ok or not s or #s < 64 then return false end
  for _, n in ipairs({ 0, 1, 2, 4, 5, 7 }) do
    local ok2, data = pcall(bank, n)
    if not ok2 or not data or #data < 0x4000 then return false end
  end
  M.tiles = to4bpp(fr(CHR_OW, 0x1000))
  local pal = {}
  for i = 0, 15 do pal[i + 1] = byte(OW_PALETTE + i) end
  M.palette = palette(pal)
  M.TT, M.TP = {}, {}
  for t = 0, 15 do
    M.TT[t] = { byte(TERRAIN_TILES + t * 4), byte(TERRAIN_TILES + t * 4 + 1), byte(TERRAIN_TILES + t * 4 + 2), byte(TERRAIN_TILES + t * 4 + 3) }
    M.TP[t] = byte(TERRAIN_PAL + t) & 3
  end
  M.ready = true
  return true
end

-- Magic cost of spell s (0-7) at magic level lv (1-8), as the pause menu shows it.
function M.magicCost(s, lv) return byte(MAGIC_COST + s * 8 + (lv - 1)) // 2 end

-- ------------------------------------------------------------------ overworld terrain
local terrain = {}
function M.terrain(ci)
  if terrain[ci] then return terrain[ci] end
  local c = M.CONT[ci]
  local grid, a = {}, c.map
  for r = 0, c.rows - 1 do
    local col = 0
    while col < 64 do
      local v = byte(a); a = a + 1
      local t, n = v & 0x0F, (v >> 4) + 1
      for k = 0, n - 1 do
        if col + k < 64 then grid[r * 64 + col + k] = t end
      end
      col = col + n
    end
  end
  terrain[ci] = grid
  return grid
end

-- Tilemap cells (u16: tile | bank << 12) for the whole overworld: 128 cells a row, two rows per terrain row.
-- `over` replaces terrain at some squares (a palace or town the game has revealed).
local cellsCache = {}
function M.cells(ci, over)
  local key = ci .. ":" .. (over and over.key or "")
  if cellsCache[key] then return cellsCache[key] end
  local c, g = M.CONT[ci], M.terrain(ci)
  local rows = {}
  for r = 0, M.ROWS - 1 do
    local top, bot = {}, {}
    for col = 0, 63 do
      local t = r < c.rows and g[r * 64 + col] or 12   -- Death Mountain's map is shorter: sea below it
      if over and over[r * 64 + col] then t = over[r * 64 + col] end
      local tt, pb = M.TT[t], M.TP[t] << 4
      top[#top + 1] = string.char(tt[1], pb, tt[3], pb)
      bot[#bot + 1] = string.char(tt[2], pb, tt[4], pb)
    end
    rows[#rows + 1] = table.concat(top)
    rows[#rows + 1] = table.concat(bot)
  end
  local s = table.concat(rows)
  cellsCache[key] = s
  return s
end

-- The whole overworld as one picture (1024 px wide, drawn at 1/4).
local pics = {}
function M.worldPicture(ci, over)
  local key = ci .. ":" .. (over and over.key or "")
  if pics[key] then return pics[key] end
  local c = M.CONT[ci]
  local ok, k = pcall(gfx.tilemap, {
    width = 1024, height = M.ROWS * 16, scale = 4, stride = 128,
    layers = { { tiles = M.tiles, map = M.cells(ci, over), palette = M.palette, opaque = true } },
  })
  if not ok then M.error = k return nil end
  pics[key] = k
  return k
end

-- A window of the overworld around square (row, col): w x h squares, drawn at full size.
function M.areaPicture(ci, over, row, col, w, h)
  local r0 = math.max(0, math.min(M.ROWS - h, row - h // 2))
  local c0 = math.max(0, math.min(64 - w, col - w // 2))
  local ok, k = pcall(gfx.tilemap, {
    width = w * 16, height = h * 16, scale = 1, stride = 128,
    layers = { { tiles = M.tiles, map = M.cells(ci, over), palette = M.palette, opaque = true, stride = 128, x = c0 * 2, y = r0 * 2 } },
  })
  if not ok then M.error = k return nil end
  return k, r0, c0
end

-- ------------------------------------------------------------------ location tables
-- Every entry of a continent's table: square, entrance number, area (side view) and world code.
function M.locations(ci)
  local c = M.CONT[ci]
  local out = {}
  for i = 0, 62 do
    local y, x, mp, w = byte(c.loc + i), byte(c.loc + 0x3F + i), byte(c.loc + 0x7E + i), byte(c.loc + 0xBD + i)
    out[i] = { idx = i, row = (y & 0x7F) - 30, col = x & 0x3F, ent = x >> 6, map = mp & 0x3F, page = mp >> 6,
               world = (w >> 2) & 7, raw = w, hidden = y == 0 }
  end
  return out
end

-- ------------------------------------------------------------------ side views
-- A side view's header and its 3-byte item commands (byte 2 = 0x0F, y < 13): { page, x, y, id }.
local function ptrOff(bk, p) return bk * 0x4000 + 0x10 + (p - 0x8000) end
local svCache = {}
function M.sideview(bk, table_, mp)
  local key = table_ * 64 + mp
  if svCache[key] ~= nil then return svCache[key] or nil end
  local p = byte(table_ + mp * 2) | (byte(table_ + mp * 2 + 1) << 8)
  if p < 0x8000 or p >= 0xC000 then svCache[key] = false return nil end
  local o = ptrOff(bk, p)
  local len, h1 = byte(o), byte(o + 1)
  local sv = { pages = ((h1 >> 5) & 3) + 1, items = {} }
  local i, x = 4, 0
  while i + 1 < len do
    local b0, b1 = byte(o + i), byte(o + i + 1)
    i = i + 2
    local y = b0 >> 4
    if b1 == 0x0F and y < 13 then
      x = x + (b0 & 0x0F)
      sv.items[#sv.items + 1] = { page = x // 16, x = x % 16, y = y, id = byte(o + i) }
      i = i + 1
    else
      if y == 14 then x = 16 * (b0 & 0x0F) else x = x + (b0 & 0x0F) end
    end
  end
  svCache[key] = sv
  return sv
end

-- Connection bytes of an area: left, down, up, right. A byte under 0xFC is area * 4 + entry page.
function M.conns(g, mp)
  local b = g.conn + mp * 4
  return { byte(b), byte(b + 1), byte(b + 2), byte(b + 3) }
end

-- ------------------------------------------------------------------ palaces
-- Entrances: the palace group and the area of the first room.
M.PALACE = {
  { g = "P125", start = 0 }, { g = "P125", start = 14 }, { g = "P346", start = 0 }, { g = "P346", start = 15 },
  { g = "P125", start = 35 }, { g = "P346", start = 36 }, { g = "GP", start = 0 },
}

-- Every room of palace n: a walk through the connections from its entrance, laid out on a grid
-- (right = x + 1, down = y + 1). Rooms of another palace in the same group are never entered.
local palCache = {}
function M.palace(n)
  if palCache[n] then return palCache[n] end
  local P = M.PALACE[n]
  local g = M.PGROUP[P.g]
  local starts = {}
  for _, q in ipairs(M.PALACE) do if q.g == P.g then starts[q.start] = true end end
  local pos, taken, order = { [P.start] = { 0, 0 } }, { ["0,0"] = P.start }, { P.start }
  local q, head = { P.start }, 1
  local DIRS = { { -1, 0 }, { 0, 1 }, { 0, -1 }, { 1, 0 } }
  local links = {}
  while head <= #q do
    local m = q[head]; head = head + 1
    local c = M.conns(g, m)
    local x, y = pos[m][1], pos[m][2]
    for i = 1, 4 do
      if c[i] < 0xFC then
        local t = c[i] >> 2
        if t ~= m and not (starts[t] and t ~= P.start) then
          links[#links + 1] = { m, t, i }
          if not pos[t] then
            local nx, ny = x + DIRS[i][1], y + DIRS[i][2]
            -- a square already used (the drops and reversed rooms of the Great Palace): take the next free one
            local tries = 0
            while taken[nx .. "," .. ny] and tries < 12 do
              tries = tries + 1
              if DIRS[i][1] ~= 0 then ny = ny + 1 else nx = nx + 1 end
            end
            pos[t] = { nx, ny }
            taken[nx .. "," .. ny] = t
            order[#order + 1] = t
            q[#q + 1] = t
          end
        end
      end
    end
  end
  local minx, miny, maxx, maxy = 0, 0, 0, 0
  for _, p in pairs(pos) do
    minx, maxx = math.min(minx, p[1]), math.max(maxx, p[1])
    miny, maxy = math.min(miny, p[2]), math.max(maxy, p[2])
  end
  local rooms, byMap = {}, {}
  table.sort(order)
  for _, m in ipairs(order) do
    local sv = M.sideview(g.bank, g.sv, m)
    local r = { map = m, x = pos[m][1] - minx, y = pos[m][2] - miny, items = sv and sv.items or {}, pages = sv and sv.pages or 4,
                c = M.conns(g, m) }
    rooms[#rooms + 1] = r
    byMap[m] = r
  end
  local res = { n = n, g = P.g, group = g, start = P.start, rooms = rooms, byMap = byMap, links = links,
                w = maxx - minx + 1, h = maxy - miny + 1 }
  palCache[n] = res
  return res
end

-- The palace a room belongs to, by group name and area.
local owner = {}
function M.palaceOf(gname, mp)
  local k = gname .. mp
  if owner[k] ~= nil then return owner[k] or nil end
  for n = 1, 7 do
    if M.PALACE[n].g == gname and M.palace(n).byMap[mp] then owner[k] = n return n end
  end
  owner[k] = false
  return nil
end

-- RAM address and bit of an area's item-presence flag (set = the item is still there).
function M.presence(base, mp, page)
  local addr = base + (mp >> 1)
  local bit = 7 - (page + 4 * (mp & 1))
  return addr, bit
end

-- The other way round: area and page of a presence bit.
function M.fromPresence(addr, bit)
  local base = addr & ~0x1F
  local odd = bit <= 3 and 1 or 0
  return base, 2 * (addr - base) + odd, (7 - bit) - 4 * odd
end

return M
