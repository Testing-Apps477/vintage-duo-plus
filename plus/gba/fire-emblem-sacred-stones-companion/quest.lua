-- QUEST data: the story chapters of each route (Story 3/4) and the RetroAchievements that can be missed (Missables
-- 4/4, and the ones in this chapter on Chapter 1/4). The set is RetroAchievements game 2482 (114 achievements),
-- checked 2026-12-18; only the ones that can be lost for good are here (recruits, rewards for keeping villages or green
-- units, arena wins, secret shops, 5-turn clears, Difficult mode, the desert's buried items, Myrrh's level). Chapter
-- facts: fireemblemwiki.org. Chapters are told apart by their title (letters only, as hints.lua's keys).

local Q = {}

-- n: the number shown ("10" for Ch.10), key: the title as hints.lua's keys, goal: short, story: one plain line.
local function ch(n, key, name, goal, story) return { n = n, key = key, name = name, goal = goal, story = story } end

Q.common = {
  ch("Prologue", "thefallofrenais", "The Fall of Renais", "Defeat O'Neill", "Grado invades Renais. Seth gets Princess Eirika out of the castle."),
  ch("1", "escape", "Escape!", "Seize the gate", "Eirika and Seth flee towards Frelia."),
  ch("2", "theprotected", "The Protected", "Defeat all bandits", "Bandits raid a village near the border of Renais."),
  ch("3", "thebanditsofborgo", "The Bandits of Borgo", "Seize the throne", "Clear the bandits out of Borgo Ridge on the way to Frelia."),
  ch("4", "ancienthorrors", "Ancient Horrors", "Defeat all monsters", "Monsters rise from the Za'albul Marsh."),
  ch("5", "theempiresreach", "The Empire's Reach", "Defeat Saar", "Grado troops catch up with Eirika at Serafew."),
  ch("5x", "unbrokenheart", "Unbroken Heart", "Seize the gate", "Prince Ephraim holds out against Grado in its own lands."),
  ch("6", "victimsofwar", "Victims of War", "Defeat Novala", "Grado soldiers terrorise the people of Grado."),
  ch("7", "watersiderenvall", "Waterside Renvall", "Seize the gate", "Take back Renvall from Grado."),
  ch("8", "itsatrap", "It's a Trap!", "Seize the throne", "Eirika reaches Ephraim at Fort Renvall."),
}
Q.eirika = {
  ch("9", "distantblade", "Distant Blade", "Defeat all enemies", "Eirika sails for Jehanna; pirates and Grado wait at the coast."),
  ch("10", "revoltatcarcino", "Revolt at Carcino", "Seize the gate", "Carcino's council has turned on Frelia. Stop Pablo."),
  ch("11", "creepingdarkness", "Creeping Darkness", "Defeat all enemies", "Monsters attack near Port Kiris on the way to Rausten."),
  ch("12", "villageofsilence", "Village of Silence", "Defeat all enemies", "Monsters gather near Caer Pelyn."),
  ch("13", "hamillcanyon", "Hamill Canyon", "Defeat Aias or survive", "Grado's knights block the canyon to Jehanna."),
  ch("14", "queenofthewhitedunes", "Queen of the White Dunes", "Seize the throne", "Free Jehanna Hall and its queen."),
}
Q.ephraim = {
  ch("9", "fortrigwald", "Fort Rigwald", "Seize the throne", "Ephraim storms Fort Rigwald, deep in Grado."),
  ch("10", "turningtraitor", "Turning Traitor", "Protect Duessel", "General Duessel stands against his own empire."),
  ch("11", "phantomship", "Phantom Ship", "Defeat all enemies", "Monsters board Ephraim's ship at sea."),
  ch("12", "landingattaizel", "Landing at Taizel", "Defeat the boss", "Ephraim lands at Taizel, overrun by monsters."),
  ch("13", "fluorsparsoath", "Fluorspar's Oath", "Defeat all enemies", "Selena guards the road to the Grado capital."),
  ch("14", "fatherandson", "Father and Son", "Seize the throne", "Ephraim reaches Grado Keep and its emperor."),
}
Q.late = {
  ch("15", "scorchedsand", "Scorched Sand", "Defeat all enemies", "The twins meet again in the Jehanna desert."),
  ch("16", "ruledbymadness", "Ruled by Madness", "Seize the throne", "Back home to free Renais Castle."),
  ch("17", "riverofregrets", "River of Regrets", "Defeat Lyon", "Lyon waits at the river near Grado."),
  ch("18", "twofacesofevil", "Two Faces of Evil", "Defeat all enemies", "On to the last Sacred Stone in Grado."),
  ch("19", "lasthope", "Last Hope", "Protect Mansel or defeat Riev", "Rausten's capital is under attack."),
  ch("20", "darklingwoods", "Darkling Woods", "Seize the gate", "Into the Darkling Woods, where the Demon King waits."),
  ch("Final", "sacredstone", "Sacred Stone", "Defeat the Demon King", "The last battle at the Dark Temple."),
}

-- The chapters of a route, in order. mode: 2 Eirika, 3 Ephraim, anything else before the split.
function Q.route(mode)
  local out = {}
  for _, c in ipairs(Q.common) do out[#out + 1] = c end
  local branch = mode == 3 and Q.ephraim or mode == 2 and Q.eirika or nil
  if branch then for _, c in ipairs(branch) do out[#out + 1] = c end end
  for _, c in ipairs(Q.late) do out[#out + 1] = c end
  return out
end

-- Which branch a chapter belongs to: "eirika", "ephraim" or nil (both routes).
Q.branchOf = {}
for _, c in ipairs(Q.eirika) do Q.branchOf[c.key] = "eirika" end
for _, c in ipairs(Q.ephraim) do Q.branchOf[c.key] = "ephraim" end

-- Missable achievements. kind: recruit (who: names, any one per chapter key in at), greens (all green units on the map
-- must live), villages (every village visited), arena (win one battle), shop (buy in the secret shop: needs a Member
-- Card), turns (clear in 5 turns), difficult, desert, myrrh, mila. at: the chapter keys where it can be earned.
-- tag: the short label on Chapter 1/4.
Q.list = {
  { id = "ross", name = "The Great Garcia", kind = "recruit", at = { "theprotected" }, who = { "Ross", "Garcia" }, tag = "RECRUIT",
    what = "Ross and Garcia", hint = "Talk to Ross with Eirika, then to Garcia with Ross." },
  { id = "colm", name = "Thief from Renais", kind = "recruit", at = { "thebanditsofborgo" }, who = { "Colm" }, tag = "RECRUIT",
    what = "Colm", hint = "He comes down the stairs on turn 2. Talk to him with Neimi." },
  { id = "lute", name = "Monk Watcher", kind = "recruit", at = { "ancienthorrors" }, who = { "Lute" }, tag = "RECRUIT",
    what = "Lute", hint = "Visit the southern village." },
  { id = "joshua", name = "Wandering Swordsman", kind = "recruit", at = { "theempiresreach" }, who = { "Joshua" }, tag = "RECRUIT",
    what = "Joshua (enemy)", hint = "Talk to him with Natasha. Don't let anyone else fight him." },
  { id = "fyt1", name = "For Your Troubles I", kind = "villages", at = { "theempiresreach" }, villages = 4, tag = "VILLAGES",
    what = "Guiding Ring", hint = "Visit all four villages before the Brigands reach them." },
  { id = "glad1", name = "Magvellian Gladiator I", kind = "arena", at = { "theempiresreach" }, tag = "ARENA",
    what = "Win one arena battle", hint = "Win one battle in this chapter's arena. A loss there is a death; you can give up with B." },
  { id = "fyt2", name = "For Your Troubles II", kind = "greens", at = { "victimsofwar" }, tag = "PROTECT",
    what = "Orion's Bolt", hint = "Keep every green civilian alive. Bael goes for them around turn 8: block him with Vanessa or Seth." },
  { id = "oath", name = "A Knight's Oath", kind = "difficult", at = { "itsatrap" }, tag = "DIFFICULT",
    what = "Clear Ch.8 on Difficult", hint = "Only on Difficult mode." },
  { id = "amelia", name = "The Orphan of Grado", kind = "recruit", at = { "distantblade", "fortrigwald" }, who = { "Amelia" }, tag = "RECRUIT",
    what = "Amelia (enemy)", hint = "Talk to her with Franz or your lord. In Ch.9 on Eirika's route she leaves around turns 10-12." },
  { id = "fyt3", name = "For Your Troubles III", kind = "villages", at = { "distantblade" }, villages = 2, tag = "VILLAGES",
    what = "Angelic Robe", hint = "Visit both villages before the pirates destroy them." },
  { id = "frelia", name = "The Gang of Frelia", kind = "recruit", at = { "revoltatcarcino" }, who = { "Innes", "Gerik", "Tethys" }, all = true,
    tag = "RECRUIT", what = "Innes, Gerik and Tethys",
    hint = "Talk to Innes with Eirika or Tana, then Gerik with Innes or Tethys, and Tethys with Gerik or Innes. If Gerik or Tethys falls, the other leaves." },
  { id = "marisa", name = "The Crimson Flash", kind = "recruit", at = { "revoltatcarcino", "landingattaizel" }, who = { "Marisa" }, tag = "RECRUIT",
    what = "Marisa (enemy)", hint = "Talk to her with Gerik (Eirika's route) or Ewan (Ephraim's route)." },
  { id = "glad2", name = "Magvellian Gladiator II", kind = "arena", at = { "revoltatcarcino" }, tag = "ARENA",
    what = "Win one arena battle", hint = "Win one battle in this chapter's arena." },
  { id = "rausten", name = "Princess and Axe of Rausten", kind = "recruit", at = { "creepingdarkness", "phantomship" }, who = { "L'Arachel", "Dozla" },
    all = true, tag = "RECRUIT", what = "L'Arachel and Dozla", hint = "Talk to L'Arachel with your lord, then to Dozla with L'Arachel." },
  { id = "ewan", name = "Pupil of Saleh", kind = "recruit", at = { "villageofsilence", "landingattaizel" }, who = { "Ewan" }, tag = "RECRUIT",
    what = "Ewan", hint = "Eirika's route: visit the southern house. Ephraim's route: visit the northern village." },
  { id = "cormag", name = "Aloof Lanceman", kind = "recruit", at = { "hamillcanyon", "turningtraitor" }, who = { "Cormag" }, tag = "RECRUIT",
    what = "Cormag (enemy)", hint = "Eirika's route: talk with Eirika or Tana once he arrives on turn 5. Ephraim's route: talk with Duessel or Tana." },
  { id = "aias", name = "Assaulting Aias", kind = "turns", at = { "hamillcanyon" }, tag = "5 TURNS",
    what = "Clear in 5 turns", hint = "Defeat Aias by turn 5, after Cormag has joined (he arrives on turn 5)." },
  { id = "duessel", name = "Lance Instructor", kind = "recruit", at = { "turningtraitor" }, who = { "Duessel" }, tag = "RECRUIT",
    what = "Duessel", hint = "Talk to him with Ephraim." },
  { id = "fyt4", name = "For Your Troubles IV", kind = "greens", at = { "turningtraitor" }, tag = "PROTECT",
    what = "Knight Crest", hint = "Keep all of Duessel's green cavalry alive." },
  { id = "beran", name = "Breaking Beran", kind = "turns", at = { "turningtraitor" }, tag = "5 TURNS",
    what = "Clear in 5 turns", hint = "Defeat Beran by turn 5." },
  { id = "glad3", name = "Magvellian Gladiator III", kind = "arena", at = { "landingattaizel" }, tag = "ARENA",
    what = "Win one arena battle", hint = "Win one battle in Taizel's arena." },
  { id = "rennac", name = "Rich Merchant", kind = "recruit", at = { "queenofthewhitedunes", "fatherandson" }, who = { "Rennac" }, tag = "RECRUIT",
    what = "Rennac (enemy)", hint = "Talk to him with L'Arachel (free) or your lord (9980G). He carries a Member Card." },
  { id = "shop1", name = "Desert Discounter", kind = "shop", at = { "queenofthewhitedunes" }, tag = "SHOP",
    what = "Buy in the secret shop", hint = "Jehanna Hall hides a secret shop. Stand on it with a unit carrying a Member Card and buy something." },
  { id = "shop2", name = "Empire Emporium", kind = "shop", at = { "fatherandson" }, tag = "SHOP",
    what = "Buy in the secret shop", hint = "Grado Keep hides a secret shop. Stand on it with a unit carrying a Member Card and buy something." },
  { id = "dutiful", name = "The Dutiful Son", kind = "difficult", at = { "queenofthewhitedunes" }, tag = "DIFFICULT",
    what = "Eirika's Ch.14 on Difficult", hint = "Only on Difficult mode." },
  { id = "caveat", name = "Caveat Emperor", kind = "difficult", at = { "fatherandson" }, tag = "DIFFICULT",
    what = "Ephraim's Ch.9-14 on Difficult", hint = "Only on Difficult mode." },
  { id = "rng", name = "RNG Superstar", kind = "desert", at = { "scorchedsand" }, tag = "DESERT",
    what = "All 9 buried items", hint = "Nine items are buried in the sand. Units find them by waiting on the right tile (luck + 1% a turn; thieves always). Bring Colm or Rennac." },
  { id = "myrrh", name = "The Real Easy Mode", kind = "myrrh", at = { "ruledbymadness" }, tag = "MYRRH",
    what = "Myrrh to LV15", hint = "Get Myrrh to level 15 before Ch.16 ends." },
  { id = "fyt5", name = "For Your Troubles V", kind = "greens", at = { "riverofregrets" }, tag = "PROTECT",
    what = "Rescue staff", hint = "Keep all four river folk alive." },
  { id = "syrene", name = "Graceful Syrene", kind = "recruit", at = { "riverofregrets" }, who = { "Syrene" }, tag = "RECRUIT",
    what = "Syrene (green)", hint = "Talk to her with Vanessa, Tana or Innes." },
  { id = "fyt6", name = "For Your Troubles VI", kind = "greens", at = { "lasthope" }, tag = "PROTECT",
    what = "Light Brand", hint = "Keep Mansel's Rausten knights alive." },
  { id = "riev", name = "Rushing Riev", kind = "turns", at = { "lasthope" }, tag = "5 TURNS",
    what = "Clear in 5 turns", hint = "Defeat Riev by turn 5." },
  { id = "shop3", name = "Orthodoxy Outlet", kind = "shop", at = { "lasthope" }, tag = "SHOP",
    what = "Buy in the secret shop", hint = "Rausten Court hides a secret shop. Stand on it with a Member Card and buy something." },
  { id = "stone", name = "The Sacred Stone", kind = "difficult", at = { "sacredstone" }, tag = "DIFFICULT",
    what = "Beat the game on Difficult", hint = "Only on Difficult mode." },
  { id = "mila", name = "Mila's Favor", kind = "mila", at = {}, tag = "EVERYONE",
    what = "Everyone recruited, no one lost", hint = "Recruit every character and finish without losing anyone." },
}

-- On UNIT, MAP and the warning bar: who talks to whom (by the recruit's name, letters only).
Q.talk = {
  ross = "talk with Eirika", garcia = "talk with Ross", colm = "talk with Neimi", joshua = "talk with Natasha",
  amelia = "talk with Franz or your lord", innes = "talk with Eirika or Tana", gerik = "talk with Innes or Tethys",
  tethys = "talk with Gerik or Innes", marisa = "talk with Gerik or Ewan", larachel = "talk with your lord",
  dozla = "talk with L'Arachel", cormag = "talk with Eirika, Tana or Duessel", duessel = "talk with Ephraim",
  rennac = "talk with L'Arachel (free)", syrene = "talk with Vanessa, Tana or Innes",
}

return Q
