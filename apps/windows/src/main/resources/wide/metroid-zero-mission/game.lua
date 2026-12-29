-- The wide view for Metroid: Zero Mission: the room's two map layers over its far background. Reads only.
--
-- At 0x030000A4 is each layer's { blocks in RAM, u16 width, u16 height } (first BG1, then BG2, 8 bytes each); a block is
-- the number of a metatile at 0x02004000. A layer's place is in quarter pixels.
local ROOM, METATILES = 0x030000A4, 0x02004000
local BG1_AT, BG2_AT = 0x030013B8, 0x030013BC
local TILES = 0x06004000
local HIDDEN = 32                      -- pixels of every room's edge the game never shows

local known = mem.read(0x080000AC, 3) == "BMX"

local function layer(at, dx, dy)
  local grid, w, h = mem.u32(at), mem.u16(at + 4), mem.u16(at + 6)
  if grid < 0x02000000 or grid >= 0x02040000 or w < 15 or h < 10 or w > 512 or h > 512 then return nil end
  return { grid = grid, stride = w, gridW = w, gridH = h, idMask = 0x3FF, metatiles = METATILES, tiles = TILES, dx = dx, dy = dy }
end

function wide(view)
  -- the game's own screen: BG1 and BG2 with their tiles where a room has them
  if not known or mem.u16(0x04000000) & 0x0207 ~= 0x0200 or mem.u16(0x0400000A) & 0x9F8C ~= 0x0204 then return nil end
  local x, y = mem.u16(BG1_AT) >> 2, mem.u16(BG1_AT + 2) >> 2
  local front = layer(ROOM, 0, 0)
  if not front then return nil end
  local layers = { front }
  if mem.u16(0x04000000) & 0x0400 ~= 0 then
    local back = layer(ROOM + 8, (mem.u16(BG2_AT) >> 2) - x, (mem.u16(BG2_AT + 2) >> 2) - y)
    if back then
      layers = mem.u16(0x0400000C) & 3 < mem.u16(0x0400000A) & 3 and { front, back } or { back, front }
    end
  end
  return {
    x = x, y = y, palette = 0x05000000, layers = layers, backdrop = 4,
    bounds = { x = HIDDEN, y = HIDDEN, w = front.gridW * 16 - 2 * HIDDEN, h = front.gridH * 16 - 2 * HIDDEN },
  }
end
