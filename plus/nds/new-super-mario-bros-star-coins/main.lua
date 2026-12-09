-- New Super Mario Bros. (DS) Star Coin guide. Follows the game: in a course it opens that course, on the world map
-- the course under Mario; each Star Coin and secret stays hidden until tapped (tap again to hide). Coins the save
-- file already holds show gold in the banner. Any course can also be browsed by hand (WORLDS tab).
--
-- Made for the European cartridge (A2DP, "New Super Mario Bros. (Europe) (En,Fr,De,Es,It)"): its addresses were
-- found by playing that ROM and reading its memory (see NOTES.md). The USA cartridge (A2DE) follows too, with the
-- addresses of the NSMB Code Reference. Reads only: the pack never writes the game's memory.

local LEVELS = pack.require("levels")

local REGIONS = {
  -- Europe, checked on the ROM: scene 9 on the map, 13 in the course intro, 3 in the course.
  A2DP = { scene = 0x0202B6DC, save = 0x0209B240, worlds = 0x020F99A4 },
  -- USA, from MammaMiaTeam/NSMB-Code-Reference (Scene::currentSceneID, Save::mainSave).
  A2DE = { scene = 0x0203BD34, save = 0x02088BDC, worlds = nil },
}
local region = REGIONS[game.code]
local supported = region ~= nil

local SCENE = region and region.scene or 0  -- u16: 3 a course, 9 the world map, 13 the course intro
local SAVE = region and region.save or 0    -- the save file being played, 0x248 bytes, starts "7000"
local SAVE_WORLD, SAVE_NODE = SAVE + 0x20, SAVE + 0x28 -- where Mario stands on the map (also while in that course)
local SAVE_COINS_SPENT, SAVE_COINS = SAVE + 0x1C, SAVE + 0x18
local NODE_FLAGS = SAVE + 0x70   -- 25 a world: bits 0-2 the Star Coins taken, 0x80 the course cleared
local WORLDS = region and region.worlds -- the world map's 8 world records (0x28 each: node list, node count at +0x20)

-- Europe: the Star Coins taken in the course being played, bits 0-2 for coins 1-3 (0x0209806C), and Mario's lives
-- (0x0209DC00, Game::playerLives). Found by comparing 38 save states taken in courses with the coins each showed.
-- The game only writes a coin to the save when the course is cleared; until then the pack shows it as "this run".
local LIVE = game.code == "A2DP" and { coins = 0x0209806C, lives = 0x0209DC00 } or nil

-- Each world map's nodes in order, by kind: 1-8 numbered courses, 9 A, 10 B, 11 C, 12 Ghost House, 13 Tower,
-- 14 Castle, 21 Tower 2, 22 Bowser's Castle; 20 a Toad House; 0 the start; others are paths, pipes and signs.
-- Read from the European ROM's world map data.
local MAP_NODES = {
  { 0, 1, 2, 3, 13, 4, 5, 14, 18, 16, 19, 17, 9, 18, 20, 20, 20, 23, 17 },
  { 0, 1, 2, 3, 4, 13, 20, 5, 20, 6, 14, 17, 9, 16, 15, 19, 17, 18, 17, 15 },
  { 0, 20, 1, 20, 2, 13, 20, 3, 12, 20, 14, 9, 17, 10, 19, 11, 18, 16 },
  { 0, 1, 2, 3, 13, 20, 4, 20, 12, 5, 6, 14, 17, 18, 9, 19, 16, 18, 17 },
  { 0, 1, 20, 2, 20, 13, 20, 3, 12, 20, 4, 14, 15, 9, 17, 15, 10, 20, 11, 15, 16, 19, 18, 15 },
  { 0, 20, 1, 20, 2, 13, 3, 4, 21, 20, 5, 6, 14, 9, 17, 18, 20, 19, 17, 10, 18 },
  { 0, 1, 12, 2, 3, 13, 4, 5, 9, 20, 14, 19, 17, 18, 18, 18, 6, 7 },
  { 0, 1, 2, 13, 3, 4, 14, 5, 6, 7, 8, 21, 22, 18, 20, 20, 19, 17, 20 },
}

local SCENE_STAGE, SCENE_MAP, SCENE_INTRO = 3, 9, 13
local TOAD_HOUSE = 20
local KINDS = { [9] = "A", [10] = "B", [11] = "C", [12] = "GHOST HOUSE", [13] = "TOWER", [14] = "CASTLE",
                [21] = "TOWER 2", [22] = "BOWSER'S CASTLE" }

local byKey, byWorld = {}, {}
for i, c in ipairs(LEVELS) do
  c.key = c.world .. ":" .. c.id
  c.index = i
  byKey[c.key] = c
  byWorld[c.world] = byWorld[c.world] or {}
  table.insert(byWorld[c.world], c)
end

local nodeOf = {}       -- "world:stage" -> map node
local stageAtNode = {}  -- "world:node" -> node kind
for w, list in ipairs(MAP_NODES) do
  for i, kind in ipairs(list) do
    nodeOf[w .. ":" .. kind] = nodeOf[w .. ":" .. kind] or (i - 1)
    stageAtNode[w .. ":" .. (i - 1)] = kind
  end
end

local function inRam(p) return p >= 0x02000000 and p < 0x02400000 end

local function saveReady() return supported and mem.read(SAVE, 4) == "7000" end

-- The world map's node list, when it is loaded (only on the map): which node is which course. It agrees with
-- MAP_NODES on the European ROM; read again in case another cartridge orders its nodes differently.
local function learnWorldMap()
  if not WORLDS then return end
  for w = 0, 7 do
    local rec = WORLDS + w * 0x28
    local list, count = mem.u32(rec), mem.u16(rec + 0x20)
    if inRam(list) and count > 0 and count <= 25 then
      for n = 0, count - 1 do
        local kind = mem.u8(list + n * 12 + 7)
        if kind <= 23 then
          stageAtNode[(w + 1) .. ":" .. n] = kind
          if kind >= 1 and kind <= 22 then nodeOf[(w + 1) .. ":" .. kind] = n end
        end
      end
    end
  end
end

local function flagsOf(course)
  if not saveReady() then return nil end
  local node = nodeOf[course.key]
  if not node then return nil end
  return mem.u8(NODE_FLAGS + (course.world - 1) * 25 + node)
end

-- Where the player is: the course being played, or the one under Mario on the map; nil elsewhere. A course is
-- entered from the node Mario stands on, and the save keeps that node while it is played.
local function current()
  if not saveReady() then return nil, "" end
  local scene = mem.u16(SCENE)
  if scene ~= SCENE_STAGE and scene ~= SCENE_INTRO and scene ~= SCENE_MAP then return nil, "" end
  if scene == SCENE_MAP then learnWorldMap() end
  local w, node = mem.u32(SAVE_WORLD), mem.u32(SAVE_NODE)
  if w > 7 or node > 24 then return nil, "" end
  local kind = stageAtNode[(w + 1) .. ":" .. node]
  local course = kind and byKey[(w + 1) .. ":" .. kind]
  if scene == SCENE_MAP then
    if course then return course, "ON THE MAP" end
    return nil, "WORLD " .. (w + 1)
  end
  if kind == TOAD_HOUSE then return nil, "TOAD HOUSE" end
  if course then return course, "NOW PLAYING" end
  return nil, ""
end

-- Coins taken in this run of the course: shown as soon as Mario grabs one, and taken away again if he loses a life
-- before clearing the course (the game forgets them then, and asks for them again).
local live = { key = nil, prev = 0, hidden = 0, lives = nil, pop = 0, popText = "", popSrc = "", mask = 0, armed = false, stale = 0 }
local POP_TICKS = 12

local function trackLive(here, scene)
  if not LIVE or not here or (scene ~= SCENE_STAGE and scene ~= SCENE_INTRO) then
    live.key, live.prev, live.hidden, live.lives, live.mask = nil, 0, 0, nil, 0
    if live.pop > 0 then live.pop = live.pop - 1 end
    return
  end
  if live.key ~= here.key then
    live.key, live.prev, live.hidden, live.lives, live.mask = here.key, 0, 0, nil, 0
    -- Until the course has loaded, the byte still holds the last course's coins: wait for the game to clear it.
    live.armed, live.stale = false, mem.u8(LIVE.coins) & 7
  end
  local lives = mem.u32(LIVE.lives)
  if live.lives and lives < live.lives and live.mask ~= 0 then
    -- Lost a life: the coins of this run are gone until they are taken again.
    local n = 0
    for i = 0, 2 do if live.mask & (1 << i) ~= 0 then n = n + 1 end end
    live.hidden = live.hidden | live.prev
    live.pop, live.popSrc = POP_TICKS, "asset:ui/starcoin-empty.png"
    live.popText = n == 1 and "STAR COIN LOST" or "STAR COINS LOST"
  end
  live.lives = lives
  if live.pop > 0 then live.pop = live.pop - 1 end
  if scene ~= SCENE_STAGE then live.mask = 0; return end -- the intro still holds the last course's coins
  local mask = mem.u8(LIVE.coins) & 7
  if not live.armed then
    if mask ~= 0 and mask == live.stale then live.mask = 0; return end
    live.armed = true
  end
  local new = mask & ~live.prev
  live.hidden = (live.hidden & mask) & ~new
  live.prev = mask
  live.mask = mask & ~live.hidden
  for i = 0, 2 do
    if new & (1 << i) ~= 0 and live.hidden & (1 << i) == 0 then
      live.pop, live.popSrc, live.popText = POP_TICKS, "asset:ui/starcoin.png", "STAR COIN " .. (i + 1) .. " GET!"
    end
  end
end

local function liveOf(course) return (live.key == course.key) and live.mask or 0 end

local function coinIcons(flags, run)
  local out = {}
  for i = 1, 3 do
    local saved = flags ~= nil and (flags & (1 << (i - 1))) ~= 0
    local now = not saved and (run or 0) & (1 << (i - 1)) ~= 0
    out[i] = { got = saved or now, now = now, src = (saved or now) and "asset:ui/starcoin.png" or "asset:ui/starcoin-empty.png" }
  end
  return out
end

local function title(c)
  if c.id == 22 then return "BOWSER'S CASTLE" end
  local kind = KINDS[c.id]
  if kind and c.id >= 12 then return "WORLD " .. c.world .. " " .. kind end
  return "WORLD " .. c.name
end

-- Which rows are open, as "<course key>/<0 or 1 per row>" in ui.rv: a new course starts all hidden.
local function rows(ui, c, flags, run)
  local open = ""
  local rv = ui.rv or ""
  if rv:sub(1, #c.key + 1) == c.key .. "/" then open = rv:sub(#c.key + 2) end
  local n = #c.coins + #c.secrets
  local function flip(i)
    local bits = {}
    for j = 1, n do
      local b = open:sub(j, j) == "1"
      if j == i then b = not b end
      bits[j] = b and "1" or "0"
    end
    return c.key .. "/" .. table.concat(bits)
  end
  local coins, secrets = {}, {}
  for i, text in ipairs(c.coins) do
    local on = open:sub(i, i) == "1"
    local got = (flags ~= nil and (flags & (1 << (i - 1))) ~= 0) or (run & (1 << (i - 1))) ~= 0
    coins[i] = { label = "STAR COIN " .. i, detail = text, open = on, closed = not on, flip = flip(i),
                 got = got, block = on and "asset:ui/used.png" or "asset:ui/qblock.png",
                 coin = got and "asset:ui/starcoin.png" or "asset:ui/starcoin-empty.png" }
  end
  for k, s in ipairs(c.secrets) do
    local i = #c.coins + k
    local on = open:sub(i, i) == "1"
    local label, need = s.label:match("^(.-)%s*%((.-)%)$")
    label = (label or s.label):upper()
    secrets[k] = { label = label, detail = (need and (need:gsub("^%l", string.upper) .. ". ") or "") .. s.detail,
                   open = on, closed = not on, flip = flip(i) }
  end
  return coins, secrets
end

local function coursePage(ui, c, tag, here)
  local flags = flagsOf(c)
  local run = liveOf(c)
  local coins, secrets = rows(ui, c, flags, run)
  local list = byWorld[c.world]
  local pos = 1
  for i, x in ipairs(list) do if x == c then pos = i end end
  local prev = list[pos - 1] or (byWorld[c.world - 1] and byWorld[c.world - 1][#byWorld[c.world - 1]])
  local nxt = list[pos + 1] or (byWorld[c.world + 1] and byWorld[c.world + 1][1])
  local got = 0
  local now = 0
  for i = 0, 2 do
    local saved = flags ~= nil and flags & (1 << i) ~= 0
    if saved then got = got + 1 elseif run & (1 << i) ~= 0 then now = now + 1 end
  end
  local gotText = flags and (got .. " / 3 IN YOUR SAVE") or (supported and "LOAD A FILE TO SEE YOUR COINS" or "")
  if now > 0 then gotText = gotText .. "  +" .. now .. " THIS RUN: CLEAR THE COURSE TO KEEP" end
  local popHere = live.pop > 0 and live.key == c.key
  return {
    pop = popHere, popText = live.popText, popSrc = live.popSrc ~= "" and live.popSrc or "asset:ui/starcoin.png",
    title = title(c), world = "WORLD " .. c.world, tag = tag,
    medals = coinIcons(flags, run),
    gotText = gotText,
    cleared = flags ~= nil and flags & 0x80 ~= 0,
    coins = coins, secrets = secrets,
    hasSecrets = #secrets > 0, noSecrets = #secrets == 0,
    prevKey = prev and prev.key or "", nextKey = nxt and nxt.key or "",
    hasPrev = prev ~= nil, noPrev = prev == nil, hasNext = nxt ~= nil,
    away = here ~= nil and here ~= c, hereName = here and here.name or "",
  }
end

local function worldsPage(ui, here)
  local w = tonumber(ui.bw) or (here and here.world) or 1
  local tabs = {}
  for i = 1, 8 do tabs[i] = { n = tostring(i), on = i == w, off = i ~= w, w = i } end
  local chips = {}
  for i, c in ipairs(byWorld[w]) do
    local flags = flagsOf(c)
    local kind = KINDS[c.id]
    chips[i] = {
      key = c.key, name = (c.id >= 12 and kind) and kind or c.name, here = here == c,
      medals = coinIcons(flags), known = flags ~= nil,
      cleared = flags ~= nil and flags & 0x80 ~= 0,
      secret = #c.secrets > 0,
    }
  end
  return { tabs = tabs, chips = chips, title = "WORLD " .. w }
end

local WORLD_TOTALS = { 24, 27, 27, 30, 30, 33, 33, 36 }

local function progressPage()
  local list, total = {}, 0
  for w = 1, 8 do
    local n = 0
    for node = 0, 24 do
      local f = mem.u8(NODE_FLAGS + (w - 1) * 25 + node)
      for b = 0, 2 do if f & (1 << b) ~= 0 then n = n + 1 end end
    end
    n = math.min(n, WORLD_TOTALS[w])
    total = total + n
    list[w] = { name = "WORLD " .. w, text = n .. " / " .. WORLD_TOTALS[w],
                pct = string.format("%d%%", math.floor(n * 100 / WORLD_TOTALS[w])), full = n == WORLD_TOTALS[w] }
  end
  return {
    worlds = list, total = total .. " / 240",
    spent = tostring(mem.u32(SAVE_COINS_SPENT)),
    wallet = tostring(math.max(0, mem.u32(SAVE_COINS) - mem.u32(SAVE_COINS_SPENT))),
  }
end

local lastHere

function update(ui)
  local here, tag = current()
  trackLive(here, supported and saveReady() and mem.u16(SCENE) or 0)
  local out = { ready = true, waiting = false, supported = supported, unsupported = not supported }
  -- The course follows the game: when the player reaches another course, the guide turns to it.
  if here and here ~= lastHere then
    out.ui = { set = { pick = here.key } }
  end
  lastHere = here or lastHere
  local course = byKey[ui.pick or ""] or here or LEVELS[1]
  if out.ui then course = here end
  out.course = coursePage(ui, course, (here == course and tag ~= "") and tag or "BROWSING", here)
  out.status = tag ~= "" and tag or (supported and (saveReady() and "TITLE SCREEN" or "LOAD A FILE") or "BROWSE MODE")
  out.hasStatus = here == nil
  if saveReady() then
    local n = 0
    for i = 0, 8 * 25 - 1 do
      local f = mem.u8(NODE_FLAGS + i)
      for b = 0, 2 do if f & (1 << b) ~= 0 then n = n + 1 end end
    end
    out.coinsTotal, out.hasTotal = math.min(n, 240) .. " / 240", true
  end
  local tab = ui.tab or "course"
  out.tabs = { course = tab == "course", worlds = tab == "worlds", coins = tab == "coins" }
  if tab == "worlds" then out.worlds = worldsPage(ui, here) end
  if tab == "coins" then
    if saveReady() then out.prog = progressPage(); out.hasProg = true else out.hasProg = false end
    out.noProg = not out.hasProg
  end
  return out
end
