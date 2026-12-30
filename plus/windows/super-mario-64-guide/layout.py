#!/usr/bin/env python3
"""Writes corner.json, warning.json and screen.json. Sizes are in style.css; what every binding holds is in main.lua."""
import json, pathlib

def box(cls, *c, **k): return dict({"type": "box", "class": cls, "children": list(c)}, **k)
def button(cls, name, *c, **k): return dict({"type": "button", "class": cls, "onClick": [{"call": name, "args": ["{i}"]}], "children": list(c)}, **k)
def lst(cls, items, template, **k): return dict({"type": "list", "class": cls, "items": items, "template": template}, **k)
def art(p, cls="", **k): return dict({"type": "image", "class": "art " + cls, "src": f"${p}.src", "bindStyle": {"width": "{%s.w}" % p, "height": "{%s.h}" % p}}, **k)
def root(name, *c): return dict(box("main", *c), id=name)
def write(name, tree): pathlib.Path(__file__).with_name(name).write_text(json.dumps(tree, indent=1) + "\n", encoding="utf-8")

tabs = lambda items: lst("tabs", items, button("tab", "tab", art("name"), classIf={"on": "$on"}))
def world(p):
    return box("map", dict({"type": "image", "class": "ground", "src": "$%s.map.src" % p, "bindStyle": {"left": "{%s.map.l}" % p, "top": "{%s.map.t}" % p, "width": "{%s.map.w}" % p, "height": "{%s.map.h}" % p}}),
        lst("marks", "$%s.map.marks" % p, button("mark", "mark", {"type": "image", "class": "mark-i", "src": "$src"}, {"type": "image", "class": "level", "src": "$level", "visibleIf": "$hasLevel"},
            bindStyle={"left": "{l}", "top": "{t}", "width": "{w}", "height": "{h}"}, classIf={"sel": "$sel"})),
        dict({"type": "image", "class": "me", "src": "$%s.map.arrow" % p, "bindStyle": {"left": "{%s.map.ml}" % p, "top": "{%s.map.mt}" % p, "transform": "{%s.map.turn}" % p}}), visibleIf="$%s.ready" % p)
def left(p): return box("left", box("left", art(p + ".redIcon"), art(p + ".redN"), box("small"), visibleIf="$%s.hasRed" % p), art(p + ".upIcon"), art(p + ".upN"), visibleIf="$%s.ready" % p)
def todo(cls, rows): return lst(cls, rows, box("row", box("line", art("name"), art("chip")), art("text")))

wait = box("dialog wait", {"type": "text", "class": "wait-t", "text": "Start or continue a game."}, visibleIf="$waiting")

write("corner.json", root("corner", wait,
    box("dialog", tabs("$c.tabs"),
        box("page", box("head", art("c.p.title"), art("c.p.count")),
            lst("stars", "$c.p.rows", button("star", "focus", art("star"), art("name"), box("gap"), art("extra", visibleIf="$hasExtra"), classIf={"on": "$on"})),
            box("hint", art("c.p.hint"), art("c.p.warn", visibleIf="$c.p.hasWarn")), visibleIf="$c.isHere"),
        box("page", box("head", art("c.p.head"), art("c.p.total")),
            box("goal", art("c.p.next"), art("c.p.goal")),
            lst("rows", "$c.p.rows", box("row", box("line", art("name"), art("count")), art("where"))), visibleIf="$c.isCastle"),
        box("page", box("head", art("c.p.head"), art("c.p.count")),
            lst("rows", "$c.p.rows", box("row", art("name"), art("hint"))),
            visibleIf="$c.isSecrets"),
        box("page", box("head", art("c.p.title"), left("c.p")), world("c.p"), box("under", art("c.p.text"), art("c.p.more", visibleIf="$c.p.hasMore")), visibleIf="$c.isMap"),
        box("page", box("head", art("c.p.title"), art("c.p.count")), todo("rows", "$c.p.rows"), box("under", art("c.p.none")), visibleIf="$c.isTodo"),
        box("foot", art("c.more"), visibleIf="$c.hasMore"),
        visibleIf="$ready")))

write("warning.json", root("warning", box("dialog alarm", art("warn.title"), art("warn.name"), art("warn.text"), visibleIf="$warn.show")))

write("screen.json", root("screen", wait,
    box("live",
        box("dialog top", art("s.total"), box("top-g", art("s.next"), art("s.goal"))),
        box("dialog side", lst("courses", "$s.list", button("course", "pick", art("star"), art("name"), box("gap"), art("n"), classIf={"on": "$on"}))),
        box("dialog big",
            tabs("$s.tabs"),
            box("head", art("s.title"), art("s.count", visibleIf="$s.count.src"), left("s.p")),
            box("page", art("s.where"), lst("all", "$s.rows", box("one", art("star"), box("one-t", box("line", art("name"), art("extra")), art("hint")), classIf={"on": "$on"})), visibleIf="$s.isCourse"),
            box("page", lst("cells", "$s.rows", box("cell", art("star"), box("cell-t", art("name"), art("hint")))), visibleIf="$s.isSecrets"),
            box("page", world("s.p"), box("under", art("s.p.text"), art("s.p.more", visibleIf="$s.p.hasMore")), visibleIf="$s.isMap"),
            box("page", todo("rows", "$s.rows"), box("under", art("s.none")), visibleIf="$s.isTodo")),
        visibleIf="$ready")))
