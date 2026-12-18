#!/usr/bin/env python3
"""Draws the pack's art into assets/ui: the stone floor of the game's unit screen with its rose haze (stone.png, 2 px a
ap), and the gold arrows of its unit screen (right, left, down). Original art in colours sampled from the game.

    python3 art/ui.py
"""
import os
import random

from PIL import Image, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "assets", "ui")
os.makedirs(OUT, exist_ok=True)


def C(h, a=255):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


# sampled from the unit screen (art/ref/game-personal-data.png): the red-brown stone floor and the rose haze over it
GOLD, GOLD_HI, GOLD_LO, INK = C("#f8d038"), C("#fff8a0"), C("#a87800"), C("#3a2a08")
STONE = [C("#422121"), C("#5a3931"), C("#6b4239"), C("#845242"), C("#8c5a4a"), C("#391c1c"), C("#a56b52")]
HAZE = (246, 222, 214)


def stone(w=496, h=432, seed=8):
    """Diagonal stone tiles with soft mottling and a rose haze that fades out downward, like the floor behind the
    game's unit screen. 2 px a ap."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (w, h), STONE[0])
    px = im.load()
    T = 44
    for y in range(h):
        for x in range(w):
            u, v = (x + y) % T, (x - y) % T
            if u < 2 or v < 2:
                px[x, y] = STONE[5]
            elif u < 4 or v < 4:
                px[x, y] = STONE[3]
            else:
                tile = ((x + y) // T * 7 + (x - y) // T * 3) % 4
                px[x, y] = STONE[[1, 2, 1, 0][tile]]
    for _ in range(3600):
        x, y = rnd.randrange(0, w - 1), rnd.randrange(0, h - 1)
        c = STONE[rnd.choice([2, 3, 4, 0])]
        if px[x, y] not in (STONE[5], STONE[3]):
            px[x, y] = c
    im = im.filter(ImageFilter.GaussianBlur(0.6))
    px = im.load()
    for y in range(h):
        a = max(0.0, 0.5 - y / h * 1.05)        # the haze: half strength at the top, gone below the middle
        for x in range(w):
            r, g, b, _ = px[x, y]
            px[x, y] = (int(r + (HAZE[0] - r) * a), int(g + (HAZE[1] - g) * a), int(b + (HAZE[2] - b) * a), 255)
    im.save(os.path.join(OUT, "stone.png"))


def arrow(name, flip, down=False):
    # 7 x 11 gold chevron with a dark rim, like the "< Items >" arrows
    rows = ["...X...", "..XGX..", ".XGGX..", "XGGHX..", ".XGGX..", "..XGX..", "...X..."]
    rows = ["..X....", ".XGX...", "XGHGX..", "XGGHGX.", "XGGGGGX", "XGGHGX.", "XGHGX..", ".XGX...", "..X...."]
    im = Image.new("RGBA", (7, 9), (0, 0, 0, 0))
    px = im.load()
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch == "X":
                px[x, y] = INK
            elif ch == "G":
                px[x, y] = GOLD
            elif ch == "H":
                px[x, y] = GOLD_HI
    if not flip:
        im = im.transpose(Image.FLIP_LEFT_RIGHT)
    if down:
        im = im.transpose(Image.ROTATE_270)
    im.save(os.path.join(OUT, name))


if __name__ == "__main__":
    stone()
    arrow("arrow-r.png", True)
    arrow("arrow-l.png", False)
    arrow("arrow-d.png", True, down=True)
    print("ok", sorted(os.listdir(OUT)))
