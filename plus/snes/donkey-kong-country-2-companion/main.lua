-- Donkey Kong Country 2: Diddy's Kong Quest (USA) companion, made to look like the game's map screens.
--
-- Tabs: WORLD (the main screen: counters, the level you're in with its KONG letters, the world's levels with
-- bonus Kremkoins and DK coin), GUIDE (where each level's KONG letters, bonus barrels and DK coin are, each hint
-- hidden in a barrel until tapped), ISLAND (every world's totals and Klubba's toll) and MISSABLE (the one
-- missable achievement in the RetroAchievements set). After 20 seconds without a tap the pack goes back to WORLD.
--
-- Reads work RAM only (bank $7E). Counters: the libretro database's Action Replay codes for this game
-- (lives, banana/Kremkoin/DK coin counts, the level being played). Progress flags and KONG letters: the
-- Archipelago DKC2 client (TheLX5), which reads them from the same RAM. See NOTES.md.

local WORLDS = pack.require("levels")
local HINTS = pack.require("hints")

local W = 0x7E0000
local function u8(a) return mem.u8(W + a) end
local function u16(a) return mem.u16(W + a) end

local LIVES = 0x08BE
local BANANA_COINS, KREMKOINS, DK_COINS = 0x08CA, 0x08CC, 0x08CE
local LOADED_LEVEL = 0x00D3
local KONG_LETTERS = 0x0902 -- bits 0-3: K, O, N, G collected in this level
local BONUS_FLAGS, DK_COIN_FLAGS, CLEAR_FLAGS = 0x59B2, 0x59D2, 0x59F2 -- 32 bytes each

local CASTLE_CRUSH = 0x62
local KLUBBA_TOLL = 15
local IDLE_TICKS = 20 * 4 -- tickHz is 4

local function flag(base, id) return u8(base + (id >> 3)) & (1 << (id & 7)) ~= 0 end
local function asset(name) return "asset:ui/" .. name .. ".png" end

-- Every level in one list, in map order, with its world.
local ALL, BY_ID = {}, {}
for wi, w in ipairs(WORLDS) do
  for li, l in ipairs(w.levels) do
    local entry = { level = l, world = wi, index = li, n = #ALL + 1 }
    ALL[#ALL + 1] = entry
    BY_ID[l.clear] = entry
  end
end

local LETTERS = { K = 1, O = 2, N = 3, G = 4 }

-- ---- Taps ------------------------------------------------------------------------------------------------
actions = actions or {}
local idle, lastUi = 0, nil
local revealed, revealedFor = {}, nil

function actions.reveal(key)
  key = tostring(key)
  revealed[key] = not revealed[key] or nil
  idle = 0
  return nil
end

local function uiKey(ui)
  return table.concat({ tostring(ui.page), tostring(ui.world), tostring(ui.guide) }, "|")
end

-- ---- Pieces ----------------------------------------------------------------------------------------------
local function levelDone(l) return flag(l.clearInBonus and BONUS_FLAGS or CLEAR_FLAGS, l.clear) end

local function bonusPips(l)
  local pips, found = {}, 0
  for i, id in ipairs(l.bonus or {}) do
    local got = flag(BONUS_FLAGS, id)
    if got then found = found + 1 end
    pips[i] = { src = asset(got and "krem" or "krem-off") }
  end
  return pips, found
end

local function clampIndex(v, n, default)
  local i = math.tointeger(tonumber(v) or 0) or 0
  if i < 1 or i > n then return default end
  return i
end

local TABS = {
  { name = "WORLD", page = "world" },
  { name = "GUIDE", page = "guide" },
  { name = "ISLAND", page = "island" },
  { name = "MISSABLE", page = "missable" },
}

local lastLevel = nil

function update(ui)
  ui = ui or {}
  local lives = u16(LIVES)
  local kremkoins = u16(KREMKOINS)

  local anyClear = false
  for _, e in ipairs(ALL) do
    if levelDone(e.level) then anyClear = true break end
  end
  -- Before a file is loaded nothing is set yet: show the title card.
  if not (anyClear or lives > 0 or kremkoins > 0 or u16(BANANA_COINS) > 0) then
    return { ready = false, waiting = "Start or load a game" }
  end

  local page = ui.page or "world"
  local key = uiKey(ui)
  if key ~= lastUi then idle, lastUi = 0, key else idle = idle + 1 end

  local loaded = u8(LOADED_LEVEL)
  local here = BY_ID[loaded]
  local letters = u8(KONG_LETTERS)

  -- ---- WORLD --------------------------------------------------------------------------------------------
  local hereWorld = here and here.world or 1
  local wsel = clampIndex(ui.world, #WORLDS, hereWorld)
  local w = WORLDS[wsel]
  local rows, cleared = {}, 0
  for li, l in ipairs(w.levels) do
    local done = levelDone(l)
    if done then cleared = cleared + 1 end
    local pips = bonusPips(l)
    local e = BY_ID[l.clear]
    rows[li] = {
      name = l.name, done = done, boss = l.boss == true or l.clearInBonus == true,
      here = here ~= nil and here.level == l,
      pips = pips, hasPips = #pips > 0,
      hasCoin = l.coin ~= nil, coinSrc = asset(l.coin and flag(DK_COIN_FLAGS, l.coin) and "dk" or "dk-off"),
      n = e.n, hasGuide = HINTS[l.name] ~= nil,
    }
  end

  local kong = {}
  for i, ch in ipairs({ "K", "O", "N", "G" }) do
    kong[i] = { ch = ch, got = letters & (1 << (i - 1)) ~= 0 }
  end

  -- ---- GUIDE --------------------------------------------------------------------------------------------
  -- Follows the level you're in until you step with the arrows; a new level resets the barrels.
  local gsel = clampIndex(ui.guide, #ALL, here and here.n or 1)
  local g = ALL[gsel]
  if revealedFor ~= g.level.name then revealed, revealedFor = {}, g.level.name end
  local items = {}
  local isHere = here ~= nil and here.level == g.level
  for _, h in ipairs(HINTS[g.level.name] or {}) do
    local kind, text = h[1], h[2]
    local label, icon, got, letter
    if LETTERS[kind] then
      label, letter = "Letter " .. kind, kind
      got = isHere and (letters & (1 << (LETTERS[kind] - 1)) ~= 0)
    elseif kind == "DK" then
      label, icon = "DK Coin", "dk"
      got = g.level.coin ~= nil and flag(DK_COIN_FLAGS, g.level.coin)
    else
      local bi = tonumber(kind:sub(2))
      local id = g.level.bonus and g.level.bonus[bi]
      label, icon = "Bonus " .. bi, "krem"
      got = id ~= nil and flag(BONUS_FLAGS, id)
    end
    local open = revealed[kind] == true
    items[#items + 1] = {
      key = kind, label = label, text = text,
      isLetter = letter ~= nil, letter = letter or "", isIcon = icon ~= nil,
      icon = icon and asset(got and icon or (icon .. "-off")) or "",
      got = got == true, open = open and not got, shut = not open and not got,
      gotOpen = got == true and open, gotShut = got == true and not open,
    }
  end
  local gw = WORLDS[g.world]
  local guide = {
    name = g.level.name,
    where = string.upper(gw.name) .. "  " .. g.index,
    items = items, hasItems = #items > 0, none = #items == 0,
    noneText = (g.level.boss or g.level.clearInBonus) and "Boss level: nothing to collect here."
      or "No hints for this level.",
    prev = gsel > 1 and gsel - 1 or #ALL, next = gsel < #ALL and gsel + 1 or 1,
    following = isHere and #items > 0, notFollowing = not isHere and here ~= nil,
    idle = here == nil and #items > 0,
    backText = here and ("< Back to " .. here.level.name .. ", the level you're in") or "",
  }

  -- ---- ISLAND -------------------------------------------------------------------------------------------
  local island = {}
  for wi, wd in ipairs(WORLDS) do
    local c, n, bf, bt, df, dt = 0, #wd.levels, 0, 0, 0, 0
    for _, l in ipairs(wd.levels) do
      if levelDone(l) then c = c + 1 end
      local pips, found = bonusPips(l)
      bf, bt = bf + found, bt + #pips
      if l.coin then
        dt = dt + 1
        if flag(DK_COIN_FLAGS, l.coin) then df = df + 1 end
      end
    end
    local lost = wd.name == "Lost World"
    local any = c > 0 or bf > 0 or df > 0
    island[wi] = {
      num = tostring(wi), name = wd.name, here = wi == hereWorld,
      cleared = c .. "/" .. n, bonus = bt > 0 and (bf .. "/" .. bt) or "-", coins = df .. "/" .. dt,
      full = c == n and bf == bt and df == dt,
      locked = lost and not any,
    }
  end
  local toll = kremkoins >= KLUBBA_TOLL
    and ("Klubba's Kiosk: 15 Kremkoins open a Lost World level. You have " .. kremkoins .. ", enough for one.")
    or ("Klubba's Kiosk: 15 Kremkoins open a Lost World level. You have " .. kremkoins .. ".")

  -- ---- MISSABLE -----------------------------------------------------------------------------------------
  local cc = BY_ID[CASTLE_CRUSH]
  local inCastle = loaded == CASTLE_CRUSH
  local ccDone = levelDone(cc.level)
  local missable = {
    inCastle = inCastle, notInCastle = not inCastle,
    status = inCastle and "YOU'RE HERE" or "STILL OPEN",
    noteTitle = inCastle and "You're in Castle Crush now"
      or (ccDone and "Castle Crush is cleared" or "Coming up: Castle Crush"),
    noteText = inCastle and "Leave Rambi's crate shut. If Rambi breaks out, exit the level from the pause menu and try again."
      or (ccDone and "You can replay it from the K. Rool's Keep map any time for this."
        or "K. Rool's Keep, level 3. This page opens by itself when you get there."),
  }

  -- ---- Out ----------------------------------------------------------------------------------------------
  local out = {
    ready = true,
    lives = lives, bananaCoins = u16(BANANA_COINS), kremkoins = kremkoins, dkCoins = u16(DK_COINS),
    hasLevel = here ~= nil, level = here and here.level.name or "", kong = kong,
    world = { name = w.name, progress = cleared .. "/" .. #w.levels, levels = rows,
      prev = wsel > 1 and wsel - 1 or #WORLDS, next = wsel < #WORLDS and wsel + 1 or 1 },
    guide = guide, island = island, toll = toll, missable = missable,
    tabs = {},
  }
  for i, t in ipairs(TABS) do
    out.tabs[i] = { name = t.name, page = t.page, on = page == t.page, icon = asset("tab-" .. t.page) }
  end

  -- The game moved to another level: the World and Guide tabs follow it again, and entering Castle Crush
  -- brings up the missable achievement.
  if loaded ~= lastLevel then
    local first = lastLevel == nil
    lastLevel = loaded
    if not first and here then
      local act = { set = { world = "", guide = "" } }
      if inCastle then act.navigate = "missable" end
      out.ui = act
      idle = 0
      return out
    end
  end

  if idle >= IDLE_TICKS and (page ~= "world" or (ui.world ~= nil and ui.world ~= "") or (ui.guide ~= nil and ui.guide ~= "")) then
    idle = 0
    out.ui = { set = { world = "", guide = "" }, navigate = "world" }
  end
  return out
end
