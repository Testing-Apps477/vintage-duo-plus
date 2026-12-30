#!/usr/bin/env python3
"""Puts the guide's zip together. Run it again after a change: python3 make.py"""
import json, pathlib, runpy, zipfile

here = pathlib.Path(__file__).resolve().parent
runpy.run_path(str(here / "layout.py"))
manifest = json.loads((here / "manifest.json").read_text())
for old in here.parent.glob(manifest["id"] + "-*.zip"): old.unlink()
with zipfile.ZipFile(here.parent / f"{manifest['id']}-{manifest['version']}.zip", "w", zipfile.ZIP_DEFLATED) as out:
    for name in ("corner.json", "data.lua", "main.lua", "map.lua", "manifest.json", "screen.json", "style.css", "warning.json"):
        info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = 0o644 << 16
        out.writestr(info, (here / name).read_bytes())
