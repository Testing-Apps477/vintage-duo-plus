#!/usr/bin/env python3
"""Writes corner.json, warning.json and screen.json. Sizes are in guide.css and the companion pack's style.css; what every
binding holds is in guide.lua and the companion pack's main.lua."""
import json, pathlib

def box(cls, *c, **k): return dict({"type": "box", "class": cls, "children": list(c)}, **k)
def text(cls, t, **k): return dict({"type": "text", "class": cls, "text": t}, **k)
def image(cls, src, **k): return dict({"type": "image", "class": cls, "src": src}, **k)
def button(cls, click, *c, **k): return dict({"type": "button", "class": cls, "onClick": click if isinstance(click, list) else [click], "children": list(c)}, **k)
def lst(cls, items, template, **k): return dict({"type": "list", "class": cls, "items": items, "template": template}, **k)
def call(name, *args): return {"call": name, "args": list(args)}
def set_(**k): return {"set": k}
def stone(cls, st, click, label, **k): return button("b " + cls, click, image("b-st", f"${st}"), box("b-hi"), text("b-t", label), **k)
def panel(cls, fr, *c, **k): return box("panel " + cls, image("fr", fr), box("in", *c), **k)

def at(p, *keys): return {"left": "{%s.l}" % p, "top": "{%s.t}" % p, "width": "{%s.w}" % p, "height": "{%s.h}" % p}
def link(p, **k): return image("link", "asset:ui/link.png", bindStyle={"left": "{%s.linkL}" % p, "top": "{%s.linkT}" % p, "transform": "{%s.linkR}" % p}, **k)
def lines(path): return lst("lines", path, text("ln", "{t}", classIf={"bad": "$bad", "good": "$good", "dim": "$dim"}))
def marks(path): return lst("marks", path, button("mk", call("pin", "{id}", "{ui.pin}"), text("mk-t", "{text}"), bindStyle={"left": "{l}", "top": "{t}"},
    classIf={"lv": "$k_level", "heart": "$k_heart", "gs": "$k_gs", "shop": "$k_shop", "item": "$k_item", "hid": "$k_hid", "done": "$done", "dim": "$dim", "sel": "$sel", "blink": "$blink"}))
def level_marks(path): return lst("over", path, button("dmk", call("dpick", "{i}", "$sel"), image("dmk-i", "$src"), bindStyle={"left": "{l}", "top": "{t}"}, classIf={"got": "$got", "sel": "$sel", "blink": "$blink"}))
def world(p): return [image("wimg", f"${p}.src"), box("scroll-t", text("st-1", "{%s.title}" % p), text("st-2", "{%s.sub}" % p)), marks(f"${p}.marks"), link(p)]
STATES = ("open", "next", "risk", "passed", "lost", "done")
def missable(**k):
    return box("g-row", box("g-rh", text("g-rn", "{name}"), text("three", "3 HEARTS", visibleIf="$three"), text("chip", "{chip}", classIf={s: f"$s_{s}" for s in STATES}), *k.pop("more", [])),
        text("g-rt", "{text}"), text("g-why", "{why}", visibleIf="$hasWhy"), classIf={"dimrow": "$dim"})
def step(cls): return dict(classIf={"done": "$done", "cur": "$cur", "later": "$later", "sel": "$sel"})

def root(name, *c): return dict(box("main", *c), id=name)
def write(name, tree): pathlib.Path(__file__).with_name(name).write_text(json.dumps(tree, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")

# ---- over the game
write("corner.json", root("corner",
    box("g-wait", text("g-n", "Ocarina of Time guide"), text("g-rt", "Start or continue a game."), visibleIf="$waiting"),
    box("live", image("fr", "$c.fr"),
        box("g-in", box("g-h", text("g-t", "{c.title}"), text("g-s", "{c.sub}")),
            box("g-map", image("pic-i", "$c.pic.src", bindStyle=at("c.pic")), marks("$c.pic.marks"), link("c.pic", visibleIf="$c.pic.link"), text("pic-no", "Drawing...", visibleIf="$c.pic.none"), visibleIf="$c.area"),
            box("g-map", box("g-lv", image("pic-i", "$c.d.pic.src", bindStyle=at("c.d.pic")), level_marks("$c.d.marks"), link("c.d.pic", visibleIf="$c.d.pic.link")), visibleIf="$c.level"),
            box("g-map world", *world("c.w"), visibleIf="$c.world"),
            box("g-card", text("g-n", "{c.card.title}"), text("g-w", "{c.card.way}"), lines("$c.card.lines"), visibleIf="$c.map"),
            box("g-card", text("g-w", "{c.q.now}"), text("g-n", "{c.q.name}"), text("g-rt", "{c.q.how}"), text("g-why", "{c.q.need}", visibleIf="$c.q.hasNeed"), box("g-line"),
                lst("g-rows", "$c.q.near", box("g-step", text("step-m", "{mark}"), text("step-t", "{name}"), **step(""))), visibleIf="$c.quest"),
            box("g-card", lst("g-rows", "$c.a.rows", missable()), visibleIf="$c.miss"),
            box("g-f", text("g-ft", "{c.foot}"), text("g-ft", "Page {c.page} of {c.pages}"))),
        visibleIf="$ready")))

write("warning.json", root("warning", box("w-box", box("g-rh", text("g-w", "{warn.title}"), text("chip risk", "AT RISK")), text("g-n", "{warn.name} can be missed"), text("g-rt", "{warn.text}"), visibleIf="$warn.show")))

# ---- a display of its own
now = lambda cls, fr: panel(cls, fr, box("now", text("sub", "{q.now}"), text("now-n", "{q.name}"), text("now-h", "{q.how}"),
    box("now-b", text("now-m", "{q.need}"), stone("sm wide", "st_quest", call("show", "{q.go}"), "SHOW ON MAP", visibleIf="$q.canGo"))))
top = box("s-top", stone("tw", "st_map", set_(b="map"), "MAP", classIf={"on": "$b.map"}), stone("tw", "st_quest", set_(b="quest"), "QUEST", classIf={"on": "$b.quest"}),
    stone("tw", "st_hints", set_(b="miss"), "ACHIEVEMENTS", classIf={"on": "$b.miss"}), box("s-gap"),
    stone("vw", "st_map", set_(mapView="world", dpick=""), "WORLD", classIf={"on": "$viewWorld"}, visibleIf="$b.map"), stone("vw", "st_map", set_(mapView="dungeon", pin=""), "LEVELS", classIf={"on": "$viewDungeon"}, visibleIf="$b.map"),
    stone("va", "st_map", call("level", "-1", "{ui.lv}"), "◄", visibleIf="$viewDungeon"), text("s-lv", "{d.name}", visibleIf="$viewDungeon"), stone("va", "st_map", call("level", "1", "{ui.lv}"), "►", visibleIf="$viewDungeon"),
    box("s-where", text("s-place", "{b.place}"), text("s-time", "{b.time}")))
big = panel("s-map", "$fr1",
    box("s-big", box("s-scale", *world("w")), zoom={"min": 1, "max": 4, "state": "mapZoom"}, visibleIf="$viewWorld"),
    box("s-big", box("s-scale", box("floors", lst("floor-l", "$d.floors", button("floor", [set_(floor="{i}", dpick="")], text("floor-t", "{name}"), box("fdot", visibleIf="$left"), classIf={"on": "$on", "here": "$here"}))),
        box("dmap", image("pic-i", "$d.pic.src", bindStyle=at("d.pic")), level_marks("$d.marks"), link("d.pic", visibleIf="$d.pic.link"), visibleIf="$d.pic")), visibleIf="$viewDungeon"))
picture = panel("s-pic", "$fr2", box("pic", image("pic-i", "$pic.src", bindStyle=at("pic")),
    lst("over", "$pic.rings", box("ring", image("ring-i", "$src", visibleIf="$token"), bindStyle={"left": "{l}", "top": "{t}"}, classIf={"secret": "$secret", "spot": "$spot", "token": "$token"})),
    marks("$pic.marks"), box("target", visibleIf="$pic.target", bindStyle={"left": "{pic.tl}", "top": "{pic.tt}"}), link("pic", visibleIf="$pic.link"), visibleIf="$pic.ready"),
    text("pic-no", "Drawing...", visibleIf="$pic.none"), text("cap", "{pic.cap}"))
card = panel("s-card", "$fr2", box("card", text("h3", "{card.title}"), text("sub", "{card.sub}"), box("card-l", lines("$card.lines")),
    box("card-b", text("way", "{card.way}"), stone("sm", "st_map", call("clear"), "CLEAR"), visibleIf="$card.pinned")))
show = stone("sm map", "st_hints", call("show", "{go}"), "MAP", visibleIf="$hasGo")
write("screen.json", root("screen",
    box("g-wait", text("g-n", "Ocarina of Time guide"), text("g-rt", "Start or continue a game."), visibleIf="$waiting"),
    box("live2", top,
        box("s-tab", big, picture, card, now("s-now", "$fr3"),
            panel("s-miss", "$fr4", box("s-body", box("s-hh", text("h3", "Achievements"), text("sub", "{a.note}")), box("card-l", lst("g-rows", "$a.rows", missable())))), visibleIf="$b.map"),
        box("s-tab", now("s-qnow", "$fr1"), panel("s-steps", "$fr2", box("scroll", lst("steps", "$q.steps", button("step", set_(step="{id}"), text("step-m", "{mark}"), text("step-t", "{name}"), **step(""))))), visibleIf="$b.quest"),
        box("s-tab", panel("s-all", "$fr1", box("scroll", lst("g-rows", "$a.rows", missable(more=[show])))), visibleIf="$b.miss"),
        visibleIf="$ready")))
