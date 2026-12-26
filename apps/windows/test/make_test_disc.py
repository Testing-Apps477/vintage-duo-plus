"""Makes a disc image that starts one program: make_test_disc.py psx|psp PROGRAM OUTPUT (.cue or .iso). Needs pycdlib."""
import io
import os
import struct
import sys

import pycdlib


def iso(system, files, folders):
    image = pycdlib.PyCdlib()
    image.new(interchange_level=1, sys_ident=system, vol_ident='TEST')
    for folder in folders:
        image.add_directory(folder)
    for path, data in files.items():
        image.add_fp(io.BytesIO(data), len(data), path + ';1')
    out = io.BytesIO()
    image.write_fp(out)
    return out.getvalue()


def psx(program, output):
    program += bytes(-len(program) % 2048)
    start = b'BOOT = cdrom:\\SLUS_999.99;1\r\nTCB = 4\r\nEVENT = 10\r\nSTACK = 801FFF00\r\n'
    data = iso('PLAYSTATION', {'/SYSTEM.CNF': start, '/SLUS_999.99': program}, []) + bytes(2048 * 150)
    name = os.path.splitext(output)[0] + '.bin'
    with open(name, 'wb') as out:
        for n in range(len(data) // 2048):
            at = n + 150  # sectors count from two seconds in
            minute, second, frame = (int(str(v), 16) for v in (at // 4500, at // 75 % 60, at % 75))
            out.write(b'\0' + b'\xff' * 10 + b'\0' + bytes([minute, second, frame, 2]) + bytes([0, 0, 8, 0] * 2)
                      + data[n * 2048:n * 2048 + 2048] + bytes(280))
    with open(output, 'w') as out:
        out.write('FILE "%s" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n' % os.path.basename(name))


def psp(program, output):
    index = keys = values = b''
    entries = [('CATEGORY', 'UG'), ('DISC_ID', 'ULUS99999'), ('TITLE', 'Test')]
    for key, value in entries:
        value = value.encode() + b'\0'
        room = (len(value) + 3) // 4 * 4
        index += struct.pack('<HHIII', len(keys), 0x204, len(value), room, len(values))
        keys += key.encode() + b'\0'
        values += value.ljust(room, b'\0')
    keys += bytes(-len(keys) % 4)
    start = 20 + len(index)
    header = struct.pack('<4sIIII', b'\0PSF', 0x101, start, start + len(keys), len(entries))
    data = iso('PSP GAME', {
        '/PSP_GAME/PARAM.SFO': header + index + keys + values,
        '/PSP_GAME/SYSDIR/EBOOT.BIN': program,
        '/UMD_DATA.BIN': b'ULUS-99999|0000000000000000|0001',
    }, ['/PSP_GAME', '/PSP_GAME/SYSDIR'])
    with open(output, 'wb') as out:
        out.write(data)


kind, source, target = sys.argv[1:]
with open(source, 'rb') as file:
    {'psx': psx, 'psp': psp}[kind](file.read(), target)
