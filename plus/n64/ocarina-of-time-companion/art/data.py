#!/usr/bin/env python3
"""Writes data.lua: the places of places.py with their positions, and the dungeons' chests, skulltulas and
heart pieces, all looked up in the ROM (USA 1.0, which isn't part of the pack).

    python3 art/data.py "Ocarina of Time (USA).z64"
"""
import re, struct, sys, pathlib
import places as T

rom = open(sys.argv[1], "rb").read()

def yaz0(b):
    n = struct.unpack(">I", b[4:8])[0]; o = bytearray(); p = 16
    while len(o) < n:
        c = b[p]; p += 1
        for i in range(8):
            if len(o) >= n: break
            if c & (0x80 >> i): o.append(b[p]); p += 1
            else:
                a, d = b[p], b[p + 1]; p += 2; back = ((a & 15) << 8 | d) + 1; l = a >> 4
                if l == 0: l = b[p] + 0x12; p += 1
                else: l += 2
                for _ in range(l): o.append(o[-back])
    return bytes(o[:n])

DMA, files, cache = 0x7430, {}, {}
i = 0
while True:
    vs, ve, ps, pe = struct.unpack(">4I", rom[DMA + i * 16:DMA + i * 16 + 16])
    if ve == 0: break
    files[vs] = (ve, ps, pe); i += 1
def data(v):
    if v not in cache:
        ve, ps, pe = files[v]
        cache[v] = yaz0(rom[ps:pe]) if pe else rom[ps:ps + ve - v]
    return cache[v]
CODE = data(sorted(files)[27])
def u32(b, o): return struct.unpack(">I", b[o:o + 4])[0]
SCENES = 0xEA440

def commands(f, p):
    while f[p] != 0x14:
        yield f[p], f[p + 1], u32(f, p + 4); p += 8

def scene_file(s):
    v = u32(CODE, SCENES + s * 0x14)
    return v if v in files else None

def actors(s):
    """(room, actor id, (x, y, z), rotation z, params) over every version of every room, once each."""
    f, out, seen = data(scene_file(s)), [], set()
    for c, n, a in commands(f, 0):
        if c != 4: continue
        for r in range(n):
            g = data(u32(f, (a & 0xFFFFFF) + 8 * r)); heads = [0]
            for c2, n2, a2 in commands(g, 0):
                if c2 == 0x18: heads += [x & 0xFFFFFF for x in struct.unpack(">3I", g[a2 & 0xFFFFFF:][:12]) if x]
            for h in heads:
                try: cs = list(commands(g, h))
                except IndexError: continue
                for c2, n2, a2 in cs:
                    if c2 != 1: continue
                    for k in range(n2):
                        v = struct.unpack(">H3h3hH", g[(a2 & 0xFFFFFF) + 16 * k:][:16])
                        key = (r, v[0], v[1:4], v[7])
                        if key not in seen: seen.add(key); out.append((r, v[0], v[1:4], v[6], v[7]))
    return out

def ground(s):
    """Where the scene can be stood on: (x0, z0, x1, z1), and where its collision header is."""
    f = data(scene_file(s))
    h = next(a & 0xFFFFFF for c, n, a in commands(f, 0) if c == 3)
    nv, vp, np_, pp = struct.unpack(">H", f[h + 12:h + 14])[0], u32(f, h + 16) & 0xFFFFFF, struct.unpack(">H", f[h + 20:h + 22])[0], u32(f, h + 24) & 0xFFFFFF
    xs, zs = [], []
    for k in range(np_):
        p = struct.unpack(">8H", f[pp + 16 * k:pp + 16 * k + 16])
        if struct.unpack(">h", f[pp + 16 * k + 10:pp + 16 * k + 12])[0] < 0x3000: continue
        for q in p[1:4]:
            x, y, z = struct.unpack(">3h", f[vp + (q & 0x1FFF) * 6:][:6]); xs.append(x); zs.append(z)
    return (min(xs), min(zs), max(xs), max(zs)), h

def lua(v):
    if isinstance(v, bool): return "true" if v else "false"
    if isinstance(v, str): return '"' + v.replace("\\", "\\\\").replace('"', '\\"') + '"'
    if isinstance(v, (int, float)): return str(v)
    if isinstance(v, dict): return "{ " + ", ".join(f"{k} = {lua(x)}" for k, x in v.items()) + " }"
    return "{ " + ", ".join(lua(x) for x in v) + " }"

ACT = {}
def of(s, kind):
    if s not in ACT: ACT[s] = actors(s)
    a = ACT[s]
    if kind == "chest": return [x for x in a if x[1] == 0xA]
    if kind == "hp": return [x for x in a if x[1] == 0x15 and x[4] & 0xFF == 6]
    if kind == "grotto": return [x for x in a if x[1] == 0x9B]
    if kind == "gs": return [x for x in a if x[1] == 0x95 and x[4] & 0xE000]

def spot(s, where):
    if isinstance(where, tuple): return where
    kind, n = where.split(); x = of(s, kind)[int(n)][2]
    return x[0], x[2]

BOX, HEAD = {}, {}
for s in range(0x65):
    if scene_file(s) is None: continue
    BOX[s], HEAD[s] = ground(s)

def on_map(area, s, x, z):
    """World-map position in % of the map: the area's own box, by where in the scene it is."""
    name, cx, cy, hw, hh = T.AREAS[area][:5]
    if s == 0x51: return round(52 + x * 0.0018, 1), round(28 + z * 0.0024, 1)
    x0, z0, x1, z1 = BOX[s]
    fx = max(0, min(1, (x - x0) / (x1 - x0))) * 2 - 1; fz = max(0, min(1, (z - z0) / (z1 - z0))) * 2 - 1
    return round(cx + fx * hw, 1), round(cy + fz * hh, 1)

out = ["-- Written by art/data.py. Places, chests and dungeons, with their positions; scene boxes for the pictures.", "local D = {}", ""]
out.append("D.areas = {")
for k, (n, cx, cy, hw, hh, c, a) in T.AREAS.items():
    out.append(f"  {k} = " + lua(dict(name=n, short=T.SHORT[k], x=cx, y=cy, hw=hw, hh=hh, c=c, a=a)) + ",")
out.append("}\nD.links = " + lua([list(l) for l in T.LINKS]))
out.append("D.sceneArea = { " + ", ".join(f"[{k}] = {lua(v)}" for k, v in T.SCENE_AREA.items()) + " }")
out.append("D.sceneName = { " + ", ".join(f"[{k}] = {lua(v)}" for k, v in T.SCENE_NAME.items()) + " }")
out.append("-- scene -> the floor's box (x0, z0, x1, z1) and where its collision header is")
out.append("D.scenes = {")
for s in BOX: out.append(f"  [{s}] = " + lua(list(BOX[s]) + [HEAD[s]]) + ",")
out.append("}")

def flag(t):
    if not t: return {}
    w = t.split()
    return dict(f=w[0], a=int(w[1], 0), b=int(w[2], 0) if len(w) > 2 else 0) if len(w) > 1 else dict(f=w[0])
out.append("D.places = {")
for id, kind, area, s, where, fl, age, need, name, how in T.P:
    sc = 0x51 if s in (0x20, 0x1D) else s
    x, z = spot(s, where)
    mx, my = on_map(area, s, x, z)
    e = dict(id=id, kind=kind, area=area, s=s, x=x, z=z, mx=mx, my=my, age=age, need=need, name=name, how=how); e.update(flag(fl))
    if "omb the ground" in how or "Storms" in how and "grotto" in how.lower() or need == "blast": e["hid"] = True
    out.append("  " + lua(e) + ",")
found = {}
for s in BOX:
    for r, a, pos, rz, p in of(s, "gs"): found[(p >> 8 & 0x1F, p & 0xFF)] = (s, pos)
for (g, m), (area, s, where, age, need, night, how) in T.GS.items():
    x, z = where or (found[(g, m)][1][0], found[(g, m)][1][2])
    mx, my = on_map(area, s, x, z)
    out.append("  " + lua(dict(id=f"gs_{g:x}_{m:x}", kind="gs", area=area, s=s, x=x, z=z, mx=mx, my=my, age=age, need=need, night=bool(night),
                              f="g", a=g, b=m, name="Gold Skulltula", how=how)) + ",")
out.append("}")
out.append("-- the levels, with every chest, skulltula and heart piece inside")
out.append("D.levels = {")
total = 0
for id, num, name, area, (x, z), age, mi, s, boss, reward, get, inside, bname, bneed, icon in T.LEVELS:
    outs = {"deku": 0x55, "dc": 0x60, "jabu": 0x59, "forest": 0x56, "fire": 0x61, "water": 0x57, "shadow": 0x53, "spirit": 0x5C, "well": 0x52, "ice": 0x59, "gtg": 0x5D, "ganon": 0x64}[id]
    mx, my = on_map(area, outs, x, z)
    items, seen = [], set()
    for r, a, pos, rz, p in of(s, "chest"):
        gi, fl = p >> 5 & 0x7F, p & 0x1F
        if (fl, gi) in seen: continue
        seen.add((fl, gi)); items.append(dict(k="c", n=T.GI.get(gi, "Chest"), gi=gi, b=fl, x=pos[0], y=pos[1], z=pos[2], r=r))
    for r, a, pos, rz, p in of(s, "gs"): items.append(dict(k="g", n="Gold Skulltula", gi=-1, a=p >> 8 & 0x1F, b=p & 0xFF, x=pos[0], y=pos[1], z=pos[2], r=r)); total += 1
    for r, a, pos, rz, p in of(s, "hp"): items.append(dict(k="k", n="Heart Piece", gi=0x3E, b=p >> 8 & 0x3F, x=pos[0], y=pos[1], z=pos[2], r=r))
    e = dict(id=id, num=num, name=name, area=area, s=outs, x=x, z=z, mx=mx, my=my, age=age, map=mi, scene=s, bossScene=boss, reward=reward, get=get, inside=inside, boss=bname, bossNeed=bneed, icon=icon)
    out.append("  " + lua(e)[:-2] + ", floors = " + lua([dict(n=n, y=y) for n, y in T.FLOORS.get(mi, [("1F", -30000)])]) + ", items = {")
    for it in items: out.append("    " + lua(it) + ",")
    out.append("  } },")
out.append("}\n\nreturn D")
pathlib.Path(__file__).parent.parent.joinpath("data.lua").write_text("\n".join(out) + "\n", encoding="utf-8")
print(len(T.P), "places,", len(T.GS), "skulltulas outside,", total, "inside,", len(BOX), "scenes")
