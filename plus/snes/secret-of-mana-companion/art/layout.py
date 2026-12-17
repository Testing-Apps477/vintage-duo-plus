#!/usr/bin/env python3
"""Writes layout.json in the look of the game's own menus: blue gradient windows with a light frame, a ring of
round icons for the tabs (PARTY, GEAR, WEAPONS, ITEMS, QUEST), the status screen for a hero, an equipment ring
for changing gear and an item ring. Edit here, not layout.json:   python3 art/layout.py
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))


def box(cls, ch=(), **kw): return {"type": "box", "class": cls, "children": list(ch), **kw}
def row(cls, ch=(), **kw): return {"type": "row", "class": cls, "children": list(ch), **kw}
def col(cls, ch=(), **kw): return {"type": "column", "class": cls, "children": list(ch), **kw}
def text(cls, t, **kw): return {"type": "text", "class": cls, "text": t, **kw}
def img(cls, src, **kw): return {"type": "image", "class": cls, "src": src, **kw}
def lst(cls, items, template, **kw): return {"type": "list", "class": cls, "items": items, "template": template, **kw}
def bar(cls, value, mx): return {"type": "bar", "class": cls, "value": value, "maxKey": mx}
def medal(cls, src, **kw): return box("medal " + cls, [img("medal-icon", src)], **kw)


# ---- shared pieces ----
head = row("head", [
    box("win place-win", [text("place", "{place}")]),
    row("win gp-win", [text("gp-k", "GP"), text("gp-v", "{moneyText}")]),
])

ringbar = box("ringbar", [
    box("ring-arc"),
    lst("ring-tabs", "$tabs", box("ring-tab", [
        medal("tab-medal", "$icon"),
        text("tab-label", "{name}"),
        box("tab-alert", [], visibleIf="$alert"),
    ], classIf={"on": "$on"}, bindStyle={"left": "{x}", "top": "{y}"},
        onClick=[{"set": {"picking": "", "pick": ""}}, {"navigate": "{page}"}])),
])

warn = box("warn-veil", [
    col("win warn", [
        row("warn-head", [img("icon16", "asset:ui/trophy.png"), text("warn-title", "{warn.title}")]),
        text("warn-text", "{warn.text}"),
        row("warn-btns", [
            box("win btn", [text("btn-t", "How?")],
                onClick=[{"call": "dismiss", "args": ["{warn.id}"]}, {"set": {"questMiss": True}}, {"navigate": "quest"}]),
            box("win btn ok", [text("btn-t", "OK")], onClick={"call": "dismiss", "args": ["{warn.id}"]}),
        ]),
    ]),
], visibleIf="$showWarn")

# ---- pages ----
party = col("page", [
    lst("party", "$party", row("win hero-card", [
        medal("hero-medal", "$weaponIcon"),
        col("hero-body", [
            row("hero-top", [
                text("hero-name", "{name}", bindStyle={"color": "{color}"}),
                text("hero-role", "{role}"),
                text("hero-lv", "Lv {level}"),
            ]),
            row("meter", [text("m-k", "HP"), text("m-v", "{hp}/{maxHp}", classIf={"low": "$low"}),
                          bar("hp", "$hp", "$maxHp")], classIf={"low": "$low"}),
            row("meter", [text("m-k", "MP"), text("m-v", "{mp}/{maxMp}"), bar("mp", "$mp", "$maxMp")],
                visibleIf="$hasMp"),
            row("meter", [text("m-k", "MP"), text("m-v dim", "--")], visibleIf="$noMp"),
        ]),
    ], classIf={"down": "$down"},
        onClick=[{"set": {"selected": "{@index}"}}, {"navigate": "hero"}])),
    text("hint", "Tap a hero for status, gear and the action grid"),
])

kv = lambda k, v, **kw: row("kv", [text("k", k), text("v", v)], **kw)
hero = col("page", [
    row("win dhead", [
        box("win back", [text("back-t", "‹ Party")], onClick="back"),
        text("d-name", "{detail.name}", bindStyle={"color": "{detail.color}"}),
        col("d-lvcol", [text("d-lv", "Lv {detail.level}"), text("d-exp", "EXP {detail.exp}")]),
        col("d-meters", [
            row("meter", [text("m-k", "HP"), text("m-v sm", "{detail.hp}/{detail.maxHp}"),
                          bar("hp", "$detail.hp", "$detail.maxHp")]),
            row("meter", [text("m-k", "MP"), text("m-v sm", "{detail.mp}/{detail.maxMp}"),
                          bar("mp", "$detail.mp", "$detail.maxMp")], visibleIf="$detail.hasMp"),
        ]),
    ]),
    row("d-cols", [
        col("win d-col", [
            text("sec", "Status"),
            lst("kvs", "$detail.stats", kv("{name}", "{value}")),
            lst("kvs combat", "$detail.combat", kv("{name}", "{value}")),
        ]),
        col("win d-col", [
            text("sec", "Weapon level"),
            lst("kvs", "$detail.weapons", row("kv", [img("icon12", "$icon"), text("k", "{name}"), text("v", "{text}")],
                                              classIf={"eq": "$equipped"})),
        ]),
        col("win d-col grow", [
            text("sec", "Magic level"),
            lst("kvs", "$detail.magic", row("kv", [box("dot", [], bindStyle={"background-color": "{color}"}),
                                                   text("k", "{name}"), text("v", "{text}")])),
            text("none", "No magic", visibleIf="$detail.noMagic"),
        ]),
    ]),
    row("d-low", [
        col("win d-eq", [
            row("sec-row", [text("sec", "Equipment"), text("sec-note", "tap to change")]),
            row("eq-row", [img("icon14", "$detail.weaponIcon"), text("eq-name", "{detail.weapon}"),
                           text("eq-slot", "in hand")]),
            lst("eq-list", "$detail.gear", row("eq-row tap", [img("icon14", "$icon"), text("eq-name", "{name}"),
                                                              text("eq-slot", "{slot} >")],
                                               onClick=[{"set": {"picking": "{key}", "pick": ""}},
                                                        {"navigate": "equip"}])),
        ]),
        col("win d-grid grow", [
            row("sec-row", [text("sec", "Action Grid"), text("sec-note", "tap a square")]),
            row("grid-row", [
                col("grid-wrap", [
                    text("axis", "Attack"),
                    lst("grid", "$detail.grid.cells", box("cell", [], classIf={"on": "$on"},
                                                           onClick={"call": "grid", "args": ["{detail.graphic}", "{cell}"]})),
                    text("axis", "Guard"),
                ]),
                col("grid-text", [text("gtext", "{detail.grid.text}"), text("notice", "{notice}", visibleIf="$hasNotice")]),
            ]),
        ]),
    ]),
])

equip = col("page", [
    row("eq-head", [
        box("win back", [text("back-t", "‹ Back")], onClick="back"),
        box("win eq-title", [text("eq-title-t", "{detail.name} - {picker.slotName}")]),
        box("win perm", [text("perm-t", "Editing: {_writePermLabel}")], onClick={"call": "writePermission"}),
    ]),
    box("ring-area", [
        box("ring-ellipse eq-ellipse"),
        box("win ring-name", [text("rn-t", "{picker.title}"), text("rn-s", "{picker.def}")]),
        box("hero-core", [text("core-t", "{detail.name}")], bindStyle={"background-color": "{detail.color}"}),
        lst("ring-items", "$picker.items", box("ring-item", [medal("ring-medal", "$icon", classIf={"on": "$front"})],
                                                  classIf={"other": "$other"},
                                                  bindStyle={"left": "{x}", "top": "{y}"},
                                                  onClick={"set": {"pick": "{index}"}})),
        text("ring-foot-l", "Dim: worn by another hero"),
        text("ring-foot-r", "{picker.wearing}"),
        text("ring-empty", "Nothing owned for this slot yet", visibleIf="$picker.empty"),
    ]),
    row("win confirm", [
        text("question", "{picker.question}"),
        box("win btn ok", [text("btn-t", "Equip")], visibleIf="$picker.chosen",
            onClick={"call": "equip", "args": ["{picker.graphic}", "{picker.key}", "{picker.index}"]}),
        box("win btn", [text("btn-t", "Take off")],
            onClick={"call": "unequip", "args": ["{picker.graphic}", "{picker.key}"]}),
    ]),
    text("fine", "The app saves a state first. Defense updates now; evade and magic defense when the game recalculates."),
])

gear = col("page", [
    lst("gear-cols", "$gear", col("win gear-col", [
        row("gear-head", [medal("small-medal", "$icon"), text("gear-title", "{title}")]),
        lst("gear-list", "$items", col("gear-item", [
            text("gi-name", "{name}", classIf={"spare": "$spare"}),
            text("gi-who", "{whoText}", bindStyle={"color": "{color}"}),
        ])),
    ])),
])

weapons = col("page", [
    lst("wgrid", "$weapons", row("win wcard", [
        medal("w-medal", "$icon", classIf={"on": "$held"}),
        col("w-body", [
            row("w-top", [text("w-kind", "{kind}"), text("w-who", "{whoText}")]),
            text("w-name", "{name}"),
            row("w-orbs", [lst("orbs", "$orbs", box("orb", [], classIf={"on": "$on"})),
                           text("w-lv", "{level}")], visibleIf="$owned"),
            text("w-lv", "Find it to forge it", visibleIf="$missing"),
        ]),
    ], classIf={"missing": "$missing"})),
])

items = col("page", [
    box("ring-area items-ring", [
        box("ring-ellipse it-ellipse"),
        col("win ring-center", [text("rc-name", "{ringName}"), text("rc-count", "{ringCount}")]),
        lst("ring-items", "$items", box("ring-item", [
            medal("ring-medal", "$icon", classIf={"on": "$front"}),
            text("ring-count", "{countText}", classIf={"none": "$none"}),
        ], classIf={"none": "$none"}, bindStyle={"left": "{x}", "top": "{y}"},
            onClick={"set": {"item": "{@index}"}})),
    ]),
    col("win seeds-win", [
        row("sec-row", [text("sec", "Mana Seeds"), text("seed-count", "{seedText}")]),
        lst("seeds", "$seeds", col("seed", [box("seed-orb", [], classIf={"has": "$has"},
                                                bindStyle={"background-color": "{color}"}),
                                            text("seed-name", "{name}", classIf={"has": "$has"})])),
    ]),
])

subtabs = row("subtabs", [
    box("win subtab", [text("subtab-t", "Objectives")], classIf={"on": "$questObj"},
        onClick={"set": {"questMiss": False, "chapter": ""}}),
    row("win subtab", [img("icon14", "asset:ui/trophy.png"), text("subtab-t", "Missable achievements"),
                       text("subtab-risk", "{riskText}", visibleIf="$risky")],
        classIf={"on": "$questMiss"}, onClick={"set": {"questMiss": True}}),
])

quest = col("page", [
    subtabs,
    col("q-obj", [
        col("win q-now", [
            row("q-now-top", [text("q-label", "{quest.chapter.label}"), text("q-place", "{quest.chapter.place}")]),
            text("q-goal", "{quest.chapter.goal}"),
            lst("q-steps", "$quest.chapter.steps", col("q-step", [
                row("q-step-top", [text("q-step-t", "{text}"), text("q-step-p", "{place}")]),
                text("q-hint", "{hint}", visibleIf="$hasHint"),
            ])),
        ], classIf={"now": "$quest.chapter.isNow"}),
        col("win q-list grow", [
            row("sec-row", [text("sec", "Main quest"), text("sec-note", "{quest.count} - tap one for its steps")]),
            lst("q-rows", "$quest.list", row("q-row", [
                text("q-mark", "{mark}"), text("q-row-goal", "{goal}"), text("q-row-place", "{place}"),
            ], classIf={"done": "$done", "now": "$now"}, onClick={"set": {"chapter": "{n}"}})),
        ]),
    ], visibleIf="$questObj"),
    lst("m-list", "$miss", col("win m-card", [
        row("m-top", [img("icon14", "asset:ui/trophy.png"), text("m-title", "{title}"), text("m-tag", "{tag}")]),
        row("m-sub", [text("m-desc", "{desc}"), text("m-place", "{place}")]),
        text("m-hint", "{hint}", visibleIf="$hasHint"),
    ], classIf={"risk": "$risk", "got": "$got", "lost": "$lost", "passed": "$passed"}), visibleIf="$questMiss"),
])

root = col("screen", [
    col("waiting", [
        col("win wait-win", [text("wait-title", "Secret of Mana"), text("wait-text", "{waiting}")]),
    ], visibleIf="$waiting"),
    col("game", [
        head,
        {"type": "pages", "class": "pages", "initial": "party", "pages": [
            {"name": "party", "child": party},
            {"name": "hero", "child": hero},
            {"name": "equip", "child": equip},
            {"name": "gear", "child": gear},
            {"name": "weapons", "child": weapons},
            {"name": "items", "child": items},
            {"name": "quest", "child": quest},
        ]},
        ringbar,
        warn,
    ], visibleIf="$ready"),
])

with open(os.path.join(HERE, "..", "layout.json"), "w") as f:
    json.dump(root, f, indent=1)
    f.write("\n")
print("wrote layout.json")
