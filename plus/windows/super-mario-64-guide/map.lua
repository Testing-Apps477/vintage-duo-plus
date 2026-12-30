-- The map: the ground Mario can stand on, seen from above, with the red coins and 1-ups that are left. Both are read
-- from the game while it runs, so what was taken is gone from it, and nothing of the game is in here.
local D = pack.require("data")
local u16, s16, u32 = mem.u16, mem.s16, mem.u32
local M = {}

local OBJECTS, SIZE, COUNT = 0x8033D488, 0x260, 240
local SURFACES, SURFACE_COUNT, WATER, STATE = 0x8038EE9C, 0x80361178, 0x80361184, 0x8033B170
local SEG3, SEG13 = 0x8033B40C, 0x8033B44C
local PIC_W, PIC_H = 560, 420

local function f32(a) return (string.unpack(">f", mem.read(a, 4))) end

-- ================================================================== the ground
-- grass, stone, snow, sand, spooky, water, slide (the game's own kinds of place), lava, quicksand, ice, water that flows
local GROUND = { { 92, 160, 62 }, { 158, 146, 126 }, { 226, 232, 242 }, { 222, 188, 112 }, { 120, 106, 128 }, { 176, 160, 118 }, { 170, 140, 160 }, { 226, 84, 24 },
  { 180, 140, 70 }, { 150, 204, 236 }, { 60, 120, 190 }, { 200, 60, 60 } }
for i = #GROUND + 1, 16 do GROUND[i] = { 150, 150, 150 } end
local KIND = { [0x01] = 7, [0x22] = 8, [0x23] = 8, [0x24] = 8, [0x25] = 8, [0x26] = 8, [0x27] = 8, [0x2D] = 8, [0x2E] = 9, [0x0D] = 10, [0x0E] = 10 }
local SKIP = { [0x0A] = true, [0x12] = true, [0x72] = true, [0x38] = true }
local STOREYS = { [4] = true, [6] = true, [7] = true, [14] = true } -- places with floors above each other
local TYPES = ""
for i = 0, 15 do TYPES = TYPES .. string.pack(">I4I4", 0, i) end

local ground = {}
local function readGround(level, area)
  local count = s16(SURFACE_COUNT + 2)
  local key = level .. "." .. area .. "." .. count
  local g = ground
  if g.key ~= key then
    g = { key = key, i = 0, n = count, verts = {}, polys = {}, kind = u16(u32(STATE + 0x90) + 2) & 7, x0 = 32767, x1 = -32768, z0 = 32767, z1 = -32768, seen = 0, level = level }
    ground = g
    return g -- one update later, when all of it is there
  end
  local pool, verts, polys = u32(SURFACES), g.verts, g.polys
  local last = math.min(g.n, g.i + 320)
  while g.i < last do
    local many = math.min(last - g.i, 32)
    local data = mem.read(pool + g.i * 0x30, many * 0x30)
    for k = 0, many - 1 do
      local at = k * 0x30 + 1
      local ny = string.unpack(">f", data, at + 0x20)
      if ny > 0.05 and #verts < 2700 then
        local type_ = string.unpack(">I2", data, at)
        if not SKIP[type_] then
          local ax, _, az, bx, _, bz, cx, _, cz = string.unpack(">hhhhhhhhh", data, at + 0x0A)
          if type_ ~= 1 then -- the lava goes on far beyond the place itself
            g.x0, g.x1 = math.min(g.x0, ax, bx, cx), math.max(g.x1, ax, bx, cx)
            g.z0, g.z1 = math.min(g.z0, az, bz, cz), math.max(g.z1, az, bz, cz)
          end
          local n = #verts * 3
          verts[#verts + 1] = data:sub(at + 0x0A, at + 0x1B)
          local nx, _, nz = string.unpack(">fff", data, at + 0x1C)
          polys[#polys + 1] = string.pack(">I2I2I2I2hhhI2", KIND[type_] or g.kind, n, n + 1, n + 2, math.floor(nx * 32767), math.floor(ny * 32767), math.floor(nz * 32767), 0)
        end
      end
    end
    g.i = g.i + many
  end
  if g.i >= g.n and not g.data and g.x1 > g.x0 then
    local water, list = {}, u32(WATER)
    if list > 0x80000000 then
      for i = 0, math.min(s16(list), 20) - 1 do
        local id, x1, z1, x2, z2, y = string.unpack(">hhhhhh", mem.read(list + 2 + i * 12, 12))
        if id < 50 then water[#water + 1] = string.pack(">hhhI2I2I2I4", math.min(x1, x2), y, math.min(z1, z2), math.min(math.abs(x2 - x1), 32767), math.min(math.abs(z2 - z1), 32767), 0, 0) end
      end
    end
    g.vertCount, g.polyCount, g.waterCount = #verts * 3, #polys, #water
    g.polysAt = 128 + g.vertCount * 6
    g.waterAt = g.polysAt + g.polyCount * 16
    g.data = TYPES .. table.concat(verts) .. table.concat(polys) .. table.concat(water)
    g.verts, g.polys = {}, {}
    g.u = math.max((g.x1 - g.x0) / PIC_W, (g.z1 - g.z0) / PIC_H, 5)
    g.w, g.h = math.max(8, math.ceil((g.x1 - g.x0) / g.u)), math.max(8, math.ceil((g.z1 - g.z0) / g.u))
  end
  return g
end

local drawn = {}
local function groundPicture(g, y)
  local top = 32000
  if STOREYS[g.level] then top = (y + 450) // 300 * 300 end
  local id = g.key .. "." .. top
  if drawn[id] and gfx.has(drawn[id]) then return drawn[id] end
  if g.now and g.now ~= top and g.wait ~= top then g.wait = top return drawn[g.key .. "." .. g.now] or "" end -- a jump isn't another floor
  g.now, g.wait = top, nil
  drawn[id] = gfx.relief { data = g.data, verts = 128, vertCount = g.vertCount, polys = g.polysAt, polyCount = g.polyCount, types = 0, water = g.waterAt, waterCount = g.waterCount,
    x = g.x0, z = g.z0, scale = g.u, yMin = -32000, yMax = top, width = g.w, height = g.h, colors = GROUND }
  return drawn[id]
end

-- ================================================================== what is there
local RED, STAR, WARP, SPOT = "red", "star", "warp", "spot"
local IS = { [0x3EAC] = { RED }, [0x3E8C] = { STAR }, [0x3EE4] = { STAR }, [0x075C] = { WARP }, [0x4124] = { SPOT },
  [0x407C] = { "up", "1-up." }, [0x40B4] = { "up", "1-up. It jumps out when you come close." }, [0x4044] = { "up", "1-up that runs away when you come close." },
  [0x40EC] = { "up", "Hidden 1-up. Go over the small green spots around it and it comes out." }, [0x41A4] = { "up", "1-up in a tree or on a pole. Climb to its top." },
  [0x5598] = { "fly", "Three butterflies. Touch them: one turns into a 1-up." }, [0x4A58] = { "mole", "Monty Moles. Beat eight of them in a row for a 1-up." } }
local function find()
  local base, list = 0x80000000 + (u32(SEG13) & 0x7FFFFF), {}
  local function add(kind, text, at)
    local x, y, z = string.unpack(">fff", mem.read(at + 0xA0, 12))
    -- one mark for a group
    if kind == "fly" or kind == "mole" then
      for _, m in ipairs(list) do if m.group == kind and (m.x - x) ^ 2 + (m.z - z) ^ 2 < 3200 ^ 2 and math.abs(m.y - y) < 600 then return end end
    end
    list[#list + 1] = { kind = (kind == "fly" or kind == "mole") and "up" or kind, group = kind, text = text, x = x, y = y, z = z, id = kind .. (at - OBJECTS) // SIZE }
  end
  for i = 0, COUNT - 1 do
    local at = OBJECTS + i * SIZE
    if u16(at + 0x74) & 1 == 1 then
      local b = u32(at + 0x20C) - base
      local is = IS[b]
      if is then add(is[1], is[2], at)
      elseif b == 0x2250 then
        local holds = u32(at + 0x144)
        if (holds == 7 or holds == 9) and u32(at + 0x14C) <= 2 then add("up", holds == 9 and "1-up in a yellow block. It runs away, so be quick." or "1-up in a yellow block. Jump up from below or pound it.", at) end
      end
    end
  end
  return list
end

-- ================================================================== the pictures of the marks
local art = {}
local function keep(id, make)
  if not art[id] or not gfx.has(art[id]) then art[id] = make() end
  return art[id]
end
local function shape(id, size, tint, inside)
  return keep(id, function()
    local rows = {}
    for y = 0, size - 1 do for x = 0, size - 1 do rows[#rows + 1] = string.char(inside(x + 0.5, y + 0.5)) end end
    return gfx.texture { data = table.concat(rows), format = "ia8", width = size, height = size, tint = { tint } }
  end)
end
-- intensity in the upper four bits, how solid it is in the lower four: a dark edge around a white shape
local function arrow() return shape("arrow", 20, { 255, 232, 70 }, function(x, y)
  local half = (y - 1) * 0.42
  local notch = y > 14 and (y - 14) * 1.7 or -1
  local d = math.abs(x - 10)
  if y < 1 or y > 18.5 or d > half + 0.6 or d < notch - 1.5 then return 0 end
  return (d > half - 1.6 or d < notch or y > 17.4) and 0x0F or 0xFF
end) end
local function dot(id, tint, ring) return shape(id, 12, tint, function(x, y)
  local d = ((x - 6) ^ 2 + (y - 6) ^ 2) ^ 0.5
  if d > 5.6 then return 0 end
  if d > 4.2 then return 0x0F end
  return ring and d < 2.2 and 0x0F or 0xFF
end) end
local function level(up) return shape(up and "up" or "down", 9, { 255, 255, 255 }, function(x, y)
  if not up then y = 9 - y end
  local d, half = math.abs(x - 4.5), y * 0.55
  if d > half then return 0 end
  return (d > half - 1.3 or y > 7.8) and 0x0F or 0xFF
end) end
local function coin(seg3) return keep("coin", function() return gfx.texture { data = seg3 + 0x5780, format = "ia16", width = 32, height = 32, tint = { { 255, 40, 30 } } } end) end
local function mushroom(seg3) return keep("mushroom", function() return gfx.texture { data = seg3 + 0x29628, format = "rgba16", width = 32, height = 64 } end) end

function M.icon(kind)
  local seg3 = 0x80000000 + (u32(SEG3) & 0x7FFFFF)
  return { src = kind == RED and coin(seg3) or mushroom(seg3), w = "20px", h = "20px" }
end

-- ================================================================== the view
local list, seen = {}, -10
-- w, h: the window. pick: the mark that was chosen (none: the nearest). warps: the warps are still of use.
function M.view(v, w, h, pick, tick, starPicture, warps)
  local g = readGround(v.level, v.area)
  if not g.data then return nil end
  local mx, my, mz = string.unpack(">fff", mem.read(STATE + 0x3C, 12))
  if tick - seen >= 2 or tick < seen then list, seen = find(), tick end
  local out = { src = groundPicture(g, my), marks = {} }
  local px, py = (mx - g.x0) / g.u, (mz - g.z0) / g.u
  local function shift(p, size, room) return size <= room and (room - size) / 2 or -math.max(0, math.min(size - room, p - room / 2)) end
  local left, top = shift(px, g.w, w), shift(py, g.h, h)
  out.l, out.t, out.w, out.h = string.format("%.0fpx", left), string.format("%.0fpx", top), g.w .. "px", g.h .. "px"
  out.ml, out.mt = string.format("%.0fpx", px + left - 10), string.format("%.0fpx", py + top - 10)
  out.turn = string.format("rotate(%ddeg)", 180 - s16(STATE + 0x2E) * 360 // 65536)
  out.arrow = arrow()

  local seg3 = 0x80000000 + (u32(SEG3) & 0x7FFFFF)
  local red, up, best, chosen = 0, 0, nil, nil
  for _, m in ipairs(list) do
    m.far = ((m.x - mx) ^ 2 + (m.y - my) ^ 2 + (m.z - mz) ^ 2) ^ 0.5
    if m.kind == RED then red = red + 1 elseif m.kind == "up" then up = up + 1 end
    if m.kind == RED or m.kind == "up" then
      if m.id == pick then chosen = m end
      if not best or m.far < best.far then best = m end
    end
  end
  chosen = chosen or best
  local order = {}
  for _, m in ipairs(list) do if m.kind == RED or m.kind == "up" then order[#order + 1] = m end end
  table.sort(order, function(a, b) return a.far < b.far end)
  M.order = {}
  for i, m in ipairs(order) do M.order[i] = m.id end
  M.chosen = chosen and chosen.id

  local size = { red = 18, up = 20, star = 18, warp = 11, spot = 8 }
  for _, m in ipairs(list) do
    if (m.kind ~= WARP or warps) and (m.kind ~= STAR or not v.redDone) then
      local s = size[m.kind]
      local x, y = (m.x - g.x0) / g.u + left, (m.z - g.z0) / g.u + top
      local inside = x > 4 and y > 4 and x < w - 4 and y < h - 4
      if inside or m == chosen then
        -- outside the window: at its edge, in the direction it is
        x, y = math.max(s / 2, math.min(w - s / 2, x)), math.max(s / 2, math.min(h - s / 2, y))
        local dy = m.y - my
        out.marks[#out.marks + 1] = { i = m.id, l = string.format("%.0fpx", x - s / 2), t = string.format("%.0fpx", y - s / 2), w = s .. "px", h = s .. "px",
          src = m.kind == RED and coin(seg3) or m.kind == "up" and mushroom(seg3) or m.kind == STAR and starPicture or m.kind == WARP and dot("warp", { 200, 120, 255 }, true) or dot("spot", { 120, 235, 110 }),
          sel = m == chosen, hasLevel = (m.kind == RED or m.kind == "up") and math.abs(dy) > 250, level = level(dy > 0) }
      end
    end
  end
  out.red, out.up = red, up
  if chosen then
    local dy = chosen.y - my
    out.text = (chosen.kind == RED and "Red coin." or chosen.text) .. (dy > 250 and " It is higher than you." or dy < -250 and " It is lower than you." or "")
  end
  return out
end

function M.near(k) -- the mark after the chosen one
  local at = 0
  for i, id in ipairs(M.order or {}) do if id == M.chosen then at = i end end
  return M.order and M.order[at % math.max(1, #M.order) + 1]
end

return M
