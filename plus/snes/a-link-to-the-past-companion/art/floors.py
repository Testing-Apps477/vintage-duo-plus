#!/usr/bin/env python3
"""Works out which floor each dungeon room is on, from ALttP Door Randomizer's tables (MIT,
github.com/aerinon/ALttPDoorRandomizer, branch DoorDev): Doors.py (each door's room and direction) and
DoorShuffle.py (which doors join: spiral stairs change the floor, the rest keep it). Writes art/floors.json.

    curl -o /tmp/src/dr_Doors.py https://raw.githubusercontent.com/aerinon/ALttPDoorRandomizer/DoorDev/Doors.py
    curl -o /tmp/src/dr_DoorShuffle.py https://raw.githubusercontent.com/aerinon/ALttPDoorRandomizer/DoorDev/DoorShuffle.py
    python3 art/floors.py
Rooms the tables leave out (separate entrances, boss rooms) are placed by hand in data.py's FLOOR_FIX.
"""
import os
import re, json, ast
D = open('/tmp/src/dr_Doors.py').read(); S = open('/tmp/src/dr_DoorShuffle.py').read()
door = {}  # name -> (type, dir, room)
for m in re.finditer(r"create_door\(player, (['\"])(.+?)\1, (\w+)\)(?:\.dir\((\w+), (0x[0-9a-fA-F]+))?", D):
    door[m.group(2)] = (m.group(3), m.group(4), int(m.group(5), 16) if m.group(5) else None)
def lst(name):
    i = S.index('\n' + name + ' = ['); j = S.index('\n]', i)
    body = S[i + len(name) + 4:j + 2]
    return ast.literal_eval(body)
edges = []
for nm in ['spiral_staircases']:
    for a, b in lst(nm):
        da, db = door.get(a), door.get(b)
        if da and db and da[2] is not None and db[2] is not None:
            d = 1 if da[1] == 'Up' else -1
            edges.append((da[2], db[2], d))
for nm in ['straight_staircases', 'open_edges', 'default_door_connections', 'ladders']:
    for a, b in lst(nm):
        da, db = door.get(a), door.get(b)
        if da and db and da[2] is not None and db[2] is not None and da[2] != db[2]:
            edges.append((da[2], db[2], 0))
adj = {}
for a, b, d in edges:
    adj.setdefault(a, []).append((b, d)); adj.setdefault(b, []).append((a, -d))
# rooms per dungeon by door name prefix
PRE = {'HC': ['Hyrule', 'Sewers', 'Sanctuary'], 'EP': ['Eastern'], 'DP': ['Desert'], 'TH': ['Hera'], 'CT': ['Tower'],
       'PD': ['PoD'], 'SP': ['Swamp'], 'SW': ['Skull'], 'TT': ['Thieves'], 'IP': ['Ice'], 'MM': ['Mire'], 'TR': ['TR'], 'GT': ['GT']}
room_d = {}
for n, (t, d, r) in door.items():
    if r is None: continue
    for k, ps in PRE.items():
        if any(n.startswith(p + ' ') for p in ps): room_d.setdefault(r, k)
START = {'HC': (0x61, 0), 'EP': (0xC9, 0), 'DP': (0x84, 0), 'TH': (0x77, 0), 'CT': (0xE0, 0), 'PD': (0x4A, 0), 'SP': (0x28, -1),
         'SW': (0x58, -1), 'TT': (0xDB, 0), 'IP': (0x0E, 0), 'MM': (0x98, -1), 'TR': (0xD6, 0), 'GT': (0x0C, 0)}
out = {}
for k, (r0, f0) in START.items():
    fl = {r0: f0}; q = [r0]
    while q:
        r = q.pop()
        for b, d in adj.get(r, []):
            if b not in fl and room_d.get(b) == k: fl[b] = fl[r] + d; q.append(b)
    rest = [r for r, kk in room_d.items() if kk == k and r not in fl]
    out[k] = {'floors': fl, 'unplaced': rest}
for k, v in out.items():
    fs = {}
    for r, f in v['floors'].items(): fs.setdefault(f, []).append(r)
    print(k, {f: sorted('%02X' % r for r in rs) for f, rs in sorted(fs.items(), reverse=True)}, 'unplaced', ['%02X' % r for r in v['unplaced']])
json.dump({k: {'floors': {'%d' % r: f for r, f in v['floors'].items()}, 'unplaced': v['unplaced']} for k, v in out.items()}, open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'floors.json'), 'w'))
