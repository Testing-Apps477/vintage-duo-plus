#!/usr/bin/env python3
"""Draws the pack's icons (original art, in the game's coin colours) into assets/ui/. Run: python3 art/ui.py"""
import os
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "assets", "ui")
FONT = os.path.join(HERE, "..", "assets", "fonts", "LilitaOne-Regular.ttf")
S = 4  # supersample


def canvas(w, h):
    return Image.new("RGBA", (w * S, h * S), (0, 0, 0, 0))


def save(img, name, w, h):
    img.resize((w, h), Image.LANCZOS).save(os.path.join(OUT, name + ".png"))


def radial(d, box, stops):
    """Concentric fills from the outside in, light spot up-left, like the game's shiny coins."""
    x0, y0, x1, y1 = box
    n = 24
    for i in range(n):
        t = i / (n - 1)
        # colour along stops
        for (a, ca), (b, cb) in zip(stops, stops[1:]):
            if a <= t <= b:
                u = (t - a) / (b - a)
                col = tuple(int(ca[k] + (cb[k] - ca[k]) * u) for k in range(3))
                break
        inset = (x1 - x0) / 2 * t * 0.9
        ox, oy = -(x1 - x0) * 0.12 * t, -(y1 - y0) * 0.12 * t
        d.ellipse((x0 + inset + ox, y0 + inset + oy, x1 - inset + ox, y1 - inset + oy), fill=col)


def label(d, cx, cy, text, size, col, shadow=None):
    f = ImageFont.truetype(FONT, size * S)
    if shadow:
        d.text((cx + S, cy + S), text, font=f, fill=shadow, anchor="mm")
    d.text((cx, cy), text, font=f, fill=col, anchor="mm")


def coin(name, text, on, size=48, tsize=16):
    img = canvas(size, size); d = ImageDraw.Draw(img)
    s = size * S
    if on:
        d.ellipse((0, 0, s - 1, s - 1), fill=(110, 64, 8))
        radial(d, (2 * S, 2 * S, s - 2 * S, s - 2 * S), [(0, (176, 116, 18)), (0.5, (240, 194, 58)), (1, (255, 246, 200))])
        d.ellipse((6 * S, 6 * S, s - 6 * S, s - 6 * S), outline=(150, 96, 12), width=2 * S)
        label(d, s / 2, s / 2 + S, text, tsize, (92, 50, 4))
    else:
        d.ellipse((0, 0, s - 1, s - 1), fill=(74, 60, 78))
        d.ellipse((3 * S, 3 * S, s - 3 * S, s - 3 * S), fill=(44, 34, 48))
        label(d, s / 2, s / 2 + S, text, tsize, (86, 74, 90))
    save(img, name, size, size)


def balloon():
    w, h = 44, 52
    img = canvas(w, h); d = ImageDraw.Draw(img)
    d.line(((w / 2) * S, 38 * S, (w / 2 - 3) * S, 51 * S), fill=(240, 230, 220), width=2 * S)
    d.polygon([((w / 2 - 4) * S, 40 * S), ((w / 2 + 4) * S, 40 * S), (w / 2 * S, 35 * S)], fill=(140, 14, 16))
    d.ellipse((2 * S, 0, (w - 2) * S, 40 * S), fill=(138, 14, 16))
    radial(d, (4 * S, 2 * S, (w - 4) * S, 38 * S), [(0, (170, 20, 24)), (0.6, (226, 38, 42)), (1, (255, 170, 170))])
    save(img, "balloon", w, h)


def banana():
    size = 48
    img = canvas(size, size); d = ImageDraw.Draw(img)
    s = size * S
    d.ellipse((0, 0, s - 1, s - 1), fill=(110, 70, 8))
    radial(d, (2 * S, 2 * S, s - 2 * S, s - 2 * S), [(0, (180, 122, 18)), (0.5, (242, 194, 48)), (1, (255, 243, 168))])
    # a banana across the coin: a crescent cut from two circles, outlined
    def crescent(grow, col):
        layer = Image.new("L", img.size, 0); m = ImageDraw.Draw(layer)
        m.ellipse(((9 - grow) * S, (9 - grow) * S, (37 + grow) * S, (37 + grow) * S), fill=255)
        m.ellipse(((15 + grow) * S, (3 + grow) * S, (43 - grow) * S, (31 - grow) * S), fill=0)
        img.paste(Image.new("RGBA", img.size, col), (0, 0), layer)
    crescent(1.5, (110, 62, 6, 255))
    crescent(0, (255, 228, 92, 255))
    save(img, "banana", size, size)


def trophy(name="trophy", size=40):
    img = canvas(size, size); d = ImageDraw.Draw(img)
    k = size * S / 16
    gold, dark = (255, 210, 58), (58, 20, 6)
    d.arc((1 * k, 2 * k, 6 * k, 8 * k), 90, 270, fill=gold, width=int(1.2 * k))
    d.arc((10 * k, 2 * k, 15 * k, 8 * k), 270, 90, fill=gold, width=int(1.2 * k))
    d.pieslice((3.5 * k, -3 * k, 12.5 * k, 9.5 * k), 0, 180, fill=gold, outline=dark, width=int(.5 * k))
    d.rectangle((3.5 * k, 2 * k, 12.5 * k, 3.25 * k), fill=gold)
    d.rectangle((7 * k, 9 * k, 9 * k, 12 * k), fill=(232, 180, 58))
    d.rectangle((4.5 * k, 12 * k, 11.5 * k, 14.5 * k), fill=(232, 180, 58), outline=dark, width=int(.4 * k))
    save(img, name, size, size)


def tab_world(size=48):
    img = canvas(size, size); d = ImageDraw.Draw(img); k = size * S / 16
    d.polygon([(1.5 * k, 13 * k), (6 * k, 4 * k), (9 * k, 9 * k), (11 * k, 6 * k), (14.5 * k, 13 * k)],
              fill=(127, 191, 90), outline=(255, 210, 58), width=int(.6 * k))
    d.line((11 * k, 6 * k, 11 * k, 1.5 * k), fill=(240, 230, 220), width=int(.5 * k))
    d.polygon([(11 * k, 1.5 * k), (14 * k, 2.5 * k), (11 * k, 3.5 * k)], fill=(255, 90, 74))
    save(img, "tab-world", size, size)


def tab_guide(size=48):
    img = canvas(size, size); d = ImageDraw.Draw(img); k = size * S / 16
    barrel(d, 2.5 * k, 1.5 * k, 13.5 * k, 14.5 * k, k)
    label(d, 8 * k, 8.3 * k, "DK", int(size * 0.24), (255, 224, 138), shadow=(58, 20, 6))
    save(img, "tab-guide", size, size)


def barrel(d, x0, y0, x1, y1, k):
    d.rounded_rectangle((x0, y0, x1, y1), radius=int(3 * k), fill=(181, 112, 46), outline=(255, 210, 58), width=int(.5 * k))
    d.rounded_rectangle((x0 + 2 * k, y0 + .3 * k, x1 - 2 * k, y1 - .3 * k), radius=int(2 * k), fill=(201, 130, 56))
    for yy in (y0 + 3 * k, y1 - 3 * k):
        d.line((x0 + .5 * k, yy, x1 - .5 * k, yy), fill=(58, 30, 10), width=int(.8 * k))


def tab_island(size=48):
    img = canvas(size, size); d = ImageDraw.Draw(img); k = size * S / 16
    d.ellipse((1 * k, 8 * k, 15 * k, 14 * k), fill=(106, 160, 74), outline=(255, 210, 58), width=int(.5 * k))
    d.polygon([(5 * k, 10.5 * k), (8 * k, 2.5 * k), (11 * k, 10.5 * k)], fill=(138, 106, 74))
    d.line((8 * k, 2.5 * k, 13 * k, 4.5 * k), fill=(255, 90, 74), width=int(1.2 * k))
    save(img, "tab-island", size, size)


def guide_barrel(size_w=40, size_h=36):
    img = canvas(size_w, size_h); d = ImageDraw.Draw(img); k = S
    barrel(d, 1 * k, 1 * k, (size_w - 1) * k, (size_h - 1) * k, k * 2.2)
    save(img, "barrel", size_w, size_h)


os.makedirs(OUT, exist_ok=True)
coin("krem", "K", True, 40, 16); coin("krem-off", "K", False, 40, 16)
coin("dk", "DK", True, 48, 16); coin("dk-off", "DK", False, 48, 16)
balloon(); banana(); trophy(); trophy("tab-missable", 48)
tab_world(); tab_guide(); tab_island(); guide_barrel()
