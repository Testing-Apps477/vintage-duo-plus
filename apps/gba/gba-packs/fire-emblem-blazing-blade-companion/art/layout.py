#!/usr/bin/env python3
"""Writes layout.json: Fire Emblem's unit screen (Personal data 1/3, Items 2/3, Weapon and support level 3/3), the
army list, the convoy (Supply) and the chapter Status, joined by left / right plates.
Edit here, not layout.json:   python3 art/layout.py
"""
import json
import os

def _add_open_button(root):
    """The waiting screen's OPEN button (ui.openEarly = "1"; main.lua's update() wrapper opens the pages)."""
    def find(n):
        if isinstance(n, dict):
            if n.get("visibleIf") == "$waiting" and n.get("type") == "box" and n.get("children"): return n
            for v in n.values():
                r = find(v)
                if r: return r
        elif isinstance(n, list):
            for v in n:
                r = find(v)
                if r: return r
    def holder(n):
        # the box holding the first text (the card with the title), so OPEN sits with it
        for c in n.get("children") or []:
            if isinstance(c, dict) and c.get("type") == "text" and c.get("class"): return n
        for c in n.get("children") or []:
            if isinstance(c, dict):
                r = holder(c)
                if r: return r
        if isinstance(n.get("child"), dict): return holder(n["child"])
    box = find(root)
    box = box and (holder(box) or box)
    if box is not None and not any(isinstance(c, dict) and c.get("class") == "wait-open" for c in box["children"]):
        box["children"].append({"type": "button", "class": "wait-open", "onClick": [{"set": {"openEarly": "1"}}],
                                "children": [{"type": "text", "class": "w-1 wait-open-t", "text": "OPEN"}]})


def box(cls, ch=(), **kw): return {"type": "box", "class": cls, "children": list(ch), **kw}
def text(cls, t, **kw): return {"type": "text", "class": cls, "text": t, **kw}
def img(cls, src, **kw): return {"type": "image", "class": cls, "src": src, **kw}
def button(cls, on, ch, **kw): return {"type": "button", "class": cls, "onClick": on, "children": list(ch), **kw}
def lst(cls, items, tpl, **kw): return {"type": "list", "class": cls, "items": items, "template": tpl, **kw}


PAGES = [("units", "Units"), ("unit", "Unit"), ("weapons", "Weapons"), ("map", "Map"),
         ("supply", "Supply"), ("status", "Status")]


# The tab bar (ui-principle 2026-11-30): UNITS, UNIT (the game's unit screen: Personal 1/3, Items 2/3, Weapons 3/3, paged
# by its own arrows), SUPPLY, STATUS and the gear for Settings. main.lua lights nav_<tab>.
TABS = [("units", "UNITS"), ("unit", "UNIT"), ("map", "MAP"), ("supply", "SUPPLY"), ("status", "STATUS")]


def nav(i):
    return [box("tabbar", [button("ntab", [{"navigate": pid}], [text("ntab-t", label)], classIf={"on": "$nav_" + pid})
                           for pid, label in TABS] +
                [button("ngear", [{"navigate": "settings"}], [img("ngear-i", "asset:ui/gear.png")], classIf={"on": "$nav_settings"})])]


def _old_nav(i):
    prev, nxt = PAGES[(i - 1) % len(PAGES)], PAGES[(i + 1) % len(PAGES)]
    return [
        button("nbtn nbtn-l", [{"navigate": prev[0]}], [img("narrow narrow-l", "asset:ui/arrow-l.png"), text("nb", prev[1])]),
        box("nmid", [text("ntitle", PAGES[i][1]),
                     box("pips", [box("pip" + (" on" if k == i else ""), []) for k in range(len(PAGES))])]),
        button("nbtn nbtn-r", [{"navigate": nxt[0]}], [text("nb", nxt[1]), img("narrow narrow-r", "asset:ui/arrow-r.png")]),
    ]


def page(name, children, i):
    return box(f"page page-{name}", [img("leaves", "asset:ui/leaves.png")] + children + nav(i))


# The portrait: six blocks of the ROM's 256 x 32 sheet make the 96 x 80 face (as the game's stat screen draws it).
BLOCKS = [("a", 0, 0, 64, 32, 16, 0), ("b", 64, 0, 64, 32, 16, 32), ("c", 128, 0, 32, 16, 16, 64),
          ("d", 128, 16, 32, 16, 48, 64), ("e", 160, 0, 16, 32, 0, 48), ("f", 176, 0, 16, 32, 80, 48)]


def portrait_css():
    out = []
    for n, sx, sy, w, h, dx, dy in BLOCKS:
        out.append(f".clip-{n} {{ left: {dx}ap; top: {dy}ap; width: {w}ap; height: {h}ap; }} "
                   f".sheet-{n} {{ left: -{sx}ap; top: -{sy}ap; }}")
    return "\n".join(out)


def left_column():
    face = box("pbg", [box(f"clip clip-{n}", [img(f"sheet sheet-{n}", "$u.sheet")]) for n, *_ in BLOCKS],
               visibleIf="$u.hasSheet")
    return [
        box("pframe", [box("pbg-fill", []), face, text("pname", "{u.name}")]),
        box("lvbox", [
            text("lv-cls", "{u.cls}"),
            text("lv-l lv-l1", "LV"), text("lv-v lv-v1", "{u.lv}"), text("lv-l lv-l2", "E"), text("lv-v lv-v2", "{u.exp}"),
            text("lv-l lv-l3", "HP"), text("lv-v lv-v3", "{u.hp}"),
        ]),
        button("ubtn ubtn-p", [{"set": {"unit": "{prevUnit}", "slot": -1, "vid": 0}}], [text("ubtn-t", "^")]),
        text("upos", "{u.pos}"),
        button("ubtn ubtn-n", [{"set": {"unit": "{nextUnit}", "slot": -1, "vid": 0}}], [text("ubtn-t", "v")]),
    ]


def header(title, num, prev, nxt):
    return [
        button("harrow harrow-l", [{"navigate": prev}], [img("harrow-i", "asset:ui/arrow-l.png")]),
        text("htitle" + (" long" if len(title) > 14 else ""), title),
        button("harrow harrow-r", [{"navigate": nxt}], [img("harrow-i", "asset:ui/arrow-r.png")]),
        text("hnum", num),
    ]


def note():
    return box("note", [text("note-t", "{note}")], visibleIf="$hasNote")


# ---------------------------------------------------------------- pages
units = page("units", [
    box("plate plate-units", [text("plate-t", "Units"), text("plate-c", "{army.count}")]),
    button("pg pg-l", [{"set": {"upage": "{army.prev}"}}], [img("pg-i", "asset:ui/arrow-l.png")]),
    text("pg-n", "{army.page}"),
    button("pg pg-r", [{"set": {"upage": "{army.next}"}}], [img("pg-i", "asset:ui/arrow-r.png")]),
    box("win win-units", []),
    lst("ugrid", "$army.rows", button("ucard", [{"set": {"unit": "{k}", "slot": -1, "vid": 0}}, {"navigate": "unit"}], [
        box("umug", [img("umug-i", "$mini", visibleIf="$hasMini")]),
        text("uname", "{name}"), text("ulv", "{lv}"), text("uhp", "HP {hp}"),
        box("ubadge", [text("ubadge-t", "{danger}")], visibleIf="$hot"),
    ], classIf={"sel": "$sel", "off": "$off"})),
], 0)

# One screen for the unit (stats and inventory together, as the player asked), with the weapon levels and supports
# one arrow away (2/2).
def danger_chip():
    return box("dchip", [text("dchip-t", "{ud.text}")], classIf={"hot": "$ud.hot", "safe": "$ud.safe"})


unit = page("unit", left_column() + header("Unit", "1/2", "weapons", "weapons") + [
    box("win win-stats", []),
    lst("sgrid", "$pd.grid", box("scell", [
        text("sc-l", "{label}"), text("sc-v", "{value}", classIf={"max": "$max"}),
        box("sc-bar", [box("sc-fill", [], bindStyle={"width": "{pct}"})], visibleIf="$bar"),
    ])),
    box("win win-items", []),
    lst("irows", "$it.rows", button("irow", [{"set": {"slot": "{slot}"}}], [
        img("i-icon", "$icon"), text("i-name", "{name}"), text("i-uses", "{uses}"), text("i-eq", "E", visibleIf="$eq"),
    ], classIf={"sel": "$sel", "drop": "$drop", "steal": "$steal"})),
    text("i-empty", "No items.", visibleIf="$it.empty"),
    box("eqline", [
        text("eq-l", "Atk"), text("eq-v", "{it.atk}"), text("eq-l", "Hit"), text("eq-v", "{it.hit}"),
        text("eq-l", "Crt"), text("eq-v", "{it.crit}"), text("eq-l", "Avo"), text("eq-v", "{it.avoid}"),
        text("eq-l", "Rng"), text("eq-v", "{it.rng}"),
    ]),
    box("acts acts-unit", [
        text("act-n", "{it.selName}"),
        button("abtn", [{"call": "equip", "args": ["{u.k}", "{it.selSlot}"]}], [text("abtn-t", "Equip")], visibleIf="$it.canEquip"),
        button("abtn", [{"call": "use", "args": ["{u.k}", "{it.selSlot}"]}], [text("abtn-t", "Use")], visibleIf="$it.canUse"),
        button("abtn", [{"call": "store", "args": ["{u.k}", "{it.selSlot}"]}], [text("abtn-t", "Supply")], visibleIf="$it.hasSel"),
    ]),
    text("u-extra", "Cond {pd.cond}   Trv {pd.trv}   {it.source}"),
    danger_chip(),
    note(),
], 1)

weapons = page("weapons", left_column() + header("Weapon & support", "2/2", "unit", "unit") + [
    box("win win-right win-tall", []),
    lst("wgrid", "$wp.ranks", box("wcell", [
        img("w-icon", "$icon"), box("w-bar", [box("w-fill", [], bindStyle={"width": "{pct}"})]),
        text("w-l", "{letter}", classIf={"s": "$s"}),
    ], classIf={"none": "$none"})),
    box("wline", []),
    text("sup-h", "Supports"), text("sup-hc", "{wp.supCount}"),
    lst("suplist", "$wp.sups", box("sup", [
        img("sup-a", "$aff", visibleIf="$hasAff"), text("sup-n", "{name}"),
        text("sup-l", "{level}"),
        box("sup-bar", [box("sup-fill", [], bindStyle={"width": "{pct}"})]),
        text("sup-p", "{pts}"), text("sup-r", "TALK!"), text("sup-g", "{growth}"),
    ], classIf={"got": "$got", "unknown": "$unknown", "ready": "$ready"})),
    text("sup-none", "No support partners.", visibleIf="$wp.noSup"),
    danger_chip(),
], 2)

# The chapter map (from the plain pack): the fielded list on the left (tap one to bring the game's cursor to them),
# the map on the right with the danger zone, what the cursor's tile is worth, and the side counts.
def mrow():
    return button("mrow", [{"call": "focus", "args": ["{id}", "{k}"]}], [
        box("mmug", [img("mmug-i", "$mini", visibleIf="$hasMini")]),
        text("m-name", "{name}"),
        box("m-hpbar", [box("m-hpfill", [], bindStyle={"width": "{hpPct}"})], classIf={"low": "$low"}),
        text("m-hp", "{hp}"),
        text("m-w", "{weapon}"),
        text("m-d", "{dangerText}", classIf={"hot": "$hot", "safe": "$safe"}),
    ], classIf={"sel": "$sel", "acted": "$acted"})


def msec(cls, label, key, n):
    return button("msec " + cls, [{"set": {key[0]: "{mp.%s}" % key[1]}}], [
        text("msec-a", "{mp.%s}" % key[2]), text("msec-t", label), text("msec-c", n)], classIf={"open": "$mp." + key[3]})


# The chapter map: every unit on it in three folding sections (Fielded open, Green and Enemies closed; tap a row to
# bring the game's cursor there and open the unit on UNIT), the map on the right with the danger zone (pinch to zoom;
# tap a unit on it for the same as its row), what the cursor's tile is worth, and the side counts.
map_page = page("map", [
    box("plate plate-mlist", [text("plate-t", "Units"), text("plate-c", "{mp.total}")]),
    box("win win-mlist", []),
    box("mlist", [
        msec("msec-f", "FIELDED", ("fShut", "fToggle", "fArrow", "fOpen"), "{mp.fielded}"),
        lst("mrows", "$mp.roster", mrow(), visibleIf="$mp.fOpen"),
        text("m-empty", "No one fielded yet.", visibleIf="$mp.fEmpty"),
        msec("msec-g", "GREEN", ("gOpen", "gToggle", "gArrow", "gOpen"), "{mp.ally}"),
        lst("mrows", "$mp.greens", mrow(), visibleIf="$mp.gOpen"),
        text("m-empty", "No green units.", visibleIf="$mp.gEmpty"),
        msec("msec-e", "ENEMIES", ("eOpen", "eToggle", "eArrow", "eOpen"), "{mp.enemy}"),
        lst("mrows", "$mp.foes", mrow(), visibleIf="$mp.eOpen"),
        text("m-empty", "No enemies in sight.", visibleIf="$mp.eEmpty"),
    ]),
    box("plate plate-mtitle", [text("plate-t", "{mp.title}")]),
    button("dbtn", [{"set": {"dangerOff": "{mp.dangerToggle}"}}], [text("dbtn-t", "DANGER {mp.dangerLabel}")],
           classIf={"on": "$mp.dangerOn"}),
    box("win win-map", []),
    box("mapzoom", [
        img("mapimg", "$mp.image", visibleIf="$mp.has",
            bindStyle={"left": "{mp.imgL}", "top": "{mp.imgT}", "width": "{mp.imgW}", "height": "{mp.imgH}"}),
        lst("mtaps", "$mp.taps", button("mtap", [{"call": "focus", "args": ["{id}", "{k}"]}], [],
                                        bindStyle={"left": "{l}", "top": "{t}", "width": "{w}", "height": "{h}"},
                                        classIf={"sel": "$sel"})),
    ], zoom={"min": 1, "max": 4, "state": "mapZoom"}),
    text("map-none", "{mp.status}", visibleIf="$mp.none"),
    box("mcur", [text("mcur-t", "{mp.cursorText}")], classIf={"hot": "$mp.cursorHot", "safe": "$mp.cursorSafe"}),
    box("mcounts", [
        box("mc mc-p", [text("mc-t", "{mp.player}")]), box("mc mc-e", [text("mc-t", "{mp.enemy}")]),
        box("mc mc-a", [text("mc-t", "{mp.ally}")]), text("mc-turn", "TURN {mp.turn}"),
    ]),
], 3)

supply = page("supply", [
    lst("tabs", "$sup.tabs", button("tab", [{"set": {"tab": "{i}", "cpage": 1, "cv": -1}}], [
        img("tab-i", "$icon", visibleIf="$hasIcon"), text("tab-t", "{label}", visibleIf="$noIcon"),
    ], classIf={"sel": "$sel"})),
    box("plate plate-sup", [text("plate-t", "{sup.tabName}"), text("plate-c", "{sup.count}")]),
    box("win win-sup", []),
    lst("cgrid", "$sup.rows", button("crow", [{"set": {"cv": "{ci}"}}], [
        img("c-icon", "$icon"), text("c-name", "{name}"), text("c-uses", "{uses}"),
    ], classIf={"sel": "$sel"})),
    text("c-empty", "Nothing here.", visibleIf="$sup.empty"),
    button("pg pg-cl", [{"set": {"cpage": "{sup.prev}"}}], [img("pg-i", "asset:ui/arrow-l.png")]),
    text("pg-cn", "{sup.page}"),
    button("pg pg-cr", [{"set": {"cpage": "{sup.next}"}}], [img("pg-i", "asset:ui/arrow-r.png")]),
    box("acts acts-sup", [
        text("act-n", "{sup.selName}"),
        button("abtn wide", [{"call": "give", "args": ["{sup.k}", "{sup.selCi}"]}], [text("abtn-t", "Give to {sup.unitName}")],
               visibleIf="$sup.canGive"),
        text("act-full", "{sup.unitName} is full", visibleIf="$sup.unitFull"),
    ]),
    note(),
], 4)

status = page("status", [
    box("plate plate-st", [text("st-title", "{st.title}")]),
    box("st-left", []),
    box("st-goal", [text("st-goal-h", "Objective"), text("st-goal-t", "{st.goal}")]),
    text("st-k st-k1", "Turn"), text("st-v st-v1", "{st.turn}"),
    text("st-k st-k2", "Funds"), text("st-v st-v2", "{st.funds}G"),
    box("st-side st-player", [text("st-side-h", "PLAYER"), text("st-side-v", "{st.player}")]),
    box("st-side st-enemy", [text("st-side-h", "ENEMY"), text("st-side-v", "{st.enemy}")]),
    box("st-lead", [
        box("st-mug", [img("st-mug-i", "$st.leadMini", visibleIf="$st.hasLead")]),
        text("st-lname", "{st.lead}"),
        text("st-ll st-ll1", "LV"), text("st-lv st-lv1", "{st.leadLv}"),
        text("st-ll st-ll2", "HP"), text("st-lv st-lv2", "{st.leadHp}"),
    ]),
    box("st-time", [text("st-time-h", "PLAY TIME"), text("st-time-v", "{st.time}")]),
    text("st-mode", "{st.mode}  -  {st.army} units"),
    button("cnbtn", [{"set": {"notesOn": "1"}}], [text("cnbtn-t", "CHAPTER NOTES")]),
    # what can be had on this map, read off the live map and the enemies (main.lua chapterNotes)
    box("cnwin", [
        text("cn-h", "Chapter notes"),
        button("cn-x", [{"set": {"notesOn": ""}}], [text("cn-x-t", "CLOSE")]),
        box("cnscroll", [
            text("cn-sec", "HEADS UP  -  tap a line to show or hide it", visibleIf="$cn.hasHints"),
            lst("cn-hints", "$cn.hints", button("cn-hint", [{"set": {"rv": "{flip}"}}], [
                box("cn-hl", [text("cn-l", "{label}"),
                              text("cn-tap", "SHOW", visibleIf="$closed"), text("cn-tap", "HIDE", visibleIf="$open")]),
                text("cn-s", "{short}"),
                text("cn-d", "{detail}", visibleIf="$open"),
            ], classIf={"open": "$open", "none": "$none"})),
            text("cn-nohint", "No guide notes for this chapter.", visibleIf="$cn.noHints"),
            text("cn-sec", "ON THE MAP NOW"),
            box("cn-row", [text("cn-l", "CAN BE STOLEN"), text("cn-v", "{cn.steal}")]),
            box("cn-row", [text("cn-l", "DROPPED ON DEFEAT"), text("cn-v", "{cn.drops}")]),
            box("cn-row", [text("cn-l", "PLACES"), text("cn-v", "{cn.places}")]),
            box("cn-row", [text("cn-l", "GREEN UNITS"), text("cn-v", "{cn.greens}")], visibleIf="$cn.hasGreens"),
            text("cn-fog", "{cn.fog}", visibleIf="$cn.hasFog"),
            text("cn-foot", "Rest the cursor on an enemy: UNIT shows its whole inventory."),
        ]),
    ], visibleIf="$cnOn"),
], 5)

waiting = box("page page-waiting", [
    img("leaves", "asset:ui/leaves.png"),
    box("wbox", [text("w-1", "FIRE EMBLEM"), text("w-2", "Blazing Blade companion"),
                 text("w-3", "Load a chapter to see your army."),
                 text("w-4", "This pack reads the European (AE7Y) and USA (AE7E) cartridges.", visibleIf="$wrongRom")]),
])

settings = page("settings", [
    box("setwin", [
        text("set-h", "Settings"),
        button("setrow", {"call": "writePermission", "args": ["toggle"]}, [
            box("set-text", [text("set-l", "GAME CHANGES"),
                             text("set-c", "Lets this pack equip weapons, use Vulneraries and move items to and from the convoy. A save state is made first.")]),
            text("set-v", "{_writePermLabel}")]),
        button("setrow", [{"set": {"dangerOff": "{mp.dangerToggle}"}}], [
            box("set-text", [text("set-l", "DANGER ZONE ON THE MAP"),
                             text("set-c", "Shades every tile an enemy can attack this turn (twice as dense where two or more can).")]),
            text("set-v", "{mp.dangerLabel}")]),
        button("setrow", [{"set": {"followOff": "{followToggle}"}}], [
            box("set-text", [text("set-l", "UNIT FOLLOWS CURSOR"),
                             text("set-c", "UNIT opens whichever unit the game's cursor rests on, enemies and green units too.")]),
            text("set-v", "{followLabel}")]),
        box("set-text set-about", [text("set-l", "MOVE PREVIEW"),
                                   text("set-c", "While you move a unit, the bar at the top says how many enemies could attack the tile under the cursor.")]),
    ]),
], 6)

body = [(n, p) for n, p in zip([p[0] for p in PAGES], [units, unit, weapons, map_page, supply, status])] + [("settings", settings)]
root = box("main", [
    box("waiting", [waiting], visibleIf="$waiting"),
    box("ready", [
        {"type": "pages", "class": "stage", "initial": "unit", "pages": [{"name": n, "child": c} for n, c in body]},
        button("toast", [{"set": {"toastHide": "{toast.id}", "unit": "{toast.k}", "slot": -1, "vid": 0}}, {"navigate": "unit"}], [
            box("toast-mug", [img("toast-mug-i", "$toast.mini", visibleIf="$toast.hasMini")]),
            text("toast-title", "{toast.title}"), text("toast-name", "{toast.name}"), text("toast-sub", "{toast.sub}"),
        ], visibleIf="$toastOn"),
        box("mvstrip", [text("mv-t", "{mv.text}")], visibleIf="$mv.on", classIf={"hot": "$mv.hot", "safe": "$mv.safe"}),
    ], visibleIf="$ready"),
], id="screen")

if __name__ == "__main__":
    here = os.path.dirname(os.path.abspath(__file__))
    _add_open_button(root)
    json.dump(root, open(os.path.join(here, "..", "layout.json"), "w"), indent=1)
    # portrait block offsets are generated into the stylesheet between the markers
    p = os.path.join(here, "style.src.css")
    s = open(p).read()
    a, b = "/* portrait:begin */", "/* portrait:end */"
    if a in s and b in s:
        s = s[:s.index(a) + len(a)] + "\n" + portrait_css() + "\n" + s[s.index(b):]
        open(p, "w").write(s)
    print("ok", len(json.dumps(root)))
