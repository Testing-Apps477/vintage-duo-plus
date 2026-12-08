// Desktop tests for the SNES companion packs in snes-packs/: each pack's real main.lua runs in the real
// Lua sandbox (script.c) over a fake SNES work RAM (fake_bus.c) set up like a game in progress, and the
// snapshot its update() returns is checked. Run by run.sh under ASan/UBSan.
//
//   snes_packs_harness <path to snes-packs>

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "bus.h"
#include "fake_bus.h"
#include "script.h"
#include "lua.h"

static int failures = 0;
static int checks = 0;
static const char* packsRoot = "snes-packs";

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

/*
 * Loads [pack]'s main.lua with the companion screen's UI state set to [ui] (a Lua table constructor), then runs
 * [checks]: Lua run after update(ui) with the snapshot in `r` (and `eq(actual, expected, what)` to compare).
 * Any failed check raises, and is reported with its message.
 */
static void checks_run(const char* pack, const char* dir, const char* src, int line);

static void check_pack(const char* pack, const char* ui, const char* checks, int line) {
    char dir[1024], path[1100];
    snprintf(dir, sizeof(dir), "%s/%s", packsRoot, pack);
    snprintf(path, sizeof(path), "%s/main.lua", dir);
    char* main = read_file(path);
    static const char* PRELUDE =
        "\nlocal function __eq(a, b, what)\n"
        "  if a ~= b then error((what or '?') .. ': got ' .. tostring(a) .. ', want ' .. tostring(b), 2) end\n"
        "end\n"
        "actions = actions or {}\n"
        "function actions.__check()\n"
        "  local eq = __eq\n"
        "  local r = update(ui)\n";
    size_t size = strlen(main) + strlen(ui) + strlen(PRELUDE) + strlen(checks) + 64;
    char* src = malloc(size);
    snprintf(src, size, "ui = %s\n%s%s%s\n  return { ok = true }\nend\n", ui, main, PRELUDE, checks);
    checks_run(pack, dir, src, line);
    free(src);
    free(main);
}

static void checks_run(const char* pack, const char* dir, const char* src, int line) {
    checks++;
    if (!gbaduo_script_load(src, dir)) {
        failures++;
        fprintf(stderr, "FAIL %s:%d: %s did not load: %s\n", __FILE__, line, pack, gbaduo_script_last_error());
        return;
    }
    char* r = gbaduo_script_action("__check", NULL, NULL, 0, false);
    if (!r || !strstr(r, "\"ok\":true")) {
        failures++;
        fprintf(stderr, "FAIL %s:%d: %s: %s\n", __FILE__, line, pack, gbaduo_script_last_error());
    }
    free(r);
    gbaduo_script_unload();
}

#define CHECK_PACK(pack, ui, checks) check_pack((pack), (ui), (checks), __LINE__)

static void poke8(uint32_t a, uint8_t v) { gbaduo_bus_write8(0x7E0000u + a, v); }
static void poke16(uint32_t a, uint16_t v) { poke8(a, (uint8_t) v); poke8(a + 1, (uint8_t) (v >> 8)); }
static void poke24(uint32_t a, uint32_t v) { poke16(a, (uint16_t) v); poke8(a + 2, (uint8_t) (v >> 16)); }
static void set_bit(uint32_t base, int id) { poke8(base + (id >> 3), (uint8_t) (fake_peek(0x7E0000u + base + (id >> 3)) | (1 << (id & 7)))); }

/* ---- Super Metroid ------------------------------------------------------------------ */

static void super_metroid(void) {
    const char* pack = "super-metroid-companion";
    fake_reset(GBADUO_BUS_SNES);
    CHECK_PACK(pack, "{}", "eq(r.ready, false, 'ready'); eq(r.waiting, 'Start or load a game', 'waiting')");

    poke8(0x0998, 0x08);                       // normal gameplay
    poke8(0x079F, 2);                          // Norfair
    poke16(0x079B, 0xACB3);                    // Bubble Mountain
    poke16(0x09C2, 438); poke16(0x09C4, 599);  // 5 tanks
    poke16(0x09D6, 60); poke16(0x09D4, 100);   // 1 reserve
    poke16(0x09C6, 27); poke16(0x09C8, 35);
    poke16(0x09CA, 8); poke16(0x09CC, 10);
    poke16(0x09CE, 5); poke16(0x09D0, 10);
    poke16(0x09A4, 0x3105);                    // morph, bombs, hi-jump, speed, varia
    poke16(0x09A2, 0x3005);                    // hi-jump switched off
    poke16(0x09A8, 0x1005);                    // charge, wave, spazer
    poke16(0x09A6, 0x1001);                    // spazer switched off
    poke8(0xD828, 0x04);                       // Bomb Torizo
    poke8(0xD829, 0x03);                       // Kraid, Spore Spawn
    poke16(0x09E0, 1); poke16(0x09DE, 12); poke16(0x09DC, 47);

    poke16(0x0AF6, 0x0180); poke16(0x0AFA, 0x0280); // Samus: screen (1, 2) of the room
    set_bit(0xD870, 49);                       // two Norfair items taken: Missile (lava room) ...
    set_bit(0xD870, 50);                       // ... and the Ice Beam

    // Every page carries the frame: area, room, time, energy and ammo; L / R go round the four pages.
    CHECK_PACK(pack, "{}",
        "eq(r.ready, true, 'ready'); eq(r.page, 'map', 'page'); eq(r.prev, 'log', 'prev'); eq(r.next, 'status', 'next')\n"
        "eq(r.area, 'NORFAIR', 'area'); eq(r.room, 'Bubble Mountain', 'room'); eq(r.time, '1:12:47', 'time')\n"
        "eq(r.energy, 438, 'energy'); eq(r.energyText, '38', 'energyText'); eq(r.tankCount, 5, 'tanks')\n"
        "eq(#r.tanks, 5, '#tanks'); eq(r.tanks[4].full, true, 'tank 4'); eq(r.tanks[5].full, false, 'tank 5')\n"
        "eq(r.reserve, 60, 'reserve'); eq(r.hasReserve, true, 'hasReserve')\n"
        "eq(r.missiles, 27, 'missiles'); eq(r.maxSupers, 10, 'maxSupers'); eq(r.pbs, 5, 'pbs')\n"
        // 5 tanks + 1 reserve + 7 + 2 + 2 ammo packs + 5 items + 3 beams
        "eq(r.percent, '25%', 'percent'); eq(r.majors, '1/5', 'majors')\n"
        // The map: nothing explored yet, Samus in Bubble Mountain (its top left cell 22, 3) at (22 + 1, 3 + 2)
        "local m = r.map; eq(m.has, true, 'map drawn'); eq(m.image:sub(1, 4), 'gfx:', 'image'); eq(m.onMap, true, 'onMap')\n"
        "eq(m.coords, 'X23 Y05', 'coords'); eq(m.explored, 0, 'explored'); eq(m.items, 'ITEMS 2/30', 'items')");

    // Explore Samus's cell and the one right of it: the map is redrawn and counts them.
    // (one bit per cell, row by row, 4 bytes a row, the leftmost cell in the top bit)
    poke8(0x07F7 + 5 * 4 + 2, 0x01);           // x 23
    poke8(0x07F7 + 5 * 4 + 3, 0x80);           // x 24
    CHECK_PACK(pack, "{ page = 'map' }",
        "local m = r.map; eq(m.has, true, 'map drawn'); eq(m.explored, 0, 'explored rounds down'); eq(m.coords, 'X23 Y05', 'coords')");
    // Every cell explored.
    for (int i = 0; i < 0x100; i++) poke8(0x07F7 + i, 0xFF);
    CHECK_PACK(pack, "{ page = 'map' }", "eq(r.map.explored, 100, 'all explored'); eq(r.map.exploredText, 'EXPLORED 100%', 'text')");

    CHECK_PACK(pack, "{ page = 'status' }",
        "eq(r.prev, 'map', 'prev'); eq(r.next, 'sectors', 'next')\n"
        "local by = {}; for _, l in ipairs({ r.items, r.beams, r.suits }) do for _, i in ipairs(l) do by[i.short] = i end end\n"
        "eq(by['HI-JUMP'].has, true, 'hi-jump'); eq(by['HI-JUMP'].off, true, 'hi-jump off'); eq(by['HI-JUMP'].on, false, 'hi-jump not on')\n"
        "eq(by['MORPH BALL'].on, true, 'morph'); eq(by.VARIA.on, true, 'varia')\n"
        "eq(by.GRAVITY.missing, true, 'gravity'); eq(by.SPAZER.off, true, 'spazer off'); eq(by.PLASMA.has, false, 'plasma')");

    CHECK_PACK(pack, "{ page = 'sectors' }",
        "eq(#r.sectors, 6, '#sectors'); local n = r.sectors[3]; eq(n.name, 'NORFAIR', 'norfair'); eq(n.here, true, 'here')\n"
        "eq(n.got, 2, 'got'); eq(n.total, 30, 'total'); eq(n.text, '2/30', 'text'); eq(n.complete, false, 'complete')\n"
        "eq(r.sectors[1].total, 13, 'crateria'); eq(r.sectors[2].total, 31, 'brinstar'); eq(r.sectors[4].total, 8, 'ship')\n"
        "eq(r.sectors[5].total, 18, 'maridia'); eq(r.sectors[6].hasItems, false, 'tourian')\n"
        "local b = {}; for _, x in ipairs(r.sectors[2].bosses) do b[x.name] = x.dead end; eq(b.Kraid, true, 'Kraid')");

    CHECK_PACK(pack, "{ page = 'log', }",
        "local b = {}; for _, x in ipairs(r.bosses) do b[x.name] = x.dead end\n"
        "eq(b.KRAID, true, 'Kraid'); eq(b['SPORE SPAWN'], true, 'Spore Spawn'); eq(b['BOMB TORIZO'], true, 'Bomb Torizo')\n"
        "eq(b.PHANTOON, false, 'Phantoon'); eq(b.RIDLEY, false, 'Ridley')\n"
        "eq(r.counts[1].text, '5/14', 'tanks'); eq(r.counts[3].text, '7/46', 'missile packs'); eq(r.counts[6].text, '8/16', 'upgrades')");

    // Low energy, and a room neither table knows: the map falls back on the room's map position in RAM.
    poke16(0x09C2, 25);
    poke16(0x079B, 0x1234);
    poke8(0x07A1, 10); poke8(0x07A3, 3);
    CHECK_PACK(pack, "{}", "eq(r.room, 'Room 1234', 'room'); eq(r.energyLow, true, 'energyLow'); eq(r.tanks[1].full, false, 'tank 1')\n"
        "eq(r.map.coords, 'X11 Y06', 'coords')");

    // Ceres has no map.
    poke8(0x079F, 6);
    CHECK_PACK(pack, "{}", "eq(r.map.has, false, 'no map'); eq(r.map.status, 'NO MAP ON CERES', 'status')");
}

/* ---- Secret of Mana ----------------------------------------------------------------- */

static void secret_of_mana(void) {
    const char* pack = "secret-of-mana-companion";
    fake_reset(GBADUO_BUS_SNES);
    CHECK_PACK(pack, "{ page = 'party' }", "eq(r.ready, false, 'ready')");

    // The boy: block 0xE000.
    poke8(0xE180, 0x80);
    poke8(0xE181, 12);
    poke16(0xE182, 250); poke16(0xE184, 300);
    poke24(0xE18D, 74565);
    poke8(0xE1C0, 0x23);                       // glove 2, sword 3
    poke8(0xE1D1, 45);                         // sword skill
    poke8(0xE1E4, 1);                          // sword equipped
    poke8(0xE188, 21);                         // strength
    poke16(0xE198, 57);                        // attack
    // The girl: block 0xE200, knocked out.
    poke8(0xE380, 0x81);
    poke8(0xE381, 11);
    poke16(0xE382, 0); poke16(0xE384, 210);
    poke8(0xE386, 20); poke8(0xE387, 30);
    poke8(0xE3C4, 0x12);                       // gnome 1, undine 2
    poke8(0xE3DF, 63);                         // wisp skill
    // No sprite yet: block 0xE400 stays empty.
    poke24(0xCC6A, 10000);

    CHECK_PACK(pack, "{ page = 'party' }",
        "eq(r.ready, true, 'ready'); eq(r.money, 10000, 'money'); eq(#r.party, 2, 'party size'); eq(r.detail, nil, 'detail')\n"
        "local boy, girl = r.party[1], r.party[2]\n"
        "eq(boy.name, 'Boy', 'boy'); eq(boy.level, 12, 'boy level'); eq(boy.hp, 250, 'boy hp'); eq(boy.maxHp, 300, 'boy maxHp')\n"
        "eq(boy.exp, 74565, 'boy exp'); eq(boy.hasMp, false, 'boy mp'); eq(boy.down, false, 'boy down')\n"
        "eq(girl.name, 'Girl', 'girl'); eq(girl.down, true, 'girl down'); eq(girl.mp, 20, 'girl mp'); eq(girl.maxMp, 30, 'girl maxMp')");

    // The boy's page: weapons, no magic.
    CHECK_PACK(pack, "{ page = 'hero', selected = 0 }",
        "local d = r.detail; eq(d.name, 'Boy', 'name'); eq(d.hasMagic, false, 'hasMagic')\n"
        "eq(d.weapons[1].name, 'Glove', 'w1'); eq(d.weapons[1].level, 2, 'glove level'); eq(d.weapons[1].equipped, false, 'glove eq')\n"
        "eq(d.weapons[2].name, 'Sword', 'w2'); eq(d.weapons[2].level, 3, 'sword level'); eq(d.weapons[2].skill, 45, 'sword skill')\n"
        "eq(d.weapons[2].text, 'Lv 3 · 45%', 'sword text'); eq(d.weapons[2].equipped, true, 'sword eq')\n"
        "eq(d.stats[1].name, 'Strength', 'stat'); eq(d.stats[1].value, 21, 'strength'); eq(d.combat[1].value, 57, 'attack')");

    // The girl's page: her magic, Wisp but not Shade.
    CHECK_PACK(pack, "{ page = 'hero', selected = 1 }",
        "local d = r.detail; eq(d.name, 'Girl', 'name'); eq(d.hasMagic, true, 'hasMagic'); eq(#d.magic, 7, '#magic')\n"
        "local m = {}; for _, x in ipairs(d.magic) do m[x.name] = x end\n"
        "eq(m.Gnome.level, 1, 'gnome'); eq(m.Undine.level, 2, 'undine'); eq(m.Wisp.skill, 63, 'wisp'); eq(m.Shade, nil, 'shade')");

    // A selection past the party (the sprite hasn't joined) shows no page instead of failing.
    CHECK_PACK(pack, "{ page = 'hero', selected = 2 }", "eq(r.detail, nil, 'detail')");

    // Where the party is: the map number, named from the randomizer's map list; a boss arena names the boss.
    poke16(0x00DC, 287);
    CHECK_PACK(pack, "{ page = 'party' }", "eq(r.place, 'Dwarf Village', 'place'); eq(r.tabs[1].on, true, 'party tab')");
    poke16(0x00DC, 260);
    CHECK_PACK(pack, "{ page = 'party' }", "eq(r.place, 'Boss: Mantis Ant', 'boss')");
    poke16(0x00DC, 0x5555);
    CHECK_PACK(pack, "{ page = 'party' }", "eq(r.place, '', 'unknown map')");

    // The boy's gear and action grid; his sword forged once.
    poke8(0xE1E0, 0x06); poke8(0xE1E1, 0x19); poke8(0xE1E2, 0x2D);   // Steel Cap, Chain Vest, Power Wrist
    poke8(0xCC55, 1);                                              // sword forged to level 1
    poke8(0xCC7A, 6);                                              // boy's grid: row 1, column 2
    CHECK_PACK(pack, "{ page = 'hero', selected = 0 }",
        "local d = r.detail; eq(d.weapon, 'Broad Sword', 'weapon'); eq(d.gear[1].name, 'Steel Cap', 'head')\n"
        "eq(d.gear[2].name, 'Chain Vest', 'body'); eq(d.gear[3].name, 'Power Wrist', 'arms')\n"
        "eq(#d.grid.cells, 16, 'cells'); eq(d.grid.cells[7].on, true, 'cell 6 on'); eq(d.grid.cells[1].on, false, 'cell 0 off')\n"
        "eq(d.grid.text, 'Holds back, attacks often', 'grid text')");

    // Gear owned: a list per slot ending at 0xFF; the top two bits say who wears it.
    poke8(0xCC24, 0x06 | 0x40); poke8(0xCC25, 0x02 | 0x80); poke8(0xCC26, 0x03); poke8(0xCC27, 0xFF);
    poke8(0xCC30, 0xFF);
    poke8(0xCC3C, 0x2D | 0x40); poke8(0xCC3D, 0xFF);
    CHECK_PACK(pack, "{ page = 'gear' }",
        "local h = r.gear[1].items; eq(#h, 3, '#head'); eq(h[1].name, 'Steel Cap', 'h1'); eq(h[1].who, 'Boy', 'h1 who')\n"
        "eq(h[2].name, 'Hair Ribbon', 'h2'); eq(h[2].who, 'Girl', 'h2 who'); eq(h[3].worn, false, 'h3 spare')\n"
        "eq(r.gear[2].items[1].name, 'Nothing yet', 'no body armor'); eq(r.gear[3].items[1].name, 'Power Wrist', 'arms')");

    // Weapons: forged level per type (0x3F: not found), and who holds each.
    for (int i = 0; i < 8; i++) poke8(0xCC54 + i, 0x3F);
    poke8(0xCC55, 1); poke8(0xCC54, 0);
    CHECK_PACK(pack, "{ page = 'weapons' }",
        "local w = r.weapons; eq(#w, 8, '#weapons'); eq(w[2].name, 'Broad Sword', 'sword'); eq(w[2].who, 'Boy', 'sword who')\n"
        "eq(w[1].name, 'Spiked Knuckle', 'glove'); eq(w[1].who, 'Girl', 'glove who'); eq(w[3].missing, true, 'axe')");

    // Items: count << 5 | id, a list ending at 0xFF; seeds one byte each.
    poke8(0xCC48, (4 << 5) | 0); poke8(0xCC49, (2 << 5) | 6); poke8(0xCC4A, 0xFF);
    poke8(0xCF90, 1); poke8(0xCF93, 1);
    CHECK_PACK(pack, "{ page = 'items' }",
        "eq(#r.items, 2, '#items'); eq(r.items[1].name, 'Candy', 'candy'); eq(r.items[1].count, 4, 'candies')\n"
        "eq(r.items[2].name, 'Magic Rope', 'rope'); eq(r.seedText, '2/8', 'seeds'); eq(r.seeds[4].has, true, 'fire seed')");
}

/* ---- Donkey Kong Country 2 ------------------------------------------------------------ */

static void donkey_kong_country_2(void) {
    const char* pack = "donkey-kong-country-2-companion";
    fake_reset(GBADUO_BUS_SNES);
    CHECK_PACK(pack, "{}", "eq(r.ready, false, 'ready')");

    poke16(0x08BE, 7);                         // lives
    poke16(0x08CA, 12);                        // banana coins
    poke16(0x08CC, 3);                         // Kremkoins
    poke16(0x08CE, 2);                         // DK coins
    poke8(0x00D3, 0x0C);                       // in Mainbrace Mayhem
    poke8(0x0902, 0x05);                       // K and N
    set_bit(0x59F2, 0x03);                     // Pirate Panic cleared
    set_bit(0x59F2, 0x09);                     // Krow's Nest cleared
    set_bit(0x59D2, 0x03);                     // Pirate Panic's DK coin
    set_bit(0x59B2, 0x6F);                     // both its bonus barrels
    set_bit(0x59B2, 0x70);
    set_bit(0x59B2, 0x78);                     // one of Mainbrace Mayhem's three
    set_bit(0x59B2, 0xB9);                     // Stronghold Showdown: its clear is a bonus flag
    set_bit(0x59F2, 0x99);                     // Jungle Jinx, an id past 0x80

    CHECK_PACK(pack, "{}",
        "eq(r.ready, true, 'ready'); eq(r.lives, 7, 'lives'); eq(r.bananaCoins, 12, 'banana coins')\n"
        "eq(r.kremkoins, 3, 'kremkoins'); eq(r.dkCoins, 2, 'dk coins'); eq(r.level, 'Mainbrace Mayhem', 'level')\n"
        "eq(r.kong[1].got, true, 'K'); eq(r.kong[2].got, false, 'O'); eq(r.kong[3].got, true, 'N'); eq(r.kong[4].got, false, 'G')\n"
        "eq(r.clears, '4/45', 'clears'); eq(r.coins, '1/39', 'coins'); eq(r.bonus:sub(1, 2), '3/', 'bonus')\n"
        "local w = r.world; eq(w.name, 'Gangplank Galleon', 'world'); eq(w.progress, '2/6', 'progress'); eq(r.worlds[1].on, true, 'tab 1 on')\n"
        "local pp, mm, kn = w.levels[1], w.levels[2], w.levels[6]\n"
        "eq(pp.name, 'Pirate Panic', 'pp'); eq(pp.done, true, 'pp done'); eq(pp.coin, true, 'pp coin'); eq(pp.allBonus, true, 'pp bonus'); eq(pp.bonus, '●●', 'pp marks')\n"
        "eq(mm.done, false, 'mm done'); eq(mm.bonus, '●○○', 'mm marks'); eq(mm.allBonus, false, 'mm all')\n"
        "eq(kn.name, \"Krow's Nest\", 'kn'); eq(kn.boss, true, 'kn boss'); eq(kn.done, true, 'kn done'); eq(kn.hasCoin, false, 'kn coin')\n"
        "local keep = r.worlds[6].levels[7]; eq(keep.name, 'Stronghold Showdown', 'ss'); eq(keep.done, true, 'ss done')\n"
        "eq(r.worlds[8].levels[1].done, true, 'jungle jinx')");

    // A tap on world 6's tab.
    CHECK_PACK(pack, "{ world = 5 }",
        "eq(r.world.name, \"K. Rool's Keep\", 'world'); eq(r.worlds[6].on, true, 'tab 6 on'); eq(r.worlds[1].on, false, 'tab 1 off')");
    // A world index out of range falls back to the first.
    CHECK_PACK(pack, "{ world = 42 }", "eq(r.world.name, 'Gangplank Galleon', 'world')");
}


/* ---- Tap actions that change the game ---------------------------------------------------------- */

struct Args { int n; const char* v[4]; };

static void push_strings(lua_State* L, void* userdata) {
    struct Args* a = userdata;
    for (int i = 0; i < a->n; i++) lua_pushstring(L, a->v[i]);
}

/* Loads [pack]'s main.lua, calls actions.<name>(args) as a tap ([may_write]: the player allowed it), then the
   next update(): its snapshot JSON (caller frees), or NULL. */
static char* tap(const char* pack, const char* name, struct Args args, bool may_write) {
    char dir[1024], path[1100];
    snprintf(dir, sizeof(dir), "%s/%s", packsRoot, pack);
    snprintf(path, sizeof(path), "%s/main.lua", dir);
    char* main = read_file(path);
    char* snapshot = NULL;
    if (gbaduo_script_load(main, dir)) {
        free(gbaduo_script_action(name, push_strings, &args, args.n, may_write));
        snapshot = gbaduo_script_tick();
    }
    gbaduo_script_unload();
    free(main);
    return snapshot;
}

static void expect(bool ok, const char* what, int line) {
    checks++;
    if (!ok) { failures++; fprintf(stderr, "FAIL %s:%d: %s\n", __FILE__, line, what); }
}
#define EXPECT(cond) expect((cond), #cond, __LINE__)

static uint8_t peek(uint32_t a) { return fake_peek(0x7E0000u + a); }

/* Secret of Mana's manifest `writes`, as the app hands them over (PackManifestTest checks the parse). */
static void mana_write_ranges(void) {
    static const uint32_t starts[] = {0x7EE1A5, 0x7EE3A5, 0x7EE5A5, 0x7EE1E0, 0x7EE3E0, 0x7EE5E0, 0x7ECC24, 0x7ECC73, 0x7ECC7A};
    static const uint32_t ends[] = {0x7EE1A6, 0x7EE3A6, 0x7EE5A6, 0x7EE1E2, 0x7EE3E2, 0x7EE5E2, 0x7ECC47, 0x7ECC75, 0x7ECC7C};
    gbaduo_script_set_write_ranges(starts, ends, 9);
}

static void secret_of_mana_edits(void) {
    const char* pack = "secret-of-mana-companion";
    fake_reset(GBADUO_BUS_SNES);
    mana_write_ranges();
    // The boy (0x80) wears Steel Cap (0x06), defense 40; the girl (0x81) Hair Ribbon (0x02).
    poke8(0xE180, 0x80); poke16(0xE184, 300); poke16(0xE182, 300); poke8(0xE1E0, 0x06); poke16(0xE1A5, 40);
    poke8(0xE380, 0x81); poke16(0xE384, 200); poke16(0xE382, 200); poke8(0xE3E0, 0x02); poke16(0xE3A5, 30);
    poke8(0xCC24, 0x06 | 0x40); poke8(0xCC25, 0x02 | 0x80); poke8(0xCC26, 0x0B); poke8(0xCC27, 0xFF);   // + a spare Circlet
    poke8(0xCC7A, 15); poke8(0xCC73, 3);

    // Without the player's permission nothing changes.
    free(tap(pack, "equip", (struct Args){3, {"128", "head", "2"}}, false));
    EXPECT(peek(0xE1E0) == 0x06);
    EXPECT(peek(0xCC26) == 0x0B);

    // Circlet (defense 38) on the boy instead of Steel Cap (13): marks moved, defense +25.
    char* r = tap(pack, "equip", (struct Args){3, {"128", "head", "2"}}, true);
    EXPECT(r && strstr(r, "\"notice\":\"Equipped.\""));
    free(r);
    EXPECT(peek(0xE1E0) == 0x0B);
    EXPECT(peek(0xCC26) == (0x0B | 0x40));
    EXPECT(peek(0xCC24) == 0x06);
    EXPECT(peek(0xE1A5) == 65 && peek(0xE1A6) == 0);
    EXPECT(peek(0xCC25) == (0x02 | 0x80));   // the girl's ribbon untouched

    // The girl's ribbon can't go on the boy.
    r = tap(pack, "equip", (struct Args){3, {"128", "head", "1"}}, true);
    EXPECT(r && strstr(r, "worn by the girl"));
    free(r);
    EXPECT(peek(0xE1E0) == 0x0B);

    // Taking it off: nothing worn (0x00), defense back down.
    free(tap(pack, "unequip", (struct Args){2, {"128", "head"}}, true));
    EXPECT(peek(0xE1E0) == 0x00);
    EXPECT(peek(0xCC26) == 0x0B);
    EXPECT(peek(0xE1A5) == 27);

    // The action grid: cell 6 (row 1, column 2) is the upper right quadrant (2).
    free(tap(pack, "grid", (struct Args){2, {"128", "6"}}, true));
    EXPECT(peek(0xCC7A) == 6);
    EXPECT(peek(0xCC73) == 2);
    free(tap(pack, "grid", (struct Args){2, {"129", "12"}}, true));
    EXPECT(peek(0xCC7B) == 12);
    EXPECT(peek(0xCC74) == 1);

    // The app refuses a write outside the manifest's ranges, even with permission.
    static const uint32_t gridOnly[] = {0x7ECC7A}, gridOnlyEnd[] = {0x7ECC7C};
    gbaduo_script_set_write_ranges(gridOnly, gridOnlyEnd, 1);
    r = tap(pack, "grid", (struct Args){2, {"128", "9"}}, true);
    EXPECT(r && strstr(r, "outside the addresses"));
    free(r);
    EXPECT(peek(0xCC73) == 2);
    gbaduo_script_set_write_ranges(NULL, NULL, -1);
}

int main(int argc, char** argv) {
    if (argc > 1) packsRoot = argv[1];
    super_metroid();
    secret_of_mana();
    secret_of_mana_edits();
    donkey_kong_country_2();
    printf("snes packs: %d checks, %d failed\n", checks, failures);
    return failures ? 1 : 0;
}
