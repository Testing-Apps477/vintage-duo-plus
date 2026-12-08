# Draws the pack's UI art (all original pixel art, made for this pack): Star Coin medallions, ? / used blocks,
# the red flag, brick tile, hills strip and a cloud. Run: python3 draw.py <out dir>
import math, sys
from PIL import Image, ImageDraw
out = sys.argv[1]

def star(cx, cy, r_out, r_in, rot=-90):
    pts = []
    for i in range(10):
        r = r_out if i % 2 == 0 else r_in
        a = math.radians(rot + i * 36)
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return pts

def coin(name, filled):
    S = 32
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    if filled:
        d.ellipse((0, 0, S - 1, S - 1), fill=(120, 56, 0, 255))          # outline
        d.ellipse((1, 1, S - 2, S - 2), fill=(232, 150, 16, 255))        # rim
        d.ellipse((4, 4, S - 5, S - 5), fill=(196, 104, 8, 255))         # rim groove
        d.ellipse((5, 5, S - 6, S - 6), fill=(255, 206, 48, 255))        # face
        d.pieslice((5, 5, S - 6, S - 6), 200, 290, fill=(255, 236, 140, 255))  # shine
        d.ellipse((8, 8, S - 9, S - 9), fill=(255, 206, 48, 255))
        d.polygon(star(16, 16.6, 9.5, 4.2), fill=(130, 64, 0, 255))      # star shadow / outline
        d.polygon(star(16, 16, 8, 3.4), fill=(255, 250, 220, 255))
        d.polygon(star(16, 16, 4.5, 2), fill=(255, 226, 110, 255))
        d.point([(9, 6), (10, 6), (8, 7)], fill=(255, 255, 255, 255))    # glint
    else:
        d.ellipse((0, 0, S - 1, S - 1), fill=(20, 60, 110, 120))
        d.ellipse((2, 2, S - 3, S - 3), fill=(0, 0, 0, 0))
        d.ellipse((3, 3, S - 4, S - 4), fill=(255, 255, 255, 70))
        d.polygon(star(16, 16, 8, 3.4), fill=(255, 255, 255, 150))
    im.save(f"{out}/{name}.png")

def block(name, used):
    S = 16
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    if used:
        d.rectangle((0, 0, 15, 15), fill=(72, 36, 12, 255))
        d.rectangle((1, 1, 14, 14), fill=(168, 96, 40, 255))
        d.line((1, 1, 14, 1), fill=(208, 140, 80, 255)); d.line((1, 1, 1, 14), fill=(208, 140, 80, 255))
        d.line((2, 14, 14, 14), fill=(120, 60, 20, 255)); d.line((14, 2, 14, 14), fill=(120, 60, 20, 255))
        for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
            d.point((x, y), fill=(72, 36, 12, 255))
    else:
        d.rectangle((0, 0, 15, 15), fill=(96, 40, 0, 255))
        d.rectangle((1, 1, 14, 14), fill=(248, 168, 24, 255))
        d.line((1, 1, 14, 1), fill=(255, 224, 120, 255)); d.line((1, 1, 1, 14), fill=(255, 224, 120, 255))
        d.line((2, 14, 14, 14), fill=(200, 100, 0, 255)); d.line((14, 2, 14, 14), fill=(200, 100, 0, 255))
        for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
            d.point((x, y), fill=(96, 40, 0, 255))
        q = [".XXXX.", "XX..XX", "....XX", "...XX.", "..XX..", "......", "..XX..", "..XX.."]
        for j, row in enumerate(q):
            for i, c in enumerate(row):
                if c == "X":
                    d.point((5 + i + 1, 4 + j + 1), fill=(150, 70, 0, 255))   # shadow
        for j, row in enumerate(q):
            for i, c in enumerate(row):
                if c == "X":
                    d.point((5 + i, 4 + j), fill=(255, 255, 255, 255))
    im.save(f"{out}/{name}.png")

def flag():
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rectangle((3, 1, 4, 15), fill=(60, 60, 70, 255)); d.point((3, 1), fill=(200, 200, 210, 255))
    d.ellipse((2, 0, 5, 3), fill=(255, 216, 64, 255))
    d.polygon([(5, 3), (14, 6), (5, 10)], fill=(140, 0, 16, 255))
    d.polygon([(5, 4), (12, 6), (5, 9)], fill=(232, 32, 40, 255))
    d.rectangle((2, 14, 5, 15), fill=(40, 120, 40, 255))
    im.save(f"{out}/flag.png")

def brick():
    im = Image.new("RGBA", (16, 16), (176, 72, 24, 255))
    d = ImageDraw.Draw(im)
    mortar = (90, 30, 8, 255); hi = (220, 120, 64, 255)
    for y in (0, 8):
        d.line((0, y, 15, y), fill=mortar)
        d.line((0, y + 1, 15, y + 1), fill=hi)
    for x in (0, 8):
        d.line((x, 1, x, 7), fill=mortar)
    for x in (4, 12):
        d.line((x, 9, x, 15), fill=mortar)
    im.save(f"{out}/brick.png")

def hills():
    W, H = 160, 40
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    def hill(cx, w, h, body, line):
        d.ellipse((cx - w, H - h, cx + w, H + h), fill=line)
        d.ellipse((cx - w + 2, H - h + 2, cx + w - 2, H + h), fill=body)
    hill(30, 36, 30, (56, 168, 72, 255), (16, 72, 24, 255))
    hill(120, 44, 38, (72, 192, 88, 255), (16, 72, 24, 255))
    hill(80, 28, 20, (96, 208, 104, 255), (16, 72, 24, 255))
    hill(160, 22, 16, (96, 208, 104, 255), (16, 72, 24, 255))
    hill(0, 22, 16, (96, 208, 104, 255), (16, 72, 24, 255))
    for x, y in ((24, 22), (36, 30), (112, 14), (130, 24), (122, 33), (76, 30), (86, 34)):
        d.rectangle((x, y, x + 1, y + 2), fill=(24, 96, 40, 255))
    d.rectangle((0, H - 4, W, H), fill=(196, 112, 40, 255))
    d.line((0, H - 5, W, H - 5), fill=(40, 120, 40, 255))
    im.save(f"{out}/hills.png")

def cloud():
    im = Image.new("RGBA", (40, 20), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    o = (60, 100, 160, 255); w = (255, 255, 255, 255)
    for box in ((2, 7, 16, 19), (10, 1, 26, 17), (22, 5, 37, 19)):
        d.ellipse(box, fill=o)
    for box in ((3, 8, 15, 18), (11, 2, 25, 16), (23, 6, 36, 18)):
        d.ellipse(box, fill=w)
    d.rectangle((6, 13, 33, 18), fill=w)
    d.point([(16, 8), (17, 8), (22, 8), (23, 8)], fill=o)
    im.save(f"{out}/cloud.png")

coin("starcoin", True); coin("starcoin-empty", False)
block("qblock", False); block("used", True)
flag(); brick(); hills(); cloud()
