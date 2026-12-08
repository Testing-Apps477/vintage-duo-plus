#!/usr/bin/env python3
"""Writes a tiny stand-in for a Fire Emblem (USA, AE7E) cartridge for gba_packs_harness.c: only the ROM tables the
Blazing Blade companion reads (text, characters, classes with movement costs, items, chapters), at the USA addresses,
with made-up content. No game data: the names and numbers are the test's own.

    python3 fe7_fake_rom.py OUT.gba
"""
import struct
import sys

BASE = 0x08000000
HBASE, HROOTP, TEXT = 0x08B7D71C, 0x08B808A8, 0x08B808AC
CHARS, ITEMS, CHAPTERS = 0x08BDCE18, 0x08BE222C, 0x08C9A200
FREE = 0x08D00000            # strings, classes, cost tables, support data
SIZE = 0x00E00000

rom = bytearray(SIZE)


def put(addr, data):
    rom[addr - BASE:addr - BASE + len(data)] = data


def u8(addr, v): put(addr, struct.pack("<B", v & 0xFF))
def u16(addr, v): put(addr, struct.pack("<H", v & 0xFFFF))
def u32(addr, v): put(addr, struct.pack("<I", v & 0xFFFFFFFF))


put(0x080000AC, b"AE7E")

# Huffman tree: a full tree of depth 8 whose leaf c is the character c, read least significant bit first, so a
# string's bytes are its own code (0 ends it). Leaves are nodes 0-255; internal node (depth d, prefix p) is 256+2^d-1+p.
def internal(d, p): return 256 + (1 << d) - 1 + p


for c in range(256):
    u32(HBASE + c * 4, 0x80000000 | c)
for d in range(8):
    for p in range(1 << d):
        if d == 7:
            left, right = p, p | 0x80
        else:
            left, right = internal(d + 1, p), internal(d + 1, p | (1 << d))
        a = HBASE + internal(d, p) * 4
        u16(a, left)
        u16(a + 2, right)
u32(HROOTP, HBASE + internal(0, 0) * 4)

free = [FREE]


def alloc(n, align=4):
    a = (free[0] + align - 1) & ~(align - 1)
    free[0] = a + n
    return a


texts = {}


def text(s):
    """A text id for [s] (ids from 1)."""
    if s in texts:
        return texts[s]
    tid = len(texts) + 1
    a = alloc(len(s) + 1, 1)
    put(a, s.encode("latin-1") + b"\0")
    u32(TEXT + tid * 4, a)
    texts[s] = tid
    return tid


# Movement costs: 65 terrain ids. 1 plains, 2 road, 0x1A wall (impassable), 0x0C forest (2).
def costs(forest=2):
    t = bytearray([1] * 65)
    t[0x1A] = 255
    t[0x1B] = 255
    t[0x0C] = forest
    a = alloc(65, 1)
    put(a, bytes(t))
    return a


def klass(name, move, con=5, abilities=0):
    a = alloc(0x54)
    u16(a, text(name))
    u8(a + 0x11, con)
    u8(a + 0x12, move)
    put(a + 0x13, bytes([60, 20, 20, 20, 20, 20]))
    u32(a + 0x28, abilities)
    c = costs()
    for off in (0x38, 0x3C, 0x40):
        u32(a + off, c)
    return a


CLASSES = {
    "Lord": klass("Lord", 5),
    "Blade Lord": klass("Blade Lord", 5),
    "Knight": klass("Knight", 4, con=11),
    "Brigand": klass("Brigand", 5, con=10),
    "Archer": klass("Archer", 5),
}

# Characters: id -> (name, affinity, supports [(partner id, start, growth)])
CHARS_DATA = {
    1: ("Eliwood", 1, [(2, 0, 3), (3, 0, 2)]),
    2: ("Lyn", 3, [(1, 0, 3)]),
    3: ("Kent", 4, [(1, 0, 2)]),
    0x40: ("Batta", 0, []),
    0x41: ("Groznyi", 0, []),
}
for cid, (name, aff, sups) in CHARS_DATA.items():
    a = CHARS + cid * 0x34
    u16(a, text(name))
    u8(a + 4, cid)
    u16(a + 6, 0)              # no portrait: the pack shows none
    u8(a + 9, aff)
    if sups:
        s = alloc(0x18)
        for i, (p, start, growth) in enumerate(sups):
            u8(s + i, p)
            u8(s + 7 + i, start)
            u8(s + 14 + i, growth)
        u8(s + 0x15, len(sups))
        u32(a + 0x2C, s)


def char_ptr(cid): return CHARS + cid * 0x34


# Items: id -> (name, type, attr, uses, mt, hit, wt, crit, range byte, rank)
ITEMS_DATA = {
    0x01: ("Iron Sword", 0, 0x1, 46, 5, 90, 5, 0, 0x11, 1),
    0x02: ("Rapier", 0, 0x1, 40, 7, 95, 5, 10, 0x11, 1),
    0x1F: ("Iron Axe", 2, 0x1, 45, 8, 75, 10, 0, 0x11, 1),
    0x2D: ("Iron Bow", 3, 0x1, 45, 6, 85, 5, 0, 0x22, 1),
    0x14: ("Javelin", 1, 0x1, 20, 6, 65, 11, 0, 0x12, 1),
    0x6C: ("Vulnerary", 9, 0x0, 3, 0, 0, 0, 0, 0x00, 0),
    0x4B: ("Heal", 4, 0x4, 30, 0, 0, 0, 0, 0x11, 1),
    0x79: ("Door Key", 9, 0x0, 1, 0, 0, 0, 0, 0x00, 0),
}
for iid, (name, typ, attr, uses, mt, hit, wt, crit, rng, rank) in ITEMS_DATA.items():
    a = ITEMS + iid * 0x24
    u16(a, text(name))
    u8(a + 6, iid)
    u8(a + 7, typ)
    u32(a + 8, attr)
    u8(a + 0x14, uses)
    u8(a + 0x15, mt)
    u8(a + 0x16, hit)
    u8(a + 0x17, wt)
    u8(a + 0x18, crit)
    u8(a + 0x19, rng)
    u8(a + 0x1C, rank)

# Chapter 0 (both modes' titles) and its goal.
u16(CHAPTERS + 0x70, text("Ch. 19: Test Gate"))
u16(CHAPTERS + 0x72, text("Ch. 19: Test Gate"))
u16(CHAPTERS + 0x98 + 0x70, text("Chapter 19: Dragon's Gate"))      # chapter 1: one the guide hints know
u16(CHAPTERS + 0x98 + 0x72, text("Chapter 20: Dragon's Gate"))
u16(CHAPTERS + 0x8C, text("Seize the throne"))

# The pointers the main.lua harness pokes into RAM need to know where classes and characters are.
with open(sys.argv[1], "wb") as f:
    f.write(rom)
with open(sys.argv[1] + ".h", "w") as f:
    f.write("/* written by fe7_fake_rom.py */\n")
    for name, a in CLASSES.items():
        f.write("#define FE7_CLASS_%s 0x%08Xu\n" % (name.upper().replace(" ", "_"), a))
    for cid in CHARS_DATA:
        f.write("#define FE7_CHAR_%s 0x%08Xu\n" % (CHARS_DATA[cid][0].upper(), char_ptr(cid)))
print("ok", sys.argv[1])
