-- The wide view for the three GBA Fire Emblem games: the chapter's map, its fog of war and the units standing on it.
-- Reads only.
--
-- The three games keep the same structures, at their own addresses:
--   camera  s16 x, y: the map's pixel at the screen's top-left
--   size    s16 width, height in tiles, then the pointers to the maps' row tables (the fifth is the fog: 0 is hidden)
--   rows    the row table of the map's tiles (u16, metatile * 4)
--   blocks  the metatiles: 4 tile entries each, drawn 6 palettes on (11 in the fog)
--   units   the list of the map's unit sprites: { next, s16 x, s16 y, u16 tile, u8, s8 shape }, its first one only a head
local GAMES = {
  AFE = { camera = 0x0202AA14, size = 0x0202D200, rows = 0x02031CB8, blocks = 0x0202F8B8, units = 0x02038D44 },
  AE7 = { camera = 0x0202BBC4, size = 0x0202E3D8, rows = 0x02032E90, blocks = 0x02030A90, units = 0x02039F1C },
  BE8 = { camera = 0x0202BCBC, size = 0x0202E4D4, rows = 0x02032F8C, blocks = 0x02030B8C, units = 0x0203A018 },
}
local BG_TILES, BG_PALETTE, OBJ_TILES, OBJ_PALETTE = 0x06008000, 0x05000000, 0x06010000, 0x05000200
local FIRST_BANK, FOG_BANKS = 6, 5
local MAX_UNITS = 80
local RANGE_MAP, RANGE_TILES, RANGE_BACKGROUND = 0x06007000, 0x06000000, 3
local MAX_SQUARES = 512

local game = GAMES[mem.read(0x080000AC, 3)]

local function ram(p) return p >= 0x02000000 and p < 0x02040000 end

-- Every unit's sprite is in the video memory, also those off the screen. The list goes from the bottom of the map up.
local function units(x, y, view)
  local found, p = {}, mem.u32(game.units)
  for _ = 1, MAX_UNITS do
    if not ram(p) then break end
    local tile, shape = mem.u16(p + 8), mem.u8(p + 11)
    if shape < 128 then
      shape = shape % 3
      local ux, uy = mem.s16(p + 4) - (shape == 2 and 8 or 0), mem.s16(p + 6) - (shape == 0 and 0 or 16)
      local w, h = shape == 2 and 32 or 16, shape == 0 and 16 or 32
      local sx, sy = ux - x + view.left, uy - y + view.top
      local inside = ux >= x and ux + w <= x + 240 and uy >= y and uy + h <= y + 160
      if not inside and sx > -w and sx < view.width and sy > -h and sy < view.height then
        table.insert(found, 1, { x = ux, y = uy, w = w, h = h, kind = 1, rowTiles = 32,
          tiles = OBJ_TILES + (tile & 0x3FF) * 32, palette = OBJ_PALETTE + (tile >> 12) * 32 })
        if #found == 64 then break end
      end
    end
    p = mem.u32(p)
  end
  return found
end

local function rows(p, h)
  if not (p >= 0x02000000 and p < 0x04000000) then return nil end
  local r = {}
  for i = 0, h - 1 do r[i] = mem.u32(p + i * 4) end
  return r
end

-- The blue and red squares of a unit's range. The game draws them on a background of its own, on the screen only. How far
-- the unit gets (120 and up: not there) and what it reaches are maps in memory, so the rest of the squares come from those,
-- with the tiles that the ones on the screen have.
local function squares(x, y, w, h, view)
  if mem.u16(0x04000000) & 0x0400 == 0 or mem.u16(0x0400000C) & 0x1F8C ~= 0x0E00 then return nil end
  local moves, reach = rows(mem.u32(game.size + 12), h), rows(mem.u32(game.size + 16), h)
  if not moves or not reach then return nil end
  local cx, cy, blue, red = x >> 4, y >> 4, nil, nil
  for r = 0, 9 do
    for c = 0, 14 do
      local entry = mem.u16(RANGE_MAP + r * 128 + c * 4)
      if entry ~= 0 and cx + c < w and cy + r < h then
        if mem.u8(moves[cy + r] + cx + c) < 120 then blue = blue or entry
        elseif mem.u8(reach[cy + r] + cx + c) ~= 0 then red = red or entry end
      end
    end
    if blue and red then break end
  end
  if not blue and not red then return nil end
  blue, red = blue or red - 0x1000, red or blue + 0x1000
  local found = { tiles = RANGE_TILES, palette = BG_PALETTE, background = RANGE_BACKGROUND }
  local x0, x1 = math.max(0, (x - view.left) // 16), math.min(w - 1, (x - view.left + view.width - 1) // 16)
  local y0, y1 = math.max(0, (y - view.top) // 16), math.min(h - 1, (y - view.top + view.height - 1) // 16)
  for ty = y0, y1 do
    local move, near = mem.read(moves[ty] + x0, x1 - x0 + 1), mem.read(reach[ty] + x0, x1 - x0 + 1)
    for tx = x0, x1 do
      local px, py = tx * 16, ty * 16
      -- also the ones at the screen's edges, which the sides are compared with
      if px < x + 16 or px >= x + 224 or py < y + 16 or py >= y + 144 then
        local entry = move:byte(tx - x0 + 1) < 120 and blue or near:byte(tx - x0 + 1) ~= 0 and red
        if entry then
          found[#found + 1] = { x = px, y = py, entry = entry }
          if #found == MAX_SQUARES then return found end
        end
      end
    end
  end
  return found
end

function wide(view)
  if not game or mem.u16(0x04000000) & 0x0807 ~= 0x0800 or mem.u16(0x0400000E) & 0xDF8C ~= 0x0F08 then return nil end
  local w, h = mem.s16(game.size), mem.s16(game.size + 2)
  local grid, second = mem.u32(game.rows), mem.u32(game.rows + 4)
  if w < 15 or h < 10 or w > 64 or h > 64 or not ram(grid) or second - grid ~= w * 2 then return nil end
  local x, y = mem.s16(game.camera), mem.s16(game.camera + 2)
  if x < 0 or y < 0 or x > w * 16 - 240 or y > h * 16 - 160 then return nil end
  local fogRows, fog, fogStride = mem.u32(game.size + 20), 0, 0
  if ram(fogRows) then
    fog = mem.u32(fogRows)
    fogStride = mem.u32(fogRows + 4) - fog
    if not ram(fog) or fogStride < w or fogStride > 128 then fog, fogStride = 0, 0 end
  end
  return {
    x = x, y = y, palette = BG_PALETTE + FIRST_BANK * 32,
    layers = { { grid = grid, stride = w, gridW = w, gridH = h, idMask = 0xFFFF, idShift = 2,
      metatiles = game.blocks, tiles = BG_TILES, fog = fog, fogStride = fogStride, fogBank = FOG_BANKS } },
    markers = units(x, y, view),
    squares = squares(x, y, w, h, view),
  }
end
