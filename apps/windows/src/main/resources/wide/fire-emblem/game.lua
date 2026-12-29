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
  }
end
