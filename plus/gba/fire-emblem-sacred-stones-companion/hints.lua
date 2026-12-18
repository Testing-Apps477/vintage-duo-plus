-- Spoiler-free chapter hints for CHAPTER NOTES on the Quest tab. Each chapter has a few rows: a heading, a short
-- answer that gives nothing away ("Yes", "Someone can join"), and the details, which stay hidden until the player
-- taps that row. Written from the chapter pages of fireemblemwiki.org, checked 2026-12-18. Turn numbers are the
-- turns the enemies appear on. Chapters are found by their name (the game's chapter title without the number), so
-- they match on both routes.

local H = {}

local R, J, S, T, W = "REINFORCEMENTS", "RECRUITS", "SECRET SHOP", "TREASURE", "WATCH OUT"
local NONE = "None"

local function row(label, short, detail) return { label = label, short = short, detail = detail or "" } end
local function none(label) return { label = label, short = NONE, detail = "" } end

H.chapters = {
  thefallofrenais = { row(R, "Yes", "When Eirika moves next to Seth, more soldiers arrive."), none(J), none(T),
    row(W, "Defeat O'Neill", "Seth is far stronger than everyone else here. Let Eirika land the kills for experience.") },
  escape = { row(R, "Yes", "Once Eirika reaches the fort's column: 2 Fighters and a Soldier from the southeast."),
    row(J, "More join as you go", "Franz and Gilliam join on turn 2. Vanessa and Moulder join at the end."), none(S), none(T) },
  theprotected = { row(R, "Yes", "Turn 3: 2 Brigands north of the southern village."),
    row(J, "Two can join", "Ross: talk to him with Eirika. Garcia: talk to him with Ross."), none(S),
    row(T, "Three villages", "Northwest: Red Gem. Northeast: Elixir. South: Pure Water."),
    row(W, "The boss moves", "Bone leaves his spot and comes for you.") },
  thebanditsofborgo = { none(R),
    row(J, "Someone can join", "Colm appears on turn 2 from the stairs. Talk to him with Neimi."), none(S),
    row(T, "Four chests", "South: Javelin. North row: Iron Lance (left), Hand Axe (middle), Iron Sword (right). Brigands drop a Door Key and a Chest Key."),
    row(W, "Enemy thief", "An enemy Thief goes for the chests. Steal: Pure Water (Brigand), Antitoxin (Mercenary).") },
  ancienthorrors = { row(R, "Yes", "Turn 2: 3 Bonewalkers from the east. 4 Revenants from the northwest once you pass the snag."),
    row(J, "Someone can join", "Lute: visit the southern village (she also joins at the end if you don't)."), none(S),
    row(T, "A village", "Northern village: Iron Axe.") },
  theempiresreach = { row(R, "Yes", "Brigands on turn 2 (southeast), turn 6 (east, near the arena) and turn 8 (northeast)."),
    row(J, "An enemy can be talked over", "Joshua: talk to him with Natasha."), none(S),
    row(T, "Four villages", "South: Dragonshield. East-centre: Armorslayer. West-centre: Secret Book. North: Torch. Visit all four for a Guiding Ring."),
    row(W, "Arena", "There's an arena on this map.") },
  unbrokenheart = { none(R), row(J, "Joining you at the start"), none(S),
    row(T, "Two chests", "Left: Elixir. Right: Killer Lance. A Knight drops a Door Key, an Archer an Elixir.") },
  victimsofwar = { row(R, "Difficult only", "Turn 4: 3 Cavaliers."), none(J), none(S),
    row(T, "A village", "The village gives an Antitoxin."),
    row(W, "Protect the civilians", "Fog of war. Around turn 8 Bael goes for the civilians. Keep every green unit alive for Orion's Bolt.") },
  watersiderenvall = { none(R), none(J), none(S),
    row(T, "Drops", "Murray (on the gate) drops a Knight Crest. Mages drop Pure Water. Colm can steal an Energy Ring from a Mage."),
    row(W, "Ballista", "An Archer mans a ballista. Some enemies move right away.") },
  itsatrap = { row(R, "Yes", "Turn 5: 3 Cavaliers near Ephraim. Entering the throne hall: 2 Mages and a Thief."),
    row(J, "More join on turn 2", "Ephraim, Forde and Kyle."), none(S),
    row(T, "Three chests", "East: Angelic Robe. West: Silver Sword (left), Elysian Whip (right). A Knight drops a Door Key; steal a Lockpick from the Thief."),
    row(W, "No way back", "You can't return to the world map after this.") },
  distantblade = { row(R, "Yes", "Turns 2-5 from the edges. Pirates go for the villages from turn 2."),
    row(J, "An enemy can be talked over", "Amelia appears on turn 5 in the southwest. Talk to her with Franz or Eirika. She leaves around turns 10-12."), none(S),
    row(T, "Two villages", "West: Dragonshield. East: Rapier. Visit both for an Angelic Robe. Steal a Speedwing from Amelia.") },
  revoltatcarcino = { row(R, "Yes", "Turns 2-5: 2 Brigands from the eastern peaks. After Marisa joins: Pegasus Knights from the southwest and Cavaliers north of her."),
    row(J, "Several can join", "Marisa: talk to her with Gerik. Innes, Gerik and Tethys are green; if Tethys falls Gerik leaves, and the other way round."), none(S),
    row(T, "Drops", "Pablo (on the gate) drops a Guiding Ring. Steal: Red Gem (Myrmidon), Talisman (Pegasus Knight)."),
    row(W, "Arena and ballista", "There's an arena on this map. A ballista covers the middle.") },
  creepingdarkness = { row(R, "Yes", "Turn 9 from the southwest, more on Difficult."),
    row(J, "Two can join", "L'Arachel: talk to her with Eirika. Dozla: talk to him with L'Arachel."), none(S),
    row(T, "Three chests", "East: Secret Book. Centre: Short Spear. West: Restore. Bonewalkers drop Chest Keys."),
    row(W, "Fog", "Fog of war. No world map visit before the next chapter.") },
  villageofsilence = { row(R, "Yes", "Once you reach the north half, and again once you enter the northeast."),
    row(J, "Someone can join", "Ewan: visit the southern house (Saleh or Tethys can also find him after the battle)."), none(S),
    row(T, "A village", "Northern village: Barrier."),
    row(W, "No way back", "You can't return to the world map after this.") },
  hamillcanyon = { row(R, "Yes", "Fighters and Mercenaries turns 2-5. Turn 5: Cormag with 2 Wyvern Riders. Cavaliers turns 5, 7, 9. Turn 9: Pablo from the west."),
    row(J, "Enemies can be talked over", "Cormag: talk to him with Eirika or Tana. Amelia, if she didn't join earlier: Franz or Eirika."), none(S),
    row(T, "Drops", "Aias drops a Knight Crest, a Mercenary a Zanbato. Steal a Body Ring from a Brigand."),
    row(W, "Survive or defeat Aias", "Survive 11 turns or defeat Aias. Don't defeat him before turn 5 if you want Cormag.") },
  queenofthewhitedunes = { row(R, "Yes", "Troops keep coming while you push to the throne."),
    row(J, "An enemy can be talked over", "Rennac: talk to him with L'Arachel (free) or a lord (9980G). He carries a Member Card."),
    row(S, "Inside Jehanna Hall", "A secret shop is hidden in the hall. You need a Member Card to see it."),
    row(T, "Chests", "The hall's rooms hold chests. Bring a thief or keys.") },
  fortrigwald = { row(R, "Yes, from the rooms", "Opening the great door: 2 Cavaliers for 2 turns. Entering the treasure hall: 4 Cavaliers. More on Difficult."),
    row(J, "An enemy can be talked over", "Amelia: talk to her with Ephraim or Franz."), none(S),
    row(T, "Three chests", "Left: Restore. Middle: 2500G. Right: Ocean Seal. Mages drop Chest Keys, Soldiers and Knights Door Keys."),
    row(W, "Gheb doesn't move", "He has no ranged weapon. Hit him from range.") },
  turningtraitor = { row(R, "Yes", "Mercenaries turns 3-8. Turn 6: Cavaliers and a Troubadour."),
    row(J, "Two can join", "Duessel: talk to him with Ephraim (or he joins at the end). Cormag: talk to him with Duessel or Tana."), none(S),
    row(T, "Two villages", "North: Torch. South: Hero Crest."),
    row(W, "Protect Duessel", "Survive 10 turns or defeat Beran. Keep all of Duessel's knights alive for a Knight Crest.") },
  phantomship = { row(R, "Many", "Turn 2 from the ship, Mogalls turns 3-5, Bonewalkers turns 4-6, Gargoyles and the Deathgoyle on turn 5."),
    row(J, "Two can join", "Both appear on turn 5. L'Arachel: talk to her with Ephraim. Dozla: talk to him with L'Arachel."), none(S), none(T),
    row(W, "Fog", "Fog of war. No world map visit before the next chapter.") },
  landingattaizel = { row(R, "Difficult adds more", "Extra monsters on turns 3-10 on Difficult."),
    row(J, "Two can join", "Ewan: visit the northern village. Marisa: talk to her with Ewan."), none(S),
    row(T, "Drops", "Steal an Elixir from Marisa. A Shaman drops a Guiding Ring."),
    row(W, "Arena and vendor", "There's an arena and a vendor in Taizel. The Cyclops boss never moves.") },
  fluorsparsoath = { row(R, "Yes", "Turns 3-6: Pegasus Knights and a Brigand. Turns 7-8: a Pirate."),
    row(J, "Joining you at the start", "Gerik and Tethys. Marisa can talk to Gerik."), none(S),
    row(T, "Two villages", "West: Barrier. East: Talisman."),
    row(W, "Bolting", "Selena doesn't move, but her Bolting reaches most of the map.") },
  fatherandson = { row(R, "Yes", "Turn 2: Rennac and Fighters, then more through turn 9. Opening the treasure room adds Shamans."),
    row(J, "An enemy can be talked over", "Rennac: talk to him with L'Arachel (free) or Ephraim (9980G). Knoll joins at the end."),
    row(S, "In Grado Keep", "A secret shop is hidden in the keep. You need a Member Card (Rennac carries one)."),
    row(T, "Chests", "South room: Guiding Ring (left), Hammerne (right), 10000G (middle). Northeast: Spear. Northwest: Angelic Robe.") },
  scorchedsand = { row(R, "Yes", "Pegasus Knights, Cavaliers, Shamans, Mages and Paladins turns 3-9."),
    row(J, "The other lord's army joins", "The other twin's group arrives on turn 1 or 2."), none(S),
    row(T, "Buried in the sand", "Nine items are buried in the desert: walk or wait on tiles to find them (thieves always find them). A village gives a Master Seal."),
    row(W, "Valter and Caellach", "Valter drops the Fili Shield, Caellach the Hoplon Guard.") },
  ruledbymadness = { row(R, "Yes", "Entering the castle and the throne hall brings knights and more."),
    row(J, "Someone joins", "Myrrh joins by herself."), none(S),
    row(T, "Four chests", "West: Tomahawk. East: 5000G (bottom), Knight Crest (middle), Talisman (top)."),
    row(W, "Orson on the throne", "Defeat Orson to seize the throne.") },
  riverofregrets = { row(R, "Yes", "Wyverns on odd turns 3-11, Druids and Cavaliers on turns 4, 6, 8, knights on turns 10 and 12."),
    row(J, "Someone can join", "Syrene: talk to her with Vanessa, Tana or Innes."), none(S),
    row(T, "Drops", "Lyon drops Nosferatu. Steal an Elixir from a Valkyrie."),
    row(W, "Protect the river folk", "Keep all 4 civilians alive for a Rescue staff.") },
  twofacesofevil = { row(R, "Eggs hatch", "Gorgon Eggs hatch into Gorgons once they heal to full."), none(J), none(S), none(T),
    row(W, "Lava", "Ending a turn on a geyser costs 10 HP.") },
  lasthope = { row(R, "Yes", "Turns 2-12, Generals and Warriors from the southeast late on."), none(J),
    row(S, "Yes, on this map", "A secret shop is hidden here. You need a Member Card."),
    row(T, "Six chests", "West room: Runesword, Speedwing, Fenrir. East room: Bolting, 5000G, Fortify."),
    row(W, "Protect Mansel", "Fog of war. Survive 13 turns or defeat Riev. Keep the Rausten knights alive for a Light Brand.") },
  darklingwoods = { row(R, "Many", "Waves come as you enter each area, all the way to the end."), none(J), none(S), none(T),
    row(W, "Seize the gate", "Morva stands on the gate. Riev moves once you enter his range.") },
  sacredstone = { row(R, "Yes", "Monsters keep coming in both parts."), none(J), none(S), none(T),
    row(W, "Final chapter", "Two parts. Bring Sieglinde and Siegmund for the last fight.") },
}

-- names as the game spells them -> keys above (spaces, case and punctuation removed)
local function norm(s) return (s or ""):lower():gsub("[^%a]", "") end

-- [title]: the game's chapter title. The longest key found inside it wins.
function H.find(title)
  local t = norm(title)
  local best, bestLen
  for key in pairs(H.chapters) do
    if t:find(key, 1, true) and (not bestLen or #key > bestLen) then best, bestLen = key, #key end
  end
  if best then return H.chapters[best], best end
  return nil
end

H.norm = norm
return H
