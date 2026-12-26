"""Fills a folder with small discs of several consoles: make_test_discs.py FOLDER. "yes" ones belong in the library. Needs pycdlib."""
import io
import os
import struct
import sys
import zlib

import pycdlib

FOLDER = sys.argv[1]


def iso(system, files, folders=()):
    image = pycdlib.PyCdlib()
    image.new(interchange_level=1, sys_ident=system, vol_ident='TEST')
    for folder in folders:
        image.add_directory(folder)
    for path, data in files.items():
        image.add_fp(io.BytesIO(data), len(data), path + ';1')
    out = io.BytesIO()
    image.write_fp(out)
    return out.getvalue() + bytes(2048 * 150)


def save(name, data):
    with open(os.path.join(FOLDER, name), 'wb') as out:
        out.write(data)


def cue(name, data, mode=2):
    raw = b''
    for n in range(len(data) // 2048):
        at = n + 150  # sectors count from two seconds in
        time = bytes(int(str(v), 16) for v in (at // 4500, at // 75 % 60, at % 75))
        raw += b'\0' + b'\xff' * 10 + b'\0' + time + bytes([mode]) + (bytes([0, 0, 8, 0] * 2) if mode == 2 else b'')
        raw += data[n * 2048:n * 2048 + 2048] + bytes(280 if mode == 2 else 288)
    save(name + '.bin', raw)
    save(name + '.cue', ('FILE "%s.bin" BINARY\n  TRACK 01 MODE%d/2352\n    INDEX 01 00:00:00\n' % (name, mode)).encode())


def cso(name, data):
    count = len(data) // 2048
    at = 24 + 4 * (count + 1)
    index, body = [], b''
    for n in range(count):
        pack = zlib.compressobj(9, zlib.DEFLATED, -15)
        index.append(at + len(body))
        body += pack.compress(data[n * 2048:n * 2048 + 2048]) + pack.flush()
    index.append(at + len(body))
    save(name + '.cso', struct.pack('<4sIQIBBH', b'CISO', 24, len(data), 2048, 1, 0, 0) + struct.pack('<%dI' % len(index), *index) + body)


def ps1(program):
    return iso('PLAYSTATION', {'/SYSTEM.CNF': b'BOOT = cdrom:\\' + program + b';1\r\nTCB = 4\r\n', '/' + program.decode(): b'x' * 99})


os.makedirs(FOLDER, exist_ok=True)
early = iso('PLAYSTATION', {'/PSX.EXE': b'x' * 99})
ps2 = iso('PLAYSTATION', {'/SYSTEM.CNF': b'BOOT2 = cdrom0:\\SLUS_200.62;1\r\nVER = 1.00\r\nVMODE = NTSC\r\n', '/SLUS_200.62': b'x' * 99})
psp = iso('PSP GAME', {'/PSP_GAME/PARAM.SFO': b'x'}, ['/PSP_GAME'])
cue('yes PS1 with a code', ps1(b'SLUS_999.99'))
cue('yes PS1 without a code', ps1(b'MAIN.EXE'))
cue('yes PS1 early', early)
save('yes PS1.iso', ps1(b'SCES_012.34'))
save('yes PS1 set (Disc 1).iso', early)
save('yes PS1 set (Disc 2).iso', early)
save('yes PS1 with its file away.cue', b'FILE "away.bin" BINARY\n')
save('yes PSP.iso', psp)
cso('yes PSP packed', psp)
save('no PS2.iso', ps2)
save('no PS2 set (Disc 1).iso', ps2)
save('no PS2 set (Disc 2).iso', ps2)
save('no PS2 list.m3u', b'no PS2.iso\n')
cue('no PS2 on a CD', ps2)
cso('no PS2 packed', ps2)
save('no GameCube.iso', b'GALE01'.ljust(28, b'\0') + b'\xc2\x33\x9f\x3d' + bytes(2048 * 40))
save('no Wii.iso', b'RSBE01'.ljust(24, b'\0') + b'\x5d\x1c\x9e\xa3' + bytes(2048 * 40))
cue('no Saturn', iso('SEGA SEGASATURN', {'/0.BIN': b'x' * 99}), 1)
save('no console.bin', bytes(range(256)) * 2048)
