#!/usr/bin/env python3
"""Puts the guide's zip together: this folder's files on top of the companion pack's (../../n64/ocarina-of-time-companion),
whose script, texts and places it uses as they are. Run it again after changing either: python3 make.py"""
import json, pathlib, runpy, zipfile

here = pathlib.Path(__file__).resolve().parent
pack = here.parent.parent / "n64" / "ocarina-of-time-companion"
runpy.run_path(str(here / "layout.py"))
manifest = json.loads((here / "manifest.json").read_text())
files = {name: (here / name).read_bytes() for name in ("manifest.json", "corner.json", "warning.json", "screen.json", "guide.css")}
files["main.lua"] = (pack / "main.lua").read_bytes() + (here / "guide.lua").read_bytes()
for name in ("data.lua", "text.lua", "style.css", "assets/ui/link.png", "assets/fonts/OFL.txt", "assets/fonts/Overlock-Black.ttf", "assets/fonts/Overlock-Bold.ttf"):
    files[name] = (pack / name).read_bytes()
for old in here.parent.glob(manifest["id"] + "-*.zip"): old.unlink()
with zipfile.ZipFile(here.parent / f"{manifest['id']}-{manifest['version']}.zip", "w", zipfile.ZIP_DEFLATED) as out:
    for name, data in sorted(files.items()):
        info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = 0o644 << 16
        out.writestr(info, data)
