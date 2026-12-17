-- Where each level's KONG letters, bonus barrels and DK coin are, in the order you reach them.
-- Written for this pack from the Super Mario Wiki's level pages (mariowiki.com, CC BY-SA 3.0).
--
-- Keys: K O N G = KONG letters, B1 B2 B3 = the level's bonus barrels in the order levels.lua lists them,
-- DK = the DK coin. Boss levels have none. Lost World levels have no bonus barrels of their own; their DK coin
-- is inside the level's bonus area.
local H = {}

-- Gangplank Galleon -------------------------------------------------------------------------------
H["Pirate Panic"] = {
  { "K", "Floating over a gap between two barrel platforms, where three Neeks walk. A DK barrel sits next to it." },
  { "O", "In a small pit on the lower deck with two Klomps, just before the Star Barrel." },
  { "B1", "Drop through the crack in the deck right after the Star Barrel and follow the bananas. Climb the barrel piles to the token at the top." },
  { "N", "Behind the first Klobber after the Star Barrel. Entering the first bonus also gives it to you." },
  { "B2", "Take Rambi to the wall marked by a left arrow of bananas and charge into it (or throw a crate). Defeat every enemy inside." },
  { "DK", "After the second bonus: jump from a stack of two barrel platforms, or team-throw up to it." },
  { "G", "At the end of a row of five barrel platforms with two Klomps, just before the No Animal sign." },
}
H["Mainbrace Mayhem"] = {
  { "B1", "Near the start, past a right arrow of bananas: cross the gap to a rope grid and jump into the barrel on the right." },
  { "K", "Top right of the first rope grid." },
  { "O", "On the third set of ropes, left of a Klinger." },
  { "N", "Past the Star Barrel and a few more rope sets, beside the second Klinger." },
  { "B2", "After the N, carry the kannonball to the kannon and jump in. Defeat the Klingers inside." },
  { "G", "After the kannon, climb a rope, go across, then straight down: the G hangs at the bottom of a rope." },
  { "B3", "After the kannon, climb the rope grid to the top, jump left onto a yard and team-throw into the barrel at the upper left." },
  { "DK", "From the yard below the third bonus, team-throw to the highest yard (or exit that bonus there), go on and jump right to the next yard." },
}
H["Gangplank Galley"] = {
  { "B1", "Climb the barrel stack at the very start: the bonus barrel floats above the top barrel." },
  { "DK", "Near the first bonus: Dixie helicopter-spins from the top of the stack below it to the third hook." },
  { "K", "Next to a hook just past the pair of Klomps." },
  { "O", "Under the second hook past the second DK barrel. Team-throw into the blast barrel, then jump from the hook." },
  { "N", "Over the middle of the barrel platforms guarded by a Kruncha, just after the Star Barrel." },
  { "G", "In a treasure chest: break it open just after the ! barrel." },
  { "B2", "Near the end, past a gap with two hooks: jump into the barrel above the tallest barrel stack." },
}
H["Lockjaw's Locker"] = {
  { "K", "Floating above the level's first Flotsam." },
  { "B1", "After freeing Enguarde, swim to the DK barrel by the bananas and go straight up. Stab through the wall inside." },
  { "O", "In an alcove under a Lockjaw, after the second DK barrel." },
  { "N", "Past the Star Barrel and a DK barrel: swim up and right from a Flotsam into a wide area." },
  { "G", "In an upper-left alcove guarded by a Lockjaw, in the area with many Lockjaws near the end." },
  { "DK", "Past two Shuris after the G, follow the bananas right to a floating platform and drop down." },
}
H["Topsail Trouble"] = {
  { "K", "Above the long yard with two Neeks and a Kaboing, early on. You need Rattly to reach it." },
  { "B1", "After a few Click-Clacks, Rattly super-jumps to a round platform and on into the barrel above." },
  { "O", "Above a platform with a Klomp, after the first bonus and two Kaboings." },
  { "N", "On the lowest of the square rope frames past the second Klinger; a Zinger flies through it." },
  { "B2", "After the N, bounce off two Flitters to a hidden hook; the barrel is up to the left." },
  { "DK", "On a hidden yard above the ropes, after the third Klinger." },
  { "G", "A prize on the end-of-level target: land on it from the ropes nearby." },
}

-- Crocodile Cauldron ------------------------------------------------------------------------------
H["Hot-Head Hop"] = {
  { "K", "In the first treasure chest, just past the start." },
  { "O", "Above a high Klampon platform beside the second DK barrel." },
  { "B1", "Right below the O: carry the kannonball from the chest into the kannon." },
  { "DK", "Just past the Star Barrel: turn into Squitter and web your way up to it." },
  { "N", "Above a red Krockhead after the Squitter crate and three Neeks. Use web platforms." },
  { "B2", "After the N, web across the lava and follow the pairs of bananas up and right." },
  { "G", "Above a Kruncha, past the second bonus. Use web platforms." },
  { "B3", "Just before the No Animal sign, above two Klampons: team-throw or web up to it." },
}
H["Kannon's Klaim"] = {
  { "B1", "Near the start, skip the arrow barrel above the two Neeks: Dixie helicopter-spins right along the arrow of bananas to the barrel." },
  { "DK", "Inside the first bonus: keep going right and helicopter-spin over the wide gap to its platform." },
  { "K", "After the first Kruncha: ride the two arrow barrels, then blast right from the second one." },
  { "O", "Top left of the platform with a barrel-firing kannon, after the first Flitter. Team-throw or bounce off a barrel." },
  { "B2", "Shortly after the Star Barrel, on the platform with a TNT barrel and a Mini-Necky: team-throw from its left edge." },
  { "N", "Above a Diddy barrel, after three arrow barrels with a Zinger between them." },
  { "B3", "After the N and three more arrow barrels: bounce up to the kannon on the right; the barrel is beside it." },
  { "G", "In a treasure chest on a high platform, reached with the arrow barrel above it." },
}
H["Lava Lagoon"] = {
  { "K", "After the third Clapper, swim all the way down: it's in an alcove on the left." },
  { "O", "In the third water section, above the first Lockjaw." },
  { "N", "In an alcove above the third Lockjaw after the Star Barrel." },
  { "B1", "At the No Animal sign past some Lockjaws: carry the nearby barrel down and throw it at the wall right of the sign." },
  { "G", "After the bonus, past a few Puftups: down a vertical gap, in an alcove on the right." },
  { "DK", "Past the last Clapper, through the gap on its right into a closed room with a ! barrel. Follow the bananas up." },
}
H["Red-Hot Ride"] = {
  { "K", "Between the two hot-air streams under the second balloon." },
  { "B1", "Past the big lava pit, back on land: Rambi charges the wall on the right, just before two Krunchas." },
  { "O", "After the Rambi crate, ride the next balloon past two pairs of Zingers and drop low: it's on a hot-air stream under a Zinger." },
  { "B2", "Below the Star Barrel: follow the bananas down. Dixie's helicopter spin or a balloon gets you there." },
  { "N", "Shortly after the Star Barrel, over two Zingers around a balloon." },
  { "DK", "Right above the N: team-throw up to it." },
  { "G", "Late in the level, in front of three Zingers that each hover over a hot-air stream." },
}
H["Squawks's Shaft"] = {
  { "K", "In a treasure chest on the starting platform." },
  { "B1", "Right side of the platform with the second group of three Klomps: cartwheel or helicopter-spin into the barrel cannon." },
  { "B2", "Left of the Star Barrel: team-throw into the blast barrel." },
  { "O", "Behind a Krook, just after the Star Barrel and before the Squawks crate." },
  { "N", "Riding Squawks: over a red Zinger between two yellow Zingers." },
  { "B3", "Shortly after the N, follow the up arrow of bananas past a Krook and fly straight up." },
  { "DK", "Floating right of the third bonus barrel." },
  { "G", "A prize on the end-of-level target." },
}

-- Krem Quay ---------------------------------------------------------------------------------------
H["Barrel Bayou"] = {
  { "K", "Above the first rotating barrel at the start." },
  { "O", "Near a Zinger, after the second DK barrel." },
  { "DK", "Keep Rambi all the way to the No Animal sign: it gives you the coin." },
  { "N", "By a Kloak after the No Animal sign. Grab it fast: it drifts away if you wait." },
  { "B1", "Follow the Kloak left and take the kannonball from its chest. Load the kannon on the lily pad and jump in." },
  { "G", "Reached with a blast barrel just before the second bonus." },
  { "B2", "Near the end, under the last Kloak." },
}
H["Glimmer's Galleon"] = {
  { "B1", "At the start, swim straight up into a big room and follow the bananas to an open crate." },
  { "DK", "Above the first bonus: swim through the crates to a hidden room shaped like a 3, then through the crate at its upper right to a room shaped like a 4. Far left." },
  { "K", "After Glimmer joins you, swim up and right past Flotsams and a Lockjaw: an alcove to the upper right." },
  { "O", "Shortly after the K, up a shaft with Lockjaws, then right through a crate." },
  { "N", "At the second Lockjaw after the Star Barrel, in the alcove below and to the left." },
  { "B2", "After the N, swim below the arrow of bananas past a Lockjaw, through a narrow path into an open crate." },
  { "G", "Past many Shuris, three Flotsams and a Puftup: swim up past two Lockjaws, in the middle alcove above them." },
}
H["Krockhead Klamber"] = {
  { "DK", "At the start, go back left behind two stacked Zingers, jump the pit and team-throw past the Zinger pairs to the chest." },
  { "K", "Bounce off the Flitter that circles it, in the vines after the Kaboing platforms." },
  { "O", "After the second DK barrel, between two cattails over the water. Stand on a Krockhead to reach it." },
  { "B1", "After the Star Barrel, team-throw up the arrow of bananas to the barrel." },
  { "N", "Just after the third Krockhead barrel, above a Flitter you bounce on." },
  { "G", "A prize on the end-of-level target: jump on it from the top of the last vine." },
}
H["Rattle Battle"] = {
  { "K", "Just after leaving the cabin, above a stack of two barrel platforms." },
  { "B1", "Jump straight up at the start into a hidden blast barrel, then team-throw into the bonus barrel." },
  { "B2", "After the second DK barrel, bounce on a Zinger, drop into the gap marked by two bananas and go left." },
  { "O", "After the second bonus: bounce on the Zinger that circles it when it's right under the letter." },
  { "DK", "After the second bonus, jump to a lone banana into an alcove; the arrow barrel there fires Rattly to the coin." },
  { "N", "Just after the Star Barrel, over a gap past a green Kaboing." },
  { "B3", "After the N, bounce on a Zinger to the upper path and super-jump at the up arrow of bananas over the big barrel platform on the far left." },
  { "G", "After the third bonus, above the highest stack of three barrels on the right." },
}
H["Slime Climb"] = {
  { "K", "After the first DK barrels and Kruncha, under the yard the Kruncha walks on. Roll-jump to it." },
  { "O", "Past the first Zinger and three Klingers on a rope grid, left of the second rope grid." },
  { "B1", "Right after the Star Barrel, by the kannon and the ! barrel: go invincible, drop down and follow the diagonal bananas." },
  { "N", "Hanging from a rope at the bottom left of a rope grid, below an up arrow of bananas." },
  { "B2", "After the N, climb to a yard with three Klomps, take its kannonball and load the kannon." },
  { "G", "Left of the kannonball: follow the bananas left through the water to a hidden yard." },
  { "DK", "At the top, team-throw to the second ! barrel and swim right underwater to a platform below the end target." },
}
H["Bramble Blast"] = {
  { "K", "In the second group of barrel cannons: blast down into the bottom-left one, then up and right." },
  { "O", "In the third group, just down-right of the last cannon: fire down-right from the four-way cannon." },
  { "B1", "In the arrow barrel section after the O: fire the corner cannon down-left into a gap." },
  { "N", "Right after the Star Barrel: fire from the upward cannon when it points straight up." },
  { "DK", "On the hidden Squawks path: go left and up to the corner and take out the Zinger guarding it." },
  { "B2", "On the hidden Squawks path, after the third red Zinger: a blast barrel leads to it." },
  { "G", "After the second bonus, in a narrow passage above the rotating barrel, right over the end target." },
}

-- Krazy Kremland ----------------------------------------------------------------------------------
H["Hornet Hole"] = {
  { "B1", "Near the start, team-throw to the hook above, climb the honey walls to three hooks and take the opening on the ledge." },
  { "B2", "Drop from the first bonus's ledge to a lower ledge with another opening." },
  { "K", "On the second pair of honey walls, after the hooks and Zinger." },
  { "O", "After the Star Barrel, climb two more honey walls and take the right one to the top." },
  { "DK", "Halfway, before the N: as Squitter, web the Zinger in the gap and the two guarding a chamber, then web up to the top." },
  { "N", "Above a Krook, just past the DK coin area." },
  { "B3", "Past the N and two Spinies: web up and right to an opening guarded by a Zinger." },
  { "G", "A prize on the end-of-level target: land on it from high on the last honey wall." },
}
H["Target Terror"] = {
  { "K", "Bounce off the level's first Flitter." },
  { "B1", "After the first Klank flies off the rails, ride on past the next gate; jump into the barrel at the bottom of the second hill." },
  { "O", "Above the track on the next coaster after the first bonus." },
  { "N", "Past the Star Barrel, hit the ! check barrel to open the gate and jump the gap." },
  { "DK", "After the N, jump up inside a tall wooden tunnel." },
  { "B2", "Where the second Klank falls into a gap, follow it down to a hidden track and ride into the wooden tunnel." },
  { "G", "Midway through the blast barrel jump that brings you back from the second bonus." },
}
H["Bramble Scramble"] = {
  { "B1", "At the start, team-throw to the ! barrel and run through the brambles while invincible to a barrel cannon. Blast up into the bonus." },
  { "K", "Behind the level's entrance, on a wooden platform at the bottom right." },
  { "O", "In an alcove to the left, after the first kannon and a Zinger." },
  { "DK", "Just under the Star Barrel, jump right through the brambles to a platform with one banana; as Squitter, web up the path." },
  { "N", "After freeing Squawks the second time, among red Zingers: fly to the top right, just before a Krook." },
  { "G", "The second No Animal sign, near the end, gives it to you for bringing Squawks." },
}
H["Rickety Race"] = {
  { "B1", "Under the wooden platform at the start: team-throw up, then helicopter-spin across a gap to a small hidden tunnel." },
  { "K", "Just before a big hill near the start." },
  { "O", "Just past the gap after you pass the fourth-place Klank." },
  { "N", "Knock out the second-to-last Klank." },
  { "DK", "Catch and knock out the leading Klank before the finish." },
  { "G", "Just after the gap that follows the DK coin tunnel." },
}
H["Mudhole Marsh"] = {
  { "K", "In the air above the first Cat O' 9 Tails, after the Flitter and hook crossings. Get thrown by it or team-throw." },
  { "B1", "Above a Cat O' 9 Tails on the second bridge just before the Star Barrel." },
  { "O", "In the third treasure chest of the level." },
  { "N", "In front of the first kannon, past the vines: bounce on a barrel it fires." },
  { "G", "On the platform just before the second-to-last kannon, between two Zingers. Team-throw up." },
  { "B2", "Near the end, take the kannonball on a small lily pad, load the kannon and get fired in." },
  { "DK", "On the end-of-level target: bounce on the kannon's barrels and hit it at the right moment." },
}
H["Rambi Rumble"] = {
  { "K", "Hanging from a hook just down-right of the first Klampon." },
  { "B1", "After the second barrel cannon: a hidden hook off a floating banana leads to an opening in the wall." },
  { "O", "In a gap between the second Kutlass and a Zinger. Roll-jump to it." },
  { "DK", "After the Star Barrel, through the opening to the Rambi barrel room and up a honey wall. Kongs only: Rambi can't climb." },
  { "N", "After the first kannon, bounce over three Zingers: above the middle one." },
  { "B2", "Below a blast barrel after the King Zing chase: Rambi charges the wall." },
  { "G", "A prize on the end-of-level target." },
}

-- Gloomy Gulch ------------------------------------------------------------------------------------
H["Ghostly Grove"] = {
  { "K", "Near the start, over a small gap with a Klampon and a Spiny." },
  { "O", "After the first pair of Krunchas, above a Spiny. Reach it from a rope." },
  { "DK", "Right after the O: jump into the pit and drift left into a hidden auto-fire barrel." },
  { "B1", "At the second pair of Krunchas: throw a barrel at the wall just past them, by a banana." },
  { "N", "After the Star Barrel, in a chest above a Klobber and a Kaboom." },
  { "B2", "Later on, above two Klampons and two ropes that vanish fast." },
  { "G", "Late in the level, in the middle of a ring of bananas. Team-throw up." },
}
H["Haunted Hall"] = {
  { "K", "Over the first gap after the + barrels, before the first gate." },
  { "B1", "After escaping the first Kackle, take the upper tunnel." },
  { "B2", "After escaping the first Kackle, take the lower tunnel." },
  { "O", "Between two + barrels, just before the Star Barrel." },
  { "N", "Next to a - barrel, past the gate that starts the third Kackle chase." },
  { "B3", "After the third Kackle, take the lower rail at the fork into the tunnel." },
  { "G", "Left of a - barrel, after the first long rail of the last Kackle chase." },
  { "DK", "In the room with the end target, in the tunnel on the left." },
}
H["Gusty Glade"] = {
  { "K", "In a treasure chest on a raised ledge with two Spinies, past the second gap." },
  { "O", "On the last small pillar in the wide gap with Neeks and Klampons." },
  { "B1", "Two bananas point up to it just before the No Animal sign. Rattly or a team-throw gets you in." },
  { "N", "Just after the Star Barrel, in the lower of two chests guarded by Kutlasses." },
  { "B2", "Take the kannonball from the upper chest across two gaps and load the kannon." },
  { "DK", "High in the middle of the pit after the last kannon. Bounce off a fired barrel." },
  { "G", "In the pit just after the DK coin: follow the two bananas." },
}
H["Parrot Chute Panic"] = {
  { "DK", "Right at the start, as you fall: Dixie helicopter-spins left into a gap." },
  { "K", "Break the wall by the Klampon with the crate, go through the banana room and out: the K floats just past it." },
  { "B1", "Past two Klampons, follow the Quawks left into a wide area, drop to a path and take the doorway on the left." },
  { "O", "After the third Quawks drops you, right past two Spinies." },
  { "B2", "After letting go of the second Quawks past the Star Barrel, jump left onto honey on the wall and hop up." },
  { "N", "After the second Quawks past the Star Barrel, past a Spiny: drop down below a few bananas." },
  { "G", "After three Click-Clacks and two more Quawks rides, a Zinger circles it in a wide area." },
}
H["Web Woods"] = {
  { "K", "At the start, team-throw to the upper area: above a Kutlass in its middle." },
  { "O", "After the Star Barrel, between two columns of three Zingers. Squitter's webs get you there." },
  { "N", "Past a Krook and two kannons on pillars, in the gap between the third pillar and the steps. Use a web." },
  { "B1", "After the N, the kannon's ball breaks the wall where the left arrow of bananas points." },
  { "B2", "Past that kannon, over a pit and red Zingers: another kannonball opens a wall on the left." },
  { "G", "Keep Squitter until the No Animal sign at the very end: it gives you the G." },
  { "DK", "Near the end target: blast from the barrel cannon just before the prize turns from a banana to the coin." },
}

-- K. Rool's Keep ----------------------------------------------------------------------------------
H["Arctic Abyss"] = {
  { "K", "At the start: jump over the gap." },
  { "O", "Before the Star Barrel, circled by two Shuris." },
  { "DK", "Shortly after the Star Barrel, as Enguarde heads right: dash up onto a big ledge." },
  { "N", "Between two pink Shuris." },
  { "B1", "When the water rises and you meet the first Lockjaw, swim up to the wall with two bananas and dash through it." },
  { "G", "Past a Lockjaw and three Shuris: when the room's water rises, top left corner." },
  { "B2", "After the last four Puftups, through a small gap and a wall on the right. Cross the No Animal sign and take the doorway further on." },
}
H["Windy Well"] = {
  { "K", "Right at the start, jump into the first gap: an arrow barrel fires you back up." },
  { "O", "Past two Zinger groups, jump up from the Click-Clack's platform and let the wind carry you between two Zingers." },
  { "B1", "After the O, past a Krook, go left to two platforms: the barrel is on the lower one." },
  { "N", "After the Star Barrel, two Krooks and some Zingers: ride the wind up to the extra-life balloon." },
  { "DK", "After the N and two more Krooks, skip the three bananas above and jump right past three Zingers." },
  { "G", "A prize on the end-of-level target." },
  { "B2", "Below the end target: throw the Klobber into the Kutlass and cross into the barrel." },
}
H["Castle Crush"] = {
  { "K", "Early on, in the wide area with floating pillars and two Spinies, in the far right gap." },
  { "B1", "Follow the arrow of bananas on a ledge to a wall; Rambi's charge breaks it. Missable achievement: get in without turning into Rambi (see MISSABLE)." },
  { "O", "Just after Rambi's No Animal sign, on the floor by the tall platform's wall. Drop from the blast barrel platform." },
  { "DK", "With Squawks, at the crossing of Zinger paths take the lower passage and drop into the one with the coin." },
  { "N", "In the gap just right of Squawks's No Animal sign, past the Zingers." },
  { "B2", "The Squawks sign gives you a TNT barrel: throw it at the wall the banana arrow points to." },
  { "G", "Late in the level, in the alcove with the second pink Kruncha, after the last DK barrel." },
}
H["Clapper's Cavern"] = {
  { "B1", "At the start, team-throw to a hidden hook above, jump to the second hook and head right over the ice." },
  { "K", "Above the Kongs as they come out of the first bonus." },
  { "DK", "Right after the first bonus, team-throw to the hook above the K and jump from it." },
  { "O", "Left of two stacked Zingers." },
  { "B2", "Ride Enguarde past Flotsams, Shuris and two Puftups, then dash into the wall right of a lone banana." },
  { "N", "After the Star Barrel, on the ice under a Zinger: duck and slide under it." },
  { "G", "Shortly after the N, high above four hooks." },
}
H["Chain Link Chamber"] = {
  { "K", "Past the first Klingers, climb down the rope on the far left." },
  { "B1", "After the third Krook, go left, beat the yellow Klobber for a kannonball, then defeat the Krook in the lower alcove and load the kannon." },
  { "O", "After a Zinger swarm and blast barrels there's one on each side of a mirrored room. Taking one removes the other." },
  { "N", "In a square alcove just before the DK coin." },
  { "DK", "After the Star Barrel, on the ropes between two kannons: jump right through the wall from the rope with a lone banana." },
  { "B2", "Past the two kannons, at a vertical chain jump left through the wall and beat both kannons." },
  { "G", "Skip the end target and team-throw up to a ledge: the G is above it." },
}
H["Toxic Tower"] = {
  { "K", "As Rattly, past the first Zingers: bounce up the platforms on the right, just left of the wall." },
  { "DK", "After three Zinger bounces and narrow pillars, take out the Zinger blocking an opening; it's down in an alcove to the right." },
  { "O", "In an oval room of ten Zingers, on the right above the third one at the wall." },
  { "N", "As Squawks, in a mirrored room with a Zinger in the middle: fly right into a small opening." },
  { "G", "A little past the N, after a row of four Zingers: take out the left one and drop down." },
  { "B1", "As Squitter, web up on the right to a Zinger; beat it and walk through the wall behind it." },
}

-- The Flying Krock --------------------------------------------------------------------------------
H["Screech's Sprint"] = {
  { "B1", "Past the Mini-Neckys, team-carry the kannonball up to the wooden platform and load the kannon." },
  { "K", "Between two red Zingers just after the race starts." },
  { "O", "Where the path splits in three, take the left path." },
  { "DK", "After the O and two groups of four Zingers, follow the bananas down and loop right around a bramble with a DK barrel." },
  { "N", "On a detour just before a swarm of red Zingers." },
  { "G", "Left of the red Zingers near the end of the race." },
}

-- Lost World --------------------------------------------------------------------------------------
H["Jungle Jinx"] = {
  { "K", "Over the first spikes: bounce off a tire." },
  { "O", "Just before the Star Barrel, above spikes near a Flitter. Roll down the path on the left." },
  { "DK", "In the bonus area: drop into the pit behind a Flitter before the Star Barrel. Beat the four Flitters; the coin is at the end." },
  { "N", "Past the Star Barrel, after two Klampons at a ledge: bounce on a rolling tire or helicopter-spin." },
  { "G", "A prize on the end-of-level target." },
}
H["Black Ice Battle"] = {
  { "K", "In the air, past the first red Zinger." },
  { "O", "Above a Zinger, above the Star Barrel." },
  { "N", "In the area with many Neeks and Klampons: keep right and head down." },
  { "G", "Between two Zingers you knock out with a kannonball, on the way to the bonus." },
  { "DK", "At the end of the bonus area, through the kannon after the G." },
}
H["Klobber Karnage"] = {
  { "K", "Near the start after a few spike pits: jump in the Dixie barrel or jump straight at it." },
  { "O", "Right after the first black Klobber, over a pit: drop in and a Dixie barrel fires you up." },
  { "N", "Just past the rotating barrel you fire under three Zingers." },
  { "G", "In the second moving rotating barrel, after two Zingers: fire up." },
  { "DK", "Hidden bonus: from a banana above the end target. Beat the Zingers over the spikes while invincible." },
}
H["Fiery Furnace"] = {
  { "K", "Just after two Klampons that walk opposite ways." },
  { "O", "Right of the second DK barrel." },
  { "N", "Time a steerable barrel's shot between two Zingers." },
  { "G", "Above a Cat O' 9 Tails." },
  { "DK", "In the bonus near the end: follow a banana trail up into the barrel. The coin is in the middle of the wooden bridge." },
}
H["Animal Antics"] = {
  { "K", "As Rambi at the start of the icy cave, above some alcoves before the kannon." },
  { "O", "As Enguarde, in a hidden alcove to the left at the start of the water." },
  { "N", "As Squawks, in a small alcove in the brambles behind three Zingers." },
  { "DK", "Hidden bonus barrel beside the auto-fire barrel at the end of the second jungle: as Squitter, reach the top without touching brambles." },
  { "G", "As Rattly at the end target, above some red Zingers: super-jump from the ledge on its left." },
}

return H
