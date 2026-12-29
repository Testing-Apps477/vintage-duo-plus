-- The wide view for Super Mario Advance 3: Yoshi's Island. Reads only.
--
-- As on the SNES, a level is up to 16 by 8 screens of 16x16 blocks: a byte for each screen tells which page of blocks it
-- has, and a table for each high byte of a block's number has its tiles.
local PAGES, BLOCKS, TABLES, CAMERA = 0x0201B800, 0x0200000C, 0x081BAD20, 0x03002270

local known = mem.read(0x080000AC, 3) == "A3A"

-- The camera may be a frame ahead of the picture: the place nearest to it that the background is scrolled to.
local function shown(camera, scroll)
  return camera + ((mem.u16(scroll) - camera + 256) & 511) - 256
end

function wide(view)
  -- BG1 with its tiles and map where a level has them, scrolled to where the camera is
  if not known or mem.u16(0x04000000) & 0x0207 ~= 0x0200 or mem.u16(0x0400000A) ~= 0x5402 then return nil end
  local x, y = shown(mem.u16(CAMERA), 0x04000014), shown(mem.u16(CAMERA + 2), 0x04000016)
  if x < 0 or y < 0 or x > 4096 - 240 or y > 2048 - 160 then return nil end
  return {
    x = x, y = y, palette = 0x05000000, backdrop = 3, lineSky = 1,
    foreground = mem.u16(0x0400000E) & 3 == 0 and 4 or 0,
    layers = { { grid = BLOCKS, stride = 256, gridW = 256, gridH = 128, idMask = 0xFFFF, metatiles = 0, tiles = 0x06000000,
      pages = PAGES, blockTables = TABLES } },
  }
end
