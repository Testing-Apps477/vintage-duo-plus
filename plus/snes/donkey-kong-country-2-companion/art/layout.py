#!/usr/bin/env python3
"""Writes layout.json for the Donkey Kong Country 2 companion. Run from anywhere: python3 art/layout.py"""
import json, os

def T(cls, text, **kw): return dict(type="text", **{"class": cls}, text=text, **kw)
def C(cls, *children, **kw): return dict(type="column", **{"class": cls}, children=list(children), **kw)
def R(cls, *children, **kw): return dict(type="row", **{"class": cls}, children=list(children), **kw)
def B(cls, *children, **kw): return dict(type="box", **{"class": cls}, children=list(children), **kw)
def I(cls, src, **kw): return dict(type="image", **{"class": cls}, src=src, **kw)
def L(cls, items, template, **kw): return dict(type="list", **{"class": cls}, items=items, template=template, **kw)

def counter(cls, icon, value):
    return R("cnt box " + cls, I("cnt-icon", "asset:ui/%s.png" % icon), T("cnt-n", value))

hud = R("hud", counter("lives", "balloon", "{lives}"), counter("banana", "banana", "{bananaCoins}"),
        counter("krem", "krem", "{kremkoins}"), counter("dk", "dk", "{dkCoins}"))

def banner(title, sub, prev_set, next_set, extra=None):
    kids = [T("arrow", "<", onClick={"set": prev_set}),
            C("banner-mid", *( [T("banner-sub", sub)] if sub else [] ), T("banner-t", title))]
    if extra: kids.append(extra)
    kids.append(T("arrow", ">", onClick={"set": next_set}))
    return R("banner box", *kids)

# ---- WORLD (main) --------------------------------------------------------------------------------------
level_row = R("lv", 
    T("ck", "✓"),
    T("lv-name", "{name}"),
    L("pips", "$pips", I("pip", "$src"), visibleIf="$hasPips"),
    T("tag", "BOSS", visibleIf="$boss"),
    I("dkc", "$coinSrc", visibleIf="$hasCoin"),
    classIf={"done": "$done", "here": "$here", "boss": "$boss"},
    onClick=[{"set": {"guide": "{n}"}}, {"navigate": "guide"}])

world_page = C("page",
    hud,
    banner("{world.name}", None, {"world": "{world.prev}"}, {"world": "{world.next}"}, T("banner-p", "{world.progress}")),
    R("now box",
        C("now-l", T("now-lab", "LEVEL"), T("now-lvl", "{level}")),
        L("kong", "$kong", T("kl", "{ch}", classIf={"got": "$got"})),
        visibleIf="$hasLevel"),
    L("levels box", "$world.levels", level_row))

# ---- GUIDE ---------------------------------------------------------------------------------------------
guide_row = R("gl",
    B("gk", T("gk-l", "{letter}", visibleIf="$isLetter"), I("gk-i", "$icon", visibleIf="$isIcon")),
    C("gb", T("g-lab", "{label}"), T("g-txt", "{text}", visibleIf="$open"), T("g-txt got-txt", "{text}", visibleIf="$gotOpen")),
    T("got-t", "GOT IT", visibleIf="$got"),
    B("barrel", T("barrel-q", "?"), visibleIf="$shut"),
    B("barrel open", T("barrel-q", "x"), visibleIf="$open"),
    classIf={"got": "$got", "open": "$open"},
    onClick={"call": "reveal", "args": ["{key}"]})

guide_page = C("page",
    banner("{guide.name}", "{guide.where}", {"guide": "{guide.prev}"}, {"guide": "{guide.next}"}),
    C("guide box",
        T("note", "In level order. Tap a barrel for its hint, tap again to hide it.", visibleIf="$guide.following"),
        T("note back", "{guide.backText}", visibleIf="$guide.notFollowing", onClick={"set": {"guide": ""}}),
        T("note", "Tap a barrel for its hint, tap again to hide it.", visibleIf="$guide.idle"),
        L("glist", "$guide.items", guide_row, visibleIf="$guide.hasItems"),
        T("note none", "{guide.noneText}", visibleIf="$guide.none")),
    )

# ---- ISLAND --------------------------------------------------------------------------------------------
island_row = R("wl",
    T("wl-no", "{num}"), T("wl-name", "{name}"),
    T("wl-v", "{cleared}"), T("wl-v", "{bonus}"), T("wl-v", "{coins}"),
    classIf={"here": "$here", "full": "$full", "locked": "$locked"},
    onClick=[{"set": {"world": "{num}"}}, {"navigate": "world"}])

island_page = C("page",
    hud,
    R("colh", T("colh-sp", ""), T("colh-t", "CLEARED"), T("colh-t", "BONUS"), T("colh-t", "DK COIN")),
    L("worlds box", "$island", island_row),
    T("tip box", "{toll}"))

# ---- MISSABLE ------------------------------------------------------------------------------------------
miss_page = C("page",
    hud,
    T("note", "1 missable achievement in this game's RetroAchievements set"),
    C("card box",
        R("card-row", I("trophy", "asset:ui/trophy.png"), T("card-title", "Cautious Castle Cargo"),
          T("st open", "{missable.status}", classIf={"here": "$missable.inCastle"})),
        R("card-row", T("card-desc", "Enter the first bonus room in Castle Crush without turning into Rambi"),
          T("card-where", "K. Rool's Keep")),
        T("card-hint", "Rambi usually breaks that bonus wall open. Leave his crate shut and get there as the Kongs: "
          "carry a barrel past the Spinies and set it down instead of throwing it. It can't be earned on a "
          "Hard Mode file (the cheat with no DK barrels)."),
        classIf={"here": "$missable.inCastle"}),
    R("warn box",
        I("trophy", "asset:ui/trophy.png"),
        C("warn-col", T("warn-t", "{missable.noteTitle}"), T("warn-s", "{missable.noteText}")),
        classIf={"here": "$missable.inCastle"}))

pages = dict(type="pages", **{"class": "pages"}, state="page", initial="world", pages=[
    dict(name="world", child=world_page),
    dict(name="guide", child=guide_page),
    dict(name="island", child=island_page),
    dict(name="missable", child=miss_page),
])

nav = L("nav", "$tabs", C("nb",
    B("nb-c", I("nb-i", "$icon")),
    T("nb-l", "{name}"),
    classIf={"on": "$on"},
    onClick={"navigate": "{page}"}))

layout = C("screen",
    C("waiting", B("wait-box box", C("wait-col", T("wait-title", "DIDDY'S KONG QUEST"), T("wait-text", "{waiting}"))),
      visibleIf="$waiting"),
    C("game", pages, nav, visibleIf="$ready"))

here = os.path.dirname(os.path.abspath(__file__))
with open(os.path.join(here, "..", "layout.json"), "w") as f:
    json.dump(layout, f, indent=1, ensure_ascii=False)
    f.write("\n")
