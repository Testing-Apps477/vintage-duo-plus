#!/usr/bin/env python3
"""Writes layout.json in the look of The Sacred Stones' own screens: the unit screen (Personal data 1/3, Items 2/3,
Weapon level 3/3), the unit list, the map, the convoy (Supply, with List) and QUEST (Chapter 1/4, Chapter notes 2/4,
Story 3/4, Missables 4/4), joined by a tab bar.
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


# The tab bar: UNITS, UNIT (opens the unit screen on the page it was last left on: {usub}), MAP, SUPPLY, QUEST (on its
# page last left on: {qsub}) and the gear for Settings. main.lua lights nav_<tab>.
TABS = [("units", "UNITS", "units"), ("unit", "UNIT", "{usub}"), ("map", "MAP", "map"), ("supply", "SUPPLY", "supply"),
        ("quest", "QUEST", "{qsub}")]


def tabbar():
    return box("tabbar", [button("ntab", [{"navigate": go}], [text("ntab-t", label)], classIf={"on": "$nav_" + pid})
                          for pid, label, go in TABS] +
               [button("ntab ngear", [{"navigate": "settings"}], [img("ngear-i", "asset:ui/gear.png")],
                       classIf={"on": "$nav_settings"})])


def page(name, children):
    return box(f"page page-{name}", [img("bg", "asset:ui/stone.png")] + children + [tabbar()])


def win(cls, ch=(), **kw):
    """A window of the game's menus: blue body, cream rim, dark outline (two boxes: the engine draws one border)."""
    return box("win " + cls, [box("win-in", list(ch))], **kw)


# The portrait: six blocks of the ROM's 256 x 32 sheet make the 96 x 80 face (as the game's stat screen draws it).
BLOCKS = [("a", 0, 0, 64, 32, 16, 0), ("b", 64, 0, 64, 32, 16, 32), ("c", 128, 0, 32, 16, 16, 64),
          ("d", 128, 16, 32, 16, 48, 64), ("e", 160, 0, 16, 32, 0, 48), ("f", 176, 0, 16, 32, 80, 48)]


def portrait_css():
    out = []
    for n, sx, sy, w, h, dx, dy in BLOCKS:
        out.append(f".clip-{n} {{ left: {dx}ap; top: {dy}ap; width: {w}ap; height: {h}ap; }} "
                   f".sheet-{n} {{ left: -{sx}ap; top: -{sy}ap; }}")
    return "\n".join(out)


# ---------------------------------------------------------------- the unit screen (Personal data 1/3, Items 2/3,
# Weapon level 3/3), as the game's: portrait frame and name plate, class / LV / HP below, the page's window right.
def left_column():
    face = box("pbg", [box(f"clip clip-{n}", [img(f"sheet sheet-{n}", "$u.sheet")]) for n, *_ in BLOCKS],
               visibleIf="$u.hasSheet")
    return [
        box("pframe", [box("pbg-fill", []), face, img("pcard", "$u.card", visibleIf="$u.cardOnly"), box("pplate", [text("pname", "{u.name}")])]),
        box("lvbox", [
            text("lv-cls", "{u.cls}"),
            text("lv-l lv-l1", "LV"), text("lv-v lv-v1", "{u.lv}"), text("lv-l lv-l2", "E"), text("lv-v lv-v2", "{u.exp}"),
            text("lv-l lv-l3", "HP"), text("lv-v lv-v3", "{u.hpv}"), text("lv-v lv-sl", "/"), text("lv-v lv-v4", "{u.mhp}"),
            img("lv-wi", "$u.wpnIcon", visibleIf="$u.hasWpn"), text("lv-w", "{u.wpn}"),
        ]),
        box("foetag", [text("foetag-t", "{u.pos}")], visibleIf="$isFoe", classIf={"green": "$ud.safe"}),
        box("rectag", [text("rectag-t", "RECRUIT")], visibleIf="$u.recruit"),
    ]


def header(title, num, prev, nxt, set_key="usub"):
    def go(p):
        return [{"set": {set_key: p}}, {"navigate": p}] if set_key in ("usub", "qsub") else [{"set": {set_key: p}}]
    return [
        button("harrow harrow-l", go(prev), [img("harrow-i", "asset:ui/arrow-l.png")]),
        text("htitle", title),
        button("harrow harrow-r", go(nxt), [img("harrow-i", "asset:ui/arrow-r.png")]),
        text("hnum", num),
    ]


def unit_strip():
    """Under an army unit: step through the army, and how many enemies can reach it (or the last game change)."""
    return win("strip", [
        button("ustep ustep-l", [{"set": {"unit": "{prevUnit}", "slot": -1, "vid": 0}}], [img("harrow-i", "asset:ui/arrow-l.png")]),
        text("upos", "{u.pos}"),
        button("ustep ustep-r", [{"set": {"unit": "{nextUnit}", "slot": -1, "vid": 0}}], [img("harrow-i", "asset:ui/arrow-r.png")]),
        text("ustep-c", "Army"),
        box("sdiv", []),
        text("ud-t", "{ud.text}", classIf={"hot": "$ud.hot", "safe": "$ud.safe"}),
        text("ud-n", "{note}", visibleIf="$hasNote"),
    ], visibleIf="$isArmy")


def foe_strip():
    """Under an enemy or green unit: its weapon, what it drops (or can be stolen), and who it can reach this turn."""
    return win("strip", [
        text("fs-side", "{fs.side}", classIf={"hot": "$ud.hot", "safe": "$ud.safe"}), text("fs-w", "{fs.weapon}"),
        box("sdiv", []),
        text("fs-drop", "{fs.drop}", classIf={"drop": "$fs.hasDrop"}), text("fs-reach", "{fs.reach}", visibleIf="$fs.noRecruit"),
        text("fs-rec", "{fs.recruitText}", visibleIf="$fs.recruit"),
    ], visibleIf="$isFoe")


STAT_LIST = lst("srows", "$pd.rows", box("srow", [
    box("s-bar", [box("s-fill", [], bindStyle={"width": "{pct}"})]),
    text("s-l", "{label}"), text("s-v", "{value}", classIf={"max": "$max"}),
]))

personal = page("unit", left_column() + header("Personal data", "1/3", "weapons", "items") + [
    win("win-stats", []),
    STAT_LIST,
    text("r-l r-1", "Move"), text("r-v r-1", "{pd.move}"), text("r-b", "{pd.moveBonus}"),
    text("r-l r-2", "Con"), text("r-v r-2", "{pd.con}"),
    text("r-l r-3", "Aid"), text("r-v r-3", "{pd.aid}"),
    text("r-l r-4", "Trv"), text("r-v r-4 small", "{pd.trv}"),
    text("r-l r-5", "Affin"), img("r-aff", "$pd.affIcon", visibleIf="$pd.hasAff"),
    text("r-v r-5", "---", visibleIf="$pd.noAff"),
    text("r-l r-6", "Cond"), text("r-v r-6 small", "{pd.cond}"),
    unit_strip(), foe_strip(),
])

items = page("items", left_column() + header("Items", "2/3", "unit", "weapons") + [
    win("win-items", []),
    lst("irows", "$it.rows", button("irow", [{"set": {"slot": "{slot}"}}], [
        img("i-icon", "$icon"), text("i-name", "{name}"), text("i-uses", "{uses}"), text("i-eq", "E", visibleIf="$eq"),
        box("i-tag drop", [text("i-tag-t", "DROP")], visibleIf="$drop"),
        box("i-tag steal", [text("i-tag-t", "STEAL")], visibleIf="$steal"),
    ], classIf={"sel": "$sel", "drop": "$drop", "steal": "$steal"})),
    text("i-empty", "No items.", visibleIf="$it.empty"),
    win("win-equip", []),
    text("eq-h", "Equipment"), text("eq-l eq-a1", "Rng"), text("eq-v eq-b1", "{it.rng}"),
    text("eq-l eq-a2", "Atk"), text("eq-v eq-b2", "{it.atk}"), text("eq-l eq-a3", "Crit"), text("eq-v eq-b3", "{it.crit}"),
    text("eq-l eq-a4", "Hit"), text("eq-v eq-b4", "{it.hit}"), text("eq-l eq-a5", "Avoid"), text("eq-v eq-b5", "{it.avoid}"),
    win("strip", [
        text("act-n", "{it.selName}"), text("act-i", "{it.selInfo}", visibleIf="$noNote"), text("act-i note", "{note}", visibleIf="$hasNote"),
        button("abtn ab-eq", [{"call": "equip", "args": ["{u.k}", "{it.selSlot}"]}], [text("abtn-t", "Equip")], visibleIf="$it.canEquip"),
        box("abtn ab-eq off", [text("abtn-t", "Equip")], visibleIf="$it.noEquip"),
        button("abtn ab-use", [{"call": "use", "args": ["{u.k}", "{it.selSlot}"]}], [text("abtn-t", "Use")], visibleIf="$it.canUse"),
        box("abtn ab-use off", [text("abtn-t", "Use")], visibleIf="$it.noUse"),
        button("abtn ab-give", [{"call": "store", "args": ["{u.k}", "{it.selSlot}"]}], [text("abtn-t", "Give")], visibleIf="$it.hasSel"),
        box("abtn ab-give off", [text("abtn-t", "Give")], visibleIf="$it.noSel"),
        button("abtn ab-take", [{"set": {"slist": "", "lsel": "", "cpage": 1}}, {"navigate": "supply"}], [text("abtn-t", "Take")],
               visibleIf="$it.canTake"),
        box("abtn ab-take off", [text("abtn-t", "Take")], visibleIf="$it.cantTake"),
    ], visibleIf="$isArmy"),
    foe_strip(),
])

weapons = page("weapons", left_column() + header("Weapon level", "3/3", "items", "unit") + [
    win("win-tall", []),
    lst("wgrid", "$wp.ranks", box("wcell", [
        img("w-icon", "$icon"), box("w-bar", [box("w-fill", [], bindStyle={"width": "{pct}"})]),
        text("w-l", "{letter}", classIf={"s": "$s"}),
    ], classIf={"none": "$none"})),
    box("wline", []),
    text("sup-h", "Support"),
    lst("suplist", "$wp.sups", box("sup", [
        img("sup-a", "$aff", visibleIf="$hasAff"), text("sup-n", "{name}"), text("sup-l", "{level}"),
        box("sup-bar", [box("sup-fill", [], bindStyle={"width": "{pct}"})], visibleIf="$notReady"),
        box("sup-talk", [text("sup-talk-t", "TALK!")], visibleIf="$ready"),
        text("sup-p", "{pts}"), text("sup-g", "{growth}"),
    ], classIf={"got": "$got", "unknown": "$unknown", "ready": "$ready"})),
    text("sup-none", "No support partners.", visibleIf="$wp.noSup"),
    win("lstrip", [text("ls-1", "{wp.line1}"), text("ls-2", "{wp.line2}")], visibleIf="$isArmy"),
    win("lstrip", [text("ls-1 fs-side", "{fs.side}", classIf={"hot": "$ud.hot", "safe": "$ud.safe"}),
                   text("ls-2", "{fs.weapon}")], visibleIf="$isFoe"),
])

# ---------------------------------------------------------------- UNITS: the game's unit list
units = page("units", header("Units", "{army.page}", "{army.prev}", "{army.next}", set_key="upage") + [
    win("win-full", []),
    text("ul-h ul-name", "Name"), text("ul-h ul-cls", "Class"), text("ul-h ul-lv", "Lv"), text("ul-h ul-e", "E"),
    text("ul-h ul-hp", "HP"), text("ul-h ul-mhp", "Max"),
    lst("ulist", "$army.rows", button("urow", [{"set": {"unit": "{k}", "slot": -1, "vid": 0}}, {"navigate": "{usub}"}], [
        box("ubadge", [text("ubadge-t", "{danger}")], visibleIf="$hot"),
        text("u-name", "{name}"), text("u-cls", "{cls}"), text("u-lv", "{lvn}"), text("u-e", "{e}"),
        text("u-hp", "{hpv}"), text("u-mhp", "{mhp}"),
    ], classIf={"sel": "$sel", "off": "$off"})),
])

# ---------------------------------------------------------------- MAP: the list (mini portraits, HP, danger) beside the
# map; tap a row or a unit on the map and the game's cursor walks to it; tap the same row again to open it on UNIT.
def mrow():
    return button("mrow", [{"call": "focus", "args": ["{id}", "{k}", "{fogArg}"]}], [
        box("mmug", [img("mmug-i", "$mini", visibleIf="$hasMini"),
                     # no mini portrait (some enemies): the middle of the face, cut from the big portrait sheet
                     box("mclip mclip-a", [img("msheet msheet-a", "$sheet")], visibleIf="$faceOnly"),
                     box("mclip mclip-b", [img("msheet msheet-b", "$sheet")], visibleIf="$faceOnly"),
                     img("mcard", "$card", visibleIf="$cardOnly")]),
        text("m-name", "{name}"),
        text("m-hpl", "HP"), text("m-hp", "{hp}"),
        box("m-hpbar", [box("m-hpfill", [], bindStyle={"width": "{hpPct}"})], classIf={"low": "$low"}),
        box("m-badge", [text("m-badge-t", "{danger}")], visibleIf="$hot"),
        box("m-fog", [text("m-fog-t", "FOG")], visibleIf="$fog"),
        box("m-rec", [text("m-rec-t", "RECRUIT")], visibleIf="$recruit"),
    ], classIf={"sel": "$sel", "acted": "$acted", "fog": "$fog"})


def msec(cls, label, key, toggle, n, arrow):
    return button("msec " + cls, [{"set": {key: "{mp.%s}" % toggle}}], [
        img("msec-a", "$mp." + arrow),
        text("msec-t", label), text("msec-c", n)])


map_page = page("map", [
    win("win-mlist", []),
    box("mlist", [
        msec("msec-f", "Fielded", "fShut", "fToggle", "{mp.fielded}", "fArrow"),
        lst("mrows", "$mp.roster", mrow(), visibleIf="$mp.fOpen"),
        text("m-empty", "No one fielded yet.", visibleIf="$mp.fEmpty"),
        msec("msec-g", "Green", "gOpen", "gToggle", "{mp.ally}", "gArrow"),
        lst("mrows", "$mp.greens", mrow(), visibleIf="$mp.gOpen"),
        text("m-empty", "No green units.", visibleIf="$mp.gEmpty"),
        msec("msec-e", "Enemies", "eShut", "eToggle", "{mp.enemyHead}", "eArrow"),
        lst("mrows", "$mp.foes", mrow(), visibleIf="$mp.eOpen"),
        text("m-empty", "No enemies in sight.", visibleIf="$mp.eEmpty"),
    ]),
    box("mapframe", []),
    box("mapzoom", [
        img("mapimg", "$mp.image", visibleIf="$mp.has",
            bindStyle={"left": "{mp.imgL}", "top": "{mp.imgT}", "width": "{mp.imgW}", "height": "{mp.imgH}"}),
        lst("mtaps", "$mp.taps", button("mtap", [{"call": "focus", "args": ["{id}", "{k}"]}], [],
                                        bindStyle={"left": "{l}", "top": "{t}", "width": "{w}", "height": "{h}"},
                                        classIf={"sel": "$sel"})),
    ], zoom={"min": 1, "max": 4, "state": "mapZoom"}),
    text("map-none", "{mp.status}", visibleIf="$mp.none"),
    win("win-mfoot", []),
    text("mcur", "{mp.cursorText}", classIf={"hot": "$mp.cursorHot", "safe": "$mp.cursorSafe"}),
    text("mturn-l", "Turn"), text("mturn", "{mp.turn}"),
    box("mc mc-p", []), text("mc-t mc-tp", "{mp.player}"),
    box("mc mc-e", []), text("mc-t mc-te", "{mp.enemy}"),
    box("mc mc-a", []), text("mc-t mc-ta", "{mp.ally}"),
    button("tbtn tb-danger", [{"set": {"dangerOff": "{mp.dangerToggle}", "dangerHid": "{mp.dangerHidToggle}"}}], [box("tb-sw", []), text("tb-t", "Danger {mp.dangerLabel}")],
           classIf={"on": "$mp.dangerOn", "hid": "$mp.dangerHidOn"}),
    button("tbtn tb-fog", [{"set": {"fogShow": "{mp.fogToggle}"}}], [box("tb-sw", []), text("tb-t", "Fog {mp.fogLabel}")],
           classIf={"on": "$mp.fogHiding"}, visibleIf="$mp.fogBtn"),
])

# ---------------------------------------------------------------- SUPPLY: the convoy, or List (every item and its holder)
supply = page("supply", header("{sup.tabName}", "{sup.page}", "{sup.prev}", "{sup.next}", set_key="cpage") + [
    win("win-stabs", []),
    button("stab stab-list", [{"set": {"slist": "{sup.listToggle}", "cpage": 1, "lsel": ""}}], [text("stab-t", "List")],
           classIf={"sel": "$sup.list"}),
    lst("stabs", "$sup.tabs", button("stab", [{"set": {"tab": "{i}", "cpage": 1, "lsel": ""}}], [
        img("stab-i", "$icon", visibleIf="$hasIcon"), text("stab-t", "{label}", visibleIf="$noIcon"),
    ], classIf={"sel": "$sel"})),
    win("win-slist", []),
    text("sl-h sl-name", "{sup.head}"), text("sl-h sl-hold", "Holder", visibleIf="$sup.list"),
    text("sl-h sl-uses", "Uses"), text("sl-count", "{sup.count}", visibleIf="$sup.notList"),
    lst("slist", "$sup.rows", button("srowi", [{"set": {"lsel": "{key}"}}], [
        img("c-icon", "$icon"), text("c-name", "{name}"),
        text("c-hold", "{holder}", visibleIf="$sup.list", classIf={"convoy": "$inConvoy"}), text("c-uses", "{uses}"),
    ], classIf={"sel": "$sel"})),
    text("c-empty", "Nothing here.", visibleIf="$sup.empty"),
    win("strip", [
        text("act-n", "{sup.selName}"), text("act-i", "{sup.selWhere}", visibleIf="$noNote"),
        text("act-i note", "{note}", visibleIf="$hasNote"),
        button("abtn ab-givec", [{"call": "give", "args": ["{sup.k}", "{sup.selCi}"]}], [text("abtn-t", "Give to {sup.unitName}")],
               visibleIf="$sup.canGive"),
        text("act-full", "{sup.unitName} can't carry more", visibleIf="$sup.unitFull"),
        button("abtn ab-back", "back", [text("abtn-t", "Back")]),
    ]),
])

# ---------------------------------------------------------------- QUEST: Chapter 1/4, Chapter notes 2/4, Story 3/4,
# Missables 4/4. Every row whose details are hidden shows them on a tap (ui.qv for Chapter, ui.rv for the notes).
def tag(cls, t, **kw): return box("tag " + cls, [text("tag-t", t)], **kw)


QHEAD = {"quest": ("Chapter", "1/4", "qmiss", "qnotes"), "qnotes": ("Chapter notes", "2/4", "quest", "qstory"),
         "qstory": ("Story", "3/4", "qnotes", "qmiss"), "qmiss": ("Missables", "4/4", "qstory", "quest")}


def qheader(name):
    return header(*QHEAD[name], set_key="qsub")


def stat_tag(prefix=""):
    """The status pill of a missable: AT RISK, OPEN, LATER, CHECK, GOT or LOST (q rows: $risk, $open, ...)."""
    return [tag("st-" + k, label, visibleIf="$" + k) for k, label in
            (("risk", "AT RISK"), ("open", "OPEN"), ("later", "LATER"), ("check", "CHECK"), ("got", "GOT"), ("lost", "LOST"))]


quest = page("quest", [
    win("qbanner", [text("qb-t", "{q.now}")]),
    win("win-obj", []),
    text("qo-h", "Objective"), text("qo-goal", "{st.goal}"),
    text("st-k qo-k1", "Turn"), text("st-v qo-v1", "{st.turn}"),
    text("st-k qo-k2", "Funds"), text("st-v qo-v2", "{st.funds}"),
    text("st-k qo-k3", "Time"), text("st-v qo-v3", "{st.time}"),
    win("win-mh", []),
    text("qm-h", "Missables here"),
    tag("st-open qm-t1", "{q.nOpen}"), text("qm-l qm-l1", "still open"),
    tag("st-risk qm-t2", "{q.nRisk}"), text("qm-l qm-l2", "at risk now"),
    tag("st-lost qm-t3", "{q.nLost}"), text("qm-l qm-l3", "lost"),
    text("qm-n", "Missables 4/4 has every one, with how to get it."),
] + qheader("quest") + [
    box("qhere", [
        lst("qh-list", "$q.here", button("qh", [{"set": {"qv": "{flip}"}}], [
            box("qh-top", [tag("kind", "{tag}"), text("qh-w", "{what}")]),
            box("qh-mid", stat_tag() + [text("qh-l", "{line}")]),
            text("qh-hint", "{hint}", visibleIf="$shown"),
            text("qh-tap", "tap for how to get it", visibleIf="$hidden"),
        ], classIf={"risk": "$risk", "dim": "$dim"})),
        text("qh-none", "Nothing in this chapter can be missed.", visibleIf="$q.noHere"),
    ]),
])

qnotes = page("qnotes", qheader("qnotes") + [
    box("qscroll", [
        box("qsec", [text("qsec-t", "From the guide"), text("qsec-r", "tap a line to show it")]),
        lst("cn-hints", "$cn.hints", button("cn-hint", [{"set": {"rv": "{flip}"}}], [
            box("cn-hl", [text("cn-l", "{label}"), text("cn-s", "{short}"),
                          img("cn-a", "asset:ui/arrow-r.png", visibleIf="$closed"),
                          img("cn-a", "asset:ui/arrow-d.png", visibleIf="$open")]),
            text("cn-d", "{detail}", visibleIf="$open"),
        ], classIf={"open": "$open", "none": "$none"})),
        text("cn-nohint", "No guide notes for this chapter.", visibleIf="$cn.noHints"),
        box("qsec", [text("qsec-t", "On the map now"), text("qsec-r", "read live from the game")]),
        box("cn-row", [text("cn-l", "Drops"), text("cn-v", "{cn.drops}")]),
        box("cn-row", [text("cn-l", "Steal"), text("cn-v", "{cn.steal}")]),
        box("cn-row", [text("cn-l", "Villages"), text("cn-v", "{cn.villages}")]),
        box("cn-row", [text("cn-l", "Chests"), text("cn-v", "{cn.chests}")]),
        box("cn-row", [text("cn-l", "Doors"), text("cn-v", "{cn.doors}")]),
        box("cn-row", [text("cn-l", "Shops"), text("cn-v", "{cn.shops}")]),
        box("cn-row", [text("cn-l", "Green"), text("cn-v", "{cn.greens}")], visibleIf="$cn.hasGreens"),
        box("cn-row", [text("cn-l", "Hidden"), text("cn-v", "{cn.hidden}")]),
    ]),
])

qstory = page("qstory", qheader("qstory") + [
    win("win-now", []),
    box("qnow", [
        box("qnow-top", [text("qnow-t", "Now: {q.now}"), tag("route", "{q.route}")]),
        text("qnow-s", "{q.nowStory}"),
        text("qnow-n", "{q.next}"),
    ]),
    box("qslist", [lst("qs-list", "$q.story", box("qs", [
        box("qs-tag", [tag("st-got", "DONE", visibleIf="$done"), tag("now", "NOW", visibleIf="$now")]),
        text("qs-l", "{label}"), text("qs-g", "{goal}"),
    ], classIf={"done": "$done", "now": "$now"}))]),
])

qmiss = page("qmiss", qheader("qmiss") + [
    box("qscroll", [
        lst("qm-list", "$q.rows", box("qmc", [
            box("qmc-tag", stat_tag()),
            text("qmc-n", "{name}"), text("qmc-l", "{line}"),
            text("qmc-h", "{hint}", visibleIf="$here"),
        ], classIf={"dim": "$dim", "here": "$here"})),
        text("qm-foot", "This chapter first, then coming up, to check, got and lost."),
    ]),
])

waiting = box("page page-waiting", [
    img("bg", "asset:ui/stone.png"),
    win("wbox", [text("w-1", "FIRE EMBLEM"), text("w-2", "The Sacred Stones companion"),
                 text("w-3", "Load a chapter to see your army."),
                 text("w-4", "This pack reads the USA (BE8E) and European (BE8P) cartridges.", visibleIf="$wrongRom")]),
])

settings = page("settings", [
    win("setwin", [
        text("set-h", "Settings"),
        button("setrow", {"call": "writePermission", "args": ["toggle"]}, [
            box("set-text", [text("set-l", "Game changes"),
                             text("set-c", "Lets this pack equip weapons, use Vulneraries and move items to and from the convoy. A save state is made first.")]),
            text("set-v", "{_writePermLabel}")]),
        button("setrow", [{"set": {"dangerOff": "{mp.dangerToggle}", "dangerHid": "{mp.dangerHidToggle}"}}], [
            box("set-text", [text("set-l", "Danger zone on the map"),
                             text("set-c", "Shades every tile an enemy can attack this turn (denser where two or more can).")]),
            text("set-v", "{mp.dangerLabel}")]),
        button("setrow", [{"set": {"followOff": "{followToggle}"}}], [
            box("set-text", [text("set-l", "UNIT follows the cursor"),
                             text("set-c", "Resting the game's cursor on a unit opens it on UNIT, on the page you left UNIT on (from MAP it is only picked).")]),
            text("set-v", "{followLabel}")]),
    ]),
])

body = [("units", units), ("unit", personal), ("items", items), ("weapons", weapons), ("map", map_page),
        ("supply", supply), ("quest", quest), ("qnotes", qnotes), ("qstory", qstory), ("qmiss", qmiss), ("settings", settings)]
root = box("main", [
    box("waiting", [waiting], visibleIf="$waiting"),
    box("ready", [
        {"type": "pages", "class": "stage", "initial": "unit", "pages": [{"name": n, "child": c} for n, c in body]},
        button("toast", [{"set": {"toastHide": "{toast.id}", "unit": "{toast.k}", "slot": -1, "vid": 0}}, {"navigate": "{usub}"}], [
            box("toast-mug", [img("toast-mug-i", "$toast.mini", visibleIf="$toast.hasMini")]),
            text("toast-title", "{toast.title}"), text("toast-name", "{toast.name}"), text("toast-sub", "{toast.sub}"),
        ], visibleIf="$toastOn"),
        box("mvstrip", [text("mv-t", "{mv.text}")], visibleIf="$mv.on", classIf={"hot": "$mv.hot", "safe": "$mv.safe"}),
        box("warnbar", [text("warn-t", "{warn.text}")], visibleIf="$warn.on", classIf={"red": "$warn.red"}),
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
