#!/usr/bin/env python3
"""Writes layout.json for the A Link to the Past companion: MAP (worlds / dungeon), COMPASS, ITEMS, QUEST, HINTS.
Edit here, not layout.json:   python3 art/layout.py
"""
import json
import os


def box(cls, ch=(), **kw): return {"type": "box", "class": cls, "children": list(ch), **kw}
def text(cls, t, **kw): return {"type": "text", "class": cls, "text": t, **kw}
def img(cls, src, **kw): return {"type": "image", "class": cls, "src": src, **kw}
def button(cls, on, ch, **kw): return {"type": "button", "class": cls, "onClick": on, "children": list(ch), **kw}
def lst(cls, items, tpl, **kw): return {"type": "list", "class": cls, "items": items, "template": tpl, **kw}
def win(cls, title, ch, **kw):
    # the game's menu window: black, a coloured frame, its title cut into the top edge
    kids = list(ch)
    if title:
        kids.append(text("wtitle", title))
    return box("win " + cls, kids, **kw)


TABS = [("map", "MAP"), ("compass", "COMPASS"), ("items", "ITEMS"), ("quest", "QUEST"), ("hints", "HINTS")]


# ---------------------------------------------------------------- top bar: the place, then the game's HUD
def topbar():
    return box("topbar", [
        box("tb-left", [
            text("tb-place", "{top.place}"),
            text("tb-spot", "{top.spot}"),
        ], visibleIf="$top.noNote"),
        text("tb-note", "{top.note}", visibleIf="$top.hasNote", classIf={"bad": "$top.noteBad"}),
        box("mjar", [box("mfill", [], bindStyle={"height": "{top.magic}"})]),
        box("cnt", [img("cnt-ic", "asset:icons/rupee.png"), text("cnt-v", "{top.rupees}")]),
        box("cnt", [img("cnt-ic", "asset:icons/bomb.png"), text("cnt-v", "{top.bombs}", classIf={"low": "$top.bombsLow"})]),
        box("cnt", [img("cnt-ic", "asset:icons/arrow.png"), text("cnt-v", "{top.arrows}", classIf={"low": "$top.arrowsLow"})]),
        box("cnt", [img("cnt-ic", "asset:icons/key.png"), text("cnt-v", "{top.keys}")], visibleIf="$top.hasKeys"),
        box("life", [text("life-t", "- LIFE -"), lst("hearts", "$top.hearts", img("hrt", "$src"))]),
    ])


# ---------------------------------------------------------------- tab bar with the Y hotbar
def hotbar():
    return button("hb", [{"call": "hotSwap", "args": ["{hb.s1}", "{hb.s2}"]}], [
        text("hb-y", "Y"),
        img("hb-ic", "$hb.src"),
        box("hb-txt", [text("hb-now", "{hb.now}", classIf={"empty": "$hb.nowEmpty"}), text("hb-next", "{hb.next}")]),
    ], onHold=[{"set": {"hbPick": "1"}}])


def tabbar():
    return box("tabbar", [button("tab", [{"navigate": pid}], [text("tab-t", label)], classIf={"on": "$nav_" + pid})
                          for pid, label in TABS] + [hotbar()])


def hotpicker():
    def row(n):
        return box("hp-row", [text("hp-k", "1ST" if n == 1 else "2ND"),
                              lst("hp-cells", "$hp.row%d" % n, button("hp-cell", [{"set": {"hb%d" % n: "{id}"}}],
                                                                       [img("hp-ic", "$src")],
                                                                       classIf={"sel": "$sel", "none": "$none"}))])
    return box("shade", [win("g hp-win", "HOTBAR", [
        text("hp-h", "Pick the two Y items the hotbar swaps between."),
        row(1), row(2),
        button("btn hp-done", [{"set": {"hbPick": ""}}], [text("btn-t", "DONE")]),
    ])], visibleIf="$hp.open")


def warnpop():
    return box("shade", [win("rd pop", "", [
        text("pop-h", "{warn.title}"),
        text("pop-t", "{warn.text}"),
        box("pop-row", [
            button("btn", [{"set": {"qTab": "miss"}}, {"navigate": "quest"}, {"call": "dismiss", "args": ["{warn.id}"]}],
                   [text("btn-t", "ACHIEVEMENTS")]),
            button("btn on", [{"call": "dismiss", "args": ["{warn.id}"]}], [text("btn-t", "OK")]),
        ]),
    ])], visibleIf="$warn.show")


def lines(items):
    return lst("lines", items, box("ln", [box("ln-dot", []), text("ln-t", "{t}")], classIf={"hid": "$hid", "dim": "$dim"}))


# ---------------------------------------------------------------- MAP
def seg():
    return box("seg", [
        button("btn", [{"set": {"mapView": "world"}}], [text("btn-t", "WORLD")], classIf={"on": "$viewWorld"}),
        button("btn", [{"set": {"mapView": "dungeon"}}], [text("btn-t", "DUNGEON")], classIf={"on": "$viewDungeon"}),
    ])


def worldmap(k, w, label, left):
    marks = lst("marks", "$%s.marks" % k, button("mk", [{"call": "pin", "args": ["{id}", "{ui.pin}"]}], [text("mk-t", "{text}")],
                                                bindStyle={"left": "{l}", "top": "{t}"},
                                                classIf={"dun": "$k_dun", "item": "$k_item", "heart": "$k_heart", "shop": "$k_shop",
                                                         "hid": "$k_hid", "done": "$done", "sel": "$sel", "wide": "$wide",
                                                         "blink": "$blink"}))
    return box("wbox wbox-" + w, [
        text("wlabel", label, classIf={"here": "$%s.here" % k}),
        box("wframe", [
            box("wzoom", [
                img("wimg", "asset:ui/world-%s.png" % w),
                marks,
                box("linkdot", [], visibleIf="$%s.link" % k, bindStyle={"left": "{%s.linkL}" % k, "top": "{%s.linkT}" % k}),
            ], zoom={"min": 1, "max": 4, "state": "mapZoom" + w}, visibleIf="$%s.open" % k),
            box("veil", [text("veil-h", "NOT REACHED YET"), text("veil-t", "Its map and places show once you get there")],
                visibleIf="$%s.veil" % k),
        ], classIf={"here": "$%s.here" % k}),
    ], style={"left": "%dpx" % left})


legend = win("flat legend", "", [
    box("lg", [box("mk dun lgm", [text("mk-t", "3")]), text("lg-t", "DUNGEON")]),
    box("lg", [box("mk item lgm", [text("mk-t", "!")]), text("lg-t", "ITEM")]),
    box("lg", [box("mk heart lgm", [text("mk-t", "+")]), text("lg-t", "HEART PIECE")]),
    box("lg", [box("mk shop lgm", [text("mk-t", "$")]), text("lg-t", "SHOP")]),
    box("lg", [box("mk hid lgm", [text("mk-t", "?")]), text("lg-t", "HIDDEN")]),
    box("lg", [box("linkdot lgm", []), text("lg-t", "LINK")]),
])

world = box("view", [
    worldmap("wl", "L", "LIGHT WORLD", 0),
    worldmap("wd", "D", "DARK WORLD", 198),
    box("side", [
        seg(),
        box("zrow", [
            button("btn sq", {"zoom": "out", "state": "mapZoomL"}, [text("btn-t", "-")], visibleIf="$wl.here"),
            button("btn sq", {"zoom": "in", "state": "mapZoomL"}, [text("btn-t", "+")], visibleIf="$wl.here"),
            button("btn sq", {"zoom": "out", "state": "mapZoomD"}, [text("btn-t", "-")], visibleIf="$wd.here"),
            button("btn sq", {"zoom": "in", "state": "mapZoomD"}, [text("btn-t", "+")], visibleIf="$wd.here"),
            button("btn clr", [{"set": {"pin": ""}}], [text("btn-t", "CLEAR")], classIf={"off": "$card.hasNext"}),
        ]),
        legend,
    ]),
    win("w pic", "", [
        box("pic-in", [
            img("pic-img", "$pic.src", bindStyle={"left": "{pic.l}", "top": "{pic.t}"}),
            lst("rings", "$pic.rings", box("ring", [], bindStyle={"left": "{l}", "top": "{t}"}, classIf={"secret": "$secret", "spot": "$spot"})),
            img("pic-link", "asset:icons/link.png", visibleIf="$pic.link", bindStyle={"left": "{pic.linkL}", "top": "{pic.linkT}"}),
            text("pic-cap", "{pic.cap}"),
        ]),
    ]),
    win("w card", "", [
        text("card-title", "{card.title}"),
        text("card-sub", "{card.sub}"),
        box("card-body", [lines("$card.lines")]),
        box("card-next", [
            text("cn-k", "NEXT"), text("cn-t", "{card.next}"),
            button("btn mapb", [{"call": "pin", "args": ["{card.nextId}", ""]}], [text("btn-t", "MAP")]),
        ], visibleIf="$card.hasNext"),
        box("card-next", [button("btn mapb", [{"set": {"pin": ""}}], [text("btn-t", "CLEAR")])], visibleIf="$card.pinned"),
    ]),
], visibleIf="$viewWorld")

dungeon = box("view", [
    box("wood", [
        box("fcol", [
            text("mapban", "{d.name}"),
            box("fspace", []),
            lst("floors", "$d.floors", button("frow", [{"set": {"dFloor": "{f}", "dRoom": ""}}], [
                box("fslot", [img("fslot-i", "asset:icons/link.png", visibleIf="$here")]),
                text("fl", "{name}"),
                box("fslot", [img("fslot-i", "asset:icons/skull.png", visibleIf="$boss"), box("fdot", [], visibleIf="$items")]),
            ], classIf={"on": "$on"})),
        ]),
        box("dgrid", [
            box("dzoom", [
                lst("rooms", "$d.rooms", button("room", [{"call": "room", "args": ["{id}", "{sel}"]}], [
                    text("room-t", "{tag}"),
                    img("room-link", "asset:icons/link.png", visibleIf="$here"),
                ], bindStyle={"left": "{l}", "top": "{t}", "width": "{w}", "height": "{h}"},
                    classIf={"here": "$here", "sel": "$sel", "boss": "$boss", "chest": "$chest", "emptied": "$emptied", "blink": "$blink"})),
            ], zoom={"min": 1, "max": 3, "state": "dZoom"}),
        ]),
    ]),
    box("side", [
        seg(),
        lst("picks", "$d.picks", button("pick", [{"set": {"dun": "{id}", "dFloor": "", "dRoom": ""}}], [text("pick-t", "{text}")],
                                        classIf={"sel": "$sel", "done": "$done", "dark": "$dark", "here": "$here"})),
        win("flat dleg", "", [
            box("lg", [img("lgi", "asset:icons/link.png"), text("lg-t", "YOU ARE HERE")]),
            box("lg", [box("lgr chest", [text("lgr-t", "2")]), text("lg-t", "CHESTS LEFT")]),
            box("lg", [box("lgr boss", [text("lgr-t", "B")]), text("lg-t", "BOSS ROOM")]),
            box("lg", [box("lgr emptied", []), text("lg-t", "EMPTIED")]),
        ]),
    ]),
    win("w pic", "", [
        box("pic-in", [
            img("room-img", "asset:ui/room.png"),
            img("room-skull", "asset:icons/skull.png", visibleIf="$droom.boss"),
            img("room-chest", "asset:icons/chest.png", visibleIf="$droom.chest"),
            img("room-me", "asset:icons/link.png", visibleIf="$droom.link"),
            text("pic-cap", "{droom.cap}"),
        ]),
    ]),
    win("w card", "", [
        text("card-title", "{dcard.title}"),
        text("card-sub", "{dcard.sub}"),
        box("card-body", [lines("$dcard.lines")]),
        box("dk", [
            text("card-count", "{d.count}"),
            text("dk-t", "MAP", classIf={"no": "$d.noMap"}),
            text("dk-t", "COMPASS", classIf={"no": "$d.noCompass"}),
            text("dk-t", "BIG KEY", classIf={"no": "$d.noBig"}),
            text("dk-t", "{d.keys}"),
        ]),
        box("card-next", [button("btn mapb", [{"set": {"dRoom": ""}}], [text("btn-t", "CLEAR")])], visibleIf="$dcard.picked"),
    ]),
], visibleIf="$viewDungeon")

map_page = box("page", [world, dungeon])

# ---------------------------------------------------------------- COMPASS
def con(title, val, mx, low, line, cls=""):
    return win("con " + cls, "", [
        box("con-k", [text("con-kt", title), text("con-km", mx)]),
        text("con-v", val),
        line,
    ], classIf={"low": low})


compass_page = box("page", [
    box("cons", [
        con("BOMBS", "{c.bombs}", "{c.bombsMax}", "$c.bombsLow",
            box("con-w", [text("con-wt", "{c.shop}"), text("con-wd", "{c.shopDir}")])),
        con("ARROWS", "{c.arrows}", "{c.arrowsMax}", "$c.arrowsLow",
            box("con-w", [text("con-wt", "{c.shop}"), text("con-wd", "{c.shopDir}")])),
        con("MAGIC", "{c.magic}", "", "$c.magicLow", box("con-w", [text("con-wt", "{c.magicTip}")])),
    ]),
    box("ctabs", [
        text("lbl", "WITH WHAT YOU HAVE NOW", visibleIf="$c.tabNow"),
        text("lbl", "EVERY DUNGEON", visibleIf="$c.tabLevels"),
        box("grow", []),
        button("btn", [{"set": {"cTab": "now"}}], [text("btn-t", "CAN DO NOW")], classIf={"on": "$c.tabNow"}),
        button("btn", [{"set": {"cTab": "levels"}}], [text("btn-t", "LEVELS")], classIf={"on": "$c.tabLevels"}),
    ]),
    box("scroll cscroll", [
        lst("rows", "$c.rows", box("r", [
            box("r-m", [text("r-n", "{name}"), text("r-s", "{note}")]),
            box("r-far", [text("r-d", "{dist}"), text("r-dir", "{dir}")]),
            button("btn mapb", [{"call": "show", "args": ["{id}"]}], [text("btn-t", "MAP")]),
        ], classIf={"here": "$here"})),
        text("nothing", "Nothing new with what you have. Check LEVELS, or HINTS for what to look for.", visibleIf="$c.none"),
        lst("rows", "$c.levels", box("r", [
            text("lv-num", "{num}"),
            box("r-m", [
                box("lv-h", [text("r-n", "{name}"), text("chip", "{state}", classIf={"ready": "$ready", "beaten": "$beaten", "needs": "$needs"})]),
                text("need", "{getIn}", visibleIf="$hasIn"),
                text("need boss", "{boss}", visibleIf="$hasBoss"),
                text("r-s", "{chests}"),
            ]),
            box("r-far", [text("r-d", "{dist}"), text("r-dir", "{dir}")]),
            button("btn mapb", [{"call": "show", "args": ["{id}"]}], [text("btn-t", "MAP")]),
        ], classIf={"dimrow": "$beaten"})),
    ]),
])

# ---------------------------------------------------------------- ITEMS: the game's own item window
items_page = box("page", [
    box("icol", [
        win("g iwin", "ITEM", [
            text("bigY", "Y"),
            lst("igrid", "$i.cells", button("cell", [{"call": "equip", "args": ["{id}"]}], [
                img("cell-i", "$src"),
                text("cell-n", "{count}"),
            ], classIf={"on": "$on", "none": "$none"})),
        ]),
        win("rd dowin", "DO", [
            text("bigA", "A"),
            lst("dos", "$i.dos", text("do-t", "{t}", classIf={"off": "$off"})),
        ]),
    ]),
    box("irt", [
        win("g selwin", "", [img("sel-i", "$i.sel.icon"), text("sel-n", "{i.sel.name}"), text("sel-d", "{i.sel.desc}")]),
        win("y pendwin", "PENDANTS", [
            lst("pends", "$i.pend", box("pd", [img("pd-i", "$src"), text("pd-t", "{name}")], classIf={"none": "$none"})),
        ], visibleIf="$i.showPend"),
        win("y pendwin", "CRYSTALS", [
            box("pends2", [
                lst("pends", "$i.pend", box("pd sm", [img("pd-i", "$src")], classIf={"none": "$none"})),
                lst("crys", "$i.crys", box("cr", [img("cr-i", "asset:icons/crystal.png"), text("cr-t", "{n}")], classIf={"none": "$none"})),
            ]),
        ], visibleIf="$i.showCrys"),
        win("y eqwin", "EQUIPMENT", [
            lst("eq", "$i.eq", box("eqc", [img("eq-i", "$src"), text("eq-t", "{name}")], classIf={"none": "$none"})),
            text("eq-hp", "{i.hp}"),
        ]),
    ]),
])

# ---------------------------------------------------------------- QUEST
quest_page = box("page", [
    box("qtabs", [
        button("btn", [{"set": {"qTab": "obj"}}], [text("btn-t", "OBJECTIVES")], classIf={"on": "$q.tabObj"}),
        button("btn", [{"set": {"qTab": "miss"}}], [text("btn-t", "MISSABLE ACHIEVEMENTS"), text("btn-t red", "{q.riskText}")],
               classIf={"on": "$q.tabMiss"}),
    ]),
    box("qobj", [
        win("y now", "", [
            box("now-k", [text("now-kt", "NOW"), text("now-w", "{q.nowWhere}")]),
            text("now-h", "{q.now}"),
            text("now-p", "{q.nowHow}"),
            box("now-row", [
                text("now-need", "{q.nowNeed}", classIf={"bad": "$q.nowBlocked"}),
                button("btn mapb", [{"call": "show", "args": ["{q.nowGo}"]}], [text("btn-t", "MAP")]),
            ]),
        ]),
        win("steps", "", [
            box("steps-k", [text("steps-kt", "MAIN QUEST"), text("steps-c", "{q.count}")]),
            box("scroll sscroll", [lst("srows", "$q.rows", box("st-w", [
                button("st", [{"set": {"qOpen": "{flip}"}}], [
                    text("st-c", "{mark}"), text("st-n", "{name}"), text("st-w2", "{where}"),
                ], classIf={"done": "$done", "cur": "$cur", "hide": "$hide"}),
                box("st-more", [
                    text("st-how", "{how}"),
                    button("btn mapb", [{"call": "show", "args": ["{go}"]}], [text("btn-t", "MAP")]),
                ], visibleIf="$open"),
            ]))]),
        ]),
        button("flat cando", [{"navigate": "compass"}], [text("cando-t", "{q.cando}")]),
    ], visibleIf="$q.tabObj"),
    box("scroll mscroll", [lst("achs", "$q.miss", win("ach", "", [
        box("ach-h", [img("cup", "asset:icons/cup.png"), text("ach-n", "{name}"), text("chip", "{chip}",
                     classIf={"risk": "$risk", "lost": "$lost", "open": "$open", "got": "$got", "passed": "$passed"})]),
        box("ach-d", [text("ach-what", "{what}"), text("ach-where", "{where}")]),
        text("ach-why", "{why}", visibleIf="$hasWhy"),
        text("ach-tip", "{tip}"),
    ], classIf={"risk": "$risk", "lost": "$lost", "open": "$open", "got": "$got", "passed": "$passed"}))], visibleIf="$q.tabMiss"),
])

# ---------------------------------------------------------------- HINTS
hints_page = box("page", [
    text("h-intro", "Every answer stays hidden until you tap it."),
    box("scroll hscroll", [lst("hrows", "$h.rows", box("hrow-w", [
        text("hcat", "{title}", visibleIf="$head"),
        button("hr", [{"set": {"hOpen": "{next}"}}], [
            box("hr-h", [text("hr-n", "{name}"), text("chip got", "GOT IT", visibleIf="$got"),
                         text("hr-s", "SHOW", visibleIf="$closed"), text("hr-s", "HIDE", visibleIf="$open")]),
            text("hr-a", "{text}", visibleIf="$open"),
            button("btn mapb", [{"call": "show", "args": ["{where}"]}], [text("btn-t", "SHOW ON MAP")], visibleIf="$hasWhere"),
        ], classIf={"open": "$open", "gotit": "$got"}, visibleIf="$row"),
    ]))]),
])

waiting = box("page waitpage", [
    win("g waitbox", "", [text("w-1", "A LINK TO THE PAST"), text("w-2", "companion"), text("w-3", "{waitText}"),
                       button("btn", [{"set": {"openEarly": "1"}}], [text("btn-t", "OPEN")])]),
])

PAGES = [("map", map_page), ("compass", compass_page), ("items", items_page), ("quest", quest_page), ("hints", hints_page)]
root = box("main", [
    img("bg", "$bg", visibleIf="$ready"),
    box("idlebox", [waiting], visibleIf="$waiting"),
    box("live", [
        topbar(),
        {"type": "pages", "class": "stage", "initial": "map", "pages": [{"name": n, "child": c} for n, c in PAGES]},
        tabbar(),
        warnpop(),
        hotpicker(),
    ], visibleIf="$ready"),
], id="screen", classIf={"t-field": "$thField", "t-dark": "$thDark", "t-stone": "$thStone"})

if __name__ == "__main__":
    here = os.path.dirname(os.path.abspath(__file__))
    json.dump(root, open(os.path.join(here, "..", "layout.json"), "w"), indent=1)
    print("ok", len(json.dumps(root)))
