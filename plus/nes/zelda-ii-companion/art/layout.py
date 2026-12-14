#!/usr/bin/env python3
"""Writes layout.json for the Zelda II companion: MAP (world / palace), COMPASS, SPELLS, MISSABLE, HINTS.
Edit here, not layout.json:   python3 art/layout.py && python3 art/css.py .
"""
import json
import os


def box(cls, ch=(), **kw): return {"type": "box", "class": cls, "children": list(ch), **kw}
def text(cls, t, **kw): return {"type": "text", "class": cls, "text": t, **kw}
def img(cls, src, **kw): return {"type": "image", "class": cls, "src": src, **kw}
def button(cls, on, ch, **kw): return {"type": "button", "class": cls, "onClick": on, "children": list(ch), **kw}
def lst(cls, items, tpl, **kw): return {"type": "list", "class": cls, "items": items, "template": tpl, **kw}


TABS = [("map", "MAP"), ("compass", "COMPASS"), ("spells", "SPELLS"), ("missable", "MISSABLE"), ("hints", "HINTS")]


def hotbar():
    # the spell hotbar: tap swaps the pause cursor between two spells, hold picks the two
    return button("hb", [{"call": "hotSwap", "args": ["{hb.s1}", "{hb.s2}"]}], [
        text("hb-now", "{hb.now}", classIf={"empty": "$hb.nowEmpty"}),
        text("hb-next", "{hb.next}", classIf={"empty": "$hb.nextEmpty"}),
    ], onHold=[{"set": {"hbPick": "1"}}])


def hotpicker():
    def row(n):
        return box("hp-row", [text("hp-k", "1ST" if n == 1 else "2ND"),
                              lst("hp-chips", "$hp.row%d" % n, button("hp-chip", [{"set": {"hb%d" % n: "{slot}"}}],
                                                                       [text("hp-ct", "{short}")],
                                                                       classIf={"sel": "$sel", "none": "$none"}))])
    return box("hp", [box("hp-box", [
        text("hp-h", "SPELL HOTBAR  ·  PICK TWO SPELLS"),
        row(1), row(2),
        text("hp-note", "Tap the hotbar to put the pause menu's cursor on the other spell, then press START and A to cast it."),
        button("hp-done", [{"set": {"hbPick": ""}}], [text("hp-done-t", "DONE")]),
    ])], visibleIf="$hp.open")


def topbar():
    return box("topbar", [
        text("tb-where", "{top.where}", visibleIf="$top.noNote"),
        text("tb-note", "{top.note}", visibleIf="$top.hasNote", classIf={"bad": "$top.noteBad"}),
        box("tb-stats", [
            text("tb-k", "ATK"), text("tb-v", "{top.atk}"),
            text("tb-k", "MAG"), text("tb-v", "{top.mag}"),
            text("tb-k", "LIF"), text("tb-v", "{top.lif}"),
            lst("bar bar-m", "$top.mbar", box("seg-m", [], classIf={"on": "$on"})),
            lst("bar bar-l", "$top.lbar", box("seg-l", [], classIf={"on": "$on"})),
        ]),
    ])


def tabbar():
    return box("tabbar", [button("ntab", [{"navigate": pid}], [text("ntab-t", label)], classIf={"on": "$nav_" + pid})
                          for pid, label in TABS] + [hotbar()])


def line_list(cls, items):
    return lst(cls, items, box("ln", [box("ln-dot", []), text("ln-t", "{t}")],
                               classIf={"secret": "$cls_secret", "item": "$cls_item", "ok": "$cls_ok", "dim": "$cls_dim",
                                        "boss": "$cls_boss"}))


def seg_view():
    return [
        button("segb segb-w", [{"set": {"mapView": "world"}}], [text("segb-t", "WORLD")], classIf={"on": "$viewWorld"}),
        button("segb segb-p", [{"set": {"mapView": "palace"}}], [text("segb-t", "PALACE")], classIf={"on": "$viewPalace"}),
    ]


# ---------------------------------------------------------------- MAP · WORLD
world = box("world", [
    box("conts", [
        button("cont", [{"set": {"cont": "1", "mapPick": ""}}], [text("cont-t", "WEST")], classIf={"on": "$c1"}),
        button("cont", [{"set": {"cont": "2", "mapPick": ""}}], [text("cont-t", "DEATH MT")], classIf={"on": "$c2"}),
        button("cont", [{"set": {"cont": "3", "mapPick": ""}}], [text("cont-t", "EAST")], classIf={"on": "$c3"}),
    ]),
    button("zbtn zbtn-out", {"zoom": "out", "state": "mapZoom"}, [text("zbtn-t", "-")]),
    button("zbtn zbtn-in", {"zoom": "in", "state": "mapZoom"}, [text("zbtn-t", "+")]),
    box("mapframe", [
        box("mapzoom", [
            img("wpic", "$w.pic", visibleIf="$w.hasPic"),
            lst("marks", "$w.marks", button("mk", [{"call": "pickPlace", "args": ["{key}", "{sel}"]}], [text("mk-t", "{text}")],
                                             bindStyle={"left": "{l}", "top": "{t}"},
                                             classIf={"small": "$small", "hid": "$hid", "done": "$done", "sel": "$sel",
                                                      "k-palace": "$k_palace", "k-town": "$k_town", "k-cave": "$k_cave",
                                                      "k-heart": "$k_heart", "k-magic": "$k_magic", "k-bag": "$k_bag",
                                                      "k-oneup": "$k_oneup", "k-quest": "$k_quest", "k-portal": "$k_portal"})),
            box("target", [], visibleIf="$w.target", bindStyle={"left": "{w.tgtL}", "top": "{w.tgtT}"}, classIf={"blink": "$w.blink"}),
            box("link", [], visibleIf="$w.link", bindStyle={"left": "{w.linkL}", "top": "{w.linkT}"}),
        ], zoom={"min": 1, "max": 6, "state": "mapZoom"}),
        text("maploading", "{w.loadText}", visibleIf="$w.loading"),
    ]),
    box("legend", [
        box("lg", [box("lgm k-palace", [text("lgm-t", "1")]), text("lg-t", "PALACE")]),
        box("lg", [box("lgm k-town", [text("lgm-t", "T")]), text("lg-t", "TOWN")]),
        box("lg", [box("lgm k-cave", [text("lgm-t", "C")]), text("lg-t", "CAVE")]),
        box("lg", [box("lgm k-heart", [text("lgm-t", "+")]), text("lg-t", "HEART")]),
        box("lg", [box("lgm k-magic", [text("lgm-t", "M")]), text("lg-t", "MAGIC")]),
        box("lg", [box("lgm k-bag", [text("lgm-t", "P")]), text("lg-t", "P-BAG")]),
        box("lg", [box("lgm k-oneup", [text("lgm-t", "1")]), text("lg-t", "1-UP")]),
        box("lg", [box("lgm k-quest", [text("lgm-t", "!")]), text("lg-t", "QUEST")]),
        box("lg", [box("lgm hid", [text("lgm-t", "?")]), text("lg-t", "HIDDEN")]),
        box("lg", [box("lgdot", []), text("lg-t", "LINK")]),
    ]),
    box("shot", [
        img("shot-pic", "$w.area", visibleIf="$w.hasArea"),
        box("ring", [], visibleIf="$w.ring", bindStyle={"left": "{w.ringL}", "top": "{w.ringT}"}),
        box("you", [], visibleIf="$w.youOn", bindStyle={"left": "{w.youL}", "top": "{w.youT}"}),
        text("shot-t", "{w.picLabel}"),
        button("shot-x", [{"set": {"mapPick": ""}}], [text("shot-x-t", "CLEAR")], visibleIf="$w.picked"),
    ]),
    box("card wcard", [
        text("card-title", "{w.cardTitle}"),
        text("card-sub", "{w.cardSub}"),
        box("card-body", [line_list("lines", "$w.cardLines")]),
    ]),
], visibleIf="$viewWorld")

# ---------------------------------------------------------------- MAP · PALACE
palace = box("palace", [
    lst("picks", "$d.picks", button("pick", [{"set": {"pal": "{n}", "pRoom": ""}}], [text("pick-t", "{text}")],
                                    classIf={"sel": "$sel", "done": "$done", "here": "$here"})),
    text("d-title", "{d.title}"),
    text("d-count", "{d.count}"),
    box("dframe", [
        box("dmap", [
            lst("dlinks", "$d.links", box("dlink", [], bindStyle={"left": "{l}", "top": "{t}", "width": "{w}", "height": "{h}"},
                                          classIf={"lift": "$k_lift", "door": "$k_door"})),
            lst("drooms", "$d.rooms", button("droom", [{"call": "pickRoom", "args": ["{id}", "{sel}"]}], [text("droom-t", "{tag}")],
                                             bindStyle={"left": "{l}", "top": "{t}", "width": "{w}", "height": "{h}"},
                                             classIf={"here": "$here", "sel": "$sel", "key": "$key", "bag": "$bag", "up": "$up",
                                                      "item": "$item", "boss": "$boss", "need": "$need"})),
        ], zoom={"min": 1, "max": 4, "state": "pZoom"}),
    ]),
    box("dkey", [
        box("dk", [box("dkm key", []), text("dk-t", "K KEY")]),
        box("dk", [box("dkm bag", []), text("dk-t", "P P-BAG")]),
        box("dk", [box("dkm up", []), text("dk-t", "1 1-UP")]),
        box("dk", [box("dkm item", []), text("dk-t", "! ITEM")]),
        box("dk", [box("dkm boss", []), text("dk-t", "B BOSS + STATUE")]),
        box("dk", [box("dkm need", []), text("dk-t", "NEEDS GEAR")]),
        box("dk", [box("dkl", []), text("dk-t", "LIFT")]),
    ]),
    box("strip", [
        text("strip-t", "{d.stripLabel}"),
        box("strip-in", [
            lst("pages", "$d.strip", box("spage", [], bindStyle={"left": "{l}", "width": "{w}"})),
            lst("dots", "$d.dots", box("sdot", [text("sdot-t", "{text}")], bindStyle={"left": "{l}", "top": "{t}"})),
            box("sdot you-in", [], visibleIf="$d.youIn", bindStyle={"left": "{d.youL}", "top": "{d.youT}"}),
        ]),
        text("strip-n", "Screens left to right. Link is the green dot."),
    ]),
    box("card dcard", [text("card-title", "{d.cardTitle}"), box("card-body", [line_list("lines", "$d.cardLines")])]),
], visibleIf="$viewPalace")

map_page = box("page", seg_view() + [world, palace])

# ---------------------------------------------------------------- COMPASS
compass_page = box("page", [
    box("lifebox", [
        box("lb-col", [text("lb-k", "LIVES"), text("lb-v", "{c.lives}")]),
        box("lb-col", [text("lb-k", "EXP"), text("lb-v", "{c.exp}")]),
        box("lb-r", [text("lb-up", "{c.levelUp}"), text("lb-cont", "{c.cont}")]),
    ], classIf={"low": "$c.lastLife"}),
    text("sec-h cc-h", "{c.title}"),
    box("ctabs", [
        button("ctab", [{"set": {"cTab": "places"}}], [text("ctab-t", "CAN DO NOW")], classIf={"on": "$c.tabPlaces"}),
        button("ctab", [{"set": {"cTab": "palaces"}}], [text("ctab-t", "PALACES")], classIf={"on": "$c.tabPalaces"}),
        button("ctab", [{"set": {"cTab": "towns"}}], [text("ctab-t", "TOWNS")], classIf={"on": "$c.tabTowns"}),
    ]),
    box("compass", [
        lst("crows", "$c.rows", box("crow", [
            box("c-main", [text("c-name", "{name}"), text("c-note", "{note}")]),
            text("c-dist", "{dist}"),
            button("c-map", [{"call": "showPlace", "args": ["{pkey}"]}], [text("c-map-t", "MAP")]),
        ], classIf={"key": "$key", "beaten": "$beaten"})),
        text("c-none", "{c.noneText}", visibleIf="$c.none"),
    ]),
])

# ---------------------------------------------------------------- SPELLS
spells_page = box("page", [
    text("sec-h sp-h", "SPELLS  ·  TAP ONE TO PUT THE PAUSE CURSOR ON IT"),
    lst("cards", "$s.cards", button("scard", [{"call": "spell", "args": ["{s}"]}], [
        text("sc-n", "{name}"), text("sc-c", "{cost}"), text("sc-s", "{sub}"),
    ], classIf={"on": "$on", "none": "$none"})),
    text("sec-h it-h", "ITEMS AND SWORD MOVES"),
    lst("chips", "$s.chips", box("chip", [text("chip-t", "{name}")], classIf={"has": "$has"})),
    box("stats", [
        box("st", [text("st-k", "HEART CONTAINERS"), text("st-v", "{s.hearts}")]),
        box("st", [text("st-k", "MAGIC CONTAINERS"), text("st-v", "{s.magics}")]),
        box("st", [text("st-k", "KEYS · LIVES"), text("st-v", "{s.keysLives}")]),
    ]),
    text("sec-h cr-h", "CRYSTALS PLACED"),
    text("lv-t", "{s.levels}"),
    lst("crys", "$s.crystals", box("cry", [text("cry-t", "{n}")], classIf={"on": "$on"})),
])

# ---------------------------------------------------------------- MISSABLE
missable_page = box("page", [
    box("warn", [
        text("warn-k", "STOP  ·  POINT OF NO RETURN"),
        text("warn-t", "{m.warnTitle}"),
        text("warn-s", "{m.warnText}"),
    ], visibleIf="$m.warn"),
    box("calm", [
        text("calm-k", "MISSABLE ACHIEVEMENTS  ·  RETROACHIEVEMENTS SET"),
        text("calm-t", "{m.summary}"),
        text("calm-s", "Tap a row for how to get it."),
    ], visibleIf="$m.calm"),
    box("ascroll", [lst("arows", "$m.rows", box("arow-w", [
        text("a-group", "{title}", visibleIf="$head"),
        button("arow", [{"set": {"aOpen": "{flip}"}}], [
            box("arow-h", [text("a-name", "{title}"), text("a-chip", "{chip}"), text("a-count", "{count}")]),
            text("a-note", "{note}"),
            box("a-more", [
                text("a-what", "{what}"),
                text("a-hint", "{hint}"),
                button("q-go", [{"call": "showRoom", "args": ["{mapP}", "{mapR}"]}], [text("q-go-t", "SHOW ON MAP")], visibleIf="$openMap"),
            ], visibleIf="$open"),
        ], classIf={"open": "$open", "s-open": "$st_open", "s-risk": "$st_risk", "s-lost": "$st_lost",
                    "s-earned": "$st_earned", "s-past": "$st_past", "s-done": "$st_done"}, visibleIf="$row"),
    ]))]),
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
            button("q-go", [{"call": "showPlace", "args": ["{pk}"]}], [text("q-go-t", "SHOW ON MAP")], visibleIf="$openMap"),
            button("q-go", [{"call": "showRoom", "args": ["{pal}", "{room}"]}], [text("q-go-t", "SHOW ON MAP")], visibleIf="$openPal"),
        ], classIf={"open": "$open", "got": "$got"}, visibleIf="$row"),
    ]))]),
])

waiting = box("page page-waiting", [
    box("wbox", [text("w-1", "ZELDA II"), text("w-1b", "THE ADVENTURE OF LINK"), text("w-2", "companion"), text("w-3", "{waitText}"),
                 button("wait-open", [{"set": {"openEarly": "1"}}], [text("wait-open-t", "OPEN")])]),
])

PAGES = [("map", map_page), ("compass", compass_page), ("spells", spells_page), ("missable", missable_page), ("hints", hints_page)]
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
