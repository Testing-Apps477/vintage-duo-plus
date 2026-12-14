-- Zelda II: The Adventure of Link (NES, USA) companion: a live map of Hyrule and of every palace drawn from the
-- cartridge, a compass to what your gear reaches, spells from the companion screen, the RetroAchievements set's
-- missable achievements tracked from game memory, and hints that stay hidden until asked for. See NOTES.md.
local R = pack.require("rom")
local D = pack.require("data")
local REACH = pack.require("reach")

-- ------------------------------------------------------------------ RAM
local A = {
  lives = 0x700, cont = 0x706, world = 0x707, loc = 0x748, spellCur = 0x749, mode = 0x736, pid = 0x76E,
  area = 0x561, owY = 0x73, owX = 0x74, magic = 0x773, life = 0x774, exp = 0x775, nextExp = 0x770,
  atk = 0x777, mag = 0x778, lif = 0x779, spells = 0x77B, mc = 0x783, hc = 0x784, items = 0x785,
  crystals = 0x78D, keys = 0x793, left = 0x794, tech = 0x796, slot = 0x772, continues = 0x79F,
  fairy = 0x13, linkY = 0x29, page = 0x3B, linkX = 0x4D, shield = 0x76F,
}
local FIRST_QUEST = { [0] = 0x742B, 0x745D, 0x748F }   -- per save slot: 0 = first quest
local PALACE_OF_PID = { [8] = 1, [10] = 2, [18] = 3, [20] = 4, [22] = 5, [24] = 6, [12] = 7 }
local TERRAIN = { [0] = "TOWN", "CAVE", "PALACE", "BRIDGE", "DESERT", "GRASS", "FOREST", "SWAMP", "GRAVEYARD", "ROAD",
                  "LAVA", "MOUNTAIN", "SEA", "SHALLOWS", "BOULDER", "RIVER DEVIL" }

local tick = 0
local NOTE_TICKS = 12   -- 3 seconds at tickHz 4
local note = { text = "", bad = false, till = 0 }
local function say(text, bad) note.text, note.bad, note.till = text, bad or false, tick + NOTE_TICKS end

local function u8(a) return mem.u8(a) end
local function pct(v) return string.format("%.3f%%", v) end
local function plural(n, one, many) return n == 1 and ("1 " .. one) or (n .. " " .. (many or one .. "s")) end
local function bit(addr, b) return (u8(addr) >> b) & 1 == 1 end

-- ------------------------------------------------------------------ state
local function readState()
  local st = {}
  st.pid, st.area, st.mode = u8(A.pid), u8(A.area), u8(A.mode)
  st.inGame = st.pid ~= 0
  local cont = u8(A.cont)
  st.ci = cont == 0 and 1 or (cont == 2 and 3 or 2)
  st.ow = (st.mode >= 1 and st.mode <= 5) or st.mode == 0x10
  st.row, st.col = u8(A.owY) - 30, u8(A.owX)
  st.loc = u8(A.loc)
  st.lives, st.mcount, st.hcount = u8(A.lives), u8(A.mc), u8(A.hc)
  st.magic, st.life = u8(A.magic), u8(A.life)
  st.exp = u8(A.exp) * 256 + u8(A.exp + 1)
  st.next = u8(A.nextExp) * 256 + u8(A.nextExp + 1)
  st.atk, st.mag, st.lif = u8(A.atk), u8(A.mag), u8(A.lif)
  st.spell = {}
  for s = 0, 7 do st.spell[s] = u8(A.spells + s) ~= 0 end
  local it = mem.read(A.items, 8)
  local function has(k) return it:byte(k) ~= 0 end
  st.g = {
    candle = has(1), glove = has(2), raft = has(3), boots = has(4), flute = has(5), cross = has(6), hammer = has(7),
    magickey = has(8),
    trophy = bit(0x798, 4), mirror = bit(0x799, 0), note = bit(0x79A, 3), medicine = bit(0x79A, 6),
    water = bit(0x79B, 0), child = bit(0x79C, 5), down = bit(A.tech, 4), up = bit(A.tech, 2),
  }
  st.g.jump, st.g.fairy, st.g.reflect, st.g.thunder = st.spell[1], st.spell[3], st.spell[5], st.spell[7]
  st.crystal = {}
  st.placed = 0
  for n = 1, 6 do st.crystal[n] = u8(A.crystals + n - 1) ~= 0; if st.crystal[n] then st.placed = st.placed + 1 end end
  st.g.crystals = st.placed >= 6
  st.keys, st.continues = u8(A.keys), u8(A.continues)
  local slot = u8(A.slot)
  st.firstQuest = FIRST_QUEST[slot] == nil or u8(FIRST_QUEST[slot]) == 0
  st.palace = PALACE_OF_PID[st.pid]
  return st
end

-- Gear tests: one name, or the "x or y" names the data uses.
local function have(st, need)
  local g = st.g
  if need == "jumpOrFairy" then return g.jump or g.fairy end
  if need == "fairyOrNote" then return g.fairy or g.note end
  if need == "thrust" then return g.down or g.up end
  return g[need] and true or false
end
local function missingOf(st, needs)
  local out = {}
  for _, n in ipairs(needs or {}) do if not have(st, n) then out[#out + 1] = D.NEED_TEXT[n] or n end end
  return out
end

-- ------------------------------------------------------------------ places
local LOCS = {}   -- continent -> ROM location table
local PLACE, PLACES = {}, {}
local function pkey(c, i) return c .. ":" .. i end

local hiddenSeen = { flute = false, hammer = false }
local function revealed(st, h)
  if hiddenSeen[h] then return true end
  local H = D.HIDDEN[h]
  if st.ci == 3 and st.inGame then
    local ok, y = pcall(mem.u8, 0x6A00 + H.i)    -- the game's working copy of the location table's Y column
    if ok and y ~= 0 then hiddenSeen[h] = true return true end
  end
  if h == "flute" and (st.crystal[6] or st.pid == 24) then hiddenSeen[h] = true end
  if h == "hammer" and (st.spell[6] or st.g.magickey) then hiddenSeen[h] = true end
  return hiddenSeen[h]
end

local function buildPlaces()
  for ci = 1, 3 do LOCS[ci] = R.locations(ci) end
  for _, p in ipairs(D.PLACES) do
    local L = LOCS[p.c][p.i]
    local q = setmetatable({ key = pkey(p.c, p.i), row = L.row, col = L.col, area = L.map }, { __index = p })
    if p.hidden then q.row, q.col = D.HIDDEN[p.hidden].row, D.HIDDEN[p.hidden].col end
    if p.item then
      local bk, sv, bits = R.sideOf(p.c, q.col)
      local mp = p.map or L.map
      local page = p.page
      if not page then
        local s = R.sideview(bk, sv, mp)
        for _, x in ipairs(s and s.items or {}) do if x.id == p.item then page = x.page break end end
      end
      if page then q.bitAddr, q.bitN = R.presence(bits, mp, page) end
    end
    PLACES[#PLACES + 1] = q
    PLACE[q.key] = q
  end
end

-- Quest items you're carrying (or have handed over) count as taken even where the bit isn't known.
local QUEST_FLAG = { [0x14] = "trophy", [0x15] = "medicine", [0x13] = "child", [0x06] = "hammer" }
local curState
local function taken(p)
  local f = QUEST_FLAG[p.item]
  if f and curState and curState.g[f] then return true end
  if not p.bitAddr then return false end
  return not bit(p.bitAddr, p.bitN)
end

-- How far along the game each piece of gear usually comes: picks the likelier of two ways in.
local GEAR_COST = { jump = 1, note = 1, fairy = 3, raft = 4, hammer = 4, boots = 5, flute = 6, crystals = 9 }

-- The smallest set of gear still missing to reach a place (nil = reachable now).
local function reachMissing(st, p)
  local sets = REACH[p.c] and REACH[p.c][p.i]
  local best, bestCost
  for _, s in ipairs(sets or {}) do
    local miss, cost = {}, 0
    for _, n in ipairs(s) do if not have(st, n) then miss[#miss + 1] = n; cost = cost + (GEAR_COST[n] or 2) end end
    if not best or cost < bestCost then best, bestCost = miss, cost end
  end
  best = best or { "?" }
  for _, n in ipairs(p.need or {}) do if not have(st, n) then best[#best + 1] = n end end
  if p.palace == 7 and not st.g.crystals then best[#best + 1] = "crystals" end
  if p.hidden and not revealed(st, p.hidden) and not have(st, p.hidden) then best[#best + 1] = p.hidden end
  if #best == 0 then return nil end
  local seen, out = {}, {}
  for _, n in ipairs(best) do
    local t = n == "?" and "a way there" or (D.NEED_TEXT[n] or n)
    if not seen[t] then seen[t] = true; out[#out + 1] = t end
  end
  return out
end

local function direction(fr, fc, tr, tc)
  local dr, dc = tr - fr, tc - fc
  local parts = {}
  if dr < 0 then parts[#parts + 1] = (-dr) .. "N" elseif dr > 0 then parts[#parts + 1] = dr .. "S" end
  if dc > 0 then parts[#parts + 1] = dc .. "E" elseif dc < 0 then parts[#parts + 1] = (-dc) .. "W" end
  return #parts == 0 and "HERE" or table.concat(parts, " "), math.abs(dr) + math.abs(dc)
end

local lastOw = { ci = 1, row = 22, col = 23 }
local CONT_SHORT = { "WEST", "DEATH MT", "EAST" }
local function fromYou(st, p)
  if lastOw.ci ~= p.c then return "ON " .. (p.c == 2 and (p.col >= 32 and "MAZE IS." or "DEATH MT") or CONT_SHORT[p.c]), 999 end
  local dir, n = direction(lastOw.row, lastOw.col, p.row, p.col)
  if n == 0 then return "YOU ARE HERE", 0 end
  return n .. " SQ · " .. dir, n
end

local KIND_NOTE = { oneup = "An extra life", heart = "One more life bar", magic = "One more magic bar", bag = "EXP" }
local KIND_TEXT = { town = "T", cave = "C", heart = "+", magic = "M", bag = "P", oneup = "1", quest = "!", portal = ">" }

local function placeTitle(p)
  if p.kind == "palace" then return p.palace .. " · " .. p.name end
  return p.name
end

-- ------------------------------------------------------------------ palaces
local function palaceItems(n)
  local P = R.palace(n)
  local out = {}
  for _, room in ipairs(P.rooms) do
    for _, it in ipairs(room.items) do
      if it.id ~= 0x10 and it.id ~= 0x11 and D.ITEM[it.id] then
        local a, b = R.presence(P.group.bits, room.map, it.page)
        out[#out + 1] = { room = room.map, id = it.id, page = it.page, x = it.x, y = it.y, addr = a, bitn = b, present = bit(a, b) }
      end
    end
  end
  return out
end

local function countBits(list, filter)
  local left, total = 0, 0
  for _, e in ipairs(list) do
    if not filter or filter(e) then
      total = total + 1
      if bit(e[1], e[2]) then left = left + 1 end
    end
  end
  return left, total
end
local function palaceOfBit(e)
  local base, mp = R.fromPresence(e[1], e[2])
  local g = base == 0x680 and "P125" or base == 0x6A0 and "P346" or base == 0x6C0 and "GP" or nil
  return g and R.palaceOf(g, mp) or nil
end
local bitPalace = {}
local function palOf(e)
  local k = e[1] * 8 + e[2]
  if bitPalace[k] == nil then bitPalace[k] = palaceOfBit(e) or false end
  return bitPalace[k] or nil
end

-- Is palace n's own item (the Candle, the Cross...) still where it lies?
local function palaceItemThere(n, id)
  for _, it in ipairs(palaceItems(n)) do if it.id == id then return it.present end end
  return false
end

local function bossBeaten(st, n)
  if n <= 6 and st.crystal[n] then return true end
  for _, b in ipairs(D.BOSSES) do
    if b.palace == n and b.bit and b.name ~= "Dark Link" then return not bit(b.bit[1], b.bit[2]) end
  end
  return false
end

-- ------------------------------------------------------------------ session watch: boss fights, bridges, 1-ups
local watch = { earned = {}, spoiled = {}, hurt = {}, room = nil, life = 0, prevBits = {} }
local function watchTick(st)
  local roomKey = st.inGame and not st.ow and (st.pid .. ":" .. st.area) or nil
  if roomKey ~= watch.room then
    watch.room = roomKey
    watch.hurtNow, watch.spoilNow = false, false
  end
  if roomKey then
    if st.life < watch.life then watch.hurtNow = true end
    if u8(A.fairy) == 8 or u8(A.linkY) > 179 then watch.spoilNow = true end
  end
  watch.life = st.life
  local function edge(addr, b)
    local k = addr * 8 + b
    local now = bit(addr, b)
    local was = watch.prevBits[k]
    watch.prevBits[k] = now
    return was == true and now == false
  end
  for id, br in pairs(D.BRIDGES) do
    local gone = edge(br.bit[1], br.bit[2])
    if gone and st.pid == br.id and st.area == br.room then
      if watch.spoilNow then watch.spoiled[id] = true else watch.earned[id] = true end
    end
  end
  for _, b in ipairs(D.BOSSES) do
    local id = "boss" .. b.room .. "_" .. b.palace
    local inRoom = st.pid == b.id and st.area == b.room
    if inRoom then watch.hurt[id] = watch.hurtNow end
    if b.bit then
      if edge(b.bit[1], b.bit[2]) and inRoom and not watch.hurtNow then watch.earned[id] = true end
    end
  end
  for _, e in ipairs(D.UPS) do
    if edge(e[1], e[2]) and u8(A.shield) & 1 == 1 then watch.earned.snazzy = true end
  end
  -- Dark Link: the game moves on to the ending
  if watch.lastPid == 12 and st.pid == 14 and watch.lastArea == 54 and not watch.hurtNow then watch.earned["boss54_7"] = true end
  watch.lastPid, watch.lastArea = st.pid, st.area
end

-- ------------------------------------------------------------------ MISSABLE
local STATUS_TEXT = { open = "OPEN", risk = "AT RISK", lost = "LOST", earned = "EARNED", past = "PAST", done = "DONE" }

local function achRows(st)
  local rows = {}
  local inPal = st.palace
  local function collect(list, what)
    local left, total = countBits(list)
    local lostN, hereN = 0, 0
    for _, e in ipairs(list) do
      if bit(e[1], e[2]) then
        local n = palOf(e)
        if n and n <= 6 and st.crystal[n] then lostN = lostN + 1 end
        if n and n == inPal and not st.wasOw then hereN = hereN + 1 end
      end
    end
    local r = { count = (total - left) .. "/" .. total }
    if left == 0 then r.status, r.note = "done", "All " .. total .. " collected"
    elseif lostN > 0 then r.status, r.note = "lost", plural(lostN, what) .. " sealed in a palace with its crystal placed"
    elseif hereN > 0 and inPal and inPal <= 6 then r.status, r.note = "risk", plural(hereN, what) .. " left in this palace: take " .. (hereN == 1 and "it" or "them") .. " before the statue"
    else r.status, r.note = "open", plural(left, what) .. " still out there" end
    return r
  end
  for _, a in ipairs(D.ACH) do
    local r = { id = a.id, title = a.title, typed = a.typed, what = a.what, hint = a.hint, pts = a.pts }
    local s
    if a.id == "keys" then s = collect(D.KEYS, "key")
    elseif a.id == "bags" then s = collect(D.BAGS, "P-bag")
    elseif a.id == "ups" then s = collect(D.UPS, "1-up")
    elseif a.id == "snazzy" then
      local left = countBits(D.UPS)
      if watch.earned.snazzy then s = { status = "earned", note = "You took a 1-up with Shield on" }
      elseif left == 0 then s = { status = "lost", note = "Every 1-up is taken" }
      elseif not st.spell[0] then s = { status = "open", note = "Needs Shield (Rauru), which loses Work Harder · " .. plural(left, "1-up") .. " left" }
      else s = { status = "open", note = "Cast Shield, then touch a 1-up · " .. plural(left, "1-up") .. " left" } end
    elseif D.BRIDGES[a.id] then
      local br = D.BRIDGES[a.id]
      local here = st.pid == br.id and st.area == br.room
      if watch.earned[a.id] then s = { status = "earned", note = "Taken cleanly this session" }
      elseif not bit(br.bit[1], br.bit[2]) then s = { status = "past", note = watch.spoiled[a.id] and "Taken after a fall or Fairy: it didn't count" or "Already taken: memory can't tell if it counted" }
      elseif st.crystal[br.palace] then s = { status = "lost", note = "Its palace is sealed" }
      elseif here then s = { status = "risk", note = watch.spoilNow and "Fell or used Fairy: leave the room and come back" or "On the bridge: keep running, no Fairy" }
      else s = { status = "open", note = "The bag is still on the bridge" } end
      r.palace, r.room = br.palace, br.room
    elseif a.id == "noevil" then
      if not st.firstQuest then s = { status = "lost", note = "First quest only" }
      elseif st.g.candle or st.g.cross then s = { status = "lost", note = "You took the " .. (st.g.candle and "Candle" or "Cross") }
      elseif st.pid == 12 then s = { status = "earned", note = "In the Great Palace without either" }
      elseif st.pid == 8 and palaceItemThere(1, 0) then s = { status = "risk", note = "The Candle is in this palace (room 8): leave it" }
      elseif st.pid == 24 and palaceItemThere(6, 5) then s = { status = "risk", note = "The Cross is in this palace (room 44): leave it" }
      else s = { status = "open", note = "No Candle, no Cross so far" } end
    elseif a.id == "frog" then
      if not st.firstQuest then s = { status = "lost", note = "First quest only" }
      elseif st.placed == 0 then
        local stat = st.palace and st.palace < 6 and R.PALACE[st.palace] and st.area == D.PALACES[st.palace].bossRoom
        s = stat and { status = "risk", note = "Don't touch this statue: Three-Eye Rock's crystal goes first" } or { status = "open", note = "No crystal placed yet" }
      elseif st.crystal[6] and st.placed == 1 then s = { status = "earned", note = "Three-Eye Rock's crystal went first" }
      elseif st.crystal[6] then s = { status = "past", note = "Memory can't tell which crystal went first" }
      else s = { status = "lost", note = "Another palace was sealed first" } end
    elseif a.id == "harder" then
      local learned = {}
      for _, k in ipairs({ 0, 2, 4, 6 }) do if st.spell[k] then learned[#learned + 1] = D.SPELLS[k + 1].name end end
      s = #learned > 0 and { status = "lost", note = "You learned " .. table.concat(learned, ", ") } or { status = "open", note = "None of Shield, Life, Fire, Spell learned" }
    elseif a.id == "master" then
      if st.continues > 0 then s = { status = "lost", note = "You continued after a game over" }
      elseif st.lives <= 1 then s = { status = "risk", note = "Last life: a game over ends it" }
      else s = { status = "open", note = "No continues so far" } end
    elseif a.id == "thrust" then
      local beaten = false
      for _, rb in ipairs(D.REBONACKS) do if not bit(rb[3], rb[4]) then beaten = true end end
      if beaten and not st.g.down then s = { status = "earned", note = "A Rebonack fell before Down Thrust" }
      elseif beaten then s = { status = "past", note = "Memory can't tell which came first" }
      elseif st.g.down then s = { status = "lost", note = "Down Thrust learned with every Rebonack still up" }
      else s = { status = "open", note = "Down Thrust not learned yet" } end
    elseif a.boss then
      local b = a.boss
      local id = a.id
      local here = st.pid == b.id and st.area == b.room
      local beaten = b.bit and not bit(b.bit[1], b.bit[2]) or (b.name == "Dark Link" and st.pid == 14)
      if watch.earned[id] then s = { status = "earned", note = "Beaten without a scratch" }
      elseif beaten then s = { status = "past", note = "Beaten: memory can't tell if you were hit" }
      elseif here then s = watch.hurt[id] and { status = "risk", note = "Hit: leave the room and come back to restart" } or { status = "risk", note = "No hits so far" }
      elseif b.palace <= 6 and st.crystal[b.palace] then s = { status = "past", note = "Beaten" }
      else s = { status = "open", note = "Not fought yet" } end
      r.palace, r.room = b.palace, b.room
    end
    s = s or { status = "open", note = "" }
    r.status, r.note, r.count = s.status, s.note, s.count or ""
    r.chip = STATUS_TEXT[s.status]
    r["st_" .. s.status] = true
    rows[#rows + 1] = r
  end
  return rows
end

-- The red STOP warning: what you'd lose by the next step.
local function stopWarning(st)
  local n = st.palace
  if not n or st.ow then return nil end
  local P = D.PALACES[n]
  if n <= 6 and st.area == P.bossRoom and not st.crystal[n] then
    local still = {}
    local k, b, u = 0, 0, 0
    for _, e in ipairs(D.KEYS) do if bit(e[1], e[2]) and palOf(e) == n then k = k + 1 end end
    for _, e in ipairs(D.BAGS) do if bit(e[1], e[2]) and palOf(e) == n then b = b + 1 end end
    for _, e in ipairs(D.UPS) do if bit(e[1], e[2]) and palOf(e) == n then u = u + 1 end end
    if k > 0 then still[#still + 1] = plural(k, "key") end
    if b > 0 then still[#still + 1] = plural(b, "P-bag") end
    if u > 0 then still[#still + 1] = plural(u, "1-up") end
    local frog = st.firstQuest and st.placed == 0 and n ~= 6
    if #still > 0 or frog then
      local lines = {}
      if #still > 0 then lines[#lines + 1] = "Still inside: " .. table.concat(still, ", ") .. "." end
      if frog then lines[#lines + 1] = "Ate Your Frog wants Three-Eye Rock's crystal first." end
      return { title = "Placing the crystal seals " .. P.name .. " for good.", text = table.concat(lines, " "), palace = n }
    end
  end
  if st.firstQuest and n == 1 and st.area == 8 and not st.g.candle and not st.g.cross and palaceItemThere(1, 0) then
    return { title = "Leave the Candle for Fear No Evil.", text = "Taking it loses the achievement.", palace = 1 }
  end
  if st.firstQuest and n == 6 and st.area == 44 and not st.g.cross and not st.g.candle and palaceItemThere(6, 5) then
    return { title = "Leave the Cross for Fear No Evil.", text = "Taking it loses the achievement.", palace = 6 }
  end
  return nil
end

local function missablePage(ui, st, out)
  local rows = achRows(st)
  local open = ui.aOpen or ""
  local list = {}
  local counts = { open = 0, risk = 0, lost = 0 }
  local function add(head, filter)
    list[#list + 1] = { head = true, row = false, title = head }
    for _, r in ipairs(rows) do
      if filter(r) then
        r.head, r.row = false, true
        r.open = open == r.id
        r.closed = not r.open
        r.flip = r.open and "" or r.id
        r.hasMap = r.palace ~= nil
        r.openMap = r.open and r.hasMap
        r.mapP, r.mapR = r.palace or 0, r.room or 0
        counts[r.status] = (counts[r.status] or 0) + 1
        list[#list + 1] = r
      end
    end
  end
  add("MARKED MISSABLE IN THE SET", function(r) return r.typed end)
  add("ALSO ONE CHANCE ONLY", function(r) return not r.typed and not r.id:match("^boss") end)
  add("BOSSES WITHOUT A HIT", function(r) return r.id:match("^boss") ~= nil end)
  local w = stopWarning(st)
  out.m = {
    rows = list, warn = w ~= nil, calm = w == nil,
    warnTitle = w and w.title or "", warnText = w and w.text or "",
    summary = counts.open .. " OPEN  ·  " .. counts.risk .. " AT RISK  ·  " .. counts.lost .. " LOST",
  }
end

-- ------------------------------------------------------------------ MAP · WORLD
local function overFor(st, ci)
  if ci ~= 3 then return nil end
  local o = { key = "" }
  if revealed(st, "flute") then o[72 * 64 + 45] = 2; o.key = o.key .. "f" end
  if revealed(st, "hammer") then o[51 * 64 + 61] = 0; o.key = o.key .. "h" end
  return o.key ~= "" and o or nil
end

local function placeLines(st, p)
  local lines = {}
  if p.note then lines[#lines + 1] = { t = p.note, cls = "" } end
  if p.hidden and not revealed(st, p.hidden) then
    lines[#lines + 1] = { t = "Still hidden: " .. (p.hidden == "flute" and "play the Flute two squares north of here" or "use the Hammer on this forest square"), cls = "secret" }
  end
  if p.kind == "palace" then
    local P = D.PALACES[p.palace]
    if P.item then lines[#lines + 1] = { t = P.item .. " inside", cls = "item" } end
    lines[#lines + 1] = { t = "Boss: " .. P.boss .. (#P.bossNeeds > 0 and (" (bring " .. table.concat(missingOf(st, P.bossNeeds), ", ") .. ")") or ""), cls = "boss" }
    if p.palace <= 6 and st.crystal[p.palace] then lines[#lines + 1] = { t = "Crystal placed: sealed", cls = "dim" } end
    local inside = missingOf(st, P.inside)
    if #inside > 0 then lines[#lines + 1] = { t = "Inside you'll need " .. table.concat(inside, ", "), cls = "secret" } end
  elseif p.town then
    for _, T in ipairs(D.TOWNS) do
      if T.id == p.town and T.spell then
        local S = D.SPELLS[T.spell + 1]
        local got = st.spell[T.spell]
        lines[#lines + 1] = { t = S.name .. " spell" .. (got and ": learned" or (": " .. T.mc .. " magic containers" .. (T.want and (", " .. D.NEED_TEXT[T.want] or T.want) or ""))), cls = got and "dim" or "item" }
        if T.tech then lines[#lines + 1] = { t = (T.tech == "down" and "Down Thrust" or "Up Thrust") .. (st.g[T.tech] and ": learned" or ": needs Jump or Fairy to reach"), cls = st.g[T.tech] and "dim" or "item" } end
      end
    end
  elseif p.kind == "cave" or p.kind == "portal" then
    local other = p.pair and PLACE[pkey(p.c, p.pair)] or (p.to and PLACE[pkey(p.to[1], p.to[2])])
    if other and other.c == p.c then
      local dir = direction(p.row, p.col, other.row, other.col)
      lines[#lines + 1] = { t = "Comes out " .. dir .. " from here", cls = "" }
    elseif other then
      lines[#lines + 1] = { t = "Comes out on " .. (other.c == 1 and "West Hyrule" or other.c == 2 and (other.col >= 32 and "Maze Island" or "Death Mountain") or "East Hyrule"), cls = "" }
    elseif p.group then lines[#lines + 1] = { t = "One cave with four mouths", cls = "" } end
  end
  if p.item then
    lines[#lines + 1] = taken(p) and { t = (D.ITEM[p.item] or "Item") .. ": taken", cls = "dim" } or { t = D.ITEM[p.item] or "Item", cls = "item" }
  end
  local miss = reachMissing(st, p)
  if miss then lines[#lines + 1] = { t = "To get there: " .. table.concat(miss, ", "), cls = "secret" } end
  return lines
end

local function worldPage(ui, st, out)
  local ci = tonumber(ui.cont) or st.mapCi
  if ci < 1 or ci > 3 then ci = 1 end
  local w = { ci = ci }
  out.c1, out.c2, out.c3 = ci == 1, ci == 2, ci == 3
  local over = overFor(st, ci)
  local pic = R.worldPicture(ci, over)
  w.pic, w.hasPic = pic or "", pic ~= nil
  w.loading, w.loadText = pic == nil, "Drawing the map from your cartridge..."
  local picked = ui.mapPick ~= "" and PLACE[ui.mapPick] or nil
  if picked and picked.c ~= ci then picked = nil end
  local marks = {}
  local MW, MH = 64, R.ROWS
  for _, p in ipairs(PLACES) do
    if p.c == ci and not (p.item and taken(p)) then
      local hid = p.hidden and not revealed(st, p.hidden)
      local r, c = p.row, p.col
      if hid then r, c = D.HIDDEN[p.hidden].spot[1], D.HIDDEN[p.hidden].spot[2] end
      if r >= 0 and r < MH then
        local small = p.kind == "cave" or p.kind == "portal"
        local done = p.kind == "palace" and p.palace <= 6 and st.crystal[p.palace]
        marks[#marks + 1] = {
          l = pct((c + 0.5) * 100 / MW - (small and 1.47 or 2.21)), t = pct((r + 0.5) * 100 / MH - (small and 1.25 or 1.875)),
          key = p.key, text = p.kind == "palace" and tostring(p.palace) or (hid and "?" or KIND_TEXT[p.kind] or "o"),
          kind = p.kind, hid = hid or false, done = done or false, small = small, sel = picked == p,
        }
      end
    end
  end
  w.marks = marks
  w.link = st.ow and st.ci == ci
  w.linkL, w.linkT = pct((st.col + 0.5) * 100 / MW - 1.1), pct((st.row + 0.5) * 100 / MH - 0.94)
  -- the card: the picked place, else the place under Link, else the square Link is on
  local p = picked
  if not p then
    for _, q in ipairs(PLACES) do if q.c == lastOw.ci and q.row == lastOw.row and q.col == lastOw.col then p = q break end end
  end
  w.target = picked ~= nil
  w.blink = tick % 2 == 0
  local tr, tc
  if p then
    tr, tc = p.row, p.col
    if p.hidden and not revealed(st, p.hidden) then tr, tc = D.HIDDEN[p.hidden].spot[1], D.HIDDEN[p.hidden].spot[2] end
    w.tgtL, w.tgtT = pct((tc + 0.5) * 100 / MW - 3.68), pct((tr + 0.5) * 100 / MH - 3.125)
    w.cardTitle = placeTitle(p)
    if p.item and taken(p) then w.cardTitle = "Nothing left here" end
    w.cardSub = fromYou(st, p)
    w.cardLines = placeLines(st, p)
    w.picLabel = picked and "PINNED" or "YOU ARE HERE"
  else
    tr, tc = lastOw.row, lastOw.col
    w.cardTitle = lastOw.ci == ci and ((TERRAIN[R.terrain(ci)[tr * 64 + tc] or 5] or ""):sub(1, 1) .. (TERRAIN[R.terrain(ci)[tr * 64 + tc] or 5] or ""):sub(2):lower()) or "Tap a marker"
    w.cardSub = lastOw.ci == ci and "YOU ARE HERE" or ""
    w.cardLines = { { t = lastOw.ci == ci and "Nothing special on this square. Tap a marker to see what's there." or "Tap a marker to see what's there, and how to get there.", cls = "dim" } }
    w.picLabel = lastOw.ci == ci and "YOU ARE HERE" or ""
    if lastOw.ci ~= ci then tr, tc = 37, 32 end
  end
  w.picked = picked ~= nil
  local area, r0, c0 = R.areaPicture(ci, over, tr, tc, 8, 5)
  w.area, w.hasArea = area or "", area ~= nil
  w.ringL, w.ringT = pct((tc - c0 + 0.5) * 100 / 8 - 9), pct((tr - r0 + 0.5) * 100 / 5 - 14.4)
  w.ring = p ~= nil
  w.youOn = st.ow and st.ci == ci and st.row >= r0 and st.row < r0 + 5 and st.col >= c0 and st.col < c0 + 8
  w.youL, w.youT = pct((st.col - c0 + 0.5) * 100 / 8 - 3.5), pct((st.row - r0 + 0.5) * 100 / 5 - 5.6)
  out.w = w
end

-- ------------------------------------------------------------------ MAP · PALACE
local function roomTag(st, n, room, its, P)
  local tag = ""
  local cls = {}
  local D7 = D.PALACES[n]
  if room.map == D7.bossRoom or room.map == D7.darkRoom then tag = tag .. "B"; cls.boss = true end
  for _, it in ipairs(its) do
    if it.present then
      if it.id == 8 then tag = tag .. "K"; cls.key = true
      elseif it.id >= 0x0A and it.id <= 0x0D then tag = tag .. "P"; cls.bag = true
      elseif it.id == 0x12 then tag = tag .. "1"; cls.up = true
      elseif it.id <= 7 or it.id == 0x0E or it.id == 0x0F then tag = tag .. "!"; cls.item = true end
    end
  end
  if room.map == P.start and tag == "" then tag = "IN" end
  local needs = D.ROOM_NEEDS[n] and D.ROOM_NEEDS[n][room.map]
  if needs and #missingOf(st, needs) > 0 then cls.need = true end
  return tag:sub(1, 3), cls
end

local function palacePage(ui, st, out)
  local n = tonumber(ui.pal) or st.palace or 1
  if n < 1 or n > 7 then n = 1 end
  local P = R.palace(n)
  local PD = D.PALACES[n]
  local d = { n = n, title = n .. " · " .. PD.name }
  local picks = {}
  for i = 1, 7 do picks[i] = { n = i, text = tostring(i), sel = i == n, done = i <= 6 and st.crystal[i], here = st.palace == i } end
  d.picks = picks
  local items = palaceItems(n)
  local byRoom = {}
  local k, b, u = 0, 0, 0
  for _, it in ipairs(items) do
    byRoom[it.room] = byRoom[it.room] or {}
    table.insert(byRoom[it.room], it)
    if it.present then
      if it.id == 8 then k = k + 1 elseif it.id >= 0x0A and it.id <= 0x0D then b = b + 1 elseif it.id == 0x12 then u = u + 1 end
    end
  end
  d.count = "KEYS LEFT " .. k .. "  ·  P-BAGS " .. b .. "  ·  1-UPS " .. u .. "  ·  " .. #P.rooms .. " ROOMS"
  local BW, BH = 240, 84
  local cw = math.min(BW / P.w, 2 * BH / P.h)
  local ch = cw / 2
  local ox, oy = (BW - cw * P.w) / 2, (BH - ch * P.h) / 2
  local sel = tonumber(ui.pRoom)
  local here = st.palace == n and not st.ow and st.area or -1
  local rooms, links = {}, {}
  for _, room in ipairs(P.rooms) do
    local x0, y0 = ox + room.x * cw, oy + room.y * ch
    local tag, cls = roomTag(st, n, room, byRoom[room.map] or {}, P)
    rooms[#rooms + 1] = {
      id = room.map, tag = tag, l = pct((x0 + cw * 0.08) * 100 / BW), t = pct((y0 + ch * 0.12) * 100 / BH),
      w = pct(cw * 0.84 * 100 / BW), h = pct(ch * 0.76 * 100 / BH),
      here = room.map == here, sel = room.map == sel, key = cls.key or false, bag = cls.bag or false, up = cls.up or false,
      item = cls.item or false, boss = cls.boss or false, need = cls.need or false,
    }
  end
  for _, lk in ipairs(P.links) do
    local a, t, dir = P.byMap[lk[1]], P.byMap[lk[2]], lk[3]
    if a and t then
      if (dir == 4 and t.x == a.x + 1 and t.y == a.y) then
        local x0, y0 = ox + a.x * cw + cw * 0.92, oy + a.y * ch + ch * 0.42
        links[#links + 1] = { l = pct(x0 * 100 / BW), t = pct(y0 * 100 / BH), w = pct(cw * 0.16 * 100 / BW), h = pct(ch * 0.16 * 100 / BH), kind = "door" }
      elseif dir == 2 and t.y == a.y + 1 and t.x == a.x then
        local x0, y0 = ox + a.x * cw + cw * 0.47, oy + a.y * ch + ch * 0.88
        links[#links + 1] = { l = pct(x0 * 100 / BW), t = pct(y0 * 100 / BH), w = pct(cw * 0.06 * 100 / BW), h = pct(ch * 0.24 * 100 / BH), kind = "lift" }
      end
    end
  end
  d.rooms, d.links = rooms, links
  -- the card and the room strip: the picked room, else Link's, else the entrance
  local r = (sel and P.byMap[sel]) or (here >= 0 and P.byMap[here]) or P.byMap[P.start]
  local lines = {}
  if r.map == P.start then lines[#lines + 1] = { t = "Entrance", cls = "" } end
  if r.map == PD.bossRoom then
    lines[#lines + 1] = { t = "Boss: " .. PD.boss .. (n <= 6 and " · the crystal statue is here" or ""), cls = "boss" }
    local bn = missingOf(st, PD.bossNeeds)
    if #bn > 0 then lines[#lines + 1] = { t = PD.boss .. " needs " .. table.concat(bn, ", "), cls = "secret" } end
  end
  if r.map == PD.darkRoom then lines[#lines + 1] = { t = "Dark Link: crouch in the left corner and stab", cls = "boss" } end
  for _, it in ipairs(byRoom[r.map] or {}) do
    local name = D.ITEM[it.id] or "Item"
    lines[#lines + 1] = it.present and { t = name .. " (screen " .. (it.page + 1) .. " of " .. r.pages .. ")", cls = "item" } or { t = name .. ": taken", cls = "dim" }
  end
  local needs = D.ROOM_NEEDS[n] and D.ROOM_NEEDS[n][r.map]
  if needs then
    local m = missingOf(st, needs)
    lines[#lines + 1] = { t = "! Needs " .. table.concat((function() local t = {} for _, x in ipairs(needs) do t[#t + 1] = D.NEED_TEXT[x] or x end return t end)(), " + ") .. (#m == 0 and " (you have it)" or ""), cls = #m == 0 and "ok" or "secret" }
  end
  if D.ROOM_NOTES[n] and D.ROOM_NOTES[n][r.map] then lines[#lines + 1] = { t = D.ROOM_NOTES[n][r.map], cls = "secret" } end
  local DIRN = { "Left", "Down", "Up", "Right" }
  for i = 1, 4 do
    local c = r.c[i]
    if c < 0xFC then
      local t = c >> 2
      if P.byMap[t] then lines[#lines + 1] = { t = DIRN[i] .. ": room " .. t .. ((i == 2 or i == 3) and " (elevator or drop)" or ""), cls = "dim" } end
    end
  end
  d.cardTitle = "Room " .. r.map .. (r.map == here and "  ·  YOU ARE HERE" or "")
  d.cardLines = lines
  -- the strip: the room's screens side by side, items and Link on them
  local pages = math.max(1, math.min(4, r.pages))
  local strip = {}
  for i = 1, pages do strip[i] = { l = pct((i - 1) * 100 / pages), w = pct(100 / pages) } end
  d.strip = strip
  local dots = {}
  for _, it in ipairs(byRoom[r.map] or {}) do
    if it.present then
      local tx = it.id == 8 and "K" or (it.id >= 0x0A and it.id <= 0x0D) and "P" or it.id == 0x12 and "1" or "!"
      dots[#dots + 1] = { text = tx, l = pct(((it.page * 16 + it.x + 0.5) / (pages * 16)) * 100 - 3.4), t = pct((math.min(12, it.y) + 0.5) * 100 / 13 - 12.5) }
    end
  end
  d.dots = dots
  d.youIn = r.map == here
  if d.youIn then
    local lx = u8(A.page) * 256 + u8(A.linkX)
    d.youL = pct(math.min(98, lx * 100 / (pages * 256)) - 2.3)
    d.youT = pct(math.min(95, u8(A.linkY) * 100 / 208) - 12.5)
  end
  d.stripLabel = "ROOM " .. r.map .. "  ·  " .. plural(r.pages, "SCREEN"):upper()
  out.d = d
end

-- ------------------------------------------------------------------ COMPASS
local function spellReady(st, T)
  if not T.spell or st.spell[T.spell] then return false end
  if st.mcount < T.mc then return false end
  if T.want and not have(st, T.want) then return false end
  return true
end

local function placeReady(st, p)
  if reachMissing(st, p) then return false end
  return true
end

local function compassRows(st, tab)
  local rows = {}
  local function row(p, name, note, key, extra)
    local where, n = fromYou(st, p)
    local r = { name = name, note = note, dist = where, key = key or false, pkey = p.key, sortKey = n + (extra or 0), pal = 0 }
    rows[#rows + 1] = r
    return r
  end
  if tab == "places" then
    for _, p in ipairs(PLACES) do
      if p.item and not taken(p) and placeReady(st, p) then
        row(p, D.ITEM[p.item] or p.name, p.note or KIND_NOTE[p.kind] or p.name, p.kind == "heart" or p.kind == "magic" or p.kind == "quest")
      end
    end
    for _, T in ipairs(D.TOWNS) do
      local p = PLACE[pkey(T.c, T.i)]
      if p and placeReady(st, p) then
        if spellReady(st, T) then
          local S = D.SPELLS[T.spell + 1]
          row(p, T.name .. " · " .. S.name .. " spell", T.want and ("You have the " .. D.NEED_TEXT[T.want] .. " and enough magic containers") or ("You have enough magic containers (" .. T.mc .. ")"), true, -500)
        end
        if T.tech and not st.g[T.tech] and (st.g.jump or st.g.fairy) then
          row(p, T.name .. " · " .. (T.tech == "down" and "Down Thrust" or "Up Thrust"), "You can reach the knight now", true, -400)
        end
      end
    end
    for _, PD in ipairs(D.PALACES) do
      local p = PLACE[pkey(PD.c, PD.i)]
      if p and not bossBeaten(st, PD.n) and placeReady(st, p) and #missingOf(st, PD.inside) == 0 then
        row(p, placeTitle(p), "Ready: " .. (PD.item and (PD.item .. " inside · ") or "") .. "boss " .. PD.boss, true, -300)
      end
    end
  elseif tab == "palaces" then
    for _, PD in ipairs(D.PALACES) do
      local p = PLACE[pkey(PD.c, PD.i)]
      local beaten = PD.n <= 6 and st.crystal[PD.n]
      local note
      if beaten then note = "Beaten · crystal placed"
      else
        local parts = {}
        local miss = reachMissing(st, p)
        if miss then parts[#parts + 1] = "To get in: " .. table.concat(miss, ", ") end
        local ins = missingOf(st, PD.inside)
        if #ins > 0 then parts[#parts + 1] = "Inside: " .. table.concat(ins, ", ") end
        local bn = missingOf(st, PD.bossNeeds)
        if #bn > 0 then parts[#parts + 1] = PD.boss .. " needs " .. table.concat(bn, ", ") end
        if PD.n <= 6 and bossBeaten(st, PD.n) then parts[#parts + 1] = PD.boss .. " beaten: place the crystal" end
        note = #parts == 0 and ("Ready · " .. (PD.item and (PD.item .. " · ") or "") .. "boss " .. PD.boss) or table.concat(parts, "  ·  ")
      end
      local r = row(p, placeTitle(p), note, not beaten and not note:find("To get in") and not note:find("needs") and not note:find("Inside"), PD.n * 1000)
      r.beaten = beaten
      r.ready = r.key
      r.pal = PD.n
    end
  else
    for _, T in ipairs(D.TOWNS) do
      local p = PLACE[pkey(T.c, T.i)]
      local note
      local learned = false
      if T.spell then
        local S = D.SPELLS[T.spell + 1]
        if st.spell[T.spell] then note = S.name .. ": learned"; learned = true
        else
          local need = {}
          if st.mcount < T.mc then need[#need + 1] = T.mc .. " magic containers (you have " .. st.mcount .. ")" end
          if T.want and not have(st, T.want) then need[#need + 1] = D.NEED_TEXT[T.want] end
          note = S.name .. (#need == 0 and ": ready to learn" or (": needs " .. table.concat(need, ", ")))
        end
        if T.tech then
          local got = st.g[T.tech]
          note = note .. "  ·  " .. (T.tech == "down" and "Down Thrust" or "Up Thrust") .. (got and ": learned" or ": needs Jump or Fairy")
          learned = learned and got
        end
      else
        note = st.g.note and "Bagu's note: got it" or "Bagu's note for Saria's bridge"
        learned = st.g.note
      end
      local miss = p and reachMissing(st, p)
      if miss and not learned then note = note .. "  ·  To get there: " .. table.concat(miss, ", ") end
      local r = row(p, T.name, note, not learned and not miss, #rows * 10)
      r.beaten = learned
    end
  end
  table.sort(rows, function(a, b) return a.sortKey < b.sortKey end)
  while #rows > 16 do table.remove(rows) end
  for _, r in ipairs(rows) do r.dir = "" end
  return rows
end

local function compassPage(ui, st, out)
  local c = {}
  c.lives = tostring(st.lives)
  c.exp = st.exp .. "/" .. st.next
  local more = st.next - st.exp
  c.levelUp = more > 0 and (more .. " more EXP: level up") or "Level up ready: pick one"
  c.cont = st.continues > 0 and ("CONTINUES USED: " .. st.continues) or "NO CONTINUES USED"
  c.lastLife = st.lives <= 1
  local tab = ui.cTab == "palaces" and "palaces" or (ui.cTab == "towns" and "towns" or "places")
  c.tabPlaces, c.tabPalaces, c.tabTowns = tab == "places", tab == "palaces", tab == "towns"
  c.title = tab == "places" and "WITH WHAT YOU HAVE" or (tab == "palaces" and ("CRYSTALS PLACED " .. st.placed .. "/6") or "SPELLS AND SWORD MOVES")
  c.rows = compassRows(st, tab)
  c.none = #c.rows == 0
  c.noneText = "Nothing new your gear reaches. Look at PALACES for what's missing."
  out.c = c
end

-- ------------------------------------------------------------------ SPELLS
local function spellsPage(ui, st, out)
  local cur = u8(A.spellCur)
  local lv = math.max(1, math.min(8, st.mag))
  local cards = {}
  for s = 0, 7 do
    local S = D.SPELLS[s + 1]
    local got = st.spell[s]
    local T
    for _, t in ipairs(D.TOWNS) do if t.spell == s then T = t end end
    cards[#cards + 1] = {
      s = s, name = S.name, got = got, none = not got, on = got and cur == s,
      cost = got and ("MAGIC " .. R.magicCost(s, lv)) or "",
      sub = got and S.what or (S.town .. " · " .. plural(T.mc, "jar") .. (T.want and (" · " .. D.NEED_TEXT[T.want]) or "")),
    }
  end
  local g = st.g
  local chips = {}
  local function chip(on, name) chips[#chips + 1] = { name = name, has = on and true or false } end
  chip(g.candle, "Candle"); chip(g.glove, "Handy Glove"); chip(g.raft, "Raft"); chip(g.boots, "Boots"); chip(g.flute, "Flute")
  chip(g.cross, "Cross"); chip(g.hammer, "Hammer"); chip(g.magickey, "Magic Key"); chip(g.trophy, "Trophy"); chip(g.mirror, "Mirror")
  chip(g.medicine, "Water of Life"); chip(g.water, "Water"); chip(g.child, "Child"); chip(g.note, "Bagu's note")
  chip(g.down, "Down thrust"); chip(g.up, "Up thrust")
  local cr = {}
  for n = 1, 6 do cr[n] = { n = tostring(n), on = st.crystal[n] } end
  out.s = {
    cards = cards, chips = chips, crystals = cr,
    hearts = st.hcount .. " / 8", magics = st.mcount .. " / 8", keysLives = st.keys .. " · " .. st.lives,
    levels = "ATTACK " .. st.atk .. "   MAGIC " .. st.mag .. "   LIFE " .. st.lif,
  }
end

-- The spell hotbar: two spells, tap swaps the pause cursor between them, hold picks them (UI keys hb1, hb2, hbPick).
local function hotPair(ui, st)
  local s1, s2 = tonumber(ui.hb1), tonumber(ui.hb2)
  if s1 and s2 then return s1, s2 end
  local own = {}
  for s = 0, 7 do if st.spell[s] then own[#own + 1] = s end end
  s1 = s1 or own[1] or 1
  if not s2 then
    s2 = 3
    for _, o in ipairs(own) do if o ~= s1 then s2 = o break end end
  end
  return s1, s2
end

local function hotbar(ui, st, out)
  local s1, s2 = hotPair(ui, st)
  local now, nxt = s1, s2
  if u8(A.spellCur) == s2 then now, nxt = s2, s1 end
  local function shown(s) return st.spell[s] and D.SPELLS[s + 1].short or "EMPTY" end
  out.hb = { s1 = s1, s2 = s2, now = shown(now), next = "> " .. shown(nxt), nowEmpty = not st.spell[now], nextEmpty = not st.spell[nxt] }
  local function row(pick)
    local r = {}
    for s = 0, 7 do r[#r + 1] = { slot = s, short = D.SPELLS[s + 1].short, sel = s == pick, none = not st.spell[s] } end
    return r
  end
  out.hp = { open = ui.hbPick == "1", row1 = row(s1), row2 = row(s2) }
end

-- ------------------------------------------------------------------ HINTS
local function hintsPage(ui, st, out)
  local open = {}
  for k in string.gmatch(ui.hOpen or "", "[^,]+") do open[k] = true end
  local rows = {}
  for _, grp in ipairs(D.HINTS) do
    rows[#rows + 1] = { head = true, row = false, title = grp.group, open = false, closed = false, openMap = false }
    for _, h in ipairs(grp.rows) do
      local got = false
      if h.got == "p6shown" then got = revealed(st, "flute")
      elseif h.got == "nkshown" then got = revealed(st, "hammer")
      elseif h.got then got = st.g[h.got] or false end
      local r = { head = false, row = true, title = "", id = h.id, name = h.name, text = h.text, got = got,
                  open = open[h.id] or false }
      r.closed = not r.open
      local set = {}
      for k in pairs(open) do if k ~= h.id then set[#set + 1] = k end end
      if not r.open then set[#set + 1] = h.id end
      r.next = table.concat(set, ",")
      if h.place then r.pk = pkey(h.place[1], h.place[2]) elseif h.hidden then r.pk = pkey(D.HIDDEN[h.hidden].c, D.HIDDEN[h.hidden].i) end
      r.pal, r.room = h.palace or 0, h.room or 0
      r.openMap = r.open and (r.pk ~= nil)
      r.openPal = r.open and h.palace ~= nil
      r.pk = r.pk or ""
      rows[#rows + 1] = r
    end
  end
  out.h = { rows = rows }
end

-- ------------------------------------------------------------------ top bar
local function meter(n, value)
  local segs = {}
  local full = math.floor((value + 31) / 32)
  for i = 1, math.max(1, math.min(8, n)) do segs[i] = { on = i <= full } end
  return segs
end

local function whereText(st)
  if st.ow then
    local t = R.terrain(st.ci)[st.row * 64 + st.col]
    local name = st.ci == 1 and "WEST HYRULE" or st.ci == 3 and "EAST HYRULE" or (st.col >= 32 and "MAZE ISLAND" or "DEATH MOUNTAIN")
    return name .. "  ·  " .. (TERRAIN[t or 5] or "")
  end
  if st.palace then return D.PALACES[st.palace].name:upper() .. "  ·  ROOM " .. st.area end
  local p = PLACE[pkey(lastOw.ci, st.loc)]
  if p then return p.name:upper() end
  return lastOw.ci == 1 and "WEST HYRULE" or lastOw.ci == 3 and "EAST HYRULE" or "DEATH MOUNTAIN"
end

-- Style flags for classIf: a line's cls as cls_<name>, a marker's kind as k_<kind>.
local function decorate(v)
  if type(v) ~= "table" then return end
  if type(v.cls) == "string" and v.t then v["cls_" .. (v.cls ~= "" and v.cls or "plain")] = true end
  if type(v.kind) == "string" then v["k_" .. v.kind] = true end
  for _, x in pairs(v) do if type(x) == "table" then decorate(x) end end
end

-- ------------------------------------------------------------------ update
local built = false

-- The heavy reading (ROM banks, palace layouts, map cells) happens once here, on the bigger loading budget.
function init()
  if not R.load() then return end
  buildPlaces(); built = true
  for n = 1, 7 do R.palace(n) end
  for ci = 1, 3 do R.cells(ci, nil) end
end
function update(ui)
  ui = ui or {}
  tick = tick + 1
  if not R.load() then return { waiting = true, ready = false, waitText = "This pack reads Zelda II: The Adventure of Link (USA)." } end
  if not built then buildPlaces(); built = true end
  local st = readState()
  curState = st
  if not st.inGame and ui.openEarly ~= "1" then
    return { waiting = true, ready = false, waitText = "Start or continue a game to open the companion." }
  end
  if st.inGame and st.ow and st.mode == 5 and st.row >= 0 and st.row < R.ROWS then lastOw = { ci = st.ci, row = st.row, col = st.col } end
  st.mapCi = lastOw.ci
  st.wasOw = st.ow
  watchTick(st)
  local out = { waiting = false, ready = true }
  local warn = stopWarning(st)
  out.top = {
    where = whereText(st), atk = tostring(st.atk), mag = tostring(st.mag), lif = tostring(st.lif),
    mbar = meter(st.mcount, st.magic), lbar = meter(st.hcount, st.life),
  }
  local noting = note.text ~= "" and tick <= note.till
  if warn and not noting then
    out.top.note, out.top.hasNote, out.top.noteBad = "STOP · SEE MISSABLE", true, true
  else
    out.top.note, out.top.hasNote, out.top.noteBad = noting and note.text or "", noting, note.bad
  end
  out.top.noNote = not out.top.hasNote
  hotbar(ui, st, out)
  local page = ui.page or "map"
  for _, p in ipairs({ "map", "compass", "spells", "missable", "hints" }) do out["nav_" .. p] = page == p end
  local view = ui.mapView or (st.palace and not st.ow and "palace" or "world")
  out.viewWorld, out.viewPalace = view == "world", view == "palace"
  if page == "map" then
    if view == "world" then worldPage(ui, st, out) else palacePage(ui, st, out) end
  elseif page == "compass" then compassPage(ui, st, out)
  elseif page == "spells" then spellsPage(ui, st, out)
  elseif page == "missable" then missablePage(ui, st, out)
  elseif page == "hints" then hintsPage(ui, st, out) end
  decorate(out)
  -- draw the three maps in the background, one a tick, so MAP opens ready
  if page ~= "map" or view ~= "world" then
    local ci = tick % 3 + 1
    R.worldPicture(ci, overFor(st, ci))
  end
  return out
end

-- ------------------------------------------------------------------ actions (taps)
actions = {}

-- Puts the pause menu's spell cursor on spell s: press START then A to cast it.
local function cursor(s)
  local st = readState()
  if not st.inGame then say("START A GAME FIRST", true) return false end
  if not st.spell[s] then say("YOU HAVEN'T LEARNED " .. D.SPELLS[s + 1].name:upper() .. " YET", true) return false end
  if u8(A.spellCur) == s then say(D.SPELLS[s + 1].name:upper() .. " IS ALREADY PICKED") return true end
  local ok, why = mem.write8(A.spellCur, s)
  if not ok then say("COULDN'T PICK IT: " .. tostring(why):upper(), true) return false end
  say(D.SPELLS[s + 1].name:upper() .. " PICKED · START, THEN A")
  return true
end

function actions.spell(s)
  s = tonumber(s)
  if s and s >= 0 and s <= 7 then cursor(s) end
end

function actions.hotSwap(s1, s2)
  s1, s2 = tonumber(s1), tonumber(s2)
  if not s1 or not s2 then return end
  cursor(u8(A.spellCur) == s1 and s2 or s1)
end

-- Tapping the highlighted marker (or room) again clears the highlight.
function actions.pickPlace(key, sel)
  if sel == true or sel == "true" then return { set = { mapPick = "" } } end
  return { set = { mapPick = key } }
end

function actions.pickRoom(room, sel)
  if sel == true or sel == "true" then return { set = { pRoom = "" } } end
  return { set = { pRoom = tonumber(room) } }
end

-- A row's MAP button: a place on the world map, opened on its continent.
function actions.showPlace(key)
  local p = PLACE[key]
  if not p then return end
  return { set = { mapPick = key, cont = p.c, mapView = "world" }, navigate = "map" }
end

function actions.showRoom(n, room)
  n, room = tonumber(n), tonumber(room)
  if not n or n < 1 then return end
  return { set = { pal = n, pRoom = room and room > 0 and room or "", mapView = "palace" }, navigate = "map" }
end
