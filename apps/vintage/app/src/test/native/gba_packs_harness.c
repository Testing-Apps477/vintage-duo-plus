// Desktop tests for the GBA companion packs in gba-packs/: the Fire Emblem: Blazing Blade companion's real main.lua
// (and map.lua) run in the real Lua sandbox (script.c) over a fake GBA (fake_bus.c): a stand-in cartridge written by
// fe7_fake_rom.py (made-up names and numbers at the USA cartridge's table addresses) and a chapter set up in RAM.
// Checks the danger counts, the move preview, the one-screen unit page, supports, and the game changes (equip,
// convoy) with the manifest's declared write ranges. Run by run.sh under ASan/UBSan.
//
//   gba_packs_harness <path to gba-packs> <fake FE7 ROM>

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "bus.h"
#include "fake_bus.h"
#include "script.h"
#include "lua.h"
#include "fe7_fake_rom.h"

static int failures = 0;
static int checks = 0;
static const char* packsRoot = "gba-packs";
static const char* PACK = "fire-emblem-blazing-blade-companion";

static char* read_file(const char* path) {
    FILE* f = fopen(path, "rb");
    if (!f) { fprintf(stderr, "cannot read %s\n", path); exit(2); }
    fseek(f, 0, SEEK_END);
    long n = ftell(f);
    fseek(f, 0, SEEK_SET);
    char* s = malloc((size_t) n + 1);
    size_t got = fread(s, 1, (size_t) n, f);
    s[got] = '\0';
    fclose(f);
    return s;
}

static void expect(bool ok, const char* what, int line) {
    checks++;
    if (!ok) { failures++; fprintf(stderr, "FAIL %s:%d: %s\n", __FILE__, line, what); }
}
#define EXPECT(cond) expect((cond), #cond, __LINE__)

/*
 * Loads the pack's main.lua with the UI state [ui] (a Lua table constructor), runs update(ui) [ticks] times (the
 * danger counts are spread over updates), then [lua]: checks on the last snapshot `r` with eq(actual, expected, what).
 */
static void check(const char* ui, int ticks, const char* lua, int line) {
    char dir[1024], path[1100];
    snprintf(dir, sizeof(dir), "%s/%s", packsRoot, PACK);
    snprintf(path, sizeof(path), "%s/main.lua", dir);
    char* main = read_file(path);
    static const char* PRELUDE =
        "\nlocal function __eq(a, b, what)\n"
        "  if a ~= b then error((what or '?') .. ': got ' .. tostring(a) .. ', want ' .. tostring(b), 2) end\n"
        "end\n"
        "actions = actions or {}\n"
        "function actions.__check()\n"
        "  local eq = __eq\n"
        "  local r\n"
        "  for _ = 1, __TICKS do r = update(ui) end\n";
    size_t size = strlen(main) + strlen(ui) + strlen(PRELUDE) + strlen(lua) + 128;
    char* src = malloc(size);
    snprintf(src, size, "ui = %s\n__TICKS = %d\n%s%s%s\n  return { ok = true }\nend\n", ui, ticks, main, PRELUDE, lua);
    checks++;
    if (!gbaduo_script_load(src, dir)) {
        failures++;
        fprintf(stderr, "FAIL %s:%d: did not load: %s\n", __FILE__, line, gbaduo_script_last_error());
    } else {
        char* r = gbaduo_script_action("__check", NULL, NULL, 0, false);
        if (!r || !strstr(r, "\"ok\":true")) {
            failures++;
            fprintf(stderr, "FAIL %s:%d: %s\n", __FILE__, line, gbaduo_script_last_error());
        }
        free(r);
    }
    gbaduo_script_unload();
    free(src);
    free(main);
}
#define CHECK(ui, ticks, lua) check((ui), (ticks), (lua), __LINE__)

static void poke8(uint32_t a, uint8_t v) { gbaduo_bus_write8(a, v); }
static void poke16(uint32_t a, uint16_t v) { poke8(a, (uint8_t) v); poke8(a + 1, (uint8_t) (v >> 8)); }
static void poke32(uint32_t a, uint32_t v) { poke16(a, (uint16_t) v); poke16(a + 2, (uint16_t) (v >> 16)); }
static uint8_t peek8(uint32_t a) { return fake_peek(a); }
static uint16_t peek16(uint32_t a) { return (uint16_t) (fake_peek(a) | fake_peek(a + 1) << 8); }

enum { UNITS = 0x0202BD50, RED = 0x0202CEC0, STRIDE = 0x48, CHAP = 0x0202BBF8, CONVOY = 0x0203A720 };
enum { MAPW = 15, MAPH = 10, UNIT_ROWS = 0x02030000, TERRAIN_ROWS = 0x02030100, GRID = 0x02030200, TGRID = 0x02030400 };

static uint32_t unit_addr(int id) { return id < 64 ? UNITS + (uint32_t) (id - 1) * STRIDE : RED + (uint32_t) (id - 129) * STRIDE; }

static void unit(int id, uint32_t chr, uint32_t cls, int x, int y, uint32_t state, int hp, const uint16_t items[5]) {
    uint32_t a = unit_addr(id);
    poke32(a, chr);
    poke32(a + 4, cls);
    poke8(a + 8, 10);
    poke8(a + 9, 50);
    poke8(a + 0xB, (uint8_t) id);
    poke32(a + 0xC, state);
    poke8(a + 0x10, (uint8_t) x);
    poke8(a + 0x11, (uint8_t) y);
    poke8(a + 0x12, 30);
    poke8(a + 0x13, (uint8_t) hp);
    for (int i = 0; i < 6; i++) poke8(a + 0x14 + (uint32_t) i, 8);
    for (int i = 0; i < 5; i++) poke16(a + 0x1E + (uint32_t) i * 2, items[i]);
    for (int i = 0; i < 8; i++) poke8(a + 0x28 + (uint32_t) i, 31);   // rank D in everything
    if (state & 0x8) return;
    if (x < MAPW && y < MAPH) poke8(GRID + (uint32_t) (y * MAPW + x), (uint8_t) id);
}

// Fog hides an enemy as the game does: state 0x200, and off the unit map.
static void fog(int id, int on) {
    uint32_t a = unit_addr(id);
    int x = peek8(a + 0x10), y = peek8(a + 0x11);
    poke32(a + 0xC, on ? 0x200 : 0);
    poke8(GRID + (uint32_t) (y * MAPW + x), on ? 0 : (uint8_t) id);
}

/* A 15 x 10 plain with a wall down column 8; Eliwood and the brigand west of it, Lyn and the archer east. */
static void chapter(void) {
    fake_reset(GBADUO_BUS_GBA);
    if (!fake_load_rom(getenv("FE7_ROM"))) { fprintf(stderr, "no fake ROM\n"); exit(2); }
    poke16(0x0202E3D8, MAPW);
    poke16(0x0202E3DA, MAPH);
    poke32(0x0202E3DC, UNIT_ROWS);
    poke32(0x0202E3E0, TERRAIN_ROWS);
    for (int y = 0; y < MAPH; y++) {
        poke32(UNIT_ROWS + (uint32_t) y * 4, GRID + (uint32_t) (y * MAPW));
        poke32(TERRAIN_ROWS + (uint32_t) y * 4, TGRID + (uint32_t) (y * MAPW));
        for (int x = 0; x < MAPW; x++) poke8(TGRID + (uint32_t) (y * MAPW + x), x == 8 ? 0x1A : 0x01);
    }
    poke8(CHAP + 0xE, 0);           // chapter 0
    poke8(CHAP + 0x1B, 2);          // Eliwood's tale
    poke16(CHAP + 0x10, 3);         // turn 3
    poke16(0x0202BBCC, 4); poke16(0x0202BBCE, 3);   // cursor

    static const uint16_t eliwood[5] = {0x2E01, 0x2802, 0x036C, 0, 0};        // Iron Sword 46, Rapier 40, Vulnerary 3
    static const uint16_t lyn[5] = {0x2E01, 0, 0, 0, 0};
    static const uint16_t kent[5] = {0x1414, 0, 0, 0, 0};
    static const uint16_t axe[5] = {0x2D1F, 0x036C, 0x0179, 0, 0};   // Iron Axe, Vulnerary, Door Key (dropped)
    static const uint16_t bow[5] = {0x2D2D, 0, 0, 0, 0};
    static const uint16_t staff[5] = {0x1E4B, 0, 0, 0, 0};
    unit(1, FE7_CHAR_ELIWOOD, FE7_CLASS_LORD, 3, 3, 0, 20, eliwood);
    unit(2, FE7_CHAR_LYN, FE7_CLASS_BLADE_LORD, 10, 3, 0, 21, lyn);
    unit(3, FE7_CHAR_KENT, FE7_CLASS_KNIGHT, 0xFF, 0xFF, 0x8, 30, kent);   // benched
    unit(129, FE7_CHAR_BATTA, FE7_CLASS_BRIGAND, 5, 3, 0x1000, 25, axe);   // drops its last item
    poke8(TGRID + 0, 0x03);                                  // a village in the top-left corner
    poke8(TGRID + (uint32_t) (9 * MAPW + 14), 0x21);         // a closed chest in the bottom-right one
    unit(130, FE7_CHAR_GROZNYI, FE7_CLASS_ARCHER, 12, 6, 0, 22, bow);
    unit(131, FE7_CHAR_GROZNYI, FE7_CLASS_ARCHER, 1, 9, 0, 22, staff);      // a healer: no threat
    // Eliwood and Lyn: 80 points, their C conversation is ready; Eliwood and Kent: 100 (C, 100/160).
    poke8(unit_addr(1) + 0x32, 80);
    poke8(unit_addr(1) + 0x33, 100);
    poke8(unit_addr(2) + 0x32, 80);
    // The convoy: a Javelin and a Vulnerary.
    poke16(CONVOY, 0x1414);
    poke16(CONVOY + 2, 0x036C);
}

static void reads(void) {
    chapter();
    // Eliwood: the brigand next door (axe, 1 range); the archer can't get past the wall.
    // Lyn: only the archer (5 moves + 2 range), the brigand is walled off.
    CHECK("{ page = 'map' }", 1,
        "eq(r.ready, true, 'ready'); local m = r.mp; eq(m.has, true, 'map picture'); eq(m.image:sub(1, 4), 'gfx:', 'image key')\n"
        "eq(m.fielded, '2', 'fielded'); eq(#m.roster, 2, 'roster'); eq(m.title, 'Ch. 19: Test Gate', 'title')\n"
        "eq(m.roster[1].name, 'Eliwood', 'first'); eq(m.roster[1].danger, '1', 'eliwood danger')\n"
        "eq(m.roster[1].hot, true, 'hot'); eq(m.roster[1].hp, '20/30', 'hp'); eq(m.roster[1].id, 1, 'id')\n"
        "eq(m.roster[2].name, 'Lyn', 'second'); eq(m.roster[2].danger, '1', 'lyn danger'); eq(m.hasFog, false, 'no fog')\n"
        "eq(m.player, '2', 'players'); eq(m.enemy, '3', 'enemies'); eq(m.turn, '3', 'turn')\n"
        "eq(m.cursorText, 'Cursor: 1 enemy can attack', 'cursor'); eq(m.dangerOn, true, 'danger on')\n"
        "eq(r.mv.on, false, 'no move preview')");

    // The units page: Kent is benched (dimmed, no badge); Eliwood carries a red 1.
    CHECK("{ page = 'units' }", 1,
        "local rows = r.army.rows; eq(#rows, 3, 'army'); eq(rows[1].hot, true, 'eliwood hot'); eq(rows[1].danger, '1', 'badge')\n"
        "eq(rows[3].name, 'Kent', 'kent'); eq(rows[3].off, true, 'benched'); eq(rows[3].hot, false, 'kent not hot')");

    // The cursor's tile: (0, 9) is 11 steps from the brigand (5 moves + 1), and the healer next to it has no weapon.
    poke16(0x0202BBCC, 0); poke16(0x0202BBCE, 9);
    CHECK("{ page = 'map' }", 1,
        "eq(r.mp.cursorText, 'Cursor: safe from enemies', 'out of reach')");
    // (6, 7): the brigand walks 4 down-right and swings.
    poke16(0x0202BBCC, 6); poke16(0x0202BBCE, 7);
    CHECK("{ page = 'map' }", 1, "eq(r.mp.cursorText, 'Cursor: 1 enemy can attack', 'in reach'); eq(r.mp.cursorHot, true, 'hot')");
    poke16(0x0202BBCC, 14); poke16(0x0202BBCE, 0);
    CHECK("{ page = 'map' }", 1, "eq(r.mp.cursorText, 'Cursor: safe from enemies', 'safe corner'); eq(r.mp.cursorSafe, true, 'safe')");

    // The move preview: Eliwood picked (hidden while choosing a tile), the cursor on (11, 4), east of the wall.
    poke32(unit_addr(1) + 0xC, 0x1);
    poke32(0x03004690, unit_addr(1));
    poke16(0x0202BBCC, 11); poke16(0x0202BBCE, 4);
    CHECK("{ page = 'unit' }", 1,
        "eq(r.mv.on, true, 'preview'); eq(r.mv.text, 'Eliwood: 1 enemy can attack this tile', 'preview text'); eq(r.mv.hot, true, 'hot')");
    poke32(unit_addr(1) + 0xC, 0);

    // Danger off: the counts stay, the picture drops the stipple.
    CHECK("{ page = 'map', dangerHid = '1' }", 1, "eq(r.mp.dangerLabel, 'ON', 'no fog: no hidden mode'); eq(r.mp.dangerToggle, '1', 'on -> off')");
    CHECK("{ page = 'map', dangerOff = '1' }", 1, "eq(r.mp.dangerOn, false, 'off'); eq(r.mp.dangerLabel, 'OFF', 'label'); eq(r.mp.dangerToggle, '', 'toggle')");

    // The unit page: stats 3 x 3 and the items on one screen, and the danger chip.
    CHECK("{ page = 'unit', unit = 1 }", 1,
        "eq(r.u.name, 'Eliwood', 'name'); eq(#r.pd.grid, 9, 'stats'); eq(r.pd.grid[7].label, 'Mov', 'mov'); eq(r.pd.grid[7].value, '5', 'mov value')\n"
        "eq(#r.it.rows, 3, 'items'); eq(r.it.rows[1].eq, true, 'iron sword equipped'); eq(r.ud.text, '1 enemy can reach Eliwood here', 'chip')\n"
        "eq(r.nav_unit, true, 'tab lit')");
    // The cursor resting on the brigand: UNIT opens it like one of the army, with its drops and steals marked.
    poke16(0x0202BBCC, 5); poke16(0x0202BBCE, 3);
    CHECK("{ page = 'unit', unit = 1 }", 1,
        "eq(r.u.name, 'Batta', 'enemy on unit'); eq(r.u.pos, 'ENEMY', 'side'); eq(r.ui.set.vid, 129, 'kept as vid')\n"
        "eq(#r.it.rows, 3, 'items'); eq(r.it.rows[1].name, 'Iron Axe', 'axe'); eq(r.it.rows[1].eq, true, 'equipped')\n"
        "eq(r.it.rows[2].steal, true, 'vulnerary steal'); eq(r.it.rows[3].drop, true, 'key drops'); eq(r.it.rows[3].steal, false, 'drop wins')\n"
        "eq(r.it.canEquip, false, 'no game changes'); eq(r.it.source, 'Green item drops, gold can be stolen', 'hint')\n"
        "eq(#r.pd.grid, 9, 'stats'); eq(r.u.hp, '25/30', 'hp'); eq(r.ud.text, 'Enemy', 'chip'); eq(r.sup.k, 1, 'supply keeps the army unit')");
    // The strip under an enemy: its weapon, what it drops, and who it can reach (Eliwood, next door; Lyn is walled off).
    CHECK("{ page = 'unit', unit = 1, vid = 129 }", 1,
        "eq(r.isFoe, true, 'foe'); eq(r.fs.side, 'Enemy', 'side'); eq(r.fs.weapon, 'Iron Axe', 'weapon')\n"
        "eq(r.fs.drop, 'Drops Door Key when defeated', 'drop'); eq(r.fs.reach, 'Can reach Eliwood', 'reach')");
    // From MAP the unit is only picked: no switch to UNIT.
    CHECK("{ page = 'map', unit = 1 }", 1, "eq(r.ui.navigate, nil, 'stays on MAP'); eq(r.ui.set.vid, 129, 'picked for UNIT')");
    // From any other tab the companion switches to UNIT, on the page it was last left on.
    CHECK("{ page = 'status', unit = 1, usub = 'items' }", 1,
        "eq(r.ui.navigate, 'items', 'to Items'); eq(r.ui.set.vid, 129, 'the enemy'); eq(r.usub, 'items', 'remembered')");
    CHECK("{ page = 'supply', unit = 1 }", 1, "eq(r.ui.navigate, 'unit', 'default Personal data')");
    CHECK("{ page = 'items', unit = 1, vid = 129, usub = 'weapons' }", 1, "eq(r.ui, nil, 'already shown'); eq(r.usub, 'items', 'the page shown wins')");
    CHECK("{ page = 'unit', unit = 1, followOff = '1' }", 1, "eq(r.ui, nil, 'follow off'); eq(r.followLabel, 'OFF', 'label')");
    CHECK("{ page = 'unit', unit = 2, vid = 129 }", 1, "eq(r.ui, nil, 'already shown'); eq(r.u.name, 'Batta', 'vid shows enemy')");
    // The cursor on Lyn: the army unit opens.
    poke16(0x0202BBCC, 10); poke16(0x0202BBCE, 3);
    CHECK("{ page = 'weapons', unit = 1, vid = 129 }", 1,
        "eq(r.ui.set.unit, 2, 'lyn'); eq(r.ui.set.vid, 0, 'army'); eq(r.u.name, 'Lyn', 'lyn shown')");

    // The Map list: Fielded open, Green and Enemies folded until tapped open; a tap target for every unit on the map.
    CHECK("{ page = 'map' }", 1,
        "local m = r.mp; eq(m.fOpen, true, 'fielded open'); eq(m.gOpen, false, 'green closed'); eq(m.eOpen, true, 'enemies open'); eq(#m.foes, 3, 'read')\n"
        "eq(m.eToggle, '1', 'closes'); eq(#m.taps, 5, 'taps'); eq(m.total, '5', 'total')");
    CHECK("{ page = 'map', eShut = '1', fShut = '1' }", 1,
        "local m = r.mp; eq(m.fOpen, false, 'fielded shut'); eq(#m.foes, 0, 'enemies shut'); eq(m.eToggle, '', 'reopens')\n"
        "eq(m.fToggle, '', 'reopens too')");
    CHECK("{ page = 'map' }", 1, "eq(r.mp.foes[1].k, 0, 'no army place'); eq(r.mp.foes[1].name, 'Batta', 'batta')");

    // Chapter notes (Status): read off the live map.
    CHECK("{ page = 'status', notesOn = '1' }", 1,
        "eq(r.cnOn, true, 'open'); eq(r.cn.steal, 'Vulnerary', 'steal'); eq(r.cn.drops, 'Door Key', 'drops')\n"
        "eq(r.cn.places, '1 village to visit, 1 closed chest', 'places'); eq(r.cn.hasFog, false, 'no fog')");

    CHECK("{ page = 'status' }", 1, "eq(r.cn.hasHints, false, 'test map: no guide notes'); eq(r.cn.noHints, true, 'says so')");
    // The guide's hints: Dragon's Gate. Every row starts hidden; a row's tap opens only that row, a second tap closes it.
    poke8(CHAP + 0xE, 1);
    CHECK("{ page = 'status', notesOn = '1' }", 1,
        "local h = r.cn.hints; eq(r.cn.hasHints, true, 'hints'); eq(#h, 5, 'rows'); eq(h[1].label, 'REINFORCEMENTS', 'first')\n"
        "eq(h[1].open, false, 'hidden'); eq(h[1].closed, true, 'tap to show'); eq(h[3].short, 'Two hidden on this map', 'shop short')\n"
        "eq(h[4].none, true, 'no side chapter'); eq(h[1].flip, 'dragonsgate:10000', 'flip first'); eq(h[3].flip, 'dragonsgate:00100', 'flip third')");
    CHECK("{ page = 'status', rv = 'dragonsgate:00100' }", 1,
        "local h = r.cn.hints; eq(h[3].open, true, 'third open'); eq(h[1].open, false, 'first still hidden'); eq(h[2].open, false, 'second hidden')\n"
        "eq(h[3].flip, 'dragonsgate:00000', 'tap again hides'); eq(h[1].flip, 'dragonsgate:10100', 'open another too')");
    CHECK("{ page = 'status', rv = 'theblackshadow:11111' }", 1, "eq(r.cn.hints[1].open, false, 'another chapter: all hidden')");
    poke8(CHAP + 0xE, 0);

    // SUPPLY: the convoy alone, or List: every item the army owns with who holds it, by item, the convoy's copy first.
    CHECK("{ page = 'supply', unit = 1 }", 1,
        "local s = r.sup; eq(s.list, false, 'convoy'); eq(#s.rows, 2, 'two in the convoy'); eq(s.rows[1].holder, 'Convoy', 'holder')");
    CHECK("{ page = 'supply', unit = 1, slist = '1', lsel = 'c0' }", 1,
        "local s = r.sup; eq(s.list, true, 'list'); eq(#s.rows, 7, 'every item'); eq(s.rows[1].name, 'Iron Sword', 'by item')\n"
        "eq(s.rows[1].holder, 'Eliwood', 'eliwood first'); eq(s.rows[2].holder, 'Lyn', 'then lyn'); eq(s.rows[4].holder, 'Convoy', 'convoy javelin')\n"
        "eq(s.rows[5].holder, 'Kent', 'kent javelin'); eq(s.canGive, true, 'give from convoy'); eq(s.selCi, 0, 'slot 0')\n"
        "eq(s.selWhere, 'In the convoy', 'where'); eq(s.tabName, 'List', 'title')");
    CHECK("{ page = 'supply', unit = 1, slist = '1', lsel = 'u2:0' }", 1,
        "eq(r.sup.canGive, false, 'held by a unit'); eq(r.sup.selWhere, 'Held by Lyn', 'held')");
    CHECK("{ page = 'supply', unit = 1, slist = '1', tab = 3 }", 1, "eq(#r.sup.rows, 2, 'lances only'); eq(r.sup.head, 'Lance', 'head')");
    // Items: Take is offered while the unit has room.
    CHECK("{ page = 'items', unit = 1, followOff = '1' }", 1, "eq(r.it.canTake, true, 'take'); eq(r.isArmy, true, 'army')");
    // MAP: a second tap on the same row opens UNIT on the page last shown; a tap on another row starts over.
    CHECK("{ page = 'map', usub = 'items' }", 1,
        "local a = actions.focus(2, 2); eq(a.navigate, nil, 'first tap'); local b = actions.focus(2, 2); eq(b.navigate, 'items', 'double tap')\n"
        "eq(b.set.unit, 2, 'lyn'); actions.focus(1, 1); local c = actions.focus(2, 2); eq(c.navigate, nil, 'other row first')");
    // Fog: a hidden enemy is left out until the Fog toggle is on, then listed with its tag.
    fog(131, 1);
    CHECK("{ page = 'map' }", 1,
        "local m = r.mp; eq(m.hasFog, true, 'fog map'); eq(m.hidden, 1, 'one hidden'); eq(#m.foes, 2, 'not listed'); eq(m.enemy, '2', 'count')");
    CHECK("{ page = 'map', fogShow = '1' }", 1,
        "local m = r.mp; eq(#m.foes, 3, 'revealed'); eq(m.foes[3].fog, true, 'tagged'); eq(m.enemyHead, '2+1', 'head'); eq(m.fogLabel, 'OFF', 'fog off')\n"
        "eq(#m.taps, 4, 'hidden: no cursor target'); eq(m.foes[3].fogArg, '1', 'row only picks'); eq(m.dangerToggle, '', 'next: hidden')\n"
        "eq(m.dangerHidToggle, '1', 'hidden next')");
    // Danger HIDDEN: only drawn; the counts stay those of the enemies the Fog toggle shows. The archer (the one that
    // reaches Lyn) hides too here: Lyn stays at 0 with Fog ON and goes to 1 only when Fog OFF reveals it.
    fog(130, 1);
    CHECK("{ page = 'map', fogShow = '1', dangerHid = '1' }", 1, "eq(r.mp.roster[2].danger, '1', 'revealed archer counts')");
    CHECK("{ page = 'map', dangerHid = '1' }", 1,
        "local m = r.mp; eq(m.dangerLabel, 'HIDDEN', 'hidden'); eq(m.dangerHidOn, true, 'mode'); eq(m.roster[2].danger, '0', 'lyn unchanged')\n"
        "eq(m.dangerToggle, '1', 'next: off'); eq(m.dangerHidToggle, '', 'off clears hidden'); eq(m.fogLabel, 'ON', 'fog on')");
    fog(130, 0);
    fog(131, 0);
    CHECK("{ page = 'weapons', unit = 1, followOff = '1' }", 1,
        "local s = r.wp.sups; eq(#s, 2, 'supports'); eq(s[1].name, 'Lyn', 'partner'); eq(s[1].pts, '80/80', 'pts'); eq(s[1].ready, true, 'ready')\n"
        "eq(s[1].level, '-', 'no level yet'); eq(s[2].name, 'Kent', 'kent'); eq(s[2].level, 'C', 'C'); eq(s[2].pts, '100/160', 'kent pts')\n"
        "eq(s[2].growth, '+2', 'growth'); eq(r.wp.supCount, '1 formed  1 ready to talk', 'count'); eq(r.nav_unit, true, 'tab lit')");
}

struct Args { int n; const char* v[4]; };

static void push_strings(lua_State* L, void* userdata) {
    struct Args* a = userdata;
    for (int i = 0; i < a->n; i++) lua_pushstring(L, a->v[i]);
}

static char* tap(const char* name, struct Args args, bool may_write) {
    char dir[1024], path[1100];
    snprintf(dir, sizeof(dir), "%s/%s", packsRoot, PACK);
    snprintf(path, sizeof(path), "%s/main.lua", dir);
    char* main = read_file(path);
    char* r = NULL;
    if (gbaduo_script_load(main, dir)) r = gbaduo_script_action(name, push_strings, &args, args.n, may_write);
    else fprintf(stderr, "load: %s\n", gbaduo_script_last_error());
    gbaduo_script_unload();
    free(main);
    return r;
}

/* The manifest's `writes` (GbaPacksTest checks they parse to these): the player unit table and the convoy. */
static void declared_ranges(void) {
    static const uint32_t starts[] = {0x0202BD50, 0x0203A720};
    static const uint32_t ends[] = {0x0202CEBF, 0x0203A7E7};
    gbaduo_script_set_write_ranges(starts, ends, 2);
}

static void changes(void) {
    chapter();
    declared_ranges();
    uint32_t eli = unit_addr(1);

    // Without the player's say-so nothing changes.
    free(tap("equip", (struct Args){2, {"1", "1"}}, false));
    EXPECT(peek16(eli + 0x1E) == 0x2E01);

    // Equip the Rapier: it moves to the top, as the game's own Equip does.
    char* r = tap("equip", (struct Args){2, {"1", "1"}}, true);
    EXPECT(r && strstr(r, "equipped Rapier"));
    free(r);
    EXPECT(peek16(eli + 0x1E) == 0x2802 && peek16(eli + 0x20) == 0x2E01 && peek16(eli + 0x22) == 0x036C);

    // Send the Vulnerary to the convoy: it lands after the two there.
    r = tap("store", (struct Args){2, {"1", "2"}}, true);
    EXPECT(r && strstr(r, "Vulnerary sent to the convoy"));
    free(r);
    EXPECT(peek16(CONVOY + 4) == 0x036C);
    EXPECT(peek16(eli + 0x22) == 0);

    // Take the Javelin out for Eliwood: the convoy closes the gap.
    r = tap("give", (struct Args){2, {"1", "0"}}, true);
    EXPECT(r && strstr(r, "received Javelin"));
    free(r);
    EXPECT(peek16(eli + 0x22) == 0x1414);
    EXPECT(peek16(CONVOY) == 0x036C && peek16(CONVOY + 2) == 0x036C && peek16(CONVOY + 4) == 0);

    // Nothing touched the deployment state or the positions (the over-deploy bug the earlier pack was suspected of).
    EXPECT(peek8(eli + 0xC) == 0 && peek8(eli + 0x10) == 3 && peek8(eli + 0x11) == 3);
    EXPECT(peek8(unit_addr(3) + 0xC) == 0x8);

    // With only the convoy declared, a unit's items can't be written.
    static const uint32_t convoyOnly[] = {0x0203A720}, convoyOnlyEnd[] = {0x0203A7E7};
    gbaduo_script_set_write_ranges(convoyOnly, convoyOnlyEnd, 1);
    r = tap("equip", (struct Args){2, {"1", "1"}}, true);
    EXPECT(r && strstr(r, "outside the addresses"));
    free(r);
    EXPECT(peek16(eli + 0x1E) == 0x2802);
    gbaduo_script_set_write_ranges(NULL, NULL, -1);

    // The map list's tap asks the app to move the cursor, and picks the unit for the Unit page.
    r = tap("focus", (struct Args){2, {"2", "2"}}, false);
    EXPECT(r && strstr(r, "\"mapSel\":2") && strstr(r, "\"unit\":2"));
    free(r);
    r = tap("focus", (struct Args){2, {"129", "0"}}, false);
    EXPECT(r && strstr(r, "\"mapSel\":129") && strstr(r, "\"vid\":129"));
    free(r);
}

int main(int argc, char** argv) {
    if (argc > 1) packsRoot = argv[1];
    if (argc > 2) setenv("FE7_ROM", argv[2], 1);
    reads();
    changes();
    printf("gba packs: %d checks, %d failed\n", checks, failures);
    return failures ? 1 : 0;
}
