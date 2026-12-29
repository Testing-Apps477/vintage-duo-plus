-- The wide view for A Link to the Past on the GBA: the light and the dark world outdoors. Reads only.
--
-- The whole of the area Link is in is kept at 0x02018000 as the GBA's own maps, an area of 2 by 2 as four of those. In the
-- houses and dungeons the picture stays as it is: a room is as wide as the screen, with another room beside it.
local AREA, MODULE, X, Y = 0x02018000, 0x03002C4A, 0x03002C5E, 0x03002C62
local OUTDOORS, MESSAGE = 9, 14
-- The areas of 2 by 2 screens, by their first one, in both worlds.
local BIG = { [0x00] = 1, [0x03] = 1, [0x05] = 1, [0x18] = 1, [0x1B] = 1, [0x1E] = 1, [0x30] = 1, [0x35] = 1 }

local known = mem.read(0x080000AC, 3) == "AZL"
local outside = false

function wide(view)
  if not known or mem.u16(0x04000000) & 0x0407 ~= 0x0400 or mem.u16(0x0400000C) & 0xDF8C ~= 0xD800 then return nil end
  local module = mem.u8(MODULE)
  if module ~= MESSAGE then outside = module == OUTDOORS end
  if not outside then return nil end
  local x, y = mem.u16(X), mem.u16(Y)
  -- the screen's middle: the camera itself goes over the edge while it moves on to the next area
  local column, row, size = (x + 120) // 512, (y + 80) // 512, 64
  if column > 7 or row > 7 then return nil end
  for _, first in ipairs({ row * 8 + column, row * 8 + column - 1, row * 8 + column - 8, row * 8 + column - 9 }) do
    if BIG[first] and column - first % 8 <= 1 and column >= first % 8 then
      column, row, size = first % 8, first // 8, 128
      break
    end
  end
  return {
    x = x - column * 512, y = y - row * 512, palette = 0x05000000,
    foreground = mem.u16(0x0400000E) & 3 == 0 and 4 or 0,
    layers = { { grid = AREA, stride = size, gridW = size, gridH = size, tileCells = 1, screens = 1, idMask = 0xFFFF,
      metatiles = 0, tiles = 0x06000000 } },
  }
end
