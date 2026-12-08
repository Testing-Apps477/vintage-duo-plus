-- Donkey Kong Country 2: Diddy's Kong Quest (USA) companion: lives and coins, the KONG letters of the
-- level you're in, and every world's levels with their clear, DK coin and bonus barrels.
--
-- Reads work RAM only (bank $7E). Counters: the libretro database's Action Replay codes for this game
-- (lives, banana/Kremkoin/DK coin counts, the level being played). Progress flags and KONG letters: the
-- Archipelago DKC2 client (TheLX5), which reads them from the same RAM. See NOTES.md.

local WORLDS = pack.require("levels")

local W = 0x7E0000
local function u8(a) return mem.u8(W + a) end
local function u16(a) return mem.u16(W + a) end

local LIVES = 0x08BE
local BANANA_COINS, KREMKOINS, DK_COINS = 0x08CA, 0x08CC, 0x08CE
local LOADED_LEVEL = 0x00D3
local KONG_LETTERS = 0x0902 -- bits 0-3: K, O, N, G collected in this level
local BONUS_FLAGS, DK_COIN_FLAGS, CLEAR_FLAGS = 0x59B2, 0x59D2, 0x59F2 -- 32 bytes each

local function flag(base, id) return u8(base + (id >> 3)) & (1 << (id & 7)) ~= 0 end

local LEVEL_NAMES = {}
for _, w in ipairs(WORLDS) do
  for _, l in ipairs(w.levels) do LEVEL_NAMES[l.clear] = l.name end
end

local function marks(n, total)
  local s = {}
  for i = 1, total do s[i] = i <= n and "●" or "○" end
  return table.concat(s)
end

function update(ui)
  ui = ui or {}
  local lives = u16(LIVES)
  local totals = { clears = 0, levels = 0, coins = 0, coinTotal = 0, bonus = 0, bonusTotal = 0 }
  local worlds = {}

  for wi, w in ipairs(WORLDS) do
    local levels, cleared = {}, 0
    for _, l in ipairs(w.levels) do
      local done = flag(l.clearInBonus and BONUS_FLAGS or CLEAR_FLAGS, l.clear)
      local coin = l.coin and flag(DK_COIN_FLAGS, l.coin) or false
      local found, total = 0, l.bonus and #l.bonus or 0
      for _, id in ipairs(l.bonus or {}) do
        if flag(BONUS_FLAGS, id) then found = found + 1 end
      end
      if done then cleared = cleared + 1 end
      totals.levels = totals.levels + 1
      totals.clears = totals.clears + (done and 1 or 0)
      if l.coin then
        totals.coinTotal = totals.coinTotal + 1
        totals.coins = totals.coins + (coin and 1 or 0)
      end
      totals.bonus = totals.bonus + found
      totals.bonusTotal = totals.bonusTotal + total
      levels[#levels + 1] = {
        name = l.name, done = done, boss = l.boss == true,
        hasCoin = l.coin ~= nil, coin = coin,
        hasBonus = total > 0, allBonus = total > 0 and found == total,
        bonus = marks(found, total),
      }
    end
    worlds[wi] = {
      num = tostring(wi), name = w.name, levels = levels,
      progress = cleared .. "/" .. #w.levels,
      complete = cleared == #w.levels,
    }
  end

  -- Before a file is loaded nothing is set yet: show the title card.
  local started = totals.clears > 0 or lives > 0 or u16(KREMKOINS) > 0 or u16(BANANA_COINS) > 0
  if not started then
    return { ready = false, waiting = "Start or load a game" }
  end

  local letters = u8(KONG_LETTERS)
  local kong = {}
  for i, ch in ipairs({ "K", "O", "N", "G" }) do
    kong[i] = { ch = ch, got = letters & (1 << (i - 1)) ~= 0 }
  end
  local level = u8(LOADED_LEVEL)

  local selected = math.tointeger(tonumber(ui.world) or 0) or 0
  if not worlds[selected + 1] then selected = 0 end
  for i, w in ipairs(worlds) do w.on = (i - 1) == selected end
  local world = worlds[selected + 1]

  return {
    ready = true,
    lives = lives,
    bananaCoins = u16(BANANA_COINS),
    kremkoins = u16(KREMKOINS),
    dkCoins = u16(DK_COINS),
    level = LEVEL_NAMES[level] or "",
    hasLevel = LEVEL_NAMES[level] ~= nil,
    kong = kong,
    clears = totals.clears .. "/" .. totals.levels,
    coins = totals.coins .. "/" .. totals.coinTotal,
    bonus = totals.bonus .. "/" .. totals.bonusTotal,
    worlds = worlds,
    world = world,
  }
end
