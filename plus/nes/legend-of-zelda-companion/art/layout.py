#!/usr/bin/env python3
"""Writes layout.json for the Zelda companion: MAP (world / dungeon), COMPASS, ITEMS, QUEST, HINTS.
Edit here, not layout.json:   python3 art/layout.py && python3 art/css.py .
"""
import json
import os


def box(cls, ch=(), **kw): return {"type": "box", "class": cls, "children": list(ch), **kw}
def text(cls, t, **kw): return {"type": "text", "class": cls, "text": t, **kw}
def img(cls, src, **kw): return {"type": "image", "class": cls, "src": src, **kw}
def button(cls, on, ch, **kw): return {"type": "button", "class": cls, "onClick": on, "children": list(ch), **kw}
def lst(cls, items, tpl, **kw): return {"type": "list", "class": cls, "items": items, "template": tpl, **kw}
def pos(l, t, w, h): return {"left": l, "top": t, "width": w, "height": h}


TABS = [("map", "MAP"), ("compass", "COMPASS"), ("items", "ITEMS"), ("quest", "QUEST"), ("hints", "HINTS")]


def hotbar():
    # the mini hotbar: tap swaps B between two items, hold picks the two
    return button("hb", [{"call": "hotSwap", "args": ["{hb.s1}", "{hb.s2}"]}], [
        text("hb-now", "{hb.now}", classIf={"empty": "$hb.nowEmpty"}),
        text("hb-next", "{hb.next}", classIf={"empty": "$hb.nextEmpty"}),
    ], onHold=[{"set": {"hbPick": "1"}}])


def hotpicker():
    def row(n):
        return box("hp-row", [text("hp-k", "%s" % ("1ST" if n == 1 else "2ND")),
                              lst("hp-chips", "$hp.row%d" % n, button("hp-chip", [{"set": {"hb%d" % n: "{slot}"}}],
                                                                       [text("hp-ct", "{short}")],
                                                                       classIf={"sel": "$sel", "none": "$none"}))])
    return box("hp", [box("hp-box", [
        text("hp-h", "HOTBAR  ·  PICK TWO ITEMS"),
        row(1), row(2),
        text("hp-note", "Tap the hotbar to swap B between them. Bombs leave an empty space when they run out."),
        button("hp-done", [{"set": {"hbPick": ""}}], [text("hp-done-t", "DONE")]),
    ])], visibleIf="$hp.open")


def topbar():
    return box("topbar", [
        text("tb-where", "{top.where}", visibleIf="$top.noNote"),
        text("tb-note", "{top.note}", visibleIf="$top.hasNote", classIf={"bad": "$top.noteBad"}),
        text("tb-q2", "{top.quest}"),
        box("tb-stats", [
            text("tb-k tb-heart", "LIFE"), text("tb-v", "{top.hearts}"),
            text("tb-k tb-rup", "RUPEES"), text("tb-v", "{top.rupees}"),
            text("tb-k", "KEYS"), text("tb-v", "{top.keys}"),
            text("tb-k", "BOMBS"), text("tb-v", "{top.bombs}"),
        ]),
    ])


def tabbar():
    return box("tabbar", [button("ntab", [{"navigate": pid}], [text("ntab-t", label)], classIf={"on": "$nav_" + pid})
                          for pid, label in TABS] + [hotbar()])


def line_list(cls, items):
    return lst(cls, items, box("ln", [box("ln-dot", []), text("ln-t", "{t}")],
                               classIf={"secret": "$cls_secret", "item": "$cls_item", "ok": "$cls_ok", "dim": "$cls_dim",
                                        "boss": "$cls_boss", "head": "$cls_head"}))


# ---------------------------------------------------------------- MAP
def shot(k, cls="shot", **kw):
    # the screen picked on the map (or Link's), with its secret circled
    kids = [
        img("shot-pic", "$%s.pic" % k, visibleIf="$%s.hasPic" % k),
        lst("smarks", "$%s.picMarks" % k, box("smk", [], bindStyle={"left": "{l}", "top": "{t}"},
                                                classIf={"secret": "$k_secret", "entry": "$k_entry", "item": "$k_item"})),
    ]
    if k == "w":
        kids += [text("shot-t", "{w.picLabel}"),
                 button("shot-x", [{"set": {"mapRoom": ""}}], [text("shot-x-t", "CLEAR")], visibleIf="$w.picked")]
    return box(cls, kids, **kw)


def seg():
    return box("seg", [
        button("segb", [{"set": {"mapView": "world"}}], [text("segb-t", "WORLD")], classIf={"on": "$viewWorld"}),
        button("segb", [{"set": {"mapView": "dungeon"}}], [text("segb-t", "DUNGEON")], classIf={"on": "$viewDungeon"}),
    ])


world = box("world", [
    box("mapframe", [
        box("mapzoom", [
            img("half half-a", "$w.a", visibleIf="$w.hasA"),
            img("half half-b", "$w.b", visibleIf="$w.hasB"),
            lst("marks", "$w.marks", button("mk", [{"call": "pickRoom", "args": ["{room}", "{sel}"]}], [text("mk-t", "{text}")],
                                             bindStyle={"left": "{l}", "top": "{t}"},
                                             classIf={"lv": "$lv", "hid": "$hid", "done": "$done", "sel": "$sel",
                                                      "k-sword": "$k_sword", "k-shop": "$k_shop", "k-heart": "$k_heart",
                                                      "k-money": "$k_money", "k-hint": "$k_hint", "k-it": "$k_it", "k-item": "$k_item", "k-warp": "$k_warp"})),
            box("target", [box("target-in", [])], visibleIf="$w.target", bindStyle={"left": "{w.tgtL}", "top": "{w.tgtT}"},
                classIf={"blink": "$w.blink"}),
            box("link", [], visibleIf="$w.link", bindStyle={"left": "{w.linkL}", "top": "{w.linkT}"}),
        ], zoom={"min": 1, "max": 6, "state": "mapZoom"}),
        text("maploading", "{w.loadText}", visibleIf="$w.loading"),
    ]),
    button("zbtn zbtn-out", {"zoom": "out", "state": "mapZoom"}, [text("zbtn-t", "-")]),
    button("zbtn zbtn-in", {"zoom": "in", "state": "mapZoom"}, [text("zbtn-t", "+")]),
    box("legend", [
        box("lg", [box("lgm lv", [text("lgm-t", "1")]), text("lg-t", "LEVEL")]),
        box("lg", [box("lgm k-sword", [text("lgm-t", "S")]), text("lg-t", "SWORD")]),
        box("lg", [box("lgm k-shop", [text("lgm-t", "$")]), text("lg-t", "SHOP")]),
        box("lg", [box("lgm k-heart", [text("lgm-t", "+")]), text("lg-t", "HEART")]),
        box("lg", [box("lgm hid", [text("lgm-t", "?")]), text("lg-t", "HIDDEN")]),
        box("lg", [box("lgdot", []), text("lg-t", "LINK")]),
    ]),
    shot("w"),
    box("card wcard", [
        box("card-h", [text("card-title", "{w.cardTitle}")]),
        text("card-sub", "{w.cardSub}"),
        box("card-body", [line_list("lines", "$w.cardLines")]),
    ]),
], visibleIf="$viewWorld")

dungeon = box("dungeon", [
    lst("picks", "$d.picks", button("pick", [{"set": {"lvl": "{n}", "dRoom": ""}}], [text("pick-t", "{text}")],
                                    classIf={"sel": "$sel", "done": "$done", "here": "$here"})),
    text("d-title", "{d.title}"),
    box("dframe", [
        box("dmap", [
            lst("drooms", "$d.rooms", button("droom", [{"call": "pickDRoom", "args": ["{id}", "{sel}"]}], [text("droom-t", "{tag}")],
                                             bindStyle={"left": "{l}", "top": "{t}", "width": "{w}", "height": "{h}"},
                                             classIf={"seen": "$seen", "here": "$here", "sel": "$sel", "key": "$key", "stairs": "$stairs"})),
            lst("ddoors", "$d.doors", box("door", [], bindStyle={"left": "{l}", "top": "{t}", "width": "{w}", "height": "{h}"},
                                          classIf={"open": "$k_open", "locked": "$k_locked", "bomb": "$k_bomb",
                                                   "false": "$k_false", "shutter": "$k_shutter"})),
        ], visibleIf="$d.shown", zoom={"min": 1, "max": 3, "state": "dZoom"}),
        box("dhide", [
            text("dhide-t", "{d.hiddenText}"),
            button("showbtn", [{"set": {"dShown": "{d.showSet}"}}], [text("showbtn-t", "SHOW MAP")]),
        ], visibleIf="$d.hidden"),
    ]),
    button("hidebtn", [{"set": {"dShown": "{d.hideSet}"}}], [text("hidebtn-t", "HIDE")], visibleIf="$d.shown"),
    text("d-count", "{d.count}"),
    shot("d", "dshot", visibleIf="$d.hasPic"),
    box("dcard", [text("card-title", "{d.cardTitle}"), box("card-body", [line_list("lines", "$d.cardLines")])], visibleIf="$d.shown",
        classIf={"withpic": "$d.hasPic"}),
    box("dkey", [
        box("dk", [box("dkm open", []), text("dk-t", "OPEN")]), box("dk", [box("dkm locked", []), text("dk-t", "LOCKED")]),
        box("dk", [box("dkm bomb", []), text("dk-t", "BOMB")]), box("dk", [box("dkm shutter", []), text("dk-t", "SHUTTER")]),
        box("dk", [box("dkm false", []), text("dk-t", "FAKE WALL")]),
    ]),
    text("dk-t dk-tags", "k key  m map  c compass  ! item  T triforce  B boss"),
], visibleIf="$viewDungeon")

map_page = box("page", [seg(), world, dungeon])

# ---------------------------------------------------------------- COMPASS
compass_page = box("page", [
    box("bombbox", [
        box("bb-l", [text("bb-k", "BOMBS"), text("bb-v", "{c.bombs}")]),
        box("bb-r", [text("bb-shop", "{c.shopTitle}"), text("bb-where", "{c.shopWhere}")]),
        button("c-map", [{"call": "showRow", "args": ["{c.shopRoom}", "0"]}], [text("c-map-t", "MAP")], visibleIf="$c.hasShop"),
    ], classIf={"low": "$c.bombsLow"}),
    text("sec-h cc-h", "{c.title}"),
    box("ctabs", [
        button("ctab", [{"set": {"cTab": "places"}}], [text("ctab-t", "CAN DO NOW")], classIf={"on": "$c.tabPlaces"}),
        button("ctab", [{"set": {"cTab": "levels"}}], [text("ctab-t", "LEVELS")], classIf={"on": "$c.tabLevels"}),
    ], visibleIf="$c.ow"),
    box("compass", [
        lst("crows", "$c.rows", box("crow", [
            box("c-main", [text("c-name", "{name}"), text("c-note", "{note}")]),
            box("c-where", [text("c-dist", "{dist}"), text("c-dir", "{dir}")]),
            button("c-map", [{"call": "showRow", "args": ["{room}", "{lvl}"]}], [text("c-map-t", "MAP")]),
        ], classIf={"key": "$key", "new": "$new", "beaten": "$beaten"})),
        text("c-none", "{c.noneText}", visibleIf="$c.none"),
    ]),
])

# ---------------------------------------------------------------- ITEMS
items_page = box("page", [
    text("sec-h i-h", "B BUTTON  ·  TAP AN ITEM TO EQUIP IT"),
    lst("slots", "$i.slots", button("slot", [{"call": "equip", "args": ["{slot}"]}], [
        text("slot-k", "{short}"), text("slot-n", "{name}"),
    ], classIf={"on": "$on", "none": "$none"})),
    box("ab", [text("ab-b", "{i.bNow}"), text("ab-a", "{i.aNow}")]),
    text("a-note", "{i.aNote}"),
    text("sec-h g-h", "COLLECTED"),
    lst("gear", "$i.gear", box("gchip", [text("gchip-t", "{name}")], classIf={"has": "$has"})),
    box("stats", [
        box("st", [text("st-k", "HEART CONTAINERS"), text("st-v", "{i.hearts}")]),
        box("st", [text("st-k", "RUPEES"), text("st-v", "{i.rupees}")]),
        box("st", [text("st-k", "KEYS"), text("st-v", "{i.keys}")]),
        box("st", [text("st-k", "BOMBS"), text("st-v", "{i.bombs}")]),
    ]),
    text("sec-h t-h", "TRIFORCE"),
    lst("tri", "$i.tri", box("tri-p", [text("tri-t", "{n}")], classIf={"on": "$on"})),
])

# ---------------------------------------------------------------- QUEST
quest_page = box("page", [
    box("next", [text("next-k", "NEXT UP"), text("next-t", "{q.next}"), text("next-w", "{q.nextWhy}")]),
    text("q-sum", "{q.summary}"),
    box("qscroll", [lst("qrows", "$q.rows", box("qrow-w", [button("qrow", [{"set": {"qOpen": "{flip}"}}], [
        box("qrow-h", [text("q-chip", "{chip}"), text("q-name", "{name}"), text("q-tap", "+", visibleIf="$closed"), text("q-tap", "-", visibleIf="$open")]),
        text("q-why", "{why}", visibleIf="$hasWhy"),
        box("q-more", [
            text("q-how", "{how}"),
            button("q-go", [{"call": "showRoom", "args": ["{room}"]}], [text("q-go-t", "SHOW ON MAP")], visibleIf="$hasRoom"),
        ], visibleIf="$open"),
    ], classIf={"ready": "$ready", "blocked": "$blocked", "done": "$done", "open": "$open"})]))]),
])

# ---------------------------------------------------------------- HINTS
hints_page = box("page", [
    text("h-intro", "Every answer stays hidden until you tap it."),
    box("hscroll", [lst("hrows", "$h.rows", box("hrow-w", [
        text("h-group", "{title}", visibleIf="$head"),
        button("hrow", [{"set": {"hOpen": "{next}"}}], [
            box("hrow-h", [text("h-name", "{name}"), text("h-got", "GOT IT", visibleIf="$got"),
                           text("h-tap", "SHOW", visibleIf="$closed"), text("h-tap", "HIDE", visibleIf="$open")]),
            text("h-text", "{text}", visibleIf="$open"),
            button("q-go", [{"call": "showRoom", "args": ["{room}"]}], [text("q-go-t", "SHOW ON MAP")], visibleIf="$openRoom"),
        ], classIf={"open": "$open", "got": "$got"}, visibleIf="$row"),
    ]))]),
])

waiting = box("page page-waiting", [
    box("wbox", [text("w-1", "THE LEGEND OF ZELDA"), text("w-2", "companion"), text("w-3", "{waitText}"),
                 button("wait-open", [{"set": {"openEarly": "1"}}], [text("wait-open-t", "OPEN")])]),
])

PAGES = [("map", map_page), ("compass", compass_page), ("items", items_page), ("quest", quest_page), ("hints", hints_page)]
root = box("main", [
    box("waiting", [waiting], visibleIf="$waiting"),
    box("ready", [
        topbar(),
        {"type": "pages", "class": "stage", "initial": "map", "pages": [{"name": n, "child": c} for n, c in PAGES]},
        tabbar(),
        hotpicker(),
    ], visibleIf="$ready"),
], id="screen")

if __name__ == "__main__":
    here = os.path.dirname(os.path.abspath(__file__))
    json.dump(root, open(os.path.join(here, "..", "layout.json"), "w"), indent=1)
    print("ok", len(json.dumps(root)))
