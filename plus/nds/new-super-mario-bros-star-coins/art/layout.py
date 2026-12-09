import json
def T(cls, text, **kw): return dict(type="text", **({"class": cls} if cls else {}), text=text, **kw)
def IMG(cls, src, **kw): return dict(type="image", **{"class": cls}, src=src, **kw)
def BOX(t, cls, children, **kw): return dict(type=t, **{"class": cls}, children=children, **kw)

def reveal_row(kind):
    icon = IMG("blk", "$block") if kind == "coin" else IMG("blk", "asset:ui/flag.png")
    head = [T("rlabel", "{label}")]
    if kind == "coin":
        head.append(IMG("mini", "$coin"))
    head += [BOX("box", "grow", []), T("tap", "SHOW", visibleIf="$closed"), T("tap tap-hide", "HIDE", visibleIf="$open")]
    return {"type": "button", "class": "rv " + ("rv-coin" if kind == "coin" else "rv-secret"),
            "onClick": [{"set": {"rv": "{flip}"}}],
            "classIf": {"open": "$open"},
            "children": [icon, BOX("column", "rtext", [
                BOX("row", "rhead", head),
                T("rdetail", "{detail}", visibleIf="$open"),
                T("rhint", "Tap the block to reveal" if kind == "coin" else "Tap the flag to reveal", visibleIf="$closed"),
            ])]}

course_page = BOX("column", "page", [
    BOX("column", "banner", [
        BOX("row", "bnav", [
            {"type": "button", "class": "arrow", "visibleIf": "$course.hasPrev", "onClick": {"set": {"pick": "{course.prevKey}"}},
             "children": [T("arrow-t", "<")]},
            BOX("box", "arrow-gap", [], visibleIf="$course.noPrev"),
            BOX("column", "bmid", [T("tag", "{course.tag}"), T("title", "{course.title}")]),
            {"type": "button", "class": "arrow", "visibleIf": "$course.hasNext", "onClick": {"set": {"pick": "{course.nextKey}"}},
             "children": [T("arrow-t", ">")]},
        ]),
        BOX("row", "medal-row", [
            {"type": "list", "class": "medals", "items": "$course.medals",
             "template": IMG("medal", "$src", classIf={"got": "$got", "now": "$now"})},
            T("clear", "CLEAR!", visibleIf="$course.cleared"),
        ]),
        BOX("row", "pop", [IMG("pop-i", "$course.popSrc"), T("pop-t", "{course.popText}")], visibleIf="$course.pop"),
        T("gotline", "{course.gotText}"),
    ]),
    {"type": "button", "class": "back-here", "visibleIf": "$course.away", "onClick": {"set": {"pick": ""}},
     "children": [T("back-t", "BACK TO {course.hereName}")]},
    BOX("column", "scroll", [
        BOX("row", "sec", [IMG("sec-i", "asset:ui/starcoin.png"), T("sec-t", "STAR COINS")]),
        {"type": "list", "class": "rows", "items": "$course.coins", "template": reveal_row("coin")},
        BOX("row", "sec", [IMG("sec-i", "asset:ui/flag.png"), T("sec-t", "SECRETS")]),
        {"type": "list", "class": "rows", "items": "$course.secrets", "template": reveal_row("secret")},
        T("none", "No secret exit or hidden route in this course.", visibleIf="$course.noSecrets"),
        T("credit", "Locations: StrategyWiki walkthrough (CC BY-SA), checked against the Super Mario Wiki."),
    ]),
])

worlds_page = BOX("column", "page", [
    BOX("row", "wtabs-wrap", [
        {"type": "list", "class": "wtabs", "items": "$worlds.tabs",
         "template": {"type": "button", "class": "wtab", "classIf": {"on": "$on"}, "onClick": {"set": {"bw": "{w}"}},
                      "children": [T("wtab-t", "{n}")]}},
    ]),
    T("wtitle", "{worlds.title}"),
    BOX("column", "scroll", [
        {"type": "list", "class": "chips", "items": "$worlds.chips",
         "template": {"type": "button", "class": "chip", "classIf": {"here": "$here", "cleared": "$cleared"},
                      "onClick": [{"set": {"pick": "{key}"}}, {"navigate": "course", "state": "tab"}],
                      "children": [
                          T("cname", "{name}"),
                          {"type": "list", "class": "cmedals", "items": "$medals",
                           "template": IMG("cmedal", "$src", classIf={"got": "$got"})},
                          T("chere", "MARIO IS HERE", visibleIf="$here"),
                      ]}},
        T("credit", "Tap a course to open its guide. Coins show gold once the guide has seen that world on the map."),
    ]),
])

coins_page = BOX("column", "page", [
    BOX("column", "prog-head", [
        T("ptitle", "STAR COIN COLLECTION"),
        BOX("row", "ptotal-row", [IMG("ptotal-i", "asset:ui/starcoin.png"), T("ptotal", "{prog.total}")], visibleIf="$hasProg"),
        T("pspent", "Spent in shops: {prog.spent}   To spend: {prog.wallet}", visibleIf="$hasProg"),
    ]),
    BOX("column", "scroll", [
        {"type": "list", "class": "plist", "items": "$prog.worlds",
         "template": BOX("row", "prow", [
             T("pname", "{name}"), BOX("box", "pbar", [BOX("box", "pfill", [], bindStyle={"width": "{pct}"})]),
             T("pnum", "{text}")], classIf={"full": "$full"})},
        T("none", "Load a save file to count your Star Coins.", visibleIf="$noProg"),
    ]),
])

def tab(name, label, cls):
    return {"type": "button", "class": "tab " + cls, "classIf": {"on": "$tabs." + name},
            "onClick": {"navigate": name, "state": "tab"}, "children": [T("tab-t", label)]}

root = BOX("box", "screen-root", [
    IMG("cloud c1", "asset:ui/cloud.png"),
    IMG("cloud c2", "asset:ui/cloud.png"),
    IMG("cloud c3", "asset:ui/cloud.png"),
    BOX("box", "hills", []),
    BOX("column", "main", [
        BOX("row", "topbar", [
            IMG("logo-i", "asset:ui/qblock.png"),
            T("logo", "STAR COIN GUIDE"),
            BOX("box", "grow", []),
            T("status", "{status}", visibleIf="$hasStatus"),
            BOX("row", "coins-total", [IMG("ct-i", "asset:ui/starcoin.png"), T("ct-t", "{coinsTotal}")], visibleIf="$hasTotal"),
        ]),
        T("unsup", "This cartridge isn't the USA one (A2DE): the guide can't follow the game, but every course is here to browse.",
          visibleIf="$unsupported"),
        {"type": "pages", "state": "tab", "initial": "course", "class": "pages", "pages": [
            {"name": "course", "child": course_page},
            {"name": "worlds", "child": worlds_page},
            {"name": "coins", "child": coins_page},
        ]},
        BOX("row", "tabs", [tab("course", "COURSE", "t1"), tab("worlds", "WORLDS", "t2"), tab("coins", "COINS", "t3")]),
    ]),
])
json.dump(root, open(__import__("os").path.join(__import__("os").path.dirname(__file__), "..", "layout.json"), "w"), indent=1)
