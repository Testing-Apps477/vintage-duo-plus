-- The Legend of Zelda (NES, USA Rev 1) companion: a live world map, the secrets of the screen you're on,
-- a compass to what's left in a dungeon, the B button from the companion screen, what to go for next,
-- and hints that stay hidden until asked for. See NOTES.md.
local ROMX = pack.require("rom")
local WORLD = pack.require("world")
local D = pack.require("data")

-- ------------------------------------------------------------------ RAM (aldonunez's Variables.inc)
local CUR_LEVEL, GAME_MODE, SAVE_SLOT, LINK_X, LINK_Y, ROOM = 0x10, 0x12, 0x16, 0x70, 0x84, 0xEB
local QUESTS, SELECTED, INV, OW_FLAGS = 0x62D, 0x656, 0x657, 0x67F

local tick = 0

-- a short note at the top left (equipped, can't equip...), gone after NOTE_TICKS
local NOTE_TICKS = 12   -- 3 seconds at tickHz 4
local note = { text = "", bad = false, till = 0 }
local function say(text, bad) note.text, note.bad, note.till = text, bad or false, tick + NOTE_TICKS end

-- GameMode values where Link isn't in the game at all (title, file select, register, eliminate)
local function inGameMode(mode) return mode >= 2 and mode ~= 0x0E and mode ~= 0x0F and mode ~= 0x01 end
local FLUTE = { [0x42] = 0, [0x06] = 1, [0x29] = 1, [0x2B] = 1, [0x30] = 1, [0x3A] = 1, [0x3C] = 1, [0x58] = 1,
                [0x60] = 1, [0x6E] = 1, [0x72] = 1 }       -- room -> quest (0 first, 1 second) with a recorder secret
local ARMOS = { [0x24] = 0xE0, [0x0B] = 0xB0, [0x1C] = 0xB0, [0x22] = 0x30, [0x34] = 0x40, [0x3D] = 0x90, [0x4E] = 0xA0 }
local ROWS = "ABCDEFGH"
-- Screens with a cave that can't be walked to from the start, in either quest: only the raft gets there
-- (found by flood-filling the cartridge's walkable squares from the start screen).
local RAFT_ONLY = { [0x0F] = true, [0x2F] = true, [0x45] = true }

local function u8(a) return mem.u8(a) end
local function label(room) return ROWS:sub(room // 16 + 1, room // 16 + 1) .. (room % 16 + 1) end
local function pct(v) return string.format("%.3f%%", v) end
local function plural(n, one, many) return n == 1 and ("1 " .. one) or (n .. " " .. (many or one .. "s")) end

-- ------------------------------------------------------------------ inventory
local function readInv()
  local s = mem.read(INV, 0x26)
  local function at(a) return s:byte(a - INV + 1) end
  local inv = {
    sword = at(0x657), bombs = at(0x658), arrows = at(0x659), bow = at(0x65A), candle = at(0x65B),
    recorder = at(0x65C), food = at(0x65D), potion = at(0x65E), rod = at(0x65F), raft = at(0x660),
    book = at(0x661), ring = at(0x662), ladder = at(0x663), mkey = at(0x664), bracelet = at(0x665),
    letter = at(0x666), compass = at(0x667), map = at(0x668), compass9 = at(0x669), map9 = at(0x66A),
    rupees = at(0x66D), keys = at(0x66E), triforce = at(0x671), boomerang = at(0x674),
    mboomerang = at(0x675), shield = at(0x676), maxBombs = at(0x67C),
  }
  local h = at(0x66F)
  inv.containers = (h >> 4) + 1
  inv.full = (h & 0x0F) + 1
  inv.partial = at(0x670)
  inv.pieces = 0
  for i = 0, 7 do if inv.triforce & (1 << i) ~= 0 then inv.pieces = inv.pieces + 1 end end
  return inv
end

local function have(inv, need)
  if need == "raft" then return inv.raft > 0 end
  if need == "ladder" then return inv.ladder > 0 end
  if need == "recorder" then return inv.recorder > 0 end
  if need == "candle" then return inv.candle > 0 end
  if need == "bombs" then return inv.bombs > 0 end
  if need == "bow" then return inv.bow > 0 end
  if need == "arrows" then return inv.arrows > 0 end
  if need == "silver" then return inv.arrows >= 2 end
  if need == "triforce8" then return inv.pieces >= 8 end
  if need == "hearts5" then return inv.containers >= 5 end
  if need == "hearts12" then return inv.containers >= 12 end
  if need == "letter" then return inv.letter > 0 end
  if need == "bracelet" then return inv.bracelet > 0 end
  return true
end
local function missing(inv, needs)
  local out = {}
  for _, n in ipairs(needs or {}) do if not have(inv, n) then out[#out + 1] = D.NEED_TEXT[n] or n end end
  return out
end

-- ------------------------------------------------------------------ overworld places
-- Every room with something behind it: where its entrance is and whether that's hidden.
local placesCache = {}
local function questOk(attrs, room, quest)
  local qs = attrs[5 * 128 + room] >> 6          -- 0 both quests, 1 first only, 2 second only
  return qs == 0 or qs == quest + 1
end

local function places(quest)
  if placesCache[quest] then return placesCache[quest] end
  local attrs = WORLD.attrs()
  local list, byRoom = {}, {}
  for room = 0, 127 do
    local cv = attrs[128 + room] >> 2
    local objs, caves = WORLD.objs[room] or {}, WORLD.caves[room] or {}
    local p
    local qok = questOk(attrs, room, quest)
    for _, o in ipairs(objs) do
      if qok and o.kind ~= "armos" then
        p = { room = room, x = o.c * 16 + 8, y = o.r * 16 + 8, how = o.kind, hidden = true }
        break
      end
    end
    if not p and FLUTE[room] == quest and cv > 0 then
      local pos = ROMX.b(ROMX.OFF.infoOW + 0x29 + ((attrs[5 * 128 + room] >> 4) & 3))
      p = { room = room, x = (pos & 0xF0) + 8, y = ((pos & 0x0F) << 4) - 0x40 + 8, how = "flute", hidden = true }
    end
    if not p and ARMOS[room] and (cv > 0 or room == 0x24) then
      p = { room = room, x = ARMOS[room] + 8, y = 0x80 - 0x40 + 8, how = "armos", hidden = true }
    end
    if not p and #caves > 0 and cv > 0 then
      p = { room = room, x = caves[1].c * 16 + 8, y = caves[1].r * 16 + 8, how = "open", hidden = false }
    end
    if p then
      p.cave = cv
      if room == 0x24 and cv == 0 then p.item = 0x14 end
      if cv >= 1 and cv <= 9 then p.level = cv end
      list[#list + 1] = p
      byRoom[room] = p
    end
  end
  if quest == 0 then
    local hc = { room = 0x5F, x = 0xC0 + 8, y = 0x90 - 0x40 + 8, how = "open", hidden = false, item = 0x1A, cave = 0 }
    list[#list + 1] = hc; byRoom[0x5F] = byRoom[0x5F] or hc
  end
  local res = { list = list, byRoom = byRoom }
  if WORLD.progress() >= 128 then placesCache[quest] = res end   -- complete only once every room is decoded
  return res
end

local function caveContents(attrs, cv)
  local out = {}
  for i = 0, 2 do
    local it = attrs[4 * 128 + 3 * (cv - 0x10) + i] & 0x3F
    local price = attrs[4 * 128 + 60 + 3 * (cv - 0x10) + i]
    if it ~= 0x3F and D.ITEM[it] then out[#out + 1] = { item = it, name = D.ITEM[it], price = price } end
  end
  return out
end

local function placeTitle(p)
  if p.level then return "Level " .. p.level .. " entrance" end
  if p.item then return D.ITEM[p.item] end
  local c = D.CAVE[p.cave]
  return c and c.name or "Cave"
end

local function placeLines(p, attrs, found)
  local lines = {}
  if p.hidden then
    local how = D.HOW[p.how] or "Hidden"
    lines[#lines + 1] = { t = (found and "Found: " or "Hidden: ") .. how .. (p.how == "flute" and "" or " at the marked spot"), cls = found and "ok" or "secret" }
  end
  if p.level then
    local L = D.LEVEL_Q1[p.level]
    if L and p.quest == 0 then lines[#lines + 1] = { t = L.tips, cls = "" } end
  elseif p.cave and p.cave >= 0x10 then
    local c = D.CAVE[p.cave]
    if c and c.note then lines[#lines + 1] = { t = c.note, cls = "" } end
    local stock = caveContents(attrs, p.cave)
    if c and (c.kind == "shop" or c.kind == "sword" or c.kind == "heart" or c.kind == "item") then
      for _, s in ipairs(stock) do
        lines[#lines + 1] = { t = s.name .. (s.price > 0 and ("  " .. s.price .. " rupees") or ""), cls = "item" }
      end
    end
  end
  if p.item and p.room == 0x24 then lines[#lines + 1] = { t = "The power bracelet is under the marked armos", cls = "item" } end
  if p.item == 0x1A then lines[#lines + 1] = { t = "A heart container on the shore: reach it with the raft or the ladder", cls = "item" } end
  return lines
end

-- One-time things already collected: the swords, the letter, the bracelet, a heart container, the "take any one"
-- prize and secret money (the game sets bit 0x10 of the room's flags once its item is taken).
local function taken(p, inv)
  local c = p.cave
  if c == 0x10 then return inv.sword >= 1 end
  if c == 0x12 then return inv.sword >= 2 end
  if c == 0x13 then return inv.sword >= 3 end
  if p.item == 0x14 then return inv.bracelet > 0 end
  if c == 0x18 then return inv.letter > 0 or u8(OW_FLAGS + p.room) & 0x10 ~= 0 end
  if c == 0x11 or p.item or (c and c >= 0x21 and c <= 0x23) then return u8(OW_FLAGS + p.room) & 0x10 ~= 0 end
  return false
end

local function markerClass(p)
  if p.level then return "lv" end
  if p.item then return "it" end
  local c = D.CAVE[p.cave]
  return c and c.kind or "cave"
end
local MARK_TEXT = { sword = "S", heart = "+", warp = "W", hint = "?", money = "R", item = "L", shop = "$", it = "*", cave = "o" }

-- ------------------------------------------------------------------ dungeons
local levelCache = {}
local function level(n, quest)
  local k = quest * 10 + n
  if not levelCache[k] then levelCache[k] = ROMX.level(n, quest) end
  return levelCache[k]
end

local function roomFlags(L, r) return u8(L.info.flags + r) end

-- Shortest number of screens from room a to every room of the level (doors that aren't walls, cellar passages).
local function distances(L, from)
  local dist = { [from] = 0 }
  local q, head = { from }, 1
  while head <= #q do
    local r = q[head]; head = head + 1
    local room = L.byId[r]
    if room then
      local nx = {}
      if room.doors.n ~= 1 then nx[#nx + 1] = r - 16 end
      if room.doors.s ~= 1 then nx[#nx + 1] = r + 16 end
      if room.doors.w ~= 1 then nx[#nx + 1] = r - 1 end
      if room.doors.e ~= 1 then nx[#nx + 1] = r + 1 end
      for _, x in ipairs(room.links or {}) do nx[#nx + 1] = x end
      for _, x in ipairs(nx) do
        if L.byId[x] and not dist[x] then dist[x] = dist[r] + 1; q[#q + 1] = x end
      end
    end
  end
  return dist
end

local function direction(from, to)
  local dx, dy = to % 16 - from % 16, to // 16 - from // 16
  local parts = {}
  if dy < 0 then parts[#parts + 1] = (-dy) .. " N" elseif dy > 0 then parts[#parts + 1] = dy .. " S" end
  if dx > 0 then parts[#parts + 1] = dx .. " E" elseif dx < 0 then parts[#parts + 1] = (-dx) .. " W" end
  return #parts == 0 and "here" or table.concat(parts, " ")
end

-- The items still in a level: room items not taken, and cellar items.
local function levelItems(L)
  local out = {}
  for _, room in ipairs(L.rooms) do
    if room.item ~= 3 and D.ITEM[room.item] then
      out[#out + 1] = { room = room.id, item = room.item, taken = roomFlags(L, room.id) & 0x10 ~= 0, trigger = room.trigger }
    end
    if room.cellar and room.cellarItem and D.ITEM[room.cellarItem] then
      out[#out + 1] = { room = room.id, item = room.cellarItem, taken = roomFlags(L, room.cellar) & 0x10 ~= 0, cellar = true }
    end
  end
  return out
end

local function doorLines(room)
  local out = {}
  local names = { n = "North", s = "South", w = "West", e = "East" }
  for _, side in ipairs({ "n", "e", "s", "w" }) do
    local t = ROMX.DOOR[room.doors[side]]
    if D.DOOR_TEXT[t] then out[#out + 1] = { t = names[side] .. ": " .. D.DOOR_TEXT[t], cls = t == "bomb" or t == "false" and "secret" or "" } end
  end
  return out
end

local function roomLines(L, room, quest)
  local lines = {}
  if room.id == L.info.start then lines[#lines + 1] = { t = "Entrance room", cls = "" } end
  if room.id == L.info.boss then lines[#lines + 1] = { t = "Boss room", cls = "boss" } end
  if room.item ~= 3 and D.ITEM[room.item] then
    local taken = roomFlags(L, room.id) & 0x10 ~= 0
    lines[#lines + 1] = { t = D.ITEM[room.item] .. (taken and " (taken)" or (room.trigger == 7 and ": appears when every enemy is beaten" or " in this room")), cls = taken and "dim" or "item" }
  end
  if room.cellar then
    local taken = roomFlags(L, room.cellar) & 0x10 ~= 0
    local name = D.ITEM[room.cellarItem] or "An item"
    lines[#lines + 1] = taken and { t = name .. " (taken), down the stairs", cls = "dim" }
      or { t = "! " .. name .. ": take the stairs" .. (room.push and " (push the block to open them)" or "") .. " down to the room below", cls = "item" }
  end
  if room.links then
    for _, to in ipairs(room.links) do lines[#lines + 1] = { t = "Stairs" .. (room.push and " under the push block" or "") .. ": a passage to room " .. label(to), cls = "secret" } end
  end
  if D.TRIGGER[room.trigger] and room.trigger ~= 7 then lines[#lines + 1] = { t = D.TRIGGER[room.trigger], cls = room.trigger >= 4 and "secret" or "" } end
  if room.push and room.trigger ~= 4 and room.trigger ~= 5 and not room.cellar and not room.links then
    lines[#lines + 1] = { t = "A block here can be pushed", cls = "" }
  end
  if room.dark then lines[#lines + 1] = { t = "Dark room: a candle lights it", cls = "" } end
  for _, l in ipairs(doorLines(room)) do lines[#lines + 1] = l end
  return lines
end

-- ------------------------------------------------------------------ pages
local function worldPage(ui, st, out)
  local quest, inv = st.quest, st.inv
  local P = places(quest)
  local attrs = WORLD.attrs()
  local W, H = 4096, 1408
  local marks = {}
  local picked = tonumber(ui.mapRoom)
  if picked and (picked < 0 or picked > 127) then picked = nil end
  local sel = picked or -1
  for _, p in ipairs(P.list) do
    if not taken(p, inv) then
      local found = u8(OW_FLAGS + p.room) & 0x80 ~= 0
      local done = p.level and p.level <= 8 and inv.triforce & (1 << (p.level - 1)) ~= 0
      local wx, wy = (p.room % 16) * 256 + p.x, (p.room // 16) * 176 + p.y
      local cls = markerClass(p)
      marks[#marks + 1] = {
        l = pct(wx * 100 / W - 1.042), t = pct(wy * 100 / H - 3.030), room = p.room, text = p.level and tostring(p.level) or (MARK_TEXT[cls] or "o"),
        lv = cls == "lv", hid = p.hidden and not found, done = done or false, sel = p.room == sel, kind = cls,
      }
    end
  end
  local m = { marks = marks, a = WORLD.picture(1, tick % 2 == 0) or "", b = "", ready = WORLD.progress() >= 128 }
  m.b = WORLD.picture(2, tick % 2 == 1) or ""
  m.hasA, m.hasB = m.a ~= "", m.b ~= ""
  m.loading = not (m.hasA and m.hasB)
  m.loadText = "Drawing the map from your cartridge... " .. math.floor(WORLD.progress() * 100 / 128) .. "%"
  m.link = not st.uw
  local tgt = picked
  m.target = tgt ~= nil
  if m.target then
    m.tgtL, m.tgtT = pct((tgt % 16) * 6.25 - 0.4), pct((tgt // 16) * 12.5 - 0.8)
    m.blink = tick % 2 == 0
  end
  m.linkL = pct(((st.room % 16) * 256 + st.x + 8) * 100 / W - 0.833)
  m.linkT = pct(((st.room // 16) * 176 + st.y - 0x3D + 8) * 100 / H - 2.424)
  -- the card: the screen picked on the map (it stays until tapped again), else the one Link is on
  local r = picked or st.lastOwRoom
  local here = r == st.room and not st.uw
  local p = P.byRoom[r]
  if p and taken(p, inv) then p = nil; m.cardTitle = "Nothing left here" end
  local found = u8(OW_FLAGS + r) & 0x80 ~= 0
  m.cardTitle = p and placeTitle(p) or m.cardTitle or "Nothing hidden here"
  m.cardLines = p and placeLines(setmetatable({ quest = quest }, { __index = p }), attrs, found) or {}
  if r == 0x61 then m.cardLines[#m.cardLines + 1] = { t = "Lost Woods: go north, west, south, west to get through", cls = "secret" } end
  if p and RAFT_ONLY[r] and inv.raft == 0 then m.cardLines[#m.cardLines + 1] = { t = "Only the raft gets you here", cls = "secret" } end
  if r == 0x1B then m.cardLines[#m.cardLines + 1] = { t = "Lost Hills: go north four times to reach Level 5", cls = "secret" } end
  m.cardSub = here and "YOU ARE HERE" or (st.uw and "" or ("FROM YOU: " .. direction(st.room, r)))
  local pic = here and ROMX.screenPicture(false) or WORLD.roomPicture(r)
  m.pic, m.hasPic = pic or "", pic ~= nil
  m.picLabel = label(r)
  m.picked = picked ~= nil
  local pm = {}
  if p then
    local kind = p.hidden and not found and "secret" or (p.item and "item" or "entry")
    pm[1] = { l = pct(p.x * 100 / 256 - 4.8), t = pct(p.y * 100 / 176 - 7.0), kind = kind }
  end
  m.picMarks = pm
  out.w = m
end

local function dungeonPage(ui, st, out)
  local n = tonumber(ui.lvl) or (st.uw and st.level or 1)
  if n < 1 or n > 9 then n = 1 end
  local L = level(n, st.quest)
  local shownSet, others = {}, {}
  for k in string.gmatch(ui.dShown or "", "%d") do shownSet[tonumber(k)] = true; if tonumber(k) ~= n then others[#others + 1] = k end end
  local d = { n = n, title = "Level " .. n, shown = shownSet[n] or false }
  d.hidden = not d.shown
  d.hideSet = table.concat(others, ",")
  d.showSet = (d.hideSet ~= "" and (d.hideSet .. ",") or "") .. n
  local picks = {}
  for i = 1, 9 do
    picks[i] = { n = i, text = tostring(i), sel = i == n,
                 done = i <= 8 and st.inv.triforce & (1 << (i - 1)) ~= 0, here = st.uw and st.level == i }
  end
  d.picks = picks
  local L1 = D.LEVEL_Q1[n]
  d.sub = st.quest == 0 and L1 and (L1.name .. " · boss: " .. L1.boss) or "Second quest"
  d.hasMap = (n == 9 and st.inv.map9 > 0) or (n < 9 and st.inv.map & (1 << (n - 1)) ~= 0)
  d.hiddenText = "Level " .. n .. "'s map is hidden" .. (d.hasMap and " (you have this level's map)" or "")
  -- the schematic: rooms in a box of BW x BH ap, cells 16:11 like a screen
  local minx, maxx, miny, maxy = 15, 0, 7, 0
  for _, room in ipairs(L.rooms) do
    minx, maxx = math.min(minx, room.x), math.max(maxx, room.x)
    miny, maxy = math.min(miny, room.y), math.max(maxy, room.y)
  end
  local cols, rows = maxx - minx + 1, maxy - miny + 1
  local BW, BH = 236, 86
  local cw = math.min(BW / cols, BH * 16 / 11 / rows)
  local ch = cw * 11 / 16
  local ox, oy = (BW - cw * cols) / 2, (BH - ch * rows) / 2
  local sel = tonumber(ui.dRoom)
  local here = st.uw and st.level == n and st.room or -1
  local rooms, doors = {}, {}
  local remaining = {}
  for _, it in ipairs(levelItems(L)) do
    -- a key item (one down the stairs included) wins the room's letter over a key or rupees
    local cur = remaining[it.room]
    if not it.taken and (not cur or (it.cellar and D.KEY_ITEM[it.item] and not D.KEY_ITEM[cur.item])) then remaining[it.room] = it end
  end
  for _, room in ipairs(L.rooms) do
    local x0, y0 = ox + (room.x - minx) * cw, oy + (room.y - miny) * ch
    local fl = roomFlags(L, room.id)
    local it = remaining[room.id]
    local tag = ""
    if room.id == L.info.boss then tag = "B"
    elseif it then tag = it.item == 0x19 and "k" or it.item == 0x17 and "m" or it.item == 0x16 and "c" or it.item == 0x1B and "T" or (D.KEY_ITEM[it.item] and "!" or "") end
    if room.id == L.info.start and tag == "" then tag = "in" end
    rooms[#rooms + 1] = {
      id = room.id, l = pct((x0 + 0.6) * 100 / BW), t = pct((y0 + 0.6) * 100 / BH), w = pct((cw - 1.2) * 100 / BW), h = pct((ch - 1.2) * 100 / BH),
      tag = tag, seen = fl & 0x20 ~= 0, here = room.id == here, sel = room.id == sel, key = it ~= nil and D.KEY_ITEM[it.item] or false,
      stairs = (room.cellar or room.links) and true or false,
    }
    local function door(side, t)
      local kind = ROMX.DOOR[t]
      if kind == "wall" then return end
      local dl, dt, dw, dh
      if side == "n" then dl, dt, dw, dh = x0 + cw / 2 - cw * 0.14, y0 - 0.2, cw * 0.28, 1.4
      elseif side == "s" then dl, dt, dw, dh = x0 + cw / 2 - cw * 0.14, y0 + ch - 1.2, cw * 0.28, 1.4
      elseif side == "w" then dl, dt, dw, dh = x0 - 0.2, y0 + ch / 2 - ch * 0.18, 1.4, ch * 0.36
      else dl, dt, dw, dh = x0 + cw - 1.2, y0 + ch / 2 - ch * 0.18, 1.4, ch * 0.36 end
      doors[#doors + 1] = { l = pct(dl * 100 / BW), t = pct(dt * 100 / BH), w = pct(dw * 100 / BW), h = pct(dh * 100 / BH), kind = kind }
    end
    door("n", room.doors.n); door("s", room.doors.s); door("w", room.doors.w); door("e", room.doors.e)
  end
  d.rooms, d.doors = rooms, doors
  local r = sel and L.byId[sel] or (here >= 0 and L.byId[here]) or L.byId[L.info.start]
  d.cardTitle = "Room " .. label(r.id) .. (r.id == here and "  (you are here)" or "")
  d.cardLines = roomLines(L, r, st.quest)
  if #d.cardLines == 0 then d.cardLines = { { t = "An ordinary room", cls = "dim" } } end
  -- the room Link is in, as the game shows it, beside its card
  local live = r.id == here and ROMX.screenPicture(true) or nil
  d.pic, d.hasPic = live or "", live ~= nil
  d.picMarks = {}
  if live and r.item and r.item ~= 3 and roomFlags(L, r.id) & 0x10 == 0 and r.itemPos then
    d.picMarks[1] = { l = pct(((r.itemPos & 0xF0) + 8) * 100 / 256 - 4.8), t = pct((((r.itemPos & 0x0F) << 4) - 0x40 + 8) * 100 / 176 - 7.0), kind = "item" }
  end
  local nItems, nLeft = 0, 0
  for _, it in ipairs(levelItems(L)) do nItems = nItems + 1; if not it.taken then nLeft = nLeft + 1 end end
  d.count = d.sub .. (d.shown and ("  ·  " .. plural(#L.rooms, "room") .. " · " .. nLeft .. " of " .. nItems .. " items left") or "")
  out.d = d
end

-- What a hidden entrance needs before you can open it.
local HOW_NEED = { wall = "bombs", bush = "candle", rock = "bracelet", flute = "recorder" }
local function owDist(a, b) return math.abs(a % 16 - b % 16) + math.abs(a // 16 - b // 16) end

local function compass(st, tab)
  local out = {}
  if st.uw then
    local L = level(st.level, st.quest)
    local dist = distances(L, st.room)
    for _, it in ipairs(levelItems(L)) do
      if not it.taken then
        local n = dist[it.room]
        out[#out + 1] = {
          name = D.ITEM[it.item] .. (it.cellar and " (cellar)" or ""), key = D.KEY_ITEM[it.item] or false,
          dist = n == nil and "?" or (n == 0 and "This room" or plural(n, "screen")), dir = direction(st.room, it.room),
          room = it.room, lvl = st.level,
          n = n or 99, sortKey = (D.KEY_ITEM[it.item] and 0 or 1000) + (n or 99),
          note = it.trigger == 7 and "Beat every enemy" or (it.cellar and "Down the stairs" or ""),
        }
      end
    end
    local bossN = dist[L.info.boss]
    if bossN then out[#out + 1] = { name = "Boss room", key = true, dist = bossN == 0 and "This room" or plural(bossN, "screen"), dir = direction(st.room, L.info.boss), n = bossN, sortKey = 500 + bossN, note = "", room = L.info.boss, lvl = st.level } end
  elseif tab == "levels" then
    -- every level, always 1 to 9: what it takes to get in, what its boss needs, and which are beaten
    local byLevel = {}
    for _, p in ipairs(places(st.quest).list) do if p.level then byLevel[p.level] = byLevel[p.level] or p end end
    local function add(list, need)
      if have(st.inv, need) then return end
      local t = D.NEED_TEXT[need] or need
      for _, x in ipairs(list) do if x == t then return end end
      list[#list + 1] = t
    end
    for n = 1, 9 do
      local p = byLevel[n]
      local done = n <= 8 and st.inv.triforce & (1 << (n - 1)) ~= 0
      if p then
        local L = st.quest == 0 and D.LEVEL_Q1[n] or nil
        local enter, boss = {}, {}
        for _, need in ipairs(L and L.needs or (n == 9 and { "triforce8" } or {})) do add(enter, need) end
        local hn = HOW_NEED[p.how]
        if hn and p.hidden and u8(OW_FLAGS + p.room) & 0x80 == 0 then add(enter, hn) end
        if RAFT_ONLY[p.room] then add(enter, "raft") end
        for _, need in ipairs(L and L.bossNeeds or (n == 9 and { "silver" } or {})) do add(boss, need) end
        local bossName = L and L.boss or (n == 9 and "Ganon" or "the boss")
        local note
        if done then note = "Beaten"
        elseif #enter == 0 and #boss == 0 then note = "Ready: you have what it takes"
        else
          local parts = {}
          if #enter > 0 then parts[#parts + 1] = "To get in: " .. table.concat(enter, ", ") end
          if #boss > 0 then parts[#parts + 1] = bossName .. " needs " .. table.concat(boss, ", ") end
          note = table.concat(parts, "  ·  ")
        end
        local d = owDist(st.room, p.room)
        out[#out + 1] = { name = "Level " .. n .. (L and (" " .. L.name) or "") .. "  " .. label(p.room),
                          key = not done and #enter == 0 and #boss == 0, beaten = done,
                          dist = d == 0 and "This screen" or plural(d, "screen"),
                          dir = direction(st.room, p.room), n = d, sortKey = n, room = p.room, lvl = 0, note = note }
      end
    end
  else
    -- places you can get into now, nearest first (levels have their own list)
    for _, p in ipairs(places(st.quest).list) do
      local want = false
      if p.level then want = false
      elseif p.cave == 0x12 then want = st.inv.sword < 2 and have(st.inv, "hearts5")
      elseif p.cave == 0x13 then want = st.inv.sword < 3 and have(st.inv, "hearts12")
      elseif p.cave == 0x10 then want = st.inv.sword < 1
      elseif p.cave == 0x18 then want = st.inv.letter == 0
      elseif p.cave == 0x11 or p.item then want = u8(OW_FLAGS + p.room) & 0x10 == 0 end
      if want and p.item == 0x1A then want = st.inv.raft > 0 or st.inv.ladder > 0 end
      if want and RAFT_ONLY[p.room] then want = st.inv.raft > 0 end
      if want and p.hidden and u8(OW_FLAGS + p.room) & 0x80 == 0 then
        local hn = HOW_NEED[p.how]
        if hn then want = have(st.inv, hn) end
      end
      if want then
        local n = owDist(st.room, p.room)
        local why = p.hidden and u8(OW_FLAGS + p.room) & 0x80 == 0 and (D.HOW[p.how] or "Hidden") or "Open"
        if p.cave == 0x12 then why = why .. ": you have 5 heart containers"
        elseif p.cave == 0x13 then why = why .. ": you have 12 heart containers"
        elseif p.how == "wall" and why ~= "Open" then why = why .. ": you have bombs"
        elseif p.how == "bush" and why ~= "Open" then why = why .. ": you have the candle" end
        out[#out + 1] = { name = placeTitle(p) .. "  " .. label(p.room), key = p.cave == 0x12 or p.cave == 0x13 or p.cave == 0x11 or p.item ~= nil,
                          dist = n == 0 and "This screen" or plural(n, "screen"), new = n == 0,
                          dir = direction(st.room, p.room), n = n, sortKey = n, note = why, room = p.room, lvl = 0 }
      end
    end
  end
  table.sort(out, function(a, b) return a.sortKey < b.sortKey end)
  while #out > 12 do table.remove(out) end
  return out
end

-- The nearest shop that sells bombs and can be walked into now (from Link's screen, or the last one outside).
local function bombShop(st)
  local from = st.uw and st.lastOwRoom or st.room
  local best
  for _, p in ipairs(places(st.quest).list) do
    local c = D.CAVE[p.cave]
    if c and c.kind == "shop" then
      local open = (not RAFT_ONLY[p.room] or have(st.inv, "raft")) and (not p.hidden or u8(OW_FLAGS + p.room) & 0x80 ~= 0 or (HOW_NEED[p.how] and have(st.inv, HOW_NEED[p.how])))
      if open then
        for _, it in ipairs(caveContents(WORLD.attrs(), p.cave)) do
          if it.item == 0x00 then
            local n = owDist(from, p.room)
            if not best or n < best.n then best = { p = p, n = n, price = it.price, from = from } end
          end
        end
      end
    end
  end
  return best
end

local function compassPage(ui, st, out)
  local c = {}
  local inv = st.inv
  c.bombs = inv.bombs .. "/" .. inv.maxBombs
  c.bombsLow = inv.bombs <= 2
  local shop = bombShop(st)
  if shop then
    c.shopTitle = "Bombs: " .. shop.price .. " rupees at the shop in " .. label(shop.p.room)
    local where = shop.n == 0 and "THIS SCREEN" or (plural(shop.n, "screen"):upper() .. "  ·  " .. direction(shop.from, shop.p.room))
    if st.uw then where = "OUTSIDE THE LEVEL  ·  " .. where end
    if inv.rupees < shop.price then where = where .. "  ·  NEED " .. (shop.price - inv.rupees) .. " MORE RUPEES" end
    c.shopWhere = where
    c.shopRoom, c.hasShop = shop.p.room, true
  else
    c.shopTitle, c.shopWhere = "No bomb shop you can reach yet", ""
  end
  local tab = ui.cTab == "levels" and "levels" or "places"
  c.ow = not st.uw
  c.tabPlaces, c.tabLevels = tab == "places", tab == "levels"
  c.rows = compass(st, tab)
  c.none = #c.rows == 0
  c.noneText = st.uw and "Nothing left to find in this level." or (tab == "levels" and "Every level is beaten." or "Nothing new to get into with what you have. Look at LEVELS.")
  c.title = st.uw and ("LEVEL " .. st.level .. "  ·  ITEMS LEFT HERE") or (tab == "levels" and "LEVELS IN ORDER" or "WITH WHAT YOU HAVE NOW")
  out.c = c
end

-- B button slots (SelectedItemSlot $656) as the subscreen orders them.
local function bSlots(inv)
  local function boomerang() return inv.mboomerang > 0 and "Magic boomerang" or (inv.boomerang > 0 and "Boomerang" or nil) end
  local list = {
    { slot = 0, name = boomerang(), short = "BOOM" },
    { slot = 1, name = inv.bombs > 0 and ("Bombs x" .. inv.bombs) or nil, short = "BOMB" },
    { slot = 2, name = (inv.bow > 0 and inv.arrows > 0) and (inv.arrows >= 2 and "Silver arrows" or "Arrows") or nil, short = "BOW" },
    { slot = 4, name = inv.candle > 0 and (inv.candle >= 2 and "Red candle" or "Blue candle") or nil, short = "FIRE" },
    { slot = 5, name = inv.recorder > 0 and "Recorder" or nil, short = "FLUTE" },
    { slot = 6, name = inv.food > 0 and "Food" or nil, short = "FOOD" },
    { slot = 7, name = inv.potion > 0 and (inv.potion >= 2 and "Red potion" or "Blue potion") or (inv.letter > 0 and "Letter" or nil), short = "DRINK" },
    { slot = 8, name = inv.rod > 0 and "Magic rod" or nil, short = "ROD" },
  }
  return list
end

local function itemsPage(ui, st, out)
  local inv = st.inv
  local cur = u8(SELECTED)
  local slots = {}
  for _, s in ipairs(bSlots(inv)) do
    slots[#slots + 1] = { slot = s.slot, name = s.name or "-", short = s.short, has = s.name ~= nil, none = s.name == nil, on = s.name ~= nil and s.slot == cur }
  end
  local i = { slots = slots }
  local curName = "nothing"
  for _, s in ipairs(slots) do if s.on then curName = s.name end end
  i.bNow = "B: " .. curName
  local swords = { [0] = "No sword yet", "Wooden sword", "White sword", "Magical sword" }
  i.aNow = "A: " .. swords[math.min(inv.sword, 3)]
  i.aNote = "The sword is always on A: the game has no way to swap it"
  local gear = {}
  local function g(on, name) gear[#gear + 1] = { name = name, has = on and true or false } end
  g(inv.bow > 0, "Bow"); g(inv.raft > 0, "Raft"); g(inv.ladder > 0, "Ladder"); g(inv.bracelet > 0, "Power bracelet")
  g(inv.book > 0, "Book of magic"); g(inv.mkey > 0, "Magic key"); g(inv.shield > 0, "Magical shield")
  g(inv.ring > 0, inv.ring >= 2 and "Red ring" or "Blue ring"); g(inv.arrows >= 2, "Silver arrow"); g(inv.letter > 0, "Letter")
  i.gear = gear
  local tri = {}
  for k = 1, 8 do tri[k] = { n = tostring(k), on = inv.triforce & (1 << (k - 1)) ~= 0 } end
  i.tri = tri
  i.hearts = inv.containers .. " of 16"
  i.rupees, i.keys = tostring(inv.rupees), inv.mkey > 0 and "Magic key" or tostring(inv.keys)
  i.bombs = inv.bombs .. "/" .. inv.maxBombs
  out.i = i
end

-- The mini hotbar at the end of the tab bar: two B items, tap to swap, hold to pick (UI keys hb1, hb2, hbPick).
local function hotPair(ui, list)
  local s1, s2 = tonumber(ui.hb1), tonumber(ui.hb2)
  if s1 and s2 then return s1, s2 end
  local own = {}
  for _, s in ipairs(list) do if s.name then own[#own + 1] = s.slot end end
  s1 = s1 or own[1] or 1
  if not s2 then
    s2 = 2
    for _, o in ipairs(own) do if o ~= s1 then s2 = o break end end
  end
  return s1, s2
end

local function hotbar(ui, st, out)
  local list = bSlots(st.inv)
  local by = {}
  for _, s in ipairs(list) do by[s.slot] = s end
  local s1, s2 = hotPair(ui, list)
  local now, nxt = s1, s2
  if u8(SELECTED) == s2 then now, nxt = s2, s1 end
  local function shown(slot) local s = by[slot] return s and s.name and s.short or "EMPTY" end
  out.hb = { s1 = s1, s2 = s2, now = shown(now), next = "> " .. shown(nxt),
             nowEmpty = not (by[now] and by[now].name), nextEmpty = not (by[nxt] and by[nxt].name) }
  local function row(pick)
    local r = {}
    for _, s in ipairs(list) do r[#r + 1] = { slot = s.slot, short = s.short, sel = s.slot == pick, none = s.name == nil } end
    return r
  end
  out.hp = { open = ui.hbPick == "1", row1 = row(s1), row2 = row(s2) }
end

-- ------------------------------------------------------------------ quest
local function goals(st)
  local inv, quest = st.inv, st.quest
  local list = {}
  local function add(g) list[#list + 1] = g end
  local P = places(quest).list
  local function where(pred)
    for _, p in ipairs(P) do if pred(p) then return p end end
  end
  local function loc(p) return p and ("Screen " .. label(p.room) .. (p.hidden and (": " .. (D.HOW[p.how] or "hidden")) or "")) or "" end
  local wood = where(function(p) return p.cave == 0x10 end)
  add({ id = "wood", name = "Wooden sword", done = inv.sword >= 1, needs = {}, how = "The cave on the first screen. " .. loc(wood), room = wood and wood.room })
  for n = 1, 9 do
    local L = D.LEVEL_Q1[n]
    local p = where(function(x) return x.level == n end)
    local needs = quest == 0 and L and L.needs or (n == 9 and { "triforce8" } or {})
    local bossNeeds = quest == 0 and L and L.bossNeeds or {}
    local how = (quest == 0 and L and L.tips or "") .. (p and ("  " .. loc(p)) or "")
    local done = n <= 8 and inv.triforce & (1 << (n - 1)) ~= 0
    local m = missing(inv, needs)
    local mb = missing(inv, bossNeeds)
    add({ id = "l" .. n, name = "Level " .. n .. (quest == 0 and L and (": " .. L.name) or ""), done = done, needs = needs,
          blocked = m, warn = #mb > 0 and ("Bring " .. table.concat(mb, " and ") .. " for the boss") or "", how = (how:gsub("^%s+", "")), room = p and p.room, level = n })
  end
  local white = where(function(p) return p.cave == 0x12 end)
  add({ id = "white", name = "White sword", done = inv.sword >= 2, needs = { "hearts5" }, how = "Needs 5 heart containers. " .. loc(white), room = white and white.room })
  local magic = where(function(p) return p.cave == 0x13 end)
  add({ id = "magic", name = "Magical sword", done = inv.sword >= 3, needs = { "hearts12" }, how = "Needs 12 heart containers. " .. loc(magic), room = magic and magic.room })
  local letter = where(function(p) return p.cave == 0x18 end)
  add({ id = "letter", name = "Letter for the potion shops", done = inv.letter > 0, needs = {}, how = "An old man gives it. " .. loc(letter), room = letter and letter.room })
  add({ id = "ring", name = "Blue ring (halves damage)", done = inv.ring >= 1, needs = {}, how = "Sold for 250 rupees in a shop" .. (inv.rupees >= 250 and ": you can afford it now" or (" (you have " .. inv.rupees .. ")")), money = 250 })
  add({ id = "candle", name = "Blue candle", done = inv.candle >= 1, needs = {}, how = "Sold for 60 rupees: burns bushes and lights dark rooms", money = 60 })
  if quest == 0 then
    add({ id = "bracelet", name = "Power bracelet", done = inv.bracelet > 0, needs = {}, how = "Under an armos statue on screen " .. label(0x24) .. ": touch the marked one", room = 0x24 })
  end
  for _, g in ipairs(list) do
    g.blocked = g.blocked or missing(inv, g.needs)
    if g.money and inv.rupees < g.money and not g.done then g.blocked = { g.money .. " rupees" } end
    g.ready = not g.done and #g.blocked == 0
  end
  return list
end

local function questPage(ui, st, out)
  local list = goals(st)
  local open = ui.qOpen
  local rows = {}
  local ready, blocked, done = 0, 0, 0
  local first
  for _, pass in ipairs({ "ready", "blocked", "done" }) do
    for _, g in ipairs(list) do
      local state = g.done and "done" or (g.ready and "ready" or "blocked")
      if state == pass then
        if state == "ready" then ready = ready + 1; first = first or g elseif state == "blocked" then blocked = blocked + 1 else done = done + 1 end
        rows[#rows + 1] = {
          id = g.id, name = g.name, chip = state == "done" and "DONE" or (state == "ready" and "GO" or "LATER"),
          ready = state == "ready", blocked = state == "blocked", done = state == "done",
          why = state == "blocked" and ("Needs " .. table.concat(g.blocked, ", ")) or (g.warn ~= "" and g.warn or ""),
          hasWhy = (state == "blocked") or (g.warn ~= nil and g.warn ~= "" and state ~= "done"),
          open = open == g.id, closed = open ~= g.id, flip = open == g.id and "" or g.id, how = g.how or "", room = g.room or -1, hasRoom = g.room ~= nil,
        }
      end
    end
  end
  out.q = { rows = rows, summary = ready .. " to do now · " .. blocked .. " need something first · " .. done .. " done",
            next = first and first.name or "Everything you can reach is done", nextWhy = first and (first.warn ~= "" and first.warn or first.how) or "" }
end

-- ------------------------------------------------------------------ hints
local function hintsPage(ui, st, out)
  local inv, quest = st.inv, st.quest
  local open = {}
  for k in string.gmatch(ui.hOpen or "", "[^,]+") do open[k] = true end
  local groups = {}
  local function row(id, name, got, text)
    return { id = id, name = name, got = got and true or false, open = open[id] or false, text = text,
             tap = open[id] and "hide" or "show" }
  end
  -- dungeon key items: found by walking each level's rooms in the cartridge
  local items = {}
  for n = 1, 9 do
    local L = level(n, quest)
    for _, it in ipairs(levelItems(L)) do
      if D.KEY_ITEM[it.item] and it.item ~= 0x1A and it.item ~= 0x1B and it.item ~= 0x0E then
        local p
        for _, x in ipairs(places(quest).list) do if x.level == n then p = x end end
        local room = L.byId[it.room]
        local text = "Level " .. n .. (p and (" (entrance at screen " .. label(p.room) .. ")") or "") .. ", room " .. label(it.room) .. ". "
        if it.cellar then text = text .. "Take the stairs" .. (room and room.push and " under the push block" or "") .. " down to the cellar. "
        elseif it.trigger == 7 then text = text .. "It appears once every enemy in the room is beaten. "
        else text = text .. "It's in the room. " end
        local got = it.taken
        local r = row("i" .. it.item .. "_" .. n, D.ITEM[it.item], got, text); r.room = p and p.room or nil
        items[#items + 1] = r
      end
    end
  end
  groups[#groups + 1] = { title = "KEY ITEMS IN DUNGEONS", rows = items }
  local ow = {}
  for _, p in ipairs(places(quest).list) do
    local c = D.CAVE[p.cave]
    if p.item or (c and (c.kind == "sword" or c.kind == "heart" or c.kind == "item")) then
      local got = taken(p, inv)
      local text = "Screen " .. label(p.room) .. ". " .. (p.hidden and ((D.HOW[p.how] or "Hidden") .. ". ") or "Open cave. ") .. (c and c.note and (c.note .. ".") or "")
      if p.item == 0x1A then text = "Screen " .. label(p.room) .. ". On the coast: walk along the shore with the ladder, or sail with the raft." end
      local r = row("o" .. p.room, placeTitle(p), got, text); r.room = p.room
      ow[#ow + 1] = r
    end
  end
  groups[#groups + 1] = { title = "OVERWORLD ITEMS", rows = ow }
  local shops = {}
  for _, p in ipairs(places(quest).list) do
    local c = D.CAVE[p.cave]
    if c and c.kind == "shop" then
      local stock = {}
      for _, s in ipairs(caveContents(WORLD.attrs(), p.cave)) do stock[#stock + 1] = s.name .. " " .. s.price end
      local r = row("s" .. p.room, placeTitle(p) .. " " .. label(p.room), false,
        (p.hidden and ((D.HOW[p.how] or "Hidden") .. ". ") or "") .. table.concat(stock, " · ") .. (c.note and (". " .. c.note) or ""))
      r.room = p.room
      shops[#shops + 1] = r
    end
  end
  groups[#groups + 1] = { title = "SHOPS", rows = shops }
  for _, g in ipairs(groups) do
    for _, r in ipairs(g.rows) do
      local set = {}
      for k in pairs(open) do if k ~= r.id then set[#set + 1] = k end end
      if not r.open then set[#set + 1] = r.id end
      r.next = table.concat(set, ",")
    end
  end
  local rows = {}
  for _, g in ipairs(groups) do
    rows[#rows + 1] = { head = true, row = false, title = g.title, open = false, closed = false, openRoom = false, room = -1 }
    for _, r in ipairs(g.rows) do
      r.head, r.row, r.title, r.closed = false, true, "", not r.open
      r.room = r.room or -1
      r.openRoom = r.open and r.room >= 0
      rows[#rows + 1] = r
    end
  end
  out.h = { rows = rows }
end

-- Style flags the layout's classIf reads: a line's cls as cls_<name>, a marker's kind as k_<kind>.
local function decorate(v)
  if type(v) ~= "table" then return end
  if type(v.cls) == "string" and v.t then v["cls_" .. (v.cls ~= "" and v.cls or "plain")] = true end
  if type(v.kind) == "string" then v["k_" .. v.kind] = true end
  for _, x in pairs(v) do if type(x) == "table" then decorate(x) end end
end

-- ------------------------------------------------------------------ update
local lastOwRoom = 0x77
function update(ui)
  ui = ui or {}
  tick = tick + 1
  if not ROMX.load() then return { waiting = true, ready = false, waitText = "This pack reads The Legend of Zelda (USA)." } end
  local mode = u8(GAME_MODE)
  local slot = u8(SAVE_SLOT)
  local st = { mode = mode, level = u8(CUR_LEVEL), room = u8(ROOM), x = u8(LINK_X), y = u8(LINK_Y) }
  st.quest = slot <= 2 and (u8(QUESTS + slot) == 1 and 1 or 0) or 0
  st.uw = st.level ~= 0
  if not st.uw and mode >= 4 then lastOwRoom = st.room end
  st.lastOwRoom = lastOwRoom
  WORLD.reset(st.quest)
  WORLD.step(32, function(r) return u8(OW_FLAGS + r) & 0x80 ~= 0 end)
  local inGame = inGameMode(mode)
  if not inGame and ui.openEarly ~= "1" then
    return { waiting = true, ready = false, waitText = "Start or continue a game to open the companion." }
  end
  st.inv = readInv()
  local out = { waiting = false, ready = true, q2 = st.quest == 1 }
  out.top = {
    where = st.uw and ("LEVEL-" .. st.level .. "  " .. label(st.room)) or ("OVERWORLD  " .. label(st.room)),
    hearts = st.inv.containers .. "", rupees = st.inv.rupees .. "", keys = st.inv.mkey > 0 and "A" or (st.inv.keys .. ""),
    bombs = st.inv.bombs .. "", quest = st.quest == 1 and "2ND QUEST" or "",
  }
  local noting = note.text ~= "" and tick <= note.till
  out.top.note, out.top.hasNote, out.top.noNote, out.top.noteBad = noting and note.text or "", noting, not noting, note.bad
  hotbar(ui, st, out)
  local page = ui.page or "map"
  for _, p in ipairs({ "map", "compass", "items", "quest", "hints" }) do out["nav_" .. p] = page == p end
  local view = ui.mapView or (st.uw and "dungeon" or "world")
  out.viewWorld, out.viewDungeon = view == "world", view == "dungeon"
  if page == "map" then
    if view == "world" then worldPage(ui, st, out) else dungeonPage(ui, st, out) end
  elseif page == "compass" then compassPage(ui, st, out)
  elseif page == "items" then itemsPage(ui, st, out)
  elseif page == "quest" then questPage(ui, st, out)
  elseif page == "hints" then hintsPage(ui, st, out) end
  decorate(out)
  -- keep drawing the world map in the background so it's ready when MAP opens
  if page ~= "map" or view ~= "world" then WORLD.picture(tick % 2 + 1, true) end
  return out
end

-- ------------------------------------------------------------------ actions (memory-write, from taps)
actions = {}

-- Puts B slot `slot` on. Any in-game mode will do (caves, cellars and screen scrolls included): the game reads the
-- slot when it next draws the B box, and corrects a slot it doesn't accept.
local function equip(slot)
  if not inGameMode(u8(GAME_MODE)) then say("START A GAME FIRST", true) return false end
  for _, s in ipairs(bSlots(readInv())) do
    if s.slot == slot then
      if not s.name then say("YOU DON'T HAVE THAT YET", true) return false end
      if u8(SELECTED) == slot then say(s.short .. " IS ALREADY ON B") return true end
      local ok, why = mem.write8(SELECTED, slot)
      if not ok then say("COULDN'T EQUIP: " .. tostring(why):upper(), true) return false end
      say(s.short .. " IS ON B")
      return true
    end
  end
  return false
end

function actions.equip(slot)
  slot = tonumber(slot)
  if slot then equip(slot) end
end

-- The hotbar: put on whichever of its two items isn't on B now (an item that ran out says so).
function actions.hotSwap(s1, s2)
  s1, s2 = tonumber(s1), tonumber(s2)
  if not s1 or not s2 then return end
  local target = u8(SELECTED) == s1 and s2 or s1
  equip(target)
end

-- Tapping the highlighted map square (or dungeon room) again clears the highlight.
function actions.pickRoom(room, sel)
  if sel == true or sel == "true" then return { set = { mapRoom = "" } } end
  return { set = { mapRoom = tonumber(room) } }
end

function actions.pickDRoom(room, sel)
  if sel == true or sel == "true" then return { set = { dRoom = "" } } end
  return { set = { dRoom = tonumber(room) } }
end

-- A compass row's MAP button: the overworld screen (lvl 0), or the room in a level's map.
function actions.showRow(room, lvl)
  room, lvl = tonumber(room), tonumber(lvl) or 0
  if not room then return end
  if lvl > 0 then return { set = { lvl = lvl, dRoom = room, mapView = "dungeon" }, navigate = "map" } end
  return { set = { mapRoom = room, mapView = "world" }, navigate = "map" }
end

function actions.showRoom(room)
  return { set = { mapRoom = tonumber(room), mapView = "world" }, navigate = "map" }
end
