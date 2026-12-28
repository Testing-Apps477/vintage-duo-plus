
-- ================================================================== the guide (Windows)
-- make.py puts this after the companion pack's main.lua, so everything above is that file as it is and can be used here.
-- The program shows corner.json over the game or screen.json on a second display, and says which in ui.view. Its two
-- buttons call actions.guideNext (the next page) and actions.guideMore (the next marker, or further down).

local CORNER = { "here", "world", "quest", "miss" }

-- The latest map lay() placed, so our markers can go on a picture that areaPicture made.
local spotOn
do
  local place = lay
  lay = function(...)
    local o, spot = place(...)
    spotOn = spot
    return o, spot
  end
end

local function earned(ui, name) return ("\n" .. tostring(ui.earned or "") .. "\n"):find("\n" .. name .. "\n", 1, true) ~= nil end

-- ---- the area Link is in, with a marker for everything left there
local function areaMarks(v, at, pin, w, h)
  local list, used = {}, {}
  local function add(id, x, z, mark)
    local x0, y0 = spotOn(x, z)
    if x0 < 0 or y0 < 0 or x0 > w or y0 > h then return end
    local px0, py0 = max(9, min(w - 9, x0)), max(9, min(h - 9, y0))
    for _, n in ipairs(NUDGE) do
      local nx, ny = px0 + n[1], py0 + n[2]
      local free = nx >= 8 and ny >= 8 and nx <= w - 8 and ny <= h - 8
      for _, u in ipairs(used) do if math.abs(u[1] - nx) < 13 and math.abs(u[2] - ny) < 13 then free = false end end
      if free then px0, py0 = nx, ny break end
    end
    used[#used + 1] = { px0, py0 }
    mark.id, mark.l, mark.t, mark.sel = id, px(px0), px(py0), pin == id
    mark.blink = mark.sel and tick % 2 == 0
    list[#list + 1] = mark
  end
  for _, l in ipairs(D.levels) do
    if l.s == at.s then add(l.id, l.x, l.z, { text = l.num, k_level = true, done = beaten(l, v) }) end
  end
  for _, p in ipairs(D.places) do
    if p.s == at.s and rightAge(p, v) and not done(p, v) then
      add(p.id, p.x, p.z, { text = p.hid and "?" or MARK[p.kind], ["k_" .. (p.hid and "hid" or p.kind)] = true, dim = #placeMissing(p, v) > 0 })
    end
  end
  return list
end

local function areaMap(v, at, pin, w, h)
  PIC_W, PIC_H = w, h
  spotOn = nil
  local o = areaPicture(v, at, at.s, at.x, at.z, true, false)
  o.marks = o.ready and spotOn and areaMarks(v, at, pin, w, h) or {}
  o.rings = nil
  return o
end

-- ---- what is left here, nearest first: only what can be had now
local function leftHere(v, at)
  local all, now = 0, {}
  for _, p in ipairs(D.places) do
    if p.area == at.area and p.kind ~= "shop" and rightAge(p, v) and not done(p, v) then
      all = all + 1
      if #placeMissing(p, v) == 0 then
        local _, dir, n = route(p, v, at)
        now[#now + 1] = { p = p, dir = dir, n = n + ((p.night and not v.night) and 0.6 or 0) }
      end
    end
  end
  table.sort(now, function(a, b) if a.n ~= b.n then return a.n < b.n end return a.p.id < b.p.id end)
  return all, now
end

local function pinCard(v, at, id)
  local l = LV[id]
  local q = l or BY[id]
  local far, dir = route(q, v, at)
  local lines = pinLines(v, at, q, l)
  return { title = q.kind == "gs" and "Gold Skulltula" or q.name, way = far == "Here" and dir or (far .. ": " .. dir), lines = lines, pinned = true }
end

local function hereCard(v, at, all, now)
  local first = now[1]
  if first then
    local p = first.p
    return { title = p.name, way = first.dir, lines = { { t = p.how, plain = true }, (p.night and not v.night) and { t = "Only at night", bad = true } or nil } }
  end
  local go = canDo(v, at)[1]
  local lines = {}
  if all > 0 then lines[1] = { t = all .. (all == 1 and " thing" or " things") .. " here need gear you don't have yet", bad = true } end
  if go then lines[#lines + 1] = { t = go.name .. ". " .. go.note, plain = true } end
  return { title = all > 0 and "Nothing you can get yet" or "All found here", way = go and ("Next, " .. go.far .. ": " .. go.dir) or "", lines = lines }
end

-- ---- the quest and the achievements, as the companion pack works them out
local function quest(ui, v, at)
  local o = {}
  questPage({ qTab = "obj", step = ui.step }, v, at, o)
  local q, n = o.q, 0
  for i, s in ipairs(q.steps) do
    if s.done then n = n + 1 end
    if s.cur then q.curAt = i end
  end
  q.count = n .. " of " .. #q.steps
  return q
end

local function risks(ui, v, at)
  local list = missables(v, at)
  for _, x in ipairs(list) do if earned(ui, x.m.name) then x.st, x.why = "done", "" end end
  return list
end

local function achievements(list)
  local rows, open, risk = {}, 0, 0
  for i, x in ipairs(list) do
    local r = RANK[x.st]
    if r <= 3 then open = open + 1 end
    if r == 1 then risk = risk + 1 end
    rows[i] = { id = x.id, name = x.m.name, text = x.m.text, chip = x.st == "done" and "EARNED" or CHIP[x.st], ["s_" .. x.st] = true, why = x.why, hasWhy = x.why ~= "",
      go = x.m.dun or x.m.go or "", hasGo = (x.m.dun or x.m.go) ~= nil and r <= 3, dim = r >= 4, three = x.m.three or false, rank = r + (x.m.three and 0.5 or 0) + i / 1000 }
  end
  table.sort(rows, function(a, b) return a.rank < b.rank end)
  return { rows = rows, open = open, note = risk > 0 and (risk .. " at risk") or (open .. " can still be missed") }
end

-- ---- a warning shows for 12 seconds when its moment comes, and again when it comes back after a minute
local WARN_TICKS, AGAIN_TICKS = 12 * 4, 60 * 4
local alarm = { id = "", from = 0, seen = 0 }
local function alarmFor(v, at, list)
  local w = warning(v, at, list)
  if not w then return { show = false } end
  if w.id ~= alarm.id or tick - alarm.seen > AGAIN_TICKS then alarm.id, alarm.from = w.id, tick end
  alarm.seen = tick
  w.show = tick - alarm.from < WARN_TICKS
  return w
end

-- ---- the corner of the game's picture
local function cornerPage(ui, v, at, out, list)
  local g = ui.g or "here"
  local n = 1
  for i, p in ipairs(CORNER) do if p == g then n = i end end
  local c = { here = n == 1, world = n == 2, quest = n == 3, miss = n == 4, page = tostring(n), pages = tostring(#CORNER) }
  local pin = pinned(ui.pin) and ui.pin or nil
  c.foot = (v.adult and "Adult, " or "Child, ") .. clock(v.time)
  if n <= 2 then
    c.fr = frameArt("map", 366, 404)
    c.map = true
  end
  if n == 1 then
    if at.lv and at.lv.scene == at.s then
      WM_H, PIC_W, PIC_H = 222, 190, 131
      local o = {}
      dungeonPage({ lv = at.lv.id, dpick = ui.dpick }, v, at, o)
      WM_H = 195
      local floor = ""
      for _, f in ipairs(o.d.floors) do if f.on then floor = f.name end end
      c.d, c.level = o.d, true
      c.title, c.sub = o.d.name, floor
      c.card = { title = o.card.title, way = o.card.sub, lines = o.card.lines }
      c.foot = at.lv.map >= 0 and ((v.keys[at.lv.map] or 0) .. ((v.keys[at.lv.map] or 0) == 1 and " small key" or " small keys")) or c.foot
    else
      local all, now = leftHere(v, at)
      c.area = true
      c.pic = areaMap(v, at, pin, 348, 222)
      c.title, c.sub = at.boss and at.lv.boss or at.name, all == 0 and "all found" or (all .. " left here")
      c.card = pin and pinCard(v, at, pin) or hereCard(v, at, all, now)
    end
  elseif n == 2 then
    c.w = { src = worldArt(), marks = worldMarks(v, at, pin), linkL = px(at.mx / 100 * WM_W - 8), linkT = px(at.my / 100 * WM_H - 9), linkR = at.turn,
      title = D.areas[at.area].name, sub = "You are here" }
    c.title, c.sub = "Hyrule", (v.adult and "as an adult" or "as a child")
    if pin then c.card = pinCard(v, at, pin)
    else
      local go = canDo(v, at)
      c.card = { title = #go > 0 and go[1].name or "Nothing to do as you are", way = #go > 0 and (go[1].far .. ": " .. go[1].dir) or "", lines = { { t = #go > 0 and go[1].note or "Change age at the Temple of Time.", plain = true } } }
    end
  elseif n == 3 then
    c.fr = frameArt("quest", 366, 404)
    local q = quest(ui, v, at)
    c.title, c.sub, c.q = "Quest", q.count, q
    local from = max(1, min(#q.steps - 6, (q.curAt or #q.steps) - 2))
    q.near = {}
    for i = from, min(#q.steps, from + 6) do q.near[#q.near + 1] = q.steps[i] end
    q.steps = nil
  else
    c.fr = frameArt("hints", 366, 404)
    local a = achievements(list)
    local from = min(tonumber(ui.from) or 0, max(0, #a.rows - 3))
    c.title, c.sub, c.a = "Achievements", a.note, a
    local near = {}
    for i = from + 1, min(#a.rows, from + 6) do near[#near + 1] = a.rows[i] end
    a.rows = near
    c.foot = (from + 1) .. " of " .. #list .. ", most urgent first"
  end
  out.c = c
end

-- ---- a display of its own
local function screenPage(ui, v, at, out, list)
  local b = ui.b or "map"
  if b ~= "quest" and b ~= "miss" then b = "map" end
  out.b = { map = b == "map", quest = b == "quest", miss = b == "miss", place = at.boss and at.lv.boss or at.name, time = (v.adult and "Adult, " or "Child, ") .. clock(v.time) .. (v.night and ", night" or "") }
  out.st_map, out.st_quest, out.st_hints = stoneArt("map"), stoneArt("quest"), stoneArt("hints")
  out.q, out.a = quest(ui, v, at), achievements(list)
  if b == "map" then
    local view = ui.mapView
    if view ~= "world" and view ~= "dungeon" then view = at.lv and at.lv.scene == at.s and "dungeon" or "world" end
    out.viewWorld, out.viewDungeon = view == "world", view == "dungeon"
    out.fr1, out.fr2 = frameArt("map", 640, 372), frameArt("map", 317, 187)
    out.fr3, out.fr4 = frameArt("quest", 332, 168), frameArt("hints", 332, 391)
    if view == "world" then
      -- the picture: the area Link is in with its markers, or the place pinned on the map
      PIC_W, PIC_H = 299, 166
      worldPage(ui, v, at, out)
      if not pinned(ui.pin) then out.pic = areaMap(v, at, nil, PIC_W, PIC_H) out.pic.cap = "You, facing " .. at.faces end
    else
      PIC_W, PIC_H = 299, 166
      dungeonPage(ui, v, at, out)
    end
  elseif b == "quest" then
    out.fr1, out.fr2 = frameArt("quest", 492, 80), frameArt("quest", 492, 200)
  else
    out.fr1 = frameArt("hints", 492, 282)
  end
end

-- ================================================================== what the program calls
function init()
  if not gfx.relief then return end
  worldArt()
  spent = 0
  for _, c in ipairs({ "map", "quest", "hints" }) do frameArt(c, 366, 404) spent = 0 stoneArt(c) spent = 0 end
  names = nil
end

local nextMarks, showing = {}, {}
function update(ui)
  ui = ui or {}
  tick, spent = tick + 1, 0
  if not playing() then return { waiting = true, ready = false, warn = { show = false } } end
  local v = readSave()
  local at = where(v)
  local out = { waiting = false, ready = true }
  local list = risks(ui, v, at)
  if ui.view == "corner" then cornerPage(ui, v, at, out, list) else screenPage(ui, v, at, out, list) end
  out.warn = alarmFor(v, at, list)
  names = nil
  showing = { ui = ui, count = #list }
  local c = out.c
  nextMarks = {}
  if c and c.area then for _, m in ipairs(c.pic.marks) do if not m.done and not m.dim then nextMarks[#nextMarks + 1] = m.id end end
  elseif c and c.level then for _, m in ipairs(c.d.marks) do if not m.got then nextMarks[#nextMarks + 1] = m.i end end
  elseif c and c.world then for _, x in ipairs(canDo(v, at)) do nextMarks[#nextMarks + 1] = x.id end end
  return out
end

local taps = actions
actions = { pin = taps.pin, clear = taps.clear, dpick = taps.dpick, level = taps.level }
function actions.show(id)
  if not id or id == "" then return end
  return { set = { pin = id, mapView = "world", dpick = "", b = "map", g = "world" } }
end

local function after(list, now)
  for i, x in ipairs(list) do if tostring(x) == tostring(now) then return list[i + 1] or "" end end
  return list[1] or ""
end
-- What a button changes, kept here too: the next press may come before the program has told us of this one.
local function turn(values)
  for k, x in pairs(values) do showing.ui[k] = x end
  return { set = values }
end
function actions.guideNext()
  local ui = showing.ui
  if not ui then return end
  if ui.view ~= "corner" then
    local b = after({ "map", "quest", "miss" }, ui.b or "map")
    return turn({ b = b == "" and "map" or b })
  end
  local g = after(CORNER, ui.g or "here")
  return turn({ g = g == "" and CORNER[1] or g, from = 0, pin = "", dpick = "" })
end
function actions.guideMore()
  local ui = showing.ui
  if not ui or ui.view ~= "corner" then return end
  local g = ui.g or "here"
  if g == "miss" then
    local from = (tonumber(ui.from) or 0) + 3
    return turn({ from = from >= (showing.count or 0) and 0 or from })
  end
  if g == "quest" then return end
  local key = type(nextMarks[1]) == "number" and "dpick" or "pin"
  return turn({ [key] = after(nextMarks, ui[key]) })
end
