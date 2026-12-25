#!/usr/bin/env python3
"""Writes layout.json. Sizes and colours are in style.css; what every binding holds is in main.lua."""
import json, pathlib

def box(cls, *c, **k): return dict({"type": "box", "class": cls, "children": list(c)}, **k)
def text(cls, t, **k): return dict({"type": "text", "class": cls, "text": t}, **k)
def image(cls, src, **k): return dict({"type": "image", "class": cls, "src": src}, **k)
def button(cls, click, *c, **k): return dict({"type": "button", "class": cls, "onClick": click if isinstance(click, list) else [click], "children": list(c)}, **k)
def lst(cls, items, template, **k): return dict({"type": "list", "class": cls, "items": items, "template": template}, **k)
def call(name, *args): return {"call": name, "args": list(args)}
def set_(**k): return {"set": k}

def stone(cls, st, click, label, **k):
    """A button cut from the page's stone."""
    return button("b " + cls, click, image("b-st", f"$root.{st}"), box("b-hi"), text("b-t", label), **k)
def panel(cls, fr, *c, **k):
    return box("panel " + cls, image("fr", fr), box("in", *c), **k)

LINK = lambda p: image("link", "asset:ui/link.png", visibleIf=f"${p}.link", bindStyle={"left": "{%s.linkL}" % p, "top": "{%s.linkT}" % p, "transform": "{%s.linkR}" % p})
def lines(path): return lst("lines", path, text("ln", "{t}", classIf={"bad": "$bad", "good": "$good", "dim": "$dim"}))
def legend(items): return box("legend", *[box("lg", sw, text("lg-t", t)) for sw, t in items])
def dot(cls, t=""): return box("dot " + cls, text("dot-t", t))

picture = panel("p-pic", "$fr2",
    box("pic", image("pic-i", "$pic.src", bindStyle={"left": "{pic.l}", "top": "{pic.t}", "width": "{pic.w}", "height": "{pic.h}"}),
        lst("over", "$pic.rings", box("ring", image("ring-i", "$src", visibleIf="$token"), bindStyle={"left": "{l}", "top": "{t}"}, classIf={"secret": "$secret", "spot": "$spot", "token": "$token"})),
        box("target", visibleIf="$pic.target", bindStyle={"left": "{pic.tl}", "top": "{pic.tt}"}), LINK("pic"), visibleIf="$pic.ready"),
    text("pic-no", "Drawing...", visibleIf="$pic.none"), text("cap", "{pic.cap}"))
card = panel("p-card", "$fr3",
    box("card", text("h3", "{card.title}"), text("sub", "{card.sub}"), box("card-l", lines("$card.lines")),
        box("card-b", text("way", "{card.way}"), stone("sm", "st_map", call("clear"), "CLEAR"), visibleIf="$card.pinned")))

seg = box("seg",
    stone("half", "st_map", set_(mapView="world", dpick=""), "WORLD", classIf={"on": "$viewWorld"}),
    stone("half", "st_map", set_(mapView="dungeon", pin=""), "DUNGEON", classIf={"on": "$viewDungeon"}))

world = box("view",
    panel("p-map", "$fr1",
        box("wmap", image("wimg", "$w.src"),
            box("scroll-t", text("st-1", "{w.title}"), text("st-2", "{w.sub}")),
            lst("marks", "$w.marks", button("mk", call("pin", "{id}", "{ui.pin}"), text("mk-t", "{text}"), bindStyle={"left": "{l}", "top": "{t}"},
                classIf={"lv": "$k_level", "heart": "$k_heart", "gs": "$k_gs", "shop": "$k_shop", "item": "$k_item", "hid": "$k_hid", "done": "$done", "dim": "$dim", "sel": "$sel", "blink": "$blink"})),
            image("link", "asset:ui/link.png", bindStyle={"left": "{w.linkL}", "top": "{w.linkT}", "transform": "{w.linkR}"}),
            zoom={"min": 1, "max": 4, "state": "mapZoom"})),
    box("side", seg,
        box("seg", stone("third big", "st_map", {"zoom": "out", "state": "mapZoom"}, "−"), stone("third big", "st_map", {"zoom": "in", "state": "mapZoom"}, "+"),
            stone("third", "st_map", call("clear"), "CLEAR", classIf={"off": "$unpinned"})),
        legend([(dot("lv", "4"), "Level"), (dot("lv done", "4"), "Beaten"), (dot("item", "!"), "Item or chest"), (dot("heart", "+"), "Heart piece"), (dot("gs", "S"), "Gold Skulltula"), (dot("shop", "$"), "Shop"), (dot("hid", "?"), "Hidden")])),
    picture, card, visibleIf="$viewWorld")

dungeon = box("view",
    panel("p-map", "$fr1",
        box("floors", lst("floor-l", "$d.floors", button("floor", [set_(floor="{i}", dpick="")], text("floor-t", "{name}"), box("fdot", visibleIf="$left"), classIf={"on": "$on", "here": "$here"}))),
        box("dmap", image("pic-i", "$d.pic.src", bindStyle={"left": "{d.pic.l}", "top": "{d.pic.t}", "width": "{d.pic.w}", "height": "{d.pic.h}"}),
            lst("over", "$d.marks", button("dmk", call("dpick", "{i}", "$sel"), image("dmk-i", "$src"), bindStyle={"left": "{l}", "top": "{t}"}, classIf={"got": "$got", "sel": "$sel", "blink": "$blink"})),
            image("link", "asset:ui/link.png", visibleIf="$d.pic.link", bindStyle={"left": "{d.pic.linkL}", "top": "{d.pic.linkT}", "transform": "{d.pic.linkR}"}), visibleIf="$d.pic")),
    box("side", seg,
        box("lvrow", stone("ar", "st_map", call("level", "-1", "{ui.lv}"), "◄"), text("lvname", "{d.name}"), stone("ar", "st_map", call("level", "1", "{ui.lv}"), "►")),
        box("ditems", image("di", "$d.map", classIf={"no": "$d.noMap"}), image("di", "$d.compass", classIf={"no": "$d.noCompass"}), image("di", "$d.boss", classIf={"no": "$d.noBoss"}, visibleIf="$d.bossKey"), visibleIf="$d.hasItems"),
        legend([(image("lg-i", "asset:ui/link.png"), "You"), (image("lg-i", "$d.keyIcon"), "Small key"), (image("lg-i", "$d.skIcon"), "Supplies"), (image("lg-i", "$d.gsIcon"), "Gold Skulltula"), (image("lg-i got", "$d.keyIcon"), "Taken (faded)")])),
    picture, card, visibleIf="$viewDungeon")

MAPB = lambda st, cond=None: stone("sm map", st, call("show", "{id}"), "MAP", **({"visibleIf": cond} if cond else {}))
compass = box("page",
    lst("boxes", "$c.boxes", box("sup", box("sup-r", image("sup-i", "$src"), text("sup-v", "{value}")), text("sup-w", "{where}"), classIf={"low": "$low"})),
    box("tabs2", stone("tab2", "st_compass", set_(cTab="now"), "CAN DO NOW", classIf={"on": "$c.now"}), stone("tab2", "st_compass", set_(cTab="levels"), "LEVELS", classIf={"on": "$c.levels"}), text("when", "{c.when}")),
    panel("p-list", "$fr1",
        box("scroll", lst("rows", "$c.rows", box("row", image("row-i", "$src"), box("row-m", text("row-n", "{name}"), text("row-s", "{note}")), box("row-r", text("row-f", "{far}"), text("row-d", "{dir}")), MAPB("st_compass"))),
            text("none", "Nothing to do as things are. Look at LEVELS or change age at the Temple of Time.", visibleIf="$c.none"), visibleIf="$c.now"),
        box("scroll", lst("rows", "$c.lv", box("row", image("row-i", "$src"), box("row-m", text("row-n", "{name}"), text("row-need", "{need}", visibleIf="$hasNeed")),
            text("age", "{age}", classIf={"wrong": "$wrong"}), text("state", "{state}", classIf={"ready": "$ready"}), MAPB("st_compass"), classIf={"dimrow": "$beaten"})), visibleIf="$c.levels")))

put = lambda i, a, t: button("put", call("putOn", str(i), "{ui.slot}"), text("put-t", a), style={"top": t}, classIf={"lit": "$i.canPut"})
items = box("page",
    box("tabs2 top", stone("tab2", "st_items", set_(iTab="items"), "ITEMS", classIf={"on": "$i.items"}), stone("tab2", "st_items", set_(iTab="equip", pick=""), "EQUIPMENT", classIf={"on": "$i.equip"}),
        box("plate", text("plate-t", "{i.name}"), classIf={"pick": "$i.picking"})),
    box("pg", image("pg-i", "$i.src"),
        lst("over", "$i.cells", button("cell", call("item", "{s}", "{ui.pick}", "{ui.slot}"), image("cell-i", "$src"), text("cell-n", "{count}", classIf={"zero": "$zero"}), text("cell-c", "{c}", visibleIf="$onC"),
            bindStyle={"left": "{l}", "top": "{t}"}, classIf={"no": "$no", "sel": "$sel", "onc": "$onC"}), visibleIf="$i.items"),
        put(1, "◄", "100px"), put(2, "▼", "150px"), put(3, "►", "200px"), visibleIf="$i.items"),
    box("pg", image("pg-i", "$i.src"),
        lst("over", "$i.ups", image("up", "$src", bindStyle={"left": "{l}", "top": "{t}"})),
        box("wearing", text("wear-h", "Wearing"), lst("wear-l", "$i.wearing", text("wear-t", "{t}"))),
        lst("over", "$i.gear", button("gear", call("gear", "{id}"), image("gear-i", "$src"), bindStyle={"left": "{l}", "top": "{t}"}, classIf={"sel": "$sel", "can": "$can"})), visibleIf="$i.equip"))

quest = box("page",
    box("tabs2 top", stone("tab3", "st_quest", set_(qTab="obj"), "OBJECTIVES", classIf={"on": "$q.obj"}), stone("tab3", "st_quest", set_(qTab="songs"), "SONGS", classIf={"on": "$q.songs"}),
        stone("tab3", "st_quest", set_(qTab="miss"), "MISSABLES", classIf={"on": "$q.miss"})),
    box("view", panel("p-now", "$fr1", box("now", text("sub", "{q.now}"), text("now-n", "{q.name}"), text("now-h", "{q.how}"), box("now-b", text("now-m", "{q.need}"), stone("sm wide", "st_quest", call("show", "{q.go}"), "SHOW ON MAP", visibleIf="$q.canGo")))),
        panel("p-steps", "$fr2", box("scroll", lst("steps", "$q.steps", button("step", set_(step="{id}"), text("step-m", "{mark}"), text("step-t", "{name}"), classIf={"done": "$done", "cur": "$cur", "later": "$later", "sel": "$sel"})))), visibleIf="$q.obj"),
    box("pg", image("pg-i", "$q.src"), lst("over", "$q.art", image("qart", "$src", bindStyle={"left": "{l}", "top": "{t}", "width": "{w}", "height": "{w}"})),
        text("tok", "{q.tokens}"), box("pieces", text("pieces-t", "Pieces"), text("pieces-t", "{q.pieces}")),
        lst("over", "$q.list", button("song", set_(song="{i}"), text("song-t", "{note}"), bindStyle={"left": "{l}", "top": "{t}"}, classIf=dict({"sel": "$sel"}, **{f"c{i}": f"$c{i}" for i in range(7)}))),
        box("staff", box("staff-h", text("staff-n", "{q.song.name}"), text("staff-w", "{q.song.what}")), lst("notes", "$q.song.notes", box("note", text("note-t", "{t}"), classIf={"a": "$a"}), visibleIf="$q.song.own"), text("staff-g", "{q.song.get}", visibleIf="$q.song.no")),
        visibleIf="$q.songs"),
    panel("p-miss", "$fr3", box("scroll", lst("rows", "$q.rows", box("row", box("row-m", box("mrow", text("row-n", "{name}"), text("three", "3 HEARTS", visibleIf="$three")), text("row-s", "{text}"), text("row-need", "{why}", visibleIf="$hasWhy")),
        text("chip", "{chip}", classIf={k: f"$s_{k}" for k in ("open", "next", "risk", "passed", "lost", "done")}), MAPB("st_quest", "$hasGo"), classIf={"dimrow": "$dim"}))), visibleIf="$q.miss"))
# a missable's MAP button opens its own place
quest = json.loads(json.dumps(quest))
def retarget(n):
    if isinstance(n, dict):
        if n.get("class") == "b sm map": n["onClick"] = [call("show", "{go}")]
        for x in n.values(): retarget(x)
    elif isinstance(n, list):
        for x in n: retarget(x)
retarget(quest)

hints = box("page", panel("p-hints", "$fr1", box("scroll", lst("rows", "$h.rows", box("hwrap",
    text("hhead", "{title}", visibleIf="$head"),
    button("hrow", set_(hint="{next}"), text("hname", "{name}"), text("gotit", "GOT IT", visibleIf="$got"), text("harr", "{arrow}"), visibleIf="$row", classIf={"dimrow": "$got", "open": "$open"}),
    box("hbody", text("htext", "{text}"), stone("sm wide", "st_hints", call("show", "{where}"), "SHOW ON MAP", visibleIf="$canGo"), visibleIf="$open"))))))

NAV = [("map", "MAP"), ("compass", "COMPASS"), ("items", "ITEMS"), ("quest", "QUEST"), ("hints", "HINTS")]
def nav(p, t): return button("tab", [{"navigate": p}, set_(pick="")], image("b-st", f"$st_{p}"), box("tab-hi"), text("tab-t", t), classIf={"on": f"$nav.{p}"})
cbtn = button("c", call("cTap", "{i}", "{ui.altX}"), image("c-i", "$src"), image("c-alt", "$alt", visibleIf="$hasAlt"), text("c-a", "{arrow}"), text("c-n", "{count}", classIf={"zero": "$zero"}))
def c(i):
    b = json.loads(json.dumps(cbtn)); b["onClick"] = [call("cTap", str(i), "{ui.alt%d}" % i)]; b["onHold"] = [call("cHold", str(i))]
    return b
bar = [dict(json.loads(json.dumps(c(i)).replace('"$src"', f'"$hb.b{i}.src"').replace('"$alt"', f'"$hb.b{i}.alt"').replace('"$hasAlt"', f'"$hb.b{i}.hasAlt"').replace('{arrow}', '{hb.b%d.arrow}' % i).replace('{count}', '{hb.b%d.count}' % i).replace('"$zero"', f'"$hb.b{i}.zero"')), classIf={"pick": f"$hb.b{i}.pick"}) for i in (1, 2, 3)]

root = box("main",
    image("bg", "$bg", visibleIf="$ready"), box("bgdark"),
    box("wait", panel("p-wait", "", text("w-1", "Ocarina of Time"), text("w-2", "{waitText}")), visibleIf="$waiting"),
    box("live",
        box("hud",
            box("life", lst("hearts", "$top.hearts", image("hrt", "$src")), box("mag", box("mag-f", bindStyle={"width": "{top.magic}"}), bindStyle={"width": "{top.magicFull}"}, visibleIf="$top.hasMagic")),
            box("cnt", image("cnt-r", "asset:ui/rupee.png"), text("cnt-v", "{top.rupees}", classIf={"full": "$top.rupeeFull"})), box("cnt", image("cnt-i", "$top.countIcon"), text("cnt-v", "{top.count}")),
            box("where", text("place", "{top.place}"), text("time", "{top.sub}"), visibleIf="$top.calm"), text("say", "{top.note}", visibleIf="$top.noting", classIf={"bad": "$top.bad"})),
        {"type": "pages", "class": "stage", "initial": "map", "pages": [{"name": "map", "child": box("page", world, dungeon)}, {"name": "compass", "child": compass}, {"name": "items", "child": items}, {"name": "quest", "child": quest}, {"name": "hints", "child": hints}]},
        box("tabbar", *[nav(p, t) for p, t in NAV], *bar,
            button("c bt", call("boots"), image("c-i", "$hb.boots"), visibleIf="$hb.hasBoots", onHold=[call("hover")]), box("c bt none", visibleIf="$hb.noBoots")),
        box("pop", panel("p-pop", "$warn.fr", box("pop-in", text("pop-t", "{warn.title}"), text("pop-n", "{warn.name}"), text("pop-x", "{warn.text}"),
            box("pop-b", stone("popb", "st_map", call("wear", "{warn.wear}", "{warn.id}"), "{warn.wearText}", visibleIf="$warn.hasWear"), stone("popb", "st_map", call("dismiss", "{warn.id}"), "OK")))), visibleIf="$warn.show"),
        visibleIf="$ready"))

def strip(n):  # "$root.x" is only how stone() writes it: list rows see the pack's own values too
    if isinstance(n, dict): return {k: strip(v) for k, v in n.items()}
    if isinstance(n, list): return [strip(x) for x in n]
    return n.replace("$root.", "$") if isinstance(n, str) else n
root = strip(root)
root["id"] = "screen"
pathlib.Path(__file__).parent.parent.joinpath("layout.json").write_text(json.dumps(root, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
