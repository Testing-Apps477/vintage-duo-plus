-- Fire Emblem: Blazing Blade (GBA; Europe AE7Y, USA AE7E) companion. The pixel-art pages of khumam's Fire Emblem
-- Companion (army list, the unit, the convoy, chapter status; equip and convoy moves with the player's permission),
-- with the stats and inventory on one Unit page, supports with their progress, and the chapter map of the builder's
-- plain pack: the fielded roster (tap to bring the game's cursor there), the danger zone and how many enemies can
-- reach each unit, and a move preview while a unit is picked. Names, portraits and icons come from the player's ROM.
-- RAM / ROM map and how it was found: NOTES.md. The map, movement and danger code: map.lua.

local CODE = "AE7Y"
local CODES = { ["AE7Y"] = true, ["AE7E"] = true }   -- both releases; RELEASES below has their ROM tables
actions = actions or {}
local MAP = pack.require("map")
local HINTS = pack.require("hints")

-- RAM
local UNITS, USTRIDE, NBLUE = 0x0202BD50, 0x48, 62
local RED, NRED = 0x0202CEC0, 50
local CHAP = 0x0202BBF8          -- +0 play time (frames), +8 funds, +0xE chapter, +0x10 turn, +0x1B mode (3 Hector)
local CONVOY, NCONVOY = 0x0203A720, 100
local BATTLE = 0x0203A3F0        -- the battle struct the game fills for the unit on its stat screen / forecast

-- ROM, per release. RAM is the same in both: every RAM address above is used by the same code in each ROM.
-- USA addresses were read from the literal pools of the same functions in the USA ROM (2026-11-30).
local RELEASES = {
  AE7Y = { hbase = 0x08C34E30, hrootp = 0x08C3979C, text = 0x08C397A0, chars = 0x08CA3EC8, items = 0x08CA92DC,   -- Europe (En, Es, It)
           portraits = 0x08D5D634, icons = 0x081E5190, iconpal = 0x081EB190, sympal = 0x081EB1B0, chapters = 0x08D612B0 },
  AE7E = { hbase = 0x08B7D71C, hrootp = 0x08B808A8, text = 0x08B808AC, chars = 0x08BDCE18, items = 0x08BE222C,   -- USA
           portraits = 0x08C96584, icons = 0x080C5EA4, iconpal = 0x080CBEA4, sympal = 0x080CBEC4, chapters = 0x08C9A200 },
}
local REL = RELEASES[mem.read(0x080000AC, 4)] or RELEASES[CODE]
local HBASE, HROOTP, TEXT = REL.hbase, REL.hrootp, REL.text
local CHARS, ITEMS = REL.chars, REL.items
local PORTRAITS = REL.portraits
local ICONS, ICONPAL, SYMPAL = REL.icons, REL.iconpal, REL.sympal   -- items / weapon-type + affinity symbols
local CHAPTERS = REL.chapters

local HIDDEN = "?????????"
local SUBPAGES = { unit = true, items = true, weapons = true }   -- UNIT's three pages, as the game's unit screen
local MAPBOX_W, MAPBOX_H = 132, 140   -- the Map page's picture box, in ap (art/layout.py .mapzoom)
local WTYPES = { "Sword", "Lance", "Axe", "Bow", "Staff", "Anima", "Light", "Dark" }
local AFF = { "Fire", "Thunder", "Wind", "Ice", "Dark", "Light", "Anima" }
local COND = { [0] = "---", "Poison", "Sleep", "Silence", "Berserk", "Attack", "Defense", "Critical", "Avoid",
               "Sick", "Recover", "Petrify", "Stone" }

local function rom(a) return a >= 0x08000000 and a < 0x09000000 end

-- ---------------------------------------------------------------- text (the game's Huffman-coded strings)
local ROOT
local tcache = {}
local function text(id, oneLine)
  local key = id * 2 + (oneLine and 1 or 0)
  if tcache[key] then return tcache[key] end
  local p = mem.u32(TEXT + id * 4) & 0x7FFFFFFF
  local out, node, n, done = {}, ROOT, 0, false
  local function put(c)
    if c == 1 then out[#out + 1] = oneLine and " " or "\n"
    elseif c >= 0x20 and c < 0x80 then out[#out + 1] = string.char(c)
    elseif c >= 0x80 then out[#out + 1] = utf8.char(c) end
  end
  while not done and n < 400 do
    local b = mem.u8(p); p = p + 1; n = n + 1
    for k = 0, 7 do
      local off = ((b >> k) & 1) == 1 and mem.u16(node + 2) or mem.u16(node)
      node = HBASE + off * 4
      local v = mem.u32(node)
      if v & 0x80000000 ~= 0 then
        local c = v & 0xFFFF
        if c & 0xFF00 ~= 0 then put(c & 0xFF); put(c >> 8)
        elseif c == 0 then done = true; break
        else put(c) end
        node = ROOT
      end
    end
  end
  local s = table.concat(out):gsub("^%s+", ""):gsub("%s+$", "")
  tcache[key] = s
  return s
end

-- ---------------------------------------------------------------- items
local icache = {}
local function item(id)
  if icache[id] then return icache[id] end
  local r = ITEMS + id * 0x24
  local attr = mem.u32(r + 8)
  local rng = mem.u8(r + 0x19)
  local it = {
    id = id, name = text(mem.u16(r)), type = mem.u8(r + 7), attr = attr,
    weapon = attr & 1 ~= 0, staff = attr & 4 ~= 0, unbreakable = attr & 8 ~= 0,
    uses = mem.u8(r + 0x14), mt = mem.u8(r + 0x15), hit = mem.u8(r + 0x16), wt = mem.u8(r + 0x17),
    crit = mem.u8(r + 0x18), rmin = rng >> 4, rmax = rng & 15, rank = mem.u8(r + 0x1C), icon = mem.u8(r + 0x1D),
  }
  it.rng = (it.rmin == it.rmax) and tostring(it.rmin) or (it.rmin .. "-" .. it.rmax)
  icache[id] = it
  return it
end

local function icon(n)
  return gfx.decode({ tiles = ICONS + n * 0x80, palette = (n >= 0x70 and n < 0x84) and SYMPAL or ICONPAL, width = 16, height = 16 })
end

local function rankLetter(v)
  if v == 0 then return "-" elseif v < 31 then return "E" elseif v < 71 then return "D" elseif v < 121 then return "C"
  elseif v < 181 then return "B" elseif v < 251 then return "A" else return "S" end
end
local RANKS = { 1, 31, 71, 121, 181, 251 }
local function rankBar(v)        -- progress to the next letter, 0..100
  if v == 0 then return 0 end
  if v >= 251 then return 100 end
  for i = 1, #RANKS - 1 do
    if v < RANKS[i + 1] then return math.floor((v - RANKS[i]) * 100 / (RANKS[i + 1] - RANKS[i])) end
  end
  return 100
end

-- ---------------------------------------------------------------- portraits
local function portrait(pid)
  if pid == 0 then return nil end
  local e = PORTRAITS + pid * 0x1C
  local main, mini, pal, card = mem.u32(e), mem.u32(e + 4), mem.u32(e + 8), mem.u32(e + 0x10)
  if not rom(pal) then return nil end
  local p = {}
  if not rom(main) then
    -- generic soldiers have no face sheet, only the game's 80 x 72 class card (same palette)
    if not rom(card) then return nil end
    local ok, k = pcall(gfx.decode, { tiles = card, palette = pal, width = 80, height = 72, lz77 = mem.u8(card) == 0x10 })
    p.card = ok and k or nil
    return p.card and p or nil
  end
  local ok, k = pcall(gfx.decode, { tiles = main, palette = pal, width = 256, height = 32, lz77 = mem.u8(main) == 0x10 })
  p.sheet = ok and k or nil
  if rom(mini) then
    local ok2, k2 = pcall(gfx.decode, { tiles = mini, palette = pal, width = 32, height = 32, lz77 = mem.u8(mini) == 0x10 })
    p.mini = ok2 and k2 or nil
  end
  return p
end

-- ---------------------------------------------------------------- units
local function s8(v) return v >= 128 and v - 256 or v end

local function readUnit(a)
  local pc = mem.u32(a)
  if not rom(pc) then return nil end
  local st = mem.u32(a + 0xC)
  if st & 0x4 ~= 0 then return nil end           -- dead
  local pk = mem.u32(a + 4)
  local u = { addr = a, pc = pc, pk = pk, state = st, deployed = st & 0xC == 0 }
  u.cid = mem.u8(pc + 4)
  u.name = text(mem.u16(pc))
  u.cls = rom(pk) and text(mem.u16(pk)) or "?"
  u.lv, u.exp = mem.u8(a + 8), mem.u8(a + 9)
  u.mhp, u.hp = mem.u8(a + 0x12), mem.u8(a + 0x13)
  u.str, u.skl, u.spd = mem.u8(a + 0x14), mem.u8(a + 0x15), mem.u8(a + 0x16)
  u.def, u.res, u.lck = mem.u8(a + 0x17), mem.u8(a + 0x18), mem.u8(a + 0x19)
  u.con = (rom(pk) and mem.u8(pk + 0x11) or 0) + s8(mem.u8(pc + 0x13)) + s8(mem.u8(a + 0x1A))
  u.movBase = rom(pk) and mem.u8(pk + 0x12) or 0
  u.movBonus = s8(mem.u8(a + 0x1D))
  u.rescue = mem.u8(a + 0x1B)
  u.cond = mem.u8(a + 0x30) & 0x0F
  u.aff = mem.u8(pc + 9)
  u.pid = mem.u16(pc + 6)
  if u.pid == 0 and rom(pk) then u.pid = mem.u16(pk + 8) end   -- generic soldiers: their class's portrait
  u.ab = (rom(pk) and mem.u32(pk + 0x28) or 0) | mem.u32(pc + 0x28)
  u.caps = rom(pk) and { mem.u8(pk + 0x13), mem.u8(pk + 0x14), mem.u8(pk + 0x15), mem.u8(pk + 0x16), mem.u8(pk + 0x17),
                         mem.u8(pk + 0x18) } or { 60, 20, 20, 20, 20, 20 }
  u.items = {}
  for s = 0, 4 do
    local v = mem.u16(a + 0x1E + s * 2)
    if v & 0xFF ~= 0 then u.items[#u.items + 1] = { id = v & 0xFF, left = v >> 8, slot = s } end
  end
  u.ranks = {}
  for i = 0, 7 do u.ranks[i + 1] = mem.u8(a + 0x28 + i) end
  return u
end

local function army()
  local list = {}
  for k = 0, NBLUE - 1 do
    local u = readUnit(UNITS + k * USTRIDE)
    if u then u.k = #list + 1; list[#list + 1] = u end
  end
  return list
end

-- first weapon this unit can wield = the equipped one (the game marks it E)
local function equipped(u)
  for _, s in ipairs(u.items) do
    local it = item(s.id)
    if it.weapon and it.type <= 7 and u.ranks[it.type + 1] >= it.rank and u.ranks[it.type + 1] > 0 then return s, it end
  end
  return nil
end

local function battleStats(u)
  local s, w = equipped(u)
  local as = u.spd - math.max(0, (w and w.wt or 0) - u.con)
  local crit = math.floor(u.skl / 2) + (w and w.crit or 0) + ((u.ab & 0x40) ~= 0 and 15 or 0)
  local r = {
    atk = w and (u.str + w.mt) or "--", hit = w and (u.skl * 2 + math.floor(u.lck / 2) + w.hit) or "--",
    avoid = as * 2 + u.lck, crit = w and crit or "--", rng = w and w.rng or "--", fromGame = false,
  }
  -- the game's own numbers (with support and tactician bonuses) when it has this unit in its battle struct
  if mem.u32(BATTLE) == u.pc and w and mem.u16(BATTLE + 0x1E) == mem.u16(u.addr + 0x1E) then
    r.atk, r.hit, r.avoid, r.crit = mem.s16(BATTLE + 0x5A), mem.s16(BATTLE + 0x60), mem.s16(BATTLE + 0x62), mem.s16(BATTLE + 0x66)
    r.fromGame = true
  end
  return r
end

local function aid(u)
  if u.ab & 1 ~= 0 then return ((u.ab & 0x4000) ~= 0 and 20 or 25) - u.con end
  return u.con - 1
end

-- ---------------------------------------------------------------- live alerts
local seenLv, seenCid, primed = {}, {}, false
local toast, tick, toastId = nil, 0, 0
local lastHov, pendingHov = 0, nil   -- the unit under the game's cursor last update; one the Unit page has yet to show
local lastUsub = "unit"              -- the UNIT page last shown (Personal data, Items or Weapon level)

local function watch(list)
  local news
  for _, u in ipairs(list) do
    local old = seenLv[u.cid]
    if primed then
      if old == nil then news = { title = "JOINED THE ARMY", name = u.name, sub = u.cls, k = u.k, pid = u.pid }
      elseif u.lv > old and u.lv - old <= 2 then
        news = { title = "LEVEL UP!", name = u.name, sub = "LV " .. old .. " > " .. u.lv, k = u.k, pid = u.pid }
      end
    end
    seenLv[u.cid] = u.lv
  end
  primed = true
  if news then toastId = toastId + 1; news.id = toastId; news.untilTick = tick + 24; toast = news end
end

-- ---------------------------------------------------------------- pages
local function clamp(v, lo, hi) v = tonumber(v) or lo; if v < lo then return lo elseif v > hi then return hi end return v end

local function unitRow(u, sel)
  local p = portrait(u.pid)
  local d = u.danger or 0
  return { k = u.k, name = u.name, lv = "LV " .. u.lv, hp = u.hp .. "/" .. u.mhp, mini = p and p.mini or "",
           hasMini = p and p.mini ~= nil, sel = u.k == sel, off = not u.deployed, hot = d > 0, danger = tostring(d),
           cls = u.cls, lvn = tostring(u.lv), e = u.exp == 255 and "--" or tostring(u.exp), hpv = tostring(u.hp),
           mhp = tostring(u.mhp) }
end

-- ---------------------------------------------------------------- the map and the danger counts (map.lua)
local function plural(n) return n == 1 and "1 enemy" or (n .. " enemies") end

local function dangerText(n, counting, name)
  if counting then return "Checking enemies..." end
  local who = name and (" reach " .. name .. " here") or " attack"
  if n == 0 then return name and ("No enemy can" .. who) or "Safe this turn" end
  return plural(n) .. " can" .. who
end

-- One row of the Map page's list: mini portrait, name, HP as numbers and a short bar, and (army) how many enemies can
-- attack where the unit stands.
local function mapRow(m, u, picked, n, counting)
  local p = portrait(u.pid) or {}
  return {
    id = m.id, k = u.k or 0, name = u.name, mini = p.mini or "", hasMini = p.mini ~= nil,
    sheet = p.sheet or "", faceOnly = p.mini == nil and p.sheet ~= nil, fogArg = m.fog and "1" or "",
    card = p.card or "", cardOnly = p.card ~= nil,
    hp = m.hp .. "/" .. m.mhp, hpPct = math.floor(m.hp * 100 / math.max(1, m.mhp)) .. "%", low = m.hp * 3 <= m.mhp,
    danger = tostring(n or 0), hot = not counting and (n or 0) > 0, sel = m.id == picked,
    acted = m.id < 64 and m.state & 0x2 ~= 0, fog = m.fog == true,
  }
end

-- Reads the board once: the danger count of every fielded army unit (u.danger), and the Map page and move preview.
local function mapView(list, ui)
  local mp = { has = false, none = true, status = "The map shows here during a chapter.", roster = {}, noRoster = true,
               fielded = "0", title = "", image = "", dangerOn = ui.dangerOff ~= "1", cursorText = "", cursorHot = false,
               cursorSafe = false, player = "0", enemy = "0", ally = "0", turn = "-", hoverId = 0, greens = {}, foes = {},
               taps = {}, total = "0", imgL = "0%", imgT = "0%", imgW = "100%", imgH = "100%",
               fogOn = ui.fogShow == "1", hasFog = false, fogBtn = ui.fogShow == "1", hidden = 0, hiddenText = "", enemyHead = "0" }
  mp.dangerLabel, mp.dangerToggle, mp.dangerHidToggle, mp.dangerHidOn = mp.dangerOn and "ON" or "OFF", mp.dangerOn and "1" or "", "", false
  mp.fOpen, mp.gOpen, mp.eOpen = ui.fShut ~= "1", ui.gOpen == "1", ui.eShut ~= "1"
  mp.fToggle, mp.gToggle, mp.eToggle = mp.fOpen and "1" or "", mp.gOpen and "" or "1", mp.eOpen and "1" or ""
  local function arrow(open) return open and "asset:ui/arrow-d.png" or "asset:ui/arrow-r.png" end
  mp.fArrow, mp.gArrow, mp.eArrow = arrow(mp.fOpen), arrow(mp.gOpen), arrow(mp.eOpen)
  -- "Fog ON" while the fog hides enemies, "Fog OFF" once they are revealed (ui.fogShow)
  mp.fogLabel = mp.fogOn and "OFF" or "ON"
  mp.fogHiding = not mp.fogOn
  mp.fogToggle = mp.fogOn and "" or "1"
  local mv = { on = false, text = "", hot = false, safe = false }
  local b = MAP.board()
  if not b then return mp, mv end
  -- Fog: enemies the fog hides are counted always (so the toggle shows only on fog maps); listed, drawn and counted
  -- in the danger zone only while the Fog toggle is on.
  local all, allById = MAP.units(b, true)
  local units, byId = {}, {}
  for _, m in ipairs(all) do
    if m.fog then mp.hidden = mp.hidden + 1 end
    if mp.fogOn or not m.fog then units[#units + 1] = m; byId[m.id] = m end
  end
  mp.hasFog = mp.hidden > 0
  mp.fogBtn = mp.hasFog or mp.fogOn
  mp.hiddenText = mp.hidden > 0 and ("+" .. mp.hidden) or ""
  -- Danger cycles ON -> HIDDEN (fog maps only: the zone of the hidden enemies alone) -> OFF. It only changes what is
  -- drawn: the counts (rows, cursor, UNIT) always come from the enemies the Fog toggle shows.
  local dmode = ui.dangerOff == "1" and "off" or (ui.dangerHid == "1" and mp.hasFog) and "hidden" or "on"
  mp.dangerOn, mp.dangerHidOn = dmode == "on", dmode == "hidden"
  mp.dangerLabel = dmode == "on" and "ON" or dmode == "hidden" and "HIDDEN" or "OFF"
  local nextMode = dmode == "on" and (mp.hasFog and "hidden" or "off") or dmode == "hidden" and "off" or "on"
  mp.dangerToggle = nextMode == "off" and "1" or ""
  mp.dangerHidToggle = nextMode == "hidden" and "1" or ""
  local counts, nEnemies = MAP.danger(b, units, item)
  local counting = counts == nil
  counts = counts or {}
  -- what the picture shows: the counted zone, or (HIDDEN) the zone of the hidden enemies, drawn with their markers
  local drawCounts, drawById = counts, byId
  if mp.dangerHidOn then
    local hid = {}
    drawById = setmetatable({}, { __index = byId })
    for _, m in ipairs(all) do if m.fog then hid[#hid + 1] = m; drawById[m.id] = m end end
    drawCounts = MAP.danger(b, hid, item, "hidden")
  end

  local pl, en, al = 0, 0, 0
  for _, m in ipairs(units) do
    if m.id < 64 then pl = pl + 1 elseif m.id < 128 then al = al + 1 else en = en + 1 end
  end
  local seenEn = en
  for _, m in ipairs(units) do if m.fog then seenEn = seenEn - 1 end end
  mp.player, mp.enemy, mp.ally = tostring(pl), tostring(en), tostring(al)
  mp.enemyHead = (mp.fogOn and mp.hidden > 0) and (seenEn .. "+" .. mp.hidden) or tostring(en)
  mp.turn = tostring(math.max(1, mem.u16(MAP.TURN)))

  -- army unit <-> map id: a player unit's id is its slot in the unit table, plus one
  local byAddr = {}
  for _, u in ipairs(list) do byAddr[u.addr] = u end
  local roster = {}
  local picked = tonumber(ui.mapSel) or 0
  for _, m in ipairs(units) do
    if m.id < 64 then
      local u = byAddr[m.addr]
      local n = counts[m.y * b.w + m.x] or 0
      if u then
        u.danger = counting and 0 or n
        roster[#roster + 1] = mapRow(m, u, picked, n, counting)
      end
    end
  end
  mp.roster, mp.noRoster, mp.fielded = roster, #roster == 0, tostring(#roster)

  -- The list's sections: Fielded and Enemies start open, Green closed (ui.fShut / ui.gOpen / ui.eShut). Green and
  -- enemy rows are only read while their section is open.
  mp.fEmpty = mp.fOpen and #roster == 0
  local greens, foes = {}, {}
  for _, m in ipairs(units) do
    if m.id >= 65 and ((m.id < 128 and mp.gOpen) or (m.id >= 128 and mp.eOpen)) then
      local u = readUnit(m.addr)
      if u then
        u.k = 0
        local row = mapRow(m, u, picked, 0, true)
        if m.id < 128 then greens[#greens + 1] = row else foes[#foes + 1] = row end
      end
    end
  end
  mp.greens, mp.foes = greens, foes
  mp.gEmpty, mp.eEmpty = mp.gOpen and al == 0, mp.eOpen and en == 0
  mp.total = tostring(pl + al + en)

  -- Tap targets over the map picture: one per unit, at its tile. The picture is fitted (centred) into the map box
  -- here, in percent of the box, so the targets line up whatever the box's size in pixels; a target is at least
  -- MINTAP of the box wide so small tiles stay tappable.
  local BW, BH, MINTAP = MAPBOX_W, MAPBOX_H, 8
  local ts = math.min(BW / b.w, BH / b.h)
  local ox, oy = (BW - b.w * ts) / 2, (BH - b.h * ts) / 2
  local function pc(v, of) return string.format("%.3f%%", v * 100 / of) end
  mp.imgL, mp.imgT, mp.imgW, mp.imgH = pc(ox, BW), pc(oy, BH), pc(b.w * ts, BW), pc(b.h * ts, BH)
  local tw = math.max(ts, MINTAP)
  local taps = {}
  for _, m in ipairs(units) do
    if m.fog then goto skip end                -- the game's cursor can't be sent to a unit the fog hides
    local u = m.id < 64 and byAddr[m.addr] or nil
    local cx, cy = ox + (m.x + 0.5) * ts, oy + (m.y + 0.5) * ts
    taps[#taps + 1] = { id = m.id, k = u and u.k or 0, sel = m.id == picked,
                        l = pc(cx - tw / 2, BW), t = pc(cy - tw / 2, BH), w = pc(tw, BW), h = pc(tw, BH) }
    ::skip::
  end
  mp.taps = taps

  local chap = mem.u8(CHAP + 0xE)
  local mode = mem.u8(CHAP + 0x1B)
  mp.title = text(mem.u16(CHAPTERS + chap * 0x98 + (mode == 3 and 0x72 or 0x70)), true)

  local cx, cy = mem.u16(MAP.CURSOR), mem.u16(MAP.CURSOR + 2)
  local onMap = cx < b.w and cy < b.h
  -- The game leaves a unit the fog hides off its unit map, so a shown hidden enemy is drawn from its own position.
  local fogAt = {}
  for _, m in ipairs(all) do if m.fog and drawById[m.id] then fogAt[m.y * b.w + m.x] = m end end
  local img, why = MAP.picture(b, { fogAt = fogAt, counts = drawCounts or {}, showDanger = dmode ~= "off" and drawCounts ~= nil and not counting, byId = drawById,
                                    cursor = onMap and { x = cx, y = cy } or nil, picked = picked })
  mp.has, mp.none, mp.image = img ~= nil, img == nil, img or ""
  if not img then mp.status = "Map picture unavailable: " .. tostring(why) end

  if onMap then
    local n = counts[cy * b.w + cx] or 0
    local occ = b.units[cy]:byte(cx + 1)
    local who = occ ~= 0 and byId[occ] or nil
    if who then mp.hoverId = who.id end
    if counting then mp.cursorText = "Checking " .. plural(nEnemies) .. "..."
    else
      mp.cursorText = "Cursor: " .. (n == 0 and "safe from enemies" or (plural(n) .. " can attack"))
      mp.cursorHot, mp.cursorSafe = n > 0, n == 0
    end
    -- The move preview: a player unit is picked (the game hides its map sprite while you choose where it goes and
    -- while its command menu is open), so the cursor sits on the tile it is moving to.
    if mem.u8(MAP.PHASE) == 0 then
      local a = mem.u32(MAP.ACTIVE)
      local id = (a >= MAP.BLUE and a < MAP.BLUE + 62 * 0x48 and (a - MAP.BLUE) % 0x48 == 0) and ((a - MAP.BLUE) // 0x48 + 1) or 0
      local m = id > 0 and byId[id] or nil
      if m and m.state & 0x1 ~= 0 and not counting then
        local u = byAddr[m.addr]
        mv.on = true
        mv.hot, mv.safe = n > 0, n == 0
        mv.text = (u and u.name or "This unit") .. (n == 0 and ": no enemy can attack this tile" or (": " .. plural(n) .. " can attack this tile"))
      end
    end
  end
  return mp, mv, { board = b, byId = byId, counting = counting, units = units }   -- for the Unit page's enemy reach
end

local function head(u, out)
  local p = portrait(u.pid) or {}
  out.u = { name = u.name, cls = u.cls, lv = tostring(u.lv), exp = u.exp == 255 and "--" or string.format("%02d", u.exp),
            hp = u.hp .. "/" .. u.mhp, hpv = tostring(u.hp), mhp = tostring(u.mhp), sheet = p.sheet or "",
            hasSheet = p.sheet ~= nil, card = p.card or "", cardOnly = p.card ~= nil, pos = u.k .. " / ", k = u.k }
  -- the equipped weapon under LV / HP (the game shows it on the map's unit window)
  local _, w = equipped(u)
  out.u.wpn = w and w.name or "No weapon"
  out.u.wpnIcon = w and icon(w.icon) or ""
  out.u.hasWpn = w ~= nil
end

local STATROWS = { { "Str", "str", 2 }, { "Skill", "skl", 3 }, { "Spd", "spd", 4 }, { "Luck", "lck", 0 },
                   { "Def", "def", 5 }, { "Res", "res", 6 } }

local function personal(u, list)
  local rows = {}
  for _, r in ipairs(STATROWS) do
    local v = u[r[2]]
    local cap = r[3] == 0 and 30 or u.caps[r[3]]
    rows[#rows + 1] = { label = r[1], value = tostring(v), pct = string.format("%d%%", math.min(100, math.floor(v * 100 / math.max(cap, 1)))),
                        max = v >= cap }
  end
  local trv = "---"
  if u.rescue ~= 0 then
    for _, o in ipairs(list) do if mem.u8(o.addr + 0xB) == u.rescue then trv = o.name end end
  end
  local grid = {}
  for _, r in ipairs(rows) do grid[#grid + 1] = { label = r.label == "Skill" and "Skl" or r.label == "Luck" and "Lck" or r.label,
                                                   value = r.value, max = r.max, pct = r.pct, bar = true } end
  local mov = u.movBase + math.max(0, u.movBonus)
  grid[#grid + 1] = { label = "Mov", value = tostring(mov), max = u.movBonus > 0, pct = "0%", bar = false }
  grid[#grid + 1] = { label = "Con", value = tostring(u.con), max = false, pct = "0%", bar = false }
  grid[#grid + 1] = { label = "Aid", value = tostring(aid(u)), max = false, pct = "0%", bar = false }
  return {
    rows = rows, grid = grid,
    move = tostring(u.movBase), moveBonus = u.movBonus > 0 and ("+" .. u.movBonus) or "", con = tostring(u.con),
    aid = tostring(aid(u)), trv = trv, affin = AFF[u.aff] or "---", affIcon = u.aff > 0 and icon(0x79 + u.aff) or "",
    hasAff = u.aff > 0 and u.aff <= 7, noAff = not (u.aff > 0 and u.aff <= 7), cond = COND[u.cond] or "---",
  }
end

local function itemsPage(u, ui)
  local s, w = equipped(u)
  local rows = {}
  local sel = clamp(ui.slot, 0, 4)
  for i, e in ipairs(u.items) do
    local it = item(e.id)
    local healer = it.name == "Vulnerary" or it.name == "Elixir"
    rows[#rows + 1] = { slot = e.slot, name = it.name, icon = icon(it.icon),
                        uses = it.unbreakable and "--" or (e.left .. "/" .. it.uses), eq = s ~= nil and s.slot == e.slot,
                        sel = e.slot == sel, canEquip = it.weapon and not (s and s.slot == e.slot) and it.type <= 7 and u.ranks[it.type + 1] >= it.rank,
                        canUse = healer and u.hp < u.mhp,
                        info = it.weapon and ("Mt " .. it.mt .. " Hit " .. it.hit .. " Wt " .. it.wt) or (it.staff and "Staff" or "Item") }
  end
  local b = battleStats(u)
  local selRow
  for _, r in ipairs(rows) do if r.sel then selRow = r end end
  return {
    rows = rows, empty = #rows == 0, full = #u.items >= 5,
    atk = tostring(b.atk), hit = tostring(b.hit), avoid = tostring(b.avoid), crit = tostring(b.crit), rng = tostring(b.rng),
    source = b.fromGame and "As the game shows" or "Before support bonuses",
    selName = selRow and selRow.name or "Tap an item", hasSel = selRow ~= nil, selSlot = selRow and selRow.slot or -1,
    canEquip = selRow ~= nil and selRow.canEquip, canUse = selRow ~= nil and selRow.canUse,
    noEquip = not (selRow ~= nil and selRow.canEquip), noUse = not (selRow ~= nil and selRow.canUse),
    noSel = selRow == nil, canTake = #u.items < 5, cantTake = #u.items >= 5,
    selInfo = selRow and selRow.info or "Tap an item",
  }
end

-- A support's points (the game: C above 80, B above 160, A above 240). Points stop at 80 / 160 / 240 until the
-- pair has its conversation, which raises them by one: at the stop the next conversation is ready.
local STOPS = { { 0, 80, "-" }, { 81, 160, "C" }, { 161, 240, "B" } }
local function supportInfo(pts)
  if pts > 240 then return { level = "A", pct = 100, ptsText = "MAX", ready = false, max = true } end
  for _, st in ipairs(STOPS) do
    if pts <= st[2] then
      local span = st[2] - st[1]
      return { level = st[3], pct = math.floor((pts - st[1]) * 100 / span), ptsText = pts .. "/" .. st[2],
               ready = pts == st[2], max = false }
    end
  end
end

local function weaponsPage(u, list)
  local ranks = {}
  for n, i in ipairs({ 1, 3, 2, 4, 5, 6, 7, 8 }) do   -- the game's order: Sword Axe / Lance Bow, then staff and magic
    ranks[n] = { icon = icon(0x6F + i), letter = rankLetter(u.ranks[i]), pct = rankBar(u.ranks[i]) .. "%",
                 has = u.ranks[i] > 0, none = u.ranks[i] == 0, s = u.ranks[i] >= 251 }
  end
  local sups = {}
  local sp = mem.u32(u.pc + 0x2C)
  local got = 0
  if rom(sp) then
    local n = math.min(mem.u8(sp + 0x15), 7)
    local inArmy = {}
    for _, o in ipairs(list) do inArmy[o.cid] = o end
    for i = 0, n - 1 do
      local cid = mem.u8(sp + i)
      local pts = mem.u8(u.addr + 0x32 + i)
      local growth = mem.u8(sp + 14 + i)
      local partner = inArmy[cid]
      local s = supportInfo(pts)
      if s.level ~= "-" then got = got + 1 end
      local paff = partner and partner.aff or 0
      sups[#sups + 1] = {
        name = partner and partner.name or HIDDEN, level = s.level, known = partner ~= nil, unknown = partner == nil,
        pct = s.pct .. "%", pts = s.ptsText, growth = s.max and "" or ("+" .. growth), ready = s.ready and partner ~= nil,
        notReady = not (s.ready and partner ~= nil),
        aff = (paff > 0 and paff <= 7) and icon(0x79 + paff) or "", hasAff = paff > 0 and paff <= 7, got = s.level ~= "-",
      }
    end
  end
  local talk = 0
  for _, x in ipairs(sups) do if x.ready then talk = talk + 1 end end
  local supCount = #sups == 0 and "" or (got .. " formed" .. (talk > 0 and ("  " .. talk .. " ready to talk") or ""))
  local readyNames = {}
  for _, x in ipairs(sups) do if x.ready then readyNames[#readyNames + 1] = x.name end end
  return { ranks = ranks, sups = sups, noSup = #sups == 0, supCount = supCount,
           line1 = #sups == 0 and "No support partners" or (got == 1 and "1 support formed" or (got .. " supports formed")),
           line2 = talk > 0 and ("Talk ready: " .. table.concat(readyNames, ", ")) or (#sups > 0 and "No talk ready yet" or "") }
end

-- ---------------------------------------------------------------- the enemy (or green unit) under the game's cursor
-- What the game's own stat screen would show for it: stats, then the inventory with what can be had from it. A unit
-- with the drop flag (unit state 0x1000) drops its last item when defeated; a thief can steal any item that isn't a
-- weapon or a staff (and only when faster than the holder).
local DROP_FLAG = 0x1000

local function stealable(it) return not it.weapon and not it.staff end

-- An enemy or green unit opened on the Unit page: its item rows get DROP / STEAL marks, the game-change buttons go,
-- and the line under the items says what can be had from it.
local function foeItems(u, it)
  local drops = u.state & DROP_FLAG ~= 0
  local nDrop, nSteal = 0, 0
  for i, r in ipairs(it.rows) do
    local e = u.items[i]
    local d = drops and i == #u.items
    local st = stealable(item(e.id)) and not d
    r.drop, r.steal = d, st
    r.canEquip, r.canUse = false, false
    if d then nDrop = nDrop + 1 end
    if st then nSteal = nSteal + 1 end
  end
  it.canEquip, it.canUse, it.hasSel, it.canTake, it.cantTake = false, false, false, false, false
  it.selName = ""
  if nDrop > 0 and nSteal > 0 then it.source = "Green item drops, gold can be stolen"
  elseif nDrop > 0 then it.source = "Green item drops when defeated"
  elseif nSteal > 0 then it.source = "Gold items can be stolen"
  else it.source = "Nothing to steal or drop" end
  return it
end

-- The strip under an enemy or green unit on UNIT: its side and weapon, what it drops, and which of the army it can
-- reach this turn (its move and weapon ranges, as the danger zone counts them).
local function foeStrip(u, vid, board, list)
  local s, w = equipped(u)
  local fs = { side = vid >= 128 and "Enemy" or "Green unit", weapon = w and w.name or "No weapon", drop = "", hasDrop = false,
               reach = "" }
  if u.state & DROP_FLAG ~= 0 and #u.items > 0 then
    fs.drop, fs.hasDrop = "Drops " .. item(u.items[#u.items].id).name .. " when defeated", true
  else
    local steal = {}
    for _, e in ipairs(u.items) do local it = item(e.id); if stealable(it) then steal[#steal + 1] = it.name end end
    fs.drop = #steal > 0 and ("A thief can steal " .. table.concat(steal, ", ")) or "Nothing to steal or drop"
  end
  if vid >= 128 and board and board.board then
    local m = board.byId[vid]
    local hits = m and MAP.threat(board.board, m, item, mem.u8(MAP.WEATHER)) or nil
    if hits then
      local names = {}
      local byAddr = {}
      for _, o in ipairs(list) do byAddr[o.addr] = o end
      for _, x in ipairs(board.units) do
        if x.id < 64 and hits[x.y * board.board.w + x.x] and byAddr[x.addr] then names[#names + 1] = byAddr[x.addr].name end
      end
      fs.reach = #names == 0 and "Can't reach anyone this turn" or ("Can reach " .. table.concat(names, ", ", 1, math.min(#names, 3))
                 .. (#names > 3 and (" +" .. (#names - 3)) or ""))
    else
      fs.reach = "Stays put or has no weapon"
    end
  end
  return fs
end

-- ---------------------------------------------------------------- chapter notes (Status): read off the live map
-- Only what is on the map right now, the way the player could find it by checking each enemy and tile: items that
-- can be stolen or will drop, villages still open, chests and doors, shops. FE terrain ids (FE7 = FE8's table).
local T_VILLAGE, T_ARMORY, T_VENDOR, T_ARENA, T_DOOR, T_CHEST = 0x03, 0x06, 0x07, 0x08, 0x1E, 0x21

local function nameList(counts, order, max)
  local parts = {}
  for _, n in ipairs(order) do
    if #parts >= max then parts[#parts + 1] = "..."; break end
    parts[#parts + 1] = counts[n] > 1 and (n .. " x" .. counts[n]) or n
  end
  return table.concat(parts, ", ")
end

-- The guide's hints for this chapter (hints.lua): each row's details stay hidden until tapped. ui.rv holds which are
-- open, as "<chapter key>:<0/1 per row>", so a new chapter starts with every row hidden.
local function chapterHints(ui, title, bosses)
  local rows, key = HINTS.find(title, bosses)
  local out = { hints = {}, hasHints = false, noHints = true }
  if not rows then return out end
  local open = ""
  local rv = ui.rv or ""
  if rv:sub(1, #key + 1) == key .. ":" then open = rv:sub(#key + 2) end
  for i, r in ipairs(rows) do
    local on = open:sub(i, i) == "1" and r.detail ~= ""
    local bits = {}
    for j = 1, #rows do
      local b = open:sub(j, j) == "1"
      if j == i then b = not b end
      bits[j] = b and "1" or "0"
    end
    out.hints[i] = { label = r.label, short = r.short, detail = r.detail, open = on, closed = not on and r.detail ~= "",
                     none = r.detail == "", flip = key .. ":" .. table.concat(bits), canTap = r.detail ~= "" }
  end
  out.hasHints, out.noHints = true, false
  return out
end

local function chapterNotes(ui, title)
  local notes = { has = false, steal = "None seen", drops = "None seen", places = "", greens = "" }
  local b = MAP.board()
  if not b then
    notes.places = "The notes fill in during a chapter."
    notes.hints, notes.hasHints, notes.noHints = {}, false, true
    return notes
  end
  notes.has = true
  local units = MAP.units(b)
  local steal, stealOrder, drop, dropOrder = {}, {}, {}, {}
  local greens, hidden = 0, 0
  local bosses = {}
  for _, m in ipairs(units) do
    if m.id >= 65 and m.id < 128 then greens = greens + 1 end
    if m.id >= 128 then
      local u = readUnit(m.addr)
      if u then
        bosses[HINTS.norm(u.name)] = true
        for i, e in ipairs(u.items) do
          local it = item(e.id)
          if u.state & DROP_FLAG ~= 0 and i == #u.items then
            if not drop[it.name] then dropOrder[#dropOrder + 1] = it.name; drop[it.name] = 0 end
            drop[it.name] = drop[it.name] + 1
          elseif stealable(it) then
            if not steal[it.name] then stealOrder[#stealOrder + 1] = it.name; steal[it.name] = 0 end
            steal[it.name] = steal[it.name] + 1
          end
        end
      end
    end
  end
  for k = 0, NRED - 1 do                                   -- enemies the fog hides from the list above
    local a = RED + k * USTRIDE
    local st = mem.u32(a + 0xC)
    if rom(mem.u32(a)) and mem.u8(a + 0x13) > 0 and st & 0x1000D == 0 and st & 0x200 ~= 0 then hidden = hidden + 1 end
  end
  if #stealOrder > 0 then notes.steal = nameList(steal, stealOrder, 4) end
  if #dropOrder > 0 then notes.drops = nameList(drop, dropOrder, 4) end
  local count = {}
  for y = 0, b.h - 1 do
    local row = b.terrain[y]
    for x = 1, b.w do local t = row:byte(x); count[t] = (count[t] or 0) + 1 end
  end
  -- a village's gate is one tile; the game closes it (another terrain id) once it has been visited
  local places = {}
  local function add(n, one, many) if n and n > 0 then places[#places + 1] = n == 1 and one or (n .. " " .. many) end end
  add(count[T_VILLAGE], "1 village to visit", "villages to visit")
  add(count[T_CHEST], "1 closed chest", "closed chests")
  add(count[T_DOOR], "1 door", "doors")
  local shops = {}
  if (count[T_ARMORY] or 0) > 0 then shops[#shops + 1] = "armory" end
  if (count[T_VENDOR] or 0) > 0 then shops[#shops + 1] = "vendor" end
  if (count[T_ARENA] or 0) > 0 then shops[#shops + 1] = "arena" end
  if #shops > 0 then places[#places + 1] = table.concat(shops, ", ") end
  notes.places = #places > 0 and table.concat(places, ", ") or "No villages, chests or shops"
  notes.greens = greens > 0 and (greens == 1 and "1 green unit on the map" or (greens .. " green units on the map")) or ""
  notes.hasGreens = greens > 0
  notes.fog = hidden > 0 and "Fog hides some enemies: their items aren't counted yet." or ""
  notes.hasFog = hidden > 0
  local h = chapterHints(ui, title, bosses)
  notes.hints, notes.hasHints, notes.noHints = h.hints, h.hasHints, h.noHints
  return notes
end

local TABS = { "All", "Sword", "Lance", "Axe", "Bow", "Staff", "Anima", "Light", "Dark", "Item" }
local PERPAGE = 8

-- SUPPLY: the convoy, or with List on (ui.slist = "1") every item the army owns, convoy and units alike, with who
-- holds it, as the preparations' List does. Both filter by the weapon-type tabs. A row's key is "c<convoy slot>"
-- or "u<army place>:<item slot>" (ui.lsel); only a convoy row can be given to the unit open on UNIT.
local function supplyPage(ui, u, list)
  local tab = clamp(ui.tab, 1, #TABS)
  local listMode = ui.slist == "1"
  local function typeTab(it) return it.type <= 7 and it.type + 2 or 10 end
  local all, n = {}, 0
  for i = 0, NCONVOY - 1 do
    local v = mem.u16(CONVOY + i * 2)
    if v & 0xFF == 0 then break end
    n = n + 1
    local it = item(v & 0xFF)
    if tab == 1 or typeTab(it) == tab then
      all[#all + 1] = { key = "c" .. i, ci = i, id = it.id, name = it.name, icon = icon(it.icon), holder = "Convoy",
                        inConvoy = true, uses = it.unbreakable and "--" or ((v >> 8) .. "/" .. it.uses) }
    end
  end
  if listMode then
    for _, o in ipairs(list) do
      for _, e in ipairs(o.items) do
        local it = item(e.id)
        if tab == 1 or typeTab(it) == tab then
          all[#all + 1] = { key = "u" .. o.k .. ":" .. e.slot, ci = -1, id = it.id, name = it.name, icon = icon(it.icon),
                            holder = o.name, inConvoy = false, uses = it.unbreakable and "--" or (e.left .. "/" .. it.uses) }
        end
      end
    end
    -- the game's order: by item, then the convoy's copies first
    table.sort(all, function(a, b)
      if a.id ~= b.id then return a.id < b.id end
      if a.inConvoy ~= b.inConvoy then return a.inConvoy end
      return a.key < b.key
    end)
  end
  local pages = math.max(1, math.ceil(#all / PERPAGE))
  local pg = clamp(ui.cpage, 1, pages)
  local rows = {}
  local selKey = ui.lsel or ""
  local selRow
  for i, r in ipairs(all) do
    r.sel = r.key == selKey
    if r.sel then selRow = r end
    if i > (pg - 1) * PERPAGE and i <= pg * PERPAGE then rows[#rows + 1] = r end
  end
  local tabs = {}
  for i, t in ipairs(TABS) do
    tabs[i] = { i = i, sel = i == tab, icon = (i >= 2 and i <= 9) and icon(0x6E + i) or "", hasIcon = i >= 2 and i <= 9,
                noIcon = not (i >= 2 and i <= 9), label = t }
  end
  local full = u ~= nil and #u.items >= 5
  return { rows = rows, tabs = tabs, tabName = listMode and "List" or "Supply",
           head = tab == 1 and (listMode and "All items" or "Convoy") or TABS[tab], count = n .. "/" .. NCONVOY,
           page = pg .. "/" .. pages, prev = pg > 1 and pg - 1 or pages, next = pg < pages and pg + 1 or 1,
           empty = #rows == 0, list = listMode, notList = not listMode, listToggle = listMode and "" or "1",
           selName = selRow and selRow.name or (listMode and "Tap an item" or "Tap an item to give it"),
           selWhere = selRow and (selRow.inConvoy and "In the convoy" or ("Held by " .. selRow.holder)) or ("Convoy " .. n .. "/" .. NCONVOY),
           selCi = selRow and selRow.ci or -1, canGive = selRow ~= nil and selRow.inConvoy and u ~= nil and not full,
           k = u and u.k or 1, unitName = u and u.name or "", unitFull = selRow ~= nil and selRow.inConvoy and full }
end

local function statusPage(list)
  local chap = mem.u8(CHAP + 0xE)
  local mode = mem.u8(CHAP + 0x1B)
  local ce = CHAPTERS + chap * 0x98
  local title = text(mem.u16(ce + (mode == 3 and 0x72 or 0x70)))
  local goal = text(mem.u16(ce + 0x8C))
  local player, enemy = 0, 0
  for _, u in ipairs(list) do if u.deployed then player = player + 1 end end
  for k = 0, NRED - 1 do
    local a = RED + k * USTRIDE
    if rom(mem.u32(a)) and mem.u32(a + 0xC) & 0xD == 0 then enemy = enemy + 1 end
  end
  local t = mem.u32(CHAP) // 60
  -- the route's lord leads (class ability 0x10000000 / 0x20000000 / 0x40000000 = mode 2 / 3 / 1)
  local lordBit = ({ [1] = 0x40000000, [2] = 0x10000000, [3] = 0x20000000 })[mode] or 0
  local lead = list[1]
  for _, u in ipairs(list) do if lordBit ~= 0 and (u.ab & lordBit) ~= 0 then lead = u; break end end
  local lp = lead and portrait(lead.pid) or {}
  return {
    title = title, goal = goal, turn = tostring(math.max(1, mem.u16(CHAP + 0x10))), funds = tostring(mem.u32(CHAP + 8)),
    player = tostring(player), enemy = tostring(enemy),
    time = string.format("%d:%02d:%02d", t // 3600, (t // 60) % 60, t % 60),
    mode = mode == 3 and "Hector's tale" or mode == 2 and "Eliwood's tale" or "Lyn's tale",
    lead = lead and lead.name or "", leadLv = lead and tostring(lead.lv) or "", leadHp = lead and (lead.hp .. "/" .. lead.mhp) or "",
    leadMini = lp.mini or "", hasLead = lp.mini ~= nil,
    army = tostring(#list),
  }
end

-- ---------------------------------------------------------------- update
function init()
  ROOT = mem.u32(HROOTP)
end

function update(ui)
  ui = ui or {}
  tick = tick + 1
  if not RELEASES[mem.read(0x080000AC, 4)] then
    return { ready = false, waiting = true, wrongRom = mem.u32(0x08000000) ~= 0 }
  end
  local list = army()
  if #list == 0 then return { ready = false, waiting = true, wrongRom = false } end
  watch(list)

  local out = { ready = true, waiting = false }
  local board
  out.mp, out.mv, board = mapView(list, ui)

  -- UNIT follows the game's cursor: when it comes to rest on another unit (any side), that unit opens on UNIT, on
  -- the page UNIT was last left on (ui.usub: Personal data, Items or Weapon level). From any other tab the companion
  -- switches to UNIT by itself, except from MAP, where the unit is only picked for when UNIT is next opened.
  -- ui.vid is the map id of an enemy or green unit on show (0: the army unit ui.unit).
  local sel = clamp(ui.unit, 1, #list)
  local vid = tonumber(ui.vid) or 0
  local page = ui.page or "unit"
  local usub = SUBPAGES[ui.usub] and ui.usub or "unit"
  if SUBPAGES[page] then usub = page end
  out.usub = usub
  lastUsub = usub
  local hov = out.mp.hoverId or 0
  if hov ~= lastHov then lastHov = hov; if hov > 0 then pendingHov = hov end end
  out.followOff = ui.followOff == "1"
  out.followLabel = out.followOff and "OFF" or "ON"
  out.followToggle = out.followOff and "" or "1"
  if pendingHov then
    if not out.followOff then
      local nsel, nvid = sel, pendingHov
      if pendingHov < 64 then
        local a = MAP.unitAddress(pendingHov)
        nvid = vid
        for i, x in ipairs(list) do if x.addr == a then nsel, nvid = i, 0 end end
      end
      local switch = page ~= "map" and not SUBPAGES[page]
      if nsel ~= sel or nvid ~= vid or switch then
        sel, vid = nsel, nvid
        ui = setmetatable({ slot = -1 }, { __index = ui })
        out.ui = { set = { unit = sel, vid = vid, slot = -1 } }
        if switch then out.ui.navigate = usub end
      end
    end
    pendingHov = nil
  end
  local fa = vid >= 65 and MAP.unitAddress(vid) or nil
  local foe = fa and readUnit(fa) or nil
  if foe and (mem.u8(fa + 0x13) == 0 or foe.state & 0xC ~= 0) then foe = nil end
  if foe then foe.k = 0 end
  local u = foe or list[sel]
  local counting = out.mp.cursorText:find("Checking", 1, true) ~= nil
  out.ud = { text = "Not fielded", hot = false, safe = false }
  if u.deployed and out.mp.has then
    local n = u.danger or 0
    out.ud = { text = counting and "Checking enemies..." or dangerText(n, false, u.name), hot = not counting and n > 0,
               safe = not counting and n == 0 }
  elseif u.deployed then
    out.ud.text = "On the team"
  end
  out.note = ui.note or ""
  out.hasNote = out.note ~= ""
  out.noNote = not out.hasNote
  out.isFoe, out.isArmy = foe ~= nil, foe == nil
  if foe then
    out.ud = { text = vid >= 128 and "Enemy" or "Green unit", hot = vid >= 128, safe = vid < 128 }
    out.fs = foeStrip(foe, vid, board, list)
  else
    out.fs = { side = "", weapon = "", drop = "", hasDrop = false, reach = "" }
  end
  head(u, out)
  out.u.pos = foe and (vid >= 128 and "ENEMY" or "GREEN") or (sel .. " / " .. #list)
  out.prevUnit = sel > 1 and sel - 1 or #list
  out.nextUnit = sel < #list and sel + 1 or 1

  -- UNITS: the army as the game's unit list (name, class, LV, E, HP), 10 a page
  local per = 10
  local pages = math.max(1, math.ceil(#list / per))
  local up = clamp(ui.upage or math.ceil(sel / per), 1, pages)
  local rows = {}
  for i = (up - 1) * per + 1, math.min(#list, up * per) do rows[#rows + 1] = unitRow(list[i], sel) end
  out.army = { rows = rows, page = up .. "/" .. pages, prev = up > 1 and up - 1 or pages, next = up < pages and up + 1 or 1,
               count = #list .. " units" }

  out.pd = personal(u, list)
  out.it = itemsPage(u, ui)
  if foe then foeItems(u, out.it) end
  out.wp = weaponsPage(u, list)
  out.sup = supplyPage(ui, list[sel], list)
  out.st = statusPage(list)
  out.cn = chapterNotes(ui, out.st.title)
  out.cnOn = ui.notesOn == "1"

  local on = toast ~= nil and tick < toast.untilTick and (tonumber(ui.toastHide) or -1) ~= toast.id
  out.toastOn = on
  local tp = toast and portrait(toast.pid) or {}
  out.toast = toast and { id = toast.id, title = toast.title, name = toast.name, sub = toast.sub, k = toast.k,
                          mini = tp.mini or "", hasMini = tp.mini ~= nil }
              or { id = 0, title = "", name = "", sub = "", k = 1, mini = "", hasMini = false }
  return out
end

-- ---------------------------------------------------------------- actions (memory-write, from taps only)
local function writeItems(u, entries)
  local bytes = {}
  for s = 1, 5 do
    local e = entries[s]
    local v = e and (e.id | (e.left << 8)) or 0
    bytes[#bytes + 1] = string.char(v & 0xFF, v >> 8)
  end
  return mem.write(u.addr + 0x1E, table.concat(bytes))
end

local function result(ok, why, okText)
  if ok then return { set = { note = okText } } end
  return { set = { note = "Not changed: " .. tostring(why or "refused") } }
end

local function pick(k)
  local list = army()
  return list[clamp(k, 1, #list)]
end

-- Equip: the game equips by moving the weapon to the top of the list.
function actions.equip(k, slot)
  local u = pick(k)
  if not u then return end
  local entries, chosen = {}, nil
  for _, e in ipairs(u.items) do if e.slot == tonumber(slot) then chosen = e else entries[#entries + 1] = e end end
  if not chosen then return { set = { note = "No item there." } } end
  table.insert(entries, 1, chosen)
  local ok, why = writeItems(u, entries)
  return { set = { note = ok and (u.name .. " equipped " .. item(chosen.id).name .. ".") or ("Not changed: " .. tostring(why)),
                   slot = 0 } }
end

-- Use a Vulnerary (+10 HP) or an Elixir (full HP), as the Item command does.
function actions.use(k, slot)
  local u = pick(k)
  if not u then return end
  local entries, target = {}, nil
  for _, e in ipairs(u.items) do entries[#entries + 1] = { id = e.id, left = e.left, slot = e.slot }; if e.slot == tonumber(slot) then target = entries[#entries] end end
  if not target then return { set = { note = "No item there." } } end
  local it = item(target.id)
  if it.name ~= "Vulnerary" and it.name ~= "Elixir" then return { set = { note = it.name .. " can't be used here." } } end
  if u.hp >= u.mhp then return { set = { note = u.name .. "'s HP is full." } } end
  local heal = it.name == "Elixir" and u.mhp or 10
  local hp = math.min(u.mhp, u.hp + heal)
  target.left = target.left - 1
  if target.left <= 0 then
    for i, e in ipairs(entries) do if e == target then table.remove(entries, i); break end end
  end
  local ok, why = mem.write8(u.addr + 0x13, hp)
  if ok then ok, why = writeItems(u, entries) end
  return result(ok, why, u.name .. " recovered " .. (hp - u.hp) .. " HP.")
end

-- Store: send the item to the convoy (Supply), the way Merlinus takes it.
function actions.store(k, slot)
  local u = pick(k)
  if not u then return end
  local free
  for i = 0, NCONVOY - 1 do if mem.u16(CONVOY + i * 2) & 0xFF == 0 then free = i; break end end
  if not free then return { set = { note = "The convoy is full." } } end
  local entries, moved = {}, nil
  for _, e in ipairs(u.items) do if e.slot == tonumber(slot) then moved = e else entries[#entries + 1] = e end end
  if not moved then return { set = { note = "No item there." } } end
  local ok, why = mem.write16(CONVOY + free * 2, moved.id | (moved.left << 8))
  if ok then ok, why = writeItems(u, entries) end
  return { set = { note = ok and (item(moved.id).name .. " sent to the convoy.") or ("Not changed: " .. tostring(why)), slot = -1 } }
end

-- Give: take an item out of the convoy for the selected unit.
function actions.give(k, ci)
  local u = pick(k)
  if not u then return end
  ci = tonumber(ci) or -1
  if #u.items >= 5 then return { set = { note = u.name .. " can't carry more." } } end
  local v = mem.u16(CONVOY + ci * 2)
  if ci < 0 or v & 0xFF == 0 then return { set = { note = "Pick an item first." } } end
  local entries = {}
  for _, e in ipairs(u.items) do entries[#entries + 1] = e end
  entries[#entries + 1] = { id = v & 0xFF, left = v >> 8 }
  local ok, why = writeItems(u, entries)
  if ok then
    -- close the gap in the convoy
    local rest = {}
    for i = ci + 1, NCONVOY - 1 do
      local w = mem.u16(CONVOY + i * 2)
      if w & 0xFF == 0 then break end
      rest[#rest + 1] = string.char(w & 0xFF, w >> 8)
    end
    rest[#rest + 1] = "\0\0"
    local blob = table.concat(rest)
    local pos = 0
    while ok and pos < #blob do
      local chunk = blob:sub(pos + 1, pos + 64)
      ok, why = mem.write(CONVOY + ci * 2 + pos, chunk)
      pos = pos + #chunk
    end
  end
  return { set = { note = ok and (u.name .. " received " .. item(v & 0xFF).name .. ".") or ("Not changed: " .. tostring(why)), cv = -1, lsel = "" } }
end

-- Focus: tap a unit in the Map page's list or on the map itself. The app moves the game's own map cursor onto it with
-- D-pad presses (only while the free map cursor is up on the player's turn; any button you press takes over), and
-- the companion opens it on the Unit page: an army unit by its place in the army (k), an enemy or green unit by id.
-- A second tap on the same row within about two thirds of a second (40 frames of play time; any time while the game
-- is paused) opens UNIT on that unit, on the page UNIT was last left on.
local lastFocus = { id = 0, t = -1000 }
function actions.focus(id, k, fog)
  id = tonumber(id) or 0
  k = tonumber(k) or 0
  -- a unit the fog hides is only picked: the game's cursor isn't sent there
  if input and input.focusUnit and id >= 1 and fog ~= "1" then pcall(input.focusUnit, id) end
  local set = { mapSel = id, slot = -1 }
  if id < 64 and k > 0 then set.unit, set.vid = k, 0 else set.vid = id end
  local now = mem.u32(CHAP)
  local double = id >= 1 and lastFocus.id == id and now >= lastFocus.t and now - lastFocus.t <= 40
  lastFocus = { id = double and 0 or id, t = now }
  if double then return { set = set, navigate = lastUsub } end
  return { set = set }
end

-- ---- probe(): can this pack read this ROM? ------------------------------------------------------------------------
-- The app asks once when the game starts (app versions without it never call this) and, on a no, shows the
-- reason instead of wrong numbers. The bytes below are what this pack's ROM tables hold in the dump it was made
-- from (Fire Emblem (Europe) (En,Es,It), AE7Y v0, CRC32 9DECC754); another revision, region or a patched ROM that moved them is turned down.
local PROBE_BYTES = {
  ["AE7Y"] = {
    { 0x08CA3EC8, "39B9060800000000" },
    { 0x08CA92FC, "000000001C083501" },
    { 0x08D612B0, "E879490801000203" },
  },
  -- USA, Virtual Console dump (CRC32 1B8713C7)
  ["AE7E"] = {
    { 0x08BDCE18, "DDB8060800000000" },
    { 0x08BE224C, "00000000F3037902" },
    { 0x08C9A200, "A48C3B0801000203" },
  },
}
local PROBE_TRUSTED = { }

function probe()
  local checks = PROBE_BYTES[game.code]
  if not checks then
    if PROBE_TRUSTED[game.code] then return true end
    return false, "This pack is made for Fire Emblem (Europe or USA). This ROM is " .. game.code .. "."
  end
  for _, c in ipairs(checks) do
    local want = c[2]:gsub("..", function(h) return string.char(tonumber(h, 16)) end)
    if mem.read(c[1], #want) ~= want then
      return false, "This copy of the game isn't the one the pack was made for (Fire Emblem, Europe or USA): it may be another "
        .. "revision, a translation or a romhack."
    end
  end
  return true
end

-- ---- OPEN on the waiting screen ----------------------------------------------------------------------------------
-- The waiting screen's OPEN button sets ui.openEarly: the pages then open at once with no game values, so the
-- companion is never stuck waiting (title screen, no save yet). Nothing more is read from the game; as soon as
-- update() has the game's data the normal pages take over by themselves.
do
  local realUpdate = update
  function update(ui)
    local out = realUpdate(ui)
    if type(out) == "table" and out.waiting and ui and ui.openEarly == "1" then
      out.waiting, out.ready, out.notReady = false, true, true
    end
    return out
  end
end


-- ---- tab bar state (2026-11-30): the unit screen's three pages light UNIT; the gear lights on Settings ---------------
do
  local realUpdate = update
  local TAB = { unit = "unit", items = "unit", weapons = "unit" }
  function update(ui)
    local out = realUpdate(ui)
    if type(out) == "table" then
      local page = (ui and ui.page) or "unit"
      out["nav_" .. (TAB[page] or page)] = true
    end
    return out
  end
end
