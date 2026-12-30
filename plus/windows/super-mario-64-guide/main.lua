-- The names, letters and icons are drawn from the player's own cartridge. Addresses (US version) are from the
-- game's disassembly (github.com/n64decomp/sm64).
local D = pack.require("data")
local M = pack.require("map")
local u8, u16, s16, u32 = mem.u8, mem.u16, mem.s16, mem.u32
local bit = function(v, n) return v >> n & 1 == 1 end

local FILE, LEVEL, COURSE, ACT, AREA = 0x8032DDF4, 0x8032DDF8, 0x8033BAC6, 0x8033BAC8, 0x8033BACA
local SEG2, SAVES, COINS = 0x8033B408, 0x80207700, 0x8033B218
local NONE = { src = "", w = "0px", h = "0px" }
local HUD_X, HUD_COIN, HUD_STAR, FONT, WIDTHS = 0x4200, 0x4400, 0x4800, 0x77E8, 0x80331370
local COURSES, ACTS = 0x10F68, 0x1192C
local MISSABLE = "Submarine Jumps for Red Coins"
local IDLE = 80 -- updates without a button or a tap (20 seconds) until the first page is back

-- Only the game itself: in a hack with other courses the hints would be wrong.
function probe()
  local rom = 0xB0000000
  return u32(rom + 0x3AC0) == 0x3C050011 and u32(rom + 0x3ACC) == 0x24A58A40 and mem.read(rom + 0x405C4C, 6) == "\x06\x64\x10\x92\xEA\x41"
end

-- ================================================================== pictures
local seg, spent, tick = 0, 0, 0
local WORK = 160000 -- pixels drawn in one update; the rest comes with the next ones
local kept, glyphs = {}, {}

local function picture(id, cost, make)
  local p = kept[id]
  if p and gfx.has(p.key) then return p end
  if spent > 0 and spent + cost > WORK then return nil end
  spent = spent + cost
  p = make()
  kept[id] = p
  return p
end
local function sized(p, scale)
  if not p then return NONE end
  return { src = p.key, w = string.format("%.1fpx", p.w * scale), h = string.format("%.1fpx", p.h * scale) }
end

local CODE = { [" "] = 0x9E, ["-"] = 0x9F, ["'"] = 0x3E, ["."] = 0x3F, [","] = 0x6F, ["("] = 0xE1, [")"] = 0xE3, ["&"] = 0xE5, [":"] = 0xE6,
  ["!"] = 0xF2, ["?"] = 0xF4 }
for i = 0, 9 do CODE[string.char(48 + i)] = i end
for i = 0, 25 do CODE[string.char(65 + i)], CODE[string.char(97 + i)] = 0x0A + i, 0x24 + i end
local function encode(t) return (t:gsub(".", function(c) return string.char(CODE[c] or 0x9E) end)) end

local CLEAR = "\xF0"
-- The game keeps its letters lying on their side: 16 x 8 texels of 4 bits.
local function glyph(c)
  local g = glyphs[c]
  if g then return g end
  local w, at = u8(WIDTHS + c), u32(seg + FONT + c * 4) & 0xFFFFFF
  g = { w = w }
  local data = at > 0 and mem.read(seg + at, 64)
  for row = 0, 15 do
    local out, x = {}, 15 - row
    for col = 0, w - 1 do
      local v = 0
      if data and col < 8 then
        local b = data:byte((7 - col) * 8 + (x >> 1) + 1)
        v = x & 1 == 0 and b >> 4 or b & 15
      end
      out[#out + 1] = string.char(0xF0 | (v & 1 == 1 and (v >> 1) * 15 // 7 or 0))
    end
    g[row + 1] = table.concat(out)
  end
  glyphs[c] = g
  return g
end

local TINT = { white = { 255, 255, 255 }, gold = { 255, 222, 60 }, dim = { 150, 156, 170 }, soft = { 200, 208, 222 }, red = { 255, 130, 110 }, green = { 130, 235, 120 } }

local function wrap(codes, room)
  local lines, line, width = {}, "", 0
  for word in (codes .. "\x9E"):gmatch("([^\x9E]*)\x9E") do
    local w = 0
    for i = 1, #word do w = w + glyph(word:byte(i)).w end
    local gap = line ~= "" and glyph(0x9E).w or 0
    if line ~= "" and width + gap + w > room then
      lines[#lines + 1] = line
      line, width = word, w
    else
      line, width = line == "" and word or line .. "\x9E" .. word, width + gap + w
    end
  end
  lines[#lines + 1] = line
  return lines
end

local function drawText(codes, color, room)
  local rows, widest, made = {}, 1, {}
  for _, line in ipairs(wrap(codes, room)) do
    local w, letters = 0, {}
    for i = 1, #line do letters[i] = glyph(line:byte(i)) w = w + letters[i].w end
    widest = math.max(widest, w)
    made[#made + 1] = { letters = letters, w = w }
  end
  for _, line in ipairs(made) do
    for r = 1, 16 do
      local row = {}
      for i, g in ipairs(line.letters) do row[i] = g[r] end
      rows[#rows + 1] = table.concat(row) .. CLEAR:rep(widest - line.w)
    end
  end
  return { key = gfx.texture { data = table.concat(rows), format = "ia8", width = widest, height = #rows, tint = { TINT[color or "white"] } }, w = widest, h = #rows }
end
-- [t] in the letters of the game's messages. room: the width it has, in pixels on the screen.
local function say(t, color, scale, room)
  scale = scale or 1.5
  room = room and math.floor(room / scale) or 1000
  return sized(picture("t" .. (color or "") .. room .. "|" .. t, #t * 7 * 16 * 2, function() return drawText(encode(t), color, room) end), scale)
end
-- a text the game has itself
local function own(table_, i, from, color, scale)
  return sized(picture("o" .. table_ .. "." .. i .. (color or ""), 6000, function()
    local codes = mem.read(seg + (u32(seg + table_ + i * 4) & 0xFFFFFF), 48)
    codes = codes:sub(from, (codes:find("\xFF", 1, true) or 49) - 1):gsub("^\x9E+", "")
    return drawText(codes, color, 1000)
  end), scale or 1.5)
end
local function courseName(c, color, scale) return own(COURSES, c - 1, 4, color, scale) end
local function starName(c, i, color, scale) return own(ACTS, (c - 1) * 6 + i - 1, 1, color, scale) end

-- the big colourful letters and numbers of the screen in the game
local LETTERS = "0123456789ABCDEFGHIKLMNOPRSTUWY"
local function hud(t, scale)
  return sized(picture("h" .. t, 5000, function()
    local parts, x = {}, 0
    for c in t:gmatch(".") do
      local at = c == "*" and HUD_STAR or c == "$" and HUD_COIN or c == "x" and HUD_X
      local i = LETTERS:find(c, 1, true)
      if not at and i then at = (i - 1) * 0x200 end
      if at then parts[#parts + 1] = { x = x, y = 0, w = 16, h = 16, offset = at } end
      x = x + ((c == "*" or c == "$") and 16 or c == "x" and 14 or 13)
    end
    return { key = gfx.texture { data = seg, format = "rgba16", width = x + 3, height = 16, parts = parts }, w = x + 3, h = 16 }
  end), scale or 1.5)
end
local function star(got)
  return sized(picture(got and "s1" or "s0", 512, function()
    return { key = gfx.texture { data = seg, format = "rgba16", width = 16, height = 16, offset = HUD_STAR, tint = not got and { { 62, 88, 420 } } or nil }, w = 16, h = 16 }
  end), 1.25)
end

-- ================================================================== the save and where Mario is
local function playing()
  local file, level = s16(FILE), s16(LEVEL)
  seg = 0x80000000 + (u32(SEG2) & 0x7FFFFF)
  return file >= 1 and file <= 4 and level >= 4 and level <= 36 and u32(seg + FONT + 0x24 * 4) >> 24 == 2
end

local function readSave()
  local at = SAVES + 0x70 * (s16(FILE) - 1)
  local v = { flags = u32(at + 8), stars = {}, best = {}, total = 0 }
  v.stars[0] = (v.flags >> 24) & 31
  for c = 1, 24 do v.stars[c] = u8(at + 0x0B + c) & 0x7F end
  for c = 1, 15 do v.best[c] = u8(at + 0x24 + c) end
  for c = 0, 24 do for b = 0, 6 do if bit(v.stars[c], b) then v.total = v.total + 1 end end end
  v.key1, v.key2 = bit(v.flags, 4) or bit(v.flags, 6), bit(v.flags, 5) or bit(v.flags, 7)
  v.course, v.level, v.act, v.area = s16(COURSE), s16(LEVEL), s16(ACT), s16(AREA)
  v.coins = math.max(0, s16(COINS))
  v.redDone = false
  for i, t in ipairs(D.redStars[v.course] or {}) do v.redDone = bit(v.stars[v.course], t) end
  return v
end
local function has(v, c, i) return bit(v.stars[c], i - 1) end
local function count(v, c) local n = 0 for i = 1, 7 do if has(v, c, i) then n = n + 1 end end return n end

-- What keeps a place shut, or nil.
local function shut(v, x)
  if x.key == 1 and not v.key1 then return "Needs Bowser's first key" end
  if x.key == 2 and not v.key2 then return "Needs Bowser's second key" end
  if x.need and v.total < x.need then return "Needs " .. x.need .. (x.need == 1 and " star" or " stars") end
end

local function nextGoal(v)
  local n = v.total
  if not v.key1 then
    if n < 8 then return "8 stars open the door to Bowser, up the stairs on the left of the main hall." end
    return "Go up the stairs on the left of the main hall and beat Bowser in the Dark World for the first key."
  elseif not v.key2 then
    if not bit(v.flags, 6) then return "Open the basement with the key: the door under the main stairs." end
    if n < 30 then return "30 stars open the door to Dire, Dire Docks in the basement." end
    if not bit(v.flags, 8) then return "Get the first star of Dire, Dire Docks. It clears the way to Bowser." end
    return "Jump into the hole behind the painting of Dire, Dire Docks and beat Bowser in the Fire Sea."
  elseif not bit(v.flags, 7) then return "Open the upper floor with the key: the big door up the main stairs."
  elseif n < 50 then return "50 stars open the top floor."
  elseif n < 70 then return "70 stars open the endless stairs on the top floor. That is where the last Bowser is."
  elseif n < 120 then return "The endless stairs on the top floor are open: beat Bowser in the Sky. All 120 stars open the cannon outside." end
  return "Every star is yours! Take the cannon outside up to the castle roof."
end

-- The one achievement that can be missed: the red coins of Dire, Dire Docks while Bowser's submarine is there.
local alarm = 0
local function missable(v, earned)
  local left = v.key2
  local x = { name = MISSABLE }
  if ("\n" .. (earned or "") .. "\n"):find("\n" .. MISSABLE .. "\n", 1, true) then x.state, x.chip = "done", "Earned"
  elseif has(v, 9, 3) and not left then x.state, x.chip = "done", "Done"
  elseif left then x.state, x.chip = "lost", "Gone in this file"
  elseif v.total >= 30 and v.key1 then x.state, x.chip = "open", "Can be done now"
  else x.state, x.chip = "later", "Later" end
  if x.state == "lost" then x.text = "Bowser's submarine has left. A new file brings it back."
  else x.text = "Get the red coins of Dire, Dire Docks while Bowser's submarine is there. Jump from its deck. It leaves for good once you beat Bowser in the Fire Sea." end
  return x
end

-- ================================================================== pages
local state = { page = nil, focus = nil, from = 0, pick = nil, touched = -1000 }
local shown = { count = 0, per = 1, inside = false, stars = {}, last = "" }

local function capLine(v, x)
  for _, k in ipairs({ "cap", "cap2" }) do
    local cap = x[k] and D.caps[x[k]]
    if cap and not bit(v.flags, cap.bit) then return "Needs the " .. cap.name .. ". Its switch is in " .. cap.at .. "." end
  end
end
-- The star to pick on entering, when the one picked now doesn't have this star.
local function actLine(v, c, i, x)
  if not x.acts or x.acts:find(tostring(v.act), 1, true) then return end
  local first
  for k = 1, 6 do if not has(v, c, k) then first = k break end end
  local function can(k) return x.acts:find(tostring(k), 1, true) and (has(v, c, k) or k == first) end
  if can(i) then return "Not in the course now. Leave and pick star " .. i .. "." end
  for k = 1, 6 do if can(k) then return "Not in the course now. Leave and pick star " .. k .. "." end end
  return "Not there yet. Get star " .. (first or 1) .. " first."
end

local function warnText(v, c, i, x, inside)
  local cap = capLine(v, x)
  if cap then return cap end
  if inside then return actLine(v, c, i, x) end
end

local HUNDRED = "Collect 100 coins in one visit. The star appears above you, and you stay in the course."

local function coursePage(v)
  local c, out = v.course, { rows = {} }
  local info = D.courses[c]
  out.title = courseName(c, "white", 1.6)
  local list = {}
  if info then
    for i = 1, 7 do
      local x = info.stars[i] or { HUNDRED }
      list[i] = { got = has(v, c, i), hint = x[1], x = x, i = i }
    end
    out.count = say(count(v, c) .. " of 7", "gold", 1.4)
  else
    for _, x in ipairs(D.secrets) do if x.c == c then list[#list + 1] = { got = bit(v.stars[c], x.b), hint = x[1], x = x, i = #list + 1 } end end
    local n = 0
    for _, r in ipairs(list) do if r.got then n = n + 1 end end
    out.count = say(n .. " of " .. #list, "gold", 1.4)
  end
  local focus = state.focus
  if not list[focus] then
    focus = nil
    if info and list[v.act] and not list[v.act].got then focus = v.act end
    for i, r in ipairs(list) do if not focus and not r.got then focus = i end end
  end
  shown.stars, shown.first = {}, focus
  for i, r in ipairs(list) do
    if not r.got then shown.stars[#shown.stars + 1] = i end
    local color = i == focus and "gold" or r.got and "dim" or "white"
    local name = info and (i < 7 and starName(c, i, color, 1.35) or say("100 COINS", color, 1.35))
      or say(#list == 1 and "Red Coins" or ({ "At the end of the slide", "In less than 21 seconds" })[i], color, 1.35)
    out.rows[i] = { star = star(r.got), name = name, on = i == focus, i = i, extra = i == 7 and say(tostring(v.coins), color, 1.35) or nil, hasExtra = i == 7 }
  end
  local f = list[focus]
  if f then
    out.hint = say(f.hint, "white", 1.25, 356)
    local cap = info and warnText(v, c, f.i, f.x, true)
    if not info and f.x.switch and not bit(v.flags, D.caps[f.x.switch].bit) then
      out.warn = say("Press the big switch too: it puts the " .. D.caps[f.x.switch].name .. " in the courses.", "gold", 1.25, 356)
    elseif cap then out.warn = say(cap, "red", 1.25, 356)
    elseif info and info.tip then out.warn = say(info.tip, "soft", 1.25, 356)
    elseif c >= 16 and c <= 18 then out.warn = say("Bowser: grab his tail, spin him and let go towards a bomb." .. (c == 18 and " Three times." or ""), "soft", 1.25, 356) end
  else
    out.hint = say(info and "All seven stars. Nothing left here!" or "Nothing left here!", "green", 1.25, 356)
  end
  out.hasWarn = out.warn ~= nil
  return out
end

-- Courses with stars left: the open ones first.
local function todo(v)
  local open, closed = {}, {}
  for c, x in ipairs(D.courses) do
    if count(v, c) < 7 then
      local why = shut(v, x)
      local t = why and closed or open
      t[#t + 1] = { c = c, why = why, where = x.where }
    end
  end
  for _, x in ipairs(closed) do open[#open + 1] = x end
  return open
end
local function part(list, per)
  shown.count, shown.per = #list, per
  if state.from >= #list then state.from = 0 end
  local out = {}
  for i = state.from + 1, math.min(#list, state.from + per) do out[#out + 1] = list[i] end
  return out, math.floor(state.from / per) + 1, math.max(1, math.ceil(#list / per))
end

local function castlePage(v)
  local out = { rows = {}, head = hud("CASTLE"), total = hud("*x" .. v.total), goal = say(nextGoal(v), "white", 1.25, 356), next = say("Next", "gold", 1.25) }
  local list, at, of = part(todo(v), 4)
  for i, x in ipairs(list) do
    out.rows[i] = { name = courseName(x.c, x.why and "dim" or "white", 1.35), count = x.why and NONE or say(count(v, x.c) .. " of 7", "gold", 1.25),
      where = say(x.why or x.where .. ".", x.why and "red" or "soft", 1.25, 356) }
  end
  if #list == 0 then out.rows[1] = { name = say("All courses are done!", "green", 1.35), count = NONE, where = NONE } end
  return out, at, of
end

local NUMBER = { "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven" }
-- What the achievements still ask for in this place, besides what the stars say.
local function todoList(v, earned)
  local have, list, all = "\n" .. (earned or "") .. "\n", {}, D.todo[v.course] or {}
  for _, x in ipairs(all) do
    local text, chip, color, done = x[2], nil, "gold", have:find("\n" .. x[1] .. "\n", 1, true) ~= nil
    if x.up then
      text = (x.up == 1 and "Get the 1-up here" or "Get " .. NUMBER[x.up] .. " 1-ups in one visit") .. (x[2] and ", " .. x[2] or ".") .. " See the map."
    elseif x.red then text = "Get all eight red coins and their star without taking damage. See the map."
    elseif x.warp then
      text = (x.warp == 1 and "Use the warp here" or "Use both warps here in one visit") .. ": stand still on a purple ring on the map until you are gone."
    elseif x.all then
      local n = count(v, v.course)
      text, chip, done = "Get all seven stars.", n .. " of 7", done or n == 7
    elseif x.secrets then
      local n = 0
      for _, k in ipairs(D.secrets) do if bit(v.stars[k.c], k.b) then n = n + 1 end end
      chip, done = n .. " of 15", done or n == 15
    elseif x.cannons then
      local n = 0
      for c = 1, 23 do if u8(SAVES + 0x70 * (s16(FILE) - 1) + 0x0C + c) & 0x80 ~= 0 then n = n + 1 end end
      chip = n .. " of 11"
    elseif x.sub then
      local m = missable(v, earned)
      text, chip, color = m.text, m.chip, m.state == "lost" and "red" or m.state == "later" and "soft" or "gold"
      done = m.state == "done"
    elseif x.gone and not v.key2 then chip, color = "Later", "soft"
    elseif x.cap then done = done or bit(v.flags, D.caps[x.cap].bit) end
    if not done then list[#list + 1] = { title = x[1], text = text, chip = chip, color = color } end
  end
  return list, #all
end
local function todoRows(list, scale, room)
  local rows = {}
  for i, x in ipairs(list) do
    rows[i] = { name = say(x.title, "white", scale), chip = x.chip and say(x.chip, x.color, scale) or NONE, text = say(x.text, "soft", scale, room) }
  end
  return rows
end
local function todoPage(v, earned)
  local list, all = todoList(v, earned)
  local out = { title = v.course > 0 and courseName(v.course, "white", 1.6) or hud("CASTLE"), count = all > 0 and say(#list .. " left", "gold", 1.4) or NONE }
  local some, at, of = part(list, 4)
  out.rows = todoRows(some, 1.25, 356)
  out.none = #list == 0 and say(all > 0 and "Nothing more to do here! You have every achievement of this place." or "Nothing more to do here.", "green", 1.35, 356) or NONE
  return out, at, of
end

local function warpsLeft(v, earned)
  for _, x in ipairs(todoList(v, earned)) do
    for _, k in ipairs(D.todo[v.course]) do if k.warp and k[1] == x.title then return true end end
  end
  return false
end
local function mapPage(v, earned, w, h, scale)
  local m = M.view(v, w, h, state.mark, tick, star(true).src, warpsLeft(v, earned))
  local out = { map = m, title = v.course > 0 and courseName(v.course, "white", w < 500 and 1.3 or 2) or hud("CASTLE"), ready = m ~= nil }
  if not m then out.text = say("Drawing the map...", "dim", scale) return out end
  out.hasRed = m.red > 0
  out.redIcon, out.upIcon = M.icon("red"), M.icon("up")
  out.redN, out.upN = hud("x" .. m.red, 1.25), hud("x" .. m.up, 1.25)
  out.text = say(m.text or "No red coins or 1-ups left in this part.", m.text and "white" or "green", scale, w - 8)
  -- the other parts of the course, which the game loads on their own
  local parts, more = D.parts[v.course], {}
  if parts then for i, x in ipairs(parts) do
    if i ~= v.area then
      local has_ = {}
      if x[3] > 0 then has_[1] = x[3] .. " red coins" end
      if x[2] > 0 then has_[#has_ + 1] = x[2] .. (x[2] == 1 and " 1-up" or " 1-ups") end
      if #has_ > 0 then more[#more + 1] = x[1] .. ": " .. table.concat(has_, " and ") end
    end
  end end
  out.more = #more > 0 and say("Also in " .. table.concat(more, ", and in ") .. ".", "soft", scale, w - 8) or NONE
  out.hasMore = #more > 0
  return out
end
local function secretPage(v, earned)
  local open, closed, n = {}, {}, 0
  for _, x in ipairs(D.secrets) do
    if bit(v.stars[x.c], x.b) then n = n + 1
    else
      local why = shut(v, x)
      local t = why and closed or open
      t[#t + 1] = { x = x, why = why }
    end
  end
  for _, x in ipairs(closed) do open[#open + 1] = x end
  local out = { rows = {}, head = hud("SECRETS"), count = say(n .. " of 15", "gold", 1.4) }
  local list, at, of = part(open, 4)
  for i, r in ipairs(list) do
    out.rows[i] = { name = say(r.x.name, r.why and "dim" or "white", 1.35), hint = say((r.why and r.why .. ". " or "") .. r.x[1], r.why and "dim" or "soft", 1.25, 356) }
  end
  if #list == 0 then out.rows[1] = { name = say("You found every secret star!", "green", 1.35), hint = NONE } end
  return out, at, of
end

local TABS = { here = "Stars", map = "Map", todo = "To do", castle = "Castle", secrets = "Secrets" }
local function pages() return shown.inside and { "here", "map", "todo", "castle", "secrets" } or { "castle", "map", "todo", "secrets" } end
local function cornerPage(v, earned)
  local list, page = pages(), nil
  for _, p in ipairs(list) do if p == state.page then page = p end end
  page = page or list[1]
  shown.page = page
  local c, at, of = { tabs = {} }, 1, 1
  for i, p in ipairs(list) do c.tabs[i] = { i = p, name = say(TABS[p], p == page and "gold" or "soft", 1.25), on = p == page } end
  if page == "here" then c.isHere, c.p = true, coursePage(v)
  elseif page == "map" then c.isMap, c.p = true, mapPage(v, earned, 372, 236, 1.25)
  elseif page == "todo" then c.isTodo = true c.p, at, of = todoPage(v, earned)
  elseif page == "castle" then c.isCastle = true c.p, at, of = castlePage(v)
  else c.isSecrets = true c.p, at, of = secretPage(v, earned) end
  c.hasMore = of > 1
  c.more = of > 1 and say("List " .. at .. " of " .. of, "dim", 1.25) or NONE
  return c
end

-- ================================================================== a display of its own
local function screenPage(v, earned, out)
  local pick = state.pick
  local view = state.view or "stars"
  if not pick then
    pick = v.course >= 1 and v.course <= 15 and v.course or v.course >= 16 and 16 or nil
    if not pick then local t = todo(v)[1] pick = t and t.c or 16 end
  end
  shown.pick = pick
  local s = { total = hud("*x" .. v.total, 2), next = say("Next", "gold", 1.35), goal = say(nextGoal(v), "white", 1.35, 700), list = {} }
  for c, x in ipairs(D.courses) do
    local why, n = shut(v, x), count(v, c)
    s.list[c] = { i = c, name = courseName(c, c == pick and "gold" or (why or n == 7) and "dim" or "white", 1.35), on = c == pick, star = star(n == 7), n = say(tostring(n), why and "dim" or n == 7 and "green" or "gold", 1.35) }
  end
  local found = 0
  for _, x in ipairs(D.secrets) do if bit(v.stars[x.c], x.b) then found = found + 1 end end
  s.list[16] = { i = 16, name = say("Castle Secret Stars", pick == 16 and "gold" or found == 15 and "dim" or "white", 1.35), on = pick == 16, star = star(found == 15), n = say(tostring(found), found == 15 and "green" or "gold", 1.35) }
  s.tabs = {}
  for i, t in ipairs({ { "stars", "Stars" }, { "map", "Map" }, { "todo", "To do" } }) do s.tabs[i] = { i = t[1], name = say(t[2], t[1] == view and "gold" or "soft", 1.5), on = t[1] == view } end
  if view == "map" then
    s.isMap, s.p = true, mapPage(v, earned, 640, 384, 1.25)
    s.title, s.count = s.p.title, NONE
  elseif view == "todo" then
    local list, all = todoList(v, earned)
    s.isTodo = true
    s.title, s.count = v.course > 0 and courseName(v.course, "white", 2) or hud("CASTLE", 1.8), all > 0 and say(#list .. " left", "gold", 1.4) or NONE
    s.rows = todoRows(list, 1.25, 630)
    s.none = #list == 0 and say("Nothing more to do here!", "green", 1.5) or NONE
  elseif pick <= 15 then
    local x, inside = D.courses[pick], v.course == pick
    local why = shut(v, x)
    s.isCourse, s.title, s.rows = true, courseName(pick, "white", 2), {}
    s.where = say(x.where .. "." .. (x.tip and " " .. x.tip or ""), "soft", 1.2, 640)
    s.count = say(why or count(v, pick) .. " of 7", why and "red" or "gold", 1.4)
    for i = 1, 7 do
      local star_, got = x.stars[i] or { HUNDRED }, has(v, pick, i)
      local now = inside and i == v.act and not got
      local name = i < 7 and starName(pick, i, now and "gold" or got and "dim" or "white", 1.4) or say("100 COINS", got and "dim" or "white", 1.4)
      local warn = not got and i < 7 and warnText(v, pick, i, star_, inside)
      s.rows[i] = { star = star(got), name = name, on = now, hint = say(star_[1], got and "dim" or "soft", 1.2, 606),
        extra = warn and say(warn, "red", 1.1) or i == 7 and say((inside and "Now " .. v.coins or "Most so far: " .. v.best[pick]), "gold", 1.2) or NONE }
    end
  else
    s.isSecrets, s.title, s.rows = true, hud("SECRETS", 1.8), {}
    s.count = say(found .. " of 15", "gold", 1.4)
    for i, x in ipairs(D.secrets) do
      local got = bit(v.stars[x.c], x.b)
      local why = not got and shut(v, x)
      s.rows[i] = { star = star(got), name = say(x.name, (got or why) and "dim" or "white", 1.2), hint = say(why and why .. "." or x[1], (got or why) and "dim" or "soft", 1.05, 292) }
    end
  end
  out.s = s
end

-- ================================================================== what the program calls
local was = {}
function update(ui)
  ui = ui or {}
  tick, spent = tick + 1, 0
  if not playing() then return { waiting = true, ready = false, warn = { show = false } } end
  local v = readSave()
  -- another place: back to its own page
  if was.course ~= v.course or was.file ~= s16(FILE) then state = { from = 0, touched = -1000 } was = { course = v.course, file = s16(FILE), sub = was.sub, area = was.area } end
  if tick - state.touched > IDLE and state.page ~= "map" and state.view ~= "map" then state = { from = 0, touched = -1000 } end
  shown.inside = v.course >= 1 and v.course <= 24
  shown.corner = ui.view ~= "screen"
  local out = { waiting = false, ready = true, warn = { show = false } }
  if shown.corner then out.c = cornerPage(v, ui.earned) else screenPage(v, ui.earned, out) end

  -- before the way to Bowser in the Fire Sea is taken: a warning in the basement and in his course
  local risk = missable(v, ui.earned).state == "open" and bit(v.flags, 8) and (v.level == 6 and v.area == 3 or v.level == 19 or v.level == 33 or v.level == 23)
  local spot = risk and v.level or 0
  if spot ~= was.sub then was.sub = spot alarm = risk and tick + 48 or 0 end
  if risk and tick < alarm then
    out.warn = { show = true, title = say("This can be missed", "gold", 1.25), name = say(MISSABLE, "white", 1.35),
      text = say("Take the red coins of Dire, Dire Docks before you beat Bowser in the Fire Sea. His submarine leaves then.", "soft", 1.25, 356) }
  end
  return out
end

actions = {}
-- a new number makes the program ask for the values again right away
local function touch() state.touched = tick return { set = { n = tostring(tick) .. tostring(state.page) .. tostring(state.focus) .. state.from .. tostring(state.pick) .. tostring(state.view) .. tostring(state.mark) } } end
function actions.focus(i) state.focus = tonumber(i) return touch() end
function actions.pick(i) state.pick, state.view = tonumber(i), nil return touch() end
function actions.tab(i)
  if shown.corner then state.page, state.from, state.focus, state.mark = i, 0, nil, nil else state.view, state.mark = i, nil end
  return touch()
end
function actions.mark(i) state.mark = i return touch() end
function actions.guideNext()
  if not shown.corner then
    local after = { stars = "map", map = "todo", todo = "stars" }
    return actions.tab(after[state.view or "stars"])
  end
  local list = pages()
  local n = 1
  for i, p in ipairs(list) do if p == shown.page then n = i end end
  return actions.tab(list[n % #list + 1])
end
function actions.guideMore()
  if shown.page == "map" and shown.corner or not shown.corner and state.view == "map" then state.mark = M.near() return touch() end
  if not shown.corner then state.pick, state.view = (shown.pick or 0) % 16 + 1, nil return touch() end
  if shown.page == "here" then
    local now = 0
    for i, k in ipairs(shown.stars) do if k == (state.focus or shown.first) then now = i end end
    state.focus = shown.stars[now % math.max(1, #shown.stars) + 1]
  else
    state.from = state.from + shown.per
    if state.from >= shown.count then state.from = 0 end
  end
  return touch()
end
