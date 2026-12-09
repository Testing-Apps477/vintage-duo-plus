-- The overworld picture: 16 x 8 screens drawn from the cartridge, kept as row strings per room and
-- joined into two halves (8 x 8 screens each, 2048 x 1408 map pixels drawn at 1/4: 512 x 352).
local ROMX = pack.require("rom")
local M = {}

local rows = {}        -- rows[room] = 22 strings of 32 cells
M.objs, M.caves = {}, {}
local drawnFound = {}  -- the secret state each room was drawn with
local nextRoom = 0
local halves = {}      -- halves[h] = { map = string, key = gfx key }
local dirty = { true, true }
local attrs, quest
local roomPics = {}   -- roomPics[room] = { key, found }: single screens for the map's card

function M.reset(q)
  if quest == q and attrs then return end
  quest = q
  attrs = ROMX.owAttrs(q)
  rows, M.objs, M.caves, drawnFound, nextRoom = {}, {}, {}, {}, 0
  halves, dirty, roomPics = {}, { true, true }, {}
end

function M.attrs() return attrs end

local function draw(room, found)
  local r, objs, caves = ROMX.owRoomRows(attrs, room, found)
  rows[room], M.objs[room], M.caves[room], drawnFound[room] = r, objs, caves, found
  dirty[(room % 16) < 8 and 1 or 2] = true
end

-- Decodes up to [budget] rooms; then redraws rooms whose secret was found since. True when complete.
function M.step(budget, foundOf)
  while nextRoom < 128 and budget > 0 do
    draw(nextRoom, foundOf(nextRoom))
    nextRoom = nextRoom + 1
    budget = budget - 1
  end
  if nextRoom < 128 then return false end
  for room = 0, 127 do
    local f = foundOf(room)
    if f ~= drawnFound[room] and budget > 0 then draw(room, f); budget = budget - 1 end
  end
  return true
end

function M.progress() return nextRoom end

-- The picture of half h (1: west, 2: east). Draws at most one changed half per call (each is ~0.4M
-- of the tick's budget); returns the key it has, maybe an older one.
function M.picture(h, allowDraw)
  local hv = halves[h]
  if dirty[h] and allowDraw and nextRoom >= 128 then
    local parts = {}
    for ry = 0, 7 do
      for r = 1, 22 do
        for k = 0, 7 do parts[#parts + 1] = rows[ry * 16 + (h - 1) * 8 + k][r] end
      end
    end
    local map = table.concat(parts)
    local ok, key = pcall(gfx.tilemap, {
      width = 2048, height = 1408, scale = 4, stride = 256,
      layers = { { tiles = ROMX.tilesOW, map = map, palette = ROMX.paletteOW, opaque = true } },
    })
    if ok then
      halves[h] = { key = key }
      dirty[h] = false
      return key, true
    end
    M.error = key
  end
  return hv and hv.key or nil, false
end

-- One screen's picture (256 x 176), drawn from the rows decoded above; kept until the room is redrawn.
function M.roomPicture(room)
  local r = rows[room]
  if not r then return nil end
  local have = roomPics[room]
  if have and have.found == drawnFound[room] then return have.key end
  local ok, key = pcall(gfx.tilemap, {
    width = 256, height = 176, scale = 1, stride = 32,
    layers = { { tiles = ROMX.tilesOW, map = table.concat(r), palette = ROMX.paletteOW, opaque = true } },
  })
  if not ok then return nil end
  roomPics[room] = { key = key, found = drawnFound[room] }
  return key
end

return M
