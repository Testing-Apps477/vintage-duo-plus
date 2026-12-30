#!/usr/bin/env python3
"""Writes corner.json, warning.json and screen.json. Sizes are in style.css; what every binding holds is in main.lua."""
import json, pathlib

def box(cls, *c, **k): return dict({"type": "box", "class": cls, "children": list(c)}, **k)
def button(cls, name, *c, **k): return dict({"type": "button", "class": cls, "onClick": [{"call": name, "args": ["{i}"]}], "children": list(c)}, **k)
def lst(cls, items, template, **k): return dict({"type": "list", "class": cls, "items": items, "template": template}, **k)
def art(p, cls="", **k): return dict({"type": "image", "class": "art " + cls, "src": f"${p}.src", "bindStyle": {"width": "{%s.w}" % p, "height": "{%s.h}" % p}}, **k)
def root(name, *c): return dict(box("main", *c), id=name)
def write(name, tree): pathlib.Path(__file__).with_name(name).write_text(json.dumps(tree, indent=1) + "\n", encoding="utf-8")

wait = box("dialog wait", {"type": "text", "class": "wait-t", "text": "Start or continue a game."}, visibleIf="$waiting")

write("corner.json", root("corner", wait,
    box("dialog", 
        box("page", box("head", art("c.p.title"), art("c.p.count")),
            lst("stars", "$c.p.rows", button("star", "focus", art("star"), art("name"), box("gap"), art("extra", visibleIf="$hasExtra"), classIf={"on": "$on"})),
            box("hint", art("c.p.hint"), art("c.p.warn", visibleIf="$c.p.hasWarn")), visibleIf="$c.isHere"),
        box("page", box("head", art("c.p.head"), art("c.p.total")),
            box("goal", art("c.p.next"), art("c.p.goal")),
            lst("rows", "$c.p.rows", box("row", box("line", art("name"), art("count")), art("where"))), visibleIf="$c.isCastle"),
        box("page", box("head", art("c.p.head"), art("c.p.count")),
            lst("rows", "$c.p.rows", box("row", art("name"), art("hint"))),
            box("miss", box("line", art("c.p.miss.name"), art("c.p.miss.chip")), art("c.p.miss.text")), visibleIf="$c.isSecrets"),
        box("foot", art("c.foot"), art("c.more")),
        visibleIf="$ready")))

write("warning.json", root("warning", box("dialog alarm", art("warn.title"), art("warn.name"), art("warn.text"), visibleIf="$warn.show")))

write("screen.json", root("screen", wait,
    box("live",
        box("dialog top", art("s.total"), box("top-g", art("s.next"), art("s.goal"))),
        box("dialog side", lst("courses", "$s.list", button("course", "pick", art("star"), art("name"), box("gap"), art("n"), classIf={"on": "$on"}))),
        box("dialog big",
            box("head", art("s.title"), art("s.count")),
            box("page", art("s.where"), lst("all", "$s.rows", box("one", art("star"), box("one-t", box("line", art("name"), art("extra")), art("hint")), classIf={"on": "$on"})), visibleIf="$s.isCourse"),
            box("page", lst("cells", "$s.rows", box("cell", art("star"), box("cell-t", art("name"), art("hint")))),
                box("miss", box("line", art("s.miss.name"), art("s.miss.chip")), art("s.miss.text")), visibleIf="$s.isSecrets")),
        visibleIf="$ready")))
