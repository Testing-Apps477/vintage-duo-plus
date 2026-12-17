-- The main quest as chapters. Each chapter ends at something the pack can read from RAM (`done`, a key main.lua
-- checks: a weapon found, a party member, a spirit, a Mana seed); the steps on the way are listed with hints but
-- aren't checked one by one. Order and places from the RetroAchievements set's progression list (game 400) and
-- the Secret of Mana Randomizer's event notes. Hints are advice, not text from the game.
return {
  { goal = "Pull the sword from the stone", place = "Potos", done = "sword",
    steps = {
      { "Follow the village boys to the falls", "Potos Falls", "The sword is in the stone by the falls, north of Potos." },
    } },
  { goal = "Get the Spear from Luka", place = "Water Palace", done = "spear",
    steps = {
      { "Defeat Mantis Ant", "Potos", "Hold attack until the gauge reads 100% for a much stronger hit." },
      { "Find Luka, the sage of water", "Water Palace", "Go east of Potos to the Water Palace and talk to Luka inside." },
    } },
  { goal = "Save the girl", place = "Haunted Forest", done = "girl",
    steps = {
      { "Head south from the Water Palace", "Goblin Village", "Talk to the soldiers by the palace first: the goblins carry you off (Main Dish of the Day)." },
      { "Find out what is wrong in Pandora", "Pandora", "People there are in a trance; the castle has leads." },
      { "Save her from the werewolves", "Haunted Forest", "Joining here gives Damsel in Distress." },
    } },
  { goal = "Free the sprite: defeat Tropicallo", place = "Dwarf Village", done = "sprite",
    steps = {
      { "Meet Watts the dwarf", "Gaia's Navel", "Watts forges your weapon orbs into stronger weapons." },
      { "Defeat Tropicallo", "Dwarf Village", "Fight it alone for The Night of the Triffids." },
    } },
  { goal = "Get Undine, the water spirit", place = "Water Palace", done = "undine",
    steps = {
      { "Defeat Spikey Tiger", "Witch's Castle", "Through the Haunted Forest to the castle." },
      { "Get the Whip from Elinee", "Witch's Castle", "The whip swings across posts you couldn't cross before." },
      { "Defeat Tonpole and Biting Lizard", "Water Palace cave", "The cave is near the Water Palace." },
    } },
  { goal = "Get Gnome, the earth spirit", place = "Earth Palace", done = "gnome",
    steps = {
      { "Defeat Fire Gigas", "Underground City", "Undine's ice magic is the girl and the sprite's best weapon here." },
    } },
  { goal = "Get Sylphid, the wind spirit", place = "Upper Land", done = "sylphid",
    steps = {
      { "Defeat Wall Face", "Pandora Ruins", "Break both eyes before the core for Visionless Wall." },
      { "Defeat Kilroy", "Thieves' Ship", "" },
      { "Defeat Jabberwocky", "Water Palace", "" },
      { "Defeat Spring Beak", "Forest of Seasons", "" },
    } },
  { goal = "Get Salamando, the fire spirit", place = "Ice Country", done = "salamando",
    steps = {
      { "Defeat Great Viper", "Cave of the White Dragon", "" },
      { "Cross the desert, defeat Mech Rider", "Kakkara Desert", "" },
      { "Defeat Boreal Face", "Crystal Forest", "" },
    } },
  { goal = "Light the Fire Palace", place = "Fire Palace", done = "fireSeed",
    steps = {
      { "Defeat Frost Gigas", "Ice Palace", "Mystic Books here can show a secret page (Top Secret For Your Eyes Only)." },
      { "Defeat Minotaur", "Fire Palace", "" },
    } },
  { goal = "Get Lumina and Shade", place = "Northtown", done = "lightDark",
    steps = {
      { "Defeat Doom's Wall and Vampire", "Northtown Ruins", "" },
      { "Defeat Metal Mantis and Mech Rider", "Imperial Palace", "" },
      { "Defeat Lime Slime", "Palace of Darkness", "" },
    } },
  { goal = "Get Luna, the moon spirit", place = "Luna Palace", done = "luna",
    steps = {
      { "Defeat Dark Stalker", "Lemlian Castle", "" },
    } },
  { goal = "Get Dryad, the tree spirit", place = "Tree Palace", done = "dryad",
    steps = {
      { "Pass the test of courage", "Joch's Cave", "" },
      { "Defeat Aegagropilon", "Tree Palace", "" },
    } },
  { goal = "Reach the Mana Fortress", place = "Mana Fortress", done = "never",
    steps = {
      { "Defeat Kettle Kin", "Sunken Continent", "" },
      { "Defeat Hexas", "Grand Palace", "" },
      { "Defeat Mech Rider, reach the Mana Tree", "Mana Tree", "The Mana Tree gives the sword's last form." },
      { "Defeat Dark Lich, then the Mana Beast", "Mana Fortress", "" },
    } },
}
