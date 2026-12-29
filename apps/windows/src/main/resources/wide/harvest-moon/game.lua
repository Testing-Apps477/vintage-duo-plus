-- The wide view for Harvest Moon: Friends of Mineral Town and its girl version. Reads only.
--
-- The map on the screen: { s32 x, y (16.16 pixels); three layers' u16 tiles in RAM, the ground first; ... }, and its width
-- in tiles at 0x78.
local MAP = ({ A4N = 0x02005D00, BFG = 0x02005D5C })[mem.read(0x080000AC, 3)]
local ROOM = 0x7900                    -- bytes a layer has

function wide(view)
  -- BG1 to BG3 with their tiles and maps where a map has them
  if not MAP or mem.u16(0x04000000) & 0x0E07 ~= 0x0E00 or mem.u16(0x0400000A) & 0xDF8C ~= 0x1E00 or
      mem.u16(0x0400000C) & 0xDF8C ~= 0x1D00 or mem.u16(0x0400000E) & 0xDF8C ~= 0x1C00 then return nil end
  local w, layers = mem.u16(MAP + 0x78), {}
  if w < 30 or w > 256 then return nil end
  local h = ROOM // (w * 2)
  for i = 1, 3 do
    local grid = mem.u32(MAP + 4 + i * 4)
    if grid < 0x02000000 or grid + ROOM > 0x02040000 then return nil end
    layers[i] = { grid = grid, stride = w, gridW = w, gridH = h, idMask = 0xFFFF, tileCells = 1, metatiles = 0, tiles = 0x06000000 }
  end
  return { x = mem.s32(MAP) >> 16, y = mem.s32(MAP + 4) >> 16, palette = 0x05000000, layers = layers }
end
