-- The wide view for ROM hacks built from the Emerald or FireRed source code: their addresses are their own, so they are
-- found while the game runs, by how the structures belong together. Reads only.
--
-- gBackupMapLayout { s32 width; s32 height; u16 *map } describes the grid in RAM: the map with a border of 7 blocks.
-- gMapHeader's first word points to the map's MapLayout in the ROM: { s32 width; s32 height; u16 *border; u16 *map;
-- Tileset *primary; Tileset *secondary }, 15 and 14 smaller than that grid. gSaveBlock1Ptr's first two s16 are the
-- player's tile, and the player's object holds it twice, plus 7: where they are and where they were.

local BG1HOFS, BG1VOFS = 0x04000014, 0x04000016
local PLAYER_X, PLAYER_Y = 112, 72     -- the player's tile on the screen
local OFFSET = 7
local STILL = 6                        -- frames standing before the camera is on the tile
local WORDS = 512                      -- words of memory looked through a frame
local LOST = 240                       -- frames without the found map before looking again
-- How a hack may store its blocks: how many are the first tileset's, and tiles' layers in each.
local KINDS = { { 512, 2 }, { 640, 2 }, { 512, 3 }, { 640, 3 } }

local function rom(p) return p >= 0x08000000 and p < 0x0A000000 and p % 4 == 0 end
local function ram(p) return p >= 0x02000000 and p < 0x02040000 and p % 2 == 0 end

local header, backup, coords           -- what was found: addresses
local places = {}                      -- where the player's tile may be, best first
local step, at = 1, 0x03000000
local grids, blocks = {}, {}
local format = "<" .. string.rep("I4", WORDS)

-- Calls [each] with the address and value of the words from [at] on; true once [last] has been reached.
local function words(first, last, each)
  local values = { string.unpack(format, mem.read(at, WORDS * 4)) }
  for i = 1, WORDS do each(at + (i - 1) * 4, values[i], values[i + 1]) end
  at = at + WORDS * 4
  if at < last then return false end
  at = first
  return true
end

local function belongs(p, grid)
  if not rom(p) or mem.u32(p) ~= mem.u32(grid) - 15 or mem.u32(p + 4) ~= mem.u32(grid + 4) - 14 then return false end
  return rom(mem.u32(p + 16)) and rom(mem.u32(p + 20)) and mem.u32(p + 8) >= 0x08000000
end

-- One frame's part of the search.
local function search()
  if step == 1 then
    if words(0x02000000, 0x03008000, function(a, w, h)
      if h and w > 15 and w < 400 and h > 14 and h < 400 and a < 0x03007FF8 then
        local map = mem.u32(a + 8)
        if ram(map) and #grids < 8 then grids[#grids + 1] = a end
      elseif w >= 0x02000000 and w < 0x0203F000 and w % 4 == 0 and #blocks < 400 then
        blocks[#blocks + 1] = a
      end
    end) then step = #grids > 0 and 2 or 0 end
  elseif step == 2 then
    if words(0x02000000, 0x02040000, function(a, p)
      if p < 0x08000000 or p >= 0x0A000000 or header then return end
      for _, grid in ipairs(grids) do
        if belongs(p, grid) then header, backup = a, grid return end
      end
    end) then step = header and 3 or 0 end
    if header then step, at = 3, 0x02000000 end
  elseif step == 3 then
    -- The player's tile: a saved one that the object's agrees with.
    local w, h = mem.u32(backup) - 15, mem.u32(backup + 4) - 14
    local wanted = {}
    for _, a in ipairs(blocks) do
      local p = mem.u32(a)
      if p >= 0x02000000 and p < 0x0203F000 then
        local x, y = mem.u16(p), mem.u16(p + 2)
        if x < w and y < h and (x > 0 or y > 0) then wanted[(y + OFFSET) << 16 | (x + OFFSET)] = true end
      end
    end
    if words(0x02000000, 0x02040000, function(a, now, before)
      if before and now == before and #places < 12 and wanted[now] then places[#places + 1] = a end
    end) then
      coords = table.remove(places, 1)
      step = coords and 4 or 0
    end
  end
  if step == 0 then
    step, at, grids, blocks, places, header, backup, coords = 1, 0x03000000, {}, {}, {}, nil, nil, nil
  end
end

local anchored, worldX, worldY = false, 0, 0
local lastLayout, lastX, lastY, lastH, lastV, still = 0, -1, -1, 0, 0, 0
local rebase, jumpAge, jumpX, jumpY = 0, 100, nil, 0
local kind, bad, proven = 1, 0, false

local function delta(now, before) return ((now - before + 128) % 256) - 128 end
local function round(x) return math.floor(x + 0.5) end

-- The scroll registers say where the screen is inside 256 pixels only: the place in the world is taken when the player
-- stands still, and followed from there. Walking into the next map moves the tiles by a whole number of them.
local function track(layout)
  local x, y = mem.u16(coords), mem.u16(coords + 2)
  local fromX, fromY = mem.u16(coords + 4), mem.u16(coords + 6)
  local h, v = mem.u16(BG1HOFS) % 256, mem.u16(BG1VOFS) % 256
  local jumped = lastX >= 0 and (math.abs(x - lastX) > 1 or math.abs(y - lastY) > 1)
  jumpAge = jumped and 0 or jumpAge + 1
  if anchored then
    worldX, worldY = worldX + delta(h, lastH), worldY + delta(v, lastV)
    if jumped then
      jumpX = 16 * round((fromX * 16 - PLAYER_X - worldX) / 16)
      jumpY = 16 * round((fromY * 16 - PLAYER_Y - worldY) / 16)
    elseif jumpAge > 8 then jumpX = nil end
    if layout ~= lastLayout then rebase = 8 end
    if rebase > 0 then
      rebase = rebase - 1
      if jumpX then
        worldX, worldY = worldX + jumpX, worldY + jumpY
        jumpX, rebase = nil, 0
      elseif rebase == 0 then
        worldX = worldX + 16 * round(((x + fromX) * 8 - PLAYER_X - worldX) / 16)
        worldY = worldY + 16 * round(((y + fromY) * 8 - PLAYER_Y - worldY) / 16)
      end
    end
  end
  lastLayout = layout
  if x == lastX and y == lastY and h == lastH and v == lastV then
    still = still + 1
    if still >= STILL then anchored, worldX, worldY = true, x * 16 - PLAYER_X, y * 16 - PLAYER_Y end
  else still = 0 end
  lastX, lastY, lastH, lastV = x, y, h, v
end

function wide(view)
  if step ~= 4 then search() return nil end
  local layout = mem.u32(header)
  if not belongs(layout, backup) then
    -- Between two maps for a moment, or the wrong place.
    bad = bad + 1
    if bad > LOST and not proven then step, bad = 0, 0 end
    return nil
  end
  track(layout)
  if not anchored then return nil end
  if view.match > 0.6 then bad, proven = 0, true
  else
    bad = bad + 1
    if not proven and bad % 30 == 29 then
      if kind < #KINDS then kind = kind + 1
      else
        kind, bad, anchored, still = 1, 0, false, 0
        coords = table.remove(places, 1)
        if not coords then step = 0 end
      end
    end
  end
  local primary, secondary = mem.u32(layout + 16), mem.u32(layout + 20)
  return {
    x = worldX, y = worldY,
    grid = mem.u32(backup + 8), gridW = mem.u32(backup), gridH = mem.u32(backup + 4), idMask = 0x3FF,
    border = mem.u32(layout + 8), borderW = 2, borderH = 2, borderShift = OFFSET, undefinedId = 0x3FF, overscan = 120,
    metatiles = mem.u32(primary + 12), metatiles2 = mem.u32(secondary + 12),
    split = KINDS[kind][1], metatileLayers = KINDS[kind][2],
    tiles = 0x06000000, palette = 0x05000000,
  }
end
