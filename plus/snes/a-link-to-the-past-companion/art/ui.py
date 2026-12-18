#!/usr/bin/env python3
"""Draws the pack's own art with Pillow (nothing is taken from the game): both world maps, their close-ups,
the scenery behind the pages (Hyrule field, Dark World, castle stone), a dungeon room and the 12 x 12 icons.

    python3 art/ui.py
"""
import os
import random
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "assets")


def hexc(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


# ---------------------------------------------------------------- terrain (32 x 32 cells a world)
def grid(f): return [[f] * 32 for _ in range(32)]


def rect(g, x0, y0, x1, y1, c):
    for y in range(max(0, y0), min(32, y1)):
        for x in range(max(0, x0), min(32, x1)):
            g[y][x] = c


def light():
    g = grid('.')
    rect(g, 0, 0, 8, 8, 'T'); rect(g, 6, 7, 8, 8, '.'); rect(g, 1, 2, 5, 5, '.'); rect(g, 8, 0, 12, 3, '.')
    g[1][10] = 't'; g[0][9] = 't'; g[2][11] = 't'
    rect(g, 8, 3, 12, 6, 'R'); rect(g, 12, 0, 32, 6, 'M'); rect(g, 10, 6, 30, 7, 'R')
    rect(g, 29, 1, 31, 7, 'W'); rect(g, 28, 7, 31, 10, 'W'); rect(g, 22, 9, 30, 11, 'W'); rect(g, 22, 11, 24, 24, 'W')
    rect(g, 20, 24, 28, 32, 'W'); rect(g, 23, 27, 25, 29, '.'); rect(g, 19, 26, 20, 30, 'W')
    rect(g, 12, 12, 20, 19, 'W'); rect(g, 13, 13, 19, 18, 'C'); rect(g, 15, 18, 17, 19, 'B')
    rect(g, 14, 8, 16, 10, 'C')
    for x, y in [(17, 8), (19, 8), (17, 10), (19, 10), (18, 9)]: g[y][x] = 'g'
    rect(g, 9, 9, 11, 11, 'W'); rect(g, 0, 8, 3, 11, 'T')
    rect(g, 8, 12, 11, 17, 'T'); rect(g, 8, 20, 12, 24, 'T'); rect(g, 4, 24, 6, 25, 'T')
    for x, y in [(1, 14), (3, 12), (5, 13), (6, 15), (2, 17), (5, 18), (7, 17), (1, 19), (4, 15), (6, 13), (5, 21), (9, 17)]: g[y][x] = 'H'
    g[13][2] = 'O'
    rect(g, 26, 12, 30, 16, 'E'); rect(g, 30, 12, 32, 20, 'T'); g[14][25] = 'H'; g[9][25] = 'H'
    g[21][17] = 'H'; g[22][27] = 'H'
    rect(g, 0, 24, 8, 32, 'S'); rect(g, 8, 24, 9, 32, 'R'); rect(g, 1, 25, 4, 27, 'E')
    rect(g, 13, 28, 15, 30, 'W'); g[28][13] = 'H'; rect(g, 28, 24, 32, 28, 'R')
    rect(g, 3, 20, 26, 21, 'p'); rect(g, 16, 19, 17, 30, 'p'); rect(g, 4, 11, 5, 20, 'p'); rect(g, 24, 15, 26, 16, 'p'); rect(g, 22, 20, 24, 21, 'B')
    rect(g, 17, 0, 20, 2, 'E'); rect(g, 30, 0, 32, 1, 'M')
    return g


def dark():
    m = {'.': ',', 'T': 'X', 't': 'x', 'M': 'N', 'W': 'V', 'C': ',', 'B': 'b', 'g': ',', 'O': ',', 'S': 'Q', 'p': 'q', 'R': 'r', 'E': 'e', 'H': 'h'}
    g = [[m.get(c, c) for c in row] for row in light()]
    rect(g, 12, 12, 20, 19, ','); rect(g, 13, 12, 19, 18, 'P')
    rect(g, 0, 24, 8, 32, 'Q')
    for x, y in [(2, 26), (5, 28), (3, 30), (6, 25)]: rect(g, x, y, x + 2, y + 1, 'V')
    rect(g, 1, 25, 4, 27, 'e'); rect(g, 23, 27, 25, 29, 'e'); rect(g, 29, 0, 32, 2, 'e'); rect(g, 17, 0, 20, 3, 'e')
    rect(g, 1, 1, 4, 4, 'e'); rect(g, 13, 28, 15, 30, 'e'); rect(g, 2, 14, 4, 16, 'e'); rect(g, 26, 12, 30, 16, 'e')
    return g


COL = {
    '.': ('#58a838', '#68b848'), 't': ('#58a838', '#186820'), 'T': ('#1c7024', '#0c4a14'), 'M': ('#a87848', '#886038'), 'R': ('#7a5a3c', '#5a3c24'),
    'W': ('#3868d8', '#7098f0'), 'S': ('#e0c878', '#c8a858'), 'H': ('#b89868', '#c84830'), 'C': ('#a8a8b0', '#707078'), 'E': ('#d0c098', '#908060'),
    'p': ('#d8b070', '#c8a060'), 'B': ('#a06830', '#704818'), 'g': ('#58a838', '#909098'), 'O': ('#b89868', '#303030'),
    ',': ('#8a7a38', '#988840'), 'x': ('#8a7a38', '#4a4a20'), 'X': ('#4a5228', '#2c3014'), 'N': ('#8c5050', '#6c3838'), 'r': ('#6a4030', '#4a2818'),
    'V': ('#286878', '#4890a0'), 'Q': ('#6a6040', '#58502c'), 'h': ('#7a6848', '#6838a0'), 'e': ('#9878a8', '#584068'), 'q': ('#a08858', '#907848'),
    'b': ('#704820', '#502c10'), 'P': ('#585060', '#383040'),
}


def draw_world(g, px, seed):
    im = Image.new("RGB", (32 * px, 32 * px)); d = ImageDraw.Draw(im); R = random.Random(seed)
    for y in range(32):
        for x in range(32):
            ch = g[y][x]; a, b = COL[ch]; X, Y = x * px, y * px
            d.rectangle([X, Y, X + px - 1, Y + px - 1], fill=a)
            s = max(1, px // 6)
            if ch in 'TX':
                for _ in range(3):
                    cx, cy, r = X + R.random() * px, Y + R.random() * px, px * .28
                    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=b)
            elif ch in 'tx':
                r = px * .35; d.ellipse([X + px / 2 - r, Y + px / 2 - r, X + px / 2 + r, Y + px / 2 + r], fill=b)
            elif ch in 'MNRr':
                for _ in range(3):
                    x0, y0 = X + R.random() * px * .7, Y + R.random() * px * .7
                    d.rectangle([x0, y0, x0 + px * .3, y0 + px * .2], fill=b)
            elif ch in 'WV':
                x0, y0 = X + R.random() * px * .5, Y + px * (.3 + R.random() * .4)
                d.rectangle([x0, y0, x0 + px * .4, y0 + max(1, s * .6)], fill=b)
            elif ch in 'HhO':
                d.rectangle([X + px * .1, Y + px * .1, X + px * .9, Y + px * .65], fill=b)
                d.rectangle([X + px * .25, Y + px * .65, X + px * .75, Y + px * .9], fill='#e8d8b0')
                if ch == 'O':
                    d.rectangle([X + px * .15, Y + px * .15, X + px * .85, Y + px * .85], fill='#9898a0')
                    d.rectangle([X + px * .3, Y + px * .3, X + px * .7, Y + px * .7], fill='#181818')
            elif ch in 'CEPe':
                d.rectangle([X, Y + px - s, X + px - 1, Y + px - 1], fill=b); d.rectangle([X + px - s, Y, X + px - 1, Y + px - 1], fill=b)
            elif ch in 'gS.,Qpq' and R.random() < .25:
                x0, y0 = X + R.random() * px * .8, Y + R.random() * px * .8
                d.rectangle([x0, y0, x0 + max(1, px * .15), y0 + max(1, px * .15)], fill=b)
            if ch == 'g':
                d.rectangle([X + px * .3, Y + px * .2, X + px * .7, Y + px * .8], fill=b)
    return im


def draw_close(g, seed):
    """Every cell as 4 x 4 tiles of 10 px: the close-up of a screen."""
    P = 40; im = Image.new("RGB", (32 * P, 32 * P)); d = ImageDraw.Draw(im); R = random.Random(seed)
    for y in range(32):
        for x in range(32):
            ch = g[y][x]; a, b = COL[ch]; X, Y = x * P, y * P
            if ch in 'HhOCEePgtTXx':
                base = COL[ch][0] if ch in 'TX' else COL[',' if ch in 'hexX' else '.'][0]
            else:
                base = a
            d.rectangle([X, Y, X + P - 1, Y + P - 1], fill=base)
            for i in range(16):
                tx, ty = X + (i % 4) * 10, Y + (i // 4) * 10
                if ch in '.,tgHhO' and R.random() < .35:
                    d.rectangle([tx + 3, ty + 5, tx + 4, ty + 7], fill=(0, 0, 0, 40)); d.rectangle([tx + 6, ty + 4, tx + 7, ty + 7], fill=(0, 0, 0, 40))
                if ch in 'WV' and R.random() < .5: d.rectangle([tx + 1, ty + 4, tx + 6, ty + 5], fill=b)
                if ch in 'SQ' and R.random() < .4: d.rectangle([tx + 2, ty + 2, tx + 4, ty + 3], fill=b)
                if ch in 'MNRr':
                    ox, oy = R.random() * 4, R.random() * 4
                    d.rectangle([tx + ox, ty + oy, tx + ox + 4, ty + oy + 3], fill=b)
                if ch in 'pq' and R.random() < .3: d.rectangle([tx + 3, ty + 3, tx + 5, ty + 5], fill=b)
            if ch in 'TX':
                for i in range(4):
                    cx, cy = X + 10 + (i % 2) * 20, Y + 10 + (i // 2) * 20
                    d.rectangle([cx - 2, cy + 4, cx + 1, cy + 9], fill='#5a3818')
                    d.ellipse([cx - 10, cy - 10, cx + 10, cy + 10], fill=b)
                    d.ellipse([cx - 8, cy - 8, cx + 2, cy + 2], fill='#2c8a34' if ch == 'T' else '#5a6630')
            if ch in 'tx':
                d.rectangle([X + 18, Y + 22, X + 22, Y + 31], fill='#5a3818'); d.ellipse([X + 8, Y + 6, X + 32, Y + 30], fill=b)
            if ch in 'Hh':
                d.rectangle([X + 5, Y + 18, X + 34, Y + 35], fill='#e8d8b0'); d.rectangle([X + 2, Y + 4, X + 37, Y + 19], fill=b)
                for k in range(4): d.line([X + 2, Y + 7 + k * 4, X + 37, Y + 7 + k * 4], fill='#00000040' if False else tuple(max(0, c - 40) for c in hexc(b)))
                d.rectangle([X + 16, Y + 26, X + 23, Y + 35], fill='#583818')
                d.rectangle([X + 8, Y + 23, X + 12, Y + 27], fill='#80b8f0'); d.rectangle([X + 27, Y + 23, X + 31, Y + 27], fill='#80b8f0')
            if ch == 'O':
                d.rectangle([X + 6, Y + 6, X + 33, Y + 33], fill='#9898a0'); d.rectangle([X + 6, Y + 30, X + 33, Y + 33], fill='#707078')
                d.rectangle([X + 12, Y + 12, X + 27, Y + 27], fill='#101018'); d.rectangle([X + 4, Y + 2, X + 35, Y + 6], fill='#6a4020')
            if ch in 'CEeP':
                d.rectangle([X + 2, Y + 2, X + 37, Y + 37], fill=a)
                for k in range(4):
                    d.line([X + 2, Y + 2 + k * 10, X + 37, Y + 2 + k * 10], fill=b)
                    d.line([X + 7 + (k % 2) * 10, Y + 2 + k * 10, X + 7 + (k % 2) * 10, Y + 11 + k * 10], fill=b)
            if ch == 'g':
                d.rectangle([X + 14, Y + 10, X + 25, Y + 27], fill='#909098'); d.rectangle([X + 14, Y + 26, X + 25, Y + 28], fill='#606068')
            if ch == 'B':
                for k in range(5): d.rectangle([X, Y + 4 + k * 7, X + P - 1, Y + 5 + k * 7], fill=b)
    return im


# ---------------------------------------------------------------- scenery behind the pages (269 x 234, shown 2x)
def scenery(theme):
    W, H = 269, 234; im = Image.new("RGB", (W, H)); d = ImageDraw.Draw(im); R = random.Random(11)
    if theme == 'stone':
        d.rectangle([0, 0, W, H], fill='#4a5268')
        for y in range(0, H, 8):
            for x in range(0, W, 8):
                d.rectangle([x, y, x + 7, y + 7], fill='#5a6278' if ((x + y) // 8) % 2 else '#545c72')
                d.line([x, y, x + 7, y], fill='#3e4558'); d.line([x, y, x, y + 7], fill='#3e4558')

        def bricks(y0, h):
            for y in range(y0, y0 + h, 5):
                off = -((y // 5) % 2) * 6
                for x in range(off, W, 12):
                    d.rectangle([x, y, x + 10, y + 3], fill='#7a84a0'); d.line([x, y, x + 10, y], fill='#9aa4c0'); d.line([x, y + 3, x + 10, y + 3], fill='#5a6280')
        bricks(0, 16); bricks(H - 25, 25)
        d.line([0, 16, W, 16], fill='#20242e'); d.line([0, H - 26, W, H - 26], fill='#20242e')
        for x in (6, W - 14, W // 2 - 74, W // 2 + 66):
            y = 3
            glow = Image.new("RGBA", (30, 30), (0, 0, 0, 0)); ImageDraw.Draw(glow).ellipse([0, 0, 29, 29], fill=(248, 160, 40, 46))
            im.paste(glow, (x - 11, y - 11), glow)
            d.rectangle([x, y + 6, x + 7, y + 10], fill='#5a4030'); d.rectangle([x - 1, y + 5, x + 8, y + 6], fill='#806048')
            d.rectangle([x + 2, y + 1, x + 5, y + 5], fill='#f85010'); d.rectangle([x + 3, y + 2, x + 4, y + 4], fill='#f8c020')
        return im
    P = {'field': dict(g='#48a040', d='#2e7a2c', l='#80c860', t1='#1e6a24', t2='#2f8a30', t3='#58b048', dirt='#d0a868', dd='#a87c44',
                       fl=['#f8f8f8', '#f8d838', '#f86050'], b1='#38902c', b2='#68c048'),
         'dark': dict(g='#8a7a36', d='#6a5a22', l='#a89850', t1='#3a3a20', t2='#55532a', t3='#7a7038', dirt='#a88a5c', dd='#7a6038',
                      fl=['#c8a8f0', '#f8a050'], b1='#6a6a2a', b2='#9a9040')}[theme]
    d.rectangle([0, 0, W, H], fill=P['g'])
    for _ in range(900):
        x, y = int(R.random() * W), int(R.random() * H); c = P['d'] if R.random() < .6 else P['l']
        d.point([(x, y), (x + 2, y), (x + 1, y + 1)], fill=c)
    for i in range(40):
        x, y = int(R.random() * W), int(18 + R.random() * (H - 50))
        d.point([(x, y), (x + 2, y), (x + 1, y - 1), (x + 1, y + 1)], fill=P['fl'][i % len(P['fl'])]); d.point((x + 1, y), fill='#f8e040')
    for x in range(-8, W + 8, 15):
        y = -4 + (x % 2) * 2
        d.ellipse([x - 2, y - 2, x + 18, y + 18], fill='#000'); d.ellipse([x - 1, y - 1, x + 17, y + 17], fill=P['t1'])
        d.ellipse([x, y, x + 12, y + 12], fill=P['t2']); d.rectangle([x + 3, y + 2, x + 5, y + 3], fill=P['t3']); d.rectangle([x + 9, y + 4, x + 10, y + 5], fill=P['t3'])
    py = H - 26; d.rectangle([0, py, W, H], fill=P['dirt'])
    for x in range(0, W, 4): d.rectangle([x, py - 1 + (x // 4) % 2, x + 2, py + (x // 4) % 2], fill=P['g'])
    for _ in range(70):
        x, y = int(R.random() * W), int(py + 3 + R.random() * 22); d.line([x, y, x + 1, y], fill=P['dd'])
    for x, y in [(1, 40), (1, 120), (1, 190), (W - 9, 60), (W - 9, 150), (W - 9, 200)]:
        d.rectangle([x - 1, y, x + 8, y + 6], fill='#000'); d.rectangle([x, y - 1, x + 7, y + 7], fill='#000')
        d.rectangle([x, y, x + 7, y + 6], fill=P['b1']); d.rectangle([x + 1, y + 1, x + 3, y + 2], fill=P['b2']); d.rectangle([x + 5, y + 2, x + 6, y + 3], fill=P['b2'])
    return im


def room_pic():
    im = Image.new("RGB", (93, 82)); d = ImageDraw.Draw(im)
    d.rectangle([0, 0, 92, 81], fill='#383050'); d.rectangle([7, 7, 85, 74], fill='#6a5a80')
    for y in range(7, 74, 6):
        for x in range(7, 85, 6):
            if (x + y) % 12: d.rectangle([x + 1, y + 1, x + 5, y + 5], fill='#7a6c90')
    d.rectangle([40, 0, 52, 6], fill='#181020'); d.rectangle([40, 75, 52, 81], fill='#181020')
    d.rectangle([0, 35, 6, 46], fill='#181020'); d.rectangle([86, 35, 92, 46], fill='#181020')
    for x, y in ((12, 12), (75, 12), (12, 63), (75, 63)):
        d.rectangle([x, y, x + 5, y + 5], fill='#5a4030'); d.rectangle([x + 1, y - 2, x + 4, y + 1], fill='#f87818')
    return im


# ---------------------------------------------------------------- icons (12 x 12, original pixel art)
ICON = {
    'bow': ['....aa......', '...a..a.....', '..a....a....', '..a.....s...', '.a......s...', '.a.......s..', '.a.......s..', '.a......s...', '..a.....s...', '..a....a....', '...a..a.....', '....aa......'],
    'boom': ['............', '.bbbbbbb....', '.bBBBBBBb...', '.bBbbbbb....', '.bBb........', '.bBb........', '.bBb........', '.bBb........', '.bBb........', '..b.........', '............', '............'],
    'hook': ['.........kk.', '........kwwk', '.......kwwk.', '......kwk...', '.....kwk....', '....kwk.....', '...kwk......', '..kak.......', '.kaak.......', 'kaak........', 'kak.........', '.k..........'],
    'bombs': ['.......y.y..', '........r...', '.......k.y..', '.....kk.....', '...dddd.....', '..dBBdddd...', '.dBBddddd...', '.dBdddddd...', '.dddddddd...', '..ddddddd...', '...ddddd....', '............'],
    'mushroom': ['............', '...rrrrrr...', '..rRwRRwRr..', '.rRRRRRRRRr.', '.rwRRwRRRwr.', '.rrrrrrrrrr.', '....wwww....', '....wwww....', '....wwww....', '...kwwwwk...', '....kkkk....', '............'],
    'powder': ['............', '.....kk.....', '....kyyk....', '.....kk.....', '....pppp....', '...pPPPPp...', '..pPPwPPPp..', '..pPPPPPPp..', '..pPPPPPPp..', '...pPPPPp...', '....pppp....', '............'],
    'fire': ['.........r..', '........ryr.', '.......ryyr.', '........rr..', '.......aa...', '......aa....', '.....aa.....', '....aa......', '...aa.......', '..aa........', '.aa.........', '............'],
    'ice': ['.........c..', '........cwc.', '.......cwwc.', '........cc..', '.......aa...', '......aa....', '.....aa.....', '....aa......', '...aa.......', '..aa........', '.aa.........', '............'],
    'bombos': ['....yyyy....', '..yyrrrryy..', '.yrrRRRRrry.', '.yrRRyyRRry.', 'yrRRyRRyRRry', 'yrRyRRRRyRry', 'yrRyRRRRyRry', 'yrRRyRRyRRry', '.yrRRyyRRry.', '.yrrRRRRrry.', '..yyrrrryy..', '....yyyy....'],
    'ether': ['....yyyy....', '..yyccccyy..', '.yccCCCCccy.', '.ycCCwwCCcy.', 'ycCCwCCwCCcy', 'ycCwCCCCwCcy', 'ycCwCCCCwCcy', 'ycCCwCCwCCcy', '.ycCCwwCCcy.', '.yccCCCCccy.', '..yyccccyy..', '....yyyy....'],
    'quake': ['....yyyy....', '..yyggggyy..', '.yggGGGGggy.', '.ygGGwwGGgy.', 'ygGGwGGwGGgy', 'ygGwGGGGwGgy', 'ygGwGGGGwGgy', 'ygGGwGGwGGgy', '.ygGGwwGGgy.', '.yggGGGGggy.', '..yyggggyy..', '....yyyy....'],
    'lamp': ['.....y......', '....yry.....', '.....y......', '....kkk.....', '...rrrrr....', '..rRRRRRr...', '..rRRRRRrrr.', '..rrrrrrr..r', '...rrrrr..r.', '....kkkrrr..', '............', '............'],
    'hammer': ['............', '.kkkkkkkk...', '.kYYYYYYk...', '.kyyyyyyk...', '.kkkkakkk...', '.....aa.....', '.....aa.....', '.....aa.....', '.....aa.....', '.....aa.....', '.....kk.....', '............'],
    'shovel': ['........kk..', '.......kaak.', '........kk..', '.......aa...', '......aa....', '.....aa.....', '...ssa......', '..swws......', '.swwws......', '.swws.......', '..ss........', '............'],
    'flute': ['............', '..........kk', '.........kck', '........kck.', '.......kck..', '......kCk...', '.....kck....', '....kck.....', '...kCk......', '..kck.......', '.kck........', '.kk.........'],
    'net': ['...wwwww....', '..w.w.w.w...', '.w.w.w.w.w..', '.ww.w.w.ww..', '.w.w.w.w.w..', '..w.w.w.w...', '...wwwwwa...', '.......aa...', '........aa..', '.........aa.', '..........aa', '............'],
    'book': ['............', '.yyyyyyyyy..', '.ygggggggy..', '.ygGGGGGgy..', '.ygGggGGgy..', '.ygGGgGGgy..', '.ygGGGGGgy..', '.ygggggggy..', '.yyyyyyyyy..', '.wwwwwwwww..', '............', '............'],
    'bottle': ['....kkk.....', '....kkk.....', '....wcw.....', '....wcw.....', '...wcccw....', '..wccccCw...', '..wccccCw...', '..wccccCw...', '..wccccCw...', '..wccccCw...', '...wwwww....', '............'],
    'somaria': ['....rrr.....', '...rRRRr....', '...rRwRr....', '...rRRRr....', '....rar.....', '.....a......', '.....a......', '.....a......', '.....a......', '.....a......', '.....a......', '............'],
    'byrna': ['....bbb.....', '...bBBBb....', '...bBwBb....', '...bBBBb....', '....bab.....', '.....a......', '.....a......', '.....a......', '.....a......', '.....a......', '.....a......', '............'],
    'cape': ['....kkkk....', '...kRRRRk...', '..kRRRRRRk..', '..krRRRRrk..', '.krrRRRRrrk.', '.krrRRRRrrk.', '.krrrRRrrrk.', 'krrrrRRrrrrk', 'krrrrrrrrrrk', 'kkrrkrrkrrkk', '..kk.kk.kk..', '............'],
    'mirror': ['....kkkk....', '..kkccCCkk..', '.kcwccCCCck.', '.kwccCCCcck.', '.kcccCCccck.', '.kccCCcccck.', '..kkccCCkk..', '....kaak....', '.....aa.....', '.....aa.....', '....kaak....', '............'],
    'sword': ['..........ww', '.........wsw', '........wsw.', '.......wsw..', '......wsw...', '..y..wsw....', '...yysw.....', '....yy......', '...yyby.....', '..y..bb.....', '.....b.b....', '............'],
    'shield': ['............', '..kkkkkkkk..', '..kBBBBBBk..', '..kBwBBwBk..', '..kBBBBBBk..', '..kByyyyBk..', '..kBByyBBk..', '...kBBBBk...', '....kBBk....', '.....kk.....', '............', '............'],
    'mail': ['............', '...gg..gg...', '..gGGggGGg..', '.gGGGGGGGGg.', '.gGgGGGGgGg.', '..gGGGGGGg..', '...gyyyyg...', '...gGGGGg...', '...gGGGGg...', '..gGGGGGGg..', '..gggggggg..', '............'],
    'boots': ['............', '...rrrr.....', '...rRRr.....', '...rRRr.....', '...rRRr.....', '...rRRrr....', '..rRRRRRrr..', '.rRRRRRRRRr.', '.rrrrrrrrrr.', '.kkkkkkkkkk.', '............', '............'],
    'glove': ['............', '...a.a.a....', '..aAaAaAa...', '..aAaAaAa...', '..aAAAAAa.a.', '..aAAAAAaAa.', '..aAAAAAAAa.', '...aAAAAAa..', '...aAAAAa...', '....aaaa....', '............', '............'],
    'flippers': ['............', '..b.b..b.b..', '.bBbBb.bBbB.', '.bBBBb.bBBb.', '.bBBBb.bBBb.', '..bBBb.bBb..', '..bBb...bb..', '...b........', '............', '............', '............', '............'],
    'pearl': ['............', '....kkkk....', '...kwwPPk...', '..kwwPPPPk..', '..kwPPPPPk..', '..kPPPPPPk..', '..kPPPPPpk..', '...kPPPpk...', '....kkkk....', '............', '............', '............'],
    'link': ['....gggg....', '...gGGGGg...', '..gGGGGGGg..', '..yyyyyyyyg.', '.yyFFFFFFyg.', '.yFkFFFkFyg.', '..FFFFFFFF..', '..FFFrrFFF..', '...FFFFFF...', '....gggg....', '...gGGGGg...', '............'],
    'skull': ['............', '...wwwwww...', '..wwwwwwww..', '.wwwwwwwwww.', '.wkkwwwwkkw.', '.wkkwwwwkkw.', '.wwwwkkwwww.', '..wwwwwwww..', '...wkwwkw...', '...wwwwww...', '............', '............'],
    'heart': ['............', '.RRR...RRR..', 'RRwRR.RRRRR.', 'RwRRRRRRRRR.', 'RRRRRRRRRRR.', 'RRRRRRRRRRR.', '.RRRRRRRRR..', '..RRRRRRR...', '...RRRRR....', '....RRR.....', '.....R......', '............'],
    'rupee': ['.....k......', '....kGk.....', '...kGwGk....', '...kGwGk....', '...kGgGk....', '...kGgGk....', '...kGgGk....', '...kgggk....', '....kgk.....', '.....k......', '............', '............'],
    'bomb': ['............', '.......y....', '......k.....', '....kkk.....', '...kBBdk....', '..kBddddk...', '..kdddddk...', '..kdddddk...', '...kdddk....', '....kkk.....', '............', '............'],
    'arrow': ['.....w......', '....www.....', '...w.a.w....', '.....a......', '.....a......', '.....a......', '.....a......', '.....a......', '....rar.....', '...r.a.r....', '............', '............'],
    'key': ['....yyy.....', '...y...y....', '...y...y....', '....yyy.....', '.....y......', '.....yy.....', '.....y......', '.....yy.....', '.....y......', '............', '............', '............'],
    'pendG': ['.....k......', '....kgk.....', '...kgGgk....', '..kgGwGgk...', '.kgGGGGGgk..', '..kgGGGgk...', '...kgGgk....', '....kgk.....', '.....k......', '............', '............', '............'],
    'pendB': ['.....k......', '....kbk.....', '...kbBbk....', '..kbBwBbk...', '.kbBBBBBbk..', '..kbBBBbk...', '...kbBbk....', '....kbk.....', '.....k......', '............', '............', '............'],
    'pendR': ['.....k......', '....krk.....', '...krRrk....', '..krRwRrk...', '.krRRRRRrk..', '..krRRRrk...', '...krRrk....', '....krk.....', '.....k......', '............', '............', '............'],
    'crystal': ['.....k......', '....kck.....', '...kcwck....', '...kcCck....', '..kcCwCck...', '..kcCCCck...', '..kcCCCck...', '...kcCck....', '...kcCck....', '....kck.....', '.....k......', '............'],
    'chest': ['............', '..kkkkkkkk..', '.kaAAAAAAak.', '.kAaaaaaaAk.', '.kkkkyykkkk.', '.kaAAyyAAak.', '.kAAAkkAAAk.', '.kAAAAAAAAk.', '.kaaaaaaaak.', '.kkkkkkkkkk.', '............', '............'],
    'cup': ['............', '.yyyyyyyyyy.', 'y.yYYYYYYy.y', 'y.yYYYYYYy.y', '.yyYYYYYYyy.', '...yYYYYy...', '....yYYy....', '.....yy.....', '.....yy.....', '....yyyy....', '...yyyyyy...', '............'],
    'empty': ['............'] * 12,
}
ICOL = {'a': '#a86828', 's': '#e8e8f0', 'b': '#1838a8', 'B': '#58a0f8', 'y': '#f8d038', 'Y': '#f8f088', 'r': '#e85820', 'k': '#383838', 'd': '#2838a0',
        'R': '#f84838', 'g': '#208830', 'G': '#68d058', 'w': '#f8f8f8', 'c': '#a8d8f8', 'C': '#6898d8', 'A': '#e8c070', 'F': '#f8b888',
        'p': '#a060c0', 'P': '#e0b8f8'}
VARIANTS = {  # icon name: (base, {colour letter: new colour})
    'boom2': ('boom', {'b': '#a01818', 'B': '#f85858'}), 'bow2': ('bow', {'s': '#c8c8f8', 'a': '#9098b0'}),
    'flute2': ('flute', {'c': '#f8d038', 'C': '#c89818'}),
    'sword2': ('sword', {'s': '#98c8f8', 'w': '#e0f0ff'}), 'sword3': ('sword', {'s': '#f88888', 'w': '#ffd8d8'}), 'sword4': ('sword', {'s': '#f8d038', 'w': '#fff4b0'}),
    'shield2': ('shield', {'B': '#e84838', 'y': '#f8d038'}), 'shield3': ('shield', {'B': '#a8d8f8', 'y': '#f84838', 'k': '#606080'}),
    'mail2': ('mail', {'g': '#2040a8', 'G': '#6898f8'}), 'mail3': ('mail', {'g': '#a01818', 'G': '#f85858'}),
    'glove2': ('glove', {'a': '#806020', 'A': '#f8d038'}),
    'bottleR': ('bottle', {'c': '#f84838', 'C': '#a82818'}), 'bottleG': ('bottle', {'c': '#58d058', 'C': '#208830'}),
    'bottleB': ('bottle', {'c': '#5888f8', 'C': '#2040a8'}), 'bottleF': ('bottle', {'c': '#f8b8e8', 'C': '#e060c0'}),
    'bottleE': ('bottle', {'c': '#f8e058', 'C': '#c89818'}), 'bottleM': ('bottle', {'c': '#f87858', 'C': '#a84028'}),
}


def icon(rows, cols):
    im = Image.new("RGBA", (12, 12), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != '.': im.putpixel((x, y), hexc(cols.get(ch, ICOL.get(ch, '#ff00ff'))) + (255,))
    return im


HUD_HEART = ['.RR.RR.', 'RwRRRRR', 'RRRRRRR', 'RRRRRRR', '.RRRRR.', '..RRR..', '...R...']


def hud_heart(kind):
    # the HUD's small heart: full, half (left side red) or empty
    im = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    for y, row in enumerate(HUD_HEART):
        for x, ch in enumerate(row):
            if ch == '.': continue
            red = kind == 'F' or (kind == 'H' and x <= 3)
            c = ('#f8f8f8' if ch == 'w' else '#f83828') if red else '#582018'
            im.putpixel((x, y + 1), hexc(c) + (255,))
    return im


def tab_plate(kind, w=81, h=40):
    # tab signs: wooden planks (Light World), grey-brown planks (Dark World), stone blocks (indoors)
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    if kind == 'stone':
        d.rectangle([0, 0, w - 1, h - 1], fill=hexc('#20242e'))
        d.rectangle([2, 2, w - 3, h - 3], fill=hexc('#7c8498'))
        d.rectangle([2, 2, w - 3, 3], fill=hexc('#c8d0e0')); d.rectangle([2, 2, 3, h - 3], fill=hexc('#c8d0e0'))
        d.rectangle([2, h - 4, w - 3, h - 3], fill=hexc('#4a5062')); d.rectangle([w - 4, 2, w - 3, h - 3], fill=hexc('#4a5062'))
        for x in (26, 54):
            d.rectangle([x, 4, x, h - 5], fill=hexc('#5a6074'))
        d.rectangle([4, h // 2, w - 5, h // 2], fill=hexc('#5a6074'))
        return im
    a, b, hi, lo = ('#b47a3c', '#9c6430', '#d8a060', '#3a1c08') if kind == 'wood' else ('#7a5a50', '#644840', '#a08078', '#201010')
    d.rectangle([0, 0, w - 1, h - 1], fill=hexc(lo))
    d.rectangle([2, 2, w - 3, h - 4], fill=hexc(a))
    for y in range(2, h - 4, 6):
        d.rectangle([2, y + 5, w - 3, y + 5], fill=hexc(b))
    d.rectangle([2, 2, w - 3, 3], fill=hexc(hi))
    for x, y in ((5, 6), (w - 7, 6), (5, h - 9), (w - 7, h - 9)):
        d.rectangle([x, y, x + 1, y + 1], fill=hexc(lo))
    return im


def main():
    os.makedirs(os.path.join(OUT, "ui"), exist_ok=True); os.makedirs(os.path.join(OUT, "icons"), exist_ok=True)
    LW, DW = light(), dark()
    draw_world(LW, 12, 7).save(os.path.join(OUT, "ui", "world-L.png"))
    draw_world(DW, 12, 9).save(os.path.join(OUT, "ui", "world-D.png"))
    draw_close(LW, 3).save(os.path.join(OUT, "ui", "close-L.png"), optimize=True)
    draw_close(DW, 5).save(os.path.join(OUT, "ui", "close-D.png"), optimize=True)
    for t in ("field", "dark", "stone"): scenery(t).save(os.path.join(OUT, "ui", "bg-%s.png" % t))
    room_pic().save(os.path.join(OUT, "ui", "room.png"))
    for k, rows in ICON.items(): icon(rows, {}).save(os.path.join(OUT, "icons", k + ".png"))
    for k, (base, cols) in VARIANTS.items(): icon(ICON[base], cols).save(os.path.join(OUT, "icons", k + ".png"))
    for k in 'FHE': hud_heart(k).save(os.path.join(OUT, "icons", "heart%s.png" % k))
    for k in ('wood', 'dark', 'stone'): tab_plate(k).save(os.path.join(OUT, "ui", "tab-%s.png" % k))
    print("ok art")


if __name__ == "__main__":
    main()
