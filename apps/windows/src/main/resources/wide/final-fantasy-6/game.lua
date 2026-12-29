-- The wide view for Final Fantasy VI Advance: the towns' and dungeons' two map layers. Reads only.
--
-- The maps are kept as on the SNES: one byte a block, 256 a row, and four tables with a tile entry for each corner of a
-- block. The first bytes of the memory are the SNES's own variables: 0x86 and on, each layer's width and height less one.
local MAPS = { { grid = 0x02010000, blocks = 0x0201C000, size = 0x02000086, at = 0x030030D4 },
               { grid = 0x02014000, blocks = 0x0201C800, size = 0x02000088, at = 0x030030D8 } }
local CORNER = 0x200

local known = mem.read(0x080000AC, 3) == "BZ6"

local function layer(map, x, y)
  local w, h = mem.u8(map.size) + 1, mem.u8(map.size + 1) + 1
  if w < 16 or h < 16 or w & (w - 1) ~= 0 or h & (h - 1) ~= 0 or h > 64 and map.grid ~= 0x02010000 then return nil end
  return { grid = map.grid, cellBytes = 1, stride = 256, gridW = w, gridH = h, idMask = 0xFF, planar = CORNER,
    metatiles = map.blocks, tiles = 0x06000000, dx = mem.u16(map.at) - x, dy = mem.u16(map.at + 2) - y }
end

function wide(view)
  -- the screen the maps are on: their two backgrounds with the tiles and maps where a map has them
  if not known or mem.u16(0x04000000) & 0x0607 ~= 0x0600 or mem.u16(0x0400000A) ~= 0x1602 or mem.u16(0x0400000C) ~= 0x1802 then
    return nil
  end
  local x, y = mem.u16(MAPS[1].at), mem.u16(MAPS[1].at + 2)
  local front, back = layer(MAPS[1], x, y), layer(MAPS[2], x, y)
  if not front or not back then return nil end
  return { x = x, y = y, palette = 0x05000000, layers = { back, front } }
end
