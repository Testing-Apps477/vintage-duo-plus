-- Spoiler-free chapter hints for CHAPTER NOTES on the Status page. Each chapter has a few rows: a heading, a short
-- answer that gives nothing away ("Yes", "Hidden on this map"), and the details, which stay hidden until the player
-- taps that row. Written from the chapter pages of fe7.triangleattack.com and fireemblemwiki.org (Secret Shop), checked
-- 2026-12-06. Turn numbers are the turns the enemies appear on. Chapters are found by their name (the game's chapter
-- title, without the number), so they match in every tale; the two Four-Fanged Offense and Pale Flower of Darkness
-- maps are told apart by their boss.

local H = {}

local R, J, S, G, W = "REINFORCEMENTS", "RECRUITS", "SECRET SHOP", "SIDE CHAPTER", "WATCH OUT"
local NONE = "None"

local function row(label, short, detail) return { label = label, short = short, detail = detail or "" } end
local function none(label) return { label = label, short = NONE, detail = "" } end

H.chapters = {
  agirlfromtheplains = { none(R), none(J), none(S), none(G) },
  footstepsoffate = { none(R), row(J, "Joining you at the start"), none(S), none(G) },
  swordofspirits = { none(R), none(J), none(S), none(G),
    row(W, "Visit the houses first", "In Normal mode the houses must be visited before the map opens up. One house hints at the breakable west wall, the only way for Sain and Kent to reach the boss.") },
  bandofmercenaries = { none(R), row(J, "Someone nearby can join", "Wil: visit the southern village (he also joins by himself on turn 3). The northern village gives 2000G."), none(S), none(G) },
  inoccupationsshadow = { row(R, "Yes", "Turns 3-7: a Brigand from the southwest corner and a Mercenary from the northeast corner. Defeating the boss doesn't stop them."),
    row(J, "An enemy can be talked over", "Dorcas: talk to him with Lyn."), none(S), none(G),
    row(W, "Protect someone", "Natalie must survive for 7 turns.") },
  beyondtheborders = { none(R), row(J, "Two can join", "Serra: talk with Lyn. Erk: talk to Serra with Lyn."), none(S), none(G) },
  bloodofpride = { none(R), row(J, "Someone nearby can join", "Matthew: visit the northern village. The central village gives a Door Key."), none(S), none(G),
    row(W, "Chests", "Central chest: Angelic Robe. Northeast chest: Armorslayer.") },
  siblingsabroad = { none(R), none(J), none(S),
    row(G, "One can be unlocked here", "Finish in 15 turns or fewer to unlock The Black Shadow.") },
  theblackshadow = { row(R, "Yes", "Turn 3: a Soldier from the central room's stairs. Turn 4: a Mage and a Shaman from the northwest room's stairs."),
    none(J), none(S), row(G, "This is one", "Unlocked by finishing Siblings Abroad in 15 turns or fewer."),
    row(W, "Thieves", "An enemy Thief carries a Lockpick. The chest holds a Hammer.") },
  vortexofstrategy = { row(R, "Yes", "Turns 3 and 4: two Soldiers from the southwest forts."), none(J), none(S), none(G) },
  agrimreunion = { row(R, "Yes, from the forts", "Turns 1-4: a Soldier (northwest fort) and a Brigand (southwest fort). Turns 1-3: a Cavalier (forest fort) and a Brigand (central mountain fort). Turns 1-2: an Archer (northeast fort) and a Brigand (right mountain fort)."),
    row(J, "Joining you at the start"), none(S), none(G), row(W, "Fog", "Fog of war from turn 2. The village gives a Torch.") },
  thedistantplains = { row(R, "Yes", "Turns 5-9: a Cavalier from the fort closest to the castle."), none(J), none(S), none(G) },
  takingleave = { none(R), row(J, "More join on turn 2", "Dorcas and Bartre join by themselves at the start of turn 2."), none(S), none(G) },
  anotherjourney = { none(R), none(J), none(S), none(G), row(W, "A chest", "The chest holds a Red Gem.") },
  birdsofafeather = { none(R), none(J), none(S), none(G) },
  insearchoftruth = { row(R, "Yes", "Turns 2-4: a Brigand from the fort near Guy's start. Turns 5-6: a Soldier and an Archer from the southern forts. Turns 6-8: a Cavalier (Soldier in Eliwood's tale) from the fort near the castle. Turn 7: a Pegasus Knight from there."),
    row(J, "An enemy can be talked over", "Guy: talk to him with Matthew."), none(S),
    row(G, "One can be unlocked here", "Visit the northwestern village to unlock The Peddler Merlinus.") },
  thepeddlermerlinus = { row(R, "Yes, until the boss falls", "Near the boss (northwest forts): a Nomad and a Myrmidon on turns 1, 2, 5 and 6, a Mage and a Mercenary on turn 4. Southeast forts: a Brigand and a Nomad on turns 3 and 4. Defeating the boss stops them."),
    none(J), none(S), row(G, "This is one", "Unlocked by visiting the northwestern village in In Search of Truth."),
    row(W, "Protect someone", "Merlinus must survive 7 turns. Fog of war.") },
  falsefriends = { row(R, "Yes, until the boss falls", "Turns 1, 2, 5: a Pirate from the southern fort. Turns 1-3: a Brigand from the northwest mountains. Turns 4 and 6: two Pegasus Knights from the southeast forts."),
    row(J, "Two can join", "Erk: talk to him with Serra or Priscilla. Priscilla: visit the southern village before it's destroyed."), none(S), none(G),
    row(W, "Villages can be destroyed", "Brigands can raze the southern village (Priscilla). Rain starts on turn 5. The northern village gives an Iron Blade.") },
  talonsalight = { row(R, "Yes, until the boss falls", "Turns 2-5: Fighters from the northwest. Turns 3-4: a Myrmidon and a Mercenary from the south. Turns 4-7: two Cavaliers near the boss's start."),
    none(J), none(S), none(G),
    row(W, "Defend the throne", "Hold the throne for 7 turns. Chests: Silver Axe (left), Mend (right). A Mercenary carries a Door Key to steal.") },
  noblelady = { row(R, "Yes, until the boss falls", "Turns 2-4: a Brigand by the southwest lake. Turns 4-6: a Mercenary and a Cavalier from the forts near the castle. Turns 5-6: a Brigand from the southeast corner. Turns 9-13: two Cavaliers near your start."),
    row(J, "Joining you at the start"), none(S), none(G),
    row(W, "Villages", "Western village: Red Gem. Southern village: Heavy Spear.") },
  whereaboutsunknown = { row(R, "Yes, until the boss falls", "Turns 4-5: a Thief from the locked room's stairs. Turns 7-10: a Cavalier and a Nomad from the southwest corner. Turns 8-12: an Archer from the locked room's stairs."),
    row(J, "Two can join", "Raven: talk to him with Priscilla. Lucius: talk to him with Raven."), none(S),
    row(G, "One can be unlocked here", "Keep at least one of the green Soldiers alive to unlock The Port of Badon."),
    row(W, "Chests", "South: Unlock, Hero Crest. North: Knight Crest, Silver Sword. The more green Soldiers survive, the better the reward at the end.") },
  theportofbadon = { row(R, "Yes", "Turn 2: Damian with a Cavalier, a Nomad and a Troubadour near the arena."),
    row(J, "Someone nearby can join", "Canas: visit the village closest to the Inn."), none(S),
    row(G, "This is one", "Unlocked by keeping a green Soldier alive in Whereabouts Unknown."),
    row(W, "Don't attack Fargus", "Attacking Fargus loses the chapter. Villages: Short Bow (middle), Lancereaver (northwest), Devil Axe (southeast), Sleep (west).") },
  pirateship = { row(R, "Yes, many", "From the eastern ship (turns 3, 5, 10), Shamans near the boss (turns 3-6, 9), Pegasus Knights from the south and east edges (turns 4, 6, 9), from a southern bridge (turns 7, 9-11) and from the western ship's stairs (turn 10)."),
    none(J), none(S), none(G),
    row(W, "Survive or rout", "Survive 11 turns or defeat Zoldam. Zoldam can be stolen from: Speedwings (Normal), Guiding Ring (Hard).") },
  thedreadisle = { row(R, "Yes", "Turns 2-6: a Pirate near the northwest corner. Turns 3-6: a Pegasus Knight from the northeast corner and a Nomad from the southeast corner."),
    row(J, "Someone here can join", "Fiora: talk to her with Florina."), none(S),
    row(G, "One can be unlocked here", "Finish in 15 turns or fewer to unlock Imprisoner of Magic."),
    row(W, "A thief runs", "Fog of war. A Thief with a Torch staff runs for the southeast edge. Uhai drops Orion's Bolt.") },
  imprisonerofmagic = { row(R, "Yes", "Turns 1-2: a Brigand from the southwest corner. Turn 3 (or when Aion falls): Kishuna with two Snipers and two Knights at the fort near the gate. Turns 8-12: two Mages from the forts near your start."),
    none(J), none(S),
    row(G, "This is one, and it leads to another", "Unlocked by finishing The Dread Isle in 15 turns. In Hector's tale, defeating Kishuna here (with Nils at level 7+ from Lyn's tale) unlocks A Glimpse in Time."),
    row(W, "Ruins", "Visiting the ruins gives the Goddess Icon.") },
  aglimpseintime = { none(R), none(J), none(S),
    row(G, "This is one", "Hector's tale only: Kishuna defeated in Imprisoner of Magic and Nils at level 7+ in Lyn's tale."),
    row(W, "Thieves and fog", "Fog of war. Enemy Thieves carry a Chest Key, a Lockpick and a Door Key. Chests: Talisman (north), Eclipse and Dragonshield (south).") },
  dragonsgate = { row(R, "Yes, until the boss falls", "From turn 2 near the northwest corner (Fighters, and a Thief from the southeast stairs), then Knights on odd turns 15-25 and Mages on even turns 16-24."),
    row(J, "An enemy can be talked over", "Legault: talk to him with the main lord or Lyn."),
    row(S, "Two hidden on this map", "One in the lone forest tile in the bottom-right corner (Killer weapons, Elixir, keys). One top-left, at the right end of the grass strip between the throne room and the two-chest room (blades, Physic, Unlock)."),
    none(G),
    row(W, "Thieves go for chests", "Legault and enemy Thieves head for the eastern chests (Guiding Ring, Barrier). A reinforcement Thief carries a Member Card to steal.") },
  newresolve = { row(R, "Yes", "Turns 4-5: a Brigand from the northeast. Then from the east edge: Monks (turn 5), Wyvern Riders (turns 6-8, 9-12), Knights (turns 7-10)."),
    row(J, "Joining you at the start"), none(S), none(G),
    row(W, "Fog and villages", "Fog of war. Villages: Restore (near your start), Light Rune (southwest), Elysian Whip (northeast), Wyrmslayer (southeast). Oleg has a Hero Crest to steal.") },
  kinshipsbond = { row(R, "Yes, many", "Turn 2: green units in the northeast room. Turns 2-4: from the south edge. Turns 3, 4, 7, 8: a Cavalier from the left edge and a Nomad near the boss. Turns 4-5 and 7-9: Wyvern Riders and more from the edges."),
    row(J, "Two can join", "Rath: talk to him with Lyn. Heath: talk to him with a lord or Ninian."),
    row(S, "Hidden on this map", "Top-left: the upper-left corner of the upper-left wooden-floored room, left of the pillar."),
    none(G),
    row(W, "Protect someone", "Protect Nils for 11 turns or defeat Eubans. Fighters with Door Keys open doors. Chests: 10000G (left), Brave Axe (right).") },
  livinglegend = { row(R, "Yes", "Turns 2-5: Wyvern Riders from the west and south edges. Turns 4-6: a Mage from the northwest fort. Turns 6-8: two Shamans from the west edge. The bosses don't stop them."),
    row(J, "Someone arrives who can join", "Hawkeye appears on turn 2: talk to him with the main lord."), none(S),
    row(G, "One can be unlocked here", "Recruit Hawkeye and earn 700+ EXP in total this chapter to unlock Genesis. The next main chapter's map also depends on your lords' combined levels (50 or more, or less)."),
    row(W, "Hidden in the sand", "Protect Pent. Items are buried in the sand: Hero Crest, Light Brand, Filla's Might, Eclipse, Ocean Seal, Body Ring.") },
  genesis = { row(R, "Yes", "Turns 6-10: a Mage (northwest stairs) and a Shaman (northeast stairs). Attacking Kishuna or opening his door brings a group from the central room's stairs."),
    none(J), none(S), row(G, "This is one", "Unlocked by recruiting Hawkeye and earning 700+ EXP in Living Legend. The next map also depends on your lords' combined levels."),
    row(W, "Chests", "Berserk (southeast), Secret Book (center), Silver Blade (southwest). Afa's Drops at the end.") },
  fourfangedlloyd = { row(R, "Yes, many", "Myrmidons near the castle (turns 2-10), Brigands (turns 3-6), Wyvern Riders from the northwest (turns 4, 6, 7), Monks from the forts near your start and along the west edge."),
    row(J, "Someone here can join", "Wallace (green): talk to him with Lyn, Kent, Sain, Florina or Wil."),
    row(S, "Hidden on this map", "Center-left: the single plains tile inside the forest, just below the cliff south of the castle."),
    none(G), row(W, "Fog", "Fog of war. Villages: Silence (north), Earth Seal (south). There's an arena.") },
  fourfangedlinus = { row(R, "Yes, many", "Turns 4-5: Wyvern Riders and Pirates from the east edge. Turns 5-6: Mercenaries from the north. Then Wyvern Riders from the northeast and the east up to turn 18."),
    row(J, "An enemy can be talked over", "Geitz: talk to him with Dart."),
    row(S, "Hidden on this map", "Center-right: the only forest tile on the right-most island in the lake."),
    none(G), row(W, "Villages", "Orion's Bolt (northwest), Silence (center), Earth Seal (southeast). There's an arena.") },
  crazedbeast = { row(R, "Yes", "Turns 2-5: Cavaliers from the north forts. Turns 2-3: a Pirate from the southeast. Turns 5-7 and 9-12: Pegasus Knights from the northeast. Entering the castle areas also brings enemies."),
    row(J, "Someone arrives who can join", "Farina arrives on turn 5 and talks to Hector on the green phase: she joins for 20000G, so keep the gold."),
    none(S), none(G), row(W, "Three gates", "Put a unit on each gate to win. The bosses don't stop reinforcements. The village gives an Elysian Whip.") },
  unfulfilledheart = { row(R, "Yes, many Wyverns", "Wyvern Riders from the map's corners on turns 2-5 and 7-10, more near Vaida on turn 9, and two Shamans near the vendor on turn 4."),
    none(J), none(S),
    row(G, "Decides the next map", "The next chapter's map depends on who has more EXP: Serra, Erk, Lucius and Priscilla, or Dorcas, Bartre, Guy and Raven."),
    row(W, "Survive", "Survive 11 turns. The village gives Hammerne.") },
  paleflowerkenneth = { row(R, "Yes", "Wyvern Riders from the northwest room (turns 2-5) and near your start (6-8), Thieves from the northwest room (4, 5, 8, 9), Archers, Brigands and Myrmidons from the stairs. Turn 10: see recruits."),
    row(J, "Someone arrives on turn 10", "Defeat at least two of the three promoted enemies before turn 10 and Karel (green) arrives: talk to him with the main lord or Lyn. Otherwise Harken arrives as an enemy: talk to him with Eliwood, Hector, Marcus, Lowen, Oswin or Isadora."),
    none(S), none(G), row(W, "Thieves", "Thieves come for the chests: Guiding Ring (top-left), Blue Gem (middle), Talisman (bottom-right).") },
  paleflowerjerme = { row(R, "Yes, many", "Nomads from the northeast room (turns 3, 4, 9, 10), Falcon Knights from the southeast (6-8), Wyverns from the northwest (7, 8, 14, 15), Paladins and Cavaliers from the northeast room (13, 14, 18, 19). Turn 10: see recruits."),
    row(J, "Someone arrives on turn 10", "Open 4 or more doors before turn 10 and Karel (green) arrives in the southwest: talk to him with the main lord or Lyn. Otherwise Harken arrives as an enemy: talk to him with Eliwood, Hector, Marcus, Lowen, Oswin or Isadora."),
    none(S), none(G), row(W, "Chests", "Talisman (north), White Gem and Bolting (center), Hero Crest (south). Jerme drops the Light Brand.") },
  battlebeforedawn = { row(R, "Yes, many", "A Thief from the stairs above the western chests (turns 2-5), big groups from the southwest (turns 4-8), Shamans and Mages from the west (to turn 14)."),
    row(J, "Someone here can join", "Nino (green): talk to her with the main lord or Lyn."), none(S),
    row(G, "One can be unlocked here", "Recruit Nino, have her talk to Jaffar, and keep both alive to unlock Night of Farewells."),
    row(W, "Protect someone", "Protect Zephiel for 15 turns. Fog of war. Thieves go for the chests: Boots, Brave Lance (west), Rescue, Delphi Shield (east).") },
  valorousroland = { none(R), none(J), none(S), none(G), row(W, "Fire traps", "Fire tiles deal 10 damage to a unit that ends its turn on them.") },
  nightoffarewells = { row(R, "Yes, until the boss falls", "From the north stairs (turns 2-4), the southwest stairs (3-8), then the south and northwest stairs (turns 10-16)."),
    none(J), none(S), row(G, "This is one", "Unlocked by recruiting Nino, having her talk to Jaffar, and keeping both alive in Battle Before Dawn."),
    row(W, "Moving bridges", "Bridges appear and vanish. Chests: Fenrir, Thor's Ire, Recover (northeast), Speedwings (south).") },
  cogofdestiny = { row(R, "When you step in", "Four areas each send enemies 4 times, starting after a unit ends its turn inside: under the throne room, southeast of it, the northeast forts, and the southeast."),
    row(J, "An enemy can be talked over", "Vaida: talk to her with the main lord."), none(S), none(G),
    row(W, "Last chance", "Ninian's last map before Nils takes over. The village gives a Warp staff.") },
  theberserker = { none(R), none(J), none(S), none(G),
    row(W, "Poison traps", "Hidden traps in the walls poison a unit that ends its turn in front of them. Chests: Wolf Beil (northeast), Pure Water (south), Elixir (southwest).") },
  sandsoftime = { row(R, "Yes, until the boss falls", "From turn 2 to 11: the northeast stairs, the south (Thieves, Generals, Knights, Snipers, Wyverns), the southeast and the east."),
    none(J), row(S, "Hidden on this map", "Bottom-left: the 2x2 plains outside the castle walls. You need Warp to reach it."),
    row(G, "One always follows", "Battle Preparations comes next."),
    row(W, "Defend the throne", "Hold the throne for 11 turns. Chests: Dragonshield, White Gem (north), Body Ring (south).") },
  battlepreparations = { none(R), row(J, "Someone may join", "Karla: talk to her with Bartre once he is promoted and level 5 or higher."), none(S), none(G) },
  victoryordeath = { row(R, "Yes, many", "Timed groups from turn 2 to 35 around the map, plus four areas that send enemies when you enter them."),
    row(J, "Someone can join, on a timer", "Renault: visit the northwestern ruins within 11 turns."),
    row(S, "Hidden on this map", "Very top-right: the single plains tile between the forest and the thicket."),
    row(G, "One can be unlocked here", "Hector's tale: finish in 20 turns or fewer to unlock The Value of Life."),
    row(W, "Ruins", "Southeast ruins: Talisman. Central ruins: Set's Litany.") },
  thevalueoflife = { row(R, "Yes", "Berserkers from the stairs on turns 2-9 and 12-17, and more if Kishuna's door is opened."),
    none(J), none(S), row(G, "This is one", "Hector's tale: finish Victory or Death in 20 turns or fewer."),
    row(W, "Chests", "Runesword (west), Fortify (east).") },
  light = { row(R, "The rooms open in turn", "One sealed room opens on each of turns 1-6. Nergal's room opens once all six are cleared."),
    none(J), none(S), none(G) },
}

-- names as the game spells them -> keys above (spaces, case and punctuation removed)
local function norm(s) return (s or ""):lower():gsub("[^%a]", "") end

local ALIASES = { nobleladyofcaelin = "noblelady", fourfangedoffense = "fourfanged", paleflowerofdarkness = "paleflower" }

-- [title]: the game's chapter title. [bosses]: names of the enemies on the map (to tell the twin maps apart).
function H.find(title, bosses)
  local t = norm(title)
  local best, bestLen
  for key in pairs(H.chapters) do
    if t:find(key, 1, true) and (not bestLen or #key > bestLen) then best, bestLen = key, #key end
  end
  if best then return H.chapters[best], best end
  for long, short in pairs(ALIASES) do
    if t:find(long, 1, true) then
      if short == "fourfanged" then
        local k = (bosses.linus and not bosses.lloyd) and "fourfangedlinus" or "fourfangedlloyd"
        if bosses.lloyd or bosses.linus then return H.chapters[k], k end
        return nil
      elseif short == "paleflower" then
        local k = (bosses.jerme and not bosses.kenneth) and "paleflowerjerme" or "paleflowerkenneth"
        if bosses.kenneth or bosses.jerme then return H.chapters[k], k end
        return nil
      else
        return H.chapters[short], short
      end
    end
  end
  return nil
end

H.norm = norm
return H
